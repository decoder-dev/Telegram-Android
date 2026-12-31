#!/usr/bin/env python3
"""Install the verified previous stable APK then update in place on a disposable offline emulator."""
import argparse
import hashlib
import json
from pathlib import Path
import re
import subprocess
import time
from signed_theme_evidence import STAGES, verify_theme, png_samples

PACKAGE = "org.telegram.messenger.web"
ACTIVITY = PACKAGE + "/org.telegram.ui.LaunchActivity"
PREVIOUS_SHA = "e5e9042f7467cfe42ccefc8c206415afaaca642f9817643c2ac4842131cfa5a9"
PREVIOUS_CODE = 74239
BASELINES = {
    "13.4.6": (PREVIOUS_CODE, PREVIOUS_SHA),
    "13.5.0": (74949, "b35dfcf395adbb60206d346025f6a51f8d43c7107f06574ad603ed708a515b9c"),
}
LATEST_CODE = max(code for code, _ in BASELINES.values())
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


def assert_upgrade(old, new, target_code, baseline_code):
    require(old["version_code"] == baseline_code and new["version_code"] == target_code > baseline_code,
            "unexpected installed version/downgrade")
    require(old["uid"] == new["uid"], "UID changed on upgrade")
    require(old["first_install_time"] == new["first_install_time"], "first install time changed; not in-place")


def assert_clean(crash, events):
    require(not any(PACKAGE in line for line in crash.splitlines()), "App crash buffer contains package")
    require(not any(PACKAGE in line and re.search(r"\bam_(?:crash|anr)\b", line)
                    for line in events.splitlines()), "App crash/ANR in Android event buffer")


def resumed(activities):
    return any(re.search(r"(?:mResumedActivity|topResumedActivity)\s*[=:].*\bu0\s+"+re.escape(PACKAGE)+r"/(?:org\.telegram\.ui\.LaunchActivity|\.LaunchActivity)(?=[}\s])",line)
               for line in activities.splitlines())


def assert_launch(result):
    require(result.splitlines().count("Status: ok")==1 and result.splitlines().count("Activity: "+ACTIVITY)==1
            and "Error:" not in result,"launcher did not start exact activity")


OFFLINE_STATE = {"airplane_mode_on":"1","wifi_on":"0","mobile_data":"0"}


def assert_offline(values):
    require(values==OFFLINE_STATE,
            "airplane mode/Wi-Fi/mobile data offline state not verified")


def read_offline(adb, record, stage, deadline=None, clock=time.monotonic):
    """Read only the original exact Global settings; never synthesize or fix a value."""
    raw = {}
    error = None
    key = None
    try:
        for key in OFFLINE_STATE:
            timeout = 180 if deadline is None else min(5, deadline-clock())
            require(timeout > 0, "offline settings read deadline expired")
            raw[key] = adb("shell","settings","get","global",key,timeout=timeout)
        return {key:value.strip() for key,value in raw.items()}
    except (ValueError, OSError, subprocess.SubprocessError) as exc:
        error = type(exc).__name__
        raise
    finally:
        # Keep exact command stdout, including partial reads and wrong/missing
        # values, before any strict comparison or timeout can discard evidence.
        record({"stage":stage,"raw":raw,"error":error,"failed_key":key if error else None})


def settle_offline(adb, record, *, timeout=30, clock=time.monotonic, sleep=time.sleep):
    """Only before the first install, allow initial OS radio state to settle.
    Two consecutive exact complete snapshots are mandatory; a command error,
    missing read or missed deadline cannot count as success.
    """
    deadline = clock()+timeout
    consecutive = 0
    while clock()<deadline:
        values = read_offline(adb,record,"initial-settle",deadline,clock)
        if clock()>=deadline:
            break
        consecutive = consecutive+1 if values==OFFLINE_STATE else 0
        if consecutive==2:
            assert_offline(values)
            return
        sleep(min(0.5,max(0,deadline-clock())))
    raise ValueError("airplane mode/Wi-Fi/mobile data offline state not verified before install (settle deadline)")


def smoke(a):
    require(re.fullmatch(r"[0-9a-f]{40}", a.commit), "full commit required")
    require(a.serial.startswith("emulator-"), "only a disposable emulator may be used")
    require(re.fullmatch(r"\d+\.\d+\.\d+(?:-rc\.\d+)?", a.version), "invalid version")
    baseline_code, baseline_sha = BASELINES[a.baseline]
    require(a.version not in BASELINES and a.code > LATEST_CODE, "target must be a distinct newer version than both published stable APKs")
    a.output.mkdir(parents=True, exist_ok=True)
    require(sha(a.old) == baseline_sha, "published previous APK hash mismatch")
    new = a.new / f"BananaGram-{a.version}-release.apk"
    digest = sha(new)
    require(re.fullmatch(rf"{digest} [ *](?:\./)?{re.escape(new.name)}\s*",
                          (a.new / "SHA256SUMS").read_text()), "new artifact checksum mismatch")
    info = (a.new / "build-info.txt").read_text().splitlines()
    for line in (f"Version: {a.version}", f"Commit: {a.commit}", f"Package: {PACKAGE}", f"VersionCode: {a.code}"):
        require(info.count(line) == 1, "artifact build-info mismatch: " + line)
    verify_apk(a.old, a.tools, baseline_code, a.baseline)
    verify_apk(new, a.tools, a.code, a.version)

    def adb(*args, **kwargs):
        return run("adb", "-s", a.serial, *args, **kwargs)

    def record_offline(snapshot):
        with (a.output/"offline-readbacks.jsonl").open("a") as stream:
            stream.write(json.dumps(snapshot)+"\n")

    def verify_offline(stage=None):
        values=read_offline(adb,record_offline,stage or "checkpoint")
        assert_offline(values)
        if stage is not None:(a.output/f"offline-{stage}.json").write_text(json.dumps(values)+"\n")

    def verify_pid(expected,stage=None):
        actual=adb("shell","pidof",PACKAGE,timeout=10).strip()
        require(re.fullmatch(r"[1-9]\d*",actual) is not None and actual==expected,
                "app process exited/restarted during native theme proof")
        if stage is not None:(a.output/f"{stage}-pid.txt").write_text(actual+"\n")

    def theme(stage,expected_pid):
        expected=STAGES[stage]
        deadline=time.monotonic()+60
        last_error=None
        # One actual screenshot and immediately paired native hierarchy per poll.
        # No repeated tap or direct preference mutation; only wait for real state.
        while time.monotonic()<deadline:
            verify_offline()
            verify_pid(expected_pid)
            try:
                adb("shell","rm","-f","/data/local/tmp/banana-signed-theme.xml",timeout=10)
                dumped=adb("shell","uiautomator","dump","/data/local/tmp/banana-signed-theme.xml",timeout=20)
                require("UI hierchary dumped to: /data/local/tmp/banana-signed-theme.xml" in dumped or
                        "UI hierarchy dumped to: /data/local/tmp/banana-signed-theme.xml" in dumped,"native hierarchy dump unavailable")
                xml=adb("shell","cat","/data/local/tmp/banana-signed-theme.xml",timeout=10)
                image=adb("exec-out","screencap","-p",binary=True,timeout=10)
                evidence=verify_theme(xml,image,expected)
                activities=adb("shell","dumpsys","activity","activities",timeout=10)
                require(resumed(activities),"theme control is not in foreground launcher")
            except (ValueError, OSError, subprocess.SubprocessError) as error:
                last_error=error;time.sleep(1);continue
            # No restart between launch and actual native screenshot evidence.
            verify_pid(expected_pid,stage)
            assert_clean(*logs(stage))
            (a.output/f"{stage}-activity.log").write_text(activities[-250000:])
            (a.output/f"{stage}.xml").write_text(xml)
            (a.output/f"{stage}.png").write_bytes(image)
            verify_offline(stage)
            verify_pid(expected_pid)
            evidence["xml_sha256"]=sha(a.output/f"{stage}.xml")
            evidence["png_sha256"]=sha(a.output/f"{stage}.png")
            return evidence
        raise ValueError(f"Real theme state did not settle: {stage}") from last_error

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
        assert_launch(result)
        # Both fresh and updated process must remain alive and show its real foreground app.
        for _ in range(30):
            activities = adb("shell","dumpsys","activity","activities")
            pid = adb("shell","pidof",PACKAGE).strip()
            if re.fullmatch(r"[1-9]\d*",pid) and resumed(activities):
                break
            time.sleep(1)
        else:
            raise ValueError("App never reached resumed activity")
        # An early crash/restart must not pass even if another activity later starts.
        for _ in range(8):
            time.sleep(2)
            require(adb("shell","pidof",PACKAGE).strip() == pid, "process exited/restarted after launch")
        activities = adb("shell","dumpsys","activity","activities")
        require(resumed(activities), "app lost resumed activity")
        (a.output / f"{stage}-activity.log").write_text(activities[-250000:])
        image = adb("exec-out","screencap","-p",binary=True)
        png_samples(image)
        (a.output / f"{stage}.png").write_bytes(image)
        assert_clean(*logs(stage))
        verify_offline(stage)
        verify_pid(pid,stage)
        return pid

    try:
        require(adb("shell","getprop","ro.kernel.qemu").strip() == "1", "not a disposable emulator")
        require(adb("shell","getprop","ro.build.version.sdk").strip() == str(a.api), "API mismatch")
        require(not any(line.strip() == f"package:{PACKAGE}" for line in adb("shell","pm","list","packages").splitlines()),
                "emulator already contains application; refuse to clear or uninstall")
        adb("shell","cmd","connectivity","airplane-mode","enable")
        adb("shell","svc","wifi","disable")
        adb("shell","svc","data","disable")
        settle_offline(adb,record_offline)
        locale=adb("shell","getprop","persist.sys.locale").strip() or adb("shell","getprop","ro.product.locale").strip()
        require(re.fullmatch(r"en(?:[-_][A-Za-z]{2,8})?",locale) is not None,"fresh English emulator required")
        adb("logcat","-b","crash","-b","events","-c")
        # Fresh strict read immediately before install; no application is
        # installed if initial settlement or this final read fails.
        verify_offline("before-install")
        require("Success" in adb("install","--no-streaming",a.old,timeout=300), "previous APK install failed")
        before = state("previous")
        require(before["version_code"] == baseline_code, "old version mismatch")
        previous_pid=launch("previous")
        verify_offline()
        themes={}
        themes["theme-light"]=theme("theme-light",previous_pid)
        x,y=themes["theme-light"]["tap"]
        adb("shell","input","tap",x,y)
        theme_tap={"package":PACKAGE,"label":themes["theme-light"]["label"],"point":[x,y],"method":"adb shell input tap"}
        themes["theme-dark"]=theme("theme-dark",previous_pid)
        adb("shell","am","force-stop",PACKAGE)
        relaunched_pid=launch("previous-relaunch")
        themes["theme-old-relaunch"]=theme("theme-old-relaunch",relaunched_pid)
        require(state("previous-relaunch")==before,"old APK identity changed during theme persistence check")
        verify_offline()
        adb("shell","am","force-stop",PACKAGE)
        # The only install after the initial setup is adb install -r; no uninstall, clear, or data reset.
        require("Success" in adb("install","-r","--no-streaming",new,timeout=300), "in-place upgrade failed")
        after = state("updated")
        assert_upgrade(before,after,a.code,baseline_code)
        updated_pid=launch("updated")
        themes["theme-new"]=theme("theme-new",updated_pid)
        verify_offline()
        verify_pid(updated_pid,"final-verified")
        assert_clean(*logs("final-verified"))
        (a.output / "upgrade.json").write_text(json.dumps({
            "commit": a.commit, "api": a.api, "package": PACKAGE, "old_sha256": baseline_sha, "baseline": a.baseline, "target_version": a.version, "signer": SIGNER,
            "new_sha256": digest, "old": before, "new": after, "offline": True,
            "authenticated_account": False, "locale": locale, "intro_theme_preference": themes, "theme_tap": theme_tap, "result": "success"
        }, indent=2) + "\n")
        print("Signed in-place upgrade passed: same package, UID and first install time; both versions launched offline; Intro dark theme persisted through old restart and update.")
    finally:
        try:
            logs("final")
        except (ValueError, OSError, subprocess.SubprocessError):
            pass


def main():
    p = argparse.ArgumentParser(description=__doc__)
    p.add_argument("--baseline",choices=tuple(BASELINES),required=True)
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
