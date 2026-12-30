import subprocess
import unittest
from pathlib import Path
from unittest.mock import Mock

from install_ci_ndk import NDK_VERSION, provision


class InstallCiNdkTest(unittest.TestCase):
    def test_existing_verified_ndk_skips_install(self):
        run, sleep, validate = Mock(), Mock(), Mock()
        provision(Path("/sdk"), run, sleep, validate)
        run.assert_not_called()
        sleep.assert_not_called()
        validate.assert_called_once_with(Path("/sdk/ndk") / NDK_VERSION)

    def test_transient_install_then_exact_validation(self):
        run = Mock(side_effect=[subprocess.CompletedProcess([], 1),
                                subprocess.CompletedProcess([], 0)])
        sleep = Mock()
        validate = Mock(side_effect=[ValueError("missing"), None])
        provision(Path("/sdk"), run, sleep, validate)
        self.assertEqual(run.call_count, 2)
        self.assertEqual(run.call_args.args[0],
                         ["sdkmanager", "--sdk_root=/sdk", "--install", f"ndk;{NDK_VERSION}"])
        sleep.assert_called_once_with(20)
        self.assertEqual(validate.call_count, 2)

    def test_install_success_without_valid_pin_fails_closed(self):
        run = Mock(return_value=subprocess.CompletedProcess([], 0))
        sleep = Mock()
        validate = Mock(side_effect=ValueError("wrong version or tool missing"))
        with self.assertRaises(ValueError):
            provision(Path("/sdk"), run, sleep, validate)
        self.assertEqual(run.call_count, 3)
        self.assertEqual(validate.call_count, 4)

    def test_install_timeout_is_bounded(self):
        run = Mock(side_effect=subprocess.TimeoutExpired("sdkmanager", 900))
        with self.assertRaises(ValueError):
            provision(Path("/sdk"), run, Mock(), Mock(side_effect=ValueError("missing")))
        self.assertEqual(run.call_count, 3)
