# Android 13.5.0 migration acceptance

The existing release checks remain mandatory. The synthetic emulator fixtures do not sign in,
send Telegram requests, or connect an Agent provider.

* The native suite retains the preceding 103 cases, adds four migration/style/security/Agent
  cases (107 distinct cases per API 33, 34, 35, 36), and retains separate voice evidence.
* Actual native SQLite schema 186 is exercised through migration to 188, preserving account
  data, verifying captions deletion trigger and gift attributes, comparing a fresh schema and
  checking database integrity and idempotent reopen.
* Actual message style settings are tapped in the production screen in English and Russian and
  four palettes. Existing 331 screenshots/API plus 16 style images/API total 347.
* The native security-code hidden activity must apply and release the production secure-window
  reason. No protected content screenshot is requested and no real code is used.
* Agent settings tests use fabricated non-secret local TL metadata only. Account boundary,
  recent models and stale operations are checked without loading or connecting a provider.
* The required JVM inventory captures 60 suites and 336 prior/new test invocations (including
  official TypeUpgradeTest and parameterized grid cases). CI verifies real Gradle JUnit results
  and archives sanitized XML test names/counts/times and exact source/digest manifest. No test
  output, properties, account identifiers or credentials are exported.
* The signed APK requires the preceding signer/package identity, higher version code, 16 KB
  compatibility checks, DEX/R8 and exact source provenance. Native Rust artifacts and ABI
  acceptance are separate required checks.

Run the same smoke runner and independent Android evidence verifier on each API's diagnostics.
Run `python3 scripts/android_jvm_evidence.py <report-dir> --commit <40-character-sha>`
on the downloaded sanitized JVM artifact. Inspect actual reports and required screenshots;
green CI alone is not sufficient.

## Remaining real-device/account acceptance

A synthetic unsigned emulator cannot establish that a real previous-release account remains
logged in after upgrading a signed APK, performs live layer-239 operations, transfers media,
uses SMS/SIM and device cameras, or connects an external Agent. A real authorized test account
and matching signed install are necessary for those claims. Do not represent those scenarios as
verified by offline fixture tests. Test the old signed release → new signed release without
uninstalling on a disposable device, preserve account, chats, drafts, settings and database,
and verify actual message, voice, network, notification and privacy behavior. Never use a
personal account or capture real security codes or Agent keys as QA evidence.
