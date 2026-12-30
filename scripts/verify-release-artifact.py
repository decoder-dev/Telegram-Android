#!/usr/bin/env python3
"""Verify a downloaded signed Android release artifact independently of CI."""
import argparse
import hashlib
from pathlib import Path
import re
import subprocess
import sys
import zipfile

EXPECTED_SIGNER = "ceed8fcb50535731aeab5d27cd75d02936b0a9e466c0285d0da0baa93d3e5634"
PACKAGE = "org.telegram.messenger.web"


def require(condition, message):
    if not condition:
        raise ValueError(message)


def run(*cmd):
    p = subprocess.run([str(x) for x in cmd], text=True, capture_output=True)
    require(p.returncode == 0, f"Verification command failed: {Path(cmd[0]).name}")
    return p.stdout


def verify(directory, tools, commit, version, version_code, previous_code):
    require(bool(re.fullmatch(r"[0-9a-f]{40}",commit)), "full commit SHA required")
    require(bool(re.fullmatch(r"\d+\.\d+\.\d+",version)), "stable version required")
    require(version_code > previous_code, "versionCode must increase")
    apk = directory / f"BananaGram-{version}-release.apk"
    require(apk.is_file() and 0 < apk.stat().st_size <= 536870912,"missing/oversized APK")
    manifest = (directory/"SHA256SUMS").read_text().splitlines()
    require(len(manifest)==1,"expected one published APK checksum")
    m = re.fullmatch(r"([a-f0-9]{64}) [ *](?:\./)?"+re.escape(apk.name),manifest[0])
    require(m is not None,"checksum names wrong artifact")
    with apk.open("rb") as f:
        digest = hashlib.file_digest(f,"sha256").hexdigest()
    require(m[1]==digest,"APK SHA256 differs from build")
    with zipfile.ZipFile(apk) as archive:
        names=archive.namelist()
        require(len(names)==len(set(names)) and archive.testzip() is None,"invalid APK ZIP")
    info=(directory/"build-info.txt").read_text().splitlines()
    for line in (f"Version: {version}",f"Commit: {commit}",f"Package: {PACKAGE}",
                 f"VersionCode: {version_code}","Automated acceptance tests skipped: false"):
        require(info.count(line)==1,f"build-info missing/ambiguous: {line}")
    badging=run(tools/"aapt","dump","badging",apk)
    for token in (f"package: name='{PACKAGE}'",f"versionCode='{version_code}'",f"versionName='{version}'",
                  "sdkVersion:'33'","targetSdkVersion:'36'","application: label='BananaGram'"):
        require(token in badging,f"actual APK metadata mismatch: {token}")
    require("application-debuggable" not in badging,"APK is debuggable")
    sign=run(tools/"apksigner","verify","--verbose","--print-certs",apk)
    actual=re.findall(r"^Signer #\d+ certificate SHA-256 digest: (\w+)$",sign,re.M)
    require(actual==[EXPECTED_SIGNER],"actual cryptographic signing certificate mismatch")
    require(any(x in sign for x in ("Verified using v2 scheme (APK Signature Scheme v2): true",
                                      "Verified using v3 scheme (APK Signature Scheme v3): true")),
            "APK missing v2/v3 signing")
    scripts=Path(__file__).resolve().parent
    run(sys.executable,scripts/"check-apk-native-pages.py",apk)
    run(sys.executable,scripts/"check-theme-reflection.py",directory/"mapping.txt","--apk",apk)
    run(sys.executable,scripts/"check-proxy-resolver-jni.py",apk)
    run(tools/"zipalign","-c","-P","16","4",apk)
    return digest


def main():
    p=argparse.ArgumentParser(description=__doc__)
    p.add_argument("directory",type=Path)
    p.add_argument("--tools",required=True,type=Path)
    p.add_argument("--commit",required=True)
    p.add_argument("--version",required=True)
    p.add_argument("--version-code",required=True,type=int)
    p.add_argument("--previous-code",required=True,type=int)
    a=p.parse_args()
    try:
        digest=verify(a.directory,a.tools,a.commit,a.version,a.version_code,a.previous_code)
    except (ValueError,OSError,zipfile.BadZipFile) as exc:
        raise SystemExit(str(exc))
    print("Stable APK independently verified, SHA256:",digest)


if __name__=="__main__":
    main()
