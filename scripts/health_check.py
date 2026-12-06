#!/usr/bin/env python3
"""
CurlyPlay Auto-Healing Playlist Health Check (v2.5.0)

Tests every channel's primary URL and all backupUrls in channels.json
(8s timeout; verifies HLS #EXTM3U + media playlist, MPEG-TS 188-byte sync,
or live radio ICY/audio streams).

Auto-Heal:
  When a channel's primary URL is offline and a backup URL is online,
  promotes the working backup URL to primary `url` and moves the failed
  primary URL to the end of `backupUrls`.

Persistence & Reporting:
  - Tracks consecutive failure counts per channel in health-status.json.
  - Writes a Markdown summary to $GITHUB_STEP_SUMMARY highlighting:
      (a) Auto-Healed channels
      (b) Channels offline 2+ consecutive runs
      (c) Overall online percentage

Standard library only — zero external dependencies required.
"""

from __future__ import annotations

import argparse
import json
import os
import ssl
import urllib.error
import urllib.parse
import urllib.request
from concurrent.futures import ThreadPoolExecutor
from datetime import datetime, timezone

TIMEOUT = 8
USER_AGENT = "CurlyPlay/2.5 (Android TV; ExoPlayer)"
MAX_WORKERS = 14


def has_mpegts_sync(data: bytes) -> bool:
    if len(data) < 564:
        return False
    # Check standard start at offset 0 or shifted sync within first 188 bytes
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


def fetch_probe(url: str, headers: dict[str, str], ctx: ssl.SSLContext, read_bytes: int = 4096):
    req = urllib.request.Request(url, headers=headers)
    with urllib.request.urlopen(req, timeout=TIMEOUT, context=ctx) as resp:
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
        code, final_url, ct, icy_header, data = fetch_probe(url, headers, ssl_ctx)
        if code != 200:
            return False, f"HTTP {code}"

        text = data.decode("utf-8", errors="ignore")
        if "#EXTM3U" in text:
            # Verify media playlist directly or probe first variant of master playlist
            if "#EXTINF" in text or "#EXT-X-TARGETDURATION" in text or "#EXT-X-PART" in text:
                return True, "HTTP 200 (HLS)"
            if "#EXT-X-STREAM-INF" in text:
                variant_url = extract_first_hls_variant(text, final_url)
                if variant_url:
                    try:
                        v_code, _, _, _, v_data = fetch_probe(variant_url, headers, ssl_ctx, read_bytes=4096)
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
    parser.add_argument("--dry-run", action="store_true", help="Check streams without writing files")
    args = parser.parse_args()

    with open(args.channels, "r", encoding="utf-8") as f:
        raw = json.load(f)

    is_list_root = isinstance(raw, list)
    channels: list[dict] = raw if is_list_root else raw.get("channels", [])
    ssl_ctx = ssl.create_default_context()

    # Build stream check tasks: (channel_idx, role_idx, role_label, url, ua, ref)
    # role_idx == 0 is primary, >= 1 is backup index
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
            # Auto-heal: promote first working backup to primary and move failed primary to end of backupUrls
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

        new_status_channels[key] = {
            "name": ch.get("name", ""),
            "category": ch.get("category", ""),
            "url": ch.get("url", ""),
            "online": effective_ok,
            "consecutiveFailures": consec_fails,
            "detail": effective_detail,
            "lastCheckedUtc": now_iso,
        }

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
            "onlinePercent": round(online_pct, 1),
        },
        "channels": new_status_channels,
    }

    if not args.dry_run:
        if channels_mutated:
            with open(args.channels, "w", encoding="utf-8") as cf:
                json.dump(raw, cf, ensure_ascii=False, indent=2)
                cf.write("\n")
        with open(args.status, "w", encoding="utf-8") as sf:
            json.dump(status_payload, sf, ensure_ascii=False, indent=2)
            sf.write("\n")

    def esc(val: str) -> str:
        return val.replace("|", "\\|").replace("\n", " ")

    lines = [
        "## CurlyPlay Auto-Healing Playlist Health Check",
        "",
        f"- **Overall Online Rate:** **{online_pct:.1f}%** ({channels_online}/{total_channels} channels online, {offline_channels} offline)",
        f"- **Total Streams Probed:** {len(stream_results)} ({streams_online} online / {len(stream_results) - streams_online} offline)",
        f"- **Auto-Healed Channels:** {len(auto_healed)}",
        f"- **Offline 2+ Consecutive Runs:** {len(chronic_offline)}",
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
