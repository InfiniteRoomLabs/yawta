# Phase 9.1.1 (faster-gate) -- fix-round report

The fix commit `d0ff51a` is pushed to `phase-9.1.1/faster-gate` and passed every check I ran. That includes one full `check:remote` and CI (`check` 14m3s, `linux` 8m30s, no flake). Four open points are listed at the end.

Saved by the lead from the returned text, since the harness refused the agent its report file. Unchanged except that non-ASCII characters were replaced.


## What I verified

- **Script tests:** `mise exec -- bash scripts/tests/run.sh` gave 282 ran, 282 passed on Windows. `check:remote` reported 282 passed on the second machine, which runs the same tests as part of its gate.
- **Local checks:** shellcheck 0 findings in 47 scripts, `fmt` clean, `banned` clean. I ran them before committing, so each ended on the dirty-tree line only.
- **Hooks:** my commit and my push both ran through the hooks and printed "redaction-check: clean". The push went through the new copies, after `mise run hooks` and `mise run hooks -- --check` ("installed").
- **`mise run check:remote` on `d0ff51a`:** exit 0 in 9m13s, and the far side named that commit.

  | Step | Seconds |
  |---|---|
  | fmt | 14 |
  | lint | 75 |
  | banned | 1 |
  | test | 11 |
  | cover | 161 |
  | build | 3 |
  | e2e | 274 |
  | arch | 5 |

  The log ends "check.sh: all OK". Counts: 808 unit tests, "every test of app/src/test"; 14 device tests; 282 script tests. Lint was 75 s here against 19 s in QA's baseline; I did not look into why.
- **`mise run kpi`:** Phases 1 to 9.1 now show their filed counts (for example Phase 9 shows CR 4+12, SIM 0+28, SEC 0+8, QA 4+9).
- **Unit test class:** I ran `ReminderReceiverTest` as one class and it passed.

## Patches applied

- I applied QA patch 00 (patches 01 to 08 and 10), then patch 09 (simplify findings 1, 2, 3, 5, 9, 10). Patch 09 had two rejected hunks, which I resolved by hand. `gate_print_failures` now takes a label. `unit_tests_read` is gone, and `gate_unit_verdict` takes `app/src/test` as its fourth argument (QA finding 17).
- Simplify 8 (remove `--log`) is overruled by patch 08's refusal; simplify 34 is overruled by patch 08.
- Per finding, with the patch each landed in:
  - **FIXED, patch 01:** code-review 1 / QA 1, file names from diffs.
  - **FIXED, patch 02:** ref names on push (QA 6, security 4 first half).
  - **FIXED, patch 03:** a broken term list is "not clean" (QA 3, code-review 3, security 2).
  - **FIXED, patch 04:** hooks as copies (QA 2, security 1), with the test that fails on HEAD.
  - **FIXED, patch 05:** `kpi` no longer repeats `bd`'s error text (QA 12).
  - **FIXED, patch 06:** unit-test skip and sources (QA 5, code-review 5, security 10).
  - **FIXED, patch 07:** exit 0 and exit 3 (QA 7).
  - **FIXED, patch 08:** `check:remote` hardening (QA 9, 10, 11 partly, security 6 to 8).
  - **FIXED, patch 10:** xtrace (QA 13 first half).
  - **FIXED, patch 09:** the simplify code findings listed above. The QA-tested subset is the 261-test run and the identical e2e failure printer output, not a test that fails without the change, since these are no-behaviour-change edits.
- I did not re-prove each patch's fail-without-fix test myself. QA ran them, and my gate run and tests were green with them in.

## My additions

- **d, identity guard (security 3): FIXED.**
  - **Where it runs:** only where a term list is configured, so an outside contributor is never refused.
  - **What it checks:** the pre-commit path reads `git var GIT_AUTHOR_IDENT` and `GIT_COMMITTER_IDENT`. `--commits` and `--pre-push` read `%ae` and `%ce` of each commit. Author and committer must end in `@users.noreply.github.com`; a committer of `noreply@github.com` is accepted in a commit already made, not in the commit being made.
  - **Message:** it names the commit id or "the commit being made" and never prints an address. Exit is 1, and it never prints "clean".
  - **Installer:** `mise run hooks` and `--check` say when the clone has no no-reply `user.email`. They say it and do not fail.
  - **Tests:** `redact_setup` gives its copy of the repository a made-up no-reply `user.email` (the runner's global `script-tests@example.invalid` is what the guard refuses). That is how the old tests keep passing; I also changed the one test that expected the old tagger address. Five new tests cover this, and I confirmed four fail with the guard disabled. The fifth, the no-term-list case, passes without the guard by design.
  - **Real history:** `mise run redact -- --commits origin/main` does NOT end "clean". It refuses two commits, both from the first planning day, where author and committer are an address that is neither GitHub's nor a placeholder. The other 168 commits pass: 155 have a user no-reply committer and 13 are GitHub web-flow. I did not loosen the guard.
  - **Pushes:** `--pre-push` already skips commits the remote has, through `--not --remotes=`, so a push is not refused for old history. `--commits origin/main..HEAD` is clean (15 commits).
- **a, docs: FIXED.** I corrected `docs/phases/_templates/qa.md:21`, `CLAUDE.md:213`, `CLAUDE.md:215`, the `hooks-install.sh` header, README and AGENTS.md. The text says what still runs branch code (commit and push start `mise run redact`, any `mise` command, IDE Gradle sync) and states the rule: never check out an outside branch in a working clone, and read an outside pull request in its diff.
- **b, what the check does not read: FIXED.** The list is in `CLAUDE.md` convention 39, with short copies in the installer header and README.
- **c, dropped connection (QA 8): FIXED as docs plus a rename.** The headers of `check-remote.sh` and `remote-gate.sh` and the `CLAUDE.md` gotcha say what happens: about 2.5 minutes in QA's run, and a silent drop untested. The test is renamed `..._when_its_shell_is_told_to_hang_up` with a matching comment.
- **e, kpi (QA 15, 16): FIXED.** `kpi --phase <typo>` prints "kpi: no such phase: X" and exits 1. The footer says the days of Phases 0 to 9.1 are the issue's creation to close. Two new tests cover both.
- **f, code-review 10: FIXED.** `ReminderReceiverTest` now takes one minute reading (`minuteNow()`) and passes it to `dueStart`.
  - The new code ran green once. The old bug was a rare straddle of a minute boundary, so I have no test that fails without the fix; this is a reasoned fix only.
- **g, past counts (QA 4 first half): FIXED.** Metadata is filed on the 10 phase issues for Phases 1 to 9.1, all empty before, using `--actor fix-9.1.1`. Phase 0 has no reports and Phase 9.1.1's own issue is untouched. No other bd writes.
  - **Source of the counts:** I counted the numbered findings per lane report, using the verdict line where it states counts. Where a report gives no severity (the simplify reports) I counted every numbered item as advisory, rejected ones included, with the note "simplify findings counted as advisory".
  - **Phase 5 security:** finding 1 is counted blocking as the lane found it, closed by `0ddb2c9`; the metadata note says so.
  - **Phase 5 code review:** the verdict says 2+11 but the headings give 2+12, so I used the verdict.
  - **Placement:** the `note` key sits inside `findings` and `kpi` tolerates it.
  - No lane was left out.
- **h, docs and changelog: FIXED.** Four changelog entries under `[Unreleased]`: the hooks copies and the need to re-run `mise run hooks`, the stricter unit-test step, the broken-term-list refusal, and the identity guard.
  - New gotchas: the identity guard, the broken term list, and the gate ending only on its own last line.
  - Shortened: gotchas 164, 205, 208, 209, the merged 213 and 214, 215, 216, 217, and conventions 36 and 49. `CLAUDE.md` went from 71,212 to 70,557 bytes, despite the additions.
  - I also added the hooks and redaction files to the "read the diff before merging" list.

## Decisions

- The identity guard exits 1, like a leak, and the guard's message goes to stderr.
- Gotcha 217 shortened as simplify 26 suggests: the story is shortened, the rule kept.
- I did not remove the `--range` alias (simplify 30, DO-NOT-APPLY).

## Not in this round

- **Not done:**
  - The Windows full-gate time (the lead runs it).
  - Simplify findings QA did not test.
  - A watchdog for a silent connection drop.
  - `grep -f` for the process-list exposure (security 5, second half). It is documented as not fixed.
  - Code-review and simplify findings beyond the patches that were not named in your list. I did not triage those one by one.
- **New observation, unfixed:** an idle Gradle daemon and three leftover mise trust entries from earlier QA lanes (QA 18). I did not touch them.
- **Left for the lead:**
  - The full-history `--commits origin/main` ends "not clean" because of those two first-day commits. You decide whether to accept it, add an allowlist, or rewrite them (history is public and tagged, so a rewrite is unlikely).

Changed files are all under `C:\Users\wesgi\Projects\infinite-room-labs\yawta`: `CLAUDE.md`, `README.md`, `AGENTS.md`, `TESTING.md`, `CHANGELOG.md`, `scripts/` (including `redaction-check.sh`, `hooks-install.sh`, `kpi.sh`, `check-remote.sh`, `lib/gate.sh`, `lib/remote-gate.sh`, the tests and fakes), `docs/phases/_templates/qa.md`, and `ReminderReceiverTest.kt`.
