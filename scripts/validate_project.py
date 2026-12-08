#!/usr/bin/env python3
"""
CurlyPlay Unified Repository Integrity Validator.

Validates repository artifacts without requiring the Android SDK:
  1. channels.json schema, HTTPS/HTTP URL safety, unique primary URLs & channel keys
  2. version.json schema and version alignment with app/build.gradle.kts
  3. epg.xml.gz gzip integrity, XMLTV well-formedness, size cap, and zero <!DOCTYPE>
  4. AndroidManifest.xml & all XML resources under app/src/main/res/
  5. Python syntax (py_compile) across every script in scripts/
  6. Git tracked-file audit confirming zero keystores, private keys, or secrets

Standard library only — zero external dependencies required.
"""

from __future__ import annotations

import gzip
import json
import os
import py_compile
import re
import subprocess
import sys
import urllib.parse
import xml.etree.ElementTree as ET
from pathlib import Path

REPO_ROOT = Path(__file__).resolve().parent.parent
APP_MAIN = REPO_ROOT / "app" / "src" / "main"
RES_DIR = APP_MAIN / "res"
SCRIPTS_DIR = REPO_ROOT / "scripts"

ALLOWED_RELEASE_PREFIX = "https://github.com/gmepar/CurlyPlay/"
MAX_EPG_GZIP_BYTES = 3 * 1024 * 1024
SEMVER_RE = re.compile(r"^\d+\.\d+\.\d+(?:-[0-9A-Za-z.-]+)?$")
FORBIDDEN_KEYSTORE_EXTS = (".jks", ".keystore", ".p12", ".pfx", ".pem", ".key")
FORBIDDEN_TRACKED_NAMES = {"local.properties", ".env", "output.txt"}
PRIVATE_KEY_MARKERS = (
    "-----BEGIN PRIVATE KEY-----",
    "-----BEGIN RSA PRIVATE KEY-----",
    "-----BEGIN EC PRIVATE KEY-----",
    "-----BEGIN OPENSSH PRIVATE KEY-----",
)
ANDROID_NS = "{http://schemas.android.com/apk/res/android}"


class ValidationReport:
    def __init__(self) -> None:
        self.passed: int = 0
        self.errors: list[str] = []

    def check(self, condition: bool, message: str) -> None:
        if condition:
            self.passed += 1
        else:
            self.errors.append(message)


def is_safe_stream_url(raw_url: str) -> bool:
    url = raw_url.strip()
    if not url or len(url) > 2048:
        return False
    parsed = urllib.parse.urlparse(url)
    if parsed.scheme.lower() not in ("http", "https"):
        return False
    host = (parsed.hostname or "").lower()
    if not host or host in ("localhost", "0.0.0.0", "::1"):
        return False
    if host.startswith(("127.", "169.254.")):
        return False
    return True


def validate_channels(report: ValidationReport) -> None:
    path = REPO_ROOT / "channels.json"
    if not path.is_file():
        report.check(False, "channels.json is missing")
        return

    try:
        doc = json.loads(path.read_text(encoding="utf-8"))
    except Exception as exc:
        report.check(False, f"channels.json invalid JSON: {exc}")
        return

    channels = doc.get("channels") if isinstance(doc, dict) else doc
    report.check(isinstance(channels, list) and len(channels) > 0, "channels.json has empty or invalid 'channels' list")
    if not isinstance(channels, list):
        return

    seen_urls: set[str] = set()
    seen_keys: set[tuple[str, str]] = set()
    categories: set[str] = set()

    for idx, ch in enumerate(channels, start=1):
        if not isinstance(ch, dict):
            report.check(False, f"channels.json entry #{idx} is not an object")
            continue
        name = str(ch.get("name") or "").strip()
        category = str(ch.get("category") or "").strip()
        url = str(ch.get("url") or "").strip()

        report.check(bool(name), f"channels.json entry #{idx} missing 'name'")
        report.check(bool(category), f"channels.json entry #{idx} ({name}) missing 'category'")
        report.check(is_safe_stream_url(url), f"channels.json entry #{idx} ({name}) has unsafe/invalid URL: {url}")
        report.check("/blocked/" not in url.lower(), f"channels.json entry #{idx} ({name}) points to a blocked stub URL")

        if url:
            report.check(url not in seen_urls, f"channels.json duplicate primary URL at #{idx} ({name}): {url}")
            seen_urls.add(url)

        key = (name.lower(), category.lower())
        report.check(key not in seen_keys, f"channels.json duplicate (name, category) at #{idx}: {name} | {category}")
        seen_keys.add(key)
        if category:
            categories.add(category)

        backups = ch.get("backupUrls")
        if backups is not None:
            report.check(isinstance(backups, list), f"channels.json entry #{idx} ({name}) backupUrls must be a list")
            if isinstance(backups, list):
                for b_idx, b_url in enumerate(backups, start=1):
                    b_str = str(b_url or "").strip()
                    report.check(
                        is_safe_stream_url(b_str),
                        f"channels.json entry #{idx} ({name}) backup #{b_idx} invalid URL: {b_str}",
                    )
                    report.check(
                        "/blocked/" not in b_str.lower(),
                        f"channels.json entry #{idx} ({name}) backup #{b_idx} points to a blocked stub URL",
                    )

    print(f"[OK] channels.json: {len(channels)} unique channels across {len(categories)} categories")


def validate_version(report: ValidationReport) -> None:
    v_path = REPO_ROOT / "version.json"
    g_path = REPO_ROOT / "app" / "build.gradle.kts"
    if not v_path.is_file():
        report.check(False, "version.json is missing")
        return

    try:
        ver = json.loads(v_path.read_text(encoding="utf-8"))
    except Exception as exc:
        report.check(False, f"version.json invalid JSON: {exc}")
        return

    report.check(isinstance(ver, dict), "version.json root must be a JSON object")
    if not isinstance(ver, dict):
        return

    vc = ver.get("versionCode")
    vn = str(ver.get("versionName") or "").strip()
    apk_url = str(ver.get("apkUrl") or "").strip()
    notes = str(ver.get("notes") or "").strip()

    report.check(isinstance(vc, int) and vc > 0, f"version.json versionCode must be positive int, got {vc!r}")
    report.check(bool(SEMVER_RE.match(vn)), f"version.json versionName must be semver, got {vn!r}")
    report.check(
        apk_url.startswith(ALLOWED_RELEASE_PREFIX) and apk_url.endswith(".apk"),
        f"version.json apkUrl must use {ALLOWED_RELEASE_PREFIX}*.apk, got {apk_url!r}",
    )
    report.check(bool(notes), "version.json notes must be non-empty")

    if g_path.is_file():
        gradle = g_path.read_text(encoding="utf-8")
        m_code = re.search(r"\bversionCode\s*=\s*(\d+)", gradle)
        m_name = re.search(r'\bversionName\s*=\s*"([^"]+)"', gradle)
        report.check(
            bool(m_code) and int(m_code.group(1)) == vc,
            f"versionCode mismatch: version.json={vc} vs app/build.gradle.kts={m_code.group(1) if m_code else None}",
        )
        report.check(
            bool(m_name) and m_name.group(1) == vn,
            f"versionName mismatch: version.json={vn} vs app/build.gradle.kts={m_name.group(1) if m_name else None}",
        )

    print(f"[OK] version.json: v{vn} (versionCode={vc}) synced with app/build.gradle.kts")


def validate_epg(report: ValidationReport) -> None:
    epg_path = REPO_ROOT / "epg.xml.gz"
    if not epg_path.is_file():
        report.check(False, "epg.xml.gz is missing")
        return

    gz_size = epg_path.stat().st_size
    report.check(0 < gz_size <= MAX_EPG_GZIP_BYTES, f"epg.xml.gz size {gz_size} exceeds 3 MB cap or is empty")

    try:
        with gzip.open(epg_path, "rb") as fh:
            raw_xml = fh.read()
    except Exception as exc:
        report.check(False, f"epg.xml.gz decompression failed: {exc}")
        return

    report.check(b"<!DOCTYPE" not in raw_xml.upper(), "epg.xml.gz contains forbidden <!DOCTYPE declaration (XXE risk)")
    report.check(b"<!ENTITY" not in raw_xml.upper(), "epg.xml.gz contains forbidden <!ENTITY declaration (XXE risk)")

    try:
        root = ET.fromstring(raw_xml)
    except Exception as exc:
        report.check(False, f"epg.xml.gz XML parse error: {exc}")
        return

    report.check(root.tag == "tv", f"epg.xml.gz root element must be <tv>, got <{root.tag}>")
    ch_count = sum(1 for el in root if el.tag == "channel")
    prog_count = sum(1 for el in root if el.tag == "programme")
    report.check(ch_count > 0 and prog_count > 0, f"epg.xml.gz missing channels ({ch_count}) or programmes ({prog_count})")
    print(f"[OK] epg.xml.gz: {gz_size / 1024:.1f} KB, {ch_count} channels, {prog_count} programmes, zero DOCTYPE")


def validate_android_xml(report: ValidationReport) -> None:
    manifest_path = APP_MAIN / "AndroidManifest.xml"
    xml_count = 0

    if manifest_path.is_file():
        try:
            m_tree = ET.parse(manifest_path)
            xml_count += 1
            app_el = m_tree.getroot().find("application")
            report.check(app_el is not None, "AndroidManifest.xml missing <application>")
            if app_el is not None:
                report.check(
                    app_el.attrib.get(f"{ANDROID_NS}allowBackup") == "false",
                    "AndroidManifest.xml must enforce android:allowBackup=\"false\"",
                )
                report.check(
                    app_el.attrib.get(f"{ANDROID_NS}fullBackupContent") == "false",
                    "AndroidManifest.xml must enforce android:fullBackupContent=\"false\"",
                )
        except Exception as exc:
            report.check(False, f"AndroidManifest.xml XML parse error: {exc}")
    else:
        report.check(False, "app/src/main/AndroidManifest.xml is missing")

    if RES_DIR.is_dir():
        for xml_file in sorted(RES_DIR.rglob("*.xml")):
            try:
                tree = ET.parse(xml_file)
                xml_count += 1
            except Exception as exc:
                rel = xml_file.relative_to(REPO_ROOT)
                report.check(False, f"Invalid XML in {rel}: {exc}")
                continue

            if xml_file.parent.name.startswith("layout"):
                for elem in tree.getroot().iter():
                    if elem.tag.endswith("RecyclerView"):
                        rel = xml_file.relative_to(REPO_ROOT)
                        report.check(
                            elem.attrib.get(f"{ANDROID_NS}clipChildren") == "true",
                            f"{rel}: RecyclerView missing android:clipChildren=\"true\"",
                        )
                        report.check(
                            elem.attrib.get(f"{ANDROID_NS}clipToPadding") == "true",
                            f"{rel}: RecyclerView missing android:clipToPadding=\"true\"",
                        )
    else:
        report.check(False, "app/src/main/res directory is missing")

    print(f"[OK] Android XML resources: {xml_count} XML files parsed cleanly")


def validate_python_scripts(report: ValidationReport) -> None:
    if not SCRIPTS_DIR.is_dir():
        report.check(False, "scripts/ directory is missing")
        return

    py_files = sorted(SCRIPTS_DIR.glob("*.py"))
    report.check(len(py_files) > 0, "No Python scripts found in scripts/")
    for py_file in py_files:
        try:
            py_compile.compile(str(py_file), doraise=True)
            report.check(True, f"py_compile {py_file.name}")
        except py_compile.PyCompileError as exc:
            report.check(False, f"Python syntax error in scripts/{py_file.name}: {exc}")

    print(f"[OK] Python scripts: {len(py_files)} file(s) compiled cleanly")


def list_tracked_files() -> list[Path]:
    try:
        res = subprocess.run(
            ["git", "-C", str(REPO_ROOT), "ls-files", "-z"],
            capture_output=True,
            check=True,
        )
        items = [p for p in res.stdout.decode("utf-8", errors="replace").split("\0") if p]
        return [REPO_ROOT / p for p in items]
    except Exception:
        out: list[Path] = []
        for root_dir, dirs, files in os.walk(REPO_ROOT):
            dirs[:] = [d for d in dirs if d not in (".git", ".gradle", "build", "__pycache__")]
            for fn in files:
                out.append(Path(root_dir) / fn)
        return out


def validate_no_secrets_or_keystores(report: ValidationReport) -> None:
    tracked = list_tracked_files()
    report.check(len(tracked) > 0, "Could not enumerate repository files for secret scan")

    for fpath in tracked:
        rel = str(fpath.relative_to(REPO_ROOT)).replace("\\", "/")
        lower = fpath.name.lower()
        report.check(
            not lower.endswith(FORBIDDEN_KEYSTORE_EXTS),
            f"Forbidden keystore/key file tracked in repository: {rel}",
        )
        report.check(
            lower not in FORBIDDEN_TRACKED_NAMES,
            f"Forbidden local/temporary file tracked in repository: {rel}",
        )
        report.check(
            "__pycache__/" not in rel and not lower.endswith(".pyc"),
            f"Compiled Python bytecode tracked in repository: {rel}",
        )

        # Scan small text files for accidental private keys & legacy package leaks
        if fpath.is_file() and fpath.stat().st_size <= 1_048_576:
            if lower.endswith((".gz", ".png", ".jpg", ".jpeg", ".webp", ".ogg", ".mp3", ".wav", ".ico")):
                continue
            try:
                content = fpath.read_text(encoding="utf-8", errors="ignore")
            except Exception:
                continue
            if rel != "scripts/validate_project.py":
                for marker in PRIVATE_KEY_MARKERS:
                    report.check(marker not in content, f"Private key material found in {rel}")
                if rel.startswith("app/"):
                    report.check(
                        "com.mytv.hyundai" not in content,
                        f"Legacy package reference 'com.mytv.hyundai' found in {rel}",
                    )

    print(f"[OK] Secret & keystore scan: {len(tracked)} tracked files clean")


def main() -> int:
    report = ValidationReport()
    validate_channels(report)
    validate_version(report)
    validate_epg(report)
    validate_android_xml(report)
    validate_python_scripts(report)
    validate_no_secrets_or_keystores(report)

    if report.errors:
        print(f"\n[FAIL] {len(report.errors)} validation issue(s) found ({report.passed} checks passed):", file=sys.stderr)
        for err in report.errors:
            print(f"  - {err}", file=sys.stderr)
        return 1

    print(f"\n[PASS] All {report.passed} repository integrity checks passed.")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
