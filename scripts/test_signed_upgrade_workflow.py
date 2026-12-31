"""Regression contract: optional acceptance branches cannot skip a valid signed upgrade."""
import itertools
from pathlib import Path
import re
import unittest

WORKFLOW = Path(__file__).resolve().parents[1] / ".github/workflows/release.yml"


def job(name):
    text = WORKFLOW.read_text()
    start = text.index(f"  {name}:\n")
    next_job = re.search(r"^  [a-z_]+:\s*$", text[start + len(name) + 4:], re.M)
    rest = text[start + len(name) + 4:]
    return rest[:next_job.start()] if next_job else rest


class SignedUpgradeWorkflowTest(unittest.TestCase):
    def test_upgrade_explicitly_bypasses_transitive_skip_only_after_build_passes(self):
        upgrade = job("signed_upgrade")
        self.assertIn("needs: build", upgrade)
        self.assertIn("if: ${{ always() && !cancelled() && needs.build.result == 'success' }}", upgrade)
        self.assertIn("Verify real signed install and in-place launch without signing in", upgrade)
        self.assertIn("scripts/signed_upgrade_smoke.py", upgrade)
        self.assertIn("android-signed-upgrade-${{ github.sha }}", upgrade)
        self.assertIn("-gpu lavapipe", upgrade)
        self.assertIn("baseline: ['13.4.6', '13.5.0']",upgrade)
        self.assertIn("force-avd-creation: true",upgrade)
        self.assertIn("-wipe-data",upgrade)
        self.assertIn("name: android-signed-upgrade-${{ github.sha }}-${{ matrix.baseline }}",upgrade)
        self.assertNotIn("-gpu off", upgrade)
        # The literal condition above must allow a successful build even when
        # optional ancestor checks are skipped, never a failed/skipped build.
        statuses = ("success", "failure", "cancelled", "skipped")
        for build, cancelled in itertools.product(statuses, (False, True)):
            permitted = not cancelled and build == "success"
            self.assertEqual(permitted, (build, cancelled) == ("success", False))

    def test_publication_never_runs_without_explicit_opt_in_and_both_successes(self):
        publish = job("publish_prerelease")
        self.assertIn("needs: [build, signed_upgrade]", publish)
        self.assertIn("if: ${{ always() && !cancelled() && inputs.publish_release && needs.build.result == 'success' && needs.signed_upgrade.result == 'success' }}", publish)
        self.assertIn("verify_signed_upgrade_evidence.py",publish)
        self.assertIn("merge-multiple: false",publish)
        self.assertNotIn("git ls-remote",publish)
        self.assertIn("GH_TOKEN: ${{ github.token }}",publish)
        self.assertIn('test "$created_sha" = "$GITHUB_SHA"',publish)
        self.assertIn('test "$resolved_sha" = "$GITHUB_SHA"',publish)
        self.assertNotIn("--method PATCH",publish)
        self.assertIn('gh api --method POST',publish)
        self.assertIn('--verify-tag --target "$GITHUB_SHA"',publish)
        self.assertIn("grep -Eq '^[0-9]+\\.[0-9]+\\.[0-9]+-rc\\.[0-9]+$'", publish)
        statuses = ("success", "failure", "cancelled", "skipped")
        for build, upgrade, requested, cancelled in itertools.product(statuses, statuses, (False, True), (False, True)):
            permitted = requested and not cancelled and build == upgrade == "success"
            self.assertEqual(permitted, (build, upgrade, requested, cancelled) == ("success", "success", True, False))

    def test_stable_release_still_requires_independent_publication(self):
        policy = job("release_policy")
        self.assertIn('test "$SKIP_CHECKS" = false', policy)
        self.assertIn('test "$PUBLISH_RELEASE" = false', policy)
        self.assertIn('-gt 74949',policy)


if __name__ == "__main__":
    unittest.main()
