# BananaGram Android build credentials

BananaGram is an unofficial Telegram client. Its own Telegram application API
credentials come from the build environment; do not paste them into `BuildVars.java`.

The repository's Actions secrets are `TELEGRAM_API_ID` and `TELEGRAM_API_HASH`.
The Android checks workflow reads them only in the Gradle steps. Pull requests
from forks can compile debug code without access to these secrets. A build
without credentials is suitable for development checks, but cannot sign in.
Non-debug variants require a valid pair and fail when it is absent.

For local builds, export both environment variables or use a private JSON file
outside the checkout containing those two fields. On Linux/macOS, restrict that
file to its owner with `chmod 600`.

```sh
python3 scripts/build-android.py --credentials-file /absolute/private/path/android-credentials.json -- :TMessagesProj:compileDebugJavaWithJavac
```

Use JDK 17, Android SDK/build tools 36 and NDK 27.2.12479018. Initialize the
repository's pinned submodules recursively before building. Gradle options such
as `-Dorg.gradle.workers.max=2` go after `--`.

The current workflow checks the credential loader, Java compilation, policy
unit tests, a complete x86_64 development APK and smoke tests on Android 13, 14, 15 and 16. The minimum SDK is 33 and target/compile SDK is 36; no maximum SDK blocks newer Android versions.
The smoke suite uses an emulator without a signed-in account and checks the platform URL detector,
the Extras screen in English/Russian and light/dark themes, real switch taps and
account preference isolation, Ghost preset scope, silent-send mode selection and
story privacy prompt choices (including Back and exactly-once cancellation).
Navigation checks wait for the actual initial and nested transitions to finish.
A failure saves its screenshot and current stack state, rather than relaxing the
layout or transition assertions.
The suite includes JVM policy/file IO checks, seven credential-loader checks, and
native Android smoke checks. Archive fixtures verify persistence, duplicate
handling, limits, migration, search, deletion and account/backend isolation. A
local native-cache fixture verifies edit/delete capture, copied files surviving
cache unlink, proactive download completion, shared-file reuse and clearing
pending work. It supplies a synthetic capture owner in an unregistered emulator,
without initializing a login or native user ID; networking is disabled on its
test backend. A separate public Opus fixture exercises MediaCodec, resampling and
Vosk. AndroidKeyStore encryption is checked using synthetic bytes and a temporary
key. These are separate from authenticated Telegram-server acceptance and from
physical-device GPU/FPS measurements. The attestation records actual results.

For a local smoke run, build the standalone debug APK and its AndroidTest APK with
`-Pandroid.injected.build.abi=x86_64`, then run `scripts/run-android-smoke.py` with
`--serial emulator-PORT`. The script refuses physical devices, and the test refuses
signed-in accounts. Screenshots and the test log go to `build/banana-smoke`.

The checks workflow does not publish an APK. `release.yml` waits for the checks, uses the existing private signing key, verifies certificate continuity and 16 KiB ELF alignment, then publishes a prerelease with its APK and R8 mapping. The required signing secrets are `BANANAGRAM_RELEASE_KEYSTORE_BASE64`, `BANANAGRAM_RELEASE_STORE_PASSWORD`, `BANANAGRAM_RELEASE_KEY_ALIAS` and `BANANAGRAM_RELEASE_KEY_PASSWORD`. Telegram API credentials are separate from APK signing
keys, Firebase configuration and store distribution credentials. The upstream
sample signing key must be replaced before distributing a BananaGram release.

## Explicit official test-network QA (separate manual workflow)

The old `BananaTestServerProbe` / `banana_test_server=YES` is retired: it
cannot establish guest network isolation and must not be invoked. Offline
acceptance and the signed APK upgrade smoke remain separate and unsigned-account.

The separately reviewed `.github/workflows/android-test-dc.yml` permits
manual dispatch or the exact reviewed existing Android checks workflow route;
never automatic push, PR, release or periodic execution. GitHub requires a
manually dispatched workflow file to already exist on the default branch:
https://docs.github.com/en/actions/how-tos/manage-workflow-runs/manually-run-a-workflow.
The existing default-branch `android.yml` supports `diagnostic_run`, so on
a reviewed feature ref dispatch that existing workflow with the exact
reserved token `diagnostic_run=TEST-DC-ONLY:<full reviewed SHA>`. For example,
**only after explicit authorization and independent review**, using the actual
reviewed remote ref and exact 40-character commit:

```sh
gh workflow run android.yml --ref <reviewed-feature-ref> -f diagnostic_run=TEST-DC-ONLY:<full-reviewed-SHA>
```

The branch's Android checks routes that token to the local reusable workflow
at the caller's exact commit (GitHub same-repository reusable workflow rule:
https://docs.github.com/en/actions/how-tos/reuse-automations/reuse-workflows).
This is a manual test-only route; normal empty-input offline checks and numeric
diagnostics stay unchanged, release checks cannot call it, and any malformed
reserved prefix fails policy before building or running. The direct workflow
can instead be used after it exists on default main with
`confirmation=TEST-DC-ONLY` and `reviewed_commit=<full exact SHA>`.
Only the two Telegram API credential secrets are mapped to the reusable test.
A mismatch fails before building or starting an emulator. The workflow restores the pinned
exact-source Rust bundle, compiles x86_64 debug and instrumentation APKs,
attests actual APK/ABI digests, and starts a new API33 rootable disposable
emulator with the same Lavapipe renderer as the verified offline matrix,
without an automatic Gradle cache write in this sensitive manual job. The guard requires provably direct test DC routes, no accounts,
third-party apps, proxies, VPN, adb redirections or unknown host/guest NAT
redirects; it locks IPv4/IPv6 and forwarding **before installing the app**.
If any guard is unavailable it stops; never relax it or retry against
production.

The test creates at most one new reserved-number identity and accesses only
its own Saved Messages, with synthetic text/file/IME/reply/pin/download
checks. Existing-number collisions are logged out unopened, not reused.
Actual eight-stage result, exact raw AndroidJUnitRunner identity and terminal
success, and two synthetic chat screenshots are required before export,
alongside verified teardown. Raw staging is never an upload path: a private sanitizer atomically publishes a fixed whitelist and run-bound checksum marker; an independent marker check gates upload. Any interrupted sanitizer or stale/mismatched marker yields only a bare unavailable manifest and marker, no screenshots. No raw device logs or auth/identity values. The emulator is
destroyed without restoring its network. The artifact
`banana-test-dc-evidence-<SHA>` is independently checked against exact APK
and Rust bundle digests. A green offline matrix is not proof of live test DC
success; this workflow is not a release workflow and cannot publish anything.
See [dialog-signature-acceptance.md](dialog-signature-acceptance.md) for the
strict guard, local invocation, exact stages and limitations. Real authenticated
signed-upgrade/session continuity is **not** proved by this debug harness.

### Separate optional public filter-source capability probe

The deterministic emulator suite never depends on a third-party paste being
available. An optional `RemoteFilterNetworkProbe` accepts
`-e banana_filter_source_probe YES -e banana_public_filter_source <raw-HTTPS-URL>`
with `-e class org.telegram.banana.RemoteFilterNetworkProbe`. It requires a fresh
emulator with no signed-in accounts, fetches only an allowlisted public JSON
source and never applies its contents. Do not use a real account for this probe. Never invoke it in the locked official test-DC harness.

### Bounded CI compiler/dependency caches

GitHub Android acceptance caches locked public Gradle downloads and wrapper
distributions, not project classes, APKs, signing material, or Gradle task
outputs. The Java job saves at most 1536 MiB. The native C/C++ compiler launcher
scrubs API/signing environment variables, uses content-checked ccache with a
512 MiB limit per debug/release cache, and falls back to regular compilation if
ccache is unavailable. JNI CMake receives only native build options, not Java
BuildConfig credentials. Release task-output caching is disabled.

The four Rust jobs restore exact-input Cargo compiler intermediates keyed by ABI,
tracked JNI tree (including dependency locks and gitlinks), pinned compiler and
NDK tool fingerprints, build scripts and flags. They exclude final
`libtgrust*.a` and `tgrust.o` from cached intermediates, then always run locked
Cargo compilation, relink the archive, verify the resolver symbol and ABI header,
and generate the **current commit's** artifact manifest. x86_64 host tests still
execute. Cargo registry archives are capped at 256 MiB; each intermediate cache
is capped at 1280 MiB and omitted if larger. No old ABI artifact or old commit
evidence substitutes for the current build.

Cache writes are limited to trusted repository main push/manual runs and
explicitly dispatched `banana-upstream-13.5.0` runs; PRs cannot save these caches.
Exact keys and bounded sizes reduce accidental stale reuse and repository quota
pressure. First builds remain cold; repeated builds can reuse downloaded
dependencies and compiler intermediates, but native UI, JVM, R8, signing and
signed-upgrade checks always run. Warm-run timings must be measured in CI;
these changes do not claim a measured speedup yet.
