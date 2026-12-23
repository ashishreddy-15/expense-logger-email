#!/usr/bin/env python3
"""Verify reflective entry points in the actual optimized APK without touching a device.

Requires SDK cmdline-tools (apkanalyzer). Run after :app:assembleRelease.
Checks WorkManager startup, TLS mail-provider constructors and MIME body handlers.
"""
import os
from pathlib import Path
import shutil
import subprocess
import sys

ROOT = Path(__file__).resolve().parents[1]
APK = ROOT / "app/build/outputs/apk/release/app-release-unsigned.apk"
MAPPING = ROOT / "app/build/outputs/mapping/release/mapping.txt"


def analyzer_path():
    found = shutil.which("apkanalyzer")
    if found:
        return found
    sdk = os.environ.get("ANDROID_HOME") or os.environ.get("ANDROID_SDK_ROOT")
    properties = ROOT / "local.properties"
    if not sdk and properties.exists():
        sdk = next((line.split("=", 1)[1].strip() for line in properties.read_text().splitlines()
                    if line.startswith("sdk.dir=")), None)
    if sdk:
        for candidate in [Path(sdk) / "cmdline-tools/latest/bin/apkanalyzer",
                          *sorted(Path(sdk).glob("cmdline-tools/*/bin/apkanalyzer"))]:
            if candidate.is_file():
                return str(candidate)
    raise RuntimeError("Install SDK cmdline-tools and set ANDROID_HOME or local.properties sdk.dir.")


def main():
    if not APK.is_file() or not MAPPING.is_file():
        raise RuntimeError("Build the release APK first: ./gradlew :app:assembleRelease")
    analyzer = analyzer_path()
    names = {}
    for line in MAPPING.read_text().splitlines():
        if line and not line.startswith((" ", "#")) and " -> " in line:
            original, renamed = line.rstrip(":").split(" -> ", 1)
            names[original] = renamed

    def descriptor(name):
        return "L" + names.get(name, name).replace(".", "/") + ";"

    store_constructor = "<init>(" + descriptor("jakarta.mail.Session") + descriptor("jakarta.mail.URLName") + ")V"
    required = {
        "androidx.work.impl.WorkDatabase_Impl": "<init>()V",
        "org.eclipse.angus.mail.imap.IMAPSSLStore": store_constructor,
        "org.eclipse.angus.mail.gimap.GmailSSLStore": store_constructor,
        **{"org.eclipse.angus.mail.handlers." + handler: "<init>()V" for handler in
           ("text_plain", "text_html", "text_xml", "multipart_mixed", "message_rfc822")},
    }
    for class_name, method in required.items():
        result = subprocess.run([analyzer, "dex", "code", "--class", class_name, "--method", method, str(APK)],
                                capture_output=True, text=True, timeout=60)
        if result.returncode or ".method public constructor " + method not in result.stdout:
            raise RuntimeError(f"Release APK is missing public reflective constructor: {class_name} {method}")
        print("PASS:", class_name)
    print("Release runtime entry points verified (no device, credentials or network used).")


if __name__ == "__main__":
    try:
        main()
    except (RuntimeError, OSError, subprocess.TimeoutExpired) as error:
        print(str(error), file=sys.stderr)
        sys.exit(1)
