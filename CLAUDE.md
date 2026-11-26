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

- `FlickInteractionService` : VoiceInteractionService. The system keeps it running while Flick is the
  selected assistant. It owns the in-memory `SearchIndex` and the icon cache.
- `FlickSessionService` + `FlickSession` : VoiceInteractionSession, which holds the panel UI.
- Process strategy (same process as the service, or a separate one): Phase 1 decides this from measurements.
- UI toolkit: Compose, unless the Phase 1 numbers fail the budget.
- Modules: `:app`, `:benchmark`, `:baselineprofile`. Nothing else.

## Commands (fill in real ones as they come to exist)

- Build: `./gradlew :app:assembleDebug` · Release: `./gradlew :app:assembleRelease`
- Unit tests: `./gradlew :app:testDebugUnitTest`
- Install and re-apply the assistant role: `scripts/dev-install.sh` (written in Phase 1)
- Open Flick from the shell: `adb shell input keyevent KEYCODE_ASSIST` (verify this in Phase 1)
- Look at the screen: `adb exec-out screencap -p > /tmp/flick.png`, then Read the PNG
- Memory: `adb shell dumpsys meminfo <package>`
- The Google `android` CLI is available for creating projects, running apps, and `android layout` / `android screen`

## Gotchas

- A ComposeView in the session window (no Activity) crashes with "ViewTreeLifecycleOwner not found"
  unless you set the Lifecycle and SavedStateRegistry owners on the root view yourself.
- Reinstalling the APK can clear the default-assistant setting, so `dev-install.sh` must re-apply it.
- If Flick is missing from the "Default digital assistant" list, check `adb logcat | grep -i AssistantRoleBehavior`.
  The voice_interaction meta-data is required, and a RecognitionService may be too.
- The corner swipe needs gesture navigation with "Swipe to invoke assistant" turned on, and some OEMs
  removed it. Never depend on the gesture alone in tests: use KEYCODE_ASSIST.
- Package visibility: use a `<queries>` MAIN/LAUNCHER intent. Never add QUERY_ALL_PACKAGES.
- Launch apps with `LauncherApps.startMainActivity` (this covers work-profile apps). Hide the session first.
- OxygenOS (OnePlus Nord 4): background processes get killed and firmware updates reset battery settings.
  If an open is ever cold, check whether the process died before you optimize code. The display is
  120 Hz, so the frame budget is 8.3 ms.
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
