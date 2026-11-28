# Flick

Spotlight-style universal search for Android. Swipe in diagonally from either bottom corner and the
search panel is on screen in about 20 ms, already showing your most-used apps. Type, tap or hit Enter
to launch, and Flick is gone.

Flick is tuned for one phone, the **OnePlus Nord 4 (Android 16, OxygenOS 16, 120 Hz)**. It needs
Android 16 (API 36) and an arm64 device.

<p>
  <img src="perf/shots/v1.2-dark-suggestions.png" width="240" alt="Flick in dark mode: suggested apps, the Ask AI card and the search field">
  <img src="perf/shots/v1.2-light-typing.png" width="240" alt="Flick in light mode while typing: matching apps above the Ask AI card">
  <img src="perf/shots/v1.2-dark-empty.png" width="240" alt="No apps match, so the top row offers to ask ChatGPT">
</p>

<sub>Rendered from the real panel code, with placeholder icons. On the phone you see your actual app icons.</sub>

## What's new in 1.2.0: Ask AI

- **Ask AI menu.** A separate card above the search field holds **ChatGPT, Claude, Gemini and Muse**.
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

## 1.1.0: snappy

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

## Install

1. Download `flick-1.2.0.apk` from [Releases](../../releases/latest) and install it. You may need to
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

v1.1 and v1.2 haven't been re-measured on the phone yet.

## Build from source

You need JDK 21 and the Android SDK (compileSdk 37). On Windows:

```powershell
.\gradlew.bat :app:testDebugUnitTest   # unit tests
.\gradlew.bat :app:assembleRelease     # app\build\outputs\apk\release\app-release.apk
```

Screenshots without a phone: `.\gradlew.bat :app:testDebugUnitTest --tests dev.flick.PanelShotTest -Pflick.shots=1`
renders the real panel and Settings screen (Robolectric) into `perf/shots/`.

The release build is signed with the debug key so that `adb install` works for sideloading. With the
phone connected, `scripts\dev-install.ps1` builds, installs, makes Flick the assistant again and
compiles it. `CLAUDE.md` lists the measurement scripts, and `SPEC.md` is the full product spec.

## How it works

Flick is a `VoiceInteractionService`, the same slot that Google Assistant uses. While Flick is the
default assistant, Android keeps its process running, so the app index and icons are already in memory
before you swipe. The panel is a Compose view built once and reused on every open. There is no voice
input and no hotword.
