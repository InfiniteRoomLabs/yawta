# Phase 9.1.1 (faster-gate): QA lane report

Saved by the lead from the returned text, since the harness refused the agent its report file. Unchanged except that non-ASCII characters were replaced.


**Verdict: NEEDS WORK.** There are 5 BLOCKING and 13 ADVISORY findings. Each of the four blocking findings of the other lanes is CONFIRMED by a run. The fifth blocking item is mine, escalated from an advisory pair.

All ten fix patches are tested. Combined (01 to 08 and 10), they pass a whole gate on the second machine (517 s, all eight steps, 275 script tests, 808 unit tests, 14 device tests).

## What I ran

- **Remote whole gates through `check:remote`:**
  - the baseline on HEAD;
  - a failing unit test;
  - a filter that drops a third of the classes;
  - a failing device test;
  - an empty test set;
  - the combined patches, twice (the first run found a Linux-only defect in my own patch 04 test, now fixed);
  - one run with the connection dropped;
  - three commits that lie from the far side.
- **Named steps in my own clone on the second machine** (under `/var/tmp`, removed afterwards): coverage drop, empty test set, skip, the filter probes, the deprecation probe and plant, Kover report size, Linux `--no-e2e`, the security lane's command 4 as written, and the stub gate.
- **Here (Windows):** script tests, the lab repositories, and the stub gate. No full gate, no emulator, no long Gradle run.
- **Logs:** `build/qa-9.1.1/logs/`, with remote home paths replaced by `~`.
- **Cleanup, checked:**
  - Second machine: my clone, its mise trust entry, and my temporary files are gone; no gate, Gradle daemon, Kotlin daemon or emulator is running; the shared clone is back on `af6761d` and clean.
  - Development machine: the real repository is clean at `af6761d`, with no `qa/` branch, no stash, and `core.hooksPath` unchanged.

## 1. Baseline

- **Command:** `mise run check:remote`. Tree clean before and after (`git status --porcelain` 0 lines).
- **Result:** exit 0 in 517 s.
  - It sent commit `af6761d3c05f2b11c47a7f4ec1cec127d1db4819`; the far side printed "remote-gate: checked out af6761d3..." and "remote-gate: commit af6761d3... status 0", then "check:remote: the full gate passed on the second machine for commit af6761d3...".
  - The ids match HEAD.
- **Step times:** fmt 14, lint 19, banned 2, test 9, cover 149, build 3, e2e 309, arch 6 (seconds).
- **Counts:**
  - "unit tests: 808 ran in 66 result files, 0 failed, 0 skipped";
  - "e2e: every instrumented test in app/src/androidTest ran and passed (14 tests)";
  - "script tests: 261 ran, 261 passed, 0 failed";
  - coverage: domain 99.2647%, app 99.1887%.
- **Left running afterwards:** nothing (pgrep on the gate, Gradle, emulator and Kotlin patterns).
- **A second green whole gate on HEAD** (security command 4, in my own clone): fmt 7, lint 16, banned 1, test 10, cover 141, build 2, e2e 300, arch 6, "check.sh: all OK".
- **CI:** `check` passed on `af6761d` (pull request #16, 15m31s).

## 2. The gate still bites

| Plant | Run | Result |
|---|---|---|
| Failing unit test | whole gate, `check:remote` | Red in `cover`; `build` never ran. "unit tests: FAILED com.infiniteroomlabs.yawta.domain.QaPlantedFailureTest.happy_a_planted_failure_of_the_qa_lane" with its message and line; "809 ran in 67 result files, 1 FAILED". check:remote exit 1 with the verdict for the sent commit (item 4: a red gate comes back red). |
| Coverage under the floor (two domain test classes removed) | `-- cover` | Exit 1: "Rule 'domain' violated: branches covered percentage is 85.867000, but expected minimum is 90"; 769 ran. |
| Unit test `@Ignore` without an issue link | `-- banned`, `-- test`, `-- cover` | `banned` exit 1, naming `QaPlantedSkipTest.kt:8`. `-- test` and `-- cover` alone both exit 0 with "809 ran ... 1 skipped" (finding 5). |
| Empty test set (`excludeTestsMatching("*")`) | `-- cover`, `-- test` | Both exit 1, "no result file ... no unit test ran". Gradle also failed here ("No tests found for given includes"). |
| Empty test set that Gradle accepts (`isFailOnNoMatchingTests = false`) | whole gate; `-- test` | Whole gate red in `cover`: both floors at 0%, and "no result file". `-- test` alone: "BUILD SUCCESSFUL", then the gate's "no result file", exit 1. |
| Filter dropping half the classes | probe and `-- cover` | ui+data (38 of 66 classes): red, app 65.95% < 85. ui only: red, 71.92%. Every non-happy method: red, domain branches 70.07%. So two half-size filters are caught by a floor (REFUTED for "half"), but see finding 5. |
| Filter dropping a third (alerts+data, 23 classes, 297 tests) plus `@Config(minSdk = 99)` on a test that asserts false | whole gate, `check:remote` | **Green**, exit 0. "unit tests: 511 ran in 43 result files, 0 failed, 0 skipped"; "check.sh: all OK". The minSdk test left no result file at all. Code-review 5 and security 10 are CONFIRMED (finding 5). |
| Real Gradle deprecation: multi-string dependency notation via `dependencies.add(name, mapOf(...))` | `-- cover`, `-- fmt` | `cover` exit 1 with Gradle "BUILD SUCCESSFUL": "cover: deprecations other than Kover's two known ones (warnings are errors): Declaring dependencies using multi-string notation has been deprecated...". `fmt` exit 1. No configuration-cache entry left. |
| Failing device test | whole gate, `check:remote` | Red in `e2e`: "e2e: FAILED com.infiniteroomlabs.yawta.ui.QaPlantedDeviceFailureTest.happy_a_planted_device_failure" with message and line; check:remote exit 1. |
| Dirty tree | `-- banned` (Linux) | "check.sh: banned FAILED (dirty tree)", exit 1. |

The deprecation probe found two other real Gradle 9.9.3 deprecations: `Configuration.isVisible` (not on Kover's list) and `setVisible` (Kover's exact message). `Project.getBuildDir` raises none, which is why the implementer's reflective plant printed nothing.

## 3. `--no-e2e`

The heavy step lists were stubbed with `QA_STEPS`, using HEAD's `gate.sh`; Linux also had a full real run.

- **A passing run:**
  - Through `mise run`, on Windows (stub) and Linux (real): the gate's last line is "check.sh: NOT a full gate: e2e was left out by --no-e2e; every other step passed, and the exit status is 3, never 0", then mise's "[check] ERROR task failed"; exit 3.
  - Through `usage bash` (with `USAGE_SHELL_BASH` on Windows): the same line, exit 3.
- **Refusals:** a single step is refused with exit 2 (`mise run check -- banned --no-e2e`, and `arch` on Linux). `CI=true` or `GITHUB_ACTIONS=true` is refused with exit 2. `CI=` (empty) is not refused.
- **Inherited variables:** through `mise run`, an inherited `usage_no_e2e=true` or `usage_step=banned` is ignored on both systems; the whole run went ahead. Through `usage bash` directly, both are kept (finding 14).
- **Ways to end 0:**
  - A step that calls `exit 0` ends the run 0. Under `--no-e2e` the last line reads "the run FAILED (exit status 0)". In a full run there is no "all OK", e2e never runs, and the dirty-tree check is skipped.
  - A step that fails with 3 under `--no-e2e` prints "every other step passed", exit 3.
  - No real step does either today (finding 7). Ctrl-C was not sent; a signal can only end the run non-zero.
  - `--no-e2e=false` still leaves e2e out (exit 3, fails closed).

## 4. `check:remote`

- **Refusals and failures:**
  - Dirty tree (one untracked file): exit 2, "the working tree is dirty ... (nothing was sent)".
  - No settings: exit 2, "the second machine is not configured".
  - Made-up host out of reach: exit 3, "out of reach, or the connection broke".
  - A host starting with a dash, or a directory with a space or `~`: exit 2.
  - An unknown flag: usage error, exit 1.
- **Sends exactly HEAD:** every run printed the same id on both sides, and the remote clone's `rev-parse HEAD` matched.
- **A second run during a gate:** refused with exit 2, listing the running ids. R6 was not disturbed. The bundle is still sent before the refusal.
- **Dropped connection:** finding 8.
- **Lying far side:** finding 11.
- **Security lane command 2:** forwardx11 no, permitlocalcommand no, stricthostkeychecking ask, forwardagent no. The SendEnv/SetEnv/forward count is 0.
- **Security lane command 3, as written:** "check.sh: all OK", status 0. Then untrusted and removed. The shared clone there holds 0 local mise files.

## 5. `mise run kpi`

- **Against the real database:** exit 0 in 4 s. Phase labels and numbers only, no issue text.
  - Rows 1 to 9.1 show 0+0 in every lane.
  - 9.1.1 shows "in_progress 0.1" days, with no `*`: a claim does set `started_at`.
  - `started_at` 02:42:35Z against `NOW()` 06:31Z gives 3 whole hours, rounded to 0.1, consistent with a UTC `NOW()`.
- **Failing `bd` stub first on PATH, printing a made-up address and server name:** exit 1, and kpi repeats that line. The security lane's count is 1 (finding 12).

## 6. Redaction check and git hooks

All in throwaway repositories with made-up terms, a resolver of my own, and fake `uv` and `mise`. The real resolver was never read, run or traced by hand.

- **The four GOAL plants are refused:**
  - a staged file: "possible leak in leak.txt (term #0)";
  - a commit message: "(term #1)";
  - an earlier commit of a push: "notes.txt (term #3)", and the remote did not move;
  - a file name: "a file or directory name (term #4)", both staged and on push.
- **Code-review finding 1 cases (a) to (d):** all "clean" and pushed today. All refused with patch 01 (finding 1).
- **Through the real `mise`:**
  - the commit-msg path resolves from the root, from a subdirectory, and in `.worktrees/` and outside worktrees (git passes an absolute path there);
  - `git commit -- file` and `git commit -a` are read through `GIT_INDEX_FILE`.
  - All refused. Code-review item 4 and security extra plants (a) and (b) hold.
- **Ref names:** a branch or tag named with a term is pushed unread (finding 6).
- **Security finding 1 and finding 2:** see findings 2 and 3.
- **Security lane command 6:** `mise run redact -- --commits main..phase-9.1.1/faster-gate` gives "redaction-check: clean (commits: 14, file versions: 46)". The combined patched check gives the same clean result on that range with the real list, so patches 01 and 03 add no false hit and accept the real list.

## 7. Script tests

| Machine | Result | Time |
|---|---|---|
| Windows, HEAD | 261 ran, 261 passed | 86 s |
| Linux (clone), HEAD | 261 ran, 261 passed | 9 s |
| Windows, combined patches | 275 ran, 275 passed | 95 s |
| Linux, combined patches | 275 ran, 275 passed | 10 s |

## 8. Tired-person cases

- `mise run check -- tset`: exit 2, "unknown step: tset".
- `mise run check -- e2e e2e` and `mise run kpi -- --phse 9.1.1`: "unexpected word", exit 1.
- `mise run kpi -- --phase 99`: an empty table, exit 0.
- `mise run check --no-e2e` without `--` behaves like the form with it.
- `--log README.md`: see finding 10.
- **A path with a space:** the gate, check-remote and hooks script tests pass (34, 23, 12), `banned` passes, `check:remote` reaches ssh, and the hooks refuse and pass correctly.

## Deliverables (GOAL stage 2)

| Deliverable | Status |
|---|---|
| Unit tests once per full gate, with coverage | Met (baseline). See finding 5. |
| Parallel processes | Met. Coverage is identical with 1 and 2 processes. Six full 808-test runs at 2 processes passed without a flake. |
| `check:remote` | Met. Advisories 8 to 11. |
| `--no-e2e` | Met. Advisory 7. |
| Docs say which run belongs where | Met, but three doc claims are wrong: `qa.md:21`, `CLAUDE.md:213`, `CLAUDE.md:215`. |
| `kpi` | Met, except the past finding counts (finding 4). |
| Changelog | Met: 14 entries under `[Unreleased]`, no tag. |
| Acceptance | CI green, remote gate green. The Windows "after" time is missing (finding 4). |

## Findings

**1. BLOCKING. Code-review 1: CONFIRMED.**
- Where: `scripts/redaction-check.sh:146-166` (names come only from `git rev-list --objects` at line 153).
- Evidence: at HEAD, each of these gives `--commits HEAD~1..HEAD` "clean (commits: 1, file versions: 0)" and a push that goes through:
  - (a) a rename to `qamadeuplast91.md`;
  - (b) a new empty file of that name;
  - (c) a directory moved to that name;
  - (d) the second of two identical new files (here "file versions: 1").
- With patch 01, each is "possible leak in a file or directory name (term #4)", status 1, and the push is refused. Every other lab case is unchanged.

**2. BLOCKING. Security 1: CONFIRMED, and the proposed fix needs one change.**
- Where: `scripts/hooks-install.sh:31`, `:56`; `CLAUDE.md:213` and `hooks-install.sh:16-17` (the copies claim is wrong).
- Evidence: the lane's command 1, as written, lists `.git/post-checkout-ran`.
- The lane's fix as written (copies, `core.hooksPath` unset): the marker is not written, and a staged term is still refused. But with a global `core.hooksPath` set (the script-test runner sets one, and so do some machines), the copies never run: the commit with a term went through, status 0.
- Patch 04 instead writes the local `core.hooksPath` as the absolute path of the git directory's hooks.
- Its new test fails against HEAD's installer, with all three markers written. The test: a branch adds `post-checkout`, `reference-transaction` and `post-commit`; then switch, fetch and commit.
- With patch 04: 13 hooks tests and 38 redaction tests pass on Windows and Linux.

**3. BLOCKING. Security 2 / code-review 3: CONFIRMED.**
- Where: `scripts/redaction-check.sh:68-79`.
- Evidence: a commit with a staged term goes through (HEAD moved) when the configured resolver:
  - names no file ("term list not configured");
  - prints nothing, or one blank CR LF line ("no redaction terms configured");
  - prints only a `==>` label ("clean").
- A failing resolver does stop the commit, but with status 1 and no message from the check.
- Patch 03 makes each of these "not clean", exit 2. It adds an optional `REDACTION_TERMS_MIN` and six tests. The patched check accepts the real list.

**4. BLOCKING (process). Code-review 2: CONFIRMED.**
- Where: `GOAL.md:20`, `:22`.
- Evidence: `kpi` shows 0+0 in every lane for Phases 1 to 9.1, with no metadata.
- No Windows "after" gate time exists. This lane may not run one here, so it stays open for the lead: a quiet-time Windows gate, or a written waiver.

**5. BLOCKING (QA, escalated from code-review 5 / security 10, which are CONFIRMED).**
- Where: `scripts/lib/gate.sh:109-113`; `docs/phases/_templates/qa.md:21`.
- The unit step passes runs that left tests out:
  - A whole gate went green with 297 of 808 unit tests filtered out (every alerts and data test). In the same run, a test that asserts false under `@Config(minSdk = 99)` never ran and was not counted as skipped (code-review item 6: Robolectric reports nothing).
  - `-- test` and `-- cover` alone pass a skipped test, contrary to `qa.md:21`.
  - The floors caught the two half-size filters I tried, but not a third.
- Why blocking: TESTING.md's "no skipped tests" is "enforced by tooling", and `e2e` already holds the device tests to "every test in the sources ran".
- Patch 06 fails on any skip (naming it) and compares the results with the `@Test` functions under `app/src/test`. Tested results:
  - on HEAD: "808 ran in 66 result files, 0 failed, 0 skipped, every test of app/src/test" (no false positive);
  - on the one-third plant: red, "511 ran ... but 298 tests of the sources did not run";
  - on the skip plant, `-- test`: red, "SKIPPED ...QaPlantedSkipTest.happy_a_planted_skip".

**6. ADVISORY. Code-review 4 / security 4: CONFIRMED.**
- Where: `scripts/redaction-check.sh:173`.
- Evidence: a branch `qamadeupmiddle91` and a tag `qamadeupafter91` are pushed with "clean".
- Patch 02 refuses both: "possible leak in a branch or tag name the push publishes".

**7. ADVISORY. Code-review 6 / security 10 (exit 0): CONFIRMED with stub steps.**
- Where: `scripts/lib/gate.sh:16-23`, `:52`, `:79-80`.
- Evidence: see section 3. No real step exits 0 or fails with 3 today.
- Patch 07 sets the EXIT trap always. A status of 0 or 3 now needs the driver's own last line, and a step that fails with 3 ends 1.
- Its two tests fail against HEAD. Through the real `mise`, the stub cases end 1 and a plain no-e2e pass still ends 3.

**8. ADVISORY. Code-review 7: CONFIRMED.**
- Where: `scripts/lib/remote-gate.sh:121-124`; `CLAUDE.md:215`; the case `test_raging_check_remote_stops_the_gate_there_when_the_connection_ends`.
- Evidence: I killed my own ssh client as `cover` began.
  - `check:remote` exited 3 at once ("the connection broke ... no verdict").
  - On the far side, the gate and its Gradle daemon ran on for about 2.5 minutes (the rest of `cover`, whose output goes to a file).
  - Everything was gone at the next 20-second look, and the cleanup had run (the daemon was stopped). Nothing was left.
- No trap fired; the run died at its next write. A silent drop (no FIN) was not tested.
- Fix: say so in the docs, or add the lane's timeout or watchdog.

**9. ADVISORY. Code-review 8d's proposed fix: REFUTED as written.**
- Where: `scripts/check-remote.sh:69`.
- `printf '\nremote_gate_main\nexit 3\n'` puts `exit 3\n` where the far side expects the bundle. Every run test was refused with "base64: invalid input".
- The tested form, in patch 08: `remote_gate_main; exit 3` on one line. bash reads the whole line before it runs it.

**10. ADVISORY. Code-review 8a-c and security 6, 7 and 8 (check:remote): CONFIRMED where run.**
- Where: `scripts/check-remote.sh:64-65`, `:78-79`, `:105`; `scripts/lib/remote-gate.sh:39`, `:136-144`.
- Evidence:
  - `--log README.md` overwrote a tracked file with ssh's output and left the tree dirty. In a real run it would hold the remote paths.
  - ssh's own error line names the host (shown with a made-up one).
  - A local `[tasks.check]` replaces the gate (security lane command 3).
  - HEAD's own test shows a dirty clone checked out before it is refused (exit 4).
- 8a (`pgrep` with no `-u`) and 8c (local failures exit 1) were read, not run.
- Patch 08 covers 8a to 8d, an ignored-only `--log`, ssh forwarding off, setting and secret variables kept from ssh, refusal of a clone with a local mise file, and "all OK" required on the line right before the verdict.
- 27 tests pass, and 5 of them fail against HEAD. The whole gate with the patches passed against the real machine.

**11. ADVISORY. Security 6 / B (what the far side can make us believe): CONFIRMED.**
- Evidence: three of my own commits changed only `remote_gate_main`:
  - a verdict for another commit: exit 4;
  - a cut-off log: exit 3;
  - the right verdict line and "check.sh: all OK" with no gate run: "the full gate passed", exit 0, in seconds.
- This is documented. CI's `check` stays the independent look.

**12. ADVISORY. Security 9 / code-review 9c: CONFIRMED.**
- Where: `scripts/kpi.sh:45-46`.
- Evidence: section 5.
- Patch 05 prints a fixed message with 0 address-shaped lines. Its changed test fails against HEAD.

**13. ADVISORY. Security 5: CONFIRMED for the trace.**
- Where: `scripts/redaction-check.sh:33`, `:75`.
- Evidence: an exported `SHELLOPTS=xtrace` printed 23 lines naming the made-up terms.
- Patch 10 adds `set +x`; its test fails against HEAD.
- A bash prefix assignment cannot set `SHELLOPTS` (bash treats it as read-only), so the test starts the check through `env`.
- The process-list exposure was not tested.

**14. ADVISORY. Security lane command 4: REFUTED for `mise run`.**
- Where: `scripts/check.sh:9-10`; `CLAUDE.md:205`.
- Evidence: through `mise run`, an inherited `usage_*` is ignored on both systems. As written, on the second machine, all eight steps ran, "check.sh: all OK", status 0.
- Through `usage bash` directly, `usage_step=banned` ran only `banned` ("banned OK", exit 0). Only the script tests start scripts that way, and `run.sh` removes `usage_*`.
- On this desktop, the command as written would have started a full gate, so it was not run here.

**15. ADVISORY (tired person).**
- Where: `scripts/kpi.sh:154`.
- `kpi --phase <typo>` prints an empty table with exit 0. It should say there is no such phase, and fail.

**16. ADVISORY (kpi days).**
- The phase issues of Phases 0 to 9.1 were filed later, so their "days" (`0.0*`, `4.0*`) measure creation to close of those issues, not the phase.

**17. ADVISORY. Simplification lane: tested.**
- Patch 09 (findings 1, 2, 3, 5, 9, 10): 261 script tests pass and shellcheck reports 0 findings.
- Its shared e2e failure printer prints byte for byte what HEAD's prints, on the real failing-device result file and on a file name with spaces and parentheses.
- Overlaps:
  - patch 06 changes `unit_tests_read`, which patch 09 removes; fold 06's `app/src/test` argument into `gate_unit_verdict`;
  - simplify 8 (remove `--log`) is the alternative to patch 08's refusal;
  - simplify 34 is overruled by code-review 8b in patch 08: the clone's HEAD no longer moves, and the case changes from exit 4 to 2.

**18. ADVISORY (machine state, not mine, left untouched).**
- An idle Gradle daemon has been running on the development machine since 2026-12-17 22:49, holding about 2.3 GB.
- Three mise trust entries from earlier QA lanes remain in the trust store.

## Patches left in `build/qa-9.1.1/patches/`

All apply to HEAD with `git apply --check`.

| File | What it proved |
|---|---|
| `00-all-patches-combined-01-08-10.patch` | 01 to 08 and 10 together: 275 script tests and shellcheck 0 on Windows and Linux; a whole remote gate green in 517 s through the patched `check:remote` ("808 ran ... every test of app/src/test"). |
| `01-redaction-names-from-diffs.patch` | Code-review 1 cases (a) to (d) refused under `--commits` and on push; clean on the real branch with the real list. |
| `02-redaction-pushed-ref-names.patch` | A branch or tag named with a term is refused on push. |
| `03-redaction-broken-term-list-not-clean.patch` | A missing, failing, empty, blank or label-only term list is "not clean" (exit 2); optional `REDACTION_TERMS_MIN`; six tests. |
| `04-hooks-copies-in-git-dir.patch` | Branch hooks (post-checkout, reference-transaction, post-commit) never run; the copies still check commits, even with a global `core.hooksPath`; `--check` reports a stale copy; the attack test fails on HEAD. |
| `05-kpi-no-bd-error-text.patch` | kpi never repeats `bd`'s error text (0 address-shaped lines); the changed test fails on HEAD. |
| `06-unit-tests-skip-and-sources.patch` | A skip, or a test of the sources missing from the results, is red; no false positive on HEAD's 808 tests. |
| `07-gate-ends-only-on-its-last-line.patch` | A step's early `exit 0` or a failure with 3 can no longer end the run as a pass; two new tests fail on HEAD. |
| `08-check-remote-hardening.patch` | Code-review 8a-d (8d in its working one-line form) and security 6, 7 and 8; 27 tests; 5 fail on HEAD; whole remote gate green. |
| `09-simplify-code-findings.patch` | Simplify 1, 2, 3, 5, 9 and 10 change no behaviour (261 tests; the device-failure printer output is identical). |
| `10-redaction-no-trace-of-terms.patch` | An inherited xtrace prints no term; the test fails on HEAD. |
| `plants/plant-failing-unit-test.patch` | Whole gate red in `cover`, test named; check:remote exit 1. |
| `plants/plant-coverage-drop.patch` | `cover` red on the domain branch floor (85.867 < 90). |
| `plants/plant-empty-test-set.patch` | `-- cover` and `-- test` red, "no result file". |
| `plants/plant-empty-test-set-quiet.patch` | Gradle green, gate red: whole gate in `cover`, and `-- test` alone. |
| `plants/plant-skip-no-link.patch` | `banned` red; `-- test` and `-- cover` alone green (finding 5). |
| `plants/plant-filter-half.patch` | Dropping ui+data is caught by the app floor (65.95%); the minSdk test leaves no result. |
| `plants/plant-filter-probe.patch` | Three filters measured: two caught by a floor, alerts+data not. |
| `plants/plant-filter-third.patch` | Whole gate green with 511 of 808 tests and a never-run failing test (finding 5). |
| `plants/plant-deprecation.patch` | `cover` red on a real Gradle deprecation while Gradle says BUILD SUCCESSFUL. |
| `plants/plant-deprecation-probe.patch` | Which reflective calls raise real deprecations in Gradle 9.9.3 (`isVisible`, `setVisible`, multi-string; not `getBuildDir`). |
| `plants/plant-failing-device-test.patch` | Whole gate red in `e2e`, test named; check:remote exit 1. |
| `plants/plant-far-side-other-commit.patch` | check:remote exit 4 on a verdict for another commit. |
| `plants/plant-far-side-cut-log.patch` | check:remote exit 3 on a cut-off log. |
| `plants/plant-far-side-false-pass.patch` | A lying far side gets "the full gate passed" (finding 11). |
| `plants/stub-gate-steps-from-QA_STEPS.patch` | The stub gate behind the section 3 cases (inherited variables, early `exit 0`, status 3), on Windows and Linux. |
