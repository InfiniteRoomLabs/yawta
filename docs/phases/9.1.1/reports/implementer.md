# Phase 9.1.1 (faster-gate) -- implementer report

The tree is clean, `d77f0b0` is pushed, CI is green on it, and the full gate on the second machine is green on it too. Three things are open: the Windows gate time was not measured, no per-phase finding counts were filed from the old reports, and a unit test flaked once in the five parallel runs. Branch `phase-9.1.1/faster-gate`, draft PR #16.

Saved by the lead from the returned text, since the harness refused the agent its report file. Unchanged except that non-ASCII characters were replaced.


## What I built

**A. Unit tests once per full gate, with coverage.**
- `cover` now runs `:app:testDebugUnitTest --rerun` itself under the Kover agent, after deleting the old result files.
- `test` in a whole gate runs the script tests and says the unit tests follow in `cover`.
- `check -- test` alone still runs them without coverage.
- `scripts/lib/gate.sh` then requires two things. The Gradle log must show the task executing, not `UP-TO-DATE`, `FROM-CACHE`, `SKIPPED` or `NO-SOURCE`. The result files must hold at least one test and no failure; a failure is named with its message.
- 808 unit tests, unchanged. Script tests went from 203 to 261.

**B. Parallel test processes.**
- The rule is `maxParallelForks = 2` in `app/build.gradle.kts`. `-Pyawta.testForks=N` overrides it.
- Kover, Gradle and Robolectric sources, timings and memory are recorded in a `STATE AS OF 2026-12-17` callout in spec section 10.
- Kover does not run tests; it adds a `-javaagent` to every `Test` task as a task input. That is why `test` and `cover` each ran all 808.
- The Kover agent appends to its report file by default, so parallel forks are supported by design.

| Processes | Second machine (Linux, 8 threads) | Workers' memory peak |
|---|---|---|
| 1 | 191 s | 1.4 GB |
| 2 | 141 s | 2.6 GB |
| 3 | 151 s | 3.8 GB |
| 4 | 170 s | 4.6 GB |

On the Windows machine, 1 process took 267 s and 2 took 225 s.

**C. `mise run check:remote`.** Exit statuses: 0 passed, 1 the gate failed there, 2 not run, 3 out of reach or no verdict, 4 the wrong commit arrived.
- It sends exactly the committed HEAD as a git bundle through `ssh <host> bash -s` and refuses a dirty tree.
- It runs `nice -n 19 ionice -c 3 mise run check` there and stops the Gradle daemon and any Kotlin daemon or emulator it started, by process id.
- It trusts a pass only if the remote prints a verdict naming the commit sent with status 0, and the gate's own `check.sh: all OK` is in the log.
- Host and directory are `GATE_REMOTE_HOST` and `GATE_REMOTE_DIR` in `mise.local.toml`. Without them, or with the host unreachable, it says so and fails (both checked live).
- 23 script tests run it against a fake `ssh`.

**D. `mise run check -- --no-e2e`.**
- Its last line says NOT a full gate and the exit status is 3, never 0.
- It is refused with a single step, and where `CI` or `GITHUB_ACTIONS` is set.
- A test reads `ci.yml` and `release.yml` for the flag and checks that every gate line is exactly `mise run check`.
- Live on the second machine: all steps ran, e2e skipped, exit 3. Through mise, mise adds its own `[check] ERROR task failed` after the gate's last line; the docs say so.

**E. `mise run kpi`.**
- It reads through `bd sql --csv` with SELECT only, writes nothing, and prints ids, labels and numbers, no issue text.
- Output on the real database works: 15 phase rows plus a `(none)` row, and the owner line (7 waiting, oldest 8 days).
- The fake `bd` fails any call that is not one SELECT. 10 tests; never run by the gate or CI.
- To count a gate-red issue for a phase it now needs a `found:<phase>` label (or a `discovered-from` dependency). I added that sentence to the `CLAUDE.md` finding conventions. The two existing gate-red issues have neither, so they show under `(none)`.

**F. Beads.**
- 19 issues got the full text of the open rows via `bd update --append-notes` with `--actor implementer-9.1.1`. No issue was created or closed.
- `docs/progress.md` now has a short pointer instead of the table and the owner list.
- The `GOAL.md` Proposed table is empty. I also changed its intro sentence, because it said a row was below.
- I judged the rows into Phases 3 to 9 done, as `progress.md` itself said. Rows 93 and 97 (Phase 5 and 6 simplifications) are not clearly done, so I copied them into `yawta-3f14ecc8.7`.

**G. Docs.** `CLAUDE.md`, `TESTING.md`, `README.md`, `AGENTS.md`, the implementer and QA work orders, and the `[Unreleased]` changelog say which run belongs where. New gotchas are in `CLAUDE.md`.

## Gate times on the second machine

| Run | Total | Notes |
|---|---|---|
| Before (`bb067c6`, measured today) | 657 s | `test` 144 s, `cover` 174 s, `lint` 16 s on warm caches |
| After, first run | 662 s | cold caches after the build file changed |
| After, `ab6faff` | 582 s | |
| After, `2da4809` | 517 s | `test` 9 s, `cover` 149 s |
| After, `d77f0b0` (last commit) | 517 s | `fmt` 19, `lint` 27, `test` 10, `cover` 147, `build` 4, `e2e` 298, `arch` 6 |

- The two unit-test steps together went from 318 s to about 157 s.
- Windows before was 986 s (the lead's figure). I did not run a full gate there as instructed, so there is no measured Windows after. My estimate is about 660 s.
- CI on `d77f0b0`: `check` took 12m17s and passed; the Dependency metadata job passed too.

## Verification on the second machine

I ran each plant on the second machine and removed it afterwards.

| Plant | Result |
|---|---|
| Failing unit test, whole gate | Stopped in `cover`, `build` never ran; it printed `unit tests: FAILED ...PlantedFailureTest.happy_a_planted_failure` and `809 ran ... 1 FAILED` |
| Same failing test, `check -- test` alone | Same naming, exit 1 |
| Coverage floor raised to 100 | `Rule ... violated: lines covered percentage is 99.188700, but expected minimum is 100` |
| Every test class excluded, `cover` | `no result file under app/build/test-results/testDebugUnitTest, so no unit test ran` (plus the Kover floors failing at 0%) |
| Same exclusion, `check -- test` alone | Gradle said BUILD SUCCESSFUL; the gate said `Gradle did not run :app:testDebugUnitTest...`, exit 1 |
| A deprecation line raised while the unit tests run | `cover: deprecations other than Kover's two known ones (warnings are errors)` |
| `@Ignore` without an issue link | `banned` red (run locally) |

Two caveats on the plants:
- My first real-Gradle deprecation plant, `Project.getBuildDir` through reflection, logged nothing, so it proves nothing. The deprecation plant above is a simulated log line, not a real Gradle deprecation.
- A skipped test that carries an issue link is still allowed, as the green rule says; the step only reports the skipped count.

## Decisions
- Gate step names are unchanged; a whole gate moves the unit run into `cover`.
- Each step now prints `check.sh: step <name> took N s`.
- A failure under `check -- test` alone is now named from the result files as well (a small fix beyond the brief).
- The remote side is sent as the script of `bash -s`, because the login shell there is fish.
- Scripts under test get fakes for `ssh` and `bd`, and the guard now also checks that those two are the fakes.

## Open points
1. **A unit test flaked once.** In the five default runs, 4 passed and 1 failed `ReminderReceiverTest.corner_an_import_while_a_timer_runs_and_a_reminder_is_pending_moves_only_the_reminder` ("timed out" in `settle`, line 310).
   - The test read the real clock twice and expected exactly an hour between the two readings, which fails when they fall in different minutes.
   - I changed it to take one reading. That race fits the failure but I did not see it cause it, because the next run overwrote the result files.
   - The class alone, 15 times in one process, never failed. No test failed for sharing state in the 8 runs with two or more processes.
2. **Past-phase finding counts are not filed.** The 40 reports for Phases 1 to 9.1 use different heading formats: the simplify reports have no blocking or advisory severity, and Phases 3, 7, 8 and 9 differ in the other lanes. A reliable count needs a manual read of each. `kpi` already reads `{"findings": {"code_review": {"blocking": n, "advisory": n}, ...}}` from a phase issue's metadata, so filing them later needs no code change.
3. **Dropped without an issue:**
   - The `.worktrees` note: a QA lane may have removed it.
   - The accepted commit-identity bullet.
   - The "Done on 2026-12-17" bullet.
4. **CI red once, then green.** The first CI run on `2da4809` failed in `fmt`: "Plugin ... kotlin.plugin.compose 2.5.0 was not found", with no 429 in that job's log. The sibling Dependency metadata job logged a 429 in the same minute. I did not re-run it; the next push's run was green.
5. **First CI run slow.** The first CI run after my `app/build.gradle.kts` change took 15m50s against 8m9s before, probably because the managed-device cache key includes that file. The later runs took 12m17s.
6. **Not-tested paths.** `check:remote` cannot detect a second machine that lies; it checks the verdict names this commit and `all OK` is in the log, and CI's `check` is the independent look. The signal-handling script test ran only on Windows Git Bash here; the Linux CI run passed it.
7. **No processes left.** There is no Gradle daemon, Kotlin daemon or emulator on either machine. The second machine's clone is clean at `d77f0b0`.

## Commits (`main..HEAD`, 11)
`ff506b3` gate (unit tests once, forks, `--no-e2e`); `91a8b1a` `check:remote`; `2f2ff7d` `kpi`; `d3b1d61` beads copy; `29fccf6` step times; `318bcaa` naming failures under `test` alone; `c0e67e8` the clock-reading test fix; `ab6faff` docs; `7bc757c` `check:remote` message and tilde fix; `2da4809` spec callout; `d77f0b0` mise note.

`.github/` is untouched.

Key files:
- `scripts/check.sh`
- `scripts/lib/gate.sh`
- `scripts/check-remote.sh`
- `scripts/lib/remote-gate.sh`
- `scripts/kpi.sh`
- `scripts/tests/cases/{gate,check-remote,kpi}.sh`
- `docs/superpowers/specs/2026-12-04-yawta-design.md`
