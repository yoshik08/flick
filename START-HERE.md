# Flick prompt pack: start here

Drop these files into an empty project folder:

```
CLAUDE.md                     project memory, loaded every session (kept short on purpose)
SPEC.md                       the full product spec Claude plans from
HANDOFF.md                    status, decisions, and numbers; Claude rewrites it each phase (survives /clear and usage limits)
PROMPTS.md                    the 5 phase prompts, plus templates for bugs, design tweaks, and perf
.claude/agents/perf-reviewer.md   a fresh-context reviewer for speed and RAM regressions
.claude/agents/design-critic.md   a fresh-context reviewer for screenshots
```

"Flick" is a placeholder name. Find-and-replace it if you like.

## 1. One-time setup

- Android Studio / SDK, plus a physical phone with USB debugging on. Gesture navigation must be on, with
  **Swipe to invoke assistant** enabled (on Pixel: Settings → System → Navigation mode → Gesture navigation settings).
- Run Claude Code on the PC the phone is plugged into, with `adb` on the PATH. `adb devices` has to list
  the phone as `device` (accept the RSA prompt on the phone).
- Xiaomi/HyperOS: also turn on **USB debugging (Security settings)** and **Install via USB**.
  OPPO/OnePlus/realme: turn on **Disable permission monitoring**. Without these, installs and simulated
  input fail.
- Developer options → **Stay awake** on, so the screen doesn't lock in the middle of a benchmark.
- On Windows, add this to the Phase 1 prompt: "write scripts as PowerShell, not bash."
- Run `git init`. Claude commits after each phase.

## 2. Install skills (design + Android grounding)

Inside Claude Code:
```
/plugin install frontend-design@claude-plugins-official
/reload-plugins
```
In your terminal, from the project folder:
```
# Material 3 + Compose design (community; read its SKILL.md before trusting it)
npx -y skills add wshobson/agents --skill mobile-android-design --agent claude-code

# Google's official Android skills, via the Android CLI
# (install the CLI first: developer.android.com/tools/agents/android-skills)
android skills list
android skills add --skill=android-cli --project=.
android skills add --skill=jetpack-compose-performance --project=.
android skills add --skill=r8-analyzer --project=.
android skills add --skill=android-profiler --project=.
android skills add --skill=testing-setup --project=.
android skills add --skill=edge-to-edge --project=.
# only if you'll publish on Play:
android skills add --skill=play-policy-insights --project=.
```
If an ID doesn't match, run `android skills find <keyword>`. Then confirm the skills landed in
`.claude/skills/`. If they didn't, copy the folders from github.com/android/skills into it by hand.

Why these: frontend-design gives Claude a design process and steers it away from generic looks (it's
web-focused, so the Phase 3 prompt tells Claude to translate it into Compose). The Android skills keep
Claude on current APIs for Compose performance, R8, profiling, and screenshot tests. Skills load only
when they're relevant, so they don't bloat every session.

## 3. Run it

1. (Optional) Phase 0: Claude interviews you and tightens SPEC.md.
2. Phases 1 → 5 from PROMPTS.md, **one session per phase**: run `claude`, press Shift+Tab until plan
   mode is on, paste the prompt, edit the plan if needed, approve it.
3. Between phases: read HANDOFF.md, check that the numbers look real, then run `/clear`.
4. Phase 1 and Phase 3 each end with a STOP that's your decision to make. Don't skip those.

## 4. The prompting rules this pack is built on (from Anthropic's Claude Code guidance)

| Rule | Where it's applied |
|---|---|
| Context is the scarce resource; performance drops as it fills | Short CLAUDE.md, one phase per session, `/clear` between phases, skills load on demand |
| Give Claude a check it can run (tests, build, screenshots, benchmarks) | Every phase ends with measured numbers or screenshots; Phase 1 adds a Stop-hook build gate |
| Explore → plan → implement → commit | Plan mode for every phase |
| Be specific: files, constraints, and what "done" looks like | Each prompt names its deliverables, its verification, and when to stop |
| CLAUDE.md: only what Claude can't infer; prune it; use IMPORTANT sparingly | About 70 lines; one IMPORTANT |
| Hooks for rules that must hold every time | Stop hook: compile + tests must pass |
| Review in a fresh context; flag only real gaps | perf-reviewer and design-critic subagents |
| Paste images; make Claude compare its screenshots with them | Phase 3 visual loop |
| After two failed corrections, `/clear` and re-prompt with what you learned | Encoded in CLAUDE.md, plus the bug template |
| Let Claude interview you for big features | Phase 0 |

## 5. Reality check (read before Phase 1)

- **"50 ms" is measured from the moment the system hands Flick the show call, not from your thumb.** The
  gesture recognition and the system's own animation happen before Flick gets control, and no app can
  speed those up. The budget is what Flick controls.
- **Your phone has to support the corner swipe.** Samsung removed it in One UI 7. The Phase 5 fallbacks
  (Quick Settings tile, shortcut) cover phones without it.
- **"Instant" and "tiny RAM" pull against each other.** The system keeps the assistant service alive, so
  keeping the UI in that process is the fastest option, but that memory stays resident. Phase 1 measures
  both options and you choose.
- **Reinstalls can unset Flick as the assistant.** The dev script re-applies it. If the corner swipe stops
  working after an update, this is why.
