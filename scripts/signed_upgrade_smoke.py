#!/usr/bin/env python3
"""Install the verified previous stable APK then update in place on a disposable offline emulator."""
import argparse
import hashlib
import json
from pathlib import Path
import re
import subprocess
import time

PACKAGE = "org.telegram.messenger.web"
ACTIVITY = PACKAGE + "/org.telegram.ui.LaunchActivity"
PREVIOUS_SHA = "e5e9042f7467cfe42ccefc8c206415afaaca642f9817643c2ac4842131cfa5a9"
PREVIOUS_CODE = 74239
SIGNER = "ceed8fcb50535731aeab5d27cd75d02936b0a9e466c0285d0da0baa93d3e5634"


def require(ok, message):
    if not ok:
        raise ValueError(message)


def run(*cmd, timeout=180, binary=False):
    p = subprocess.run([str(x) for x in cmd], capture_output=True, timeout=timeout)
    require(p.returncode == 0, f"{cmd[0]} {cmd[1:3]} failed: {p.stderr.decode(errors='replace')[-1200:]}")
    return p.stdout if binary else p.stdout.decode(errors="replace")


def sha(path):
    with path.open("rb") as f:
        return hashlib.file_digest(f, "sha256").hexdigest()


def verify_apk(path, tools, code, version):
    badging = run(tools / "aapt", "dump", "badging", path)
    for token in (f"package: name='{PACKAGE}'", f"versionCode='{code}'", f"versionName='{version}'"):
        require(token in badging, f"APK metadata mismatch: {token}")
    require("application-debuggable" not in badging, "debuggable APK")
    sig = run(tools / "apksigner", "verify", "--verbose", "--print-certs", path)
    require(re.findall(r"^Signer #\d+ certificate SHA-256 digest: (\w+)$", sig, re.M) == [SIGNER],
            "signing identity mismatch")
    require(any(f"Verified using v{x} scheme (APK Signature Scheme v{x}): true" in sig for x in (2,3)),
            "APK has no verified v2/v3 signature")


def package_state(dump):
    def field(pattern, name):
        match = re.search(pattern, dump, re.M)
        require(match, f"Missing package {name}")
        return match.group(1)
    return {"uid": int(field(r"^\s*(?:userId|appId)=(\d+)\b","UID")),
            "version_code": int(field(r"^\s*versionCode=(\d+)\b","version code")),
            "first_install_time": field(r"^\s*firstInstallTime=(.+)$","first install time").strip()}


def assert_upgrade(old, new, target_code):
    require(old["version_code"] == PREVIOUS_CODE and new["version_code"] == target_code > PREVIOUS_CODE,
            "unexpected installed version/downgrade")
    require(old["uid"] == new["uid"], "UID changed on upgrade")
    require(old["first_install_time"] == new["first_install_time"], "first install time changed; not in-place")


def assert_clean(crash, events):
    require(not any(PACKAGE in line for line in crash.splitlines()), "App crash buffer contains package")
    require(not any(PACKAGE in line and re.search(r"\bam_(?:crash|anr)\b", line)
                    for line in events.splitlines()), "App crash/ANR in Android event buffer")


def smoke(a):
    require(re.fullmatch(r"[0-9a-f]{40}", a.commit), "full commit required")
    require(a.serial.startswith("emulator-"), "only a disposable emulator may be used")
    require(re.fullmatch(r"\d+\.\d+\.\d+(?:-rc\.\d+)?", a.version), "invalid version")
    require(a.code > PREVIOUS_CODE, "target must be newer than previous stable")
    a.output.mkdir(parents=True, exist_ok=True)
    require(sha(a.old) == PREVIOUS_SHA, "published previous APK hash mismatch")
    new = a.new / f"BananaGram-{a.version}-release.apk"
    digest = sha(new)
    require(re.fullmatch(rf"{digest} [ *](?:\./)?{re.escape(new.name)}\s*",
                          (a.new / "SHA256SUMS").read_text()), "new artifact checksum mismatch")
    info = (a.new / "build-info.txt").read_text().splitlines()
    for line in (f"Version: {a.version}", f"Commit: {a.commit}", f"Package: {PACKAGE}", f"VersionCode: {a.code}"):
        require(info.count(line) == 1, "artifact build-info mismatch: " + line)
    verify_apk(a.old, a.tools, PREVIOUS_CODE, "13.4.6")
    verify_apk(new, a.tools, a.code, a.version)

    def adb(*args, **kwargs):
        return run("adb", "-s", a.serial, *args, **kwargs)

    def logs(stage):
        crash = adb("logcat","-b","crash","-d","-t","4000","-v","threadtime")
        events = adb("logcat","-b","events","-d","-t","4000","-v","threadtime")
        (a.output / f"{stage}-crash.log").write_text(crash[-500000:])
        (a.output / f"{stage}-events.log").write_text(events[-500000:])
        return crash, events

    def state(stage):
        dump = adb("shell","dumpsys","package",PACKAGE)
        (a.output / f"{stage}-package.log").write_text(dump[:250000])
        return package_state(dump)

    def launch(stage):
        result = adb("shell","am","start","-W","-a","android.intent.action.MAIN","-c",
                     "android.intent.category.LAUNCHER","-n",ACTIVITY)
        (a.output / f"{stage}-launch.log").write_text(result)
        require("Status: ok" in result and "Error:" not in result, "launcher did not start")
        # Both fresh and updated process must remain alive and show its real foreground app.
        for _ in range(30):
            activities = adb("shell","dumpsys","activity","activities")
            pid = adb("shell","pidof",PACKAGE).strip()
            if pid and any(PACKAGE in line and ("mResumedActivity" in line or "topResumedActivity" in line)
                           for line in activities.splitlines()):
                break
            time.sleep(1)
        else:
            raise ValueError("App never reached resumed activity")
        # An early crash/restart must not pass even if another activity later starts.
        for _ in range(8):
            time.sleep(2)
            require(adb("shell","pidof",PACKAGE).strip() == pid, "process exited/restarted after launch")
        activities = adb("shell","dumpsys","activity","activities")
        require(any(PACKAGE in line and ("mResumedActivity" in line or "topResumedActivity" in line)
                    for line in activities.splitlines()), "app lost resumed activity")
        (a.output / f"{stage}-activity.log").write_text(activities[-250000:])
        image = adb("exec-out","screencap","-p",binary=True)
        require(image.startswith(b"\x89PNG\r\n\x1a\n"), "missing screenshot")
        (a.output / f"{stage}.png").write_bytes(image)
        assert_clean(*logs(stage))

    try:
        require(adb("shell","getprop","ro.kernel.qemu").strip() == "1", "not a disposable emulator")
        require(adb("shell","getprop","ro.build.version.sdk").strip() == str(a.api), "API mismatch")
        require(not any(line.strip() == f"package:{PACKAGE}" for line in adb("shell","pm","list","packages").splitlines()),
                "emulator already contains application; refuse to clear or uninstall")
        adb("shell","cmd","connectivity","airplane-mode","enable")
        adb("shell","svc","wifi","disable")
        adb("shell","svc","data","disable")
        require(adb("shell","settings","get","global","airplane_mode_on").strip() == "1", "offline mode not enabled")
        adb("logcat","-b","crash","-b","events","-c")
        require("Success" in adb("install","--no-streaming",a.old,timeout=300), "previous APK install failed")
        before = state("previous")
        require(before["version_code"] == PREVIOUS_CODE, "old version mismatch")
        launch("previous")
        adb("shell","am","force-stop",PACKAGE)
        # The only install after the initial setup is adb install -r; no uninstall, clear, or data reset.
        require("Success" in adb("install","-r","--no-streaming",new,timeout=300), "in-place upgrade failed")
        after = state("updated")
        assert_upgrade(before,after,a.code)
        launch("updated")
        (a.output / "upgrade.json").write_text(json.dumps({
            "commit": a.commit, "api": a.api, "package": PACKAGE, "old_sha256": PREVIOUS_SHA,
            "new_sha256": digest, "old": before, "new": after, "offline": True,
            "authenticated_account": False, "result": "success"
        }, indent=2) + "\n")
        print("Signed in-place upgrade passed: same package, UID and first install time; both versions launched offline.")
    finally:
        try:
            logs("final")
        except (ValueError, OSError, subprocess.SubprocessError):
            pass


def main():
    p = argparse.ArgumentParser(description=__doc__)
    p.add_argument("--old",type=Path,required=True)
    p.add_argument("--new",type=Path,required=True,help="signed artifact directory")
    p.add_argument("--tools",type=Path,required=True)
    p.add_argument("--output",type=Path,required=True)
    p.add_argument("--commit",required=True)
    p.add_argument("--version",required=True)
    p.add_argument("--code",type=int,required=True)
    p.add_argument("--api",type=int,required=True)
    p.add_argument("--serial",default="emulator-5554")
    try:
        smoke(p.parse_args())
    except (OSError, ValueError, subprocess.SubprocessError) as e:
        raise SystemExit(str(e))


if __name__ == "__main__":
    main()
