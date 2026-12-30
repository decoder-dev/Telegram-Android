# Changelog

Notable BananaGram Android changes. Format loosely follows [Keep a Changelog](https://keepachangelog.com/).

## [13.5.0] — upstream integration candidate; native acceptance pending

- Integrate the official 13.5.0 source, layer 239 protocol generator, database 188 migration, native Rust transport and pinned security/build dependencies.
- Preserve BananaGram appearance, account-scoped privacy, Ghost mode, archive/history, message filters, voice changes, local session backup, Android accessibility and upgrade signing identity.
- Adapt Ghost reply types and schedule flags to the actual new schema; protect the new agent/provider credential UI and keep the existing hide-AI preference.
- Retain stable release 13.4.6 until the new candidate passes exact-source full native QA, upgrade and signed artifact checks. This entry is not an attestation of native or live-account behavior.

## [13.4.6] — release candidate for verification

- Verify update downloads off the UI thread, bind each download to its exact signed release, and prevent stale or duplicate completion from replacing the installer.
- Cancel background update checks when Android revokes the job constraints, and use bounded streaming reads.
- Recheck account ownership for queued translations, provider callbacks and encrypted session backup; prevent stale translation undo from replacing another chat's draft.
- Suppress cosmetic effects globally in power saving without overwriting per-account preferences.
- Respect Android system font scaling in custom settings cells.
- Require exact-source native acceptance, device evidence, signing identity, version and APK integrity before stable publication. This entry does not attest that native acceptance has already passed.

## [13.4.6-rc.27]

- Batch channel lookups during sync and reduce redundant chat redraws and glow allocations.
- Preserve downloads when moving a completed file fails and ignore stale cancellation replies.
- Fall back to the system ringtone for unreadable custom tones and center glass preview labels.

## [13.4.6-rc.26]

- Updated the Telegram base to 13.4.6 (7421) and adapted blur settings.
- Restored editing and sending attachments when the caption keyboard is hidden.

## [13.4.4-rc.26]

### Verified

- Retest candidate after policy tests, 230 JVM unit tests, and standalone R8 minify all passed locally. No functional change versus rc.25.

## [13.4.4-rc.25]

### Fixed

- Resume/open-chat lag from whole-cache directory walks during media existence checks; directory listings are batched and cached.
- UI-thread SQLite stalls when loading users/chats for history; storage work stays on the storage queue.
- Repeated Live Photo / motion-photo XMP parsing when opening chats; probe results are cached.
- Dropped `rpc_result` packets that Java treated as Updates when the inner body could not be deserialized.
- Fallback DNS TXT lookup no longer hits the broken `www.google.com` Host-header path; it uses `dns.google` / `dns.google.com`.

## [13.4.4-rc.24]

### Telegram base

- Update the official Telegram base to 13.4.4 (7407), retaining BananaGram changes.

### Fixed

- Palette card taps now persist the selected BananaGram palette and apply the matching Telegram theme slot. The Graphite card also keeps its selected indicator.

### Preview

- The Liquid Glass settings preview now includes incoming and outgoing message bubbles.

## [13.2.2-rc.23]

### Fixed

- Reply previews no longer crash when the original message is unavailable but its quoted text is present. UI code now checks for resolved reply data before reading the reply object, while preserving the quote-to-deleted-messages feature.

## [13.2.2-rc.22]

### Fixed

- Minified builds: `ChatActivityEnterView` fields used by `ThemeDescription` reflection (`messageEditText`, `recordedAudioBackground`, `cancelBotButton`, `paint`) are now kept by name. Obfuscation renamed them, so every theme pass threw `NoSuchFieldException` on a real device and the recording/composer theming silently did nothing (owner's log, 2026-11-27).

### CI

- `scripts/check-theme-reflection.py` now also verifies those four fields in the actual DEX.

## [13.2.2-rc.21]

### Added

- Round video recorder: 1×/2× zoom buttons (the camera's maximum ratio when it is below 2×) in a pill at the bottom right of the preview, visible while recording on cameras that support zoom. A tap animates the zoom and holds it as the new base; pinch-to-zoom continues from that base and springs back to it. Camera flips and new recordings reset to 1×, matching `RoundVideoSession.disableCameraEffects`.

### Diagnostics

- `FileUploadOperation` names the refused path in "trying to upload internal file" so debug logs identify the failing pipeline.
- `ProfileActivity` logs `photos.uploadProfilePhoto` errors; the request failure was silent and the avatar simply never updated.

## [13.2.2-rc.20]

### Performance

- Add `BananaPerfGuard`, a main-looper freeze watchdog: 8 dispatches over 250 ms within 10 s switches liquid glass and chat blur off once per install and tells the user via toast; both stay re-enableable in Settings → Power Saving (BUG-039).

### CI

- Retry transient Maven failures (HTTP 429/502/503, dependency timeouts) in `scripts/build-android.py`: up to 3 attempts with 60/120 s backoff; compilation errors are never retried.

## [13.2.2-rc.19]

### Glass

- Complete the Cherrygram Liquid Glass port: centered adaptive chat header with avatar-in-menu-pill and chevron back, floating glass search button in the tab bar, active-tab stroke, capsule profile buttons, back-pill unread counter, profile tint and action-bar crossfade. All toggles are off by default under Extras → Values → Liquid glass with a live preview.

### Voice

- Add the Doctor Livesey voice-changer preset: an adaptive pitch tracker (YIN at 4 kHz, smoothed, clamped to ±9 semitones) pulls the speaker's average pitch towards a 198 Hz reference while leaving syllable dynamics intact, matching BananaGram for iOS.

### Fixes

- Evict the oldest stored media when the deleted/edited-message archive budget runs out (whole files, speculative retained copies first); records keep text and media descriptors (BUG-017).
- Restore predictive back on API 33–35: `enableOnBackInvokedCallback` was missing from the manifest while LaunchActivity already registered the callbacks (BUG-031).
- Fix duplicate settings row IDs from the glass port that broke compilation, clamp the voice-preset setting to the real preset count, and raise the smoke-suite cap that fired mid-scenario on API 36.

### CI

- Compile the minified standalone build (`minifyAfatStandaloneWithR8`) on every push and pull request (BUG-019).

## [Unreleased]

### Telegram 13.2.2 base

- Import official Telegram commits `e37e0d01f285` and `21f7d109da6a`, including the isolated HTML widget engine and its pinned native submodules. Preserve BananaGram's features, API credential loader and WebP build targets. The source candidate is 13.2.2-rc.17 (7308).
- Keep the isolated widget process out of client initialization when Android changes its configuration as well as at startup.

### Glass

- Complete the Cherrygram (`8c66eb51f`, GPL v2+) Liquid Glass port:
  - Add app-wide toggles under Extras → Values → Liquid glass (all off by default): **Centered chat header** (adaptive compact glass title pill, avatar inside the right circular glass menu pill with drag-to-open menu, chevron back arrow, live preview in Liquid glass settings), **Search button in tab bar** (floating circular glass search pill beside the bottom tab bar), **Outline on active tabs** (1 dp stroke on active folder/shared-media tabs), and **Capsule profile buttons** (50 dp pill radius on profile glass action buttons).
  - Port Cherrygram's Liquid Glass visual and stability fixes: bottom chat folders blur capture (`iBlur3PositionFolders`) and search-bar offset when folders are at the bottom; `MainTabsActivity` glass source z-ordering, zero-alpha filtering, and null-safe `blur3_updateColors` / `GlassTabView.updateUserAvatar`; `ReactionsContainerLayout` double-shadow removal under glass and 200 ms `CustomEmojiReactionsWindow` `glassHandoff` crossfade; `PeerStoriesView` split-composer side-controls guard and story instant camera glass buttons; `ChatActivity` full-width `bottomOverlayStartButton` in split glass mode; `ProfileActivity` `resourcesProvider` fix for blurred menu background; and `ActionBar` glass crossfade support.
- Port Cherrygram's split message field as Extras → Values → Liquid glass → Split message field (off by default, app-wide). The attach button and the voice/send button move into glass bubbles of their own beside the text bubble; the send bubble widens for paid messages and slow mode, recording and trimming hide and restore the attach bubble, and reply, AI, rich-text and draft buttons get small glass circles. Story replies use the same three bubbles. The layout is decided once per field, so a chat whose info loads later never mixes the two layouts; comment fields, popups and channels without posting rights keep Telegram's field.
- The glass preview at the top of Liquid glass now shows the real message field instead of a drawing, so both layouts look exactly as in a chat.
- Add Cherrygram-style Off, Default and Outline highlights under Extras → Values → Appearance. The app-wide choice updates existing screens immediately and uses the current Telegram rim renderer.
- Keep rectangular wallpaper captures at their requested aspect ratio and invalidate recorded glass when source pixels, transforms or wrapped sources change. Reduce per-bubble render targets, release them when hidden, and keep compact incoming messages without a bubble lens.
- Match refraction corners to the message bubble's configured radius and grouping while preserving its native clipping path.
- Drop old view-tree registrations when rebuilding glass screens and discard retired capture nodes.

### Upstream resource audit

- Preserve widget frame recordings after offscreen software snapshots so later hardware and software draws do not become blank.
- Limit the new widget engine's prewarm hold to a short grace period and release it when backgrounded, preserving live sessions. Large widget arguments no longer retain a peak-size scratch buffer after consumption or rejection.
- Release temporary hardware snapshot wrappers and discarded widget software snapshots explicitly. Retain and reuse the screen-capture Surface across resize, then release it after display shutdown, including failed startup.

### Crash fixes

- Restore chat rows for contact information, name/photo changes, bot forum prompts and unsupported messages, which could crash when created or scrolled into view. Filtered messages now use a separate row type from Telegram's dummy rows, and filtered lists choose cell types from the same message list used for binding.
- Complete the unused sticker-list factories so neither header nor sticker rows create null holders; bind each row to its correct model and keep list updates in the correct direction.

### Candidate preparation: 13.1.1-rc.11

- Include the post-rc.10 glass recapture/redraw fixes and refresh-rate selection under Extras → Values → Appearance, plus the bounded private crash report. Physical keyboard flicker and 120/60/30 Hz acceptance remain pending.
- Repair bookmark preference types and recover legacy entries. Existing Extras → Messages now offers the bookmark list, jump-to-message and removal; malformed records are ignored, negative secret-chat message IDs are retained, and logout clears the list before another account reuses its slot.
- Keep advertising and regex options scoped to the chosen account instead of changing AyuGram's process-wide flags.
- Resolve copy-forward media from explicit local attachments or the owning account's cache. Stop on missing/unsupported media, download/upload failures, interruption and bounded timeouts; preserve document sizes above 2 GiB.
- Track the exact created message IDs, wait for server confirmation and share completion/error tracking across album items. Acknowledgements for another send no longer advance the queue.
- Preserve manually scheduled dates. Re-arm only automatically created Ghost dates when a delayed request actually leaves.
- Correct Bot API channel IDs using the numeric offset, including short IDs and monoforums.
- Show automatic poll results without disabling voting or revealing results hidden until closure; toggling the setting no longer mutates manual preview state.
- Remove group mention overrides and badges without dropping reaction notifications or erasing server mention counts. Muted/read folder rules respect the option.
- Route voice messages and round-video recording to the built-in input when selected, including recorder V2. Bound pending PCM during encoder stalls; recover failed legacy recording resumes.
- Hide the actual bot automation panel rather than bot verification information. Allowed secret-chat screenshots no longer generate screenshot service messages.
- Track disappeared profile gifts using opt-in, private, bounded complete-list snapshots. Present historical gifts separately with no ownership actions; reconcile reappearances and upgrades, and clear the cache on logout.
- Refresh the pinned iOS settings inventory to 185 fields. Cross-source audit and physical-device/authenticated acceptance remain explicitly tracked; Kotlin/Rust work waits for the audit.

### Telegram 13.2.1

- Based on official Telegram 13.2.0 (7280) and 13.2.1 (7291). BananaGram's poll-results preview, seconds in call times, edited/deleted marks, hidden badges and visual labels in profiles, and the bubble glass were moved onto Telegram's reworked message cell, profile header and glass sources.
- Restored Telegram code that an old AyuGram port had dropped: messages re-lay out when their effect or the side menu changes, and stale timers and sticker-set icons are released; clearing the local database clears poll mentions again.

### Fixed

- Automatic proxy tries every stored route. It only ever dialed the first four of up to forty, so with those dead it stayed on a dead or slow route until the lists changed. A pass that finds nothing usable now moves on through the pool, a route that connects and falls off three times in two minutes is left, and a route chosen while reconnecting is checked again after 20 s.
- Opening a forum topic before the chat's info has loaded no longer crashes (rc.15, seen on an Honor phone with Android 16).
- The app no longer crashes when an update finishes downloading while BananaGram may not install apps yet. The download receiver lives on the application context and showed the permission dialog without a window; the dialog now opens only over a running screen, and Install in the updater asks again.
- The image cache no longer crashes with ConcurrentModificationException when an image thread reorders it while another evicts; filter keys are kept under the same lock. Ported from Glassgram.
- A bulletin shown with no activity window (app in the background) or while the activity closes is skipped instead of crashing with BadTokenException. Ported from Glassgram.
- Opening a photo from the attachment sheet no longer redraws the whole gallery on every frame of the viewer's animation. Ported from Glassgram.
- Message text drawn at an animation alpha outside 0..1 no longer crashes. Ported from Glassgram.
- Group video chats served as a stream start playing at once instead of after about 25 seconds of silence. Upstream PR 2246.
- With limited photo access on Android 14+, the media permission prompt no longer reopens at every start. Upstream PR 2226.
- Media navigation actions are back in forum topics. Upstream PR 2206.
- Notifications: no more re-creation jank with several chats, the status bar icon stays, notifications read elsewhere are dismissed, "Mark as read" acts at once, inline replies show as sent only after the server confirms, push texts get their formatting and photos and stickers are downloaded for the notification. Upstream PRs 2197–2203 by Zensonaton.
- AV1 videos are converted before sending when this device can decode them, instead of going out untouched as files other phones may not play. Playback falls back to software AV1 decoders up to 1080p, and a failing AV1 decoder is skipped after three failures for 30 days instead of forever. Ported from Forkgram.
- A locked Archive chat's notification shows neither its photo nor its caption. Photos are now downloaded for notifications, which would otherwise have exposed them.
- The "change language" suggestion is offered once per language and never over a language you picked or a custom pack; switching a proxy on and off made it come back each time. Ported from Nagram.

### Changed

- BananaGram Extras and the AyuGram and exteraGram settings screens use Telegram 13.2's simple glass layout, the closest Telegram has to iOS inset grouped lists: a glass header with a centred title and round back button, and rows grouped into rounded cards on a grey background. Rows no longer paint flat white strips or grey divider shadows. The exteraGram hub keeps its own logo header.
- Extras switches read as plain English in sentence case (“Avatar glow”, “Don't swipe to the next chat”) instead of iOS key names like “Avatar Glow Enabled”. Confirmation dialogs ask a question (“Start a call?”, “Send this sticker?”, “Open Telegram link?”) instead of repeating the switch name.
- Theme names fit the picker: White, Cream, Graphite and Black (Белая, Кремовая, Графитовая, Чёрная). The selected Cream theme is marked in its accent; the white mark was invisible on the cream card.
- Message bookmarks show the chat name, or “Chat unavailable”, instead of raw dialog and message IDs. Empty message history no longer offers “Clear local history” and, when saving is on, says nothing has been saved yet. Exported filter rules use a monospace font, and a failed link import has a title.
- The welcome screen and the sign-in screen always show a proxy button, so a proxy or Auto MTProxy can be set up before signing in. Telegram showed it only once a proxy was on or after 5 seconds of failing to connect. The icon fills while a proxy or Auto MTProxy is in use.
- BananaGram Extras follows the iOS layout: Ninja, Ghost, Privacy, Appearance, Chat list, Tab bar, Messages, Media, Profile, Network, with an icon per section. The new Appearance section holds the island, glass, glow, snow and chat look; Network holds keep-alive and the download and upload boosts. Long sections are split under headers, such as Display, Composer and links, Message menu, Reactions and stickers, Channels and gifts.
- The AyuGram screen no longer repeats BananaGram switches: ghost mode and its packets, read after send, scheduled sending, the push service, ad hiding, local Premium and the marks live in BananaGram Extras. A one-time migration carries any value set on the AyuGram screen into every account.

### Removed

- UpdaterBottomSheet2, an unused second copy of the updater sheet.

### Added

- When Telegram cannot be reached for 15 s, or the connection falls off three times in two minutes, a bar offers to turn on Auto MTProxy. It appears at most once a day and never while Auto MTProxy is on.
- Up to ten accounts without Telegram Premium (Nekogram allows eight). The add-account rows, the account list footer and the Premium limits sheet no longer offer Premium for more slots. From the fourth account on, the account's notification summary no longer replaces the video encoding, music, import or live location notification.
- Extras switches from other forks, all off by default:
  - Messages → Composer: **Hide keyboard on chat scroll**, which closes the keyboard when you start dragging the message list (Nekogram, OctoGram, Cherrygram), and **Hide Send As button**, which keeps sending as the chat's default identity without showing the avatar button (Cherrygram, OctoGram).
  - Messages → Display: **Expand quotes**, which opens collapsible quotes once; you can still collapse them (OctoGram).
  - Messages → Message menu: **Copy photo**, which puts a downloaded photo on the clipboard. It is hidden for protected, paid and spoiler media (Nekogram, OctoGram).
  - Media → Calls and input: **Confirm sticker send** and **Confirm GIF send**, alongside voice confirmation (OctoGram).
  - Privacy → Notifications: **Silence non-contacts**: private messages from people outside your contacts notify without sound or vibration. Bots and Telegram's service account stay audible (Nekogram, Cherrygram).
- Two BananaGram app icons, Graphite and Cream, with the banana mark on the theme backgrounds. Every app icon is unlocked; none needs Telegram Premium or is hidden when Premium features are blocked.
- The BananaGram hub picks a theme from live mini-chat previews of the four bundled themes, like the iOS theme picker, instead of a list of names.
- The updater checks for a new release once a day in the background (an inexact alarm that never wakes the device) and posts a notification once per version. Tapping it opens the updater sheet. The check follows the updater's "Check on launch" switch.

### Fixed

- Photos and files send again when Telegram keeps them in the app's private cache (when shared storage is unavailable): the upload check that refuses app-private files also refused that cache, which official Telegram never did. Restored two lines lost in AyuGram merges: the price of paid photos and videos (they went out free) and replying to the quoted message.
- Fixes from official Telegram (DrKLO/Telegram, 7 November): reply from the menu of protected messages, no Save for protected messages in a selection, removed chat photos no longer counted in the profile gallery, fullscreen video uses the hidden navigation bar area, full resolution when editing motion photos, the playback speed icon no longer lags a step behind, adaptive dialogs no longer crash with themes without window animations, Ban instead of Unban for non-subscribers in channel Direct Messages, a visible close button in popup notifications, detached views are released from chat backgrounds, and missing English strings.
- The day/night switches on the welcome screen, in the side menu, the chat list menu, the theme previews and channel colours work again. They switched to Telegram's Blue, Night and Dark Blue themes, which BananaGram never applies, so a tap did nothing. They now toggle Classic White and Black or Cream and Graphite, whichever pair is in use.
- Auto MTProxy no longer drops a working connection: it stays on a route that is connected instead of jumping to a faster ping every ten minutes, since each switch reconnects every account. After a slow reconnect it first checks the selected route and keeps it while it answers, and leaves it on fresh pings rather than ten-minute-old ones. When no candidate answers, it fetches new lists at once instead of waiting for the next refresh.
- The Auto MTProxy switch works independently of Use proxy. Turning it on takes over even when Use proxy is off or your own proxy is selected, and turning it off brings that proxy and its Use proxy state back. While it is on, Use proxy pauses and resumes it: off disconnects and stops fetching and probing until you turn it back on (before, the next probe turned the proxy back on), and on connects through the selected automatic route or the first one that answers. Opening a proxy link hands routing back to that proxy.
- BananaGram's ghost "Don't read messages" works again. Since AyuGram's ghost settings moved into BananaGram (rc.5), the network hook still let a read through whenever AyuGram's own read switch was neutral, so read receipts were sent with the option on. The hook now lets a read through only when that exact request was allowed, and the remaining shared one-shot permit (reading a self-destructing secret message) expires after 5 seconds instead of staying armed until ghost mode is turned on.
- Archiving deleted messages no longer holds the database queue while their media is saved: the rows are read there, and the files are moved on the file loader queue, still before Telegram deletes them. The archive media folder sits in the app's private external files, on the same volume as Telegram's cache, so saving a cached file is a rename instead of a copy.
- An AyuGram archive database that cannot be opened (for example after an update without a migration) is set aside as .broken and a new one is created, instead of crashing the app on every launch.
- Session backups carry only the account's identity and the user's own choices. Sync cursors and "already loaded" flags (dialog list offsets, drafts, folders, unread chats, contacts, push registration) stay behind, so a restored account loads its chat list, drafts and folders from the server instead of treating them as loaded.
- When an AyuGram filter is skipped for taking too long, a notice names it; the switch stays on, so it used to stop working silently.
- Session backup and restore no longer carry the device's own settings. Slot 0's preferences file is shared with the passcode, lock state and push token, so a backup exported the source device's passcode hash and salt, and restoring into slot 0 replaced the target device's passcode, lock state and push token. Backups now hold only the account's own keys, and a restore replaces only those, also for files exported by earlier builds.
- The AyuGram archive keeps the media of deleted and edited messages, including secret-chat and self-destructing media, in app-private storage instead of public Downloads, where any app could read it. Existing files are moved and the archive rows repointed on first start. "Clear AyuGram database" now deletes the files too, and logging an account out deletes that account's archive rows and the files no other account uses.
- AyuGram regex filters can no longer freeze the chat list, a chat or notifications: every match has a 20 ms budget, and an expression that exceeds it or overflows the stack (such as ^(a|aa)+$) is dropped until the filters change. BananaGram's notification filter check has the same budget. Verdicts are cached per account, so two accounts with the same chat and message ids no longer share them.
- Ghost "Read on interact" no longer reads a chat when you merely tap a message, which also happened when opening its menu. Sending, replying, reacting, voting and forwarding still read it once they succeed.
- Delete permissions for archived messages expire after two minutes and no longer pile up, so a delete that failed or was cancelled no longer keeps that message out of the archive for good.
- The AyuGram "WAL mode" switch now survives a restart (it wrote a different key than it read), and turning it off keeps a rollback journal instead of disabling the journal entirely, which could corrupt the message database on a crash.
- The AyuGram archive database no longer wipes itself on a future schema change without a migration; only a downgrade starts it over.
- Fourteen BananaGram labels that still showed in English in the Russian interface are translated: profile mutual-contact and creation rows, message bookmarks, select-from-author, jump to start, expire now, local group alias, add to folder after joining, revoke all invite links, recent chats, the story ghost-mode prompt and the ghost mode switch.
- Ghost mode's "Schedule messages" no longer schedules where Telegram itself offers no scheduling: quick replies and welcome messages, chats where messages cost Stars, monoforums, a forum outside a topic and channel comment threads. A shortcut message created in ghost mode was turned into a scheduled one, and sends in the other chats could be rejected. They are sent normally there.
- Ghost mode's "Read on interact" now works in groups and channels: it sent messages.readHistory, which the server rejects for supergroups and channels, instead of channels.readHistory. Like AyuGram Desktop's "mark read after action" and Nagram, it now also reads a chat after forwarding into it, reacting, voting in a poll, sending an inline bot result, pressing a bot's peer button or sending quick replies, not only after sending a message. Only a successful action marks the chat read. Each such read now carries its own permission, so two actions in two chats close together (two quick reactions) both mark their chats read; the shared one-shot flag let the first consume it and dropped the second. "Read until here" in the message menu uses the same per-request permission.
- Ghost mode's "Schedule messages": photos, videos and rounds no longer go out with a send time that has already passed. The time was fixed when the message was created, before conversion and upload; a video that took longer than the 26 s margin reached the server with a past date and was sent at once, showing you online and out of step with the scheduled copy, so it looked unsent. The date is now set again when the request actually leaves, and a notice says the media appears in the chat once it is uploaded.
- With "Save deleted messages" on, a mass delete in a busy group, or messages deleted in a secret chat, no longer hold up incoming updates. The save read each deleted message with its own blocking database round trip on the update queue; the whole batch is now read and saved in one task on the database queue, still before Telegram removes the rows.
- Ghost mode with hidden online and "offline after activity" no longer sends a status update every 5 seconds. While another session (such as Telegram Desktop) stays online, the server answers each offline correction with "online" again, and the app corrected it again 5 s later, for as long as that session was open and even in the background. Corrections triggered by status pushes now back off from 5 s to 5 minutes, and sending a message resets the delay.
- With "Schedule messages" in ghost mode, a recorded round video no longer looks unsent. Ghost mode sends it as a scheduled message, which never appears in the chat, and Telegram 13's new round camera only closes when the round appears there, so it stayed on screen with its last frame. It now closes after sending, as the old camera already did.
- Proxies given by host name connect faster. Their address lookup asked www.google.com for Google's DNS JSON, which now answers 404, so every lookup waited for that before falling back to system DNS. It asks dns.google directly and ignores CNAME answers, which are host names rather than addresses.
- Message history: one deleted message that failed to archive no longer drops the rest of its batch, which Telegram then deletes for good. A message whose formatting is over the archive limits is kept as plain text instead of being skipped.
- Video download: asking for a second download while one runs no longer risks Android's "did not call startForeground" crash, and closing the service at the moment a download ends no longer passes a cleared process id to yt-dlp.
- The avatar and reaction glow cache draws an unusually large glow directly instead of risking an exception while allocating its bitmap.
- A run of failed downloads, such as all of a deleted chat's files, shows one "Message not found" bulletin instead of one per file, and a download without a file no longer counts as the one that failed. Ported from Glassgram.
- Tapping the keep-alive notification opens its system channel settings, where it can be hidden; the service keeps running. It used to open the app with a mutable PendingIntent. Ported from Glassgram.
- With glass bubbles on, outgoing messages are glass too. Their gradient colours were read past the glass tint, so they stayed opaque while incoming bubbles showed the blurred wallpaper.
- AyuGram: copying a secret-chat attachment into the deleted-message archive closes both streams on failure and removes the partial file. Regex filters are thread-safe (the chat list, notifications and downloads read them from different threads) and skip a stored expression that no longer compiles instead of crashing. Delete permissions and one-shot read/schedule flags update atomically. AyuForward waits are bounded at 15 minutes, so a send or download that never reports back no longer keeps a thread and its observers alive forever.
- Opening a chat no longer scans the whole deleted-message archive on the main thread. The deleted-message, edit-history and reaction tables had no indexes, so every history page, the "edited" check and each reaction lookup grew with the archive. Database version 22 adds the indexes through an explicit migration; the destructive fallback would otherwise have wiped saved history on upgrade. Deleting a saved message also deletes its reactions instead of leaving them behind.
- The archive lock tolerates a corrupted failure counter instead of crashing on unlock, and the island label no longer splits an emoji when it shortens a long title.
- AyuSync closes the HTTP response it used to leak and backs off from 1.5 s to 5 minutes between retries instead of retrying every 1.5 s forever.
- Session backup export, import and restore log the failure type instead of failing silently.
- With "Don't read messages" on, the unread-reactions and unread-mentions buttons in a chat no longer come back after being cleared. Ghost mode skipped messages.readReactions and messages.readMentions, which only clear your own badges and are visible to nobody, so the server kept the counts. Listened voice and round messages stay unsent.
- BananaGram Cream draws switched-off controls at 3:1 contrast, the WCAG minimum; they were at 2.6:1. The gallery background in attachments and inline code in incoming messages no longer stay Telegram blue in Cream and Graphite. Both palettes live in BananaPalette, and a JVM test keeps every text and control pair at WCAG AA.
- Automatic proxy waits at least 20 s after a switch before a failure-driven switch, and only switches while the app is still connecting through the proxy. On slow mobile links it used to hop to a new proxy every 6 s and reconnect every account.
- Changing or removing the archive password now shows the lockout countdown after the fifth wrong attempt, like unlocking does, instead of "0 attempts left".
- The exteraGram appearance settings no longer show a dead "People Nearby" drawer switch labelled "Or choose a venue"; Telegram removed the feature.
- Saving self-destructing and auto-deleted messages (AyuGram "save deleted", on by default) no longer blocks the UI thread. For every expiring message the hook waited on a storage-queue read and then wrote the AyuGram database, and could copy media, on the main thread. It now runs on the storage queue, still before the message and its files are deleted.
- The AyuGram regex-filter verdict cache is cleared after 256 chats instead of growing for the whole session.
- Glass bubbles reuse their recorded backdrop while the bubble stays in place. Re-recording on every frame made the GPU recompute each bubble's blur and refraction whenever anything in the chat animated.
- Avatar and reaction glow are drawn from small cached bitmaps instead of a shadow-layer stroke that was blurred again on every draw while scrolling.
- Opening the message menu skips the edit-history database query for messages that were never edited.
- The auto-download check no longer builds a full MessageObject for every media message when regex filters are off. The AyuGram hook parsed text, entities and emoji on each check while scrolling and loading chats, only to have the disabled filter return false.
- The updater sheet no longer crashes when "Check on launch" or "Auto-download" is tapped. Upstream TextCell creates its switch only with needCheck, so these rows had no switch and setChecked hit a null Switch. TextCell now creates the switch when a text-and-check setter needs it.
- Strings defined in ayu.xml and extera.xml now reach the generated localization assets. The advanced preferences, updater and other exteraGram/AyuGram screens showed "LOC_ERR:" labels because the generator read only strings.xml.

- Banana ghost switches and local Premium apply only to the account they are set on. They used to write AyuGram's process-wide flags, so one account's ghost mode leaked into every other account. A one-time migration resets the leaked flags; accounts without Banana ghost send read receipts and online status again.
- With "Read on Interact" off, sending in a ghosted chat no longer marks it read. Switching "Don't send typing" off restores typing, recording and upload status. The double-tap action defaults to the quick reaction, as in Telegram, instead of Off. It alone decides double-tap behavior: react, reply, repeat and translate work on incoming messages while "Double tap to edit" is on, and only the reaction requires a reaction the chat allows.
- "Send as round" goes through Telegram's round-video path, the same one a camera recording uses, so the message gets a round preview while uploading and the right secret-chat attribute.
- The keep-alive service no longer crashes the app when Android 12+ refuses foreground promotion of a background start.
- "Clean tracking links" also cleans photo, video and file captions, not only text messages.
- Deleted and edited marks stay on the account they are set for. The time label and the edited-text animation now read the same mark, so the animation finds it when the Banana mark differs from AyuGram's.

### Changed

- Settings credit decoder-dev and link this repository. Visible AyuGram names are replaced; the storage folder keeps its name so existing downloads stay reachable.

- Enter the foreground before rejecting a video download, so a rejected request no longer crashes Android 9+. Message shots are shared through a configured FileProvider cache root. A cancelled voice-model download reports the abort once without a failure toast. Deleted/edited marks are truncated without splitting surrogate pairs. Automatic MTProxy list downloads run on a dedicated queue instead of the shared global queue. The tlrpc patch script no longer uses an invalid escape sequence.
- Ghost typing, recording and upload toggles each apply to their own activity kind, including activity requests built outside `sendTyping`; cancellations are never dropped. Compact folder names keep custom emoji offsets and surrogate pairs intact.
- Session export asks for the password twice. The island chip uses dp margins and an open chat shows a single chip. VLESS link errors come from string resources. Message shots older than an hour are pruned from the cache.
- The in-app updater registers one exported DownloadManager receiver, so a finished download reaches verification and the install prompt; a missed broadcast no longer blocks the update button until restart, and release dates are parsed as UTC. Archived history names the chat, seek labels are localized, mark fields stop at eight characters, and the filter limit has its own message.
- Limit selectable and applicable themes to the four BananaGram iOS palettes, including imported files, previews, background transitions and per-chat overrides. Migrate retired Glass palettes to Classic White/Black and retain glass as a separate Extras switch.
- Wire the glass switch to native refraction and chrome on every allowed palette. Text bubbles use cell-owned wallpaper-only GPU backdrops on Android 13+, release their RenderNodes on detach, respect drawable alpha, and fall back without a redraw loop. Tint and top/side/bottom highlights are independent. Shader initialization failures retain the ordinary blurred backdrop.
- Disable the nonfunctional Keychain-backup and local-transcription choices with an explanation; the latter no longer bypasses server transcription limits. Label TikTok/Shorts controls according to their implemented external-app behavior.
- Translate 118 remaining English Extras and theme labels in the Russian resources. All 157 Extras switches now have Russian labels.
- Reuse each dialog/reaction layout's glow paint and rebuild its shadow only when color or density changes, avoiding paint and shadow allocation on every draw while glow is enabled. Device frame-rate improvement has not been measured.
- Photo viewer initialization no longer adds a duplicate PiP item through an uninitialized menu. Restore the separate delete button; PiP stays in its existing submenu.
- Restore the current Telegram message serialization tail before local attachment metadata, including quick replies, effects, paid-message fields, summaries and rich messages. Read current-layer media and processing flags without interpreting inverted media as an older topic-start flag. Regression tests cover the `RichMessage` constructor `2001` cache failure and repeated photo viewer initialization.

### Validation

- Main Android Java sources and AndroidTest sources compile; all 50 JVM tests pass. The per-setting [feature attestation](docs/feature-attestation.md) covers 176 iOS settings, 157 Android switches, known implementation gaps, and unperformed GPU/device/authenticated-server acceptance.

## [13.1.1-rc.1] — 2026-10-27

This is a source-only release candidate pending a successful Android build and emulator smoke run. No APK is included in this release. The previous AyuGram proprietary-submodule dependency has been replaced with documented GPL-2.0 history helpers in the source tree.

### Fixed

- Auto MTProxy probes at most four candidates per pass, 200 ms apart, and only while the app is in front. A candidate that did not answer is not turned on. An enabled proxy that was added by hand stays selected. A list fetch closes its error stream, and a missing proxy address no longer crashes the refresh.
- Saving a photo, video, or file to the gallery marks the row pending only on Android 10 and later, writes with the output stream that exists on Android 7, and deletes the row if the copy fails. A decoder that never produces a frame stops its frame callback instead of invalidating forever. Hardware Back deletes the selection or the character before the caret, and leaves the screen when the caret is already at the start.
- Save-deleted and save-edits no longer treat a group or channel id as a user id, so a cached bot cannot turn retention off for that chat. A missing id in the auto-delete timer is skipped, and one failed history save does not abort the rest of the timer. Archive unlock checks that the host is a fragment activity before showing biometrics, and a failed password dialog does not leave the prompt stuck. The proxy list uses stable ids that cannot collide with the automatic-proxy and VLESS rows. The island chip removes its overlay only when the parent is a view group. A VLESS short id is validated as a whole value, and the error text survives a missing locale.

### Added

- The BananaGram Extras hub follows the iOS ForkExtrasController sections: Ninja, Ghost, Privacy, Chat list, Tab bar, Messages, Media, and Profile. Boolean settings are stored per account in `BananaConfig`, with English and Russian labels.
- Non-boolean ForkExtrasSettings (integers, marks, and backends) have a Values hub, English and Russian labels, and the same defaults as iOS.
- High-impact toggles change behavior: hide ads, local Premium, confirm before a call, hide mention and pinned notifications, hide the stories row, collapse the archive, exact counters, hide selected service messages, and Ghost read-on-interact synced with AyuGram.
- Value preferences are wired for deleted and edited marks in history and on message labels, double-tap seek seconds in the photo viewer, and outgoing photo quality in `AndroidUtilities.getPhotoSize`.
- Extras that were previously only switches now run at their call sites. While a chat is open, the Dynamic Island chip can show the chat name and follow the app icon. The message menu adds Message Shot, Save to Saved Messages, Repeat, Select from author, and Bookmark. The chat menu can jump to the start of the history. Invite links can be revoked in bulk. After joining a chat, the app can ask which folder to use. A group can keep a local alias. Scrolling from the bottom of one chat into the next chat can be turned off. Recent chats can be opened from the navigation drawer.
- Ghost and privacy options in this pass cover silent send, an Ayu forward gate, screenshot overrides for secret and protected chats, an Expire now action for disappearing messages, keeping banned chats in the list, hiding activity in private chats, and staying on the latest message after a refresh. The gift-stars redirect can be skipped. TikTok and YouTube Shorts links can open outside the app when a download extra is on, and saved gallery filenames can be prefixed with `BananaGram_`. Banana `SAVE_DELETED` and `SAVE_EDITS` feed the AyuGram history gates. When save-deleted is on, the local auto-delete timer keeps the message instead of dropping it, and self-destruct photos, expiring media, and view-once media are not wiped on this device. Send with Return sends the draft on the return key. When Telegram statistics are off, analytics requests are dropped. Opening a Telegram link or a share link can ask for confirmation first. Folder names can be drawn in a compact form. Download and upload boosts stay inside the existing caps (one extra download slot, at most three concurrent uploads) and turn off when the power-saving Extra is on or the device is in power-save mode.
- Banana keep-alive does not wake the phone while the interface is open. In the background it schedules a single inexact alarm no sooner than 15 minutes and does not hold a partial wake lock.
- Auto MTProxy is a row in the proxy list. It fetches public MTProto lists and accepts `tg://proxy`, `t.me/proxy`, and `host:port:secret`. A proxy added by hand stays selected. The list refreshes on a 10-minute interval. A refresh is skipped when the app has been in the background for a minute, power save is on, or there is no network, and another refresh is not scheduled after that minute in the background. Each pass probes at most four candidates, 200 ms apart, and only while the screen is on.
- Classic proxy links stay available. `tg://proxy` and `t.me/proxy` still add SOCKS5, MTProto, and WEB proxies, and those three remain the live transports.
- A `vless://` link can be pasted and saved from the proxy list. This Android build does not embed Xray, so the saved link does not replace the active SOCKS5, MTProto, or WEB proxy.
- Archive and Saved Messages can be locked with a password. They stay hidden until Settings is tapped 10 times, then a PBKDF2-HMAC-SHA256 password or biometrics opens them. Revealing the row does not unlock it: until the session is open, those rows stay title-only, with no peer names, previews, or badges. The session locks when the app leaves the foreground, and it also locks when the last Archive chat, Saved Messages chat, or archived profile leaves the stack. While Archive contents are on screen, the recents snapshot is kept blank. Setting a password mutes archived chats, keeps them in Archive, and clears their notifications. Notifications for those chats show a generic title and body while a password is set. Existing archive toggles are left as they are.
- The theme picker lists Classic White, Classic Black, BananaGram Cream, and BananaGram Graphite. Cream and Graphite use the iOS palettes (warm paper by day, warm charcoal by night). Classic White and Classic Black keep the stock day and night assets. Choosing one of these palettes turns a clock schedule off. The app still follows the system theme on Android 10 and later when no schedule is set, and does not switch by clock time on older versions.
- The theme picker also lists BananaGram Glass and BananaGram Glass Night. Glass is a static frosted look: mist by day, slate by night, rounder chat panels, a capsule send button, and lifted chat-list cards. It does not run a blur loop. Cream, Graphite, and the two classic themes are unchanged. The banana launcher icon is unchanged.
- The launcher icon, the round icon, the notification mark, and the in-app island use the BananaGram banana-and-plane artwork. The default activity icon is set explicitly so the banana mark wins over a library icon.
- The signed-in account can show a visual label that only you see: None, SCAM, FAKE, SUPPORT, or BOT. It is drawn on your profile and in the navigation drawer. It does not change the account on the server. If the server already marks the account scam or fake, that flag is shown instead.
- `SECURITY.md` asks for vulnerability reports through GitHub private vulnerability reporting for this fork. Dependabot alerts, Dependabot security updates, secret scanning, and secret scanning push protection are enabled. Code scanning is not configured, and this tree does not add a CodeQL workflow.
- A few client fixes landed with this polish. A video decoder that never produces a frame backs off and then stops, instead of spinning. When playback ends, the media session publishes a stopped state. Gallery saves are marked pending until the file is written, so Android 16 does not discard them. Proxy sockets open with the address family that DNS actually returned, IPv4 or IPv6. Spoiler thumbnails and hint flicker no longer invalidate the view on every frame. Story chats load by a positive chat id. Refreshing a profile photo asks for that photo instead of only the first 80. Media captions in a supergroup receive that chat's custom emoji. System force-dark is off, so Android does not recolor the chosen theme. On a device with a hardware keyboard, Back deletes one character in the focused text field instead of leaving the screen. The chat list does not relayout while a dialog or sheet is open.

### Planned adaptations

Researched upstream fixes to adapt into this client. Not shipped until adapted and verified; see [port-sources.md](docs/port-sources.md).

- **BananaGram:** [сохранение исключённых чатов](https://github.com/decoder-dev/Telegram-iOS/commit/5b83d2df95b8f3c52654d1e0daae5d97f3ecd5ea) без потери [закреплений](https://github.com/decoder-dev/Telegram-iOS/commit/a9e065064383e2331918a0a9f05a875f84ba52bc) и структуры форума.
- **BananaGram:** [защита от подозрительных отправителей](https://github.com/decoder-dev/Telegram-iOS/commit/007fb3f1acddbb9484544e0f9d91e9d850c8c47d) — задержка прочтений до подтверждения.
- **AyuGram ПК:** [исправления архива, ссылок и прочтений](https://github.com/AyuGram/AyuGramDesktop/commit/105b6c21a69703a5c103d1615e4fbba12b519c3b) ([архив](https://github.com/AyuGram/AyuGramDesktop/commit/d623608993885a3456fc4a118ebaa2030fd407c4)).
- Remaining gaps are mostly Ghost and Ayu flows that still need live-server acceptance. 156 of 176 Extras settings are marked `implemented_behavior_wired`, including per-chat regex filters and the display-only visual label. The AyuGram disappearing-media timer fix is in this tree when save-deleted is on.
