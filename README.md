<p align="center">
  <a href="https://github.com/yoshik08/flick/releases/latest"><img src="docs/readme/hero.svg" width="100%" alt="Flick: swipe, type, gone. A thumb swipes in from the corner, the search panel springs up, ma finds six apps, and a tap opens Maps out of its icon"></a>
</p>

<h1 align="center">Flick</h1>

<p align="center">
  <a href="https://github.com/yoshik08/flick/releases/latest"><img alt="Latest version" src="https://img.shields.io/github/v/release/yoshik08/flick?label=version&style=for-the-badge&color=f5f5f7&labelColor=1c1c1e"></a>
  <img alt="Android 16, arm64" src="https://img.shields.io/badge/Android-16%20%C2%B7%20arm64-f5f5f7?style=for-the-badge&labelColor=1c1c1e">
  <img alt="Free" src="https://img.shields.io/badge/price-free-f5f5f7?style=for-the-badge&labelColor=1c1c1e">
  <img alt="No permissions by default" src="https://img.shields.io/badge/permissions-none%20by%20default-f5f5f7?style=for-the-badge&labelColor=1c1c1e">
</p>

<p align="center">
  <a href="https://github.com/yoshik08/flick/releases/latest"><b>Download for Android</b></a>
  &nbsp;·&nbsp;
  <a href="#get-started">Get started</a>
  &nbsp;·&nbsp;
  <a href="#features">Features</a>
  &nbsp;·&nbsp;
  <a href="#faq">FAQ</a>
  &nbsp;·&nbsp;
  <a href="#build-from-source">Build from source</a>
</p>

**Flick is Spotlight-style universal search for Android.** Swipe in diagonally from either bottom corner and the search panel is on screen in about 20 ms, already showing your most-used apps. Type, tap or hit Enter to launch, and Flick is gone.

It takes the phone's default digital assistant slot, so the corner swipe opens Flick wherever you are. There is no voice input and no hotword: just a search field.

<p align="center">
  <img src="docs/readme/answers.svg" width="100%" alt="One field: ma finds apps, 12*7 answers 84, how tall is everest offers to ask ChatGPT">
</p>

<sub>The panels are rendered from the real panel code with placeholder icons. On the phone you see your actual app icons.</sub>

<table>
  <tr><td><b>Platform</b></td><td>Android 16 (API 36) on arm64. Built and tuned for one phone, the OnePlus Nord 4 (OxygenOS 16, 120 Hz)</td></tr>
  <tr><td><b>Price</b></td><td>Free. No ads, no account</td></tr>
  <tr><td><b>Permissions</b></td><td>None with only Apps on. Optional sources ask for theirs only when you switch them on</td></tr>
  <tr><td><b>Speed</b></td><td>Gesture to first frame in 19.5–23.7 ms (p50, warm), measured on the Nord 4 with v1.0</td></tr>
  <tr><td><b>Latest</b></td><td><a href="https://github.com/yoshik08/flick/releases/latest">1.3.2</a>, see <a href="#whats-new-in-13">what's new</a></td></tr>
</table>

## What's new in 1.3

- **Faster all round (1.3.2).** The panel settles in about 0.18 s instead of 0.35 s, and apps open with a short 0.12 s animation instead of Android's longer one. When the phone has closed Flick in the background, it comes back sooner: it no longer reloads every app's name, and it gets your apps and their icons ready first. Results also stay below the status bar.
- **The panel goes away when you tap something (1.3.2).** Flick waited for Android to hide it while it was busy starting the app, so the panel could stay on screen. It now hides itself first. Also fixed: a quick second tap no longer opens a second app, "whats app" and "you tube" find WhatsApp and YouTube, typing after scrolling shows the best match again, `1,5*2` no longer answers 30, and app icons stay loaded after you close Settings.
- **Fixed "Loading your apps…" (1.3.1).** 1.3.0 could open with an empty panel that found nothing when you typed. Flick only loaded your apps when Android started its assistant service, but Android can show the panel without starting that service (for example right after an update). Now the panel loads your apps itself. Settings has a new **Status** card: whether the service is running, how many apps are loaded, and the last error.
- **A clean panel on every swipe.** The Ask AI card stays hidden until you type, then appears above the search field. Clearing the field or reopening Flick hides it again.
- **What you see is what Go does.** The highlighted row is always the action Go takes for the text in the field. A slow search source can no longer make Go open a search for what you typed a moment ago. If you press Go while a source is still answering (at most 0.15 s), Flick waits for it.
- **Apps can open from their icon,** with Android's own launch animation growing the app out of the icon you touched. It takes longer, so since 1.3.2 it is off by default; switch it on in Settings under Extras.
- **Sturdier after idle.** A damaged cache file or a temporary Android error no longer stops Flick from loading your apps, and the Quick Settings tile and launcher shortcut wait a moment while Android restarts Flick's service.

1.3.0 was released without being tested on the phone. Older versions are listed under [Earlier versions](#earlier-versions).

## Features

### Search that knows what you mean

Type and Flick matches prefixes, word starts and initials, so "gm" finds Google Maps, plus loose matches after those. Apps you launch often rank higher, and that score fades with a 7-day half-life. Work-profile apps are included. Enter or a tap on the highlighted row launches the top hit.

### Ask AI

Once you type, a card above the search field holds **ChatGPT, Claude, Gemini and Muse** (only the ones you have installed). Tap one and Flick hands it what you typed, or just opens the app if the field is empty. Long-press copies your text and opens the app, so you can paste it. If no app matches, the top row turns into "Ask ChatGPT" with your question, and Go sends it. Pick which AI comes first in Settings.

### Calculator

Type `12*7`, `(3+4)^2/7` or `15% * 80`. Tap the answer, or press Go, to copy it.

### Fast in the hand

- The panel springs in over 0.24 s and settles in about 0.35 s. It never overshoots, and every frame moves under 4 px at 120 Hz.
- Rows highlight in the frame your finger lands, with no ripple or fade.
- Every app icon is decoded before you open Flick, and every app name is pre-shaped off the main thread, so results never pop in while you type.
- One back closes Flick. Touching outside closes it as soon as your finger lands.

### Optional sources (all off by default)

| Source | Permission |
| --- | --- |
| Contacts (call, message, open) | Contacts |
| Settings shortcuts | none |
| Files (photos, videos, music) | Photos and videos, Music |
| Web search (opens your browser) | none |
| Play Store search | none |

Turn them on in the Flick app. Each one asks for its permission only when you switch it on, and stays off if you say no. Ask AI and the calculator are on by default and can be switched off under **Extras**.

## Get started

1. **Download** `flick-1.3.2.apk` from the [latest release](https://github.com/yoshik08/flick/releases/latest) and install it. You may need to allow installs from your browser or file manager. Updating over an older Flick keeps your settings and launch history.
2. **Make Flick the assistant.** Open **Flick** from the app drawer and tap **Default digital assistant**. That opens the system's default assistant screen: pick **Flick**.
3. **Turn on the corner gesture.** On OxygenOS this is under **System navigation → Gestures**: use gesture navigation and turn on the digital-assistant corner swipe.
4. **Swipe in from a bottom corner.** Flick opens with the keyboard up.

No corner gesture on your phone? Use the **Flick Quick Settings tile** or **long-press the Flick icon → Search**. Both open the same panel.

### Using it

| Do this | To |
| --- | --- |
| Type | Find apps |
| Enter or tap the highlighted row | Launch the top hit, copy a calculator answer, or ask AI when nothing matches |
| Tap an app | Open it, animating out of its icon |
| Long-press an app | Open its App info |
| Tap an AI app in the Ask AI card | Send it what you typed (or open it) |
| Long-press an AI app | Copy what you typed and open the app |
| Back, touch outside, or swipe the panel down | Close |

## FAQ

<details>
<summary><b>Will Flick work on my phone?</b></summary>

Flick needs Android 16 (API 36) and an arm64 device. It is built and tuned for the OnePlus Nord 4. Other phones that meet those requirements may work, but Flick isn't tuned for them.

</details>

<details>
<summary><b>Does it replace Google Assistant?</b></summary>

It takes the same default digital assistant slot, so the assistant gesture opens Flick instead. Flick has no voice input and no hotword. Pick another assistant in the same system screen to switch back.

</details>

<details>
<summary><b>My phone has no corner swipe. Can I still use it?</b></summary>

Yes. Add the Flick Quick Settings tile, or long-press the Flick icon and tap **Search**.

</details>

<details>
<summary><b>How does Ask AI hand over my text?</b></summary>

None of these apps publishes a "start a chat with this prompt" link, so Flick uses Android's standard text share (what the share sheet does), aimed straight at the app. If an app doesn't accept shared text, Flick copies your text and opens the app instead. Muse is Meta's Muse app (`com.facebook.aura`).

</details>

<details>
<summary><b>Does Flick go online or collect anything?</b></summary>

With only Apps on, Flick holds no runtime permissions, makes no network calls and collects nothing. Web and Play Store search open your browser or the Play Store. Ask AI hands your text to the app you tap.

</details>

<details>
<summary><b>The swipe does nothing. What should I do?</b></summary>

Before reinstalling or even opening Flick, run `scripts\capture-assistant-state.ps1 -Label before` with the phone connected: reinstalling reassigns the assistant role and erases the evidence. Then check Flick's **Status** card in Settings. `adb shell dumpsys activity service dev.flick/.FlickInteractionService` shows each step of the last few opens (never what you typed).

</details>

## Performance

<p align="center">
  <img src="docs/readme/speed.svg" width="100%" alt="From the swipe to the first frame: 19.5 to 23.7 ms when Flick is already running, 95% under 26.9 ms. 75 ms when it is started from nothing, 95% under 89 ms">
</p>

Measured with v1.0 on the Nord 4, release build:

| | |
| --- | --- |
| Open, gesture → first frame (warm, p50 / p95) | 19.5–23.7 / 26.9 ms |
| Open with the process cold (p50 / p95) | 75 / 89 ms |
| Idle memory (PSS) | 31.5 MB |
| APK | 1.9 MB |

1.1 and later haven't been re-measured on the phone yet.

## How it works

Flick is a `VoiceInteractionService`, the slot Google Assistant uses. While Flick is the default assistant, Android keeps its process running, so the app index and icons are already in memory before you swipe. The panel is a Compose view built once and reused on every open.

## Documentation

- **[SPEC.md](SPEC.md)**: the full product spec, including the performance budgets.
- **[HANDOFF.md](HANDOFF.md)**: current status, decisions and the latest measurements.
- **[CLAUDE.md](CLAUDE.md)**: architecture notes and every measurement script.

## Build from source

Needs JDK 21 and the Android SDK (compileSdk 37). On Windows:

```powershell
.\gradlew.bat :app:testDebugUnitTest   # unit tests
.\gradlew.bat :app:assembleRelease     # app\build\outputs\apk\release\app-release.apk
```

On GitHub, the **Build APK** workflow (`.github/workflows/build-apk.yml`) tests and builds every push to `master`; the APK is under the run's Artifacts. To let those APKs install over a released Flick, add the repository secret `FLICK_KEYSTORE_B64` with your PC's debug keystore. In PowerShell this copies it to the clipboard: `[Convert]::ToBase64String([IO.File]::ReadAllBytes("$HOME\.android\debug.keystore")) | Set-Clipboard`. Without the secret the APK's name ends in `-other-key`, and Android asks you to uninstall Flick first.

Screenshots without a phone: `.\gradlew.bat :app:testDebugUnitTest --tests dev.flick.PanelTest -Pflick.shots=1` renders the real panel and Settings screen (Robolectric) into `perf/shots/`. Each screenshot is saved only after the test checks what's on screen.

The release build is signed with the debug key so that `adb install` works for sideloading. With the phone connected, `scripts\dev-install.ps1` builds, installs, makes Flick the assistant again and compiles it.

## Earlier versions

### 1.2.0: Ask AI

- **Ask AI menu** with ChatGPT, Claude, Gemini and Muse, and **Go asks AI** when nothing matches.
- **Calculator** inline in the results.
- **Long-press any app** to open its App info.
- **Smoother typing:** app names pre-shaped off the main thread, no 100 ms press delay when the list fits, all code compiled ahead of time at install.

### 1.1.0: snappy

- **Faster entrance:** 0.24 s instead of 0.4 s, settling in about 0.35 s with no bounce.
- **One back closes Flick,** and touching outside closes it as soon as your finger lands.
- **Instant touch feedback,** **120 Hz** window, **no icon pop-in**, and less work per keystroke.
