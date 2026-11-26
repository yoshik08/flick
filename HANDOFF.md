# HANDOFF

Claude keeps this file current and ≤ 60 lines. Replace content; don't append a log.

Phase: 1 of 5 done; STOPPED for the user's choice (UI toolkit). Experiment D (idle survival) dropped by the user.

## Status
- Flick holds the assistant role on the Nord 4 (CPH2661, OxygenOS 16.0.5.1302, API 36, 120 Hz). Corner swipe
  and KEYCODE_ASSIST both open it. User still to confirm the real finger swipe feels smooth.
- Panel: focused field + 2×4 real launcher icons, pre-rendered as HARDWARE bitmaps when the service starts.
- Open choreography (user priority): panel rests above the keyboard's final top from frame 1, one Apple-style
  spring entrance (0.4 s, bounce 0) + background dim; keyboard slides in underneath (system animation).
- Tooling: dev-install / measure-opens (-Swipe/-Cold) / bench / pss / experiments scripts, Stop hook verified
  (failing test → exit 2 naming the test; green → exit 0). Raw results: perf/phase1/*.txt.

## Decisions (each with a one-line reason)
- Same process for session + service: separate = equal warm, cold 205 vs 66 ms, +6 MB, session idles at adj 900.
- Reuse the view tree across shows: rebuild costs +9–14 ms warm and saves <1 MB.
- `recognitionService=""`: role needs the attribute (logcat proof); a real stub would hijack voice input.
- No androidx.startup provider; profileinstaller via broadcast in dev-install (nothing runs at process start).
- setDisabledShowContext(ASSIST|SCREENSHOT): system never collects assist data before a show.
- System keyboard animation, not our own: controlWindowInsetsAnimation raced the system show (2 attempts).
- Release build signed with the debug key (personal sideload).

## Perf numbers (latest; physical device, release build, speed-profile, 2026-11-26)
| Metric | Compose (default) | Views | Notes |
|---|---|---|---|
| T_show warm, corner swipe p50 / p95 | 25.5 / 26.7 ms | 21.1 / 26.0 ms | 20 opens, a11y off |
| T_show warm, KEYCODE_ASSIST p50 / p95 | 49.6 / 59.7 ms | 44.1 / 50.6 ms | no touch boost = worst case |
| Macrobenchmark (trace) p50 / p95 | 53.9 / 64.9 ms | – | KEYCODE_ASSIST + a11y on (UiAutomation) |
| T_show cold process, swipe p50 / p95 | 66 / 93 ms | 79 / 88 ms | force-stop, 8 opens |
| Janky panel frames during entrance | 0 / 1416 | 0 / 1398 | swipe path; keyboard 0 dropped |
| Idle PSS, all processes (60 s) | 23.7 MB | 17.7 MB | budget 40 MB; oom_adj 100 |
| APK size | 1701 KB | 201 KB | R8 full, shrinkResources |
| T_key (300 apps) | – | – | Phase 2 |
- Warm KEYCODE_ASSIST breakdown: relayoutWindow ~15–18 ms (system WM: focus 7 ms, placement 5 ms),
  buffer alloc ~8 ms, draw ~3 ms, Compose recompose ~3 ms, Flick.onShow ~1 ms.
- Gboard's own frames: 16–20% janky on open (its UI thread); not fixable from Flick.

## Recommendation (user decides)
- Toolkit: **Compose**. On the real gesture it's 2x inside budget and only 0.7 ms behind Views at p95;
  Phase 3 design work is much easier in Compose. Pick **Views** if you value -6 MB RAM and the ~4 ms p50.
- If Compose: delete ViewPanel/Panel and the flick.* switches. If Views: delete ComposePanel + Compose deps.

## Open problems
- KEYCODE_ASSIST path p95 ~60 ms > 50: only matters for non-touch entry points; Phase 5 can try a CPU hint.
- Keyboard curve is the system's (285 ms, peaks ~108 px/frame); panel no longer rides it.
- First-ever open (no remembered keyboard height) still rides up with the keyboard.
- Index load takes 236–752 ms in the background after process start (Phase 2 snapshot fixes).

## Next step
- User picks the toolkit, then Phase 2 from PROMPTS.md.
