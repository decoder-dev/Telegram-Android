#!/usr/bin/env python3
"""Verify both pinned, independent offline signed-upgrade proofs against one release APK."""
import argparse
import hashlib
import json
from pathlib import Path
import re

from signed_theme_evidence import STAGES, verify_theme, png_samples
from signed_upgrade_smoke import BASELINES, LATEST_CODE, PACKAGE, SIGNER, assert_upgrade, assert_clean, package_state, require, resumed, assert_launch, assert_offline, sha


def verify(release, evidence, commit, version, code):
    require(re.fullmatch(r"[0-9a-f]{40}",commit) is not None,"full commit required")
    require(re.fullmatch(r"\d+\.\d+\.\d+(?:-rc\.\d+)?",version) is not None,"invalid version")
    require(version not in BASELINES and code > LATEST_CODE,"target must be a distinct newer version than both published APKs")
    apk=release/f"BananaGram-{version}-release.apk"
    require(list(release.glob("*.apk"))==[apk] and apk.is_file(),"exactly one release APK required")
    with apk.open("rb") as handle:
        digest=hashlib.file_digest(handle,"sha256").hexdigest()
    require(re.fullmatch(rf"{digest} [ *](?:\./)?{re.escape(apk.name)}\s*", (release/"SHA256SUMS").read_text()) is not None,
            "release checksum mismatch")
    info=(release/"build-info.txt").read_text().splitlines()
    for line in (f"Commit: {commit}", f"Version: {version}",f"Package: {PACKAGE}",f"VersionCode: {code}"):
        require(info.count(line)==1,"release build-info mismatch: "+line)
    expected={f"android-signed-upgrade-{commit}-{baseline}" for baseline in BASELINES}
    require({p.name for p in evidence.iterdir()}==expected,"missing or extra baseline evidence")
    for baseline,(old_code,old_sha) in BASELINES.items():
        root=evidence/f"android-signed-upgrade-{commit}-{baseline}"
        data=json.loads((root/"upgrade.json").read_text())
        for key,val in {"commit":commit,"version":version,"baseline":baseline,"api":33,"package":PACKAGE,
                        "old_sha256":old_sha,"new_sha256":digest,"signer":SIGNER,"result":"success"}.items():
            field="target_version" if key=="version" else key
            require(data.get(field)==val,"upgrade evidence mismatch: "+field)
        require(data.get("offline") is True and data.get("authenticated_account") is False,"upgrade must be offline/unsigned-in")
        assert_upgrade(data["old"],data["new"],code,old_code)
        require(isinstance(data["old"]["uid"],int) and data["old"]["uid"]>0 and bool(data["old"]["first_install_time"]),
                "invalid installed package identity")
        require(re.fullmatch(r"en(?:[-_][A-Za-z]{2,8})?",data.get("locale","")) is not None,"missing fresh English locale proof")
        themes=data.get("intro_theme_preference")
        require(isinstance(themes,dict) and set(themes)==set(STAGES),"missing theme persistence evidence")
        def read_pid(stage):
            value=(root/f"{stage}-pid.txt").read_text().strip()
            require(re.fullmatch(r"[1-9]\d*",value) is not None,"missing actual runtime PID")
            return value
        previous_pid=read_pid("previous");relaunched_pid=read_pid("previous-relaunch");updated_pid=read_pid("updated")
        expected_pid={"theme-light":previous_pid,"theme-dark":previous_pid,"theme-old-relaunch":relaunched_pid,"theme-new":updated_pid}
        for stage,label in STAGES.items():
            xml=root/f"{stage}.xml";image=root/f"{stage}.png"
            expected=verify_theme(xml.read_text(),image.read_bytes(),label)
            expected.update({"xml_sha256":sha(xml),"png_sha256":sha(image)})
            require(themes[stage]==expected,"theme state evidence differs from native XML/PNG")
            assert_offline(json.loads((root/f"offline-{stage}.json").read_text()))
            require(read_pid(stage)==expected_pid[stage],"process changed during theme proof")
            require(resumed((root/f"{stage}-activity.log").read_text()),"theme launcher activity not resumed")
            assert_clean((root/f"{stage}-crash.log").read_text(),(root/f"{stage}-events.log").read_text())
        require(data.get("theme_tap")=={"package":PACKAGE,"label":STAGES["theme-light"],"point":themes["theme-light"]["tap"],"method":"adb shell input tap"},"missing exact native theme tap evidence")
        assert_offline(json.loads((root/"offline-before-install.json").read_text()))
        for stage in ("previous","previous-relaunch","updated"):
            png_samples((root/f"{stage}.png").read_bytes())
            assert_launch((root/f"{stage}-launch.log").read_text())
            assert_offline(json.loads((root/f"offline-{stage}.json").read_text()))
            actual_state=package_state((root/f"{stage}-package.log").read_text())
            require(actual_state==data["old" if stage.startswith("previous") else "new"],"package dump differs from upgrade record")
            activity=(root/f"{stage}-activity.log").read_text()
            require(resumed(activity),"startup activity not resumed")
            assert_clean((root/f"{stage}-crash.log").read_text(),(root/f"{stage}-events.log").read_text())
        require(read_pid("final-verified")==updated_pid,"updated process changed after final theme proof")
        assert_clean((root/"final-verified-crash.log").read_text(),(root/"final-verified-events.log").read_text())
    return digest


if __name__=="__main__":
    p=argparse.ArgumentParser(description=__doc__)
    p.add_argument("--release",type=Path,required=True)
    p.add_argument("--evidence",type=Path,required=True)
    p.add_argument("--commit",required=True)
    p.add_argument("--version",required=True)
    p.add_argument("--code",type=int,required=True)
    a=p.parse_args()
    try:
        print("Both pinned signed upgrades verified:",verify(a.release,a.evidence,a.commit,a.version,a.code))
    except (ValueError,OSError,KeyError,TypeError) as error:
        raise SystemExit(str(error))
