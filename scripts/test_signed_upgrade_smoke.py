import unittest
import subprocess
from pathlib import Path
from tempfile import TemporaryDirectory
from types import SimpleNamespace
from unittest.mock import patch
import json
import signed_upgrade_smoke as smoke_module
from signed_upgrade_smoke import package_state, assert_upgrade, assert_clean, PACKAGE, PREVIOUS_CODE, BASELINES, LATEST_CODE


class OfflineSettleTest(unittest.TestCase):
    GOOD = {"airplane_mode_on":"1\r\n","wifi_on":"0\n","mobile_data":"0\n"}

    def exercise(self, snapshots, *, timeout=2, read_duration=0):
        self.clock = 0
        self.readbacks = []
        self.calls = []
        def adb(*args, timeout):
            self.assertEqual(args[:4],("shell","settings","get","global"))
            self.assertGreater(timeout,0)
            self.assertLessEqual(timeout,5)
            self.calls.append(args[-1])
            index=min((len(self.calls)-1)//3,len(snapshots)-1)
            self.clock+=read_duration
            value=snapshots[index].get(args[-1],"null\n")
            if isinstance(value,Exception):
                raise value
            return value
        def sleep(seconds):
            self.assertGreaterEqual(seconds,0)
            self.clock+=seconds
        smoke_module.settle_offline(adb,self.readbacks.append,timeout=timeout,clock=lambda:self.clock,sleep=sleep)

    def test_transient_readback_then_two_complete_exact_snapshots(self):
        wrong=dict(self.GOOD,wifi_on="1\n")
        self.exercise([wrong,self.GOOD,self.GOOD])
        self.assertEqual(len(self.readbacks),3)
        self.assertEqual(self.readbacks[0]["raw"],wrong)
        self.assertEqual(self.readbacks[-1]["raw"],self.GOOD)
        self.assertEqual(self.calls,list(self.GOOD)*3)

    def test_nonconsecutive_matches_and_missing_or_wrong_values_timeout(self):
        wrong=dict(self.GOOD,mobile_data="1\n")
        for snapshots in ([wrong],[{"airplane_mode_on":"1","wifi_on":"0"}],
                          [dict(self.GOOD,airplane_mode_on="true")],
                          [self.GOOD,wrong,self.GOOD,wrong]):
            with self.subTest(snapshots=snapshots):
                with self.assertRaisesRegex(ValueError,"settle deadline"):
                    self.exercise(snapshots)
                self.assertEqual(len(self.readbacks),4)

    def test_command_timeout_and_partial_snapshot_abort(self):
        with self.assertRaises(subprocess.TimeoutExpired):
            self.exercise([dict(self.GOOD,wifi_on=subprocess.TimeoutExpired("adb",5))])
        self.assertEqual(self.readbacks,[{"stage":"initial-settle","raw":{"airplane_mode_on":"1\r\n"},
                          "error":"TimeoutExpired","failed_key":"wifi_on"}])

    def test_complete_snapshot_after_deadline_not_accepted(self):
        with self.assertRaisesRegex(ValueError,"deadline"):
            self.exercise([self.GOOD],timeout=1,read_duration=.4)
        self.assertEqual(self.readbacks[0]["raw"],self.GOOD)

    def test_original_strict_immediate_checks_reject_every_wrong_or_missing_key(self):
        good={k:v.strip() for k,v in self.GOOD.items()}
        smoke_module.assert_offline(good)
        for k in good:
            for wrong in (dict(good,**{k:"null"}),{x:y for x,y in good.items() if x!=k}):
                with self.assertRaises(ValueError):smoke_module.assert_offline(wrong)

    def test_smoke_never_installs_after_initial_error_or_final_readback_regression(self):
        for fail_initial in (True,False):
            with self.subTest(fail_initial=fail_initial), TemporaryDirectory() as tmp:
                root=Path(tmp)
                out=root/"out"
                a=SimpleNamespace(commit="a"*40,serial="emulator-5554",version="13.5.1",
                    code=74959,baseline="13.5.0",api=33,old=root/"old.apk",new=root,tools=root,output=out)
                new=root/"BananaGram-13.5.1-release.apk"
                (root/"SHA256SUMS").write_text("b"*64+"  "+new.name+"\n")
                (root/"build-info.txt").write_text(f"Version: {a.version}\nCommit: {a.commit}\nPackage: {PACKAGE}\nVersionCode: {a.code}\n")
                seen=[];read_count=0
                def fake_sha(path):
                    return BASELINES[a.baseline][1] if path==a.old else "b"*64
                def fake_run(*cmd,**kwargs):
                    nonlocal read_count
                    args=cmd[3:];seen.append(args)
                    if args==("shell","getprop","ro.kernel.qemu"):return "1"
                    if args==("shell","getprop","ro.build.version.sdk"):return "33"
                    if args==("shell","getprop","persist.sys.locale"):return "en-US"
                    if args[:4]==("shell","settings","get","global"):
                        read_count+=1
                        if fail_initial:raise subprocess.TimeoutExpired("adb",5)
                        return "1" if read_count==8 else self.GOOD[args[-1]]
                    if args[0]=="install":self.fail("install reached without exact offline state")
                    return ""
                with patch.object(smoke_module,"sha",side_effect=fake_sha), patch.object(smoke_module,"verify_apk"), patch.object(smoke_module,"run",side_effect=fake_run):
                    with self.assertRaises((ValueError,subprocess.TimeoutExpired)):smoke_module.smoke(a)
                self.assertFalse((out/"upgrade.json").exists())
                self.assertFalse((out/"offline-before-install.json").exists())
                history=[json.loads(line) for line in (out/"offline-readbacks.jsonl").read_text().splitlines()]
                self.assertTrue(history)
                if not fail_initial:self.assertEqual(history[-1]["raw"]["wifi_on"],"1")
                self.assertFalse(any(args[0]=="install" for args in seen))


class SignedUpgradeSmokeTest(unittest.TestCase):
    def test_actual_package_identity_and_first_install_time_required(self):
        old = package_state("  userId=10155\n  versionCode=74239 minSdk=33 targetSdk=36\n  firstInstallTime=2026-12-30 10:02:01\n")
        new = package_state("  appId=10155\n  versionCode=74949 minSdk=33 targetSdk=36\n  firstInstallTime=2026-12-30 10:02:01\n")
        assert_upgrade(old,new,74949,PREVIOUS_CODE)
        for changed in (dict(new,uid=10156), dict(new,first_install_time="different"),
                        dict(new,version_code=PREVIOUS_CODE)):
            with self.assertRaises(ValueError):
                assert_upgrade(old,changed,74949,PREVIOUS_CODE)
        with self.assertRaises(ValueError):
            package_state("versionCode=74949")

    def test_both_pinned_stables_require_a_newer_target(self):
        self.assertEqual(LATEST_CODE,74949)
        self.assertEqual(set(BASELINES),{"13.4.6","13.5.0"})
        for code,_ in BASELINES.values():
            old={"uid":10174,"version_code":code,"first_install_time":"same"}
            new=dict(old,version_code=74959)
            assert_upgrade(old,new,74959,code)
            with self.assertRaises(ValueError):assert_upgrade(old,dict(new,version_code=code),code,code)

    def test_fail_on_crash_or_anr_of_app_not_unrelated_process(self):
        assert_clean("unrelated app", "12-30 am_crash: com.other.app")
        for crash, events in (("Process: "+PACKAGE,""),("", "am_crash: "+PACKAGE),
                              ("", "am_anr: "+PACKAGE)):
            with self.assertRaises(ValueError):
                assert_clean(crash,events)


if __name__ == "__main__":
    unittest.main()
