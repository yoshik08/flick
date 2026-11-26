# HANDOFF

Claude keeps this file current and ≤ 60 lines. Replace content; don't append a log.

Phase: 5 of 5 done (2026-11-27). Toolkit Compose and design Frost were chosen by Claude on the user's
"finish it completely" (recommendations stood; Ink/Tint sheets in perf/phase3, code in git 243fcf3).

## Status
- Shipping build on the phone: release, R8, baseline + startup profile (generated on this phone from the
  real hot path), arm64 only, 1.9 MB APK. Flick is the assistant; only Apps is on (defaults).
- Apps search (frecency ranking, work profile, live updates), 5 optional plugins, Settings with
  onboarding, Frost design with Apple-style spring entrance + progressive blur, swipe-down/back/outside
  dismiss, QS tile + launcher shortcut fallbacks. 20 unit tests pass; Stop hook verified.

## Decisions (each with a one-line reason)
- Same process, reused view tree, recognitionService="" (see Phase 1 numbers in git history / CLAUDE.md).
- Panel rests above the keyboard from frame 1; system keyboard animation (driving it ourselves raced).
- ComposeView covers only the panel + keyboard gap; dim is a View bg: typing no longer redraws full screen.
- Plugin results delivered once per query (all done or 150 ms deadline): one recomposition, not N.
- Icon LRU 60 / 48 preloaded: HARDWARE bitmaps live in DMA-BUF that PSS doesn't show (~113 KB each).
- Files = MediaStore only; no all-files access (scary permission, not needed for photos/video/music).

## Perf numbers (release + baseline profile, Nord 4, 2026-11-27; method in CLAUDE.md Commands)
| Metric | Value | Notes |
|---|---|---|
| T_show warm, corner swipe, p50/p95 | 19.5–23.7 / 26.9 ms | 3 cool sessions; plugins on: 24.5 / 27.4 |
| T_show warm, same, degraded phone | 46–50 / 56–60 ms | after ~3 h of testing; system-bound, see below |
| T_show warm, KEYCODE_ASSIST p50/p95 | 48–52 / 59–62 ms | no touch boost (non-touch entry points) |
| T_show cold process, swipe p50/p95 | 75 / 89 ms | force-stop before each of 8 opens |
| T_key frame (300 entries, Gboard taps) p50/p95 | 7.1–9.3 / 13.5–14.9 ms | 12–28% frames > 8.3 ms; plugins on worse |
| T_key frames presented late (SF timeline) | p50 −1.7 ms, p95 +1.8 ms | TypingBenchmark, a11y on |
| Janky panel frames during entrance | 2–5 / ~1420 | keyboard driver: 0 dropped frames |
| Idle PSS after 60 s | 31.5 MB (+~5.4 MB icon DMA-BUF) | budget 40 MB; oom_adj 100 |
| Leaks after 50 open/close (GC'd) | none | Views 9→9, ViewRootImpl 1→1, AppContexts 7→7 |
| APK | 1.9 MB (1.0 MB download) | |
- An open costs Flick ~2–3 ms (onShow 1.3, recompose 0.5, layout 0.6). The rest is the system:
  relayoutWindow 9–19 ms + new window buffers 8 ms. That system part doubles when the phone is degraded.

## Acceptance (SPEC)
1. ✅ Assistant role selectable (Settings → Default digital assistant shows Flick); corner swipe opens it
   (adb swipe; user to confirm by finger). Onboarding falls back to that screen (verified on device).
2. ✅ Warm p95 ≤ 50 ms over 20 runs: 26.9 ms (normal state). ⚠ 56–60 ms when the system is degraded.
3. ✅ "ma" → Maps first on device; MatcherTest: 40 names, 20 queries (device has 89 apps; padded to 300).
4. ✅ Launch hides first (Maps launched); back (2nd press), outside tap, swipe-down all dismiss (device).
5. ✅ Only install-time default permission granted with Apps only (`dumpsys package`).
6. ✅ Toggles work; Contacts asks only when switched on; "Don't allow" → stays off, no crash (device).
7. ✅ Idle PSS 31.5 MB (+5.4 MB DMA-BUF) ≤ 40; no session/window/context leak after 50 cycles.
8. ⏳ Light + dark screenshots of the 4 states: perf/phase3/frost-*.png. Needs the user's approval.

## Open problems
- T_key p95 ~14 ms (> 8.3): Compose recompose + measure of new rows and ~2.5 ms GPU per keystroke.
- System-side open cost varies (relayoutWindow); a smaller (non-full-screen) window is the next lever.
- Gboard's own first frames are 16–20% janky on open; not fixable from Flick.

## Next step
- User: try the real swipe + typing, approve the Frost screenshots (or pick Ink/Tint from git 243fcf3).
