# Phase 9.1.1 (faster-gate) code review

Saved by the lead from the returned text, since the harness refused the agent its report file. Unchanged except that non-ASCII characters were replaced.


**Verdict: REQUEST CHANGES.** There are 2 BLOCKING findings and 8 ADVISORY ones.

**What I read:**
- `git diff ad2b2e3..HEAD`: all of `scripts/` and `app/build.gradle.kts`, the `ReminderReceiverTest` change, every doc the diff touches, and the spec section 10 table and callout.
- Commits `afc4b7e` and `3825b28`: `scripts/redaction-check.sh`, `scripts/hooks/*`, `scripts/hooks-install.sh`, their cases and the `lib.sh` helpers.
- `.github/workflows/ci.yml` and `release.yml`.

I ran only git, grep and file reads, plus one grep on a pipe to see how Git Bash grep treats CR. I did not read the other lanes' reports or the term resolver.

## Answers to the lead's questions

**1. Can the gate pass without the unit tests having run, with a failing or skipped test, or below the coverage floor?**
- **Without the tests running:** I found no path.
  - In a whole gate, `cover` always deletes the result directory (`scripts/check.sh:257`) and runs `:app:testDebugUnitTest --rerun` (`check.sh:264-265`).
  - `unit_tests_read` then needs two things. The log must have a `> Task :app:testDebugUnitTest` line with no `UP-TO-DATE`/`FROM-CACHE`/`SKIPPED`/`NO-SOURCE` (`scripts/lib/gate.sh:155-162`). The new result files must hold at least one test (`gate.sh:93-112`).
  - `gate_full` cannot come in from the environment; it is reset at `gate.sh:42`.
  - Gradle writes CR LF on Windows (seen in the existing logs under `build/gate/`). Git Bash grep still matches `$` before the CR (`printf '> Task :x\r\n' | grep -Ec '^> Task :x$'` gives 1), and Linux output has no CR, so the line test works on both.
- **Inputs that could make it say "ran, none failed" wrongly:** none.
  - Counts come from the one-line `<testsuite ...>` element that Gradle 9.9.3 writes, and failures and errors are summed over all files.
  - Several files are summed. A file with `tests="0"` beside non-zero files passes, by design.
  - A change in log wording or a different task path gives "no line", which is red (fail-closed).
  - A testsuite element split over several lines would undercount, but Gradle's writer does not produce one.
- **Skipped test:** passes (finding 5).
- **Partial test set** (a filter or exclude that drops some classes): passes as long as the floors hold (finding 5).
- **Coverage floor:**
  - Both floors are verified in the same Gradle call with `--continue`, and the step takes Gradle's status.
  - The spec callout says Kover's test-task `doFirst` deletes the old binary report (Kover issue 489). I could not confirm that against Kover's sources: the fetch I sent for them never came back.
  - If the report were not deleted, the agent's append would pile up coverage across runs and could hold a floor the current run misses. This is QA item 2 below.

**2. `check -- test` alone versus a whole gate: is there a path where neither runs the unit tests?** No.
- A whole gate (`all`, with or without `--no-e2e`) runs `cover`, and `cover` runs them. `test` runs the script tests only (`check.sh:224-227`).
- `-- test` alone runs the unit tests without coverage and reads them the same way (`check.sh:228-238`). `-- cover` alone runs them with coverage.
- No other single step runs them, by design.

**3. `--no-e2e`: every path to exit status 0, and can CI or the release reach it?**
- **Paths to 0:** none today.
  - A passing run exits 3 (`gate.sh:79-80`), a failure exits with the failing step's status, and refusals exit 2.
  - Nothing in `check.sh` calls `exit 0`, and no step returns 3 (grep).
  - The EXIT trap does not itself enforce "never 0" (finding 6).
- **CI and the release:** cannot reach it.
  - `ci.yml:83` is exactly `mise run check`. `release.yml` reaches the gate only through `ci.yml` (`workflow_call`, no inputs).
  - The flag is refused where `CI` or `GITHUB_ACTIONS` is set (`gate.sh:48-51`), and it would exit 3 anyway.
  - `test_raging_the_workflows_cannot_reach_the_flag` reads both workflow files.
  - An inherited `usage_no_e2e=true` would turn a plain run into a no-e2e run. That exits 3, so it fails closed.

**4. `check-remote.sh`**
- **Sends exactly HEAD:** yes. It makes a bundle of HEAD after the dirty check (`scripts/check-remote.sh:51-60`). The far side compares `FETCH_HEAD`, and HEAD after the checkout, with the id that was sent (`scripts/lib/remote-gate.sh:131-144`).
- **Verdict:** it reports green only when all three hold:
  - ssh status is 0;
  - the last verdict line names the commit that was sent, with status 0;
  - `check.sh: all OK` is in the log (`check-remote.sh:84-107`).
- **The bad cases:** a cut log gives no verdict (exit 3). A dropped connection gives 255 (exit 3). A verdict for another commit gives exit 4.
- A line in the gate's own output cannot pass for the verdict: `tail -n 1` takes the far side's last line, and a test repository's commit ids differ.
- **Quoting and injection:**
  - Host and directory are validated (`:42-47`) and `%q`-quoted in the header (`:67`). The id is `rev-parse` output and the byte count is digits.
  - `bash -s` is the only command sent.
  - bash reads its script from a pipe one byte at a time, so `head -c` (`remote-gate.sh:128`) gets exactly the payload.
  - The gate's standard input is `/dev/null`.
- **What it leaves running there, by failure path:**

| Path | What is left there |
|---|---|
| Refused before the trap is set | Nothing |
| Exit 2 or 4 after the trap, before the gate | Temp dir removed; fetched objects stay; on the dirty path the clone's HEAD has moved (finding 8b) |
| Gate ran, any status | Cleanup at `:158` |
| A signal to the far shell | Trap, exit, cleanup (the gate's process group is killed first) |
| Connection dropped | Finding 7 |

**5. `kpi.sh`**
- **SQL:**
  - Prefixes and `SUBSTRING` offsets are right: 7 for `phase:`, `found:` and `cause:`, 6 for `lane:`, 5 for `sev:`.
  - The `parent-child` exclusion works as its header says.
  - The outcome order (declined, then closed = fixed, then open) and the red-run attribution (`found:` first, else `discovered-from`) match `CLAUDE.md:49`.
  - The owner list's `status = 'open'` matches `CLAUDE.md:46`.
- **Arithmetic:** days are whole hours / 24 to one decimal, `*` when counted from creation, `-` when not started. The owner average rounds half up. The expected rows in `cases/kpi.sh:45-52` follow from the fixture by hand.
- **Empty database:** "holds no phase issue", exit 1. It says the same when only owner items exist ("nothing else to count"), which is slightly off.
- **Odd database:**
  - A bare `phase:` label gives a row named "".
  - Duplicate phase labels give duplicate rows.
  - Unknown lane or severity labels are dropped from the lane cells (finding 9a).
- **Issue text:** titles, descriptions and notes are never selected. Label suffixes (phase names) are printed, and so is bd's first error line (finding 9c). The fake `bd` refuses anything but one SELECT.

**6. `redaction-check.sh`: can any mode print "clean" without reading what it claims?**
- **Yes, for file and directory names in `--commits` and `--pre-push`** (finding 1).
- **Empty lists:** an empty staged list or an empty range prints clean with zero counts, which is correct.
- **A failed git call:** I found no false clean. Every list goes to a checked file, the pipelines run under `pipefail` (`:153`, `:194`), and grep's status is read (`:239-245`).
- **Objects it skips:**
  - Tree entries are never read (finding 1).
  - `git cat-file --batch` prints `<id> missing` and exits 0 (`:270`). That is reachable only through a staged entry whose blob is missing, which is not a normal state.
- **Odd names:** staged mode uses `-z`. Range names come raw from rev-list. A newline in a name splits the line into an unknown type, which reads "not clean" (fail-closed).
- **The pre-push range:**
  - New branch: everything not on any remote-tracking branch of that remote.
  - Force push: the old remote id is excluded when it is known locally; otherwise more is read.
  - Tags: the tag message, then the commits as for a branch.
  - Several refs: each line is read.
  - Push to a URL: nothing is excluded, so more is read.
  - The exclusion uses the remote-tracking refs as last fetched, so a commit reachable only from a stale ref is not read again; it was public already.
  - Ref names themselves are not read (finding 4).

**7. The hooks**
- **Argument passing:** correct. The four wrappers pass their own name and every argument to `redact-hook`, which passes `$1` on (`scripts/hooks/redact-hook:13-14`, `:26`, `:39`).
- **The temporary refs file:** it lives in the worktree's own git dir with the PID in its name, and the EXIT trap removes it. A failed write stops the push (`redact-hook:32-38`). The hook's exit status is mise's; the trap does not change it.
- **Linked worktree:**
  - `core.hooksPath` is relative (`hooks-install.sh:31`, `:56`), so each worktree runs its own branch's hooks. A worktree of a branch older than the hooks runs none, silently; that is consistent with `CLAUDE.md:213`.
  - The `mise.local.toml` environment reaches a worktree under `.worktrees/`, but not one elsewhere; there finding 3 applies.
- **The commit-msg path:** git passes it as `.git/COMMIT_EDITMSG` in the main worktree, which relies on mise running the task in the repository root. The hook cases use a fake `mise` that runs in the hook's directory (`scripts/tests/lib.sh:278-285`), so real mise's directory is unchecked (QA item 4).
- **Windows:** git runs the `#!/usr/bin/env bash` hooks itself. A git started without mise on PATH is refused (`redact-hook:16-19`).
- **Linux:** every hook is 100755 in the index (`git ls-files -s`).

**8. Do the docs promise anything the code does not do?** Yes:
- `CHANGELOG.md:16`, `CLAUDE.md:214` and `redaction-check.sh:6-8` say the push and range checks read the file names (finding 1).
- `docs/phases/_templates/qa.md:21` says a skipped test is red in `-- test` and `-- cover` alone (finding 5).
- `CLAUDE.md:215` says the HUP trap handles a dropped connection (finding 7).
- `remote-gate.sh:11` and `CLAUDE.md:215` say only what the gate started is stopped (finding 8a).
- `remote-gate.sh:13` says a dirty clone is "refused" (finding 8b).
- `TESTING.md:98` lists three Gradle outcomes; the code also refuses `NO-SOURCE`. The code is stricter, so that one is fine.

Everything else I read against the code matches: `CLAUDE.md:36`, `:84-86`, `:164`, `:216-217`, TESTING.md "Which run belongs where", README, AGENTS.md, `CHANGELOG.md:11-13` and `:19`, the spec section 10 table and callout, and `implementer.md`.

**9. Is the `ReminderReceiverTest` fix a real fix of a real cause?** Yes.
- **The cause:** the old test read the clock twice. Start 1 was the current minute + 75 min and start 2 a later reading's minute + 135 min, and it waited for exactly `before + HOUR_MS` (`ReminderReceiverTest.kt:313`). Two settles and a timer start lie between the readings. They straddle a minute with a probability of roughly the elapsed seconds over 60, and more often with two test processes. The alarm is then 61 minutes later and `settle` times out at the very line the failure named.
- **The fix:** one reading, and the second plan is the first + 60 min (`:300`, `:311`). The midnight wrap is fine because the fixture plan has a session every day.
- **Unproven:** whether this was the cause of that one failure (the result files were overwritten), as the report says. The fix is right either way.
- One more instance of the same pattern remains (finding 10).

## Findings

**1. BLOCKING: `--commits` and `--pre-push` print "clean" without reading every file and directory name the commits bring.** (`scripts/redaction-check.sh:153`, `:161`, `:164`)
- **Evidence:**
  - Names come only from the paths `git rev-list --objects` prints, and trees are never read for their entries.
  - rev-list lists each object once, under the first path it meets. It leaves out every object the excluded side already reaches.
- **Never read:**
  - (a) A file renamed or copied with content the remote already has (`git mv notes.md <name with a term>.md`). The blob is excluded, and the new name exists only inside the new root tree.
  - (b) Any new empty file: the empty blob is almost always on the remote already.
  - (c) The second of two new files with the same content in one range.
  - (d) A directory moved whole: its tree object is unchanged.
- **Where it is claimed:** `:6-8`, `:144-145`, `CHANGELOG.md:16` ("and the file names"), `CLAUDE.md:214`.
- **Why it matters:** staged mode is not affected; it lists every staged path (`:131-137`). But `CLAUDE.md:214` names the push hook as what reads rebased and cherry-picked commits. `--commits main..<branch>` is the by-hand check before every merge, and history is permanent once a tag exists.
- **Tests:** no case covers it. `cases/redaction-check.sh:214-266` and `:327-418` add only new content.
- **Fix:**
  - In `collect_commits`, read names from the commits' changes:

    ```
    git log --format= --name-only -z --no-renames --diff-filter=d -t -m "$@" >"$work/paths" || fail "cannot list the file names of the commits; not clean"
    ```

    Then append `tr '\0' '\n' <"$work/paths"` to `$work/names`. `-t` lists directories, `-m` lists a merge's paths against each parent, and `--no-renames` reports a rename as an add of the new name.
  - Keep `rev-list --objects` for the contents.
  - Add cases with the made-up list, each "clean" today:
    - a rename to `qamadeuplast91.txt`, under `--commits HEAD~1..HEAD` and under `--pre-push` with the old file already on the remote;
    - a new empty file of that name after a commit that added another empty file;
    - a directory moved to that name.

**2. BLOCKING (process): two acceptance criteria of GOAL.md stage 2 are not met.**
- **Past finding counts:** `GOAL.md:20` asks for "the finding counts of Phases 1 to 9.1 filed from the committed reports". Open point 2 of `implementer.md` says they were not filed.
- **Windows after time:** `GOAL.md:22` asks for "the before and after times of both machines". There is no Windows after time: the brief told the implementer not to run a full gate there, and stage 3 sends QA to the second machine, so no lane will produce it.
- **Fix:** not code.
  - The lead files the counts in the fix round (`kpi.sh` already reads them from metadata). Where a report has no severity, file the count as advisory and say so in the metadata. Or record the owner's waiver as an `owner-decision`.
  - Amend the Windows criterion in the ship notes, or run one full gate there at a quiet time.

**3. ADVISORY: the hooks let a broken term-list configuration through.**
- **Evidence:**
  - `redaction-check.sh:70-73` exits 0 with "term list not configured" when `REDACTION_TERMS_RESOLVER` is set but names no file.
  - `:76-79` exits 0 when the resolver prints nothing.
  - `redact-hook:23`, `:26` and `:39` pass on exit 0.
- **Why it matters:** this was already in the script before `afc4b7e`, but the hooks made it matter. In the owner's clones, a moved resolver, or one that prints nothing, lets every commit and push through with one line of notice. Whether a locked vault makes the resolver print nothing is not checked; I did not read the resolver. `CLAUDE.md:39` says only "redaction-check: clean" is a pass.
- **Fix:**
  - Unset variable: notice and exit 0 (outside contributors).
  - Variable set and the file missing, or set and an empty list: "not clean", exit 2.
  - Make `test_edge_redaction_check_says_so_when_the_resolver_prints_no_terms` a sad case, and add the missing-file case.

**4. ADVISORY: the push check does not read the names of the refs it publishes.** (`redaction-check.sh:173`)
- **Evidence:** `collect_pushed` reads `local_ref local_sha _ remote_sha` and scans neither ref name. A push publishes the branch or tag name.
- **Fix:** for each line that is not a delete, append the remote ref (and the local ref) to `$work/names`. Add a case: pushing `refs/heads/qamadeupmiddle91`.

**5. ADVISORY: the unit-test reader passes a skipped test and a partial test set, and the QA template promises otherwise.**
- **Evidence:**
  - `gate.sh:113` reports the skipped count and passes. `e2e` fails on any skip (`check.sh:310`) and requires every test in the sources (`check.sh:352-387`).
  - So `-- test` alone passes an `@Ignore` (`banned` is not run). A whole gate passes:
    - a skip that the `banned` grep cannot see;
    - a filter or exclude in `app/build.gradle.kts`, or a Gradle init script on the machine, that drops some classes, as long as the floors hold.
  - No unit test is skipped today (no `@Ignore`, `@Disabled` or `assume` in `app/src/test`), so failing on `skipped > 0` breaks nothing.
  - `docs/phases/_templates/qa.md:21` tells QA to show "a skipped test" red "in `mise run check -- test` and `-- cover` alone". The code does not do that.
- **Fix:**
  - Fail on `skipped > 0` and name each skipped test (the `<skipped` element, as `gate_print_failures` names failures).
  - Optionally compare the class and method pairs with the `@Test` functions in `app/src/test`, reading them as `e2e_expected_tests` does.
  - If linked skips must stay allowed, name the skipped tests instead, and correct `qa.md:21` to "red in `banned`".
  - Optional extra guard: fail whenever `gate_print_failures` prints anything.

**6. ADVISORY: "never 0" under `--no-e2e` is not enforced by the trap.**
- **Evidence:**
  - `gate.sh:52` only prints. `gate_say_not_full` decides "every other step passed" from status 3 (`:18`).
  - Statuses of `run.sh`, Gradle, pnpm and `android-sdk.sh` pass straight through (`check.sh:24-28`, `:195`).
  - So a step that ever exits 0 early would give 0. A step that fails with 3 would get the message "every other step passed" on a failed run.
  - No such step exists today.
- **Fix:**
  - Set `gate_passed=1` just before `exit "$gate_not_full_status"` (`:80`) and base the message on it.
  - Use `trap 's=$?; gate_say_not_full "$s"; [ "$s" -ne 0 ] || exit "$gate_not_full_status"' EXIT`.
  - Add two stub-step cases: one that calls `exit 0`, one that returns 3.

**7. ADVISORY: on a dropped connection the HUP trap does not fire; the docs and one case describe a mechanism a real drop does not use.**
- **Evidence:**
  - `ssh -T` (`check-remote.sh:78`) gives the far command no terminal. sshd does not signal such a command when the client goes away. That is OpenSSH's behaviour as I know it; I did not run it.
  - So the traps (`remote-gate.sh:121-124`) never run on a drop. The gate there runs on until something it runs writes to the closed connection. `check.sh` writes after each Gradle call, which can be a whole step (about 150 s in `cover`). If the network vanished without a close, it runs until TCP gives up.
  - Meanwhile the next `check:remote` is refused as busy.
  - Cleanup still runs afterwards (`:158`), so nothing leaks.
  - `CLAUDE.md:215` ("also when the connection drops (a trap on HUP ...)") and `test_raging_check_remote_stops_the_gate_there_when_the_connection_ends` (`cases/check-remote.sh:269-287`, which sends TERM itself) describe something else.
- **Fix:**
  - Say what really happens: the run there stops at its next output, then cleans up.
  - Optionally bound the run with `timeout --kill-after=60 45m` in the prefix (`remote-gate.sh:147`).
  - Or add a watchdog: write `remote-gate: alive` every 30 s with SIGPIPE ignored, and kill the gate's process group when the write fails.

**8. ADVISORY: four smaller items in `check:remote`.**
- **(a) Cleanup stops more than it started.**
  - `remote-gate.sh:102` and `:104` stop every process matching the Gradle and emulator patterns, with no before-list. `pgrep` has no `-u` (`:39`). `gradlew --stop` (`:101`) stops every daemon of that Gradle version for that user.
  - So anything of the same user started there during the run is stopped too: an IDE's Gradle daemon, a hand-started emulator.
  - `remote-gate.sh:11` ("never stops what it did not start") and `CLAUDE.md:215` overstate this.
  - Fix: use `pgrep -u "$(id -u)"`, and say "stops every Gradle daemon and emulator of that user at the end".
- **(b) A dirty clone is moved before it is refused.**
  - The status check comes after `git checkout --detach` (`:136-144`). A change that does not conflict is carried onto the new commit, and the run ends with 4 ("the commit there was not the one sent").
  - The case at `cases/check-remote.sh:194` shows it.
  - Fix: before the fetch, refuse with status 2 unless `git status --porcelain` is empty. Keep the after-check.
- **(c) Local failures before anything is sent exit 1.**
  - That happens under `set -e` for mktemp (`check-remote.sh:58`), base64 (`:61`) and the log directory (`:65`). The header (`:17-20`) reads exit 1 as "the gate ran there and failed".
  - Fix: add `|| fail 2 "..."` to each.
- **(d) A return from `remote_gate_main` would run the payload as commands.**
  - If it ever returned instead of exiting, bash would read the base64 as commands (`check-remote.sh:66-71`).
  - Fix: send `printf '\nremote_gate_main\nexit 3\n'`.

**9. ADVISORY: `kpi.sh`.**
- **(a) Unknown labels vanish from the lane cells.**
  - A finding whose `lane:` or `sev:` label is missing or misspelled counts in fixed, declined and open, but in no lane cell (`kpi.sh:105-109`, `:140`). The hostile case asserts this (`cases/kpi.sh:141`).
  - So the CR, SIM, SEC and QA columns can undercount without a word.
  - Fix: one line under the table with the count and ids of such findings.
- **(b) The `phase:<n>` label is not in CLAUDE.md.**
  - Every phase issue needs it (`kpi.sh:9`), but CLAUDE.md never says so (`:44`, `:48`, `:49`). A lead who follows CLAUDE.md makes a phase that `kpi` does not see.
  - Fix: add one clause at `CLAUDE.md:48`.
- **(c) bd's stderr is mixed into its answer** (`kpi.sh:45`).
  - A warning from bd fails the header check. On a failure, the first line of bd's error is printed (`:46`), and for a connection error it can carry the issue server's address, which `CLAUDE.md:211` keeps out of the repository.
  - Fix: send stderr to its own file, print a fixed message, and point at `bd sql` for bd's own text.

**10. ADVISORY: the same two-reading pattern remains in `happy_a_restore_of_the_sample_brings_the_alarm_to_the_samples_next_reminder`.**
- **Evidence:** `ReminderReceiverTest.kt:283` and `:286` each read the clock through `dueStart`. If the minute turns between them, the plan installed is not the one that was checked against the sample's next reminder. At worst the test proves nothing on that run; it does not go red.
- **Fix:** read once with `val starts = listOf(-60L, -120L).associateWith { dueStart(it) }`, then use `starts[ago]`.

## What I could not check without running something (for QA)

1. **Finding 1:** add a temporary script case with the made-up list:
   - a rename to `qamadeuplast91.txt`;
   - an empty file of that name after an earlier empty file;
   - a moved directory.

   Run each under `--commits HEAD~1..HEAD` and `--pre-push`. Each should print "clean" today.
2. **Kover deletes the old binary report before the test task runs** (the spec callout's claim):
   - After `-- cover`, note the size of `app/build/kover/bin-reports/testDebugUnitTest.ic`. Run `-- cover` again; the size should be the same, not doubled.
   - Also check that the coverage percentage is equal with `-Pyawta.testForks=1` and `2`.
3. **Finding 7:** end the local ssh during `cover`, then watch the second machine's gate, Gradle and emulator processes over the next minutes.
4. **The redact task's directory:** that real `mise run` runs the task in the repository root, which the relative commit-msg path needs. Check in the main worktree and in a `.worktrees/` worktree.
5. **kpi on the real database:**
   - that `bd update --claim` sets `started_at` (otherwise every row shows `*`);
   - an open phase's days against `bd show`, which tests `NOW()` against the stored time zone.
6. **Robolectric skips:** whether a `@Config(minSdk=...)` above the configured SDK reports a test as skipped. That is the unseen skip in finding 5.
7. **`--no-e2e` on Windows:** exit status 3 through mise (the report shows it on Linux).
