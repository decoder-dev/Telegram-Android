import unittest
from verify_android_ci import REQUIRED_JOBS, REQUIRED_STEPS, RUST_JOBS, RESTORE_STEPS, verify


class ReleaseCiTest(unittest.TestCase):
    def run_data(self):
        return dict(head_sha='a' * 40, head_repository=dict(full_name='decoder-dev/Telegram-Android'),
                    path='.github/workflows/android.yml', status='completed', conclusion='success')

    def jobs(self):
        return [dict(name=name, status='completed', conclusion='success',
                     steps=[dict(name=step, status='completed', conclusion='success') for step in REQUIRED_STEPS[name]])
                for name in REQUIRED_JOBS]

    def test_accepts_only_exact_source_with_all_android_versions(self):
        verify(self.run_data(), self.jobs(), 'decoder-dev/Telegram-Android', 'a' * 40)

    def test_rejects_another_source_or_repository(self):
        for changes in (dict(head_sha='b' * 40), dict(head_repository=dict(full_name='elsewhere/fork')),
                        dict(path='.github/workflows/release.yml')):
            run = self.run_data(); run.update(changes)
            with self.assertRaises(ValueError): verify(run, self.jobs(), 'decoder-dev/Telegram-Android', 'a' * 40)

    def test_diagnostic_only_and_skipped_tests_cannot_authorize_release(self):
        for jobs in ([], [dict(name='Read previous Android failure reports', status='completed', conclusion='success')],
                     [dict(job, conclusion='skipped') for job in self.jobs()]):
            with self.assertRaises(ValueError): verify(self.run_data(), jobs, 'decoder-dev/Telegram-Android', 'a' * 40)

    def test_skipped_evidence_or_credentials_do_not_authorize_release(self):
        for name in ("Verify configured API credentials", "Verify exact-source offline UI evidence"):
            jobs = self.jobs()
            for job in jobs:
                for step in job["steps"]:
                    if step["name"] == name:
                        step["conclusion"] = "skipped"
            with self.assertRaises(ValueError): verify(self.run_data(), jobs, 'decoder-dev/Telegram-Android', 'a' * 40)

    def test_failed_or_incomplete_matrix_never_authorizes_release(self):
        for changes in (dict(status='in_progress', conclusion=None), dict(conclusion='failure'), dict(conclusion='cancelled')):
            run = self.run_data(); run.update(changes)
            with self.assertRaises(ValueError): verify(run, self.jobs(), 'decoder-dev/Telegram-Android', 'a' * 40)
        with self.assertRaises(ValueError): verify(self.run_data(), self.jobs()[:-1], 'decoder-dev/Telegram-Android', 'a' * 40)
        without_latest = [job for job in self.jobs() if job['name'] != 'Android 36 APK and UI checks']
        with self.assertRaises(ValueError): verify(self.run_data(), without_latest, 'decoder-dev/Telegram-Android', 'a' * 40)

    def test_missing_rust_abi_or_restore_cannot_authorize_release(self):
        for abi_job in RUST_JOBS:
            jobs = [job for job in self.jobs() if job["name"] != abi_job]
            with self.assertRaises(ValueError):
                verify(self.run_data(), jobs, 'decoder-dev/Telegram-Android', 'a' * 40)
        for job_name in REQUIRED_JOBS:
            for step_name in REQUIRED_STEPS[job_name]:
                if job_name in RUST_JOBS or step_name in RESTORE_STEPS:
                    jobs = self.jobs()
                    target = next(job for job in jobs if job["name"] == job_name)
                    target["steps"] = [step for step in target["steps"] if step["name"] != step_name]
                    with self.assertRaises(ValueError):
                        verify(self.run_data(), jobs, 'decoder-dev/Telegram-Android', 'a' * 40)
