# Official Telegram Android 13.5.0 resource synchronization

This is an **additive resource-only sync**, not a Telegram core or protocol update.
Official [DrKLO Telegram 13.4.6 / 7421](https://github.com/DrKLO/Telegram/commit/4a0740dc2a41e53bbb563eee9dafdcf3999bb8d7)
to [13.5.0 / 7494](https://github.com/DrKLO/Telegram/commit/6121048fa20114a8a44534ffad0758a5587be63d).
Fork integration base: `1f783435a0ff4ae5cb1dd6564065c8392e987ea9`. Upstream sources remain under their existing license and credits; see LICENSE and README.

Three-way comparison identified exactly 11 new resource assets, 4 removed raw assets and one edited default strings XML (+154 new strings, -2 old strings, no changed existing values). Imported:
- 8 independent vector drawable XMLs (wallet, collectables, AI provider icons); all have no external resource references.
- 1 widget avatar WEBP and 2 graphics-only AGSL gift shader sources, byte-identical upstream objects.
- 154 exact new default English strings, including numbered placeholders. None previously existed in the fork. No localized official strings changed between these upstream revisions; existing localized files remain untouched.

All four removed raw assets and two removed string IDs are still referenced by the current Java code, so they remain. The differences already in the fork (launcher and notification branding, localized/custom labels, colors, styles, provider paths) were not overwritten. No manifests, app IDs, permissions, layouts, app behavior or user preferences changed. No audio/music retrieved or changed. The 13.5.0 resource entries are passive: they do not implement or enable official 13.5.0 AI, payment/wallet, SIM, gifts, or other new flows; version remains 13.4.6.

Outside res/, official adds `fonts/username.ttf` with no current source caller and changes `grammars.dat` alongside its JNI reader/generator. Both intentionally deferred to a full source upgrade with font license/caller and parser-compatibility review. No asset replacements.

The companion JSON pins source commit, string keys/content hash, format argument order and exact file hashes. Host resource tests assert uniqueness, correct format arguments, independent vectors and preservation of old source dependencies. Native AAPT2/build and visual emulator QA remain release requirements.
