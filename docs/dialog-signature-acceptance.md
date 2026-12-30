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
the final two use a narrow 300dp dialog and large chat typography, with mirrored
RTL layout in the final palette. This is not a screenshot of a complete chat
screen and does not claim localized RTL voice or system-wide XL type.

Strict CI now requires 111 distinct native cases per API (formerly 107; three
new design regressions plus this fixture) and 351 named screenshots per API
(formerly 347), with separate existing voice and JVM/Rust/signed upgrade gates.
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
