# Phase 9.1 -- fix round

Saved by the lead from the returned text, since the harness refused the agent its report file. Unchanged except that non-ASCII characters were replaced.


**Commit:** `01d22c5` `fix(release-scripts): apply the review-gate findings`. It is the only commit added on top of `d154154`, and it is pushed.

**CI:** run 50181067028 on pull request 13 passed. This is the first Linux run of the isolation guard. The log shows `lint: shellcheck 0 findings in 28 scripts` and `script tests: 168 ran, 168 passed, 0 failed (3 s)`. No amend or force-push was needed.

**Tests:** 168 passed on Windows, 0 failed, in 36 s in two runs; QA's patch alone gave 145. That is slower than the roughly 31 s baseline, because 23 more tests run. shellcheck reports 0 findings in 28 files. `mise run redact` printed `redaction-check: clean`.

**Settings before and after:** I read them with `gh api` before the first test run and again after the CI run, and nothing changed.

| | before | after |
|---|---|---|
| ruleset `main` | 2026-12-14T13:23:39.607-05:00 | same |
| ruleset `tag-creation` | 2026-12-14T13:23:41.109-05:00 | same |
| ruleset `tags` | 2026-12-14T13:23:42.492-05:00 | same |
| `release` environment | 2026-12-17T18:51:33Z | same, `can_admins_bypass` false |

**Isolation proof (before any other test run).** `git apply --check` and the apply were clean. I then ran the suite through QA's `safe.sh tests` wrapper, which adds extra tripwires, and used a harmless stand-in `gh` that only logs a call and exits 1.

- **Guard:** a test that puts the stand-in first on PATH ended with status 97 ("gh or java is not the fake in the shell of scripts/rulesets.sh"), and the stand-in was never called.
- **Guard removed:** with the `exit 97` line removed, the stand-in was reached.
- **Probe:** with the guard path made unreadable, the run exited 2 before any test.
- I restored all three files from backups.

## Items

| Item | Result | Test that fails without it |
|---|---|---|
| 1, all four layers | applied as QA tested | guard and probe shown above; the other layers are QA's layer tests |
| 2 | applied | `test_raging_a_failed_read_of_the_merge_settings_stops_a_dry_run` and the matching write test |
| 3 | applied, plus 14 new redaction cases (below) | see the mutation list below |
| 4 | applied | the two masked-`git status` tests |
| 5, 6 | applied | the runner and lint cases of QA's `b` patch |
| 7 | applied; `digest_other` also appears as the public-key digest, so I added a separate `digest_pubkey` | QA's narrowed-sed mutation goes red |
| 8, 9 | applied through the runner's variable removal (layer 2) | QA's layer-2 experiments |
| 11 | simplifications 1, 2, 3, 6 and 4 applied; **5 declined** (the optional repository argument is still passed by the default-repository dry-run test) | none (clean-ups) |
| 12 | applied, with a `STATE AS OF 2026-12-17` callout in spec 12.2; `docs/release.md` has the corrected text; the `docs/progress.md` row for the settings is closed | docs only |
| 13 | `set +xv` at the top of `release-build.sh` | `test_raging_build_under_an_inherited_xtrace_prints_no_secret` (red without the line) |
| 15 | applied: the `grep -q` here-string advice is reworded, the command-substitution CR claim is corrected to what I observed, and the new Gotcha is added | docs only |
| 5 / 6d (interrupted run) | left as is; one sentence in `TESTING.md` | none |
| Code review 9 | applied: no-`[Unreleased]`-heading and subheading-only guard cases (new template tags v0.1.10 and v0.1.11), failed read/PUT/POST/DELETE/body-read tests for both scripts, the removal line counted once, the exact keystore name, the whole Gradle command line, `expect_err` on the bare-status read tests | each went red when I masked its failure with `\|\| true` or changed the expected value, as I did for the PUT, body read, DELETE, keystore name, extra flag, and guard condition |
| Code review 9, declined | the same-substring `expect_no_writes` match for `-X ` was already in the combined patch; I wrote no extra test for it | n/a |
| Code review 10, security 7 | applied: the stale docs and comments, a note line when the run is not on Linux, `REDACTION_*` added to the removed variables, a `cygpath -m` comparison for the temporary directory, `GIT_CEILING_DIRECTORIES`, the `$repo` placeholder, and the `real_state` extension | none (hardening) |
| Security 7, declined | an allow-list environment (large change, and the fakes record only `YAWTA_*` names); adding `can_admins_bypass` to `release-environment.sh`'s state output (it would change that script, and `docs/release.md` already says to read the value back) | n/a |
| Security 6 | `release.yml` untouched; a Phase 10 row added to `docs/progress.md` | n/a |

**Redaction check tests (item 3).** The new file is `scripts/tests/cases/redaction-check.sh`, with a made-up resolver file and a fake `uv`. I removed each check once:

- Without the CR strip, 5 tests go red: first term, middle term, all-terms-present, the long-term-in-an-identifier case, and the range case.
- The last-term test goes red without the strip only on Linux. On Windows the last line's CR LF pair is dropped together, so that test is not shown to bite here and CI is its first real check.
- Each of these also goes red: grep failing, no temporary file, an unusable range, an empty range, an unset resolver, a short term's word boundary, and a `==>` term (checked together with its label never being printed).

## Where I departed from QA's patch

- **`GIT_CEILING_DIRECTORIES`** is set to the parent of the run directory. It is not in QA's patch.
- **Fake `gradlew`:** the `read -r mode` line now ends `|| true`. Once `set +xv` is in the script, a `SHELLOPTS` that was exported into the child makes the fake inherit `errexit`. The mode file has no final newline, so `read` returns 1 and the fake died before logging a call. This is a test-fake effect only.
- **Extra variable removal:** `REDACTION_*` is removed before the tests start. Otherwise the real term resolver from `mise.local.toml` would have been inherited by any test that runs the redaction check.
- **Reworded:** the `CLAUDE.md` Gotcha about command substitution now says what I observed (every line but the last keeps its CR).

## What surprised me

- On Windows, a trailing CR LF pair vanishes as a unit, so the QA finding that only the last term survives is explained, and that term's test needs Linux to bite.
- I made one slip. A bare `python -` waited on stdin and hung in the background. It was my own process, I stopped it by its task id, and it touched no file.
- The branch had not been pushed since `b20782c`, so the push also published `f3bad6a` and `d154154`.
- The `gh pr checks` call started the CI run before I looked, so I waited on it through `gh run watch`.
- Nothing ran in WSL, no Gradle or emulator started, and I used no secret or vault.

## Files

- `scripts/tests/cases/redaction-check.sh` (new)
- `scripts/tests/run.sh`
- `scripts/release-build.sh`
- `scripts/redaction-check.sh`
