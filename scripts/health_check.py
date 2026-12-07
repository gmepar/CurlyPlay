#!/usr/bin/env python3
"""
CurlyPlay Auto-Healing Playlist Health Check & Dead-Channel Replacement Finder (v2.7.0)

Tests every channel's primary URL and all backupUrls in channels.json
(8s timeout; verifies HLS #EXTM3U + media playlist, MPEG-TS 188-byte sync,
or live radio ICY/audio streams).

Auto-Heal (committed directly when safe):
  When a channel's primary URL is offline and a backup URL is online,
  promotes the working backup URL to primary `url` and moves the failed
  primary URL to the end of `backupUrls`.

Dead-Channel Replacement Proposals (for Pull Request review — NEVER overwrites main):
  When any channel reaches 3+ consecutive offline runs (with no working backupUrls),
  searches public iptv-org playlists (kat, rus, eng, movies, documentary) by normalized
  name / tvg-id, live-verifies candidate streams (6s timeout), and writes a proposed
  channels.json + Markdown PR body if 1+ verified replacements are found.

Standard library only — zero external dependencies required.
"""

from __future__ import annotations

import argparse
import copy
import json
import os
import re
import ssl
import urllib.error
import urllib.parse
import urllib.request
from concurrent.futures import ThreadPoolExecutor
from datetime import datetime, timezone

TIMEOUT = 8
CANDIDATE_TIMEOUT = 6
USER_AGENT = "CurlyPlay/2.7 (Android TV; ExoPlayer)"
MAX_WORKERS = 14
DEAD_STREAK_FOR_PR = 3
MAX_CANDIDATES_PER_CHANNEL = 5

IPTV_ORG_SOURCES = [
    "https://iptv-org.github.io/iptv/languages/kat.m3u",
    "https://iptv-org.github.io/iptv/languages/rus.m3u",
    "https://iptv-org.github.io/iptv/languages/eng.m3u",
    "https://iptv-org.github.io/iptv/categories/movies.m3u",
    "https://iptv-org.github.io/iptv/categories/documentary.m3u",
]

TVG_ID_RE = re.compile(r'tvg-id="([^"]*)"', re.IGNORECASE)
NON_ALNUM_RE = re.compile(r"[^\w\s]", re.UNICODE)
QUALITY_TAG_RE = re.compile(r"\b(?:hd|fhd|uhd|4k|sd|tv|channel|live)\b", re.IGNORECASE)
WS_RE = re.compile(r"\s+")


def has_mpegts_sync(data: bytes) -> bool:
    if len(data) < 564:
        return False
    limit = min(188, len(data) - 377)
    for offset in range(max(0, limit)):
        if data[offset] == 0x47 and data[offset + 188] == 0x47 and data[offset + 376] == 0x47:
            return True
    return False


def extract_first_hls_variant(playlist_text: str, base_url: str) -> str | None:
    lines = [ln.strip() for ln in playlist_text.splitlines() if ln.strip()]
    expect_uri = False
    for ln in lines:
        if ln.startswith("#EXT-X-STREAM-INF"):
            expect_uri = True
            continue
        if expect_uri and not ln.startswith("#"):
            return urllib.parse.urljoin(base_url, ln)
    return None


def fetch_probe(
    url: str,
    headers: dict[str, str],
    ctx: ssl.SSLContext,
    read_bytes: int = 4096,
    timeout: int = TIMEOUT,
):
    req = urllib.request.Request(url, headers=headers)
    with urllib.request.urlopen(req, timeout=timeout, context=ctx) as resp:
        code = resp.getcode()
        final_url = resp.geturl()
        ct = (resp.headers.get("Content-Type") or "").lower()
        icy_header = any(k.lower().startswith("icy-") for k in resp.headers.keys())
        data = resp.read(read_bytes)
        return code, final_url, ct, icy_header, data


def check_stream_url(
    url: str,
    user_agent: str | None = None,
    referer: str | None = None,
    ctx: ssl.SSLContext | None = None,
    timeout: int = TIMEOUT,
) -> tuple[bool, str]:
    ssl_ctx = ctx or ssl.create_default_context()
    headers = {
        "User-Agent": user_agent or USER_AGENT,
        "Icy-MetaData": "0",
        "Accept": "*/*",
    }
    if referer:
        headers["Referer"] = referer

    try:
        code, final_url, ct, icy_header, data = fetch_probe(url, headers, ssl_ctx, timeout=timeout)
        if code != 200:
            return False, f"HTTP {code}"

        text = data.decode("utf-8", errors="ignore")
        if "#EXTM3U" in text:
            if "#EXTINF" in text or "#EXT-X-TARGETDURATION" in text or "#EXT-X-PART" in text:
                return True, "HTTP 200 (HLS)"
            if "#EXT-X-STREAM-INF" in text:
                variant_url = extract_first_hls_variant(text, final_url)
                if variant_url:
                    try:
                        v_code, _, _, _, v_data = fetch_probe(
                            variant_url, headers, ssl_ctx, read_bytes=4096, timeout=timeout
                        )
                        v_text = v_data.decode("utf-8", errors="ignore")
                        if v_code == 200 and "#EXTM3U" in v_text:
                            return True, "HTTP 200 (HLS Master+Media)"
                        return False, f"HLS Variant HTTP {v_code}"
                    except urllib.error.HTTPError as ve:
                        return False, f"HLS Variant HTTP {ve.code}"
                    except Exception as ve:
                        return False, f"HLS Variant Error ({type(ve).__name__})"
            return True, "HTTP 200 (HLS)"

        if has_mpegts_sync(data):
            return True, "HTTP 200 (MPEG-TS)"

        is_audio = (
            icy_header
            or any(k in ct for k in ("audio/", "mpeg", "aac", "ogg", "flac", "opus"))
            or b"ICY" in data[:16]
            or data[:3] == b"ID3"
            or data[:4] == b"OggS"
            or (len(data) >= 256 and data[0] == 0xFF and (data[1] & 0xE0) == 0xE0)
        )
        if is_audio:
            short_ct = ct.split(";")[0].strip() or "audio"
            return True, f"HTTP 200 (Radio/{short_ct})"

        short_ct = ct.split(";")[0].strip() or "unknown"
        return False, f"HTTP 200 (Unrecognized: {short_ct})"
    except urllib.error.HTTPError as e:
        return False, f"HTTP {e.code}"
    except Exception as e:
        return False, f"Error ({type(e).__name__})"


def normalize_channel_name(name: str) -> str:
    s = name.strip().lower()
    s = re.sub(r"\([^)]*\)|\[[^\]]*\]", " ", s)
    s = NON_ALNUM_RE.sub(" ", s)
    s = QUALITY_TAG_RE.sub(" ", s)
    return WS_RE.sub(" ", s).strip()


def normalize_epg_base(epg_id: str) -> str:
    return epg_id.strip().lower().split("@", 1)[0]


def fetch_iptv_org_index(
    ctx: ssl.SSLContext,
) -> tuple[dict[str, list[str]], dict[str, list[str]]]:
    by_id: dict[str, list[str]] = {}
    by_name: dict[str, list[str]] = {}

    def fetch_m3u(src_url: str) -> str:
        try:
            req = urllib.request.Request(src_url, headers={"User-Agent": USER_AGENT})
            with urllib.request.urlopen(req, timeout=10, context=ctx) as resp:
                if resp.getcode() == 200:
                    return resp.read(8 * 1024 * 1024).decode("utf-8", errors="ignore")
        except Exception:
            pass
        return ""

    with ThreadPoolExecutor(max_workers=5) as pool:
        texts = list(pool.map(fetch_m3u, IPTV_ORG_SOURCES))

    for text in texts:
        if not text:
            continue
        cur_tvg_id = ""
        cur_name = ""
        for raw_line in text.splitlines():
            line = raw_line.strip()
            if not line:
                continue
            if line.startswith("#EXTINF"):
                m_id = TVG_ID_RE.search(line)
                cur_tvg_id = m_id.group(1).strip() if m_id else ""
                cur_name = line.rsplit(",", 1)[-1].strip() if "," in line else ""
            elif not line.startswith("#"):
                if line.startswith(("http://", "https://")):
                    if cur_tvg_id:
                        eid_low = cur_tvg_id.lower()
                        by_id.setdefault(eid_low, [])
                        if line not in by_id[eid_low]:
                            by_id[eid_low].append(line)
                        ebase = normalize_epg_base(cur_tvg_id)
                        if ebase:
                            by_id.setdefault(ebase, [])
                            if line not in by_id[ebase]:
                                by_id[ebase].append(line)
                    if cur_name:
                        norm = normalize_channel_name(cur_name)
                        if len(norm) >= 2:
                            by_name.setdefault(norm, [])
                            if line not in by_name[norm]:
                                by_name[norm].append(line)
                cur_tvg_id = ""
                cur_name = ""
    return by_id, by_name


def find_verified_replacements(
    channels: list[dict],
    dead_indices: list[tuple[int, int, str]],
    ctx: ssl.SSLContext,
) -> list[dict]:
    if not dead_indices:
        return []

    by_id, by_name = fetch_iptv_org_index(ctx)
    if not by_id and not by_name:
        return []

    replacements: list[dict] = []
    for ch_idx, streak, fail_detail in dead_indices:
        ch = channels[ch_idx]
        known_urls = {ch.get("url", "").strip()}
        for b in ch.get("backupUrls") or []:
            if isinstance(b, str) and b.strip():
                known_urls.add(b.strip())

        candidates: list[str] = []
        epg_id = (ch.get("epgId") or "").strip()
        if epg_id:
            for key in (epg_id.lower(), normalize_epg_base(epg_id)):
                for cand in by_id.get(key, []):
                    if cand not in known_urls and cand not in candidates:
                        candidates.append(cand)

        norm_name = normalize_channel_name(ch.get("name", ""))
        if len(norm_name) >= 2:
            for cand in by_name.get(norm_name, []):
                if cand not in known_urls and cand not in candidates:
                    candidates.append(cand)

        # Prefer HTTPS candidates first
        candidates.sort(key=lambda u: (0 if u.startswith("https://") else 1))
        for cand_url in candidates[:MAX_CANDIDATES_PER_CHANNEL]:
            ok, verify_detail = check_stream_url(cand_url, ctx=ctx, timeout=CANDIDATE_TIMEOUT)
            if ok:
                replacements.append(
                    {
                        "index": ch_idx,
                        "displayIndex": ch_idx + 1,
                        "name": ch.get("name", ""),
                        "category": ch.get("category", ""),
                        "streak": streak,
                        "oldUrl": ch.get("url", ""),
                        "oldDetail": fail_detail,
                        "newUrl": cand_url,
                        "verifyDetail": verify_detail,
                    }
                )
                break
    return replacements


def channel_key(ch: dict) -> str:
    return f"{ch.get('name', '').strip()}|{ch.get('category', '').strip()}"


def load_previous_status(path: str) -> dict:
    if not os.path.exists(path):
        return {}
    try:
        with open(path, "r", encoding="utf-8") as f:
            data = json.load(f)
            return data if isinstance(data, dict) else {}
    except Exception:
        return {}


def main() -> int:
    parser = argparse.ArgumentParser(description="CurlyPlay Auto-Healing Playlist Health Check")
    parser.add_argument("--channels", default="channels.json", help="Path to channels.json")
    parser.add_argument("--status", default="health-status.json", help="Path to health-status.json")
    parser.add_argument(
        "--replacement-channels-out",
        default="",
        help="Optional output path for proposed replacement channels.json (for PR branch only)",
    )
    parser.add_argument(
        "--pr-body-out",
        default="",
        help="Optional output path for Markdown PR body summarizing verified dead-channel replacements",
    )
    parser.add_argument("--dry-run", action="store_true", help="Check streams without writing files")
    args = parser.parse_args()

    with open(args.channels, "r", encoding="utf-8") as f:
        raw = json.load(f)

    is_list_root = isinstance(raw, list)
    channels: list[dict] = raw if is_list_root else raw.get("channels", [])
    ssl_ctx = ssl.create_default_context()

    tasks: list[tuple[int, int, str, str, str | None, str | None]] = []
    for ch_idx, ch in enumerate(channels):
        ua = ch.get("userAgent")
        ref = ch.get("referer")
        tasks.append((ch_idx, 0, "Primary", ch["url"], ua, ref))
        for b_idx, b_url in enumerate(ch.get("backupUrls") or [], start=1):
            if isinstance(b_url, str) and b_url.strip():
                tasks.append((ch_idx, b_idx, f"Backup #{b_idx}", b_url.strip(), ua, ref))

    def run_task(task):
        ch_idx, role_idx, role_label, url, ua, ref = task
        ok, detail = check_stream_url(url, ua, ref, ssl_ctx)
        return ch_idx, role_idx, role_label, url, ok, detail

    with ThreadPoolExecutor(max_workers=MAX_WORKERS) as pool:
        stream_results = list(pool.map(run_task, tasks))

    by_channel: dict[int, list[tuple[int, str, str, bool, str]]] = {}
    for ch_idx, role_idx, role_label, url, ok, detail in stream_results:
        by_channel.setdefault(ch_idx, []).append((role_idx, role_label, url, ok, detail))
    for entries in by_channel.values():
        entries.sort(key=lambda x: x[0])

    prev_status = load_previous_status(args.status)
    prev_channels = prev_status.get("channels", {}) if isinstance(prev_status.get("channels"), dict) else {}

    now_iso = datetime.now(timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ")
    auto_healed: list[dict] = []
    chronic_offline: list[dict] = []
    dead_for_replacement: list[tuple[int, int, str]] = []
    new_status_channels: dict[str, dict] = {}
    channels_online = 0
    channels_mutated = False

    for ch_idx, ch in enumerate(channels):
        entries = by_channel.get(ch_idx, [])
        if not entries:
            continue

        _, _, primary_url, primary_ok, primary_detail = entries[0]
        backups = entries[1:]
        working_backup = next((b for b in backups if b[3]), None)

        effective_ok = primary_ok
        effective_detail = primary_detail

        if not primary_ok and working_backup is not None:
            promoted_url = working_backup[2]
            existing_backups = [
                u.strip() for u in (ch.get("backupUrls") or []) if isinstance(u, str) and u.strip()
            ]
            rebuilt_backups = [u for u in existing_backups if u != promoted_url and u != primary_url]
            rebuilt_backups.append(primary_url)

            ch["url"] = promoted_url
            ch["backupUrls"] = rebuilt_backups
            channels_mutated = True
            effective_ok = True
            effective_detail = f"Auto-healed via {working_backup[1]} ({working_backup[4]})"
            auto_healed.append(
                {
                    "index": ch_idx + 1,
                    "name": ch.get("name", ""),
                    "category": ch.get("category", ""),
                    "oldUrl": primary_url,
                    "newUrl": promoted_url,
                    "reason": primary_detail,
                }
            )

        key = channel_key(ch)
        prev_entry = prev_channels.get(key, {})
        prev_fails = int(prev_entry.get("consecutiveFailures", 0)) if isinstance(prev_entry, dict) else 0

        if effective_ok:
            channels_online += 1
            consec_fails = 0
        else:
            consec_fails = prev_fails + 1
            if consec_fails >= 2:
                chronic_offline.append(
                    {
                        "index": ch_idx + 1,
                        "name": ch.get("name", ""),
                        "category": ch.get("category", ""),
                        "url": ch.get("url", ""),
                        "consecutiveFailures": consec_fails,
                        "detail": effective_detail,
                    }
                )
            if consec_fails >= DEAD_STREAK_FOR_PR:
                dead_for_replacement.append((ch_idx, consec_fails, effective_detail))

        new_status_channels[key] = {
            "name": ch.get("name", ""),
            "category": ch.get("category", ""),
            "url": ch.get("url", ""),
            "online": effective_ok,
            "consecutiveFailures": consec_fails,
            "detail": effective_detail,
            "lastCheckedUtc": now_iso,
        }

    # Search & live-verify replacements for channels offline 3+ consecutive runs
    verified_replacements: list[dict] = []
    if dead_for_replacement and (args.replacement_channels_out or args.pr_body_out):
        verified_replacements = find_verified_replacements(channels, dead_for_replacement, ssl_ctx)

    total_channels = len(channels)
    offline_channels = total_channels - channels_online
    online_pct = (channels_online / total_channels * 100.0) if total_channels else 0.0
    streams_online = sum(1 for r in stream_results if r[4])

    status_payload = {
        "lastRunUtc": now_iso,
        "summary": {
            "totalChannels": total_channels,
            "onlineChannels": channels_online,
            "offlineChannels": offline_channels,
            "autoHealed": len(auto_healed),
            "chronicOffline": len(chronic_offline),
            "verifiedReplacementCandidates": len(verified_replacements),
            "onlinePercent": round(online_pct, 1),
        },
        "channels": new_status_channels,
    }

    def esc(val: str) -> str:
        return val.replace("|", "\\|").replace("\n", " ")

    if not args.dry_run:
        if channels_mutated:
            with open(args.channels, "w", encoding="utf-8") as cf:
                json.dump(raw, cf, ensure_ascii=False, indent=2)
                cf.write("\n")
        with open(args.status, "w", encoding="utf-8") as sf:
            json.dump(status_payload, sf, ensure_ascii=False, indent=2)
            sf.write("\n")

        if verified_replacements and args.replacement_channels_out:
            proposed_raw = copy.deepcopy(raw)
            proposed_channels = proposed_raw if is_list_root else proposed_raw.get("channels", [])
            for rep in verified_replacements:
                target_ch = proposed_channels[rep["index"]]
                old_url = target_ch.get("url", "").strip()
                new_url = rep["newUrl"]
                backups = [
                    u.strip() for u in (target_ch.get("backupUrls") or []) if isinstance(u, str) and u.strip()
                ]
                backups = [u for u in backups if u != new_url]
                if old_url and old_url != new_url and old_url not in backups:
                    backups.append(old_url)
                target_ch["url"] = new_url
                if backups:
                    target_ch["backupUrls"] = backups
            with open(args.replacement_channels_out, "w", encoding="utf-8") as rf:
                json.dump(proposed_raw, rf, ensure_ascii=False, indent=2)
                rf.write("\n")

        if verified_replacements and args.pr_body_out:
            pr_lines = [
                "## CurlyPlay Automated Dead-Channel Replacement Proposal",
                "",
                f"Detected **{len(verified_replacements)}** channel(s) offline for **{DEAD_STREAK_FOR_PR}+ consecutive health checks** with no working `backupUrls`, and live-verified replacement streams from `iptv-org` (6s timeout).",
                "",
                "Please review the proposed URL updates below before merging into `main`:",
                "",
                "| # | Channel | Category | Fail Streak | Old Dead URL | Live-Verified Replacement | Probe |",
                "|---:|---|---|---:|---|---|---|",
            ]
            for rep in verified_replacements:
                pr_lines.append(
                    f"| {rep['displayIndex']} | {esc(rep['name'])} | {esc(rep['category'])} | "
                    f"{rep['streak']} | `{esc(rep['oldUrl'])}` ({esc(rep['oldDetail'])}) | "
                    f"`{esc(rep['newUrl'])}` | {esc(rep['verifyDetail'])} |"
                )
            pr_lines.extend(["", f"_Generated automatically at `{now_iso}`._", ""])
            with open(args.pr_body_out, "w", encoding="utf-8") as pf:
                pf.write("\n".join(pr_lines))

    lines = [
        "## CurlyPlay Auto-Healing Playlist Health Check",
        "",
        f"- **Overall Online Rate:** **{online_pct:.1f}%** ({channels_online}/{total_channels} channels online, {offline_channels} offline)",
        f"- **Total Streams Probed:** {len(stream_results)} ({streams_online} online / {len(stream_results) - streams_online} offline)",
        f"- **Auto-Healed Channels:** {len(auto_healed)}",
        f"- **Offline 2+ Consecutive Runs:** {len(chronic_offline)}",
        f"- **Verified PR Replacement Candidates (3+ Fails):** {len(verified_replacements)}",
        f"- **Checked (UTC):** `{now_iso}`",
        "",
    ]

    lines.append("### Auto-Healed Channels")
    if auto_healed:
        lines.extend(
            [
                "| # | Channel | Category | Failed Primary | Promoted Backup |",
                "|---:|---|---|---|---|",
            ]
        )
        for item in auto_healed:
            lines.append(
                f"| {item['index']} | {esc(item['name'])} | {esc(item['category'])} | "
                f"`{esc(item['oldUrl'])}` ({esc(item['reason'])}) | `{esc(item['newUrl'])}` |"
            )
    else:
        lines.append("_No channels required auto-healing during this run._")
    lines.append("")

    if verified_replacements:
        lines.append("### Dead-Channel Replacement Candidates (PR Branch)")
        lines.extend(
            [
                "| # | Channel | Category | Streak | Verified Replacement | Probe |",
                "|---:|---|---|---:|---|---|",
            ]
        )
        for rep in verified_replacements:
            lines.append(
                f"| {rep['displayIndex']} | {esc(rep['name'])} | {esc(rep['category'])} | "
                f"{rep['streak']} | `{esc(rep['newUrl'])}` | {esc(rep['verifyDetail'])} |"
            )
        lines.append("")

    lines.append("### Channels Offline 2+ Consecutive Runs")
    if chronic_offline:
        lines.extend(
            [
                "| # | Channel | Category | Consecutive Fails | Detail | URL |",
                "|---:|---|---|---:|---|---|",
            ]
        )
        for item in chronic_offline:
            lines.append(
                f"| {item['index']} | {esc(item['name'])} | {esc(item['category'])} | "
                f"{item['consecutiveFailures']} | {esc(item['detail'])} | `{esc(item['url'])}` |"
            )
    else:
        lines.append("_No channels have failed 2 or more consecutive runs._")
    lines.append("")

    lines.extend(
        [
            "<details>",
            f"<summary>Full Stream Probe Table ({len(stream_results)} streams)</summary>",
            "",
            "| # | Channel | Category | Stream | Status | Detail |",
            "|---:|---|---|---|---|---|",
        ]
    )
    for ch_idx, role_idx, role_label, _, ok, detail in stream_results:
        ch = channels[ch_idx]
        badge = "Online" if ok else "Offline"
        lines.append(
            f"| {ch_idx + 1} | {esc(ch.get('name', ''))} | {esc(ch.get('category', ''))} | "
            f"{esc(role_label)} | {badge} | {esc(detail)} |"
        )
    lines.extend(["", "</details>", ""])

    summary_md = "\n".join(lines)
    print(summary_md)

    summary_path = os.environ.get("GITHUB_STEP_SUMMARY")
    if summary_path:
        with open(summary_path, "a", encoding="utf-8") as sf:
            sf.write(summary_md)

    return 0


if __name__ == "__main__":
    raise SystemExit(main())
