#!/usr/bin/env python3
"""
Generate the CurlyPlay GitHub Pages live status dashboard (docs/index.html).

Reads:
  - version.json (current release version, release notes, APK download URL)
  - channels.json (built-in channel catalog — strictly read-only)
  - epg.xml.gz (optional personal XMLTV EPG to compute exact EPG coverage)
  - health-status.json (optional weekly health check report)

Outputs a zero-dependency, responsive dark Georgian static dashboard at docs/index.html
with an embedded snapshot plus optional live refresh of health-status.json in the browser.
"""
from __future__ import annotations

import argparse
import datetime as dt
import gzip
import json
import shutil
import sys
import xml.etree.ElementTree as ET
from pathlib import Path
from typing import Any


DEFAULT_APK_URL = "https://github.com/gmepar/CurlyPlay/releases/download/latest/CurlyPlay-release.apk"
SHORT_DOWNLOAD_URL = "https://gmepar.github.io/CurlyPlay/dl.html"
SHORT_DOWNLOAD_DISPLAY = "gmepar.github.io/CurlyPlay/dl.html"
# Optional AFTVnews Downloader 6-digit short code (populate once registered on aftvnews.com/downloader)
DOWNLOADER_CODE = ""
LIVE_HEALTH_RAW_URL = "https://raw.githubusercontent.com/gmepar/CurlyPlay/main/health-status.json"


# ---------------------------------------------------------------------------
# Pure-Python ISO/IEC 18004 QR Code (Version 4-M, Byte Mode, up to 62 bytes)
# Generates crisp offline inline SVG with zero third-party dependencies.
# ---------------------------------------------------------------------------
def _gf_mul(a: int, b: int) -> int:
    res = 0
    for _ in range(8):
        if b & 1:
            res ^= a
        hi = a & 0x80
        a = (a << 1) & 0xFF
        if hi:
            a ^= 0x1D
        b >>= 1
    return res


def _rs_generator(degree: int) -> list[int]:
    poly = [1]
    alpha = 1
    for _ in range(degree):
        nxt = [0] * (len(poly) + 1)
        for j, coef in enumerate(poly):
            nxt[j] ^= coef
            nxt[j + 1] ^= _gf_mul(coef, alpha)
        poly = nxt
        alpha = _gf_mul(alpha, 2)
    return poly


def _rs_encode(data: list[int], ec_count: int) -> list[int]:
    gen = _rs_generator(ec_count)
    reg = [0] * ec_count
    for byte in data:
        factor = byte ^ reg[0]
        reg = reg[1:] + [0]
        if factor:
            for i in range(ec_count):
                reg[i] ^= _gf_mul(gen[i + 1], factor)
    return reg


def _qr_v4m_matrix(payload: str) -> list[list[bool]]:
    raw = payload.encode("utf-8")
    if len(raw) > 62:
        raise ValueError(f"QR V4-M payload too long ({len(raw)} > 62 bytes)")

    # Byte mode (0100) + 8-bit length + payload + terminator + pad bytes to 64 codewords
    bits: list[int] = [0, 1, 0, 0]
    for sh in range(7, -1, -1):
        bits.append((len(raw) >> sh) & 1)
    for b in raw:
        for sh in range(7, -1, -1):
            bits.append((b >> sh) & 1)
    bits.extend([0] * min(4, 64 * 8 - len(bits)))
    while len(bits) % 8 != 0:
        bits.append(0)

    data_cw: list[int] = []
    for i in range(0, len(bits), 8):
        val = 0
        for j in range(8):
            val = (val << 1) | bits[i + j]
        data_cw.append(val)
    pad_seq = (0xEC, 0x11)
    pad_idx = 0
    while len(data_cw) < 64:
        data_cw.append(pad_seq[pad_idx & 1])
        pad_idx += 1

    # Version 4-M: 2 blocks of 32 data codewords + 18 EC codewords each
    b1_data, b2_data = data_cw[:32], data_cw[32:]
    b1_ec, b2_ec = _rs_encode(b1_data, 18), _rs_encode(b2_data, 18)
    interleaved: list[int] = []
    for i in range(32):
        interleaved.append(b1_data[i])
        interleaved.append(b2_data[i])
    for i in range(18):
        interleaved.append(b1_ec[i])
        interleaved.append(b2_ec[i])

    stream: list[int] = []
    for cw in interleaved:
        for sh in range(7, -1, -1):
            stream.append((cw >> sh) & 1)
    stream.extend([0] * 7)  # Version 4 has 7 remainder bits

    size = 33
    grid: list[list[bool]] = [[False] * size for _ in range(size)]
    func: list[list[bool]] = [[False] * size for _ in range(size)]

    def set_fn(r: int, c: int, dark: bool) -> None:
        if 0 <= r < size and 0 <= c < size:
            grid[r][c] = dark
            func[r][c] = True

    # Finder patterns + separators
    for fr, fc in ((0, 0), (0, size - 7), (size - 7, 0)):
        for dr in range(-1, 8):
            for dc in range(-1, 8):
                r, c = fr + dr, fc + dc
                if 0 <= r < size and 0 <= c < size:
                    in_outer = 0 <= dr <= 6 and 0 <= dc <= 6
                    on_border = dr in (0, 6) or dc in (0, 6)
                    in_core = 2 <= dr <= 4 and 2 <= dc <= 4
                    set_fn(r, c, in_outer and (on_border or in_core))

    # Alignment pattern at (26, 26)
    for dr in range(-2, 3):
        for dc in range(-2, 3):
            dark = max(abs(dr), abs(dc)) != 1
            set_fn(26 + dr, 26 + dc, dark)

    # Timing patterns
    for i in range(8, size - 8):
        set_fn(6, i, i % 2 == 0)
        set_fn(i, 6, i % 2 == 0)

    # Dark module + reserve format info strips
    set_fn(4 * 4 + 9, 8, True)
    for i in range(9):
        if not func[8][i]:
            set_fn(8, i, False)
        if not func[i][8]:
            set_fn(i, 8, False)
    for i in range(size - 8, size):
        if not func[8][i]:
            set_fn(8, i, False)
    for i in range(size - 7, size):
        if not func[i][8]:
            set_fn(i, 8, False)

    # Place data bits in upward/downward 2-column zig-zag
    bit_idx = 0
    upward = True
    col = size - 1
    while col > 0:
        if col == 6:
            col -= 1
        rows = range(size - 1, -1, -1) if upward else range(size)
        for row in rows:
            for dc in (0, -1):
                c = col + dc
                if not func[row][c]:
                    grid[row][c] = bool(stream[bit_idx]) if bit_idx < len(stream) else False
                    bit_idx += 1
        upward = not upward
        col -= 2

    def mask_cond(m: int, r: int, c: int) -> bool:
        if m == 0:
            return (r + c) % 2 == 0
        if m == 1:
            return r % 2 == 0
        if m == 2:
            return c % 3 == 0
        if m == 3:
            return (r + c) % 3 == 0
        if m == 4:
            return ((r // 2) + (c // 3)) % 2 == 0
        if m == 5:
            return ((r * c) % 2) + ((r * c) % 3) == 0
        if m == 6:
            return (((r * c) % 2) + ((r * c) % 3)) % 2 == 0
        return (((r + c) % 2) + ((r * c) % 3)) % 2 == 0

    def format_bits(mask_id: int) -> int:
        # EC Level M = 00
        data5 = (0b00 << 3) | mask_id
        rem = data5 << 10
        for sh in range(14, 9, -1):
            if rem & (1 << sh):
                rem ^= 0x537 << (sh - 10)
        return ((data5 << 10) | rem) ^ 0x5412

    def apply_format(mat: list[list[bool]], mask_id: int) -> None:
        fmt = format_bits(mask_id)
        bits15 = [(fmt >> sh) & 1 for sh in range(14, -1, -1)]
        # Top-left strip (bits 0..14)
        coords_a = [
            (8, 0), (8, 1), (8, 2), (8, 3), (8, 4), (8, 5), (8, 7), (8, 8),
            (7, 8), (5, 8), (4, 8), (3, 8), (2, 8), (1, 8), (0, 8),
        ]
        coords_b = [
            (size - 1, 8), (size - 2, 8), (size - 3, 8), (size - 4, 8),
            (size - 5, 8), (size - 6, 8), (size - 7, 8),
            (8, size - 8), (8, size - 7), (8, size - 6), (8, size - 5),
            (8, size - 4), (8, size - 3), (8, size - 2), (8, size - 1),
        ]
        for idx, (r, c) in enumerate(coords_a):
            mat[r][c] = bool(bits15[idx])
        for idx, (r, c) in enumerate(coords_b):
            mat[r][c] = bool(bits15[idx])

    def penalty(mat: list[list[bool]]) -> int:
        score = 0
        for r in range(size):
            run = 1
            for c in range(1, size):
                if mat[r][c] == mat[r][c - 1]:
                    run += 1
                    if run == 5:
                        score += 3
                    elif run > 5:
                        score += 1
                else:
                    run = 1
        for c in range(size):
            run = 1
            for r in range(1, size):
                if mat[r][c] == mat[r - 1][c]:
                    run += 1
                    if run == 5:
                        score += 3
                    elif run > 5:
                        score += 1
                else:
                    run = 1
        for r in range(size - 1):
            for c in range(size - 1):
                v = mat[r][c]
                if mat[r][c + 1] == v and mat[r + 1][c] == v and mat[r + 1][c + 1] == v:
                    score += 3
        dark_cnt = sum(1 for r in range(size) for c in range(size) if mat[r][c])
        k = abs(dark_cnt * 100 - (size * size) * 50) // (size * size * 5)
        score += k * 10
        return score

    best_mat: list[list[bool]] | None = None
    best_score = 10**9
    for m in range(8):
        cand = [
            [grid[r][c] ^ (not func[r][c] and mask_cond(m, r, c)) for c in range(size)]
            for r in range(size)
        ]
        apply_format(cand, m)
        sc = penalty(cand)
        if sc < best_score:
            best_score = sc
            best_mat = cand
    assert best_mat is not None
    return best_mat


def render_qr_svg(payload: str, size_px: int = 164) -> str:
    mat = _qr_v4m_matrix(payload)
    n = len(mat)
    quiet = 3
    vb = n + quiet * 2
    segs: list[str] = []
    for r in range(n):
        c = 0
        while c < n:
            if mat[r][c]:
                start = c
                while c < n and mat[r][c]:
                    c += 1
                segs.append(f"M{start + quiet},{r + quiet}h{c - start}v1h-{c - start}z")
            else:
                c += 1
    path_d = "".join(segs)
    return (
        f'<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 {vb} {vb}" '
        f'width="{size_px}" height="{size_px}" role="img" '
        f'aria-label="QR კოდი CurlyPlay APK ჩამოტვირთვისთვის">'
        f'<rect width="{vb}" height="{vb}" fill="#ffffff" rx="2"/>'
        f'<path fill="#0b0d14" d="{path_d}"/>'
        f"</svg>"
    )


def load_json_optional(path: Path) -> dict[str, Any] | None:
    if not path.is_file():
        return None
    try:
        with path.open("r", encoding="utf-8") as fh:
            data = json.load(fh)
            return data if isinstance(data, dict) else None
    except Exception as exc:
        print(f"[warn] Could not parse {path}: {exc}", file=sys.stderr)
        return None


def inspect_epg_coverage(epg_path: Path) -> tuple[set[str], int]:
    """Stream epg.xml.gz and return (covered_channel_ids_lower, total_program_count)."""
    if not epg_path.is_file():
        return set(), 0

    covered: set[str] = set()
    prog_count = 0
    try:
        opener = gzip.open if epg_path.suffix.lower() == ".gz" else open
        with opener(epg_path, "rb") as stream:
            for _event, elem in ET.iterparse(stream, events=("end",)):
                if elem.tag == "programme":
                    prog_count += 1
                    ch_id = (elem.attrib.get("channel") or "").strip().lower()
                    if ch_id:
                        covered.add(ch_id)
                        base = ch_id.split("@", 1)[0]
                        if base:
                            covered.add(base)
                    elem.clear()
                elif elem.tag == "channel":
                    elem.clear()
    except Exception as exc:
        print(f"[warn] Could not inspect EPG {epg_path}: {exc}", file=sys.stderr)
    return covered, prog_count


def build_snapshot(
    channels_path: Path,
    version_path: Path,
    health_path: Path,
    epg_path: Path,
) -> dict[str, Any]:
    channels_doc = load_json_optional(channels_path) or {}
    raw_channels = channels_doc.get("channels")
    if not isinstance(raw_channels, list):
        raw_channels = []

    version_doc = load_json_optional(version_path) or {}
    health_doc = load_json_optional(health_path)
    epg_covered_ids, epg_program_count = inspect_epg_coverage(epg_path)

    health_by_key: dict[str, dict[str, Any]] = {}
    health_by_url: dict[str, dict[str, Any]] = {}
    if health_doc and isinstance(health_doc.get("channels"), dict):
        for k, entry in health_doc["channels"].items():
            if not isinstance(entry, dict):
                continue
            health_by_key[k] = entry
            u = str(entry.get("url") or "").strip()
            if u:
                health_by_url[u] = entry

    channels_out: list[dict[str, Any]] = []
    categories_order: list[str] = []
    seen_cats: set[str] = set()
    online_count = 0
    offline_count = 0
    unknown_count = 0
    epg_matched_channels = 0

    for idx, ch in enumerate(raw_channels, start=1):
        if not isinstance(ch, dict):
            continue
        name = str(ch.get("name") or "").strip()
        category = str(ch.get("category") or "სხვა").strip() or "სხვა"
        url = str(ch.get("url") or "").strip()
        epg_id = str(ch.get("epgId") or "").strip()
        backups = ch.get("backupUrls")
        backup_count = len(backups) if isinstance(backups, list) else 0

        if category not in seen_cats:
            seen_cats.add(category)
            categories_order.append(category)

        epg_lower = epg_id.lower()
        has_epg = bool(
            epg_lower
            and (epg_lower in epg_covered_ids or epg_lower.split("@", 1)[0] in epg_covered_ids)
        )
        if has_epg:
            epg_matched_channels += 1

        h_entry = (
            health_by_key.get(f"{name}|{category}")
            or health_by_key.get(f"{name}||{category}")
            or health_by_url.get(url)
        )
        if h_entry is not None and "online" in h_entry:
            status = "online" if bool(h_entry.get("online")) else "offline"
            if status == "online":
                online_count += 1
            else:
                offline_count += 1
            detail = str(h_entry.get("detail") or "").strip()
            fails = int(h_entry.get("consecutiveFailures") or 0)
            checked_utc = str(h_entry.get("lastCheckedUtc") or "").strip()
        else:
            status = "unknown"
            unknown_count += 1
            detail = ""
            fails = 0
            checked_utc = ""

        channels_out.append(
            {
                "num": idx,
                "name": name,
                "category": category,
                "epgId": epg_id,
                "hasEpg": has_epg,
                "backupCount": backup_count,
                "status": status,
                "fails": fails,
                "detail": detail,
                "checkedUtc": checked_utc,
            }
        )

    total = len(channels_out)
    checked_total = online_count + offline_count
    online_pct = round((online_count * 100.0) / checked_total, 1) if checked_total > 0 else None
    epg_pct = round((epg_matched_channels * 100.0) / total, 1) if total > 0 else 0.0

    generated_utc = dt.datetime.now(dt.timezone.utc).strftime("%Y-%m-%d %H:%M UTC")
    health_last_run = ""
    if health_doc and isinstance(health_doc.get("lastRunUtc"), str):
        health_last_run = health_doc["lastRunUtc"].strip()

    return {
        "versionName": str(version_doc.get("versionName") or "3.2.0"),
        "versionCode": int(version_doc.get("versionCode") or 19),
        "apkUrl": str(version_doc.get("apkUrl") or DEFAULT_APK_URL),
        "notes": str(version_doc.get("notes") or ""),
        "generatedUtc": generated_utc,
        "healthLastRunUtc": health_last_run,
        "liveHealthUrl": LIVE_HEALTH_RAW_URL,
        "summary": {
            "total": total,
            "categories": len(categories_order),
            "online": online_count,
            "offline": offline_count,
            "unknown": unknown_count,
            "onlinePercent": online_pct,
            "epgCovered": epg_matched_channels,
            "epgPercent": epg_pct,
            "epgPrograms": epg_program_count,
        },
        "categories": categories_order,
        "channels": channels_out,
    }


def render_html(snapshot: dict[str, Any]) -> str:
    safe_json = json.dumps(snapshot, ensure_ascii=False, separators=(",", ":")).replace("</", "<\\/")
    version_name = snapshot["versionName"]
    apk_url = snapshot["apkUrl"]
    notes = snapshot["notes"]
    summary = snapshot["summary"]
    generated_utc = snapshot["generatedUtc"]
    qr_svg = render_qr_svg(SHORT_DOWNLOAD_URL, size_px=152)
    downloader_badge_html = (
        f'<div class="dl-code-pill">Downloader კოდი: <strong>{DOWNLOADER_CODE}</strong></div>'
        if DOWNLOADER_CODE.strip()
        else ""
    )

    return f"""<!DOCTYPE html>
<html lang="ka">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1">
<meta name="theme-color" content="#101218">
<link rel="icon" type="image/png" href="assets/logo.png">
<link rel="apple-touch-icon" href="assets/logo.png">
<title>CurlyPlay — არხების სტატუსი და გადმოწერა</title>
<style>
:root{{--bg:#101218;--surface:#161923;--surface2:#1e2230;--border:rgba(255,255,255,.10);--border-hi:rgba(255,255,255,.22);--text:#f5f6fa;--sub:#a4a9be;--muted:#71768c;--green:#34d399;--green-bg:rgba(52,211,153,.14);--red:#fb7185;--red-bg:rgba(251,113,133,.14);--amber:#fbbf24;--amber-bg:rgba(251,191,36,.14);--blue:#60a5fa;--blue-bg:rgba(96,165,250,.14)}}
*{{box-sizing:border-box;margin:0;padding:0;font-family:-apple-system,BlinkMacSystemFont,'Segoe UI',Roboto,'Noto Sans Georgian',sans-serif}}
body{{background:radial-gradient(circle at 18% 0%,#1d2133 0%,#101218 52%);color:var(--text);min-height:100vh;padding:24px 16px 56px;line-height:1.5}}
.wrap{{max-width:1120px;margin:0 auto}}
.hero{{background:linear-gradient(145deg,rgba(28,32,46,.95),rgba(20,23,33,.96));border:1px solid var(--border);border-radius:24px;padding:26px 26px;margin-bottom:18px;display:flex;flex-wrap:wrap;align-items:center;justify-content:space-between;gap:18px;box-shadow:0 20px 50px rgba(0,0,0,.35)}}
.brand-col{{flex:1;min-width:260px}}
.brand-row{{display:flex;align-items:center;gap:14px;margin-bottom:10px}}
.logo{{width:48px;height:48px;border-radius:14px;background:#1f2335;border:1px solid var(--border-hi);overflow:hidden;display:flex;align-items:center;justify-content:center;flex-shrink:0}}
.logo img{{width:100%;height:100%;object-fit:cover;display:block}}
.brand-title{{font-size:26px;font-weight:800;letter-spacing:.2px}}
.ver-pill{{font-size:12px;font-weight:700;padding:4px 11px;border-radius:999px;background:rgba(255,255,255,.1);border:1px solid var(--border-hi);color:#fff}}
.live-pill{{display:inline-flex;align-items:center;gap:6px;font-size:11px;font-weight:700;padding:4px 10px;border-radius:999px;background:var(--green-bg);border:1px solid rgba(52,211,153,.35);color:var(--green)}}
.hero-notes{{font-size:13px;color:var(--sub);max-width:660px}}
.cta-col{{display:flex;flex-wrap:wrap;gap:10px;align-items:center}}
.cta-btn{{display:inline-flex;align-items:center;gap:8px;padding:12px 18px;border-radius:14px;font-size:13.5px;font-weight:700;text-decoration:none;transition:transform .12s,background .15s,border-color .15s;border:1px solid var(--border-hi)}}
.cta-btn.primary{{background:#fff;color:#101218;border-color:#fff}}
.cta-btn.primary:hover{{background:#e8ebf5}}
.cta-btn.secondary{{background:var(--surface2);color:#fff}}
.cta-btn.secondary:hover{{border-color:rgba(255,255,255,.38);background:#262b3d}}
.cta-btn:active{{transform:scale(.97)}}
.install-hub{{background:linear-gradient(155deg,rgba(24,28,42,.95),rgba(17,20,30,.97));border:1px solid var(--border);border-radius:24px;padding:24px 24px 22px;margin-bottom:18px;box-shadow:0 16px 42px rgba(0,0,0,.28)}}
.install-top{{display:flex;flex-wrap:wrap;align-items:center;justify-content:space-between;gap:22px;padding-bottom:20px;border-bottom:1px solid var(--border)}}
.install-copy{{flex:1;min-width:260px}}
.install-eyebrow{{display:inline-flex;align-items:center;gap:6px;font-size:11px;font-weight:700;text-transform:uppercase;letter-spacing:.7px;color:var(--green);margin-bottom:8px}}
.install-title{{font-size:21px;font-weight:800;color:#fff;margin-bottom:6px}}
.install-sub{{font-size:13px;color:var(--sub);max-width:560px;margin-bottom:16px}}
.install-actions{{display:flex;flex-wrap:wrap;align-items:center;gap:10px}}
.dl-short-pill{{display:inline-flex;align-items:center;gap:8px;padding:10px 14px;border-radius:12px;background:#0e111a;border:1px solid var(--border-hi);font-family:monospace;font-size:13px;color:#e6ecff}}
.dl-code-pill{{display:inline-flex;align-items:center;gap:6px;margin-top:10px;padding:6px 12px;border-radius:999px;background:var(--amber-bg);border:1px solid rgba(251,191,36,.35);color:var(--amber);font-size:12px}}
.qr-box{{display:flex;flex-direction:column;align-items:center;gap:8px;background:rgba(255,255,255,.04);border:1px solid var(--border);border-radius:18px;padding:12px 14px;flex-shrink:0}}
.qr-frame{{background:#fff;border-radius:12px;padding:6px;line-height:0;box-shadow:0 8px 24px rgba(0,0,0,.32)}}
.qr-cap{{font-size:11px;font-weight:700;color:var(--sub);text-align:center}}
.install-methods{{display:grid;grid-template-columns:repeat(3,1fr);gap:12px;margin-top:18px}}
.method-card{{background:rgba(255,255,255,.03);border:1px solid var(--border);border-radius:16px;padding:15px 16px}}
.method-num{{display:inline-flex;align-items:center;justify-content:center;width:22px;height:22px;border-radius:999px;background:rgba(255,255,255,.12);color:#fff;font-size:11px;font-weight:800;margin-right:8px}}
.method-hdr{{display:flex;align-items:center;font-size:13.5px;font-weight:700;color:#fff;margin-bottom:7px}}
.method-txt{{font-size:12.5px;color:var(--sub);line-height:1.5}}
.method-code{{display:block;margin-top:8px;padding:7px 10px;border-radius:10px;background:#0c0f17;border:1px solid var(--border);font-family:monospace;font-size:11.5px;color:#dbe4ff;overflow-x:auto;white-space:nowrap}}
.kpis{{display:grid;grid-template-columns:repeat(4,1fr);gap:12px;margin-bottom:18px}}
.kpi{{background:var(--surface);border:1px solid var(--border);border-radius:20px;padding:18px 18px 16px}}
.kpi-lbl{{font-size:11px;font-weight:700;text-transform:uppercase;letter-spacing:.6px;color:var(--muted);margin-bottom:8px}}
.kpi-val{{font-size:28px;font-weight:800;letter-spacing:-.3px;color:#fff}}
.kpi-sub{{font-size:12px;color:var(--sub);margin-top:4px}}
.controls{{background:var(--surface);border:1px solid var(--border);border-radius:20px;padding:16px;margin-bottom:14px;display:flex;flex-wrap:wrap;align-items:center;justify-content:space-between;gap:12px}}
.pill-row{{display:flex;flex-wrap:wrap;gap:7px}}
.fpill{{border:1px solid var(--border);background:rgba(255,255,255,.05);color:var(--sub);border-radius:999px;padding:8px 14px;font-size:12px;font-weight:700;cursor:pointer;transition:background .15s,color .15s}}
.fpill.active{{background:#fff;color:#0d0e14;border-color:#fff}}
.filter-inputs{{display:flex;flex-wrap:wrap;gap:8px;flex:1;justify-content:flex-end;min-width:240px}}
.filter-inputs input,.filter-inputs select{{background:#10121b;color:var(--text);border:1px solid var(--border);border-radius:12px;padding:9px 13px;font-size:13px;outline:none}}
.filter-inputs input{{min-width:210px;flex:1;max-width:300px}}
.filter-inputs input:focus,.filter-inputs select:focus{{border-color:#fff}}
.table-card{{background:var(--surface);border:1px solid var(--border);border-radius:20px;overflow:hidden}}
.table-hdr{{display:flex;align-items:center;justify-content:space-between;padding:14px 18px;border-bottom:1px solid var(--border);gap:10px;flex-wrap:wrap}}
.table-count{{font-size:13px;font-weight:700;color:var(--sub)}}
.table-wrap{{overflow-x:auto}}
table{{width:100%;border-collapse:collapse;min-width:640px}}
th{{text-align:left;font-size:11px;font-weight:700;text-transform:uppercase;letter-spacing:.6px;color:var(--muted);padding:12px 16px;border-bottom:1px solid var(--border);background:rgba(255,255,255,.02)}}
td{{padding:12px 16px;border-bottom:1px solid rgba(255,255,255,.06);font-size:13px;vertical-align:middle}}
tr:last-child td{{border-bottom:none}}
tr:hover td{{background:rgba(255,255,255,.03)}}
.ch-num{{font-family:monospace;font-size:12px;color:var(--muted);width:48px}}
.ch-name{{font-weight:700;color:#fff}}
.ch-epg-id{{font-size:11px;color:var(--muted);font-family:monospace;margin-top:2px}}
.tag{{display:inline-flex;align-items:center;gap:6px;padding:4px 10px;border-radius:999px;font-size:11px;font-weight:700;white-space:nowrap}}
.tag.cat{{background:rgba(255,255,255,.07);color:var(--sub);border:1px solid var(--border)}}
.tag.online{{background:var(--green-bg);color:var(--green);border:1px solid rgba(52,211,153,.35)}}
.tag.offline{{background:var(--red-bg);color:var(--red);border:1px solid rgba(251,113,133,.35)}}
.tag.unknown{{background:var(--amber-bg);color:var(--amber);border:1px solid rgba(251,191,36,.32)}}
.tag.epg{{background:var(--blue-bg);color:var(--blue);border:1px solid rgba(96,165,250,.32)}}
.tag.none{{background:rgba(255,255,255,.04);color:var(--muted);border:1px solid var(--border)}}
.dot{{width:6px;height:6px;border-radius:50%;background:currentColor}}
.detail-txt{{font-size:12px;color:var(--sub);max-width:220px;overflow:hidden;text-overflow:ellipsis;white-space:nowrap}}
.empty-row{{text-align:center;padding:32px 16px;color:var(--sub);font-size:14px}}
.footer{{margin-top:24px;display:flex;flex-wrap:wrap;align-items:center;justify-content:space-between;gap:10px;color:var(--muted);font-size:12px;padding:0 4px}}
.footer a{{color:var(--sub);text-decoration:none}}
.footer a:hover{{color:#fff}}
@media(max-width:860px){{.kpis{{grid-template-columns:repeat(2,1fr)}}.install-methods{{grid-template-columns:1fr}}}}
@media(max-width:540px){{body{{padding:14px 10px 44px}}.hero{{padding:20px 16px}}.kpi-val{{font-size:23px}}}}
</style>
</head>
<body>
<div class="wrap">
  <header class="hero">
    <div class="brand-col">
      <div class="brand-row">
        <div class="logo">
          <img src="assets/logo.png" alt="CurlyPlay Logo" width="48" height="48">
        </div>
        <h1 class="brand-title">CurlyPlay</h1>
        <span class="ver-pill" id="heroVersion">v{version_name}</span>
        <span class="live-pill"><span class="dot"></span>Android TV</span>
      </div>
      <p class="hero-notes" id="heroNotes">{notes}</p>
    </div>
    <div class="cta-col">
      <a class="cta-btn primary" id="apkLink" href="{apk_url}">ჩამოტვირთე CurlyPlay APK (v{version_name})</a>
      <a class="cta-btn secondary" href="https://github.com/gmepar/CurlyPlay" target="_blank" rel="noopener noreferrer">GitHub რეპოზიტორია</a>
      <a class="cta-btn secondary" href="https://github.com/gmepar/CurlyPlay/releases" target="_blank" rel="noopener noreferrer">ყველა ვერსია</a>
    </div>
  </header>

  <section class="install-hub" aria-label="სწრაფი დაყენება ტელევიზორზე">
    <div class="install-top">
      <div class="install-copy">
        <div class="install-eyebrow"><span class="dot"></span>1-კლიკიანი დაყენება · Android TV / Google TV / Fire TV</div>
        <h2 class="install-title">სწრაფი დაყენება ტელევიზორზე</h2>
        <p class="install-sub">გამოიყენეთ პირდაპირი მოკლე ბმული Downloader აპში ან დაასკანერეთ QR კოდი ტელეფონით. დაყენების შემდეგ ყველა განახლება 1 კლიკით პირდაპირ აპიდან ხდება.</p>
        <div class="install-actions">
          <a class="cta-btn primary" href="dl.html">ჩამოტვირთე CurlyPlay APK</a>
          <span class="dl-short-pill">{SHORT_DOWNLOAD_DISPLAY}</span>
        </div>
        {downloader_badge_html}
      </div>
      <div class="qr-box">
        <div class="qr-frame">{qr_svg}</div>
        <div class="qr-cap">დაასკანერე ტელეფონით · პირდაპირი APK</div>
      </div>
    </div>
    <div class="install-methods">
      <div class="method-card">
        <div class="method-hdr"><span class="method-num">1</span>Downloader აპით (ტელევიზორიდან)</div>
        <p class="method-txt">გახსენით <strong>Downloader by AFTVnews</strong> ტელევიზორზე, შეიყვანეთ მოკლე მისამართი და დააჭირეთ Go — APK ავტომატურად ჩამოიტვირთება:</p>
        <code class="method-code">{SHORT_DOWNLOAD_DISPLAY}</code>
      </div>
      <div class="method-card">
        <div class="method-hdr"><span class="method-num">2</span>ტელეფონიდან ტელევიზორზე</div>
        <p class="method-txt">დაასკანერეთ ზედა QR კოდი ტელეფონით APK-ის ჩამოსატვირთად, შემდეგ გადაგზავნეთ ტელევიზორზე აპით <strong>Send Files to TV</strong> ან <strong>LocalSend</strong>.</p>
      </div>
      <div class="method-card">
        <div class="method-hdr"><span class="method-num">3</span>კომპიუტერიდან (ADB)</div>
        <p class="method-txt">დეველოპერებისთვის და სწრაფი განახლებისთვის USB ან ქსელური ADB-ით:</p>
        <code class="method-code">adb install -r CurlyPlay-release.apk</code>
      </div>
    </div>
  </section>

  <section class="kpis" aria-label="სტატისტიკა">
    <div class="kpi">
      <div class="kpi-lbl">სულ არხები</div>
      <div class="kpi-val" id="kpiTotal">{summary["total"]}</div>
      <div class="kpi-sub" id="kpiCats">{summary["categories"]} კატეგორია</div>
    </div>
    <div class="kpi">
      <div class="kpi-lbl">მუშა / გათიშული</div>
      <div class="kpi-val" id="kpiHealth">—</div>
      <div class="kpi-sub" id="kpiHealthSub">შემოწმების მონაცემები</div>
    </div>
    <div class="kpi">
      <div class="kpi-lbl">EPG დაფარვა</div>
      <div class="kpi-val" id="kpiEpg">{summary["epgCovered"]} / {summary["total"]}</div>
      <div class="kpi-sub" id="kpiEpgSub">{summary["epgPercent"]}% · {summary["epgPrograms"]} გადაცემა</div>
    </div>
    <div class="kpi">
      <div class="kpi-lbl">ბოლო განახლება</div>
      <div class="kpi-val" id="kpiVer" style="font-size:22px">v{version_name}</div>
      <div class="kpi-sub" id="kpiUpdated">{generated_utc}</div>
    </div>
  </section>

  <section class="controls">
    <div class="pill-row">
      <button class="fpill active" id="fAll" onclick="setStatusFilter('all')">ყველა</button>
      <button class="fpill" id="fOnline" onclick="setStatusFilter('online')">მუშა</button>
      <button class="fpill" id="fOffline" onclick="setStatusFilter('offline')">გათიშული</button>
      <button class="fpill" id="fEpg" onclick="setStatusFilter('epg')">EPG-ით</button>
    </div>
    <div class="filter-inputs">
      <select id="catSelect" onchange="renderTable()" aria-label="კატეგორია"></select>
      <input id="searchInput" type="search" placeholder="არხის ან კატეგორიის ძებნა..." oninput="renderTable()">
    </div>
  </section>

  <section class="table-card">
    <div class="table-hdr">
      <div class="table-count" id="shownCount">არხები</div>
      <div class="table-count" id="healthSourceNote">სტატუსის დაფა</div>
    </div>
    <div class="table-wrap">
      <table>
        <thead>
          <tr>
            <th>#</th>
            <th>არხი</th>
            <th>კატეგორია</th>
            <th>სტატუსი</th>
            <th>EPG</th>
            <th>დეტალები</th>
          </tr>
        </thead>
        <tbody id="channelTbody"></tbody>
      </table>
    </div>
  </section>

  <footer class="footer">
    <span>აპლიკაცია შექმნილია გიგი მეფარიშვილის მიერ</span>
    <span><a href="https://github.com/gmepar/CurlyPlay">GitHub · gmepar/CurlyPlay</a></span>
  </footer>
</div>

<script id="snapshotData" type="application/json">{safe_json}</script>
<script>
const SNAPSHOT=JSON.parse(document.getElementById('snapshotData').textContent);
let statusFilter='all';
let channels=SNAPSHOT.channels||[];

function populateCategories(){{
  const sel=document.getElementById('catSelect');
  sel.textContent='';
  const allOpt=document.createElement('option');
  allOpt.value='ALL';
  allOpt.textContent='ყველა კატეგორია ('+channels.length+')';
  sel.appendChild(allOpt);
  const counts={{}};
  channels.forEach(c=>{{counts[c.category]=(counts[c.category]||0)+1;}});
  (SNAPSHOT.categories||[]).forEach(cat=>{{
    const opt=document.createElement('option');
    opt.value=cat;
    opt.textContent=cat+' ('+(counts[cat]||0)+')';
    sel.appendChild(opt);
  }});
}}

function refreshKpis(){{
  let online=0,offline=0,unknown=0;
  channels.forEach(c=>{{
    if(c.status==='online')online++;
    else if(c.status==='offline')offline++;
    else unknown++;
  }});
  const checked=online+offline;
  const healthEl=document.getElementById('kpiHealth');
  const healthSub=document.getElementById('kpiHealthSub');
  if(checked>0){{
    const pct=Math.round((online*1000)/checked)/10;
    healthEl.textContent=online+' / '+offline;
    healthSub.textContent=pct+'% მუშა ('+checked+' შემოწმებული)';
  }}else{{
    healthEl.textContent='მოლოდინში';
    healthSub.textContent='ყოველკვირეული შემოწმება ჯერ არ გაშვებულა';
  }}
  document.getElementById('fAll').textContent='ყველა ('+channels.length+')';
  document.getElementById('fOnline').textContent='მუშა ('+online+')';
  document.getElementById('fOffline').textContent='გათიშული ('+offline+')';
  const epgCnt=channels.filter(c=>c.hasEpg).length;
  document.getElementById('fEpg').textContent='EPG-ით ('+epgCnt+')';
  const updated=SNAPSHOT.healthLastRunUtc||SNAPSHOT.generatedUtc||'';
  if(updated)document.getElementById('kpiUpdated').textContent=updated;
}}

function setStatusFilter(next){{
  statusFilter=next;
  const map={{all:'fAll',online:'fOnline',offline:'fOffline',epg:'fEpg'}};
  Object.keys(map).forEach(k=>{{
    const b=document.getElementById(map[k]);
    if(b)b.classList.toggle('active',k===next);
  }});
  renderTable();
}}

function makeTag(cls,text,withDot){{
  const sp=document.createElement('span');
  sp.className='tag '+cls;
  if(withDot){{
    const d=document.createElement('span');
    d.className='dot';
    sp.appendChild(d);
  }}
  sp.appendChild(document.createTextNode(text));
  return sp;
}}

function renderTable(){{
  const cat=document.getElementById('catSelect').value||'ALL';
  const q=(document.getElementById('searchInput').value||'').trim().toLowerCase();
  const tbody=document.getElementById('channelTbody');
  tbody.textContent='';

  const filtered=channels.filter(c=>{{
    if(cat!=='ALL'&&c.category!==cat)return false;
    if(statusFilter==='online'&&c.status!=='online')return false;
    if(statusFilter==='offline'&&c.status!=='offline')return false;
    if(statusFilter==='epg'&&!c.hasEpg)return false;
    if(q){{
      const hay=((c.name||'')+' '+(c.category||'')+' '+(c.epgId||'')).toLowerCase();
      if(!hay.includes(q))return false;
    }}
    return true;
  }});

  document.getElementById('shownCount').textContent='ნაჩვენებია: '+filtered.length+' / '+channels.length;
  if(!filtered.length){{
    const tr=document.createElement('tr');
    const td=document.createElement('td');
    td.colSpan=6;
    td.className='empty-row';
    td.textContent='არჩეულ ფილტრში არხი ვერ მოიძებნა';
    tr.appendChild(td);
    tbody.appendChild(tr);
    return;
  }}

  filtered.forEach(c=>{{
    const tr=document.createElement('tr');

    const tdNum=document.createElement('td');
    tdNum.className='ch-num';
    tdNum.textContent=String(c.num);

    const tdName=document.createElement('td');
    const nm=document.createElement('div');
    nm.className='ch-name';
    nm.textContent=c.name;
    tdName.appendChild(nm);
    if(c.epgId){{
      const sub=document.createElement('div');
      sub.className='ch-epg-id';
      sub.textContent=c.epgId;
      tdName.appendChild(sub);
    }}

    const tdCat=document.createElement('td');
    tdCat.appendChild(makeTag('cat',c.category,false));

    const tdSt=document.createElement('td');
    if(c.status==='online')tdSt.appendChild(makeTag('online','მუშა',true));
    else if(c.status==='offline')tdSt.appendChild(makeTag('offline','გათიშული',true));
    else tdSt.appendChild(makeTag('unknown','უცნობი',true));

    const tdEpg=document.createElement('td');
    tdEpg.appendChild(c.hasEpg?makeTag('epg','EPG',false):makeTag('none','—',false));

    const tdDet=document.createElement('td');
    const det=document.createElement('div');
    det.className='detail-txt';
    const parts=[];
    if(c.backupCount>0)parts.push('+'+c.backupCount+' სათადარიგო');
    if(c.detail)parts.push(c.detail);
    else if(c.fails>0)parts.push('შეფერხება x'+c.fails);
    det.textContent=parts.length?parts.join(' · '):'—';
    tdDet.appendChild(det);

    tr.appendChild(tdNum);
    tr.appendChild(tdName);
    tr.appendChild(tdCat);
    tr.appendChild(tdSt);
    tr.appendChild(tdEpg);
    tr.appendChild(tdDet);
    tbody.appendChild(tr);
  }});
}}

async function tryLiveHealthRefresh(){{
  const url=SNAPSHOT.liveHealthUrl;
  if(!url)return;
  try{{
    const r=await fetch(url,{{cache:'no-store'}});
    if(!r.ok)return;
    const h=await r.json();
    if(!h||typeof h.channels!=='object')return;
    let updatedAny=false;
    channels=channels.map(c=>{{
      const entry=h.channels[c.name+'|'+c.category]||h.channels[c.name+'||'+c.category];
      if(!entry||typeof entry.online!=='boolean')return c;
      updatedAny=true;
      return Object.assign({{}},c,{{
        status:entry.online?'online':'offline',
        fails:Number(entry.consecutiveFailures)||0,
        detail:entry.detail||'',
        checkedUtc:entry.lastCheckedUtc||''
      }});
    }});
    if(updatedAny){{
      if(h.lastRunUtc)SNAPSHOT.healthLastRunUtc=h.lastRunUtc;
      document.getElementById('healthSourceNote').textContent='Live health-status.json სინქრონიზებულია';
      refreshKpis();
      renderTable();
    }}
  }}catch(e){{
    // Offline or health-status.json not yet published; embedded snapshot remains active
  }}
}}

populateCategories();
refreshKpis();
renderTable();
tryLiveHealthRefresh();
</script>
</body>
</html>
"""


def main() -> int:
    parser = argparse.ArgumentParser(description="Generate CurlyPlay GitHub Pages status dashboard.")
    parser.add_argument("--channels", default="channels.json", help="Path to channels.json")
    parser.add_argument("--version", default="version.json", help="Path to version.json")
    parser.add_argument("--health", default="health-status.json", help="Path to health-status.json (optional)")
    parser.add_argument("--epg", default="epg.xml.gz", help="Path to epg.xml.gz (optional)")
    parser.add_argument("--output", default="docs/index.html", help="Output HTML file path")
    args = parser.parse_args()

    snapshot = build_snapshot(
        channels_path=Path(args.channels),
        version_path=Path(args.version),
        health_path=Path(args.health),
        epg_path=Path(args.epg),
    )
    html = render_html(snapshot)
    out_path = Path(args.output)
    out_path.parent.mkdir(parents=True, exist_ok=True)
    out_path.write_text(html, encoding="utf-8")

    # Keep GitHub Pages mirrors (docs/epg.xml.gz, docs/channels.json, docs/health-status.json) synced alongside docs/index.html
    for src_arg, mirror_name in (
        (args.epg, "epg.xml.gz"),
        (args.channels, "channels.json"),
        (args.health, "health-status.json"),
    ):
        src_path = Path(src_arg)
        if src_path.is_file():
            mirror_path = out_path.parent / mirror_name
            if src_path.resolve() != mirror_path.resolve():
                shutil.copyfile(src_path, mirror_path)

    print(
        f"Generated {out_path} ({len(html)} bytes): "
        f"v{snapshot['versionName']}, {snapshot['summary']['total']} channels, "
        f"EPG {snapshot['summary']['epgCovered']}/{snapshot['summary']['total']} "
        f"({snapshot['summary']['epgPrograms']} programs)"
    )
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
