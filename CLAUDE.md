# Flick

Spotlight-style universal search for Android. The user opens it with the system assistant gesture
(a diagonal swipe in from either bottom corner) because Flick is the device's default digital assistant.
It opens instantly, finds things, launches them, and disappears.

- Full product spec: `SPEC.md`. Read it before planning any phase.
- Phase prompts: `PROMPTS.md` (the user pastes these; you don't need to read the file).
- Current status, decisions, and perf numbers:

@HANDOFF.md

## Non-negotiables

1. IMPORTANT: speed is the product. Budgets are in SPEC.md §Performance. Back every perf claim with a
   number from a trace, a log, or a benchmark run on a physical device using a release build. Write the
   numbers into HANDOFF.md. "Should be fast" is not evidence.
2. Hot path = service start → session show → typing → launch/close. Nothing on the hot path does disk or
   network IO, reflection, DI-graph construction, or provider queries for disabled plugins. The app
   index is already in memory before the gesture happens.
3. Minimal dependencies. Allowed: Kotlin stdlib, coroutines, androidx core/lifecycle, Compose (BOM),
   profileinstaller, benchmark/baselineprofile, test libs. Not allowed without asking: Hilt/Dagger/Koin,
   Room, Retrofit/OkHttp, Coil/Glide, Accompanist, navigation libraries in the session UI.
4. Only the Apps plugin is on by default. A disabled plugin loads no classes, opens no providers, and
   requests no permissions.
5. Only the plugin interface is abstract. No speculative layers, managers, or modules.
6. Flick targets ONE phone (SPEC §Target device). Optimize for that phone only. Write no compatibility
   code for other API levels or OEMs.

## Architecture (Phase 1 finalizes this section, so keep it current)

- `FlickInteractionService` : VoiceInteractionService. The system keeps it bound (process at oom_adj 100,
  "visible") while Flick is the assistant. `onReady` disables assist structure/screenshot collection and
  starts `SearchIndex`; `onPrepareToShowSession` = T0; `onTrimMemory` trims icons; `open()` = fallback entry.
- `FlickSessionService` + `FlickSession` : VoiceInteractionSession, SAME process as the service (Phase 1:
  separate = equal warm, 3x slower cold, +6 MB, idles at oom_adj 900). The system keeps the session and
  window across hide/show, so the view tree is built once and REUSED; hide resets state, show draws.
  Every dismiss goes through `FlickSession.close()` (idempotent per show) → `hide()`, which takes the window down
  locally (`setUiEnabled(false)`) before asking the system; launches run on a `flick-launch` thread. One back closes Flick: a keyboard
  hide AFTER the keyboard finished opening this show = back (`SearchPanel.imeUp`); outside touch closes on DOWN.
- `SearchIndex` (Io thread): on-disk snapshot → LauncherApps refresh → LauncherApps.Callback. `Matcher`
  ranks (prefix > word-start > initials > subsequence, then `Frecency`, then alphabetical). `IconCache`:
  HARDWARE bitmaps (DMA-BUF, not in PSS), LRU 60 + PNG disk cache, 48 most-used preloaded off the hot path.
- Extras (not plugins, no permissions, Settings → Extras, both default ON at the user's request): `AskAi`
  (ChatGPT/Claude/Gemini/Muse card above the field; share target resolved on Io at index publish, icons
  preloaded before targets publish; tap = ACTION_SEND text, fallback/long-press = clipboard + open) and
  `Calc` (inline calculator, early-exit char scan per keystroke). `Features` holds the switches + AI order.
  `TextWarmup` pre-shapes all labels on Io (Minikin word cache) after each publish.
- Reliability (vNext): `FlickInteractionService.instance` is only ever the live ready object (compare-and-clear
  on shutdown/destroy); `open()` returns REQUESTED / NOT_READY / NOT_CONFIGURED and reports "not_displayed"
  if no onShow follows in 1.5 s. `OpenFlickActivity` (translucent, touch-through) waits ≤ 2.5 s for a rebind.
  `Diag` records per-invocation stages (prepare → session → show → first_frame → hidden) + process start/exit
  history; dumped via the service's dump(). `SearchIndex` start is idempotent, retried with backoff, callback
  registered once before the first query; `IndexFiles` parses record-by-record and writes via AtomicFile.
- One action model (vNext): `Primary.choose` (calc > app > optional > AI; Pending while this query's plugins
  run) drives both the highlighted row and Go. Plugin results are tagged with query + show token and drawn only
  for the current text; non-app rows re-check their query on tap. PluginRunner: one search per plugin lane,
  latest query queued, stale ones cancelled via CancellationSignal (Contacts/Files pass it to the resolver).
- Ask AI card: one derived Boolean (`showAskAi`: non-blank text && targets) for both the reserved height and the
  card. `AskAi.requestRefresh` runs after the core publish, skips while off, generation-guarded; order applied
  on read (`AskAi.current()`).
- Icon-origin launch: `IconAnchors` (Modifier.Node registered on attach; coordinates read only on tap) →
  `LaunchAnim.build` (ActivityOptions scale-up or clip reveal, built before the hide) →
  `LauncherApps.startMainActivity(…, sourceBounds, options)`. `Features.launchAnim`
  quick (default since 1.3.2: `res/anim/launch_in`, 120 ms, also for links/AI) | scale | clip | off.
- `Plugin` is the only interface. `AppsPlugin` is sync on main; `PluginRegistry` instantiates optional
  plugins (`Plugins.kt`) only when on; `PluginRunner` runs them on threads, 150 ms deadline.
- UI: Compose (`SearchPanel`), tokens in `Design.kt` (Frost). The ComposeView covers only the panel + the
  keyboard gap; the dim is a plain View background, so typing never redraws the full screen.
- Open motion (`Choreo`, `Springs`): panel anchored on frame 1 where it rests (above the keyboard's final top,
  height remembered in `SearchIndex.imeHeightPx`); entrance = one critically damped spring (bounce 0, duration
  0.12 s since 1.3.2; settles in ~0.18 s) on layer properties + progressive window background blur. The keyboard uses
  the system animation; the UI thread must stay idle during it (InsetsController drives it from OUR thread).
- Entry points: assistant gesture; `OpenFlickActivity` trampoline for the launcher shortcut and the QS tile
  (`FlickTileService`); `SettingsActivity` = launcher icon; `DebugReceiver` (adb-only, DUMP permission).
- Modules: `:app`, `:benchmark` (OpenBenchmark, TypingBenchmark), `:baselineprofile`. Nothing else.

## Commands (Windows; PowerShell scripts in `scripts/`, all dot-source `scripts/env.ps1`)

- Gradle MUST run from `C:\Kalej\flick` (a junction to this folder): Java can't load jars from a path
  containing `!`. Git Bash resolves the junction back, so run Gradle from PowerShell. JDK 21 is set by env.ps1.
- Build + install + re-apply assistant role + compile: `scripts\dev-install.ps1` (`-Compile speed`,
  `-BuildType debug`, `-SkipBuild`)
- CI: `.github/workflows/build-apk.yml` (push to master / manual): tests + release APK as an artifact.
- Unit tests: `.\gradlew.bat :app:testDebugUnitTest` (AGP 9 has no release unit-test task)
- Baseline + startup profile (phone connected): `.\gradlew.bat :app:generateBaselineProfile` → `app/src/release/generated/`
- Warm/cold open timing (no instrumentation, a11y off): `scripts\measure-opens.ps1 -Swipe [-Cold] [-N 20]`
- T_key (300-entry index, real Gboard key taps): `scripts\measure-keys.ps1 [-Plugins 'settings,web,play']`
- Light/dark screenshots of the 4 states: `scripts\design-shots.ps1` → `perf\phase3\`
- adb-only switches: `adb shell am broadcast -n dev.flick/.DebugReceiver --ei pad 300 --es plugins 'settings,web'`
- Let the phone cool between long benchmark runs (CPU hit ~90 °C after an hour and numbers doubled).
- Panel behaviour + screenshots WITHOUT the phone (Robolectric native graphics + Compose UI test idling, real
  SearchPanel + SettingsActivity, fake index via reflection): `.\gradlew.bat :app:testDebugUnitTest --tests dev.flick.PanelTest -Pflick.shots=1`
  → `perf/shots/vnext-*`. Behaviour tests always run; PNGs only with the flag, and only after asserting content.
- Corner-swipe failure evidence (READ-ONLY, verifies the device is the CPH2661 first): run
  `scripts\capture-assistant-state.ps1 -Label before` BEFORE opening Flick/Settings or dev-install.ps1.
  Flick's own state: `adb shell dumpsys activity service dev.flick/.FlickInteractionService` (Diag).
- Macrobenchmark (trace-based T_show + slice breakdown in logcat tag FlickBench): `scripts\bench.ps1 [-Test coldOpen]`
- Idle PSS + oom_adj after 60 s: `scripts\pss.ps1`
- Open Flick: `adb shell input keyevent KEYCODE_ASSIST` (verified). Dismiss: `adb shell input tap 540 250`.
  `cmd voiceinteraction hide/show` are NOT usable from shell (needs ACCESS_VOICE_INTERACTION_SERVICE).
- Screenshot: from Git Bash `adb exec-out screencap -p > file.png` (PowerShell `>` corrupts binary output)
- Per-open log: `adb logcat -s FlickPerf` (one `open` line per show with T0→frame breakdown)
- Retrace a release crash: `cmdline-tools\latest\bin\retrace.bat app\build\outputs\mapping\release\mapping.txt crash.txt`

## Gotchas

- A ComposeView in the session window (no Activity) crashes with "ViewTreeLifecycleOwner not found"
  unless you set the Lifecycle and SavedStateRegistry owners on the root view yourself.
- Reinstalling the APK can clear the default-assistant setting, so `dev-install.ps1` re-applies it.
- `RoleManager.createRequestRoleIntent(ROLE_ASSISTANT)` isn't honoured here; onboarding falls back to
  `Settings.ACTION_VOICE_INPUT_SETTINGS` (the "Default digital assistant" screen).
- Compose 1.13 delays a clickable's press (100 ms) only if an ancestor gesture node is ENABLED and
  "waiting" for slop (`hasWaitingParent`). Results enable verticalScroll only when overflowing.
- `app/src/main/baselineProfiles/flick-code.txt` wildcards every dev.flick method into the profile (R8
  expands + rewrites them). Keep it: it covers code the device-generated profile hasn't seen.
- `VoiceInteractionSession.hide()` alone doesn't hide: it asks system_server, and the window goes only when the
  reply (MSG_HIDE) runs on our main thread. Never block main after it (startMainActivity/startActivity do).
- Hardware Enter must be intercepted (`onPreviewKeyEvent`), or Compose "clicks" whichever row has focus.
- PowerShell passes `-Plugins settings,web` as an ARRAY (joined with spaces); quote it: `'settings,web'`.
- The assistant role REQUIRES `android:recognitionService` in `xml/interaction_service.xml` (logcat:
  "AssistantRoleBehavior: ... unqualified voice interaction service"). It is declared EMPTY on purpose:
  a real stub would make the system switch the default speech recognizer to Flick and break voice input.
- Inside `ComposeView(...).apply { setContent { X() } }`, never name a composable `Content()`: it resolves
  to ComposeView.Content() and recurses until StackOverflowError.
- The macrobenchmark's UiAutomation turns accessibility ON in Flick (Compose then builds semantics), so its
  numbers run a few ms high. Headline T_show numbers come from `measure-opens.ps1` (a11y off).
- A show while the panel is already visible draws no new frame; Perf ignores it (otherwise the next cursor
  blink gets timed).
- Measure with the real gesture: `measure-opens.ps1 -Swipe` (`input swipe 15 2400 300 2120 70` triggers the
  corner gesture). Touch boost makes it ~2x faster than KEYCODE_ASSIST, which is the no-boost worst case.
- Don't drive the keyboard with `controlWindowInsetsAnimation`: it races the system's own show-on-focus
  (ImeTracker: PHASE_WM_ABORT_SHOW_IME_POST_LAYOUT / onCancelled PHASE_CLIENT_ON_CONTROLS_CHANGED) and the
  keyboard then fails to open on alternate shows. Compose's BasicTextField with showKeyboardOnFocus=false
  starts NO input connection at all. Two attempts failed in Phase 1; don't retry without a new idea.
- Never read per-frame keyboard insets in composition (imePadding etc.): it relayouts every keyboard frame
  on the thread that is animating the keyboard.
- The corner swipe needs gesture navigation with "Swipe to invoke assistant" turned on, and some OEMs
  removed it. Never depend on the gesture alone in tests: use KEYCODE_ASSIST.
- Package visibility: use a `<queries>` MAIN/LAUNCHER intent. Never add QUERY_ALL_PACKAGES.
- Launch apps with `LauncherApps.startMainActivity` (this covers work-profile apps). Hide the session first.
- OxygenOS (OnePlus Nord 4): background processes get killed and firmware updates reset battery settings.
  If an open is ever cold, check whether the process died before you optimize code. The display is
  120 Hz, so the frame budget is 8.3 ms.
- OxygenOS memory guard ("Athena", in system_server; `adb shell dumpsys athenaservice config`) kills Flick at
  adj 100 whenever MemAvailable < 2.0 GB (cleans to 2.2 GB): seen every 5–15 min on 2026-11-29 (`am_kill ...
  o-kill(4010)`). It protects only the top-3 recently used / Recents-locked apps; the deviceidle whitelist does
  NOT help (microG and Play Store are on it and get killed). The system restarts the service 14–83 s later
  (`restartService`); a swipe in between cold-starts Flick through the session binding and works. So: keep
  process start cheap (the index reuses snapshot labels; no per-app resource loads on restart).
- The session window (TYPE_VOICE_INTERACTION) sits ABOVE the status bar, so `WindowInsets.statusBars` is 0
  there. Bound things by `status_bar_height` / the cutout instead (SearchPanel does).
- Reproducing a kill: `am crash dev.flick` = dead process with a pending restart (closest to an Athena kill).
  `am stop-app` rebinds at once; `cmd package compile` no longer kills the process on OOS 16.0.5.1302.
- `dumpsys thermalservice` lists CACHED temperatures first (looked like 80–90 °C at idle); read the
  "Current temperatures from HAL" block or /sys/class/thermal. Big cores were capped at 2.19/2.30 GHz while cool.
- An install floods logcat: the main buffer rotated within 3 s. `adb logcat -G 16M` first (measure-opens does).
- Cross-window blur needs API 31+ and can be disabled at runtime (battery saver, device policy).
  Check `WindowManager.isCrossWindowBlurEnabled()` and fall back to a scrim.

## Workflow

- One phase per session. Start in plan mode: read SPEC.md and HANDOFF.md, propose a plan, and wait for approval.
- Check versions (AGP, Kotlin, Compose BOM, targetSdk). Don't pin them from memory.
- After each meaningful step, build and run tests. For UI changes, take a screenshot and look at it.
- Show evidence (the command you ran plus its output, the numbers, or a screenshot), not assertions.
- Two failed attempts at the same problem means stop: write what you learned to HANDOFF.md and tell the user.
  Don't keep guessing.
- Keep fixes targeted. Don't refactor code the task didn't touch.
- Before you finish, or when context gets heavy, update HANDOFF.md (≤ 60 lines) and commit.
- When compacting, keep: the current phase, the latest perf numbers, the files modified, and open problems.
