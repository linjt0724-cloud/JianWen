#!/usr/bin/env python3
"""Check manifest and absence of signing in a CI preparation APK. Never publishes."""
import argparse
import hashlib
import re
import subprocess
import zipfile
from pathlib import Path

from verify_android_release import PACKAGE, STABLE_PACKAGE, GateError, manifest_commit, require, run


def check(args):
    require(re.fullmatch(r"[0-9a-f]{40}", args.commit), "expected a full source commit SHA")
    require(re.fullmatch(r"[1-9][0-9]{0,9}", args.code) and 20 < int(args.code) <= 2100000000,
            "invalid candidate versionCode")
    badging = run(str(args.sdk_tools / "aapt"), "dump", "badging", str(args.apk))
    parsed = next((PACKAGE.match(l) for l in badging.splitlines() if l.startswith("package:")), None)
    require(parsed and parsed.groups() == (STABLE_PACKAGE, args.code, args.name),
            "candidate package or version differs from requested preparation")
    require(not re.search(r"^application-debuggable(?:\s|$)", badging, re.M), "APK is debuggable")
    manifest = run(str(args.sdk_tools / "aapt"), "dump", "xmltree", str(args.apk), "AndroidManifest.xml")
    require(manifest_commit(manifest) == args.commit, "APK is not bound to checked-out source")
    with zipfile.ZipFile(args.apk) as z:
        require(not any(re.fullmatch(r"META-INF/[^/]+\.(?:SF|RSA|DSA|EC)", name, re.I)
                        for name in z.namelist()), "unexpected v1 signing metadata")
        central_directory = z.start_dir
    with args.apk.open("rb") as f:
        require(central_directory >= 16, "invalid APK central directory")
        f.seek(central_directory - 16)
        require(f.read(16) != b"APK Sig Block 42", "unexpected APK signing block")
        f.seek(0)
        print(f"Unsigned candidate {hashlib.file_digest(f, 'sha256').hexdigest()}; not installable")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--sdk-tools", type=Path, required=True)
    for key in ("name", "code", "commit"):
        parser.add_argument("--" + key, required=True)
    parser.add_argument("apk", type=Path)
    try:
        check(parser.parse_args())
    except (OSError, GateError, zipfile.BadZipFile, subprocess.TimeoutExpired) as e:
        parser.exit(2, f"Unsigned build refused: {e}\n")
