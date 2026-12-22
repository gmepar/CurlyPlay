#!/usr/bin/env python3
"""
CurlyPlay Auto-Healing Playlist Health Check & Dead-Channel Replacement Finder (v3.2.0)

Tests every channel's primary URL and all backupUrls in channels.json
(8s timeout; verifies HLS #EXTM3U + media playlist + live advancement + anti-stub
static-ad/placeholder loop detection, MPEG-TS 188-byte sync, or live radio ICY/audio).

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
import hashlib
import json
import os
import re
import shutil
import ssl
import subprocess
import tempfile
import threading
import time
import urllib.error
import urllib.parse
import urllib.request
from concurrent.futures import ThreadPoolExecutor
from datetime import datetime, timezone

TIMEOUT = 8
CANDIDATE_TIMEOUT = 6
USER_AGENT = "Mozilla/5.0 (Linux; Android 9; Android TV) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36"
MAX_WORKERS = 30
FFMPEG_CONCURRENCY = 8
DEAD_STREAK_FOR_PR = 3
MAX_CANDIDATES_PER_CHANNEL = 5
STUB_SAMPLE_DELAY_SEC = 5.5
MIN_LIVE_VIDEO_KBPS = 75
MPEGTS_MIN_SUSTAINED_BYTES = 24 * 1024
MPEGTS_MAX_READ_SEC = 3.0
DEFAULT_MAX_READ_SEC = 6.0

STUB_URL_RE = re.compile(
    r"(?:/blocked/|blocked\.m3u8|zaglushk|placeholder|stub|geo[_-]?block|"
    r"no[_-]?signal|promo[_-]?loop|ad[_-]?loop|/ad/|ban\.m3u8|error\.m3u8|"
    r"offline\.m3u8|unavailable|suspend)",
    re.IGNORECASE,
)
MEDIA_SEQ_RE = re.compile(r"#EXT-X-MEDIA-SEQUENCE:(\d+)")
EXTINF_RE = re.compile(r"#EXTINF:([\d.]+)")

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


def _find_ffmpeg_exe() -> str | None:
    exe = shutil.which("ffmpeg")
    if exe:
        return exe
    try:
        import imageio_ffmpeg  # type: ignore
        return imageio_ffmpeg.get_ffmpeg_exe()
    except Exception:
        return None


FFMPEG_EXE = _find_ffmpeg_exe()
_FFMPEG_SEM = threading.Semaphore(FFMPEG_CONCURRENCY)


def _decode_rgb_frame(ts_path: str, seek_sec: float = 0.0) -> bytes:
    cmd = [FFMPEG_EXE, "-v", "error"]
    if seek_sec > 0.0:
        cmd.extend(["-ss", f"{seek_sec:.1f}"])
    cmd.extend([
        "-i", ts_path,
        "-frames:v", "1",
        "-vf", "scale=160:90",
        "-f", "rawvideo",
        "-pix_fmt", "rgb24",
        "pipe:1",
    ])
    with _FFMPEG_SEM:
        proc = subprocess.run(cmd, stdout=subprocess.PIPE, stderr=subprocess.DEVNULL, timeout=8)
    return proc.stdout


def _frame_variance(raw: bytes) -> float:
    r_vals, g_vals, b_vals = [], [], []
    for y in range(6, 84, 3):
        row_off = y * 160 * 3
        for x in range(8, 152, 4):
            off = row_off + x * 3
            r_vals.append(raw[off])
            g_vals.append(raw[off + 1])
            b_vals.append(raw[off + 2])
    n = len(r_vals)
    mr, mg, mb = sum(r_vals) / n, sum(g_vals) / n, sum(b_vals) / n
    return (
        sum((v - mr) ** 2 for v in r_vals)
        + sum((v - mg) ** 2 for v in g_vals)
        + sum((v - mb) ** 2 for v in b_vals)
    ) / (3.0 * n)


def detect_visual_test_pattern(segment_bytes: bytes) -> tuple[bool, str]:
    """
    Optional fast visual guard (requires ffmpeg on PATH or imageio_ffmpeg).
    Decodes a scaled 160x90 RGB24 frame directly into memory (43.2 KB, zero PIL dependency)
    and flags SMPTE/EBU vertical rainbow color bars or sustained solid black/blue screens
    (double-checking at +2s to avoid false positives on brief commercial fade-to-black cuts).
    Returns (is_bad_pattern, reason).
    """
    if not FFMPEG_EXE or len(segment_bytes) < 4096:
        return False, ""
    ts_path: str | None = None
    try:
        with tempfile.NamedTemporaryFile(suffix=".ts", delete=False) as tf:
            tf.write(segment_bytes)
            ts_path = tf.name
        raw = _decode_rgb_frame(ts_path, seek_sec=0.0)
        if len(raw) < 160 * 90 * 3:
            return False, ""

        # 1. Check solid / blank screen variance across center region (confirm at +2s to ignore fades)
        var = _frame_variance(raw)
        if var < 25.0:
            raw2 = _decode_rgb_frame(ts_path, seek_sec=2.0)
            if len(raw2) >= 160 * 90 * 3:
                var2 = _frame_variance(raw2)
                if var2 < 25.0:
                    return True, f"Stub/Solid Blank Screen (var={var:.1f}/{var2:.1f})"
                raw = raw2
            else:
                return True, f"Stub/Solid Blank Screen (var={var:.1f})"

        # 2. Check SMPTE/EBU vertical rainbow color bars (low vertical variance, high horizontal jump)
        col_vert_vars: list[float] = []
        col_means: list[tuple[float, float, float]] = []
        saturated_cols = 0
        for x in range(10, 150, 4):
            cr, cg, cb = [], [], []
            for y in range(10, 52, 2):
                off = (y * 160 + x) * 3
                cr.append(raw[off])
                cg.append(raw[off + 1])
                cb.append(raw[off + 2])
            m_r = sum(cr) / len(cr)
            m_g = sum(cg) / len(cg)
            m_b = sum(cb) / len(cb)
            col_means.append((m_r, m_g, m_b))
            vv = (
                sum((u - m_r) ** 2 for u in cr)
                + sum((u - m_g) ** 2 for u in cg)
                + sum((u - m_b) ** 2 for u in cb)
            ) / (3.0 * len(cr))
            col_vert_vars.append(vv)
            if max(m_r, m_g, m_b) - min(m_r, m_g, m_b) > 110.0:
                saturated_cols += 1

        sorted_vv = sorted(col_vert_vars)
        median_vv = sorted_vv[len(sorted_vv) // 2]
        p75_vv = sorted_vv[int(len(sorted_vv) * 0.75)]
        hmr = sum(c[0] for c in col_means) / len(col_means)
        hmg = sum(c[1] for c in col_means) / len(col_means)
        hmb = sum(c[2] for c in col_means) / len(col_means)
        horiz_var = (
            sum((c[0] - hmr) ** 2 + (c[1] - hmg) ** 2 + (c[2] - hmb) ** 2 for c in col_means)
            / (3.0 * len(col_means))
        )
        sharp_jumps = 0
        for i in range(1, len(col_means)):
            diff = (
                abs(col_means[i][0] - col_means[i - 1][0])
                + abs(col_means[i][1] - col_means[i - 1][1])
                + abs(col_means[i][2] - col_means[i - 1][2])
            )
            if diff > 110.0:
                sharp_jumps += 1

        if (
            median_vv < 35.0
            and p75_vv < 120.0
            and horiz_var > 1800.0
            and saturated_cols >= 12
            and sharp_jumps >= 4
        ):
            return True, "Stub/SMPTE Color Bars Test Pattern"
    except Exception:
        return False, ""
    finally:
        if ts_path:
            try:
                os.unlink(ts_path)
            except OSError:
                pass
    return False, ""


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
    variants: list[tuple[int, str]] = []
    pending_bw: int | None = None
    for ln in lines:
        if ln.startswith("#EXT-X-STREAM-INF"):
            m = re.search(r"BANDWIDTH=(\d+)", ln)
            pending_bw = int(m.group(1)) if m else 0
            continue
        if pending_bw is not None and not ln.startswith("#"):
            variants.append((pending_bw, urllib.parse.urljoin(base_url, ln)))
            pending_bw = None
    if not variants:
        return None
    variants.sort(key=lambda item: item[0])
    # Prefer a standard 500kbps-4Mbps rendition for fast, reliable probing
    for bw, uri in variants:
        if 500_000 <= bw <= 4_000_000:
            return uri
    return variants[0][1]


def fetch_probe(
    url: str,
    headers: dict[str, str],
    ctx: ssl.SSLContext,
    read_bytes: int = 4096,
    timeout: int = TIMEOUT,
    max_read_sec: float = DEFAULT_MAX_READ_SEC,
):
    req = urllib.request.Request(url, headers=headers)
    with urllib.request.urlopen(req, timeout=timeout, context=ctx) as resp:
        code = resp.getcode()
        final_url = resp.geturl()
        ct = (resp.headers.get("Content-Type") or "").lower()
        icy_header = any(k.lower().startswith("icy-") for k in resp.headers.keys())
        deadline = time.monotonic() + (max_read_sec if max_read_sec > 0.0 else float(timeout))
        chunks: list[bytes] = []
        total = 0
        while total < read_bytes and time.monotonic() < deadline:
            chunk = resp.read(min(16384, read_bytes - total))
            if not chunk:
                break
            chunks.append(chunk)
            total += len(chunk)
        data = b"".join(chunks)
        return code, final_url, ct, icy_header, data


def extract_hls_segments(playlist_text: str) -> list[str]:
    return [
        ln.strip()
        for ln in playlist_text.splitlines()
        if ln.strip() and not ln.strip().startswith("#")
    ]


def verify_hls_live_not_stub(
    media_url: str,
    media_text: str,
    headers: dict[str, str],
    ssl_ctx: ssl.SSLContext,
    timeout: int,
    deep_stub_check: bool = True,
    is_audio_only: bool = False,
) -> tuple[bool, str]:
    if STUB_URL_RE.search(media_url):
        return False, "Stub/Blocked Redirect URL"
    # Only flag genuine DRM / encrypted HLS — ignore #EXT-X-KEY:METHOD=NONE (clear streams)
    if re.search(r"#EXT-X-KEY:[^\r\n]*METHOD=(?!NONE\b)", media_text, re.IGNORECASE):
        return False, "DRM/Encrypted HLS (#EXT-X-KEY)"
    if "#EXT-X-ENDLIST" in media_text:
        return False, "Stub/VOD Loop (#EXT-X-ENDLIST on live channel)"

    segs1 = extract_hls_segments(media_text)
    if not segs1:
        return False, "HLS Empty Media Playlist"
    if any(STUB_URL_RE.search(s) for s in segs1):
        return False, "Stub/Blocked Segment URI"

    if not deep_stub_check:
        return True, "HTTP 200 (HLS)"

    seq1_m = MEDIA_SEQ_RE.search(media_text)
    seq1 = int(seq1_m.group(1)) if seq1_m else -1
    durs = [float(m) for m in EXTINF_RE.findall(media_text)]
    avg_dur = (sum(durs) / len(durs)) if durs else 6.0

    seg1_url = urllib.parse.urljoin(media_url, segs1[-1])
    if STUB_URL_RE.search(seg1_url):
        return False, "Stub/Blocked Segment URL"
    try:
        s1_code, s1_final, _, _, s1_data = fetch_probe(
            seg1_url, headers, ssl_ctx, read_bytes=524288, timeout=timeout
        )
    except urllib.error.HTTPError as se:
        return False, f"HLS Segment HTTP {se.code}"
    except Exception as se:
        return False, f"HLS Segment Error ({type(se).__name__})"

    if s1_code != 200 or len(s1_data) < 1024:
        return False, f"HLS Segment Invalid ({s1_code}, {len(s1_data)}B)"
    if STUB_URL_RE.search(s1_final):
        return False, "Stub/Blocked Segment Redirect"

    h1 = hashlib.sha256(s1_data).hexdigest()[:16]
    # Measure 2nd sample after ~5.5-8.5s to detect frozen static-ad ("заглушка") loops
    wait_sec = max(STUB_SAMPLE_DELAY_SEC, min(avg_dur + 0.5, 8.5))
    time.sleep(wait_sec)

    c2, fu2, d2 = 0, media_url, b""
    last_pe2: Exception | None = None
    for poll_try in range(2):
        try:
            c2, fu2, _, _, d2 = fetch_probe(
                media_url, headers, ssl_ctx, read_bytes=65536, timeout=timeout
            )
            last_pe2 = None
            break
        except Exception as pe2:
            last_pe2 = pe2
            if poll_try == 0:
                time.sleep(1.0)
    if last_pe2 is not None:
        # Short-lived / dropping stream failed twice on Poll #2 -> flag offline
        return False, f"HLS Stalled/Dropped on Poll #2 ({type(last_pe2).__name__})"

    if c2 != 200:
        return False, f"HLS Poll #2 HTTP {c2}"
    if STUB_URL_RE.search(fu2):
        return False, "Stub/Blocked Redirect on Poll #2"

    text2 = d2.decode("utf-8", errors="ignore")
    if "#EXT-X-ENDLIST" in text2:
        return False, "Stub/VOD Loop (#EXT-X-ENDLIST)"

    seq2_m = MEDIA_SEQ_RE.search(text2)
    seq2 = int(seq2_m.group(1)) if seq2_m else -1
    segs2 = extract_hls_segments(text2)
    if not segs2:
        return False, "HLS Empty Poll #2"

    # If seq did not advance yet (e.g. 10-12s segments), verify a 3rd refresh before declaring frozen
    if seq1 >= 0 and seq1 == seq2 and segs1[-1] == segs2[-1]:
        time.sleep(min(max(avg_dur * 0.7, 4.5), 7.0))
        try:
            c3, fu3, _, _, d3 = fetch_probe(
                media_url, headers, ssl_ctx, read_bytes=65536, timeout=timeout
            )
            if c3 == 200 and not STUB_URL_RE.search(fu3):
                text3 = d3.decode("utf-8", errors="ignore")
                seq3_m = MEDIA_SEQ_RE.search(text3)
                seq3 = int(seq3_m.group(1)) if seq3_m else seq2
                segs3 = extract_hls_segments(text3)
                if segs3:
                    seq2 = seq3
                    segs2 = segs3
        except Exception as pe3:
            return False, f"HLS Stalled/Dropped on Poll #3 ({type(pe3).__name__})"

    h2 = ""
    s2_len = len(s1_data)
    if segs2[-1] != segs1[-1]:
        try:
            s2_url = urllib.parse.urljoin(media_url, segs2[-1])
            _, _, _, _, s2_data = fetch_probe(
                s2_url, headers, ssl_ctx, read_bytes=524288, timeout=timeout
            )
            s2_len = len(s2_data)
            h2 = hashlib.sha256(s2_data).hexdigest()[:16]
        except Exception:
            h2 = ""
    else:
        h2 = h1

    if seq1 >= 0 and seq1 == seq2 and segs1[-1] == segs2[-1]:
        return False, f"Stub/Frozen Static Loop (seq={seq1} unchanged after {wait_sec:.1f}s)"

    if h2 and h1 == h2:
        return False, "Stub/Identical Segment Loop (repeated SHA-256)"

    # Static placeholder image re-encoded at ultra-low bitrate (< 75 kbps) — skip for audio-only radio HLS
    # Only evaluate bitrate when segments finished downloading cleanly (well below the 512 KB cap)
    is_audio_track = is_audio_only or ("/tracks-a" in media_url.lower())
    if not is_audio_track and 0 < len(s1_data) < 400_000 and 0 < s2_len < 400_000 and 2.0 <= avg_dur <= 10.0:
        est_kbps = int(((len(s1_data) + s2_len) / 2.0) * 8.0 / avg_dur / 1000.0)
        if est_kbps < MIN_LIVE_VIDEO_KBPS:
            return False, f"Stub/Static Image Bitrate (~{est_kbps} kbps)"

    # Optional 1-frame visual check (SMPTE vertical rainbow bars / solid blank test screen)
    if not is_audio_track and FFMPEG_EXE:
        is_bad_visual, visual_reason = detect_visual_test_pattern(s1_data)
        if is_bad_visual:
            return False, visual_reason

    return True, f"HTTP 200 (HLS Live seq {seq1}->{seq2})"


def check_stream_url(
    url: str,
    user_agent: str | None = None,
    referer: str | None = None,
    ctx: ssl.SSLContext | None = None,
    timeout: int = TIMEOUT,
    deep_stub_check: bool = True,
    is_audio_only: bool = False,
) -> tuple[bool, str]:
    ssl_ctx = ctx or ssl.create_default_context()
    headers = {
        "User-Agent": user_agent or USER_AGENT,
        "Icy-MetaData": "0",
        "Accept": "*/*",
        "Connection": "keep-alive",
    }
    if referer:
        headers["Referer"] = referer

    try:
        code, final_url, ct, icy_header, data = fetch_probe(
            url, headers, ssl_ctx, read_bytes=65536, timeout=timeout, max_read_sec=MPEGTS_MAX_READ_SEC
        )
        if code != 200:
            return False, f"HTTP {code}"
        if STUB_URL_RE.search(final_url):
            return False, "Stub/Blocked Redirect URL"

        text = data.decode("utf-8", errors="ignore")
        if "#EXTM3U" in text:
            if "#EXTINF" in text or "#EXT-X-TARGETDURATION" in text or "#EXT-X-PART" in text:
                return verify_hls_live_not_stub(
                    final_url, text, headers, ssl_ctx, timeout, deep_stub_check, is_audio_only
                )
            if "#EXT-X-STREAM-INF" in text:
                variant_url = extract_first_hls_variant(text, final_url)
                if variant_url:
                    if STUB_URL_RE.search(variant_url):
                        return False, "Stub/Blocked Variant URL"
                    try:
                        v_code, v_final, _, _, v_data = fetch_probe(
                            variant_url, headers, ssl_ctx, read_bytes=65536, timeout=timeout
                        )
                        v_text = v_data.decode("utf-8", errors="ignore")
                        if v_code == 200 and "#EXTM3U" in v_text:
                            return verify_hls_live_not_stub(
                                v_final, v_text, headers, ssl_ctx, timeout, deep_stub_check, is_audio_only
                            )
                        return False, f"HLS Variant HTTP {v_code}"
                    except urllib.error.HTTPError as ve:
                        return False, f"HLS Variant HTTP {ve.code}"
                    except Exception as ve:
                        return False, f"HLS Variant Error ({type(ve).__name__})"
            return False, "HLS Unrecognized Manifest"

        if has_mpegts_sync(data):
            if len(data) < MPEGTS_MIN_SUSTAINED_BYTES:
                return False, f"MPEG-TS Stalled ({len(data)}B)"
            return True, f"HTTP 200 (MPEG-TS {len(data) // 1024}KB)"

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

    tasks: list[tuple[int, int, str, str, str | None, str | None, bool]] = []
    for ch_idx, ch in enumerate(channels):
        ua = ch.get("userAgent")
        ref = ch.get("referer")
        is_radio = (ch.get("category") or "").strip() == "რადიო"
        tasks.append((ch_idx, 0, "Primary", ch["url"], ua, ref, is_radio))
        for b_idx, b_url in enumerate(ch.get("backupUrls") or [], start=1):
            if isinstance(b_url, str) and b_url.strip():
                tasks.append((ch_idx, b_idx, f"Backup #{b_idx}", b_url.strip(), ua, ref, is_radio))

    # Spread tasks round-robin across hostnames so CDNs (e.g. lotus.stingray.com, smotrim.ru)
    # are never hit by a burst of 15 simultaneous probes in the same millisecond.
    host_buckets: dict[str, list[tuple[int, int, str, str, str | None, str | None, bool]]] = {}
    for t in tasks:
        host = (urllib.parse.urlparse(t[3]).hostname or "").lower()
        host_buckets.setdefault(host, []).append(t)
    spread_tasks: list[tuple[int, int, str, str, str | None, str | None, bool]] = []
    bucket_lists = list(host_buckets.values())
    idx_in_bucket = 0
    while len(spread_tasks) < len(tasks):
        for bl in bucket_lists:
            if idx_in_bucket < len(bl):
                spread_tasks.append(bl[idx_in_bucket])
        idx_in_bucket += 1

    def run_task(task):
        ch_idx, role_idx, role_label, url, ua, ref, is_radio = task
        ok, detail = check_stream_url(url, ua, ref, ssl_ctx, is_audio_only=is_radio)
        if not ok and ("TimeoutError" in detail or "URLError" in detail):
            time.sleep(1.5)
            ok, detail = check_stream_url(url, ua, ref, ssl_ctx, is_audio_only=is_radio)
        return ch_idx, role_idx, role_label, url, ok, detail

    with ThreadPoolExecutor(max_workers=MAX_WORKERS) as pool:
        stream_results = list(pool.map(run_task, spread_tasks))
    stream_results.sort(key=lambda r: (r[0], r[1]))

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
        try:
            verified_replacements = find_verified_replacements(channels, dead_for_replacement, ssl_ctx)
        except Exception as exc:
            print(f"::warning::Replacement candidate discovery skipped due to error: {exc}", file=sys.stderr)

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

    min_probed_streams = 50
    min_healthy_online_pct = 75.0
    if len(stream_results) < min_probed_streams or online_pct < min_healthy_online_pct:
        err_msg = (
            f"Critical health drop: online rate {online_pct:.1f}% "
            f"({channels_online}/{total_channels} channels, {len(stream_results)} streams probed; "
            f"threshold >= {min_healthy_online_pct:.0f}% and >= {min_probed_streams} streams)."
        )
        print(f"::error::{err_msg}", file=sys.stderr)
        if summary_path:
            with open(summary_path, "a", encoding="utf-8") as sf:
                sf.write(f"\n> **Error:** {err_msg}\n")
        return 1

    return 0


if __name__ == "__main__":
    raise SystemExit(main())
