# RC27 stability follow-up — implementation, not release attestation

Baseline: `4cc408b573c0aed8f321aeae65bc9a4b27aa5f8e`.
This pass prioritizes concrete privacy, UI responsiveness and accessibility defects.
No authenticated account, live translation endpoint, device or production release was exercised.

| Issue | Correction | Regression evidence required |
| --- | --- | --- |
| The update receiver synchronously hashed and inspected the 200–300 MB APK, then repeated verification before showing installer; release metadata was shared mutable state. | Serialize download/verification on the existing OTA worker. Bind download ID, file, value object (version and digest) and auto/manual behavior; reject unrelated broadcasts and malformed APK release version. Only verified install launch goes to UI. | UpdaterUtilsTest exact transaction and identity unit tests; native download/installation, revoked install permission, new release arriving during in-flight download. |
| Daily network request used an async broadcast with HTTP timeouts longer than its execution budget. | Migrate legacy alarm to periodic network-dependent battery-not-low Android JobService, respect existing opt-out. | Device job scheduling, migration and opt-out; no claim of actual daily execution here. |
| Delayed translation / fallback and Google language detection could survive logout and issue old text with a new account's settings, and draft undo could overwrite changes. | AccountScope flows through grouping, fallback and provider checks; no callback from stale scope. Check originating dialog, account, fragment and text before substitution/undo. Google read/connect timeout, bounded response and sanitized exception. | AccountLifetimeTest on signed-out fixture; authenticated end-to-end translation and real compose actions are still necessary. |
| Session export captured account only after entering the worker, not at the export button. | Bind scope before SAF picker, recheck after picker/password and before capture/encryption/write; clear password bytes, reject stale export. | Stale-scope instrumented test; no real exported session submitted here. |
| App-global savings rewrote only the toggling slot's cosmetic preferences and could restore them to a new slot owner. | Gate snow/glow at actual rendering hooks globally without writing account settings. Preserve existing LiteMode masked-flag snapshot. Legacy snapshots containing effects but no owner cannot be safely restored; they are discarded on disable without writing account prefs. | Policy test and multi-account emulator acceptance. Users with older active savings snapshots may need to manually reenable formerly muted effects; no unsafe automatic restoration. |
| Extras cell text was specified in dp, ignored system text size. | Scoped native sp sizing (16/13 sp), existing multiline measurement preserved. | Actual cell geometry at font scales 1.0/1.3/2.0, plus existing EN/RU theme visuals; screenshots and native accessibility still required. |

Host evidence: 21 Python tests passed; Extras catalog structural audit reported 197 options and 231 iOS settings, all checks true. Java source syntax parsed using the JDK compiler frontend without type resolution. Android SDK, NDK and emulator were unavailable on this host, so new Java unit/instrumented tests and full APK compile **have not yet run**. No release is authorized on this evidence alone.

Open confirmed pre-existing audit items BUG-014/015/016/034 remain (product/real-account decisions); no silent archive deletion, ghost semantics changes or forced migration were made.
