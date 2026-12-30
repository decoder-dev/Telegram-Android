"""Structural safety checks: caches are never acceptance artifacts or secret-bearing outputs."""
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]


class CachePolicyTest(unittest.TestCase):
    def test_rust_caches_are_exact_intermediates_only(self):
        wf = (ROOT / ".github/workflows/android-rust-bundle.yml").read_text()
        self.assertIn("path: build/banana-rust-target/${{ matrix.abi }}", wf)
        self.assertNotIn("restore-keys:", wf)
        self.assertNotIn("path: build/banana-rust-artifacts", wf.split("uses: actions/cache/save")[1])
        self.assertIn("Discard any non-exact compiler cache restoration", wf)
        self.assertIn("args+=(--host-tests)", wf)
        self.assertLess(wf.index("Build and attest the pinned proxy resolver ABI"),
                        wf.index("Upload exact-source resolver ABI bundle"))
        self.assertLess(wf.index("Upload exact-source resolver ABI bundle"),
                        wf.index("Bound intermediate cache and exclude final linked archive"))
        self.assertIn("github.repository == 'decoder-dev/Telegram-Android'", wf)
        self.assertIn("refs/heads/banana-upstream-13.5.0", wf)
        self.assertNotIn("github.event_name == 'pull_request'", wf)

    def test_no_gradle_task_or_apk_cache(self):
        for path in (".github/workflows/android.yml", ".github/workflows/release.yml", "codemagic.yaml"):
            wf = (ROOT / path).read_text()
            self.assertNotIn("cache: gradle", wf)
            self.assertNotIn("build-cache-1", wf)
            self.assertNotIn("~/.gradle/caches\n", wf)
            self.assertIn("~/.gradle/caches/modules-2", wf)
            self.assertIn("~/.gradle/wrapper/dists", wf)
        release = (ROOT / ".github/workflows/release.yml").read_text()
        self.assertIn("--no-build-cache", release)
        self.assertIn("Verify APK identity and signature", release)
        self.assertIn("Signed in-place upgrade", release)

    def test_native_cache_is_only_a_credential_scrubbed_launcher(self):
        launcher = (ROOT / "scripts/native-ccache.sh").read_text()
        for key in ("TELEGRAM_API_ID", "TELEGRAM_API_HASH", "BANANAGRAM_RELEASE_KEYSTORE",
                    "BANANAGRAM_RELEASE_STORE_PASSWORD", "BANANAGRAM_RELEASE_KEY_PASSWORD"):
            self.assertIn(key, launcher)
        self.assertIn('exec /usr/bin/ccache "$@"', launcher)
        for name in ("android.yml", "release.yml"):
            workflow = (ROOT / ".github/workflows" / name).read_text()
            self.assertIn("CCACHE_MAXSIZE: 512M", workflow)
            self.assertIn("CCACHE_COMPILERCHECK: content", workflow)
            self.assertIn("scripts/native-ccache.sh", workflow)
