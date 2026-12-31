# Conversation signature: first production refresh

The attachment card inconsistency is caused in part by the native drawable's
`TYPE_MEDIA` shape also being used for joined text and document groups. The
old glass rim was only applied to `TYPE_TEXT`. The new content-card path draws
the same existing cached rim on the native shape; real image backgrounds,
compact/plain mode and custom selection paints are excluded. The previous
wallpaper backdrop, theme fill and all gestures/download/selection mechanics
are retained. The new path creates no per-cell backdrop, allocations for
bitmap captures, polling or animation. It respects existing glass and rim
preferences, including zero strength.

The standard Banana Cream and Graphite file title, info, progress and fallback
thumbnail roles now derive from their existing semantic text/secondary/accent/
surface palettes. Classic and other palettes are not overridden. Dialog
context/pinned accessory and composer shells use a quieter radius without
changing layout or click targets; all native header/content actions stay
available.

## Gates

- Required JVM new case exercises content-card eligibility (including actual
  media exclusion). All existing host/evidence suites stay required.
- Instrumented native draw test checks actual pixels of the tail-less media
  drawable rim for glass disabled/enabled and ensures the stroke does not fill
  the card. Existing cached-backdrop, compact-mode and native geometry tests
  remain in the same class.
- Native UI QA after upstream integration: in a synthetic existing username
  chat insert a local document (e.g. sample.txt), adjacent incoming/outgoing
  messages, reply, reaction, image and playable voice. Capture real light and
  dark, Cream and Graphite, English/Russian at standard + large text; confirm
  consistent borders on joined text and files, opaque readable download state,
  no overlay on image contents, pin/business accessory and composer layout,
  unchanged send/keyboard/reply/edit/download and accessibility actions. Check
  narrow width and 48dp button targets. Repeat glass off and low-power mode.
  Compare frame pacing/allocations to the same upstream build; emulator
  measurements are not physical battery or audio/haptic certification.
- No screenshot or full Android compile claimed by the isolated host.

## Second pass: document metadata and accessory hierarchy

- Documents keep the native two-line middle-ellipsized name (to retain the
  useful extension), while a single size · type metadata row reserves width
  for transfer progress and falls back to size alone for missing extensions.
  TalkBack retains the full original filename, including in linked previews.
- The top accessory uses quiet secondary preview text and foreground title
  in the branded themes. Pin/list/close now reserve a 48dp trailing target and
  the pinned image rounds match the existing file preview style. The business
  pause/resume action is restrained contextual text with the native pressed
  state instead of a saturated capsule, 48dp tall, and sizes for localization;
  its adjacent menu is 48dp and has an accessibility label.
- The branded quote roles now distinguish message/body versus attachment
  labels and use the primary foreground on selected content. Custom/Classic
  color maps are unchanged.
- New instrumented metadata case draws upon real Android TextPaint and
  StaticLayout to check Russian and RTL, long extension, empty extension,
  large type and narrow/tiny width. During device QA, verify the business
  start/stop text actually fits localized narrow widths, the menu and pinned
  controls do not overlap, the pin animation doesn't cross the text, and
  TalkBack reads the filename and download state.

### Independent review follow-up

Business-bot text now occupies a measured sibling slot, rather than relying
on right-padding derived from animated label width. The stable preferred action
width is capped for narrow rows; the action and menu retain distinct 48dp targets
where the row can physically accommodate two targets. Both reading directions
mirror the same slots; narrow layout cannot render text beneath the hit areas.
The original filename and MIME fallback remain available to accessibility.
JVM geometry regression includes large localized widths and constrained
widths, while the native accessibility regression checks type fallback.

### Independent native evidence contract

The added fixture attaches actual production ChatMessageCell document and reply
rows, and BusinessBotButton, to a disposable unsigned activity's window. Its
file is synthetic and local; no account credentials or remote file transaction
are needed. It binds a long mixed-script filename, requires a single-line PDF
metadata layout, full original filename/type in the native accessibility node,
within-viewport document shape, actual reply layout, and disjoint measured
48dp menu and action targets. Four screenshots per API capture actual cells and
accessory in Classic White, Banana Cream, Banana Graphite, Classic Black;
the final two use an at-most-300dp measured pane and large chat typography,
with mirrored RTL layout in the final palette. The fixture waits for the actual
pane width before production cell binding, using Telegram's supported synthetic
preview width contract (both MessageObject and ChatMessageCell), not assuming
a Dialog width changes global display metrics. The measured parent and cell widths
must match, and the original bubble-fit assertion is retained. Every UI operation
and capture is bounded; the actual attached document, reply and business geometry
must remain identical across two rendered frames before assertions/capture. No
global looper idle or fixed delay establishes success. This is not a screenshot of a complete chat
screen and does not claim localized RTL voice or system-wide XL type.

Strict CI now requires 111 distinct native cases per API (formerly 107; three
new design regressions plus this fixture), 125 actual native executions per
API (16 settings/style across eight fresh-process shards + 109 remainder),
and 351 named screenshots per API (formerly 347). The separate voice gate,
345 required JVM cases (341 upstream + 4 design), all four Rust ABI jobs,
Lavapipe API33/34/35/36 matrix, and signed upgrade gate remain required.
Before release inspect real output; test code is not evidence that tests passed.

The only preexisting direct ChatActivity fixture intentionally never invokes
onFragmentCreate: the production lifecycle requires account/peer state and
loads dialogs/messages, starts observers and may send requests. The existing
theme-preview sample is not a full chat route. Without an authorized disposable
account (or a separately implemented deterministic offline ChatActivity fixture),
full-screen paired before/after screenshots with the actual top pin/business
stack, composer and keyboard, reactions, media/voice, real download/cancel/
completion, and network interactions are **not verified**. These remain explicit
device acceptance work; no experimental changes to production lifecycle or
private user data were made for a screenshot.

### Separate opt-in real test DC acceptance (not ordinary offline CI)

Primary protocol documentation: https://core.telegram.org/api/auth#test-accounts
(reserved test-only `99966XYYYY` and exactly five repeated DC digits),
https://core.telegram.org/method/auth.signUp and
https://core.telegram.org/constructor/auth.authorizationSignUpRequired.
The official Android implementation's exact source test branch of
`ConnectionsManager::initDatacenters` lists 149.154.175.40,
149.154.167.40, and 149.154.175.117 at TCP 443, distinct from production:
https://github.com/TelegramMessenger/Telegram-Android/blob/master/TMessagesProj/jni/tgnet/ConnectionsManager.cpp.
The host runner checks these exact literals against the integrated audited
upstream-derived C++ source before allowing them. All IPv6 and loopback socket egress are denied; all DNS/DoH, forwarding,
other TCP/UDP ports, proxy/CDN fallbacks and production addresses are denied.

The separate manual workflow `.github/workflows/android-test-dc.yml` requires the exact reviewed source SHA and explicit `TEST-DC-ONLY` confirmation; it never runs on push/PR/release. Before it exists on default main, use already-established `android.yml` manual dispatch on the reviewed feature ref with `diagnostic_run=TEST-DC-ONLY:<full reviewed SHA>`; the same-commit reusable job checks the exact original token, event and caller. See android-build.md for the command and GitHub documentation. It exports an atomically published, independently verified run-bound checksum marker and sanitized file whitelist; raw build/run staging is never uploaded, interrupted sanitization falls back to bare unavailable. It builds and attests the exact API33/x86_64 test APKs and restored ABI 6 archive, then destroys the dedicated emulator before exporting a final sanitized outcome. The finalizer independently checks all eight statuses, exact build/live hashes, device ABI/API/page size and PNG checksums. Local invocation on a **new disposable rootable API33 x86_64 emulator only**, reviewed but not executed:

```sh
python3 scripts/run-test-network-chat.py --serial emulator-5554 \
  --app /path/to/debug.apk --test /path/to/androidTest.apk \
  --aapt "$ANDROID_HOME/build-tools/36.0.0/aapt" \
  --output build/test-chat-evidence --explicit-test-network-only
```

The runner refuses any preinstalled third-party app or Android system account, non-debug APKs, any ADB forward/reverse or emulator console redirection, system proxy/PAC, VPN/bridge/tunnel route, and guest/host destination NAT or transparent proxy. An ordinary rootable emulator and auditable host routing/firewall state are required; inaccessible state means unavailable, not permission to proceed. It installs a
default-deny OUTPUT and FORWARD chain for both IPv4 and IPv6 before installing
or launching any client, independently checks the rules immediately before
launch, and leaves them locked even on failure. The instrumentation independently
reads the guest root rules and checks native test backend before/after
explicit RPCs and UI operations. No app traffic can reach non-test external
addresses even if its background controllers attempt production calls.
It uses one randomized test number, accepts only the documented five-digit reserved SMS (not an app code), does not retry collisions, refuses signup
when interactive terms are returned, binds local UserConfig only after a
successful new-account signup with a matching returned phone and a nonzero
user ID, disables contact sync, and confines direct RPCs to InputPeerSelf.
An existing account authorization is logged out without ever binding its
identity or fetching its content; no server-side account/history deletion.

Required statuses are explicit instrumentation status messages, in exact order:
new account, actual composer+IME send acknowledgement, text reply
acknowledgement, own document upload acknowledgement (server document name and
size), reply to the document, server pin acknowledgement and actual top panel,
fresh-cache document bytes identical to synthetic upload, logout acknowledgement.
For the download probe both source and cache must be absent first; if upload
cache is still present or a separate download cannot be demonstrated, result is
unavailable/failed, **not** a claimed successful download. Two fixed screenshots
of the newly owned Saved Messages chat are pulled only when the entire test
passes, and retained only after cleanup succeeds. Native checks immediately before and after capture require active self ChatActivity, focused synthetic text plus visible IME or actual pinned synthetic file without IME, and the active app accessibility root. No auth flow screenshots, raw logcat/instrumentation output, phone, auth
codes or hashes are exported; only sanitized stage names and artifact digests.
Finally force-stop and clear only the newly installed disposable package; destroy
the emulator. Never restore production networking. Legacy standalone unguarded
probe is retired. Existing offline native acceptance is unchanged.

No live test DC contact, Android compile, instrumented execution, screenshot,
authenticated signed upgrade or cancellation test has occurred on this checkout.
Signed release migration requires its own separately reviewed, authorized
signed-device test harness: debug instrumentation cannot establish continuity
of a release-signed installed session. The existing signed upgrade test remains
unsigned-account, signed-APK in-place smoke only.


### Explicit live-only native ABI packaging

The reviewed test-DC workflow passes both the IDE native compilation selector
and `-PbananaLiveTestX86_64=true`. The latter explicitly limits the
`afat` app flavor to x86_64 using the app's existing NDK ABI filter DSL.
It permits exactly the three reviewed credential/debug/instrumentation
tasks, never a distributable app task; ordinary offline CI and universal
APK builds do not select it. No variant graph pruning or speculative
packaging exclusions are applied. Attestation still requires x86_64-only native
ZIP contents and the Telegram library (and rejects other ABIs in the test
APK). Fixed diagnostic codes distinguish ZIP open, duplicate, CRC/read,
native set and missing Telegram library failures without exposing entries.
The live build log remains private and is deleted; on failure the
workflow runs a bounded, fixed-code classifier for the final Gradle
diagnostic and task family. No raw errors, paths, credentials or log
entries are printed or uploaded. A classifier result (even unknown)
cannot turn a failed build into successful live evidence.
