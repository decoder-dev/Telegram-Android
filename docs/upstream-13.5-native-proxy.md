# Telegram 13.5 native migration and BananaGram proxy DNS compatibility

- Official Telegram Android 13.5.0 / 7494: DrKLO/Telegram `6121048fa20114a8a44534ffad0758a5587be63d`.
- MTProto engine: TelegramMessenger/mtproto-engine `078496fc16bb32c0a3270b6f9832ff7442c8a572` (official pinned android/dev).
- BananaGram source patch: `TMessagesProj/jni/prebuild/patches/mtproto-engine/0001-proxy-host-resolver-abi6.patch`.
- Patch SHA-256: `43faf9075804da2f0ce474039fed6b0dacbe06bcbc8eb933670f685ccf5d9ef1`.
- Patched ABI header SHA-256: `0075f74236a56217080354b221a2651fb9e4aa7ec8284246924d21a8ff399ecf`.

The official release replaces the old C++ socket/handshake with its always-on Rust engine; the legacy libevent DNS parser is deleted. Its typed SocketAddr system resolver already supports IPv4/IPv6, retries and address rotation. However, the fork's prior Android DNS-over-HTTPS proxy hostname fallback (fixed HTTPS `dns.google/resolve`) would otherwise disappear. The patch adds a narrow optional host resolver callback only for nonliteral explicitly configured TCP proxy hostnames, preserving real proxy address candidates and normal native connection behavior. Direct datacenter lookups, literal addresses, proxy credentials, configured hostname, server metadata and transport framing are not redirected by the callback. The prior separate datacenter backup DoH path is unchanged.

The callback receives only the configured proxy hostname/port, including a proxy explicitly checked by the user. The Android implementation sends only the name and A/AAAA record type to the prior fixed Google HTTPS DNS endpoint; no credentials, account data, response logs or redirects. It validates numeric answers twice (Java and JNI), caps the response body at 32 KiB and results at 8 per family. The JNI wait is bounded at eight seconds with a zero-core four-worker executor and coalescing by Android network/hostname; callbacks run off the UI/reactor thread and idle lookup workers retire. Empty or unavailable encrypted DNS results use the normal Rust system resolver. No polling or new third-party library. Rust separates direct and proxy TCP lookups and rejects retired per-session generations on route changes (including direct-to-proxy with the same hostname/port), removes destroyed sessions' subscriptions and rejects replaced resolution query IDs. Generic HTTP DNS lookup purpose remains unchanged. The ABI FFI callback lifetime is quiesced before engine destruction; it must not reenter engine destruction.

The previous fork's native 10-account limit remains, with distinct C++ instances 0–9, JNI array sized accordingly and Rust engine handles mapped to owning instances. The legacy `tgnet.dat` permanent-key format remains supported by the official new engine. The old C++ rpc_result envelope parser is removed by upstream's direct Rust Completed/Failed events; no blind replay of requests whose result cannot be parsed. The 16KiB-aligned Banana WebP build remains pinned; AV1 pixel-budget JNI remains unchanged.

## Build gate

The checked-in official Rust archives are ABI 5 for reproducibility and upstream provenance. They **must not** be linked into the modified application; the new link symbol and native ABI 6 check fail closed. The exact-source build:
1. Fetches recursively pinned source submodules; requires a clean exact engine checkout.
2. Applies the tracked patch, verifies the header and builds via the official locked Rust bundle script with Rust 1.99.1 and Android NDK 27.2.12479018.
3. Verifies the new resolver C symbol and records commit, patch SHA, compiler/NDK/ABI, header SHA, archive SHA, and source-record SHA for each architecture. Restores the source checkout afterwards.
4. Reuses the four independently generated ABI artifacts: API33–36 x86_64 emulators consume that same verified archive; signed universal APK consumes all four from the same exact-source acceptance run. A missing, cross-source, corrupt or mismatched archive fails the build. Neither the source patch nor CI workflow publishes a release.

In a local checkout, after installing the four Rust Android targets and the pinned NDK, run `python3 scripts/android_rust_bundle.py build --abi ABI --output build/banana-rust-artifacts` for each required ABI, then `python3 scripts/android_rust_bundle.py restore --input build/banana-rust-artifacts --abi ABI` (repeat `--abi` for a universal build). The SDK side-by-side NDK 27.2.12479018 path is selected over any inherited runner NDK default; for a custom installation pass `--ndk /path/to/ndk/27.2.12479018`. The actual `Pkg.Revision` must equal the exact pin. For exact-source validation, run with `--host-tests` once. The build requires substantial native compilation and disk space because upstream fat-LTO links all Rust libraries, not just MTProto. CI allocates up to 90 minutes per parallel ABI job; actual Android bundle build time has not yet been measured.

## Evidence before Android CI

On isolated Linux host, using official installed rustc 1.99.1 (58cf8f9c3 2026-10-13) and locked source:
- Rust engine unit: stale direct TCP lookup when enabling a proxy with the same name/port, stale proxy credentials/settings and network-generation rejection.
- Rust integration: fake named proxy requiring the resolver, first unreachable IPv4 then working IPv6 SOCKS5 with authenticating credentials.
- Rust integration: empty encrypted-DNS result, working system-DNS localhost and authenticated SOCKS5.
- Rust integration: direct datacenter hostname resolves through system DNS, without invoking proxy resolver.
- FFI unit: valid IPv4/v6 output, rejects invalid family/count and closed lifetime.
- Existing ABI direct C end-to-end test without resolver: success.
- Python artifact verification: four fixture tests for exact metadata, wrong source/ABI/patch, corrupted archive/header/source record, absent archive.
- Patch reverse-application check and header byte equality; workflow YAML parsing.

These checks do not certify an Android JNI link/runtime, a signed universal artifact, DNS under a real filtered network, physical device batteries or authenticated account upgrade. Required next gates: four ABI archive builds/attestations, exact Android Java/R8/native compile, API33–36 emulator suites, actual proxy A/AAAA/invalid host/change/cancellation with account lifecycle, 10-slot isolation and signed in-place 13.4.6→13.5.0 upgrade. Verify test-server authenticated messaging/media and backup restore before describing those flows as validated. No claim of release parity until these checks pass.
