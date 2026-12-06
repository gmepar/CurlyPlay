#!/usr/bin/env python3
"""
CurlyPlay Personal EPG Generator (v2.5.0)

Fetches free public XMLTV feeds in parallel, merges in strict priority order,
filters strictly to channels present in channels.json within [now - 12h, now + 48h],
strips bloated metadata (descriptions/credits/icons) for ultra-low RAM parsing
on Android TV, and writes a compact (< 300 KB) deterministic gzipped epg.xml.gz.

Standard library only — zero external dependencies required.
"""

from __future__ import annotations

import argparse
import gzip
import io
import json
import os
import re
import ssl
import sys
import time
import urllib.error
import urllib.request
import xml.etree.ElementTree as ET
from concurrent.futures import ThreadPoolExecutor, as_completed
from datetime import datetime, timedelta, timezone
from xml.sax.saxutils import escape

DEFAULT_FEEDS = [
    # Priority 1: Fast Georgian + CIS XMLTV feeds (covers Georgian TV & many Russian movie/doc channels)
    "https://iptv-epg.org/files/epg-ge.xml.gz",
    "https://www.open-epg.com/files/georgia.xml.gz",
    "https://www.open-epg.com/files/russia.xml.gz",
    "https://www.open-epg.com/files/unitedkingdom.xml.gz",
    # Priority 2: Fast epgshare01 regional + FAST feeds (Plex, US, CA, DE, FR, NL)
    "https://epgshare01.online/epgshare01/epg_ripper_PLEX1.xml.gz",
    "https://epgshare01.online/epgshare01/epg_ripper_US2.xml.gz",
    "https://epgshare01.online/epgshare01/epg_ripper_CA2.xml.gz",
    "https://epgshare01.online/epgshare01/epg_ripper_DE1.xml.gz",
    "https://epgshare01.online/epgshare01/epg_ripper_FR1.xml.gz",
    "https://epgshare01.online/epgshare01/epg_ripper_NL1.xml.gz",
]

# Explicit cross-provider alias map (lowercase normalized display name or provider id -> canonical epgId)
CURATED_ALIASES = {
    # Georgian channels
    "1tv georgia": "1TV.ge",
    "1tv.ge": "1TV.ge",
    "gpb 1tv": "1TV.ge",
    "first channel": "1TV.ge",
    "first channel georgia": "1TV.ge",
    "პირველი არხი": "1TV.ge",
    "1 არხი": "1TV.ge",
    "2tv.ge": "2TV.ge",
    "gpb 2tv": "2TV.ge",
    "მეორე არხი": "2TV.ge",
    "1tv ganatleba": "2TV.ge",
    "პირველი არხი/ტელესკოლა": "2TV.ge",
    "imedi": "ImediTV.ge",
    "imedi tv": "ImediTV.ge",
    "imedi hd": "ImediTV.ge",
    "იმედი": "ImediTV.ge",
    "ტელეიმედი": "ImediTV.ge",
    "rustavi 2": "Rustavi2.ge",
    "rustavi2": "Rustavi2.ge",
    "რუსთავი 2": "Rustavi2.ge",
    "tv pirveli": "TVPirveli.ge",
    "pirveli tv": "TVPirveli.ge",
    "tv პირველი": "TVPirveli.ge",
    "ტვ პირველი": "TVPirveli.ge",
    "formula": "Formula.ge",
    "formula tv": "Formula.ge",
    "ფორმულა": "Formula.ge",
    "palitra news": "PalitraNews.ge",
    "palitranews": "PalitraNews.ge",
    "პალიტრა news": "PalitraNews.ge",
    "euronews georgia": "EuronewsGeorgia.ge",
    "euronewsgeorgiaen": "EuronewsGeorgia.ge",
    "ევრონიუს საქართველო": "EuronewsGeorgia.ge",
    "bmg": "BMGTV.ge",
    "bmg tv": "BMGTV.ge",
    "ertsulovneba": "Ertsulovneba.ge",
    "ერთსულოვნება": "Ertsulovneba.ge",
    "rioni": "RioniTV.ge",
    "rioni tv": "RioniTV.ge",
    "რიონი": "RioniTV.ge",
    "რიონი tv": "RioniTV.ge",
    # Russian channels (open-epg & iptv-org normalized names)
    "tv1000 action": "vijuTV1000action.ru@SD",
    "viju tv1000 action": "vijuTV1000action.ru@SD",
    "tv1000 русское кино": "vijuTV1000russkoe.ru@SD",
    "viju tv1000 русское": "vijuTV1000russkoe.ru@SD",
    "дом кино": "Domkino.ru@SD",
    "кинохит": "KinoHit.ru@SD",
    "kinohit": "KinoHit.ru@SD",
    "кинопоказ": "Kinopokaz.ru@SD",
    "киносвидание": "Kinosvidanie.ru@SD",
    "kinosvidanie": "Kinosvidanie.ru@SD",
    "наше новое кино": "NasheNovoeKino.ru@SD",
    "nashe novoe kino": "NasheNovoeKino.ru@SD",
    "родное кино": "RodnoeKino.ru@SD",
    "синема": "Cinema.ru@SD",
    "sinema": "Cinema.ru@SD",
    "киномикс": "Kinomix.ru@SD",
    "kinomiks": "Kinomix.ru@SD",
    "киноман": "Kinoman.ru@SD",
    "тв21": "TV21.ru@SD",
    "тв-21": "TV21.ru@SD",
    "tv21": "TV21.ru@SD",
    "ретро": "Retro.ru@SD",
    "star family": "StarFamily.ru@SD",
    "дорама": "Dorama.ru@SD",
    "индийское кино": "IndiyskoyeKino.ru@SD",
    "indijskoe kino": "IndiyskoyeKino.ru@SD",
    "bollywood": "Bollywood.ru@HD",
    "bollywood hd": "Bollywood.ru@HD",
    "моя планета": "MoyaPlaneta.ru@SD",
    "наука": "Nauka.ru@SD",
    "наука 2.0": "Nauka.ru@SD",
    "история": "Istoriya.ru@SD",
    "живая планета": "ZhivayaPlaneta.ru@SD",
    "живая природа": "ZhivayaPriroda.ru@SD",
    "viju history": "vijuHistory.ru@SD",
    "viju nature": "vijuNature.ru@SD",
    "viju explore": "vijuExplore.ru@SD",
    "viasat history": "vijuHistory.ru@SD",
    "viasat nature": "vijuNature.ru@SD",
    "viasat explore": "vijuExplore.ru@SD",
    "приключения": "Priklyucheniya.ru@SD",
    "глазами туриста": "GlazamiTurista.ru@SD",
    "дикий": "Dikiy.ru@SD",
    "охота и рыбалка": "OhotaIRybalka.ru@SD",
    "здоровое тв": "ZdorovoeTV.ru@SD",
    "домашний": "Domashniy.ru@SD",
    "пятница": "Pyatnitsa.ru@SD",
    "пятница!": "Pyatnitsa.ru@SD",
    "суббота!": "Subbota.ru@SD",
    "суббота": "Subbota.ru@SD",
    "че": "Che.ru@SD",
    "че!": "Che.ru@SD",
    "тв-3": "TV3.ru@SD",
    "тв3": "TV3.ru@SD",
    "мир": "Mir.ru@SD",
    "мир 24": "Mir24.ru@SD",
    "стс": "STS.ru@SD",
    "ctc": "STS.ru@SD",
    "стс love": "STSLove.ru@SD",
    "тнт4": "TNT4.ru@SD",
    "2x2": "2x2.ru@SD",
    "ю": "U.ru@SD",
    "квн тв": "KVNTV.ru@SD",
    "kvn tv": "KVNTV.ru@SD",
    "сарафан": "Sarafan.ru@SD",
    "еда": "Eda.ru@SD",
    "кухня": "Kuhnya.ru@SD",
    "кухня тв": "Kuhnya.ru@SD",
    "kuhnia": "Kuhnya.ru@SD",
    "бобер": "Bober.ru@SD",
    "бобёр": "Bober.ru@SD",
    "авто плюс": "AvtoPlus.ru@SD",
    "auto plus": "AvtoPlus.ru@SD",
    "драйв": "Drive.ru@SD",
    "точка отрыва": "TochkaOtryva.ru@SD",
    # International news & documentary channels
    "docubox": "DocuBox.nl@SD",
    "bbc earth": "BBCEarth.uk@US",
    "wildearth": "WildEarth.za@SD",
    "naturetime": "NatureTime.ca@SD",
    "france 24": "France24English.fr@SD",
    "deutsche welle": "DWEnglish.de@SD",
    "bloomberg": "BloombergTV.us@US",
}

MAX_GZIP_BYTES = 295 * 1024          # Strictly under 300 KB
MAX_FEED_DOWNLOAD_BYTES = 25 * 1024 * 1024  # Cap individual upstream download at 25 MB
USER_AGENT = "CurlyPlay-EPG/2.5 (+https://github.com/gmepar/CurlyPlay)"
TIME_RE = re.compile(
    r"^(\d{4})(\d{2})(\d{2})(\d{2})(\d{2})(\d{2})(?:\s*([+-])(\d{2})(\d{2}))?"
)
WS_RE = re.compile(r"\s+")


PREFIX_CC_RE = re.compile(r"^[a-z]{2}\s*-\s*")
SUFFIX_CC_RE = re.compile(r"\.(?:ge|ru|uk|gb|us|de|fr|nl|ca|es|ch|za|in|sa|ua)$")


def normalize_name(text: str) -> str:
    s = WS_RE.sub(" ", text.strip().lower())
    s = PREFIX_CC_RE.sub("", s)
    s = SUFFIX_CC_RE.sub("", s)
    return s.strip()


def parse_xmltv_time(raw: str | None) -> datetime | None:
    if not raw:
        return None
    m = TIME_RE.match(raw.strip())
    if not m:
        return None
    try:
        year, month, day, hour, minute, second = (int(m.group(i)) for i in range(1, 7))
        if m.group(7):
            sign = -1 if m.group(7) == "-" else 1
            tz_h = int(m.group(8))
            tz_m = int(m.group(9))
            tz = timezone(timedelta(minutes=sign * (tz_h * 60 + tz_m)))
        else:
            tz = timezone.utc
        dt = datetime(year, month, day, hour, minute, second, tzinfo=tz)
        return dt.astimezone(timezone.utc)
    except ValueError:
        return None


def format_xmltv_utc(dt: datetime) -> str:
    return dt.astimezone(timezone.utc).strftime("%Y%m%d%H%M%S +0000")


def load_targets(channels_path: str):
    with open(channels_path, "r", encoding="utf-8") as f:
        data = json.load(f)
    channels = data if isinstance(data, list) else data.get("channels", [])

    canonical_names: dict[str, str] = {}
    exact_map: dict[str, str] = {}
    base_map: dict[str, str] = {}
    name_map: dict[str, str] = {}

    for ch in channels:
        epg_id = (ch.get("epgId") or "").strip()
        name = (ch.get("name") or "").strip()
        if not epg_id:
            continue
        if epg_id not in canonical_names:
            canonical_names[epg_id] = name or epg_id

        low = epg_id.lower()
        exact_map[low] = epg_id

        base = low.split("@", 1)[0]
        if base and base not in base_map:
            base_map[base] = epg_id

        if name:
            norm = normalize_name(name)
            if len(norm) >= 3 and norm not in name_map:
                name_map[norm] = epg_id

    for alias_key, target_id in CURATED_ALIASES.items():
        if target_id in canonical_names:
            name_map[normalize_name(alias_key)] = target_id

    return canonical_names, exact_map, base_map, name_map


def match_source_channel_id(
    src_id: str,
    display_names: list[str],
    exact_map: dict[str, str],
    base_map: dict[str, str],
    name_map: dict[str, str],
) -> str | None:
    low = src_id.strip().lower()
    if not low:
        return None

    if low in exact_map:
        return exact_map[low]

    base = low.split("@", 1)[0]
    if base in base_map:
        return base_map[base]

    for dn in display_names:
        norm = normalize_name(dn)
        if not norm:
            continue
        if norm in name_map:
            target = name_map[norm]
            if target == "1TV.ge" and (low.endswith(".ru") or "russia" in low or "первый" in norm or norm == "first channel" and not low.endswith(".ge")):
                continue
            return target

    norm_id = normalize_name(low.replace("_", " ").replace("-", " "))
    if norm_id in name_map:
        target = name_map[norm_id]
        if target == "1TV.ge" and low.endswith(".ru"):
            return None
        return target

    return None


def fetch_and_parse_feed(
    url: str,
    ssl_ctx: ssl.SSLContext,
    exact_map: dict[str, str],
    base_map: dict[str, str],
    name_map: dict[str, str],
    window_start: datetime,
    window_end: datetime,
    timeout: int = 15,
    max_seconds: float = 25.0,
) -> tuple[str, bool, float, int, dict[str, list[tuple[datetime, datetime, str]]], str]:
    t0 = time.monotonic()
    deadline = t0 + max_seconds
    try:
        req = urllib.request.Request(
            url,
            headers={
                "User-Agent": USER_AGENT,
                "Accept-Encoding": "identity",
            },
        )
        with urllib.request.urlopen(req, timeout=timeout, context=ssl_ctx) as resp:
            chunks = []
            total = 0
            while True:
                if time.monotonic() > deadline:
                    raise TimeoutError(f"Download exceeded {max_seconds:.0f}s budget")
                chunk = resp.read(65536)
                if not chunk:
                    break
                total += len(chunk)
                if total > MAX_FEED_DOWNLOAD_BYTES:
                    raise ValueError(f"Feed exceeds {MAX_FEED_DOWNLOAD_BYTES // (1024 * 1024)} MB cap")
                chunks.append(chunk)
            raw_bytes = b"".join(chunks)

        if not raw_bytes:
            return url, True, time.monotonic() - t0, 0, {}, ""

        if raw_bytes[:2] == b"\x1f\x8b":
            xml_stream: io.BufferedIOBase = gzip.GzipFile(fileobj=io.BytesIO(raw_bytes))
        else:
            xml_stream = io.BytesIO(raw_bytes)

        src_to_canonical: dict[str, str] = {}
        feed_programs: dict[str, list[tuple[datetime, datetime, str]]] = {}
        root_elem = None
        processed = 0

        try:
            for event, elem in ET.iterparse(xml_stream, events=("start", "end")):
                if event == "start":
                    if root_elem is None:
                        root_elem = elem
                    continue

                tag = elem.tag
                if "}" in tag:
                    tag = tag.rsplit("}", 1)[-1]

                if tag == "channel":
                    src_id = (elem.attrib.get("id") or "").strip()
                    if src_id:
                        dns = [
                            (dn.text or "").strip()
                            for dn in elem.findall("display-name")
                            if dn.text and dn.text.strip()
                        ]
                        matched = match_source_channel_id(src_id, dns, exact_map, base_map, name_map)
                        if matched:
                            src_to_canonical[src_id] = matched
                    elem.clear()
                    if root_elem is not None:
                        root_elem.clear()

                elif tag == "programme":
                    processed += 1
                    if processed % 2000 == 0 and time.monotonic() > deadline:
                        break
                    src_ch = (elem.attrib.get("channel") or "").strip()
                    canonical = src_to_canonical.get(src_ch)
                    if canonical is None and src_ch:
                        matched = match_source_channel_id(src_ch, [], exact_map, base_map, name_map)
                        if matched:
                            canonical = matched
                            src_to_canonical[src_ch] = matched

                    if canonical is not None:
                        start_dt = parse_xmltv_time(elem.attrib.get("start"))
                        stop_dt = parse_xmltv_time(elem.attrib.get("stop"))
                        if (
                            start_dt is not None
                            and stop_dt is not None
                            and stop_dt > start_dt
                            and stop_dt > window_start
                            and start_dt < window_end
                        ):
                            title_el = elem.find("title")
                            title = WS_RE.sub(" ", (title_el.text or "").strip()) if title_el is not None else ""
                            if title:
                                feed_programs.setdefault(canonical, []).append((start_dt, stop_dt, title))
                    elem.clear()
                    if root_elem is not None:
                        root_elem.clear()
        finally:
            xml_stream.close()

        return url, True, time.monotonic() - t0, len(raw_bytes), feed_programs, ""
    except Exception as exc:
        return url, False, time.monotonic() - t0, 0, {}, f"{type(exc).__name__}: {exc}"


def render_xmltv_bytes(
    canonical_names: dict[str, str],
    collected: dict[str, list[tuple[datetime, datetime, str]]],
    horizon_end: datetime,
) -> tuple[bytes, int, int]:
    parts: list[str] = [
        '<?xml version="1.0" encoding="UTF-8"?>\n',
        '<tv generator-info-name="CurlyPlay-EPG">\n',
    ]

    matched_channels = [cid for cid in canonical_names if cid in collected and collected[cid]]
    prog_count = 0

    for cid in matched_channels:
        cname = canonical_names[cid]
        parts.append(
            f'<channel id="{escape(cid)}"><display-name>{escape(cname)}</display-name></channel>\n'
        )

    for cid in matched_channels:
        seen: set[tuple[datetime, datetime]] = set()
        items = sorted(collected[cid], key=lambda x: (x[0], x[1]))
        esc_cid = escape(cid)
        for start_dt, stop_dt, title in items:
            if start_dt >= horizon_end:
                continue
            key = (start_dt, stop_dt)
            if key in seen:
                continue
            seen.add(key)
            parts.append(
                f'<programme start="{format_xmltv_utc(start_dt)}" '
                f'stop="{format_xmltv_utc(stop_dt)}" '
                f'channel="{esc_cid}"><title>{escape(title)}</title></programme>\n'
            )
            prog_count += 1

    parts.append("</tv>\n")
    xml_bytes = "".join(parts).encode("utf-8")

    gz_buf = io.BytesIO()
    with gzip.GzipFile(filename="epg.xml", mode="wb", fileobj=gz_buf, compresslevel=9, mtime=0) as gz:
        gz.write(xml_bytes)
    return gz_buf.getvalue(), len(matched_channels), prog_count


def main() -> int:
    parser = argparse.ArgumentParser(description="Build lightweight personal XMLTV epg.xml.gz for CurlyPlay.")
    parser.add_argument("--channels", default="channels.json", help="Path to channels.json")
    parser.add_argument("--output", default="epg.xml.gz", help="Output gzipped XMLTV file")
    parser.add_argument("--hours-back", type=int, default=12, help="Past window hours (default: 12)")
    parser.add_argument("--hours-ahead", type=int, default=48, help="Future window hours (default: 48)")
    parser.add_argument("--timeout", type=int, default=15, help="Per-feed HTTP socket timeout in seconds")
    parser.add_argument("--max-seconds", type=float, default=35.0, help="Per-feed wall-clock budget in seconds")
    parser.add_argument("--workers", type=int, default=5, help="Parallel fetch/parse workers")
    args = parser.parse_args()

    canonical_names, exact_map, base_map, name_map = load_targets(args.channels)
    if not canonical_names:
        print("No channels with epgId found in channels.json.", file=sys.stderr, flush=True)
        return 1

    now_utc = datetime.now(timezone.utc)
    window_start = now_utc - timedelta(hours=args.hours_back)
    window_end = now_utc + timedelta(hours=args.hours_ahead)
    ssl_ctx = ssl.create_default_context()

    print(
        f"Building personal EPG for {len(canonical_names)} channels "
        f"(window: -{args.hours_back}h .. +{args.hours_ahead}h UTC)...",
        flush=True,
    )

    def run_one(feed_url: str):
        return fetch_and_parse_feed(
            url=feed_url,
            ssl_ctx=ssl_ctx,
            exact_map=exact_map,
            base_map=base_map,
            name_map=name_map,
            window_start=window_start,
            window_end=window_end,
            timeout=args.timeout,
            max_seconds=args.max_seconds,
        )

    results_by_idx: dict[int, tuple] = {}
    with ThreadPoolExecutor(max_workers=args.workers) as pool:
        future_to_idx = {pool.submit(run_one, u): idx for idx, u in enumerate(DEFAULT_FEEDS)}
        for fut in as_completed(future_to_idx):
            idx = future_to_idx[fut]
            res = fut.result()
            results_by_idx[idx] = res
            url, ok, elapsed, raw_size, feed_progs, err_msg = res
            if ok:
                mb = raw_size / (1024 * 1024)
                p_total = sum(len(v) for v in feed_progs.values())
                print(
                    f"  [DONE] {elapsed:5.1f}s ({mb:4.1f} MB)  found {len(feed_progs):3d} ch / {p_total:5d} progs  <- {url}",
                    flush=True,
                )
            else:
                print(f"  [SKIP] {elapsed:5.1f}s  {err_msg}  <- {url}", flush=True)

    collected: dict[str, list[tuple[datetime, datetime, str]]] = {}
    feeds_ok = 0

    for idx in range(len(DEFAULT_FEEDS)):
        url, ok, _, _, feed_progs, _ = results_by_idx[idx]
        if not ok:
            continue
        feeds_ok += 1
        for cid, progs in feed_progs.items():
            if progs and cid not in collected:
                collected[cid] = progs

    if not collected:
        if os.path.exists(args.output):
            print("WARNING: No EPG programmes collected; preserving existing epg.xml.gz.", flush=True)
            return 0
        gz_bytes, ch_cnt, prog_cnt = render_xmltv_bytes(canonical_names, {}, window_end)
    else:
        gz_bytes = b""
        ch_cnt = 0
        prog_cnt = 0
        for ahead_h in (args.hours_ahead, 36, 24, 18, 12, 6):
            horizon = now_utc + timedelta(hours=min(args.hours_ahead, ahead_h))
            gz_bytes, ch_cnt, prog_cnt = render_xmltv_bytes(canonical_names, collected, horizon)
            if len(gz_bytes) <= MAX_GZIP_BYTES:
                if ahead_h < args.hours_ahead:
                    print(
                        f"  [TRIM] Trimmed future horizon to +{ahead_h}h to keep size under 300 KB.",
                        flush=True,
                    )
                break

    tmp_path = f"{args.output}.tmp"
    with open(tmp_path, "wb") as out_f:
        out_f.write(gz_bytes)
    os.replace(tmp_path, args.output)

    size_kb = len(gz_bytes) / 1024.0
    print(
        f"Done: {ch_cnt}/{len(canonical_names)} channels matched, "
        f"{prog_cnt} programmes, {feeds_ok}/{len(DEFAULT_FEEDS)} feeds OK, "
        f"output={args.output} ({size_kb:.1f} KB gzipped).",
        flush=True,
    )
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
