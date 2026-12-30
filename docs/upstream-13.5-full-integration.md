# Full official Telegram Android 13.5.0 port

## Provenance and scope

- Stable BananaGram 13.4.6 integration parent: `6280a4bd8ea722ae67922d2a50258c0292e60119`.
- Official previous source: `4a0740dc2a41e53bbb563eee9dafdcf3999bb8d7` (13.4.6/7421).
- Official new source: `6121048fa20114a8a44534ffad0758a5587be63d` (13.5.0/7494).
- The source comparison was tree-to-tree and per-file three-way merge against the explicit official common baseline (the local fork checkout is shallow). Apply upstream changes only to files that actually changed; preserve unrelated fork trees. Native/build integration reviewed separately.
- 1268 upstream changed paths: 1116 byte-identical to the official result at the source checkpoint, 151 intentionally integrated fork variants, one pre-synced default strings XML retained to preserve custom values and old translation fallback. The earlier 154 new strings and 11 graphic resources remain official-identical. The 13.5 source no longer refers to the four deleted old raw resources, so those obsolete files are now removed. No new audio/music media files were fetched.

## Behavioral migration

The layer-239 schema removes most hand-written TL methods/classes and generates replacements. Using the official rename map, the previous official base and Banana changes were mechanically translated before resolving overlapping code. Keep existing local-only deleted-message and history fields in the hand-written Message class, and use canonical Chat protection flags rather than changing protocol serialization. Do not reintroduce obsolete handwritten constructor definitions. Existing ghost method guards and typed synthetic reply objects follow the new schema; the scheduling path explicitly preserves required optional date flags.

The official chat adapter now uses ChatItemType enum. Preserve the fork's distinct filtered row and hidden dummy row, new official card factories and null-safe reply-quote path. The existing V2 voice recorder implementation retains account-selected microphone and bounded voice change pipeline; the obsolete legacy recorder and removed raw assets are no longer applicable. Preserve round-video quick zoom controls and upstream controls; real device usability/camera testing remains required.

Rust engine replaces the old native socket architecture. Permanent portable session backups retain tgnet.dat; restoring to a vacant/recycled slot removes old transient tgnet_engine.dat via AtomicFile before restarting. Native parser/security patches, 16KiB WebP support, 10-account configuration, signing package, monotonic version code, and new build plugins are preserved. The old Java proxy DNS callback is no longer part of the official engine; exact preservation of the fork's DoH fallback requires the separately implemented compatibility resolver and rebuilt four-ABI archives before release.

Keep existing Hide AI preference for the new agent controls. Agent state/callbacks are scoped to the originating account lifetime, cleared on logout, and API credentials are masked in the input and redacted from request/response logs. Official metadata contains provider ID, last four key characters and connection date, not the original provider key.

## Verification and limitations

Host evidence on the source checkpoint: 30 Python tests green, all 197 Extras options structurally verified against 231 iOS settings, AAPT2 actual full resource compilation success, JDK parser processed all 1020 changed/added Java sources plus follow-up edits. No claim of Java/Kotlin type resolution, complete native build or emulator acceptance is inferred from a parser pass. The selected cloud Linux host did not have the complete Android SDK/NDK/Gradle environment.

Before any release: exact-source JDK/Gradle schema generation and compile, R8, all native ABIs including rebuilt Rust engine, complete emulator QA 33–36, stable APK→candidate signed upgrade and database/session migration fixtures, independent screenshot review, signed certificate/version checks. Real authenticated chats, actual proxy networking, SMS verification, external agent providers/payment operations, camera, microphone and physical GPU/performance remain explicitly outside the offline fixture. No live account/import credentials or paid operations are used by unattended QA. Preserve the already published 13.4.6 release until these gates resolve.
