# Flick

Spotlight-style universal search for Android. Swipe in diagonally from either bottom corner and the
search panel is on screen in about 20 ms, already showing your most-used apps. Type, tap or hit Enter
to launch, and Flick is gone.

Flick is tuned for one phone, the **OnePlus Nord 4 (Android 16, OxygenOS 16, 120 Hz)**. It needs
Android 16 (API 36) and an arm64 device.

<p>
  <img src="perf/shots/vnext-light-blank.png" width="240" alt="Flick when it opens: suggested apps and the search field, no Ask AI card">
  <img src="perf/shots/vnext-dark-typing-ai.png" width="240" alt="Flick in dark mode while typing: matching apps, then the Ask AI card above the field">
  <img src="perf/shots/vnext-dark-no-match.png" width="240" alt="No apps match, so the top row offers to ask ChatGPT">
</p>

<sub>Rendered from the real panel code, with placeholder icons. On the phone you see your actual app icons.</sub>

## Install

1. Download the latest `flick-<version>.apk` (currently `flick-1.3.1.apk`) from [Releases](../../releases/latest) and install it. You may need to
   allow installs from your browser or file manager. If an older Flick is installed, the update keeps
   your settings and launch history.
2. Open **Flick** from the app drawer and tap **Default digital assistant**. That opens the system's
   default assistant screen. Pick **Flick**.
3. Turn on the corner gesture. On OxygenOS this is under **System navigation → Gestures**: use gesture
   navigation and turn on the digital-assistant corner swipe.
4. Swipe in from a bottom corner. Flick opens with the keyboard up.

If your phone has no corner gesture, use the **Flick Quick Settings tile** or **long-press the Flick
icon → Search**. Both open the same panel.

## Using it

| Do this | To |
|---|---|
| Type | Find apps (matches prefixes, word starts and initials, so "gm" finds Google Maps, plus loose matches) |
| Enter or tap the highlighted row | Launch the top hit, copy a calculator answer, or ask AI when nothing matches |
| Tap an AI app in the Ask AI card | Send it what you typed (or open it) |
| Long-press an AI app | Copy what you typed and open the app |
| Long-press an app | Open its App info |
| Tap an app | Open it, animating out of its icon |
| Back, touch outside, or swipe the panel down | Close |

### How Ask AI hands over your text

None of these apps publishes a "start a chat with this prompt" link. Flick uses Android's standard text
share (the same thing the share sheet does), aimed straight at the app. If an app doesn't accept shared
text, Flick copies your text and opens the app instead. Long-press always does copy and open. Muse is
Meta's Muse app (`com.facebook.aura`).

Apps you launch often rank higher, and the score fades with a 7-day half-life. Work-profile apps are
included.

### Optional sources (all off by default)

Turn them on in the Flick app. Each one asks for its permission only when you switch it on, and stays
off if you say no.

| Source | Permission |
|---|---|
| Contacts (call, message, open) | Contacts |
| Settings shortcuts | none |
| Files (photos, videos, music) | Photos and videos, Music |
| Web search (opens your browser) | none |
| Play Store search | none |

Ask AI and the calculator are on by default and can be switched off under **Extras**. Neither needs a
permission. With only Apps on, Flick holds no runtime permissions, makes no network calls and collects
nothing.

## Performance (v1.0 on the Nord 4, release build)

| | |
|---|---|
| Open, gesture → first frame (warm, p50 / p95) | 19.5–23.7 / 26.9 ms |
| Open with the process cold (p50 / p95) | 75 / 89 ms |
| Idle memory (PSS) | 31.5 MB |
| APK | 1.9 MB |

1.1 and later haven't been re-measured on the phone yet.

## Build from source

You need JDK 21 and the Android SDK (compileSdk 37). On Windows:

```powershell
.\gradlew.bat :app:testDebugUnitTest   # unit tests
.\gradlew.bat :app:assembleRelease     # app\build\outputs\apk\release\app-release.apk
```

Screenshots without a phone: `.\gradlew.bat :app:testDebugUnitTest --tests dev.flick.PanelTest -Pflick.shots=1`
renders the real panel and Settings screen (Robolectric) into `perf/shots/`. Each screenshot is saved only
after the test checks what's on screen. The same test class runs the panel behaviour checks on every test run.

If the corner swipe ever does nothing, run `scripts\capture-assistant-state.ps1 -Label before` before
opening Flick or reinstalling. Reinstalling reassigns the assistant role and erases the evidence.

The release build is signed with the debug key so that `adb install` works for sideloading. With the
phone connected, `scripts\dev-install.ps1` builds, installs, makes Flick the assistant again and
compiles it. `CLAUDE.md` lists the measurement scripts, and `SPEC.md` is the full product spec.

## How it works

Flick is a `VoiceInteractionService`, the same slot that Google Assistant uses. While Flick is the
default assistant, Android keeps its process running, so the app index and icons are already in memory
before you swipe. The panel is a Compose view built once and reused on every open. There is no voice
input and no hotword.

## Changelog

### 1.3.1: fix for "Loading your apps…"

1.3.0 could open with an empty panel that said "Loading your apps…" and found nothing when you typed.
Flick only loaded your apps when Android started its assistant service, but Android can show the panel
without starting that service (for example right after an update). Now the panel loads your apps itself.
Settings has a new **Status** card showing whether the service is running, how many apps are loaded, and
the last error.

### 1.3.0: reliability (not yet tested on the phone)

- **A clean panel on every swipe.** The Ask AI card stays hidden until you type something, then appears
  above the search field. Clearing the field, or reopening Flick, hides it again and gives the space back.
- **What you see is what Go does.** The highlighted row is always the action Go takes, for the text
  currently in the field. A slow search source can no longer make Go open a search for what you typed
  a moment ago. If you press Go while a source is still answering (at most 0.15 s), Flick waits for it.
- **Apps open from their icon.** Tapping an app (or pressing Go on one) uses Android's own launch
  animation, growing the app out of the icon you touched. Switch it off in Settings under Extras.
- **Sturdier after idle.**
  - A damaged cache file or a temporary Android error no longer stops Flick from loading your apps.
    Flick keeps what it already has and retries.
  - The Quick Settings tile and launcher shortcut now wait a moment while Android restarts Flick's
    service, instead of sending you to Settings.
- **Diagnostics for the "swipe does nothing" problem.**
  - `adb shell dumpsys activity service dev.flick/.FlickInteractionService` shows each step of the
    last few opens and how Flick's process last started and ended. It never includes what you typed.
  - `scripts\capture-assistant-state.ps1` saves a read-only snapshot of the phone's assistant state.

### 1.2.0: Ask AI

- **Ask AI menu.** A separate card above the search field (shown once you type) holds **ChatGPT, Claude, Gemini and Muse**.
  Tap one and Flick hands it what you typed, or just opens the app if the field is empty. Long-press
  copies your text and opens the app, so you can paste it. Only apps you have installed appear.
- **Go asks AI when nothing matches.** If no app matches, the top row turns into "Ask ChatGPT" with
  your question, and Go sends it. Pick which AI is first in Settings.
- **Calculator.** Type `12*7`, `(3+4)^2/7` or `15% * 80`. Tap the answer, or press Go, to copy it.
- **Long-press any app** to open its App info.
- **Smoother typing.**
  - Every app name is pre-shaped off the main thread, so new result rows lay out from a warm text cache.
  - Result rows highlight the instant you touch them. Compose's 100 ms press delay is gone whenever the
    list fits without scrolling.
  - All of Flick's code is compiled ahead of time at install.

### 1.1.0: snappy

- **Faster entrance.** The panel springs in over 0.24 s instead of 0.4 s and settles in ~0.35 s. It
  never overshoots or bounces, and every frame moves under 4 px at 120 Hz.
- **One back closes Flick.** Before, the first back only dismissed the keyboard.
- **Instant dismiss.** Touching outside the panel closes Flick as soon as your finger lands. A shorter
  pull or a lighter flick down also closes it.
- **Instant touch feedback.** Rows highlight in the frame your finger lands, with no ripple or fade.
- **120 Hz.** Flick's window asks for the display's fastest refresh rate.
- **No icon pop-in.** Every app icon is decoded before you open Flick, so results never show a blank
  square while you type.
- **Less work per keystroke.** Only the result rows update as you type, not the whole card.
