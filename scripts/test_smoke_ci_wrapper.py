"""CI wrapper must preserve the smoke runner's empty evidence-dir contract."""
import os
from pathlib import Path
import subprocess
import tempfile
import time
import unittest

WRAPPER = Path(__file__).with_name("run-android-smoke-ci.sh").resolve()


class SmokeCiWrapperTest(unittest.TestCase):
    def invoke(self, *, stale=False, expired=False):
        with tempfile.TemporaryDirectory() as temp:
            root = Path(temp)
            (root / "bin").mkdir()
            # Simulate the deadline exit from GNU timeout. Its child would first
            # reject stale evidence; the wrapper must not add evidence before it runs.
            sentinel = root / "build/banana-smoke/stale.txt"
            if stale:
                sentinel.parent.mkdir(parents=True)
                sentinel.write_text("original")
            mock = root / "bin/timeout"
            mock.write_text(
                "#!/bin/sh\n"
                "test ! -e build/banana-smoke/workflow-budget.log || exit 99\n"
                "test ! -d build/banana-smoke || "
                "test -f build/banana-smoke/stale.txt || exit 98\n"
                "test -f build/banana-smoke-workflow-budget.log || exit 97\n"
                "printf '%s\\n' \"$@\" > timeout-args\n"
                "exit 124\n"
            )
            mock.chmod(0o755)
            env = dict(os.environ,
                       PATH=f"{root / 'bin'}:{os.environ['PATH']}",
                       BANANA_SMOKE_STARTED_EPOCH=str(int(time.time()) - (6000 if expired else 60)))
            result = subprocess.run(["bash", str(WRAPPER), "--serial", "emulator-5554"],
                                    cwd=root, env=env, capture_output=True, text=True)
            self.assertEqual(result.returncode, 1 if expired else 124, result.stderr)
            self.assertTrue((root / "build/banana-smoke-workflow-budget.log").is_file())
            self.assertFalse((root / "build/banana-smoke/workflow-budget.log").exists())
            if stale:
                self.assertEqual(sentinel.read_text(), "original")
            else:
                self.assertFalse(sentinel.parent.exists())
            if expired:
                self.assertFalse((root / "timeout-args").exists())
            else:
                args = (root / "timeout-args").read_text().splitlines()
                self.assertEqual(args[-2:], ["--serial", "emulator-5554"])
                self.assertIn("--signal=TERM", args)
                self.assertIn("--kill-after=20s", args)

    def test_fresh_output_and_timeout_exit(self):
        self.invoke()

    def test_stale_output_remains_untouched(self):
        self.invoke(stale=True)

    def test_expired_budget_skips_runner(self):
        self.invoke(expired=True)

    def test_shell_syntax(self):
        subprocess.run(["bash", "-n", str(WRAPPER)], check=True)

    def test_action_timeout_reserves_time_before_boot(self):
        for elapsed, expected in ((0,75),(1800,65),(5640,1),(5700,None)):
            with self.subTest(elapsed=elapsed), tempfile.TemporaryDirectory() as temp:
                env = dict(os.environ,
                           BANANA_SMOKE_STARTED_EPOCH=str(int(time.time()) - elapsed))
                # Freeze the shell's clock for exact minute boundaries.
                root = Path(temp)
                clock = root / "date"
                clock.write_text("#!/bin/sh\nprintf '%s\\n' " + str(int(env["BANANA_SMOKE_STARTED_EPOCH"]) + elapsed) + "\n")
                clock.chmod(0o755)
                env["PATH"] = f"{root}:{os.environ['PATH']}"
                result = subprocess.run(["bash", str(WRAPPER), "--action-timeout"],
                                        cwd=root, env=env, capture_output=True, text=True)
                if expected is None:
                    self.assertNotEqual(result.returncode, 0)
                else:
                    self.assertEqual(result.returncode, 0, result.stderr)
                    self.assertEqual(result.stdout.strip(), f"minutes={expected}")
                self.assertFalse((root / "build").exists())
