# HANDOFF

Claude keeps this file current and ≤ 60 lines. Replace content; don't append a log.

Phase: 5 of 5 done (2026-11-27). v1.1.0 "snappy" pass done 2026-11-28 WITHOUT the phone (user's call):
built, 22 unit tests pass, released on GitHub (yoshik08/flick, v1.1.0). Nothing in v1.1 is device-verified yet.

## v1.1.0 changes (each with a one-line reason)
- Entrance spring 0.4 → 0.24 s, rise 24 → 16 dp, scale 0.96 → 0.97, alpha 0.55 → 0.6: settles ~0.35 s
  instead of ~0.6 s; max step per 120 Hz frame stays < 4 px (SpringsTest).
- One back closes Flick (was 2: first only dropped the keyboard). Guarded by `imeUp`: only a keyboard hide
  after the keyboard finished opening this show counts, so a cancelled IME show can't self-close Flick.
- Outside touch closes on ACTION_DOWN (was on click/release). All dismisses → idempotent `FlickSession.close()`.
- Swipe-down dismiss 96 → 72 dp or fling 1200 → 800 dp/s; spring-back 0.28 s.
- Instant press highlight (`PressIndication`, palette `pressed`): no ripple/fade, replaces Compose's grey
  debug overlay. Rows inside the scrollable Results still get Compose's 100 ms press delay (tap timeout).
- Window requests the display's peak mode (`preferredDisplayModeId`, set once at window creation): SPEC.
- Icon cache 60/48 → 100/96 preloaded: all 89 apps resident, no placeholder pop-in while typing (~+4 MB DMA-BUF).
- ResultsCard recomposes only on blank↔non-blank; per keystroke only Results recomposes.
- Baseline profile NOT regenerated (needs the phone): new lambdas/PressIndication run JIT until it is.

## To verify on the phone (first thing next session)
1. `scripts\dev-install.ps1`, then `.\gradlew.bat :app:generateBaselineProfile` and reinstall.
2. Back once with keyboard up → closes; back during the first ~300 ms (keyboard still rising) → old ride-down.
3. Predictive back: start a back swipe and cancel it. Flick may close at gesture start (accepted).
4. `logcat -s FlickPerf`: "display mode N @ 120.0 Hz"; `dumpsys SurfaceFlinger` active rate while open.
5. Re-run measure-opens / measure-keys; update the table below; idle PSS + DMA-BUF with 96 icons.

## Decisions (unchanged from v1.0)
- Same process, reused view tree, recognitionService="" (Phase 1 numbers in git history / CLAUDE.md).
- Panel rests above the keyboard from frame 1; system keyboard animation (driving it ourselves raced).
- ComposeView covers only the panel + keyboard gap; dim is a View bg: typing doesn't redraw full screen.
- Plugin results delivered once per query (all done or 150 ms deadline): one recomposition, not N.
- Files = MediaStore only; no all-files access.

## Perf numbers (v1.0 release + baseline profile, Nord 4, 2026-11-27; v1.1 not yet measured)
| Metric | Value | Notes |
|---|---|---|
| T_show warm, corner swipe, p50/p95 | 19.5–23.7 / 26.9 ms | 3 cool sessions; plugins on: 24.5 / 27.4 |
| T_show warm, degraded phone | 46–50 / 56–60 ms | after ~3 h of testing; system-bound |
| T_show warm, KEYCODE_ASSIST p50/p95 | 48–52 / 59–62 ms | no touch boost |
| T_show cold process, swipe p50/p95 | 75 / 89 ms | force-stop before each of 8 opens |
| T_key frame (300 entries) p50/p95 | 7.1–9.3 / 13.5–14.9 ms | 12–28% frames > 8.3 ms |
| Janky panel frames during entrance | 2–5 / ~1420 | keyboard driver: 0 dropped frames |
| Idle PSS after 60 s | 31.5 MB (+~5.4 MB icon DMA-BUF) | budget 40 MB; v1.1 DMA-BUF ~+4 MB more |
| APK | 1.9 MB | v1.1: 1.9 MB |

## Acceptance (SPEC): 1–7 ✅ in v1.0 (evidence in git bf8b2e7). 4 changes in v1.1: back now needs 1 press.
8. ⏳ Light + dark screenshots (perf/phase3/frost-*.png) still need the user's approval.

## Open problems
- T_key p95 ~14 ms (> 8.3): Compose recompose + measure of new rows and ~2.5 ms GPU per keystroke.
- System-side open cost varies (relayoutWindow); a smaller (non-full-screen) window is the next lever.
