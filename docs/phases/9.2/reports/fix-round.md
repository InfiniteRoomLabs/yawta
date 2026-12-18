# Phase 9.2 (emulator-manual-tests) -- fix-round report

The fix commit `359fbe7` is on `phase-9.2/emulator-manual-tests` and pushed; it is the only commit added, and the tree is clean. The remote gate, `mt:reboot`, `mt:update` and CI are all green.

Saved by the lead from the returned text, since the harness refused the agent its report file. Unchanged except that non-ASCII characters were replaced.


## Verification
- **Script tests:** 359 ran, 359 passed here (Windows, 212 s), and 359 passed on the second machine (22 s).
- **Quick checks:** shellcheck had 0 findings in 54 scripts. `fmt` and `banned` were clean; the only failure was the dirty-tree line, before the commit.
- **`check:remote` on `359fbe7`:** exit 0, "all OK", about 540 s in total.
  - Step times: fmt 16, lint 39, banned 1, test 22, cover 146, build 3, e2e 307, arch 6 seconds.
  - Counts: 359 script tests, 808 unit tests in 66 result files (0 failed, 0 skipped), 17 device tests.
  - This compiled and ran the device-test changes (b, e, f and patch 05).
- **`mt:reboot -- --no-record`:** PASS, 8 steps, against a hand-booted emulator on the second machine. It ran from here through a loopback-only tunnel with `ExitOnForwardFailure=yes`. `rearmed` read "the boot completed broadcast reached the app's receiver". `posted` read 0 seconds after the reminder's time.
- **`mt:update -- --no-record`:** PASS, 10 steps (v0.7.0 to v0.7.1), through the same tunnel with the recipe from the patched `CLAUDE.md`.
- **Left behind:** I stopped the tunnel by process id and sent `adb emu kill`. I then checked that no emulator or Gradle process was left, no adb device was listed, and the second machine's clone was clean. I left no clone, mise trust entry or temporary log.
- **CI:** the `check` run (50317989417) on `359fbe7` is green, in 8 min 3 s. I saw none of the known flakes.

## Findings

| Finding | Status | How, and the test that proves it |
|---|---|---|
| QA 1 (device values are data) | FIXED | Combined patch 01. Five "raging" tests in `cases/mt-reboot.sh`. |
| QA 2 (release rules contradict) | FIXED | Patch 06 corrects `TESTING.md`. Docs only, no test. |
| QA 3 (app guard fails open) | FIXED | Patch 02, with the fake `adb` now replacing like the platform. The guard and `-R` install tests prove it. |
| QA 4 (E2E-11 cannot tell the picked file) | FIXED | Patch 05, device-run: green in the full gate. QA saw it go red with the import reading the sample. |
| QA 5 (`rearmed` cannot tell what set the alarm) | FIXED | Patch 12. Its two tests, plus the real `mt:reboot` PASS above. |
| QA 6 (scripts take a gate's emulator) | FIXED | New `dev_exclusive` in `scripts/lib/device.sh`. Details below. |
| QA 7 (device-test waits do not say what they waited for) | FIXED | New `waitUntilNamed` in `e2e/Waits.kt`. Details below. |
| QA 8 (security lane's immutability check would refuse v0.7.0) | FIXED | Patch 03 uses the `isDraft or isPrerelease` form. Its tests, plus `mt:update` PASS. |
| QA 9 (`usage` argument errors exit 1, headers say 2) | FIXED | Both script headers and `TESTING.md` now say what happens. Comments only. |
| QA 10 (killed emulator gives a FAIL that says less than a PASS) | FIXED | Patch 10 plus a new `FAIL  error ...` line. Details below. |
| QA 11 (stale crash, leaked scratch directory, `--to` alone) | FIXED | Patch 08. Its 4 tests. |
| QA 12 (claims stronger than the code) | FIXED | Patch 09, then my own pass (item h below). |
| QA 13 (tunnel recipe falls back silently) | FIXED | Patch 04. Its test. |
| QA 14 (grace test never reaches its branch) | FIXED | Patch 07. |
| QA 15 (`check.sh` e2e guard fails open) | NOT FIXED | Out of scope: I did not touch `scripts/check.sh`. Please file it. |
| QA 16 (real maker prefix in a phone serial) | FIXED | Patch 11. |
| Code-review 4 (device with more than one share target) | NOT FIXED | Out of scope for this round. Please file it. |
| Simplify 7 to 18 | NOT FIXED | QA did not test them beyond 1 to 6. Please file them. |

- **QA 6 (busy check):**
  - A gate or a Gradle daemon is found with `pgrep`, matching the patterns of `remote-gate.sh`. Another run of either script is found with a lock directory `yawta-device-scripts.lock` holding the process id; a stale lock is taken over.
  - The scripts refuse with exit 2 before touching the device. The new `fakes/pgrep` and 7 new tests prove it: gate, daemon, live lock, stale lock, lock released on failure, and the same for `mt:update`.
  - `TESTING.md` and `CLAUDE.md` say so.
  - **Gap:** Git Bash on Windows has no `pgrep`, so there the script prints one line saying it cannot see a gate and goes on. The lock still holds there. That "no pgrep" branch has no test, because the fake `pgrep` is on `PATH` in every script test. Both real runs above (from Windows) printed that line.
  - The check sees only the machine the script runs on. Through a tunnel it cannot see a gate on the second machine; `TESTING.md` says to look there first.
- **QA 7 (named waits):** I could not check whether the pinned Compose test API's `waitUntil` takes a description, because no `ui-test` jar was in the local caches. So I used the wrapper: `Waits.kt` throws an `AssertionError("waited N ms for the text \"X\" to show")` with the Compose exception as its cause. It is used in both test classes, and the wait in `PlanPickerTest` and the one in `FilesShareTest` for the stored plan are named too. It compiled and ran green in the gate, but no test makes it fire. That path is unproven.
- **QA 10 (FAIL line):** the error-trap end now prints `FAIL  error     a command failed (the lines above name where)`, in `dev_outcome` through a new `dev_failed_at`. The clean-up failures print one too. The test is `test_raging_a_run_that_a_failed_command_ended_prints_a_fail_line`.

## The rest of your list
- **Simplification 1 to 5 (e):**
  - `PlanPickerTest.startApp` now calls `TrackingFiles.launch()`.
  - The dead `runCatching` and the dead `step_names`, `due_s` and `session_start` state are gone. The two unread fake files (`granted`, `seeded`) were left in the fake `adb`; I did not remove them, and the list-item 3 cleanup is therefore only partly done.
  - The `device.sh` header and the `sums` comment are fixed.
  - The two `finish` handlers are now one `dev_finish` in `device.sh`; each script keeps a short `finish` and a `results_line`. Every message text and exit status the tests assert is kept (359 pass). The patched code did not fight it.
- **Security 5 (f):** `DownloadFiles` inserts with `IS_PENDING` = 1, writes, clears it, and deletes the row on `IOException` or `IllegalStateException`. `TESTING.md` says a killed run can leave `yawta-e2e-*.json`. No test makes a write fail, so only the success path is run.
- **Code-review 10 (g):** `MT-005.md` now lists, per step, what `PlanPickerTest` and `FilesShareTest` do and where they differ from the manual steps.
- **Code-review 11 (g):** the spec's end-to-end cap is "keep this list at thirteen or fewer", with a `> **STATE AS OF 2026-12-18**` callout saying the cap was ten and a fourteenth case needs the owner's approval.
- **0.7.2 changelog (h):**
  - `mise run changelog:section -- 0.7.2` exits 0, and `[Unreleased]` is empty.
  - I reread every line against the code. "On time" became "within two minutes of its time". The `mt:reboot` refusal line now lists another user's copy, a device that is still booting, a busy machine, and that a FAIL line names its step.
  - `mt:update` now says published releases only, and that `--debug-apk` has been run only against the fake `adb` (QA did not run it on a device).
- **Gotchas (i):** `CLAUDE.md` has four new entries: device values are data; `pm path` is current user only and empty while booting; `adb install` replaces without `-r`; and the new busy-machine refusal.

## Anything new
- **Lead item for a later round:** nothing checks that `waitUntilNamed` or the `IS_PENDING` failure path fire. If you want them proven, that is a separate device-test addition.
- **Open question:** `dev_exclusive` refuses on any Gradle daemon of this user, a gate's or not, because the two cannot be told apart. This matches `check:remote`. It will refuse while an idle daemon from earlier work exists on the second machine, so a run there may need `gradlew --stop` first.

The full-gate log is `build/gate/fix92.log` (it holds the second machine's paths, so I kept it out of every tracked file).
