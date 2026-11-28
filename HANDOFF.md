# HANDOFF

Claude keeps this file current and ≤ 60 lines. Replace content; don't append a log.

Phase: 5 of 5 done (2026-11-27). Since then, both WITHOUT the phone (user's call), released on GitHub
(yoshik08/flick): v1.1.0 "snappy" and v1.2.0 "Ask AI" (2026-11-28). Nothing since v1.0 is device-verified.

## v1.2.0 (user request: Ask AI menu with ChatGPT, Claude, Gemini, Muse = com.facebook.aura; smoother)
- Ask AI card between results and field (Extras, default ON per user). Research 2026-11: none of the 4 apps
  documents a prefill deep link; tap = ACTION_SEND text/plain to the app's exported share activity
  (resolved on Io at publish; `<queries><package>` x4), else clipboard + open. Long-press = clipboard + open.
- No app matches → highlighted "Ask <first AI>" row; Go does the same. AI order in Settings (first = Go).
- Calculator (Calc.kt, 5 tests): Enter/tap copies. Long-press app → App info (LauncherApps). Haptics on long-press.
- Smoother: TextWarmup pre-shapes every label (Minikin word cache, paints mirror Compose 1.13 BasicText,
  read from bytecode); results verticalScroll enabled only on overflow (kills Compose's 100 ms press delay,
  `hasWaitingParent`); baselineProfiles/flick-code.txt wildcards all dev.flick code (379 → 846 rules pre-R8).
- Rejected after research: system already schedules the assistant like top-app (BIND_SCHEDULE_LIKE_TOP_APP);
  all Compose perf flags are already on in 1.13; animating card height per keystroke = relayout per frame.
- Test-only dependency: Robolectric 4.18.1 + androidx.test:core (0 APK bytes) for PanelShotTest.
  APK 1.99 MB (+~35 KB). Screenshots: perf/shots/ (stand-in icons).

## v1.1.0 (snappy)
- Entrance spring 0.24 s / 16 dp / 0.97 / alpha 0.6; one back closes (imeUp guard); outside touch closes on
  DOWN; swipe dismiss 72 dp / 800 dp/s; PressIndication; peak display mode; icon cache 100/96.

## To verify on the phone (first thing next session)
1. `scripts\dev-install.ps1`, then `.\gradlew.bat :app:generateBaselineProfile` and reinstall.
2. Ask AI with each installed app: does the shared text land in the composer? If one app mishandles
   ACTION_SEND, give that provider copy+open (AiTarget.share = null) instead.
3. Back once closes; predictive back (may close at gesture start, accepted); "display mode N @ 120.0 Hz".
4. Re-run measure-opens / measure-keys (TextWarmup should lower T_key p95); idle PSS + DMA-BUF.

## Decisions (unchanged from v1.0)
- Same process, reused view tree, recognitionService="" (Phase 1 numbers in git history / CLAUDE.md).
- Panel rests above the keyboard from frame 1; system keyboard animation (driving it ourselves raced).
- ComposeView covers only the panel + keyboard gap; dim is a View bg: typing doesn't redraw full screen.
- Plugin results delivered once per query (all done or 150 ms deadline): one recomposition, not N.

## Perf numbers (v1.0 release + baseline profile, Nord 4, 2026-11-27; v1.1/v1.2 not yet measured)
| Metric | Value | Notes |
|---|---|---|
| T_show warm, corner swipe, p50/p95 | 19.5–23.7 / 26.9 ms | plugins on: 24.5 / 27.4 |
| T_show warm, KEYCODE_ASSIST p50/p95 | 48–52 / 59–62 ms | no touch boost |
| T_show cold process, swipe p50/p95 | 75 / 89 ms | force-stop before each of 8 opens |
| T_key frame (300 entries) p50/p95 | 7.1–9.3 / 13.5–14.9 ms | 12–28% frames > 8.3 ms |
| Janky panel frames during entrance | 2–5 / ~1420 | keyboard driver: 0 dropped frames |
| Idle PSS after 60 s | 31.5 MB (+~5.4 MB icon DMA-BUF) | budget 40 MB; v1.1+ DMA-BUF ~+4 MB |

## Acceptance (SPEC): 1–7 ✅ in v1.0 (evidence in git bf8b2e7). v1.1: back needs 1 press.
8. ⏳ Light + dark screenshots: now perf/shots/v1.2-*.png (JVM-rendered) — need the user's approval.

## Open problems
- T_key p95 ~14 ms (> 8.3) in v1.0; v1.2 TextWarmup targets it, unmeasured.
- System-side open cost varies (relayoutWindow); a smaller (non-full-screen) window is the next lever.
