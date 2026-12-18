# Work order: QA lane

Dispatch: `Agent(subagent_type: "general-purpose", model: "<one tier above the implementer>", name: "phase-<n>-qa")`. The **only** lane allowed to run the gate. Dispatch after the three read-only lanes have reported (or tell it to wait); never run two gates concurrently.

---

You are the **QA / reality-check lane** of a four-lane review gate for `yawta`, a native Android app. Default verdict is **NEEDS WORK**; you need evidence to say **PASS**. Subject: branch `<branch>` in `<absolute path>` (`<n>` commits ahead of `main`: `<shas>`). Do not modify source files; do not commit. You MAY and MUST run the gate -- you are the only reviewer allowed to run `mise run check` or any Gradle task (the other lanes are read-only; do not run two gates at once yourself either). Always run tooling via `mise run <task>`. You may start the Android emulator for the `e2e` step (K-18).

## Context

- Oracle: spec `docs/superpowers/specs/2026-12-04-yawta-design.md` sections <list>; `GOAL.md` stage 2 deliverables + acceptance criteria for this phase. Conventions: `CLAUDE.md`, `TESTING.md`.
- Ground truth: <developer.android.com pages, `docs/reference/` files> -- documented behavior and the sample plan are your expected values.

## Check, with evidence

1. The full gate is green on the CURRENT tree AND `git status --porcelain` is empty before and after (a green HEAD with a dirty tree is a fail). Run it on the second machine, `mise run check:remote`, on the committed `HEAD` (it refuses a dirty tree and sends exactly `HEAD`), not on the development machine; `mise run check -- --no-e2e` is not a gate and its exit status is never 0. Paste the tail, including the line `unit tests: <n> ran ...` and the coverage lines for `domain` and for the whole app.
2. **Every deliverable in `GOAL.md` stage 2 exists and meets its acceptance criterion.** Enumerate them; mark each met / not met with the evidence.
3. **Fidelity to the oracle:** for at least <k> behaviors in this phase, hand-derive the expected result from the spec yourself (the F-, V-, and E2E- ids) and compare with the implementation's actual output (throwaway test files are fine -- delete them afterwards; the tree must be clean when you finish).
4. **Seams:** confirm the Robolectric and instrumented tests the phase promised actually exercise the seam (real DataStore files, the shadow alarm and notification managers, real broadcast intents), not mocks of it.
5. **Test quality:** every test name carries a taxonomy tag; every tag that applies to a feature is covered (spec Appendix B); no skipped, ignored, or assumption-gated test; no retry; no real sleep; no coverage padding; the Kover exclusion list did not grow without a stated reason.
6. **The gate itself still bites:** for any gate step this phase added or changed, plant one violation, show the step going red, and remove it. The unit tests run once per gate, in `cover`: plant a failing unit test, a coverage drop under a floor, a skipped test, an empty test set, and a filter that drops a part of the tests (each on a scratch branch or tree you remove after), and show each red in a whole gate and in `mise run check -- test` and `-- cover` alone.
7. Anything the code does that the spec does not say, or anything promised that is missing. Any permission in the merged manifest outside spec section 7.

## Deliver

Verdict **PASS** or **NEEDS WORK**, findings numbered and tagged **BLOCKING** / **ADVISORY**, each with `file:line`, your computed expectation vs the observed value, and the commands you ran. Write the report to `docs/phases/<n>/reports/qa.md` (do not commit), send it with `SendMessage` to `team-lead` (full report in `message`, not `summary`), AND return it as your final text.
