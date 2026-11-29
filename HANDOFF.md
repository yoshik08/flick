# HANDOFF
Claude keeps this file current and ≤ 60 lines. Replace content; don't append a log.

State 2026-12-27: 2026-12-29: v1.3.2 released (versionCode 7), incl. b73f8ff (label reuse, status-bar bound). 1.3.2 built WITHOUT the Nord; device items ⏳.
## vNext done (local evidence: 54 unit/Robolectric tests pass; release APK 2.0 MB)
1. Ask AI hidden until typed: one derived Boolean (`showAskAi`) drives reserved height + card; blank, whitespace,
   clear and reopen give back the row + spacer (PanelTest asserts grid position unchanged). AI resolution moved
   out of publish (core first), skipped while off, generation-guarded; reorder applied on read.
2. Idle-swipe: root cause UNKNOWN (no device). Shipped: Diag (dumpsys hook, per-invocation stages, process
   start reason incl. wasForceStopped + exit history), service instance compare-and-clear, open() distinguishes
   not-configured / not-ready / requested / not_displayed, trampoline waits ≤ 2.5 s for a rebind, tile stays
   clickable while configured, index start idempotent + retried + callback registered before first query,
   record-by-record parsing (IndexFilesTest), AtomicFile writes, icon loads never throw, second show while
   visible no longer resets the panel, hide cancels entrance/spring/pending Go, Perf drops unfinished frames.
3. Row/highlight/Go: `Primary.choose` for both; plugin results query+show tagged; Pending until this query's
   plugins answer (no AI flash); stale rows re-check query on tap; per-plugin lane, latest query only,
   CancellationSignal to Contacts/MediaStore. zzqx regression test FAILS when the query check is removed (verified).
4. Icon-origin launch: IconAnchors (no per-key work) → ActivityOptions scale-up (clip via adb) → startMainActivity
   with screen bounds. Off when animations are off, setting off, or bounds missing/offscreen (LaunchAnimTest).
5. Screenshot harness: PanelTest asserts content before saving perf/shots/vnext-*.

## 1.3.1 ("Loading your apps…", no matches)
The session can show WITHOUT the assistant service's onReady (once the only caller of SearchIndex.start). start()
is now also called from the session and Settings. Not confirmed on device: Status "Assistant service: not
running" while the panel works = the idle-swipe bug's likely layer (service unbound, session still bindable).

## 1.3.2 speed pass: entrance 0.24 → 0.12 s, launch anim "quick" 120 ms (was scale-up ~1/3 s), Io thread at normal
priority until snapshot + suggestion icons are live, label reuse. NOT measured on the Nord: re-run measure-opens/-keys.
## 1.3.2 fixes, not run on the Nord
"Still displaying after app is clicked": hide() waited for system_server's reply on a main thread blocked by
startMainActivity. Now hidden locally first, launches off main, one launch per show. Also: joined-name matching,
comma rules in Calc, scroll reset on typing, icon trim only on BACKGROUND, no empty-index wipe, Diag formats at dump.
CI: `build-apk.yml` on push; secret FLICK_KEYSTORE_B64 is set (PC debug.keystore = release key). On the Nord:
tap game + web + Play, cold/warm; type right after closing Settings (icons there at once?).

## Hypothesis to test first (not a diagnosis)
"Swipe dead until launcher open" matches a package left in the STOPPED state (force-stop by OxygenOS or
swipe-away): launching any Flick activity unstops it and the role binding comes back. Check `stopped=true`
and exit reason `user_requested`/`user_stopped` in the capture before changing anything.

## On the Nord, in order (nothing done there yet; no phone settings changed)
1. On a failure: `scripts\capture-assistant-state.ps1 -Label before` (read-only) BEFORE opening Flick; then
   `-Label after-manual-launch`, `-Label after-swipe`. Classify with the prompt's table.
2. Install 1.3.2 (`dev-install.ps1` reassigns the role — after the capture), regenerate the baseline profile.
3. Acceptance: both corners after normal use / screen-off idle / swipe-away from Recents / update / first unlock
   after reboot; separate explicit force-stop case. Record attempts, visible successes, failures by Diag stage.
4. Ask AI with real apps (share target lands in composer?); Back once / cancelled predictive Back / Gboard
   already up / keyboard height change; outside tap.
5. Launch animation cold+hot (`adb shell am broadcast -n dev.flick/.DebugReceiver --es launchAnim clip|scale|off`); keep only if it looks right.
6. Perf, same settings/thermals/IME/120 Hz, v1.2 vs 1.3: handoff→first panel, populated, usable input, key→results,
   tap→destination; warm / first after rebind / first after real idle (the old -Cold cohort sleeps 2.5 s);
   real app count + 300 pad; frame misses vs 8.33 ms. Warm populated p95 must stay ≤ 50 ms.
7. Don't claim faster typing from TextWarmup/profile rules until measured; if frames still miss, A/B blur radius
   vs scrim before a pooled row renderer; review the 56 dp icon cache (40 dp rows) separately from PSS.

## Last measured perf (v1.0, Nord 4, 2026-11-27) — v1.1+ unmeasured
T_show warm swipe p50/p95 19.5–23.7 / 26.9 ms · cold 75 / 89 ms · T_key p95 13.5–14.9 ms (budget 8.33)
· idle PSS 31.5 MB (+~5.4 MB icon DMA-BUF; v1.1+ caches up to 96 icons: re-measure).

Decisions kept: same process + reused window; system keyboard animation; plugin delivery once per query
(150 ms deadline; a slower provider's row never shows, Go does what IS shown).
Deferred ideas: personal aliases/pins, app shortcuts, command prefixes, keyboard-free quick-launch grid.
