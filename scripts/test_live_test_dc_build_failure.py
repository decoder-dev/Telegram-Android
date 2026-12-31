import contextlib
import io
import os
from pathlib import Path
import subprocess
import sys
import tempfile
import unittest

from live_test_dc_build_failure import classify, main, TAIL_LIMIT

SECRET = "private-value-dont-emit-0123456789"


class LiveBuildFailureTest(unittest.TestCase):
    def test_fixed_categories_for_gradle_actual_failure_forms(self):
        cases = (
            ("> Task :TMessagesProj:buildCMakeDebug[x86_64] FAILED\n"
             "ld.lld: error: undefined symbol: " + SECRET + "\n"
             "FAILURE: Build failed with an exception.\n"
             "Execution failed for task ':TMessagesProj:buildCMakeDebug[x86_64]'.\n",
             ("native_link", "native_compile")),
            ("> Task :TMessagesProj_AppStandalone:mergeAfatDebugNativeLibs FAILED\n"
             "FAILURE: Build failed with an exception.\n"
             "Execution failed for task ':TMessagesProj_AppStandalone:mergeAfatDebugNativeLibs'.\n"
             "2 files found with path 'lib/" + SECRET + ".so'\n",
             ("native_merge", "native_merge")),
            ("FAILURE: Build failed with an exception.\n"
             "A problem occurred evaluating project ':TMessagesProj_AppStandalone'.\n"
             "Could not get unknown property 'excludes' for " + SECRET + "\n",
             ("gradle_packaging_dsl", "unknown")),
            ("FAILURE: Build failed with an exception.\n"
             "Could not find method abiFilters() for arguments [" + SECRET + "]\n",
             ("gradle_abi_dsl", "unknown")),
            ("FAILURE: Build failed with an exception.\n"
             "Task '" + SECRET + "' not found in root project.\n",
             ("task_not_found", "unknown")),
            ("FAILURE: Build failed with an exception.\n"
             "Could not resolve all files for configuration '" + SECRET + "'.\n"
             "Received status code 429", ("dependency_resolution", "unknown")),
            ("FAILURE: Build failed with an exception.\n"
             "TEST_DC_X86_64_REQUIRES_EXACT_DEBUG_TASKS " + SECRET,
             ("task_policy", "unknown")),
            ("FAILURE: Build failed with an exception.\n"
             "Set TELEGRAM_API_ID and TELEGRAM_API_HASH before building a release variant " + SECRET,
             ("credentials_missing", "unknown")),
            ("FAILURE: Build failed with an exception.\n"
             "Gradle build daemon disappeared unexpectedly. " + SECRET,
             ("daemon_or_memory", "unknown")),
            ("FAILURE: Build failed with an exception.\n"
             "SDK location not found. " + SECRET, ("sdk_ndk", "unknown")),
            ("unknown private Gradle output " + SECRET, ("unknown", "unknown")),
        )
        for log, expected in cases:
            with self.subTest(expected=expected):
                self.assertEqual(classify(log), expected)

    def test_final_attempt_overrides_previous_dependency_failure(self):
        log = ("FAILURE: Build failed with an exception.\nCould not resolve " + SECRET +
               "\nbuild-android: transient dependency failure detected (attempt 1/3), retrying in 60s\n"
               "> Task :TMessagesProj:compileDebugJavaWithJavac FAILED\n"
               "error: cannot find symbol " + SECRET + "\n"
               "FAILURE: Build failed with an exception.\n"
               "Execution failed for task ':TMessagesProj:compileDebugJavaWithJavac'.\n")
        self.assertEqual(classify(log), ("java_compile", "java_compile"))

    def test_actual_cli_never_emits_private_data_or_log_paths(self):
        with tempfile.TemporaryDirectory() as tmp:
            log = Path(tmp) / SECRET
            log.write_text("FAILURE: Build failed with an exception.\n"
                           "Could not resolve " + SECRET + "\n" +
                           "::error::" + SECRET)
            log.chmod(0o600)
            cli = Path(__file__).parent / "live_test_dc_build_failure.py"
            result = subprocess.run([sys.executable, str(cli), str(log)],
                                    capture_output=True, text=True)
            self.assertEqual(result.returncode,0)
            self.assertEqual(result.stdout,"LIVE_BUILD_FAILURE category=dependency_resolution task=unknown\n")
            self.assertEqual(result.stderr,"")
            self.assertNotIn(SECRET,result.stdout+result.stderr)

    def test_unavailable_permissions_symlink_and_unknown_are_fixed(self):
        def run(path):
            output=io.StringIO()
            with contextlib.redirect_stdout(output):
                self.assertEqual(main([str(path)]),0)
            return output.getvalue()
        with tempfile.TemporaryDirectory() as tmp:
            log=Path(tmp)/SECRET
            log.write_text("private unrecognized "+SECRET)
            log.chmod(0o644)
            self.assertEqual(run(log),"LIVE_BUILD_FAILURE category=log_unavailable task=unknown\n")
            log.chmod(0o600)
            self.assertEqual(run(log),"LIVE_BUILD_FAILURE category=unknown task=unknown\n")
            alias=Path(tmp)/"symlink"
            alias.symlink_to(log)
            self.assertEqual(run(alias),"LIVE_BUILD_FAILURE category=log_unavailable task=unknown\n")
            self.assertEqual(run(Path(tmp)/"missing"),"LIVE_BUILD_FAILURE category=log_unavailable task=unknown\n")
            log.write_text("Could not resolve " + SECRET + "\n" + "x"*(TAIL_LIMIT+100))
            self.assertEqual(run(log),"LIVE_BUILD_FAILURE category=unknown task=unknown\n")


if __name__ == "__main__":
    unittest.main()
