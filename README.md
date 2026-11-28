# Flick

Spotlight-style universal search for Android. Swipe in diagonally from either bottom corner and the
search panel is on screen in about 20 ms, already showing your most-used apps. Type, tap or hit Enter
to launch, and Flick is gone.

Flick is tuned for one phone, the **OnePlus Nord 4 (Android 16, OxygenOS 16, 120 Hz)**. It needs
Android 16 (API 36) and an arm64 device.

## What's new in 1.1.0: snappy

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

1. Download `flick-1.1.0.apk` from [Releases](../../releases/latest) and install it. You may need to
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
| Enter or tap the highlighted row | Launch the top hit |
| Back, touch outside, or swipe the panel down | Close |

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

With only Apps on, Flick holds no runtime permissions, makes no network calls and collects nothing.

## Performance (v1.0 on the Nord 4, release build)

| | |
|---|---|
| Open, gesture → first frame (warm, p50 / p95) | 19.5–23.7 / 26.9 ms |
| Open with the process cold (p50 / p95) | 75 / 89 ms |
| Idle memory (PSS) | 31.5 MB |
| APK | 1.9 MB |

v1.1 hasn't been re-measured on the phone yet.

## Build from source

You need JDK 21 and the Android SDK (compileSdk 37). On Windows:

```powershell
.\gradlew.bat :app:testDebugUnitTest   # unit tests
.\gradlew.bat :app:assembleRelease     # app\build\outputs\apk\release\app-release.apk
```

The release build is signed with the debug key so that `adb install` works for sideloading. With the
phone connected, `scripts\dev-install.ps1` builds, installs, makes Flick the assistant again and
compiles it. `CLAUDE.md` lists the measurement scripts, and `SPEC.md` is the full product spec.

## How it works

Flick is a `VoiceInteractionService`, the same slot that Google Assistant uses. While Flick is the
default assistant, Android keeps its process running, so the app index and icons are already in memory
before you swipe. The panel is a Compose view built once and reused on every open. There is no voice
input and no hotword.
