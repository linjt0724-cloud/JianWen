#!/usr/bin/env python3
"""Verify a stable JianWen upgrade and write release metadata; never signs or uploads."""
import argparse
import hashlib
import json
import re
import subprocess
from dataclasses import dataclass
from pathlib import Path

REPO = "linjt0724-cloud/JianWen"
STABLE_PACKAGE = "com.ljt.news"
# Verified from the original public v0.3.6 APK. Certificate, not a private key.
STABLE_CERT = "194020865174a1f7747f581ec673d1504a84e7d3d34e69e6504a8daccfc97e8c"
HEX = re.compile(r"[0-9a-f]{64}")
TAG = re.compile(r"v(?:0|[1-9]\d*)\.(?:0|[1-9]\d*)\.(?:0|[1-9]\d*)")
APK_NAME = re.compile(r"[A-Za-z0-9][A-Za-z0-9._-]{0,99}\.apk")
PACKAGE = re.compile(r"package: name='([^']+)' versionCode='([0-9]+)' versionName='([^']+)'(?: |$)")
SIGNER = re.compile(r"^Signer #[0-9]+ certificate SHA-256 digest: ([0-9a-fA-F]{64})\s*$", re.M)


class GateError(ValueError):
    pass


@dataclass(frozen=True)
class Apk:
    package: str
    code: int
    name: str
    min_sdk: int
    target_sdk: int
    signer: str
    digest: str
    size: int
    debuggable: bool
    build_commit: str | None = None


def require(condition, note):
    if not condition:
        raise GateError(note)


def run(*argv):
    result = subprocess.run(argv, text=True, capture_output=True, timeout=70,
                            env={"PATH": "/usr/local/bin:/usr/bin:/bin", "LC_ALL": "C.UTF-8"})
    require(result.returncode == 0, f"{Path(argv[0]).name} could not verify the binary")
    return result.stdout


def manifest_commit(aapt_dump):
    blocks = re.split(r"^\s*E: (\S+)[^\n]*\n", aapt_dump, flags=re.M)
    found = []
    for element, attrs in zip(blocks[1::2], blocks[2::2]):
        if element != "meta-data":
            continue
        if not re.search(r'^\s*A: android:name\([^)]*\)="com\.ljt\.news\.BUILD_COMMIT"', attrs, re.M):
            continue
        commit = re.search(r'^\s*A: android:value\([^)]*\)="([0-9a-f]{40})"', attrs, re.M)
        found.append(commit[1] if commit else None)
    return found[0] if len(found) == 1 else None


def inspect_apk(apk, aapt, apksigner):
    require(apk.is_file(), "missing APK")
    first = run(aapt, "dump", "badging", str(apk))
    match = next((PACKAGE.match(l) for l in first.splitlines() if l.startswith("package:")), None)
    a = re.search(r"^sdkVersion:'(\d+)'$", first, re.M)
    b = re.search(r"^targetSdkVersion:'(\d+)'$", first, re.M)
    require(match and a and b, "APK package or SDK metadata unreadable")
    embedded = manifest_commit(run(aapt, "dump", "xmltree", str(apk), "AndroidManifest.xml"))
    sig = run(apksigner, "verify", "--print-certs", str(apk))
    certs = SIGNER.findall(sig)
    require(len(certs) == 1, "APK must verify with exactly one signer")
    with apk.open("rb") as f:
        digest = hashlib.file_digest(f, "sha256").hexdigest()
    package, code, name = match.groups()
    return Apk(package, int(code), name, int(a[1]), int(b[1]), certs[0].lower(), digest,
               apk.stat().st_size, bool(re.search(r"^application-debuggable(?:\s|$)", first, re.M)), embedded)


def stable_manifest(base, new, baseline_sha, tag, commit, asset, signer=STABLE_CERT):
    require(HEX.fullmatch(baseline_sha) and baseline_sha == base.digest, "trusted baseline digest differs")
    require(TAG.fullmatch(tag), "stable releases require a vX.Y.Z tag")
    require(re.fullmatch(r"[0-9a-f]{40}", commit), "expected a full source commit SHA")
    require(APK_NAME.fullmatch(asset), "invalid APK asset name")
    require(base.package == new.package == STABLE_PACKAGE, "candidate and baseline package IDs differ from stable")
    require(base.signer == new.signer == signer, "candidate or baseline signer differs from stable")
    require(not base.debuggable and not new.debuggable, "debug APK cannot enter stable releases")
    require(new.code > base.code, "candidate versionCode must be higher than installed versionCode")
    require(tag == f"v{new.name}", "release tag must match the candidate APK versionName")
    require(new.build_commit == commit, "candidate APK lacks the expected embedded commit")
    require(new.min_sdk <= base.min_sdk, "candidate drops an Android version supported by the baseline")
    require(new.target_sdk >= base.target_sdk, "candidate target SDK regressed")
    require(0 < new.size <= 100 * 1024 * 1024 and HEX.fullmatch(new.digest), "invalid candidate size or digest")
    root = f"https://github.com/{REPO}/releases"
    return dict(schema=1, channel="stable", package=new.package, versionCode=new.code,
                versionName=new.name, minSdk=new.min_sdk, targetSdk=new.target_sdk,
                signerSha256=new.signer, sha256=new.digest, sizeBytes=new.size, commit=commit,
                previousApkSha256=base.digest, tag=tag, releaseUrl=f"{root}/tag/{tag}",
                apkUrl=f"{root}/download/{tag}/{asset}")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    for name in ("previous_apk", "candidate_apk", "output"):
        parser.add_argument(name, type=Path)
    for name in ("aapt", "apksigner", "baseline-sha", "tag", "commit"):
        parser.add_argument("--"+name, required=True)
    arg = parser.parse_args()
    try:
        base = inspect_apk(arg.previous_apk, arg.aapt, arg.apksigner)
        new = inspect_apk(arg.candidate_apk, arg.aapt, arg.apksigner)
        verified = stable_manifest(base, new, arg.baseline_sha, arg.tag, arg.commit, arg.candidate_apk.name)
        with arg.output.open("x", encoding="utf-8") as f:
            json.dump(verified, f, ensure_ascii=False, indent=2)
            f.write("\n")
    except (OSError, GateError, subprocess.TimeoutExpired) as e:
        parser.exit(2, f"Stable release refused: {e}\n")
    print("Stable release metadata verified, not published.")


if __name__ == "__main__":
    main()
