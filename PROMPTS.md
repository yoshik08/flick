# Phase prompts

How to run each phase: open a fresh session (`claude`, or `/clear`), press Shift+Tab until plan mode is on,
paste the prompt, review and edit the plan (Ctrl+G opens it in your editor), approve it, and let Claude
work. When the phase ends, check HANDOFF.md, commit, and run `/clear` before starting the next phase.

---

## Phase 0 (optional, 10 min): let Claude interview you

```
Read SPEC.md and CLAUDE.md. Interview me in detail using the AskUserQuestion tool about anything in the
spec that's ambiguous, risky, or that I may not have considered: my test device and Android version,
the gesture-navigation setup, publishing to the Play Store or sideloading only, design taste, and edge
cases. Skip obvious questions. When we're done, update SPEC.md (keep it self-contained) and list
what you changed.
```

---

## Phase 1 of 5: prove the instant-open path (the riskiest part goes first)

```
Phase 1 of 5. Read SPEC.md and HANDOFF.md. Plan first, and implement only after I approve.

Goal: prove that Flick can be the assistant and open within budget, before any features are built.

0. Profile my phone over adb: `adb devices`, then getprop for the model, Android version, SDK, and SoC,
   plus total RAM, display refresh rate, navigation mode, and OEM skin. Fill in SPEC §Target device.
   It's a OnePlus Nord 4 on OxygenOS 16; confirm or correct SPEC §Target device.
   After Flick is the default assistant, ask me to do a corner swipe and confirm it opens Flick and not
   Google. If it doesn't, STOP and report.
1. Create the project (use the `android` CLI or a current template; check the latest stable AGP, Kotlin,
   and Compose BOM). minSdk = my phone's API level, targetSdk latest stable. Modules: :app, :benchmark,
   :baselineprofile.
2. Implement VoiceInteractionService + VoiceInteractionSessionService + VoiceInteractionSession with
   supportsAssist. Add a stub RecognitionService only if the role won't qualify without one, and prove
   it with logcat.
3. Session UI: a panel with a focused text field and a 2×4 grid of real launcher icons. Load the icons
   when the service starts, not when the panel is shown.
4. scripts/dev-install.sh: build, install, re-apply the assistant role, and print the current role holder.
5. Instrumentation: Trace sections plus one log line per open with T0 → first drawn frame. Write a
   macrobenchmark that opens Flick 20 times (try KEYCODE_ASSIST through UiAutomator and verify it really
   triggers our session) and reports p50/p95.
6. Experiments. Measure each and put the results in the HANDOFF.md table, along with idle PSS:
   A. Session in the same process as the always-running service vs. a separate process
   B. Compose vs. plain Views for the identical panel
   C. A view tree reused across sessions vs. one built on every show
   D. Survival on OxygenOS: with the screen off, open Flick after 1, 10, and 60 minutes idle. Log whether
      the process was still alive (compare the process start time with T0) and how long T_show took. Do
      this with default battery settings and again with "allow background activity" on.
7. Write a Stop hook in .claude/settings.json that runs a compile and the unit tests, and blocks
   (exit 2 with the error on stderr) if either fails.

Done when: the numbers are in HANDOFF.md, you've written a recommendation with its tradeoffs, and the
Architecture section of CLAUDE.md is updated. Then STOP and let me choose; don't start Phase 2.
If Flick can't become the assistant on my device, stop and show me the exact logcat lines.
```

---

## Phase 2 of 5: the core loop (Apps only)

```
Phase 2 of 5. Read HANDOFF.md; the architecture was decided in Phase 1.

Build the core loop with the Apps plugin only:
- The plugin interface from SPEC §Plugins. Keep it tiny.
- SearchIndex: LauncherApps with <queries>, work profile included, kept fresh by LauncherApps.Callback.
  Persist a compact snapshot so a cold process start never queries PackageManager on the hot path.
- Icon cache: decode at display size, use an LruCache sized for about 60 icons, preload the suggestions
  when the service starts, and keep a disk cache for cold starts.
- Matching and ranking exactly as SPEC describes. Add a table-driven unit test: 40 real app names,
  20 queries, and the expected top 3 for each.
- Enter launches the top hit through LauncherApps.startMainActivity. Hide the session first, then record
  the launch for frecency.
- An empty query shows 8 suggestions. Back, outside tap, and swipe-down dismiss.

Verify: the tests pass. The benchmark shows T_show still within budget and T_key ≤ 1 frame with 300
entries (pad with synthetic entries if the device has fewer apps). Paste the numbers into HANDOFF.md
and commit.
```

---

## Phase 3 of 5: make it beautiful (you lead, I pick)

Before you send this, paste 2–4 reference screenshots into Claude Code: iOS Spotlight, plus anything you
like the look of.

```
Phase 3 of 5. I'm not a designer: you lead the design and I'll pick. The screenshots above are
references. Take inspiration from them without cloning them (no Apple fonts, icons, or assets).
Use the frontend-design skill for its design-direction process and its anti-generic rules. It's
web-oriented, so translate its choices into Compose. Use the Android/Compose design skills for
Material and Compose specifics.

1. Propose 3 distinct directions. For each, give a name, a palette (light and dark), a type scale,
   shape and radius choices, a material (e.g. frosted vs. solid), and a motion character. Render each
   as screenshot-test PNGs of 4 states: suggestions, typing "ma", results with 3 sections, and dark mode.
   Give me each PNG path with a one-line pitch, then STOP and wait for my pick.
2. Once I pick: implement one small design-token file (colors, type, shapes, motion specs) plus the components.
3. Follow SPEC §Layout intent: the field sits above the keyboard, the panel and IME move together, and the
   best match is nearest the thumb. Content is on frame 1, and the system "Remove animations" setting is respected.
4. Run a visual loop: install → open with KEYCODE_ASSIST → screencap → Read the PNG → list the differences
   from the chosen direction → fix. At most 5 loops, then show me.
5. Have the design-critic subagent review the final screenshots before you show me.
6. Re-run the benchmark. The design must not break any budget. If blur costs too much, show me the
   numbers and propose the fallback.
```

---

## Phase 4 of 5: plugins + the Settings screen

```
Phase 4 of 5. Add the Web, Contacts, Settings, Play Store, and Files plugins, all OFF by default,
following the SPEC table.

Rules: a disabled plugin loads nothing. Each enabled plugin runs off the main thread with a deadline.
Results append without moving the Apps row. Permissions are requested only when the user turns a
plugin on, with a rationale; if the user denies, the plugin stays off and nothing crashes.

Also build a Settings activity: a normal Activity opened from the launcher icon, never on the hot path.
- Onboarding to make Flick the default assistant. Check whether RoleManager can request
  ROLE_ASSISTANT on my device; if it can't, deep-link to the default-assistant settings screen. Show
  whether Flick is the current holder.
- Plugin on/off toggles and section order.

Settings plugin: a curated table of about 60 entries with keywords. Verify that each intent resolves on
the device and drop any that don't. Files: MediaStore only. Before you implement all-files access, explain
the tradeoff (permission scariness, Play policy) and ask me.

Verify: unit tests for each plugin's ranking, plus device screenshots. Re-measure T_show and T_key with
all plugins OFF and with all plugins ON, and put both in HANDOFF.md.
```

---

## Phase 5 of 5: crazy fast, lean, done

```
Phase 5 of 5. Make Flick as fast and lean as possible, then check every acceptance item.

- Baseline profile + startup profile covering service start, session show, typing, and launch.
  Use R8 full mode, and audit it with the r8-analyzer skill.
- Memory: onHide releases everything the next instant open doesn't need. Handle the onTrimMemory levels.
  Prove there are no leaks (session, window, context) after 50 open/close cycles.
- Fallback entry points: a Quick Settings tile and a launcher shortcut that call showSession on the
  running service.
- Final measurements on a release build and a physical device: T_show p50/p95 warm and cold, T_key,
  idle PSS, APK size. Compare them with the Phase 1 baseline in HANDOFF.md.
- Run the perf-reviewer subagent on the full diff since Phase 1. Fix only the regressions it finds
  that affect the budgets or correctness.

Done when every SPEC §Acceptance item is checked off in HANDOFF.md with evidence.
```

---

## Reusable templates (between phases)

**Bug (targeted fix):**
```
Bug: [what happens]. Expected: [what should happen]. Repro: [steps]. Likely area: [file or feature].
Reproduce it first, with a failing test or a script. Then fix the root cause, not the symptom. Touch
only what the fix needs. Show me the passing test or command output.
```

**Design tweak:**
```
[paste screenshot] On the [state] screen: [the specific change, e.g. "suggestion icons feel cramped;
labels collide on long names"]. Change only this. Afterwards, screencap the same state and show me
before and after.
```

**Perf regression:**
```
T_show p95 went from [x] to [y] ms after [commit/change]. Use a trace to find where the time goes
(show me the slice breakdown), fix the cause, and re-run the 20-open benchmark.
```
