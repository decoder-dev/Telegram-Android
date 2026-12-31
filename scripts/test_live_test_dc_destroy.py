import contextlib
import io
import os
from pathlib import Path
import subprocess
import unittest
from unittest.mock import patch, Mock

import live_test_dc_destroy as destroy
import telegram_test_network_guard as guard


class DedicatedDestroyTest(unittest.TestCase):
    sdk=Path("/sdk")
    exe=sdk/"emulator/qemu/linux-x86_64/qemu-system-x86_64"
    args=[b"qemu-system-x86_64",b"-avd",destroy.AVD.encode(),b"-port",b"5554"]

    def test_only_exact_guest_and_sdk_user(self):
        self.assertTrue(destroy.dedicated(self.args,self.exe,self.sdk,os.getuid()))
        for args,exe,uid in (
            (self.args+[b"@other"],self.exe,os.getuid()),
            ([*self.args[:2],b"other",*self.args[3:]],self.exe,os.getuid()),
            (self.args[:-1]+[b"5556"],self.exe,os.getuid()),
            (self.args[:-2],self.exe,os.getuid()),
            (self.args+[b"-port",b"5554"],self.exe,os.getuid()),
            (self.args+[b"-port"],self.exe,os.getuid()),
            (self.args+[b"-ports",b"5554,5555"],self.exe,os.getuid()),
            (self.args,Path("/foreign/emulator/qemu-system-x86_64"),os.getuid()),
            (self.args,self.exe,os.getuid()+1)):
            self.assertFalse(destroy.dedicated(args,exe,self.sdk,uid))

    def test_pidfd_stale_and_exact_owner(self):
        with patch.object(destroy.os,"pidfd_open",return_value=17),patch.object(destroy.os,"close") as close,patch.object(destroy.signal,"pidfd_send_signal") as kill,patch.object(destroy,"adb_present",return_value=True),patch.object(destroy,"verify_scope_proof"):
            with patch.object(destroy,"inspect_entry",return_value=(123,999)):
                with self.assertRaises(ValueError):destroy.terminate((123,100),self.sdk)
            kill.assert_not_called()
            with patch.object(destroy,"inspect_entry",return_value=None):
                destroy.terminate((123,100),self.sdk)
            kill.assert_not_called()
            with patch.object(destroy,"inspect_entry",return_value=(123,100)):
                destroy.terminate((123,100),self.sdk)
            kill.assert_called_once_with(17,destroy.signal.SIGKILL)
            self.assertEqual(close.call_count,3)

    def test_adb_offline_is_present_and_unrelated_fails(self):
        for state in ("offline","device","unauthorized"):
            with patch.object(destroy.subprocess,"run",return_value=Mock(returncode=0,stdout="List of devices attached\nemulator-5554\t"+state)):
                self.assertTrue(destroy.adb_present())
        with patch.object(destroy.subprocess,"run",return_value=Mock(returncode=0,stdout="List of devices attached\n")):
            self.assertFalse(destroy.adb_present())
        for stdout in ("unexpected","List of devices attached\nother\tdevice","List of devices attached\nemulator-5556\toffline"):
            with patch.object(destroy.subprocess,"run",return_value=Mock(returncode=0,stdout=stdout)):
                with self.assertRaises(ValueError):destroy.adb_present()

    def test_root_ready_retries_stale_transport_requires_actual_hardware(self):
        with patch.object(guard,"cmd",side_effect=["restarting",ValueError("private"),"",""]),patch.object(guard,"adb_shell",side_effect=["2000","0","1","ranchu"]) as shell,patch.object(guard.time,"sleep"),contextlib.redirect_stdout(io.StringIO()) as out:
            guard.root_ready("emulator-5554")
            self.assertEqual(shell.call_count,4)
            self.assertNotIn("private",out.getvalue())
        with patch.object(guard,"cmd",return_value=""),patch.object(guard,"adb_shell",return_value="2000"),patch.object(guard.time,"monotonic",side_effect=[0,1,61]),patch.object(guard.time,"sleep"),contextlib.redirect_stdout(io.StringIO()):
            with self.assertRaises(ValueError):guard.root_ready("emulator-5554")

    def test_teardown_does_not_signal_unverified_or_accept_offline(self):
        with patch.dict(os.environ,{"ANDROID_HOME":"/sdk"}),patch.object(Path,"resolve",return_value=self.sdk),patch.object(Path,"is_dir",return_value=True),patch.object(destroy,"verify_scope_proof"),patch.object(destroy,"guests",side_effect=ValueError("unverified")),patch.object(destroy,"adb_present",return_value=True),patch.object(destroy,"terminate") as kill,contextlib.redirect_stdout(io.StringIO()):
            with self.assertRaises(ValueError):destroy.destroy()
            kill.assert_not_called()
        with patch.dict(os.environ,{"ANDROID_HOME":"/sdk"}),patch.object(Path,"resolve",return_value=self.sdk),patch.object(Path,"is_dir",return_value=True),patch.object(destroy,"verify_scope_proof"),patch.object(destroy,"guests",return_value=[]),patch.object(destroy,"adb_present",return_value=True),patch.object(destroy.time,"monotonic",side_effect=[0,1,61]),patch.object(destroy.time,"sleep"),contextlib.redirect_stdout(io.StringIO()):
            with self.assertRaises(ValueError):destroy.destroy()

    def test_unrelated_inventory_refuses_before_signal_or_process_probe(self):
        with patch.dict(os.environ,{"ANDROID_HOME":"/sdk"}),patch.object(Path,"resolve",return_value=self.sdk),patch.object(Path,"is_dir",return_value=True),patch.object(destroy,"verify_scope_proof"),patch.object(destroy,"guests") as guests,patch.object(destroy,"adb_present",side_effect=ValueError("unrelated")),patch.object(destroy,"terminate") as kill,contextlib.redirect_stdout(io.StringIO()):
            with self.assertRaises(ValueError):destroy.destroy()
            guests.assert_not_called()
            kill.assert_not_called()
        with patch.object(destroy.os,"pidfd_open",return_value=17),patch.object(destroy.os,"close"),patch.object(destroy,"inspect_entry",return_value=(123,100)),patch.object(destroy,"adb_present",side_effect=ValueError("unrelated")),patch.object(destroy.signal,"pidfd_send_signal") as kill:
            with self.assertRaises(ValueError):destroy.terminate((123,100),self.sdk)
            kill.assert_not_called()

    def test_unresolved_live_executable_is_not_absent(self):
        entry=Path("/proc/123")
        with patch.object(destroy,"process_identity",return_value=(100,self.args)),patch.object(Path,"readlink",return_value=self.exe),patch.object(Path,"resolve",side_effect=FileNotFoundError),patch.object(destroy,"live_start",return_value=100):
            with self.assertRaises(ValueError):destroy.inspect_entry(entry,self.sdk)
        with patch.object(destroy,"process_identity",return_value=(100,self.args)),patch.object(Path,"readlink",return_value=self.exe),patch.object(Path,"resolve",side_effect=FileNotFoundError),patch.object(destroy,"live_start",return_value=None):
            self.assertIsNone(destroy.inspect_entry(entry,self.sdk))

    def test_scoped_avd_cleanup_preserves_siblings_and_rejects_unsafe_targets(self):
        import tempfile
        with tempfile.TemporaryDirectory() as tmp:
            base=Path(tmp); home=base/"home"; home.mkdir(); runner_temp=base/"runner"; runner_temp.mkdir()
            avd=home/".android"/"avd"
            env={"HOME":str(home),"RUNNER_TEMP":str(runner_temp),"ANDROID_AVD_HOME":str(avd),
                 "GITHUB_RUN_ID":"1","GITHUB_RUN_ATTEMPT":"2","GITHUB_SHA":"a"*40}
            with patch.dict(os.environ,env),patch.object(destroy.pwd,"getpwuid",return_value=Mock(pw_dir=str(home))),patch.object(destroy,"sdk_home",return_value=self.sdk),patch.object(destroy,"adb_present",return_value=False),patch.object(destroy,"guests",return_value=[]),contextlib.redirect_stdout(io.StringIO()):
                destroy.preflight()
                sibling=avd/"other.avd"; sibling.mkdir(); (sibling/"untouched").write_text("data")
                named=avd/(destroy.AVD+".avd"); ini=avd/(destroy.AVD+".ini")
                named.mkdir(); (named/"disk").write_text("synthetic")
                ini.write_text("path="+str(sibling)+"\n")
                with self.assertRaises(ValueError):destroy.cleanup_avd()
                self.assertTrue(named.exists())
                self.assertTrue(ini.exists())
                ini.unlink()
                ini.symlink_to(sibling/"untouched")
                with self.assertRaises(ValueError):destroy.cleanup_avd()
                self.assertTrue(named.exists())
                ini.unlink()
                ini.write_text("path="+str(named)+"\npath.rel=avd/"+destroy.AVD+".avd\n")
                with patch.dict(os.environ,{"ANDROID_AVD_HOME":str(base)}):
                    with self.assertRaises(ValueError):destroy.cleanup_avd()
                destroy.cleanup_avd()
                self.assertFalse(named.exists())
                self.assertFalse(ini.exists())
                self.assertTrue((sibling/"untouched").exists())
                self.assertFalse((runner_temp/destroy.OWNERSHIP).exists())
                # No same-run absent proof can be fabricated from missing files.
                with self.assertRaises(FileNotFoundError):destroy.cleanup_avd()

    def test_avd_preflight_rejects_existing_or_symlink_dedicated_path(self):
        import tempfile
        with tempfile.TemporaryDirectory() as tmp:
            base=Path(tmp); home=base/"home"; home.mkdir(); runner_temp=base/"runner"; runner_temp.mkdir()
            avd=home/".android"/"avd"; avd.mkdir(parents=True)
            named=avd/(destroy.AVD+".avd"); named.symlink_to(base/"does-not-exist")
            env={"HOME":str(home),"RUNNER_TEMP":str(runner_temp),"ANDROID_AVD_HOME":str(avd),
                 "GITHUB_RUN_ID":"1","GITHUB_RUN_ATTEMPT":"2","GITHUB_SHA":"a"*40}
            with patch.dict(os.environ,env),patch.object(destroy.pwd,"getpwuid",return_value=Mock(pw_dir=str(home))),patch.object(destroy,"sdk_home",return_value=self.sdk),patch.object(destroy,"adb_present",return_value=False),patch.object(destroy,"guests",return_value=[]),contextlib.redirect_stdout(io.StringIO()):
                with self.assertRaises(ValueError):destroy.preflight()
                self.assertFalse((runner_temp/destroy.OWNERSHIP).exists())
                self.assertTrue(named.is_symlink())

    def test_missing_or_wrong_ownership_never_probes_or_signals(self):
        import tempfile
        import json
        with tempfile.TemporaryDirectory() as tmp:
            base=Path(tmp);home=base/"home";home.mkdir();runner_temp=base/"runner";runner_temp.mkdir()
            avd=home/".android"/"avd";avd.mkdir(parents=True)
            env={"HOME":str(home),"RUNNER_TEMP":str(runner_temp),"ANDROID_AVD_HOME":str(avd),
                 "GITHUB_RUN_ID":"1","GITHUB_RUN_ATTEMPT":"2","GITHUB_SHA":"a"*40}
            with patch.dict(os.environ,env),patch.object(destroy.pwd,"getpwuid",return_value=Mock(pw_dir=str(home))),patch.object(destroy,"adb_present",return_value=False) as adb,patch.object(destroy,"guests",return_value=[(123,100)]) as guests,patch.object(destroy,"terminate") as kill,contextlib.redirect_stdout(io.StringIO()):
                with self.assertRaises(FileNotFoundError):destroy.destroy()
                proof=runner_temp/destroy.OWNERSHIP
                proof.write_text(json.dumps({"run_id":"other"}));proof.chmod(0o600)
                with self.assertRaises(ValueError):destroy.destroy()
                adb.assert_not_called();guests.assert_not_called();kill.assert_not_called()
                proof.unlink()
                # Pre-existing process without paths is also not ours.
                with patch.object(destroy,"sdk_home",return_value=self.sdk):
                    with self.assertRaises(ValueError):destroy.preflight()
                self.assertFalse(proof.exists())
                with self.assertRaises(FileNotFoundError):destroy.destroy()
                self.assertEqual(guests.call_count,1)
                kill.assert_not_called()

    def test_ownership_rechecked_immediately_before_pidfd_signal(self):
        with patch.object(destroy.os,"pidfd_open",return_value=17),patch.object(destroy.os,"close"),patch.object(destroy,"inspect_entry",return_value=(123,100)),patch.object(destroy,"adb_present",return_value=True),patch.object(destroy,"verify_scope_proof",side_effect=ValueError("stale")),patch.object(destroy.signal,"pidfd_send_signal") as kill:
            with self.assertRaises(ValueError):destroy.terminate((123,100),self.sdk)
            kill.assert_not_called()

    def test_unrelated_deleted_executable_not_mistaken_for_guest(self):
        entry=Path("/proc/123")
        with patch.object(destroy,"process_identity",return_value=(100,[b"unrelated"])),patch.object(Path,"readlink",return_value=Path("/usr/bin/unrelated (deleted)")),patch.object(Path,"resolve",side_effect=FileNotFoundError) as resolve:
            self.assertIsNone(destroy.inspect_entry(entry,self.sdk))
            resolve.assert_not_called()
        # Different argv[0] is not sufficient to hide a candidate executable.
        with patch.object(destroy,"process_identity",return_value=(100,[b"unrelated"])),patch.object(Path,"readlink",return_value=Path(str(self.exe)+" (deleted)")),patch.object(Path,"resolve",side_effect=FileNotFoundError),patch.object(destroy,"live_start",return_value=100),contextlib.redirect_stdout(io.StringIO()) as out:
            with self.assertRaises(ValueError):destroy.inspect_entry(entry,self.sdk)
            self.assertEqual(out.getvalue(),"LIVE_DESTROY_FAILURE=live_process_identity_unresolved\n")

    def test_identity_failure_category_contains_no_path_or_private_arguments(self):
        entry=Path("/proc/123")
        args=[b"qemu-system-x86_64",b"-avd",b"private-other-avd",b"-port",b"5554"]
        with patch.object(destroy,"process_identity",return_value=(100,args)),patch.object(Path,"readlink",return_value=self.exe),patch.object(Path,"resolve",return_value=self.exe),patch.object(Path,"stat",return_value=Mock(st_uid=os.getuid())),contextlib.redirect_stdout(io.StringIO()) as out:
            with self.assertRaises(ValueError):destroy.inspect_entry(entry,self.sdk)
            self.assertEqual(out.getvalue(),"LIVE_DESTROY_FAILURE=unexpected_avd\n")

    def test_same_uid_readlink_fallback_is_exact_bounded_and_private(self):
        entry=Path("/proc/123")
        private=b"/usr/bin/private-process\0"
        with patch.object(destroy,"live_start",return_value=100),patch.object(Path,"stat",return_value=Mock(st_uid=os.getuid())),patch.object(destroy.subprocess,"run",return_value=subprocess.CompletedProcess([],0,private,b"private-stderr")) as run,contextlib.redirect_stdout(io.StringIO()) as out:
            self.assertEqual(destroy.restricted_readlink(entry,100,os.getuid()),Path("/usr/bin/private-process"))
            run.assert_called_once_with(["sudo","-n","--","/usr/bin/readlink","-z","--","/proc/123/exe"],capture_output=True,timeout=3)
            self.assertNotIn("private",out.getvalue())
        with patch.object(destroy.subprocess,"run") as run,contextlib.redirect_stdout(io.StringIO()):
            for path,uid in ((Path("/tmp/123"),os.getuid()),(Path("/proc/self"),os.getuid()),(entry,os.getuid()+1)):
                with self.assertRaises(ValueError):destroy.restricted_readlink(path,100,uid)
            run.assert_not_called()

    def test_readlink_pid_reuse_and_failed_output_never_passes(self):
        entry=Path("/proc/123")
        with patch.object(destroy,"live_start",side_effect=[100,101]),patch.object(Path,"stat",return_value=Mock(st_uid=os.getuid())),patch.object(destroy.subprocess,"run",return_value=subprocess.CompletedProcess([],0,b"/usr/bin/unrelated\0",b"")),contextlib.redirect_stdout(io.StringIO()):
            with self.assertRaises(ValueError):destroy.restricted_readlink(entry,100,os.getuid())
        for code,data in ((1,b"/usr/bin/unrelated\0"),(0,b"/usr/bin/unrelated"),(0,b"/a\0/b\0"),(0,b"relative\0")):
            with patch.object(destroy,"live_start",return_value=100),patch.object(Path,"stat",return_value=Mock(st_uid=os.getuid())),patch.object(destroy.subprocess,"run",return_value=subprocess.CompletedProcess([],code,data,b"private")),contextlib.redirect_stdout(io.StringIO()):
                with self.assertRaises(ValueError):destroy.restricted_readlink(entry,100,os.getuid())

    def test_protected_unrelated_exe_is_skipped_only_after_exact_readlink(self):
        entry=Path("/proc/123")
        with patch.object(destroy,"process_identity",return_value=(100,[b"unknown"])),patch.object(Path,"readlink",side_effect=PermissionError),patch.object(Path,"stat",return_value=Mock(st_uid=os.getuid())),patch.object(destroy,"restricted_readlink",return_value=Path("/usr/bin/unrelated")) as probe:
            self.assertIsNone(destroy.inspect_entry(entry,self.sdk))
            probe.assert_called_once_with(entry,100,os.getuid())
        # A privileged lookup disclosing a candidate never bypasses its full identity.
        with patch.object(destroy,"process_identity",return_value=(100,[b"unknown"])),patch.object(Path,"readlink",side_effect=PermissionError),patch.object(Path,"stat",return_value=Mock(st_uid=os.getuid())),patch.object(destroy,"restricted_readlink",return_value=self.exe),patch.object(Path,"resolve",return_value=self.exe),patch.object(destroy,"verify_same_process"),contextlib.redirect_stdout(io.StringIO()) as out:
            with self.assertRaises(ValueError):destroy.inspect_entry(entry,self.sdk)
            self.assertIn("LIVE_DESTROY_FAILURE=unexpected_avd",out.getvalue())
