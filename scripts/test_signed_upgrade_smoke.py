import unittest
from signed_upgrade_smoke import package_state, assert_upgrade, assert_clean, PACKAGE, PREVIOUS_CODE, BASELINES, LATEST_CODE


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
