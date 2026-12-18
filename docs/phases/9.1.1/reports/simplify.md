# Phase 9.1.1 (faster-gate): simplification lane report

Saved by the lead from the returned text, since the harness refused the agent its report file. Unchanged except that non-ASCII characters were replaced.


Read-only review of `git diff ad2b2e3..HEAD` plus the lead's unreviewed commits `afc4b7e` and `3825b28`. I changed no file and ran no gate, Gradle, script test, ssh or bd write.

**Summary:** the phase is mostly lean. The real duplication in code is:
- The awk failure printer was copied from `check.sh` into `gate.sh`. The two copies differ only in their label.
- The "what a unit-test run must show" decision is written out twice in `check.sh`.
- The new test helpers repeat `fake_calls`/`expect_call`, and one of them is never called.

There is also a little dead computation and two options nobody uses. The bigger cut is in the docs: `check:remote`, "which run belongs where" and "unit tests once" are each written in 4 to 6 places, and CLAUDE.md gotcha 205 is now a stale copy of TESTING.md. I found nothing that weakens a gate check, and I reject the one idea that would (finding 27).

## Findings

1. **APPLY-RECOMMENDED: use one failure printer for unit and device results.**
   - Where: `scripts/lib/gate.sh:116-147` (`gate_print_failures`) and `scripts/check.sh:389-421` (`e2e_print_failures`). `diff -w` of the two awk bodies differs on one line only: `"unit tests: FAILED "` vs `"e2e: FAILED "`.
   - Do: give `gate_print_failures` a first argument `<label>` (`awk -v label="$1"`, `print label ": FAILED " test`). `gate_unit_results` then calls `gate_print_failures "unit tests" "${list[@]}"`. `e2e_print_failures` becomes `mapfile -t files < <(find "$e2e_results" -type f -name 'TEST-*.xml' 2>/dev/null)` followed by `[ "${#files[@]}" -eq 0 ] || gate_print_failures e2e "${files[@]}"`. Keep that guard: awk given no file reads stdin.
   - Removes: about 25 lines.
   - Behaviour: none, the output is byte for byte the same. `cases/gate.sh:216-228` already asserts the unit label and passes unchanged.
   - Risk: low. Both printers are diagnostic only (`|| true`) and cannot change a step's status.

2. **APPLY-RECOMMENDED: put the verdict of a unit-test run in one tested function.**
   - Where: `scripts/check.sh:211-214` (`unit_tests_read`), `:234-238` (`run_test`) and `:278-283` (`run_cover`). Both steps carry the same if/else: on a failed status, print the failures and keep the status; otherwise the task must have run and the result files must be good.
   - Do: add `gate_unit_verdict <gradle status> <log> <results dir>` to `gate.sh`. It returns `$1` after `gate_unit_results "$3" || true` when `$1` is not 0, and otherwise runs `gate_unit_task_ran "$2" && gate_unit_results "$3"`.
     - `run_test` ends with `gate_unit_verdict "$status" "$log" "$unit_results"`.
     - `run_cover` uses `gate_unit_verdict "$status" "$log" "$unit_results" || status=$?`.
     - Delete `unit_tests_read`.
   - Behaviour: none. A failed status returns that status as before (1 for a deprecation hit too). A status of 0 with a bad log or bad results returns 1, where the old code set `status=1`.
   - Tests that change: `cases/gate.sh:310-311` counts `unit_tests_read "$log"` == 2; it becomes a count of `gate_unit_verdict "$status" "$log"` == 2. Add 2 or 3 cases for the function. Today that branch is covered only by a grep of the source.
   - Removes: about 10 lines from `check.sh` and adds about 8 to `gate.sh`, so roughly even, but the decision lives in one place and can be tested.
   - Risk: low.

3. **APPLY-RECOMMENDED: delete the unused helper `expect_no_remote_call`.**
   - Where: `scripts/tests/lib.sh:336-341`. No case file calls it.
   - Removes: 6 lines. Behaviour: none.

4. **OPTIONAL: fold the remote call helpers into `fake_calls`/`expect_call`.**
   - Where: `scripts/tests/lib.sh:325-335` (`remote_calls` and `expect_remote_call` repeat `fake_calls`/`expect_call`, backslash rewrite included) and `scripts/tests/run.sh:408-410` (a special case for `mise-unexpected`).
   - Do:
     - Have `fakes/remote-mise:10,25` write `$FAKE_SSH_DIR/mise/calls` and `mise/unexpected`, and `fakes/remote-nice:6` write `priority/calls`.
     - `mkdir` both directories in `remote_setup`.
     - Call sites become `expect_call ssh/mise "run check | "` and `expect_call ssh/priority "nice -n 19"` (`cases/check-remote.sh:21,22,34,35,39,40,152,285`, and the `grep -c` at `:37`).
     - The run.sh loop becomes `for fake in gh java aapt ssh bd ssh/mise`.
   - Removes: about 15 lines. Behaviour: none outside the tests; a failure message would read "the fake ssh/mise".

5. **APPLY-RECOMMENDED: drop the dead owner field in kpi.**
   - Where: `scripts/kpi.sh:133` computes `oldest[kind]` for every kind, `:144` prints `oldest["owner-action"]` as a sixth OWNER field, and `:156` reads that field into `_`.
   - Do: drop `oldest[kind]` and the sixth field.
   - Removes: about 1 line, plus a simpler awk line. Behaviour: none, and the kpi tests are unchanged.
   - Also optional: `lane_cell(ph, lane, mb, ma, ...)` at `:105-110` takes parameters that shadow the global arrays `mb`/`ma`. `lane_cell(ph, lane)` reading `mb[ph, lane]` reads more plainly.

6. **OPTIONAL: kpi's in-script SELECT guard can never fire.**
   - Where: `scripts/kpi.sh:42-44`. All four queries are literals in the same file.
   - The fake bd (`fakes/bd:15`) and `cases/kpi.sh:55-67` already fail a non-SELECT in the `test` step.
   - Removes: 3 lines. Behaviour: none today. Keep it if the security lane wants a runtime tripwire on the private database.

7. **OPTIONAL: `kpi --phase` was built beyond the deliverable.**
   - Where: `scripts/kpi.sh:24,28,154` and test `cases/kpi.sh:80-87`. The goal asks for one table; nothing documents or uses the filter.
   - Removes: about 10 lines including the test.
   - Behaviour: the flag goes away, and `test_happy_kpi_limits_the_table_to_one_phase_on_request` is deleted. Low value either way.

8. **APPLY-RECOMMENDED: remove `check:remote --log`, an option nobody uses.**
   - Where: `scripts/check-remote.sh:15` (comment), `:26` (`#USAGE`) and `:64`. No test, doc or task passes it.
   - Removing it also removes the only way to write the log, which holds the remote user's paths, outside the gitignored `build/gate/`.
   - Removes: about 2 lines.
   - Behaviour: `-- --log x` becomes a usage error. No test changes.

9. **APPLY-RECOMMENDED: replace three hand-written copies of `fail` in redaction-check.sh.**
   - Where: `scripts/redaction-check.sh:57-60`, `:97-100` and `:241-244`. Each is `echo "redaction-check: ..." >&2; exit 2`, which is exactly what `fail` does.
   - Do: use `fail "unusable range: $range"`, `work=$(mktemp -d) || fail "cannot make a temporary file; not clean"`, and `fail "grep failed (status $rc) on $3; not clean"`.
   - Removes: about 6 lines.
   - Behaviour: none. Same bytes on stderr and the same status 2. The asserting tests (`cases/redaction-check.sh:149,160,295`) are unchanged.

10. **APPLY-RECOMMENDED: rename `slurp`'s local and delete a gotcha.**
    - Where: `scripts/tests/lib.sh:102`. Rename `local text` to a name no test uses, for example `slurped`.
    - Then delete the `slurp`/`text` sentence of `CLAUDE.md:216`, because the trap is gone.
    - Removes: 0 code lines and 1 doc sentence. Behaviour: none, since no caller passes `text`.

11. **OPTIONAL: source gate.sh once in its tests.**
    - Where: `cases/gate.sh`. 13 tests each repeat `# shellcheck source=/dev/null` plus `source "$repo/scripts/lib/gate.sh"`.
    - Do: source it in `run.sh` beside `scripts/lib/release.sh` (`run.sh:170-171`), or use a one-line helper. `gate_run` keeps its own source in its subshell.
    - Removes: about 24 lines. Behaviour: none.

12. **OPTIONAL: merge tests that share one run.**
    - `cases/check-remote.sh:45-53` ("never prints the host") into the first happy test `:11-27`, which makes the same run.
    - `:77-84` (no directory setting) with `:67-75` (no host setting), as one loop.
    - `:96-103` (changed tracked file) with `:86-94` (dirty tree); `git status --porcelain` covers both.
    - `cases/gate.sh:52-61` (step times) into `:45-50`.
    - Removes: about 30 lines and 4 test processes.
    - Behaviour: none. The runner's count goes from 261 to 257; no doc that is still correct states it (CLAUDE.md 205 already says 260).

13. **OPTIONAL: tidy remote-gate.sh.**
    - (a) `gate_root` (`:63,101,117`) is redundant. The shell never leaves `gate_dir` after `:116`, and the cleanup runs in that shell, so `(cd "$gate_root" && ...)` is a no-op cd.
    - (b) The `gate_pattern_*` indirection (`:44-48`, `:52-54`, with its SC2034 disable) can become one associative array iterated in the fixed order `gate gradle emulator`.
    - (c) After a successful `git checkout --detach "$gate_head"` (`:136`), HEAD is `gate_head`, so the `rev-parse HEAD` half of `:140-141` cannot fail. Keep the dirty-tree half and its message; "not exactly commit" is asserted at `cases/check-remote.sh:200`.
    - Removes: about 6 lines. Behaviour: none. The cleanup is covered by `cases/check-remote.sh:247-287`.

14. **OPTIONAL: tidy check-remote.sh.**
    - `:105`: `[ "$(grep -c '^check\.sh: all OK$' "$log")" -lt 1 ]` -> `! grep -q '^check\.sh: all OK$' "$log"`.
    - `:95-96`: the `cut` pipeline -> `read -r _ _ verdict_commit _ verdict_status <<<"$verdict"`.
    - Behaviour: none; this tidies the trust check without weakening it.

15. **OPTIONAL: remove fake options and records nobody reads.**
    - `fakes/ssh:23-27` accepts `-t -n -q -x` and `--`, which check-remote.sh never passes. Narrowing to `-T` makes the fake stricter.
    - `fakes/remote-pgrep:9` writes `pgrep-calls`, which no test reads.
    - Removes: about 5 lines. Behaviour: none.

16. **OPTIONAL: name the guarded fakes once in run.sh.**
    - Where: `run.sh:118-127` and `:142-145` spell out `gh java ssh bd` three times (the PATH check, the `hash`, the `-ef` chain).
    - Do: put them in one variable with loops, so adding a fake is one edit. Keep the message texts.
    - Removes: about 4 lines. Behaviour: none. The probe (`run.sh:152-166`) proves the guard still runs.

17. **OPTIONAL: shorten a repeated comment in check.sh.**
    - Where: `scripts/check.sh:249-252`. `run_cover`'s comment repeats `:202-208` (`--rerun`, the deleted result files, the files read afterwards).
    - Do: keep one line: Kover's agent is a task input, so this is a run of its own.
    - Removes: 3 lines.

18. **OPTIONAL: the hooks installer's `user.email` note is not about hooks.**
    - Where: `scripts/hooks-install.sh:67-69`.
    - Removes: 3 lines.
    - Behaviour: changes output. Tests that change: `cases/hooks-install.sh:22` (`expect_out "this clone has no user.email of its own"`) and `:40` (`expect_no_out "user.email"`). I lean towards leaving it.

### Docs

CLAUDE.md is 71 KB and loads into every session. These entries can be cut without losing a fact, because each fact already lives in the place named.

19. **APPLY-RECOMMENDED: gotcha 205 is a stale copy.**
    - `CLAUDE.md:205` lists the fakes as `gh`, `java`, `aapt2`, `./gradlew` (no `ssh` or `bd`), says the guard stops "a `gh` or `java`" (now also `ssh` and `bd`), and says "260 tests" (there are 261).
    - `TESTING.md:71` ("What they run on") is current.
    - Keep only what an agent acts on: a new script needs a case file plus `template_scripts`/`build_template`; `gh_rule`; the inherited `usage_*` trap; eight tests run at once, so no test depends on another and `own_repo` is required before changing the repository; the timings. Point to TESTING.md for the isolation list.
    - Saves about 1000 characters.

20. **APPLY-RECOMMENDED: gotcha 215 repeats both script headers.**
    - `CLAUDE.md:215` repeats `scripts/check-remote.sh:2-25`, `scripts/lib/remote-gate.sh:3-24` and `TESTING.md:19`.
    - Keep four things:
      - only `bash -s` is ever sent, because the login shell there is not bash;
      - it refuses while a gate, a Gradle daemon or an emulator runs there;
      - a pass is the remote machine's word, and CI's `check` is the independent look;
      - the log holds the remote user's paths and never goes into a tracked file, commit or report.
    - Point to check-remote.sh's header for the exit statuses. Repoint the spec section 10 callout (`docs/superpowers/specs/2026-12-04-yawta-design.md:541`, "see `CLAUDE.md`, Gotchas, for what it sends") to that header.
    - Saves about 1000 characters.

21. **APPLY-RECOMMENDED: convention 36 repeats TESTING.md.**
    - `CLAUDE.md:36` (1060 characters) repeats `TESTING.md:16-22`.
    - Keep two or three sentences: the quick-check commands, `check:remote` or CI, a full gate on the committed HEAD before every merge, and that `--no-e2e` is never a gate (exit status 3). Point to TESTING.md.
    - Keep the copies in `AGENTS.md:27` (Codex does not read CLAUDE.md), `README.md:63` (public) and the two work orders (they are prompts).
    - Saves about 600 characters.

22. **APPLY-RECOMMENDED: gotcha 164 repeats TESTING.md and check.sh.**
    - `CLAUDE.md:164` repeats `TESTING.md:22` and the comments in `check.sh`.
    - Keep the gotcha itself: Kover's agent is a task input, so runs with and without `-Pyawta.coverage=true` are two executions the build cache never shares. Keep the `--rerun` reason with its spec callout, and point to TESTING.md.
    - Saves about 600 characters.

23. **OPTIONAL: gotchas 208 and 209 are mostly history or repeats.**
    - 209 (`CLAUDE.md:209`) is mostly the 2026-12-17 incident, which is already in `CHANGELOG.md:55` and `docs/progress.md:8`. Keep its one rule: never trace the check with `bash -x` and never run its resolver by hand, because both print the real list.
    - 208 (`CLAUDE.md:208`) repeats `TESTING.md:69` and the comment at `redaction-check.sh:92-96`. Keep only the two file-top exclusions TESTING.md does not name: SC2154 for `usage_*`, and SC2034 for a sourced library's results.
    - Saves about 1300 characters.

24. **OPTIONAL: merge gotchas 213 and 214 into one hooks entry.**
    - 214's history (the old `--range` behaviour, the non-ASCII name and `++` defects, the whole-history run) is in `CHANGELOG.md:28-29` and `docs/progress.md:9`.
    - 213's "read `scripts/hooks/`, `redaction-check.sh` and `mise.toml` in the diff before merging" belongs in convention 32's diff-reading list (`CLAUDE.md:32`). Its "hooks are files of the checked-out tree" text is `hooks-install.sh:12-17`.
    - Saves about 1000 characters.

25. **OPTIONAL: convention 49 carries kpi's internals.**
    - `CLAUDE.md:49` includes the parenthetical on how kpi finds a red run's phase and the metadata JSON shape. Both are in `scripts/kpi.sh:8-23`.
    - Keep "label `found:<phase>`" plus a pointer.
    - Saves about 400 characters.

26. **OPTIONAL: smaller repeats.**
    - Gotcha 217 (`CLAUDE.md:217`) retells the `ReminderReceiverTest` story, which is in the spec section 10 callout. Keep the rule: take the clock once.
    - The sentence added at `TESTING.md:3` repeats `TESTING.md:22` a screen below.
    - Saves about 500 characters.

### Considered and rejected

27. **DO-NOT-APPLY: drop `gate_unit_task_ran` because the result files are read anyway.**
    - The two readers overlap except on FROM-CACHE, which restores result files that would then read as a pass.
    - The log reader is the only check that catches a restored run if `--rerun` is ever dropped; Phase 6 QA saw exactly that. Removing it weakens the gate.

28. **DO-NOT-APPLY: stop `check -- test` alone from running the unit tests.** It is a named deliverable (`GOAL.md:15`), and the spec table, TESTING.md and CLAUDE.md say so.

29. **DO-NOT-APPLY: one hook file instead of four stubs.**
    - git finds a hook by its name.
    - Symlinks check out as plain text where `core.symlinks` is false (Windows).
    - Four full copies of `redact-hook` would mean four places to edit.
    - The stubs are one blob in git (all four are `41b1ea4`) and 3 lines each, so this is already the minimum.

30. **DO-NOT-APPLY: remove `--range` from redaction-check.sh.** template-repo's CLAUDE.md and its script use `--range main..phase-1/foo`, so agents type it in every repository cut from the template. The alias costs 3 lines.

31. **DO-NOT-APPLY: inline `scripts/lib/remote-gate.sh` into check-remote.sh as a heredoc.** It has one caller, but as a file it is shellchecked in `lint`; a heredoc would not be.

32. **DO-NOT-APPLY: drop the installer's mode check because a script test reads the modes.** The test reads this repository's index when the gate runs. The installer reads the clone's index when it is installed. On Linux, git skips a hook that is not executable and only prints a hint.

33. **DO-NOT-APPLY: fold `e2e_ran_a_test` into `e2e_every_test_ran`** (pre-existing code). The first also catches a skipped test that the source reader does not list.

34. **DO-NOT-APPLY: check the clone's tree before the checkout in remote-gate.sh.** It changes a dirty clone's exit status from 4 to 2, and `cases/check-remote.sh:194-205` asserts 4 and "could not be put in place".

## Not over-built

- **`gate.sh` as a library:** it is the test seam. `check.sh` cannot be sourced, because it runs the gate on load and needs `usage`.
- **check-remote's three-part trust check** (commit id, `all OK`, status): it is the deliverable.
- **The signal handling and process group in remote-gate.sh:** needed, and tested.
- **The fake ssh:** it runs the real remote script, so those tests test the script, not the fake. Only `expect_call ssh "bash -s"` (`cases/check-remote.sh:42`) repeats the fake's own refusal, and that is harmless.
- **kpi's CSV header check:** it catches a changed column layout.
- **Small extras that earn their place:** the `yawta.testForks` property, the per-step timing lines (cheap, and they produced the before and after figures), and extending the guard to `ssh` and `bd`.

**Rough total:** about 90 lines of code and tests, and about 7 KB (10 percent) of CLAUDE.md. Findings 1, 2, 9 and 19 give the most value per line.
