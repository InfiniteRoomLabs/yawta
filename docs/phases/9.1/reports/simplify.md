# Phase 9.1 (release-script-tests): simplification lane report

Saved by the lead from the returned text, since the harness refused the agent its report file. Unchanged except that non-ASCII characters were replaced.


Read-only. I read `CLAUDE.md`, `docs/phases/_templates/simplify.md`, the Phase 9.1 goal block in `GOAL.md`, `docs/phases/9.1/reports/implementer.md`, all of `scripts/tests/`, and `git diff main...HEAD` for the scripts, `mise.toml`, and the docs. I ran no tests, no gate, and no linter. My only command beyond git and reads was a three-line bash check that `compgen -A function` lists functions in name order. It does: functions defined in the order sad, happy, corner were listed as corner, happy, sad.

## Summary

The harness is already lean. It builds the throwaway repository with one `git fast-import`, `slurp` avoids command substitutions, and the fakes refuse unexpected calls. I found no runner feature without a user and no fake that should be merged.

The time can still come down. The implementer's own numbers are 129 s sequential and 29 s with 8 jobs. A perfect 8-way split would take about 16 s. The difference is serial setup, contention, and a `wait` barrier after every case file. Three cheap changes (1, 2, 7) attack that. The docs also repeat the same facts in four places, and the copies already disagree on the variable list and the test count (finding 3).

None of the items below removes a case from the Phase 3 failure tables, touches a release script, or changes how the tests are kept away from the real `gh`, the key, or this repository. I did not measure any of the time estimates. QA can measure each one with `mise exec -- bash scripts/tests/run.sh -t [filter]`: the summary line prints total seconds and `-t` lists the slowest tests.

## Findings

### 1. APPLY-RECOMMENDED: `gh_rule` starts three processes per rule to number a file
- **Where:** `scripts/tests/lib.sh:152`, `file="out.$(wc -l <"$t/gh/rules" | tr -d ' ')"`.
- **Cost today:** every rule with a text answer pays one fork plus `wc` and `tr`. `gh_knows_rulesets` adds 9 such rules and `gh_knows_environment` adds 6. That is about 150 calls in the rulesets and release-environment cases, or roughly 450 process starts. These cases run near the end of their batches.
- **Change:**
  ```bash
  if [ "$3" != - ]; then
    gh_outputs=$((${gh_outputs:-0} + 1))
    file="out.$gh_outputs"
    printf '%b' "$3" >"$t/gh/$file"
  fi
  ```
- **Why it is safe:**
  - The file name only has to be unique within one test.
  - Each test is a new subshell forked from a main shell where the counter is unset.
  - Every `gh_rule` call is a plain statement, never inside `$(...)`, so the counter persists between calls.
  - The rules file's format and rule order do not change.
- **Size:** 3 lines. **Risk:** very low.
- **QA (cheap):** `-t rulesets` and `-t release-environment`, before and after.

### 2. APPLY-RECOMMENDED: the one-input-at-a-time build test makes six repository copies for one
- **Where:** `scripts/tests/cases/release-build.sh:130-141`. `build_ready` runs once at line 131, which is wasted, then again at line 136 on each of the 5 loop passes. The same pattern appears at `:143-152`, where line 148 is a second `build_ready`.
- **Cost today:** each `build_ready` does a `cp -R` of the repository, `mkdir` and `cp` for the SDK, and a `git rev-parse`. Because tests start in name order, these `sad_` tests run in the last part of the largest batch, so the waste lands on the critical path.
- **Change:** call `build_ready` once before the loop. Inside the loop, call only `signing_env`, which re-exports all five inputs and resets `secret_values`, then unset or blank the one input as now. At line 148, replace the second `build_ready` with `signing_env`.
- **Why it is safe:**
  - A refused run changes nothing that `build_ready` set up, and `refused_before_gradle` asserts that on every pass: no Gradle call, no `$ks`, no `build/release`.
  - If a mutation made the script create `$ks` or write before the input check, the first pass already goes red. Later passes would also fail with "exists already", so the test stays red.
- **Size:** -4 lines. **Risk:** very low. It saves about 18 process starts and 5 repository copies.
- **QA (cheap):** time `-t build_names` before and after. Remove one input check from `release-build.sh` once and confirm the test is still red.

### 3. APPLY-RECOMMENDED: facts that already disagree between copies
Docs and comments only.
- **Variables the runner removes.** The code (`scripts/tests/run.sh:50`) removes `YAWTA_`, `GH_`, `GITHUB_`, `FAKE_`, `ANDROID_`, `E2E_`, `GIT_`, and `MISE_ORIGINAL_CWD`. The descriptions all differ from that:
  - `run.sh:18` names `YAWTA_`, `GH_`, `GITHUB_`, and `GIT_` only.
  - `TESTING.md:62` leaves out `FAKE_`, `E2E_`, and `MISE_ORIGINAL_CWD`.
  - `CLAUDE.md:190` leaves out `E2E_` and `MISE_ORIGINAL_CWD`.
  
  Fix: make the `run.sh` header match line 50 exactly. In `TESTING.md` and `CLAUDE.md`, say "every signing, GitHub, Android, git, and fake-control variable it inherited (the list is in `scripts/tests/run.sh`)". Leave the spec callout at line 506 alone; it is a dated record.
- **Test count.** `CLAUDE.md:190` says "137 tests"; the runner prints 139. Drop the number, since the runner prints it.
- **Wrong SC2154 reason in `lib.sh`.** `scripts/tests/lib.sh:3` says the values "come from scripts/tests/run.sh and lib.sh, which source this file". `lib.sh` does not source itself; this line was copied from the case files. It should read "come from scripts/tests/run.sh, which sources this file".
- **Stale comments in the build cases.** In `scripts/tests/cases/release-build.sh:11-14`, the comment for `build_ready` sits above `badging`, and the `badging` comment sits between them. At line 34, the comment calls the function `build_refused`; its name is `refused_before_gradle`.
- **Size:** about 6 lines. **Risk:** none.

### 4. APPLY-RECOMMENDED: `$repo` defaults to this working repository
- **Where:** `scripts/tests/run.sh:101`, `repo=$repo_root # replaced by the throwaway repository before any test runs`.
- **What reads it:** nothing outside a test. `run_test` sets `repo=$template` at line 272, and `own_repo` sets its own copy. Top-level code in the case files does not read `$repo`; I checked all eight files.
- **Change:** delete the line. With `set -u`, a future stray use outside a test then fails instead of pointing at the real tree. Optionally, `real_state` at line 103 can use `$repo_root` directly, and line 102 (`real_repo`) can go too.
- **Size:** -1 or -2 lines. **Risk:** low. Run `mise run check -- lint` afterwards: I expect shellcheck, which follows `source` into `lib.sh`, still to see `repo` as used, but I did not run it.

### 5. APPLY-RECOMMENDED: a parameter nothing passes
- **Where:** `scripts/tests/cases/rulesets.sh:15-19`. `gh_knows_rulesets` takes an optional fifth argument `[repo]`. All of its callers pass four arguments.
- **Change:** drop `[repo]` from the comment and the `local repo_name=${5:-$api_repo}` line, and use `$api_repo` in the 9 globs.
- **Note for code review:** the release-environment cases have a test where `--repo` succeeds (`test_happy_the_repo_flag_names_the_repository_gh_is_asked_about`); rulesets has none. If the code-review lane wants that test, keep the parameter and add the test instead.
- **Size:** -1 line. **Risk:** none.

### 6. APPLY-RECOMMENDED: `expect_no_writes` is defined twice
- **Where:** `scripts/tests/cases/rulesets.sh:33-36` and `scripts/tests/cases/release-environment.sh:26` define the same body.
- **Why it matters:** the second definition silently replaces the first in the main shell. That only works because each file's tests are forked after that file is sourced.
- **Change:** move one definition into `scripts/tests/lib.sh` next to `expect_no_calls`, and delete both copies.
- **Size:** -3 lines. **Risk:** none.

### 7. OPTIONAL (measure first; I expect the biggest time saving): drop the `wait` after every case file
- **Where:** `scripts/tests/run.sh:298-340`. Each of the 8 case files ends with `wait`. Then come a per-file result loop, a per-file `find -newer` check, and `reset_template` (lines 250-254).
- **Why it costs time:** at each of the 8 boundaries the job pool drains to the slowest test of that file. Because `compgen` lists tests by name, that file's `raging_` and `sad_` tests (the most numerous) start last.
- **Why the barrier is not needed for correctness:** a background job keeps the functions it was forked with. The next file can be sourced, and its helpers redefined, while the earlier jobs still run.
- **Change:**
  ```bash
  names=()
  for case_file in scripts/tests/cases/*.sh; do
    case_name=${case_file##*/}; case_name=${case_name%.sh}
    source "$case_file"
    all_tests=$(compgen -A function test_)
    for fn in $all_tests; do
      if <filter matches>; then
        if [ "$active" -ge "$jobs_at_once" ]; then wait -n || true; active=$((active - 1)); fi
        run_test "$fn" "${#names[@]}" &
        names+=("$fn"); active=$((active + 1))
      fi
    done
    for fn in $all_tests; do unset -f "$fn"; done
  done
  wait
  ran=${#names[@]}
  # one loop over "${!names[@]}" collects the results
  # one shared-repository check: the find -newer, status, refs, and HEAD checks
  #   of today's lines 334 and 341 together
  ```
  `reset_template`, `selected`, `first`, and the per-file loops go.
- **What changes:**
  - A test that writes into the shared repository is still a failed run. The message can no longer name the case file, which would be inexact anyway once files overlap.
  - Tests that run after it may also fail: the red gets noisier, but it can never turn green.
  - Nothing about the real repository, `gh`, or the key changes.
- **Size:** about -10 lines net. **Risk:** low to moderate, all of it in the runner's failure reporting.
- **QA (cheap):**
  - Run the full suite 3 times before and 3 times after, comparing the "(N s)" on the summary line. Apply if it saves at least 2 s.
  - Plant `touch "$template/build/x"` in one test and confirm the run still fails.

### 8. OPTIONAL (measure first): build the fake SDK once
- **Where:** `scripts/tests/lib.sh:162-168`. `fake_sdk` runs `mkdir -p` and `cp` per call. About 45 test runs call it (release-verify, and release-build through `build_ready`), so about 90 process starts.
- **Change:** build `$run_dir/sdk` once in `run.sh` right after the fakes are copied, and reduce `fake_sdk` to `export ANDROID_HOME="$run_dir/sdk"`. Tests keep calling it explicitly, so a test that does not ask for an SDK still has none.
- **The one test that changes the SDK:** `cases/release-verify.sh:126-135` removes the jar. Instead, point `ANDROID_HOME` at `$t/sdk` containing only `build-tools/$release_build_tools_version/lib/` with no jar. The check and its message are the same: "no apksigner at".
- **Risk:** low. The SDK is read by the fakes and never written. The end-of-run checks do not watch it, so a test that wrote into it would not be caught directly.
- **Size:** +3 / -3 lines. **Gain:** probably under 1 s wall.

### 9. OPTIONAL: `CLAUDE.md` repeats `TESTING.md`
`CLAUDE.md` loads in every session; `TESTING.md` calls itself the single source of truth for how the project tests.
- **`CLAUDE.md:190` (script tests).** Keep only what is a gotcha: tests run 8 at a time on a shared throwaway repository that tests only read (`own_repo` gives a copy to change); a test must not depend on another; a new `gh` answer is a `gh_rule` line; a new script goes into `build_template`; and the time is process starts on Windows (about 30 s; about 5 s on Linux). Point to `TESTING.md` for the isolation details.
- **`CLAUDE.md:193` (shellcheck).** Keep the SC2337 lesson ("under pipefail, a here-string, never a pipe into `grep -q`") and the per-file exclusion convention. Point to `TESTING.md:60` for the flags.
- **Bats reason.** The `run.sh:3-4` header and the `mise.toml:15-17` comment can shrink to "(spec section 10)". `TESTING.md` and the spec keep the reason.
- **Leave alone:** the spec callout (a dated record), `CHANGELOG.md` (release notes; the lead writes the lead-in at ship), and `docs/release.md:67-69` (a short runbook pointer).
- **Size:** about -150 words. **Risk:** none.

### 10. OPTIONAL: five SC2016 exclusions in the tests that a `\$` removes
- **Where:**
  - `cases/build-tools.sh:63-66` (2)
  - `cases/rulesets.sh:203`
  - `cases/release-environment.sh:158`
  - `cases/release-version.sh:80`
- **Change:** write the literal dollar inside double quotes, for example `"a/b\$(id)"` and `"build-tools/\$build_tools_version@\$build_tools_version"`. The strings are byte-for-byte the same, so the directive can go.
- **Also in `build-tools.sh:64-66`:** read `android-sdk.sh` once with `slurp` instead of two `$(<...)`.
- **Leave alone:** the SC2016 directives in `release-environment.sh:34` (jq) and `rulesets.sh:42` (JavaScript). Those programs are better kept in single quotes, and changing them would touch a release script.
- **Size:** -5 directives. **Risk:** none. This is a style call; some readers prefer single quotes for hostile text.

### 11. OPTIONAL: small process trims
Each is a one- or two-line change, and none changes what is checked.
- **`run.sh:86-89`:** copy the four fakes in one `cp` and mark them executable with one `chmod +x "$run_dir"/bin/*`. That is 2 process starts instead of 8. Keep the `chmod`: it covers a fake committed as 100644 from Windows (the exit-126 gotcha).
- **`run.sh:48-50`:** replace `env | sed` with:
  ```bash
  for name in $(compgen -e); do
    case $name in YAWTA_* | GH_* | GITHUB_* | FAKE_* | ANDROID_* | E2E_* | GIT_* | MISE_ORIGINAL_CWD*) unset "$name" ;; esac
  done
  ```
  This is the same set of names. It is easier to read than the escaped sed alternation, and the fakes already use `compgen -A export`.
- **`run.sh:299`:** `basename` becomes `${case_file##*/}` then `${case_name%.sh}`, saving 8 starts.
- **`cases/release-build.sh:29`:** `head_commit=$(git -C "$repo" rev-parse HEAD)` runs once per `build_ready`, about 22 git starts. Compute it once at the top of the case file, which runs in the main shell after `build_template`: `head_commit=$(git -C "$template" rev-parse HEAD)`. An `own_repo` copy has the same HEAD.
- **Risk:** very low. **Gain:** about 30 serial process starts at startup and about 20 git starts in the build cases.

### 12. OPTIONAL: test precision, two or three lines each
- **`cases/release-guard.sh:94-97`.** The test is named `..._a_lower_minor_and_a_lower_major` and uses `existing_releases v0.2.0 v1.0.0`. The guard stops at the first release it is not greater than (`release-guard.sh:58-66`), so v1.0.0 is never compared. A lower major is already shown by `test_raging_guard_checks_every_existing_release_not_only_the_first_or_last` (v1.2.3). Fix: drop v1.0.0 and rename the test to `..._a_lower_minor`. The ordering coverage the goal asks for is unchanged.
- **`cases/release-version.sh:39-40`.** The `-le 9999` assertion repeats the `expect_eq ... 10000` on the line above. Drop it.
- **`cases/release-build.sh:25-26`.** `printf 0 >"$t/aapt/status"` and `printf ok >"$t/gradle/mode"` repeat defaults that `run.sh:267` and `fakes/gradlew:9-10` already give. Drop them.

### 13. OPTIONAL, low value: template versions no test uses as a tag
- **Where:** the versions list at `run.sh:155`.
- **Which ones:**
  - v2.0.0 appears in no case at all.
  - v0.0.10, v0.0.999, v0.10.0, v0.999.999, v1.2.3, and v2100.0.0 appear only as text in a releases file or as arguments to `release_version`, never as a tag of the throwaway repository.
- **Change:** keep 0.0.9, 0.1.0, 0.1.999, 0.2.0, 0.3.0, and 1.0.0, and update the "13 versions" comment at line 115.
- **What is lost:** some incidental cross-checks, for example the guard finding 0.1.0's section in a changelog that also holds 0.10.0. The direct case for that is `test_edge_changelog_section_does_not_take_a_longer_version_for_a_shorter_one`.
- **Gain:** a smaller fixture, not time.

## DO-NOT-APPLY (considered and rejected)

- **D1. Merge the `java` and `aapt2` fakes into one script that dispatches on `$0`.** It saves about 15 lines but adds a dispatch, and each fake should mirror one real tool's interface.
- **D2. Add the failing rule ahead of `gh_knows_environment` in the failed-read tests** (`release-environment.sh:119-154`). It would replace the hand-copied rule prefixes, but it weakens the tests. With today's minimal rule sets, any call after the failure has no rule, so the fake records it as unexpected and the test fails. With the full set, extra reads would be answered silently.
- **D3. Drop `test_sad_verify_script_refuses_a_wrong_digest`** (`release-verify.sh:238`). The second half of `test_edge_verify_script_prefers_the_flag_to_the_environment` covers it, but it is the script-level wrong-digest case of the Phase 3 table. It costs about one script run.
- **D4. Fold the wrapped-keystore and padded-digest build edge cases** (`release-build.sh:91`, `:316`) into the happy build test. That saves two build runs, but it would test two properties under one name and make the happy path less obvious.
- **D5. Use the shared template instead of `own_repo` for build refusals before Gradle.** Fewer copies, but a stray write would surface only as a run-level failure, and each build test should stay independent.
- **D6. Drop the per-test `rm -rf "$t"`** (`run.sh:295`). The file deletions would then all happen at the end, in one process; whether that is faster on Windows is unmeasured.
- **D7. Remove SC2154 exclusions by other routes.**
  - A `.shellcheckrc` in `scripts/tests/` instead of the 8 per-case-file directives is a global switch, which the goal forbids.
  - Writing `${usage_tag:?}` in the release scripts would change a release script, and an empty argument would then fail with another message.
  - The `# shellcheck shell=bash` lines repeat `--shell=bash`, but they serve editors and hand runs.
- **D8. Replace the fast-import template with plain git commands.** It would be easier to read but about 30 more serial git starts at startup.
- **D9. Drop `-t`, the filter, the fake gh's `N@K` status, `expect_raw_out`, or the no-assertion check.** Each one is documented or used. `N@K` has one user (the failed second read), which is a Phase 3 table case, and `expect_raw_out` is the only check of trailing line ends.
- **D10. Drop the `[1-9][0-9]* ran ... 0 failed` line check in `run_script_tests`** (`check.sh:177-181`). It repeats the runner's exit status, but it is what catches a runner replaced by an empty script.
- **D11. Drop `test_sad_build_tools_versions_that_differ_are_not_in_agreement`.** It is the control that shows the agreement check can fail, which is the project's standing lesson.
- **D12. Fold the guard's ordering tests into the `release_version` tests.** The goal names version ordering at the guard.
- **D13. Remove `--severity=style`** (`check.sh:55`). It is shellcheck's default, but writing it out states the intent.

## Out of lane, one line each, for the other lanes

- **Code review:**
  - `cases/release-environment.sh:72`: the test named `..._apply_with_custom_policies_off_...` runs `--dry-run`. Rename it or drop the flag.
  - `cases/release-build.sh:72`: `expect_in "$(<"$t/gradle/keystore-path")" "ks"` passes for any path containing "ks", including a random `mktemp` suffix. `"$ks/"` would pin it.
- **Security:** shellcheck reads a `.shellcheckrc` from the scripts' directories and from the home directory. `--norc` in `run_shellcheck` (`check.sh:55`) would keep a planted rc file from silencing the `lint` step locally.

## What QA can try cheaply

- **1 and 2:** timing with `-t`, filtered to `rulesets`, `release-environment`, and `build_names`; for 2, also one input-check mutation.
- **3 to 6, 9, 10, 12:** docs, comments, or no-op rewrites. `mise run check -- lint` plus one full run of the script tests covers them.
- **7:** full-suite time, 3 runs before and after, plus the planted shared-repository write. Apply if it saves at least 2 s.
- **8 and 11:** full-suite time, plus the missing-apksigner test for 8.
