# Flick: product spec

## One line
A Spotlight-style universal search for Android. Swipe diagonally in from either bottom corner, and a search
panel is on screen within 50 ms showing your apps. Type, launch, and it's gone.

## Target device (personal build: one phone first)
OnePlus Nord 4 (CPH2661, device OP5E93L1, CPH2661IN). Confirmed over adb on 2026-11-26:
- SoC / RAM: Snapdragon 7+ Gen 3 (SM7675) / 8 GB (MemTotal 7,494,456 kB)
- Android 16 (API 36), OxygenOS 16.0.5 (build CPH2661_16.0.5.1302(EX01))
- Display: 1240×2772 physical, running at an override of 1080×2414 @ 480 dpi. 120 Hz AMOLED (modes 120/90/60),
  so **one frame = 8.3 ms**. T_key ≤ 8.3 ms. The open and close animations must hold 120 Hz (check the
  active rate in `dumpsys SurfaceFlinger` while Flick is open).
- Navigation: gesture navigation is on (`navigation_mode=2`).
- Current assistant role holder before Flick: `com.devrinth.launchpad` (LaunchPad).
- Corner swipe: OxygenOS has a "Digital assistant" corner-swipe toggle under System navigation → Gestures.
  Phase 1 verifies that it opens the default assistant role holder (Flick) and not Google specifically.
- The phone is debloated (see `next update working/`); `com.oplus.battery` is removed, which may change
  background-kill behaviour. Phase 1 measures survival on this exact setup.

OnePlus-specific risks:
- OxygenOS kills background processes aggressively, and firmware updates can reset battery settings.
  An instant open requires Flick's process to survive idle time, so Phase 1 measures survival.
- The OEM may lower the refresh rate for third-party windows. If it drops below 120 Hz, request it with
  `preferredDisplayModeId` or the frame-rate API.

Rules that follow from this:
- minSdk = this phone's API level. Use the newest APIs it supports; write no fallback code for older Android versions or other OEMs.
- Sideload only, with no Play Store constraints. All-files access is allowed for the Files plugin if the user opts in.
- Every budget is measured on this phone. Generate the baseline profile on this phone.
- Tune for this phone's OEM quirks (battery optimization, background kills, blur support), and record them in HANDOFF.md.

## How it's invoked
- Flick holds the system Assistant role (`android.app.role.ASSISTANT`). It implements
  `VoiceInteractionService` + `VoiceInteractionSessionService` + `VoiceInteractionSession` with
  `supportsAssist="true"`. There's no voice and no hotword. Include a stub `RecognitionService` only if
  the device won't let Flick qualify for the role without one (verify this on device).
- Gesture: Android gesture navigation → "Swipe to invoke assistant". OEM support varies; Samsung removed
  it in One UI 7. Phase 5 adds fallbacks: a Quick Settings tile and a launcher shortcut, both of which
  call `showSession` on the running service.
- Rejected alternative: an `ACTION_ASSIST` Activity. It's simpler, but an activity launch with window
  transitions is slower and it isn't kept warm. Use it only if VoiceInteractionService proves impossible.

## Core UX
1. **Open.** The panel appears already populated: the search field is focused, the keyboard is rising, and
   8 suggested apps (2 × 4, ranked by frecency) are visible on the first frame. Animations never delay content.
2. **Type.** Results update on every keystroke. The Apps section comes first. Other enabled plugins appear
   as sections beneath it and fill in asynchronously, without shifting rows the user may be about to tap.
3. **Act.** Enter or tapping the top hit launches it. The panel is hidden in the same frame, so it's never
   visible on top of the launched app's start animation.
4. **Dismiss.** Back gesture, tapping outside, swiping the panel down, or launching anything. The query clears.

### Layout intent (Phase 3 can refine this, but not drop it)
- The user just swiped from a bottom corner, so their thumb is low. The search field sits just above the
  keyboard, and results stack upward from it so the best match is closest to the thumb.
- The panel and the IME move together as one motion (WindowInsetsAnimation).
- Inspired by iOS Spotlight without copying it: no Apple fonts, icons, glyphs, or assets.

## Plugins
A tiny interface: `id`, `title`, `defaultEnabled`, `requiredPermissions`, `search(query, limit)`.
The Apps plugin is synchronous on the main thread (it's in memory and finishes in under 1 ms). Every other
plugin runs off the main thread with a deadline (start at 150 ms). If a plugin crashes or times out, only
its own section is affected.

| Plugin | Default | Source | Permission | Notes |
|---|---|---|---|---|
| Apps | **ON** | LauncherApps + `<queries>` MAIN/LAUNCHER | none | in-memory index; LauncherApps.Callback keeps it fresh; work profile included |
| Web search | off | browser with the query (ACTION_WEB_SEARCH or a configured engine URL) | none | no network calls, no suggestions in v1 |
| Contacts | off | ContactsContract filter URI | READ_CONTACTS | row actions: call, message, open |
| Settings | off | curated table of `Settings.ACTION_*` + keywords | none | about 60 entries; keep only intents that resolve on the device |
| Play Store | off | `market://search?q=` with an https fallback | none | one row: "Search Play Store for “q”" |
| Files | off | MediaStore | READ_MEDIA_* (13+) | non-media documents need all-files access, which is opt-in and must be explained to the user first |

Permissions are requested only when the user turns a plugin on in Settings, with a one-line rationale.
If the user denies a permission, the plugin stays off. It never crashes.

Ranking for Apps: case- and diacritic-insensitive. Order is prefix > word-start > initials
("gm" → Google Maps) > subsequence, then a frecency boost with decay, then alphabetical.

## Performance (hard requirements, measured on a physical device with a release build and baseline profile)
- **T0** = `VoiceInteractionSession.onShow` (or `onPrepareToShowSession` on API 34+). The time from the
  gesture to T0 is controlled by the system. Log it, but it isn't part of the budget.
- **T_show** = T0 → the first drawn frame with the field and suggestion icons visible. **p95 ≤ 50 ms warm.**
  Report the cold-process time separately and keep it as low as possible.
- **T_key** = keystroke → results frame. **≤ 1 frame (8.3 ms at 120 Hz)** with 300+ apps.
- **T_close** = launch tap → panel hidden, in the same frame.
- **Idle memory**: PSS of every Flick process after 60 s idle. The initial budget is **≤ 40 MB total**.
  Phase 1 sets the real baseline. Ask the user before raising the budget.
- **Jank**: no dropped frames in the open, close, or typing traces on a 120 Hz device.
- Every new dependency must be justified in HANDOFF.md, along with its APK-size impact.

Known tension: "always warm" fights "low RAM". The system keeps the selected VoiceInteractionService
running, and Android's docs recommend that the session UI run in a separate process. A separate process
saves RAM but may start cold. Phase 1 measures both options and the user decides.

## Design direction
- Premium, calm, and fast-feeling. App icons are the hero. Use depth through a frosted or translucent panel
  where blur is available, and a solid tinted panel where it isn't.
- Light and dark modes. Material You dynamic color may be used as an accent; the brand palette is the base.
- Motion: the panel rises about 16 dp while fading and scaling from 0.97 to 1 on a critically damped spring
  (no visible overshoot), 0.24 s perceptual duration (v1.1 "snappy"; was 24 dp / 0.96 / 0.4 s). Content is present on frame 1. Close is immediate. Respect the system
  "Remove animations" setting.
- Text contrast meets WCAG AA. Touch targets are ≥ 48 dp. Long app names truncate cleanly.
- The user isn't a designer, so Claude proposes 3 directions as rendered images and the user picks one (Phase 3).

## Out of scope (v1)
Voice, hotword, AI answers, network suggestions, calendar, notes, a home-screen launcher, widgets,
accounts or sync, analytics, telemetry.

## Acceptance (end to end; every item needs evidence in HANDOFF.md)
1. Flick appears in, and can be selected as, the default digital assistant. The corner swipe opens it on a
   gesture-navigation device.
2. Warm T_show p95 ≤ 50 ms, measured over 20 runs, with the numbers recorded.
3. Typing "ma" on a device with 100+ apps ranks the expected apps; the unit tests cover a 40-name fixture.
4. Launching an app hides Flick in the same frame. Back, outside tap, and swipe-down all dismiss it.
5. With only Apps enabled, Flick holds no permissions beyond the defaults.
6. Each plugin can be toggled, requests its permission only when turned on, and survives a denial.
7. Idle PSS is within budget, and no session, window, or context is leaked after 50 open/close cycles.
8. Light and dark screenshots of all four states (suggestions, typing, multi-section results, empty
   results) are reviewed and approved by the user.
