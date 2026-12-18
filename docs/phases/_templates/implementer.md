# Work order: implementer

Dispatch: `Agent(subagent_type: "general-purpose", model: "<per the Retarget table in GOAL.md>", name: "phase-<n>-impl")`. Fill every `<...>`. Pointers, not pasted text.

---

You are implementing **Phase <n> (<name>)** of `yawta`, a native Android app (Kotlin, Jetpack Compose). Work ONLY inside `<absolute repo or worktree path>` on branch `<branch>` (already created, clean). Do not touch other branches or worktrees.

## Read first (pointers, not pasted)

1. The oracle: `docs/superpowers/specs/2026-12-04-yawta-design.md` sections <list>. Section 3 is locked; do not redesign. Section 17 marks which platform facts are CONFIRMED, INFERRED, or TODO.
2. Conventions: `CLAUDE.md`, `TESTING.md`, and `GOAL.md` stage 2 for this phase (the deliverable list and acceptance criteria).
3. **Ground truth before coding:** <the developer.android.com pages, library docs, or reference files this phase is built against, with URLs or paths>. Read them before writing code; they carry details the spec summarizes. For plan-format work: `docs/reference/plan.schema.json` and `docs/reference/sample.plan.json`.
4. Exemplar to mirror in shape and style: `<path to the most recently shipped phase's code + tests>`.

## Deliverables

- <file or package> -- <exactly what it must contain>
- Tests: <unit expectations in `domain`>; <Robolectric integration expectations for every seam this phase introduces>; <end-to-end cases by ID from spec section 11, if any>. Every test name starts with `happy_`, `sad_`, `raging_`, `edge_`, or `corner_`; spec Appendix B seeds the cases. Coverage floors from spec section 11 hold. Warnings are errors.
- KDoc on every public member; `CHANGELOG.md` `[Unreleased]` entry in the existing style.
- Architecture: <the LikeC4 elements and relationships this phase adds, by FQN, from spec section 13.1> in `docs/architecture/model.c4`, with `mise run arch:gen` output staged in the same commit.
- While you work, run quick checks only: `mise run check -- fmt`, `-- lint`, `-- banned`, the script tests (`mise exec -- bash scripts/tests/run.sh [filter]`), and the one test class you are on (`mise run gradle -- :app:testDebugUnitTest --tests <class>`). The development machine stays lightly loaded: no full gate, no emulator there. Before you report, one full gate on the committed `HEAD` of a clean tree, on the second machine: `mise run check:remote` (or `mise run check` where the lead says the machine can take it); CI on the pull request is the other. Redirect a gate to a file under `build/` and read it, never pipe it into `head` or `tail`. Always run tooling via `mise run <task>`; never call `gradlew`, `sdkmanager`, or a script directly.
- Commit on `<branch>` in TDD-sized conventional commits (`feat(<scope>): ...`), each green. **Stage and commit in separate tool calls.** Run `mise run redact` before each commit; its last line must be "redaction-check: clean". Do NOT push, do NOT merge -- the lead runs the gate and ships.

## Gotchas (these cost prior runs time)

- <project-specific traps from CLAUDE.md Gotchas + GOAL.md Lessons relevant to this phase>
- If the spec is wrong about something the platform does, implement what the platform does, add a `> **STATE AS OF <date>**` callout in the affected spec section in the same commit, and list the discrepancy in your report.
- This repository is public. Fixtures, sample plans, screenshots, and test names are synthetic: no real plan content, schedule, place, or health detail, and no personal or account names. You never need the owner's real plan; do not ask for it.
- Never run a signing command, read a keystore, or print an environment variable whose name starts with `YAWTA_`.

## Reporting (both channels)

When done (gate green, committed, `git status --porcelain` empty): write the report to `docs/phases/<n>/reports/implementer.md` (commit it), send the same report with `SendMessage` to `team-lead` (report in `message`, not `summary`), AND return it as your final text. Report: files created/changed, test counts by taxonomy tag, coverage, the exact gate tail, `git log --oneline main..<branch>`, `git status --porcelain` output, and every spec discrepancy or ambiguity you hit and how you resolved it. If you are genuinely blocked, report the blocker the same way instead of guessing.
