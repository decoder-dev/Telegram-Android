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
