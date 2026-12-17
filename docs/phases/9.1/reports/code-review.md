# Phase 9.1 (release-script-tests): code-review lane report

Saved by the lead from the returned text, since the harness refused the agent its report file. Unchanged except that non-ASCII characters were replaced.


**Verdict: REQUEST CHANGES** (2 blocking, 8 advisory)

Subject: branch `phase-9.1/release-script-tests` at `b20782c`, draft pull request 13 (`check` SUCCESS on that head). I reviewed `git diff main...HEAD` (36 files). I only read: `git`, grep, file reads, and read-only `gh` (the pull request, the run logs of CI 50142515490 and of the v0.7.0 release run). I ran no gate, no tests, no Gradle and no WSL. I edited nothing.

## Findings

### 1. BLOCKING: `rulesets.sh` ignores a failed settings read and a failed settings write, and no test covers either

- **Where:** `scripts/rulesets.sh:107` (`echo "settings now:  $(gh api "repos/$repo" --jq "$settings")"`) and `scripts/rulesets.sh:110-112` (`echo "settings set:  $(gh api --method PATCH ...)"`).
- **Why it fails open:**
  - In bash, a simple command whose argument holds a command substitution returns the status of the command itself, here `echo`. `set -e` never sees the failure of `gh`.
  - A failed read prints `settings now:  ` and the dry run ends 0.
  - A failed PATCH prints `settings set:  ` and the apply continues to the listing and ends 0. The real `gh api` exits 1 on an HTTP error and prints the response body, so the line would read `settings set:  {"message":...}` and the exit would still be 0.
- **Why no test sees it:**
  - No case makes these calls fail.
  - `scripts/tests/cases/rulesets.sh:103` asserts only that `settings set:  ` is printed, and the failure prints that too.
- **Why it blocks:**
  - The goal names "a failed API read that must stop the script".
  - The changelog (`CHANGELOG.md:11`) and the implementer report say a failed `gh` read is covered.
  - Phase 3 QA finding 6 was the same class in the sibling script, and that one was fixed.
  - `release.yml` does not use `rulesets.sh`, so fixing it does not change what a release does.
- **Fix:**
  - Script:
    ```bash
    now=$(gh api "repos/$repo" --jq "$settings") || fail "cannot read the merge settings of $repo"
    echo "settings now:  $now"
    ...
    set_now=$(gh api --method PATCH "repos/$repo" -F ... --jq "$settings") || fail "cannot set the merge settings of $repo"
    echo "settings set:  $set_now"
    ```
  - Two tests. In each, add the failing rule before `gh_knows_both` (the first matching rule wins):
    - The settings read fails on a dry run: exit 1 and the reason on stderr.
    - The PATCH fails on an apply: exit 1 and no `rulesets now:`.
  - Optional: `# shellcheck enable=check-extra-masked-returns` (SC2312) at the top of the release scripts, so the linter finds this class next time.

### 2. BLOCKING: the "fakes first on PATH" check runs in the runner's shell, not in the shell the scripts run in

- **What is checked, and where:**
  - `scripts/tests/run.sh:91-94` checks `command -v gh` and `java` in the runner's own bash.
  - The scripts under test run in whatever bash `usage bash` starts (`scripts/tests/lib.sh:118`).
- **Why that is Git Bash on Windows today:**
  - It is Git Bash only because `run.sh:54` sets `USAGE_SHELL_BASH`. usage 6.0.0 builds that name from a `USAGE_SHELL_` prefix; the string is in its binary.
  - Without the variable, usage starts the WSL launcher from the system directory. The implementer saw exactly that on this machine (implementer report line 38).
  - The user-level mise configuration on the development machine notes that newer usage releases read `USAGECLI_SHELL_BASH`. A routine usage bump therefore reopens the gap.
- **What changes inside WSL:**
  - WSL puts its own directories before the appended Windows PATH, so a `gh` installed in WSL is found before the fake.
  - Variables exported on the Windows side arrive only through `WSLENV`.
  - If `usage_dry_run` does not arrive, `rulesets.sh:23` reads it as `false`, and every `--dry-run` test becomes an apply against the default `--repo` (`rulesets.sh:22`), which is the real repository. The PUT, POST and PATCH would send the template's weaker rulesets to the real repository.
  - Preconditions: WSL with `node` and an authenticated admin `gh`. I could not check these, and must not.
- **Why it blocks:** the goal says "A test that would reach the network or a real gh fails". Today that holds only through one variable of one usage version.
- **Fix:**
  - Before the first test, run one probe through the same path `run_in` uses:
    - a probe script with `#USAGE flag "--x <x>"` that runs `[ "${usage_x:-}" = ok ] || exit 3; gh probe`;
    - started as `(cd "$run_dir" && FAKE_GH_DIR="$run_dir/probe-gh" usage bash probe.sh --x ok)`, with an empty `$run_dir/probe-gh/rules` file containing one rule, `probe 0 -`;
    - exit 2 unless `$run_dir/probe-gh/calls` holds `probe` (the fake answered, and the variables arrived) and the probe's `uname -s` equals the runner's.
  - Also export `USAGECLI_SHELL_BASH` next to `USAGE_SHELL_BASH`.

### 3. ADVISORY: the fake apksigner's default output is a form the real tool does not print for this APK

- **What the real tool prints:**
  - The Phase 3 implementer report (line 198) says `apksigner verify --print-certs -v` on the v2-only release APK prints `V2 Signer: certificate SHA-256 digest:`, "not the `Signer #1` form".
  - The v0.7.0 release log shows scheme lines for v1, v2, v3, v3.1, v3.2 and v4.
- **What the fake prints:**
  - `apksigner_ok` (`scripts/tests/lib.sh:177-189`) prints only v1/v2 lines and `Signer #1 ...` lines.
  - Its comment at `lib.sh:178` says the digest is printed again for each scheme; the code does not do that.
- **Effect:**
  - Only `cases/release-verify.sh:177` has a `V2 Signer:` line, and that case also carries a `Signer #1` line with the same digest.
  - So narrowing `scripts/lib/release.sh:142` to `s/^Signer #[0-9]* certificate SHA-256 digest: //p` would pass all 139 tests. The real release would then fail with "0 distinct signing certificates", after the tag is pushed. That is the failure mode this phase exists to move before the tag.
- **Fix:**
  - Make `apksigner_ok` print the line shapes of a real v2-only run (QA captures them; see the QA claims), with the names and digests made up.
  - Keep one case with the `Signer #1` form.
  - If the real output has `public key SHA-256 digest` lines, add a case showing they are not taken for the certificate.
  - Correct the `lib.sh:178` comment.

### 4. ADVISORY: configuration from outside the repository can relax the lint step

- **Where:** `scripts/check.sh:55`.
- **How it can be relaxed:**
  - shellcheck reads `.shellcheckrc` from each script's directory upward, past the repository root, and from the user's configuration directory.
  - It also prepends `SHELLCHECK_OPTS` to its arguments.
  - Either can add exclusions or raise the severity, so "a planted violation turns the gate red" becomes a property of the machine.
- **Why it matters here:** `check.sh:13-17` states the opposite principle for Gradle (flags on the command line so no machine can relax them). That is the class Phase 3 QA finding 3 closed.
- **Today:** none of these is present on the development machine. I checked every directory above the repository, the home directory, and the variable.
- **Fix:** `env -u SHELLCHECK_OPTS shellcheck --norc -x --shell=bash --source-path=SCRIPTDIR --severity=style "${files[@]}"`.

### 5. ADVISORY: the real-repository guard misses tags and passes when git fails

- **Where:** `scripts/tests/run.sh:103-104` and `:346-350`.
- **(a) Git errors are hidden.** `real_state` hides git's exit status inside `printf "$(git ...)" "$(git ...)"`, so two failed reads compare equal. The snapshot is also taken after `HOME` and `GIT_CONFIG_GLOBAL` were replaced (`run.sh:67-69`). On a machine that needs a `safe.directory` entry from the user's git config, both calls fail, and the check compares two empty strings.
- **(b) Refs are not compared.** In this repository the most dangerous thing a test could leave behind is a local `v*` tag, since pushing it starts the release workflow. Neither `HEAD` nor `git status` shows one. The template side already compares `for-each-ref` (`run.sh:249`, `:341`).
- **(c) The default points at the real repository.** `run.sh:101` sets `repo=$repo_root` "until replaced". If `run_test` ever stopped setting it, `own_repo`-less release-build tests would run `rm -rf app/build/outputs/apk/release` in the real tree.
- **Fix:**
  - Make `real_state` fail on any git error, and exit 2 if either snapshot fails.
  - Add `git for-each-ref refs/heads refs/tags` and `git stash list`. Leave out `refs/remotes`, which a concurrent fetch can move.
  - Set `repo=` to a path that does not exist.

### 6. ADVISORY: other ways the runner can report a pass that did not happen

- **(a) A test job that dies counts as passed.** The collector at `run.sh:324-330` counts a test as passed when no `failures.N` file exists. A job killed before `run.sh:291-294` (an external kill, a crash of its bash) writes none.
  - Fix: write `$run_dir/done.N` as the job's last step, and count a missing marker as "did not finish".
- **(b) A case file can drop out silently.**
  - `source "$case_file"` (`run.sh:301`) is unchecked. A case file that stops early (a top-level `return`, a parse error) contributes fewer tests or none, and the total stays above zero.
  - Lint catches parse errors only in the full gate, not in `mise run check -- test` or `run.sh` alone.
  - A file in `cases/` that does not end in `.sh` is ignored.
  - Fix: fail when `source` fails, when a case file defines no `test_` function, or when `cases/` holds any other file.
- **(c) Tag names are not enforced.** `TESTING.md:61` says names are `test_<tag>_<what>`; nothing checks it (the Kotlin rule lives in `banned`).
  - Fix: refuse a selected name that does not match `^test_(happy|sad|raging|edge|corner)_`.
- **(d) An interrupted run leaves tests running.**
  - Jobs started with `&` in a non-interactive bash ignore SIGINT. Ctrl-C ends `run.sh` and its EXIT trap deletes `$run_dir` while up to eight tests keep running. On Windows the removal can fail on open files and leave the temporary directory behind.
  - Fix: `cleanup() { kill $(jobs -p) 2>/dev/null; wait; rm -rf "$run_dir"; }`.
- **(e) A new release script gets no tests.** `build_template` names the scripts it copies (`run.sh:159`). A new `scripts/release-*.sh` is linted, but nothing requires a case for it.
  - Fix: fail when a `scripts/release-*.sh` is missing from that list.

### 7. ADVISORY: the gotcha "`mise run` is not affected" depends on configuration outside the repository

- **The claim:** `CLAUDE.md:191`.
- **What the repository records:** `mise.toml` sets no task shell. The user-level mise configuration on the development machine notes that mise runs tasks through `cmd /c` on Windows by default.
- **Why `mise run` reaches Git Bash on the development machine:** the user-level configuration (outside the repository) sets `windows_default_inline_shell_args` and `windows_default_file_shell_args` to Git Bash by full path. Both go through a wrapper that exports `USAGE_SHELL_BASH`, after mise strips every `usage_*` variable.
- **Effect:**
  - The same configuration's comment says mise ignores those two settings in project configuration.
  - The claim holds on this machine for that reason only. A fresh Windows clone gets `cmd /c`.
  - Related: `mise exec -- bash scripts/tests/run.sh` (`CLAUDE.md:75`) finds `bash` by PATH order. From PowerShell that is the WSL launcher, and `run.sh` stops at its tool check. That is loud, so harmless.
- **Fix:**
  - State what makes `mise run` work: the two settings and the variable, set at user level.
  - Say that a Windows contributor needs them.
  - Note that newer usage releases read `USAGECLI_SHELL_BASH` (ties to finding 2).

### 8. ADVISORY: gate time (about 39 s against about 30 s); a cheap, safe saving

- **Evidence:** the implementer measured 35 s standalone, 28-29 s inside the gate, plus about 4 s of shellcheck.
- **Cause:**
  - `run.sh:320` waits for every test of a case file before it sources the next.
  - With 8 slots and 3/22/20/14/25/24/10/17 tests per file, the last round of most files runs with most slots idle. For example, release-guard is 3x8+1, rulesets 2x8+1, build-tools 3.
- **Fix:**
  - Fork every file's tests into one pool without the per-file `wait`.
  - Collect results and run the shared-template check once at the end. A failure is no longer attributed to a file; the verdict is unchanged.
  - This is safe: a forked job keeps its own copy of the functions, and the parent forks all of a file's tests before it sources the next file.
  - Estimated saving: a few seconds, not measured.
- **Docs:** the spec callout (`spec:506`) says "add about 30 seconds"; write the measured figure. Whether 35-39 s is acceptable is the lead's call.

### 9. ADVISORY: coverage gaps and weak assertions

- **Guard without an `[Unreleased]` heading:**
  - No test has a changelog without any `[Unreleased]` heading (must pass), or with `## [Unreleased]` followed only by `### Added` (must pass). Both were Phase 3 fix-round verification cases.
  - A change that demanded exactly one heading would go unseen.
  - Fix: two commits in the template history, placed before the tip so `v0.5.0` stays `HEAD`.
- **Bare exit-status asserts:** `cases/rulesets.sh:138-154` (both failed-read tests) assert only exit 1 and no writes, which any early failure gives (for example `node` failing).
  - Fix: add `expect_err "fake gh: failing on purpose"` and an `expect_call` of the read.
- **Failed writes:** no test shows that a failed write stops the script (`release-environment.sh:75`, `:82-83`, `:89`; `rulesets.sh:94-95`, `:100-101`), nor the environment script's failed body read (`release-environment.sh:73`). They do stop today. `gh_rule` with status 1 makes each a three-line test.
- **Removal line printed twice:** Phase 3 QA finding 4's fix made a successful build print `removed the keystore directory` once. `cases/release-build.sh:52` checks only that it appears.
  - Fix: `expect_eq "$(grep -c 'removed the keystore directory' <<<"$err")" 1`.
- **Weak keystore-path check:** `cases/release-build.sh:72` (`expect_in ... "ks"`) passes for any path containing "ks", such as a user name or the random temporary name.
  - Fix: assert `${path//\\//}` ends in `/ks/release.p12`.
- **Gradle call checked by substring:** `cases/release-build.sh:61-66` would still pass with an appended `-Pyawta.signed=false` or an extra task.
  - Fix: `expect_eq` on the whole line (the commit is known).
- **Writes spelled `-X`:** `expect_no_writes` (rulesets and environment cases) matches only `--method`; also match `-X `.

### 10. ADVISORY: docs

- `scripts/lib/release.sh:8-12` still says "No gate step reads this line, so a Build Tools bump that misses it fails only the release build". That is false now; point at `cases/build-tools.sh`.
- `CLAUDE.md:190` says "about 30 seconds for 137 tests". There are 139; drop the count and give the measured time.
- The list of removed variables differs in four places:
  - `run.sh:18-19`: YAWTA_, GH_, GITHUB_, GIT_
  - `CLAUDE.md:190`: adds FAKE_, ANDROID_
  - `TESTING.md:62` and `spec:506`: YAWTA_, GH_, GITHUB_, ANDROID_, GIT_
  - the code (`run.sh:50`): also FAKE_, `MISE_ORIGINAL_CWD`, E2E_

  Keep one list, or "see `run.sh`".
- `run.sh:59` advises "set TMPDIR elsewhere", but `run.sh:51` unsets `TMPDIR` before `mktemp`, so the advice cannot work.
- `cases/release-build.sh:34` documents `build_refused`; the function is `refused_before_gradle`.
- On Windows the runner prints `139 passed` and nothing says that the keystore-mode assertion (`cases/release-build.sh:74-76`) is skipped there, or that the CR mutations bite only on Linux. `TESTING.md:64` says so, but the gate output does not. Print one line when `uname -s` is not Linux.

## Coverage against the goal and the Phase 3 failure tables

| Case | Test |
|---|---|
| Each guard condition refused alone; all met; annotated tag; `--main`; `--releases` relative | yes (`cases/release-guard.sh`) |
| Version order across major, minor, patch | yes (edge and sad cases, plus `release-version.sh`) |
| CRLF release list (file and gh) | yes; the strip bites on Linux only |
| Missing, empty, doubled, dateless section; non-empty `[Unreleased]`; two headings; CRLF | yes |
| No `[Unreleased]` heading passes; headings-only `[Unreleased]` passes | **no** (finding 9) |
| Each signing input missing or blank, named exactly, no value printed | yes (one form per name; leak check on every run) |
| Wrong digest; not a SHA-256; apksigner fails; 0 or 2 signers; 2 certificates | yes; real output form only partly (finding 3) |
| Failed API read stops: guard, environment (3 reads), rulesets (list, one ruleset) | yes |
| Failed API read/write stops: rulesets settings read and PATCH | **no, and it does not stop** (finding 1) |
| Failed write (PUT/POST/DELETE) and the environment body read stop | **no test** (they do stop) |
| Ruleset differing only in rule order; API defaults ignored | yes |
| Dirty tree refused (build, rulesets apply) | yes |
| Keystore gone before aapt2 and apksigner; secrets hidden from them; umask | yes; the mode check runs on Linux only |
| Interrupt traps, removal retry, jq programs, signed build | not tested, by design, and documented |

## Verified by reading, no finding

- **Release scripts are unchanged.** The release scripts and `scripts/lib/release.sh` gained only shellcheck comments. None starts with `#USAGE`, so usage does not parse them.
- **SDK strings are unchanged.** `scripts/android-sdk.sh` produces the same package string and `apksigner_jar` path as before.
- **The SC1087 change has no effect.** `${silencers}` in `check.sh` changes nothing.
- **The here-string changes are right.**
  - With `pipefail`, `grep -q` leaving early can kill the `printf` side with SIGPIPE, the pipeline fails, and `&& echo 1 || true` reads a hit as no hit. The `e2e` change keeps the old meaning, including the no-match and unreadable-file cases.
  - The extra trailing newline of `<<<` cannot create or remove a match for these patterns.
  - NUL bytes were already lost in the earlier `$(...)`.
  - Residual: bash 5.1+ writes a here-string that does not fit the pipe buffer to a temporary file. If the temporary directory cannot be written, grep does not run and the redaction check reads "no hit", with a visible bash error. That is much rarer than the SIGPIPE case. A fail-closed form writes each file once to a checked `mktemp` file and treats grep status 2 as an error.
- **`release:version` is gone.** The only references left are history, the changelog, and the new `docs/release.md` sentence. The guard and the build both call the library.
- **One Build Tools variable.** `cases/build-tools.sh` reads the three real files and fails on any difference or non-version. No other code place names the version.
- **`mise.toml` and `mise.lock`:** shellcheck entries only, for linux-x64 and windows-x64, in the same shape as the other tools.
- **`run_shellcheck`:**
  - It picks up new, untracked, and extensionless files under `scripts/`.
  - It fails on none found.
  - A file under `scripts/` that is not shell would turn the step red, which fails closed.
- **`run_script_tests`:** it fails on a deleted or emptied `run.sh` and on 0 ran. No filter can reach it.
- **CI runs both.** Run 50142515490 printed `lint: shellcheck 0 findings in 27 scripts` and `script tests: 139 ran, 139 passed, 0 failed (3 s)` on ubuntu-latest, where the Linux-only assertion runs.
- **Isolation:** each test has its own `$t`, `TMPDIR` and fake directories. The shared template is only read; concurrent `git status` refreshes of its index are opportunistic and pruned from the `find` check.
- **Docs:** the added lines are ASCII and not hard-wrapped, and the changelog entries are under `[Unreleased]`.

## Claims for QA (exact steps)

1. **Finding 1.** Add temporarily to `scripts/tests/cases/rulesets.sh`:
   ```bash
   test_raging_qa_settings_read() { gh_rule "api repos/$api_repo --jq *" 1 -; gh_knows_both; run_script rulesets --dry-run; expect_status 1; }
   test_raging_qa_patch() { gh_rule "api --method PATCH repos/$api_repo *" 1 -; gh_knows_both; run_script rulesets; expect_status 1; }
   ```
   - Run `mise exec -- bash scripts/tests/run.sh qa_`.
   - Predicted today: both FAILED, with exit status 0.
   - With the fix: both pass. Revert with `git checkout -- scripts/tests/cases/rulesets.sh`.
2. **Finding 3.** Capture the line shapes of the real tool without values:
   ```bash
   mise exec -- java --enable-native-access=ALL-UNNAMED -jar .android-sdk/build-tools/37.0.0/lib/apksigner.jar verify --print-certs -v -Werr app/build/outputs/apk/debug/app-debug.apk | sed -E 's/: .*/: <value>/'
   ```
   - Then change `scripts/lib/release.sh:142` to `sed -n 's/^Signer #[0-9]* certificate SHA-256 digest: //p'` and run `mise exec -- bash scripts/tests/run.sh certificate`. Predicted: all pass.
   - With the same change, run `mise run release:verify -- app/build/outputs/apk/debug/app-debug.apk --expected <the debug certificate digest>`. Predicted: "0 distinct signing certificates".
   - Revert. Keep digests out of the report.
3. **Finding 4.** Plant `rm -f $unquoted_qa` in a copy outside the repository, or take any script with a planted SC2086.
   - `SHELLCHECK_OPTS=--exclude=SC2086 mise exec -- shellcheck -x --shell=bash --source-path=SCRIPTDIR --severity=style <file>`. Predicted: exit 0.
   - `env -u SHELLCHECK_OPTS ... shellcheck --norc ...`. Predicted: SC2086, exit 1.
4. **Finding 5.** Add temporarily `test_happy_qa_tag() { note_assert; git -C "$repo_root" tag qa-probe-91; }`.
   - Run `mise exec -- bash scripts/tests/run.sh qa_tag`. Predicted: `1 ran, 1 passed`, exit 0, with the tag created.
   - Then `git tag -d qa-probe-91` and revert the case file.
5. **Finding 7.**
   - `mise settings get windows_default_inline_shell_args` (do not paste the value; it holds a home path).
   - Then `MISE_WINDOWS_DEFAULT_INLINE_SHELL_ARGS="cmd /c" mise run changelog:section -- 0.7.0`. Predicted: it does not reach Git Bash.
   - Confirm in mise's settings documentation that these two settings are refused in project configuration.
6. **Finding 8.** On a clean tree run `time mise exec -- bash scripts/tests/run.sh` three times, then three times with the single-pool change, and report the medians.
7. **Finding 2.** Verify by reading only: `run.sh:91` checks the runner's shell, not the shell `usage bash` starts. Do not reproduce in WSL unless the lead allows it and `gh` is confirmed absent there. If it is reproduced, use only a dry-run case and never the apply cases.
8. **CR and umask mutations.** The implementer showed these bite only under WSL, never in CI. Optional: one CR mutation on a throwaway branch's CI run, for example removing `tr -d '\r'` at `rulesets.sh:86`. Predicted: `carriage_returns_in_the_ids_of_gh_are_dropped` FAILED in CI.
