import hashlib
import json
from pathlib import Path
import tempfile
import unittest
from signed_upgrade_smoke import BASELINES, PACKAGE, SIGNER, ACTIVITY, sha
from signed_theme_evidence import STAGES, LIGHT_LABEL, verify_theme
from test_signed_theme_evidence import png,xml
from verify_signed_upgrade_evidence import verify

COMMIT="a"*40
VERSION="13.5.1"
CODE=74959


class VerifyDualSignedEvidenceTest(unittest.TestCase):
    def fixture(self,root):
        release=root/"release";release.mkdir()
        evidence=root/"evidence";evidence.mkdir()
        apk=release/f"BananaGram-{VERSION}-release.apk";apk.write_bytes(b"synthetic APK for verifier")
        digest=hashlib.sha256(apk.read_bytes()).hexdigest()
        (release/"SHA256SUMS").write_text(f"{digest}  ./{apk.name}\n")
        (release/"build-info.txt").write_text(f"Commit: {COMMIT}\nVersion: {VERSION}\nPackage: {PACKAGE}\nVersionCode: {CODE}\n")
        for baseline,(old_code,old_sha) in BASELINES.items():
            directory=evidence/f"android-signed-upgrade-{COMMIT}-{baseline}";directory.mkdir()
            old=dict(uid=10174,version_code=old_code,first_install_time="2026-12-31 00:47:43")
            new=dict(old,version_code=CODE)
            data=dict(commit=COMMIT,baseline=baseline,target_version=VERSION,api=33,package=PACKAGE,
                      old_sha256=old_sha,new_sha256=digest,signer=SIGNER,result="success",
                      old=old,new=new,offline=True,authenticated_account=False,locale="en-US",intro_theme_preference={})
            offline={"airplane_mode_on":"1","wifi_on":"0","mobile_data":"0"}
            ids={"previous":"1234","theme-light":"1234","theme-dark":"1234","previous-relaunch":"2345",
                 "theme-old-relaunch":"2345","updated":"3456","theme-new":"3456","final-verified":"3456"}
            for stage,pid in ids.items():(directory/f"{stage}-pid.txt").write_text(pid+"\n")
            for stage,label in STAGES.items():
                x=directory/f"{stage}.xml";image=directory/f"{stage}.png"
                x.write_text(xml(label));image.write_bytes(png(250 if label==LIGHT_LABEL else 25))
                record=verify_theme(x.read_text(),image.read_bytes(),label)
                record.update({"xml_sha256":sha(x),"png_sha256":sha(image)})
                data["intro_theme_preference"][stage]=record
                (directory/f"offline-{stage}.json").write_text(json.dumps(offline))
                (directory/f"{stage}-activity.log").write_text(f"topResumedActivity=ActivityRecord{{abcd u0 {ACTIVITY}}} t9}}")
                for log in ("crash","events"):(directory/f"{stage}-{log}.log").write_text("")
            data["theme_tap"]={"package":PACKAGE,"label":LIGHT_LABEL,"point":data["intro_theme_preference"]["theme-light"]["tap"],"method":"adb shell input tap"}
            (directory/"upgrade.json").write_text(json.dumps(data))
            (directory/"offline-before-install.json").write_text(json.dumps(offline))
            for log in ("crash","events"):(directory/f"final-verified-{log}.log").write_text("")
            for stage,state in (("previous",old),("previous-relaunch",old),("updated",new)):
                (directory/f"{stage}.png").write_bytes(png(250 if stage=="previous" else 25))
                (directory/f"{stage}-launch.log").write_text("Status: ok\nActivity: "+ACTIVITY+"\n")
                (directory/f"offline-{stage}.json").write_text(json.dumps(offline))
                (directory/f"{stage}-package.log").write_text(f'appId={state["uid"]}\nversionCode={state["version_code"]}\nfirstInstallTime={state["first_install_time"]}\n')
                (directory/f"{stage}-activity.log").write_text(f"topResumedActivity=ActivityRecord{{abcd u0 {ACTIVITY}}} t9}}")
                for log in ("crash","events"):(directory/f"{stage}-{log}.log").write_text("")
        return release,evidence,digest

    def test_requires_two_exact_same_artifact_independent_proofs(self):
        with tempfile.TemporaryDirectory() as tmp:
            release,evidence,digest=self.fixture(Path(tmp))
            self.assertEqual(verify(release,evidence,COMMIT,VERSION,CODE),digest)
            with self.assertRaises(ValueError):verify(release,evidence,COMMIT,VERSION,74949)
            second=evidence/f"android-signed-upgrade-{COMMIT}-13.5.0"
            marker=second/"upgrade.json"; original=json.loads(marker.read_text())
            for field,value in (("old_sha256","f"*64),("new_sha256","f"*64),("commit","f"*40),
                                ("baseline","13.4.6"),("signer","f"*64),("offline",False),("result","failure"),
                                ("new",dict(original["new"],uid=1))):
                marker.write_text(json.dumps(dict(original,**{field:value})))
                with self.assertRaises(ValueError):verify(release,evidence,COMMIT,VERSION,CODE)
            marker.write_text(json.dumps(original))
            for file,wrong in (("theme-new.xml",xml(LIGHT_LABEL).encode()),("theme-new.png",png(250)),
                               ("updated.png",b"\x89PNG\r\n\x1a\n"),("updated-launch.log",b"Status: ok\nActivity: wrong"),
                               ("offline-theme-new.json",b'{"airplane_mode_on":"1","wifi_on":"1","mobile_data":"0"}'),
                               ("theme-new-events.log",("am_crash: "+PACKAGE).encode()),
                               ("theme-old-relaunch-crash.log",("Process: "+PACKAGE).encode()),
                               ("theme-new-pid.txt",b"9999"),("final-verified-pid.txt",b"9999")):
                target=second/file; saved=target.read_bytes(); target.write_bytes(wrong)
                with self.assertRaises(ValueError):verify(release,evidence,COMMIT,VERSION,CODE)
                target.write_bytes(saved)
            missing=second/"theme-old-relaunch.xml"
            saved=missing.read_bytes();missing.unlink()
            with self.assertRaises(OSError):verify(release,evidence,COMMIT,VERSION,CODE)
            missing.write_bytes(saved)
            (second/"updated-events.log").write_text("am_crash: "+PACKAGE)
            with self.assertRaises(ValueError):verify(release,evidence,COMMIT,VERSION,CODE)
            second.rename(evidence/"wrong-baseline")
            with self.assertRaises(ValueError):verify(release,evidence,COMMIT,VERSION,CODE)
