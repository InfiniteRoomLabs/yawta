# Phase 9.1 (release-script-tests) -- security lane report

Saved by the lead from the returned text, since the harness refused the agent its report file. Unchanged except that non-ASCII characters were replaced.


Verdict: **BLOCK**. There is 1 blocking finding and 7 advisory ones. The blocking fix is a few lines in `scripts/tests/run.sh` and two case files. No release script and no workflow has to change.

Reviewed read-only on 2026-12-17: branch `phase-9.1/release-script-tests` at `b20782c` (draft pull request 13), `git diff main...HEAD` (36 files, 8 commits). No tracked file was changed and nothing was committed. Nothing was run with `mise`, Gradle or the script tests. No repository setting was changed and no secret value was read. The section "What this lane ran" at the end lists every command.

Summary for the lead:
- **What holds:**
  - Every release script is unchanged in behaviour; the diff adds only comment lines.
  - `.github/` is untouched.
  - The signing job is its own job on its own runner. Nothing a test writes can reach it.
  - The shellcheck pins are the official assets, and their SHA-256 values match GitHub's published digests.
- **What does not hold (blocking):** The tests keep the real `gh` out by `PATH` order alone, and `run.sh` checks that order only in its own shell.
  - Every script under test starts a new bash, which reads `BASH_ENV`. The development machine sets that variable, and `run.sh` leaves it in place.
  - Thirteen tests run `rulesets` or `release-environment` without `--dry-run` against the real repository name; a fourteenth stops before any `gh` call.
  - If the real `gh` is ever reached, it writes before any assertion can fail.
- **The gate can pass without having checked everything:**
  - A test whose job dies counts as passed.
  - shellcheck reads `SHELLCHECK_OPTS`, rc files, and (new in 0.12.0) keys in `.editorconfig`.
- **Redaction check:** The fix is correct. The old form missed more than the implementer thought: two tracked files are three to four times the pipe buffer. History deserves one rescan.
- **`docs/release.md`:** The advice to delete a release, keep its tag and re-run is wrong for a published release now that releases are immutable. With `gh`'s draft-first upload, the realistic leftover is a draft. Corrected text is in finding 5.

## Findings

### BLOCKING

**1. BLOCKING -- only `PATH` order keeps the real `gh` out of the tests; `BASH_ENV` is not cleared, and 13 write tests name the real repository.**

- **Where:**
  - `scripts/tests/run.sh:48-50` (the unset list), `:67` (`HOME`), `:91-94` (the `PATH` check, run in `run.sh`'s own shell only), `:168-169` (the fixture rulesets).
  - `scripts/tests/lib.sh:118` (`usage bash` starts each script as a new non-interactive bash).
  - `scripts/tests/cases/rulesets.sh:8` (`api_repo=InfiniteRoomLabs/yawta`), with runs without `--dry-run` at `:96`, `:123`, `:132`, `:140`, `:150`.
  - `scripts/tests/cases/release-environment.sh:8`, with runs without `--dry-run` at `:53`, `:64`, `:82`, `:94`, `:104`, `:113`, `:123`, `:134`, `:149`.
- **Evidence:**
  - A non-interactive bash reads the file named by `BASH_ENV` before the script's first line. Each `usage bash scripts/<name>.sh` is such a bash.
  - The unset list (`YAWTA_`, `GH_`, `GITHUB_`, `FAKE_`, `MISE_ORIGINAL_CWD`, `ANDROID_`, `E2E_`, `GIT_`) leaves these in place: `BASH_ENV`, `ENV`, `CDPATH`, `usage_*` and `USAGE_*`, `XDG_CONFIG_HOME`, and the proxy variables.
  - The development machine sets `BASH_ENV` as a user-level variable, so every gate run there inherits it. This lane saw it set in its own shell. It names a file outside the repository; that file's content is not quoted here, and today it does not change `PATH`.
  - The check that the fakes come first (`:91`) sees only `run.sh`'s own `PATH`, before any child has read `BASH_ENV`.
  - Replacing `HOME` (`:67`) does not isolate the real `gh` on Windows. `gh` takes its configuration directory from `GH_CONFIG_DIR`, then `XDG_CONFIG_HOME`, then `%AppData%` on Windows (`go-gh` `pkg/config/config.go`, `ConfigDir`). Its token is in the system credential store.
  - On this machine a real GitHub CLI sits later on `PATH` than the fakes. It is logged in to github.com with `repo` scope as the admin account that the lead pushes release tags with.
  - The throwaway rulesets differ from the real ones:
    - `main.json` has no `pull_request` rule and no `required_status_checks` rule, and it adds `required_linear_history`.
    - `tag-creation.json` has `bypass_actors: []`.
- **Scenario:**
  - The trigger is one line added to that `BASH_ENV` file: a `PATH` line or a tool-manager activation, both common in a file meant for agent shells, that puts the GitHub CLI ahead of the fakes.
  - On the next `mise run check`, `run.sh`'s check passes and every script under test resolves `gh` to the real CLI.
  - `rulesets` without `--dry-run` then PUTs the fixture `main.json` onto the real `main` ruleset (at `:96`, `:132`, `:140`, `:150`; with the real CLI the reads that the fake fails succeed, so those runs reach the PUT):
    - pull requests are no longer required;
    - the `check` run is no longer required;
    - with linear history required, the next `gh pr merge --merge` is refused.
  - It PUTs the fixture `tag-creation.json`, so nobody can create a `v*` tag, the admin included. It then PATCHes the merge settings.
  - Each `release-environment` run PUTs the real environment (see finding 5 on the admin bypass).
  - The tests fail only after these writes, and the cause of the red is not obvious.
- **Not happened:** The live rulesets read `updated_at` 2026-12-14 and equal the committed files. The merge settings are as the files ask.
- **Why blocking:** The phase's acceptance says "A test that would reach the network or a real gh fails". As built, a real `gh` that is reached writes first. The precondition is one line away on the machine where the gate runs, and the fix costs minutes.
- **Fix** (a and c are the minimum; b and d are cheap):
  - a. At the top of `run.sh`:
    - `unset BASH_ENV ENV CDPATH SHELLCHECK_OPTS`.
    - Add `usage_` and `USAGE_` to the prefixes the `sed` removes.
    - Then set `USAGE_SHELL_BASH` on every platform: `$BASH` on Linux, the `cygpath -w` form on Windows. Today it is set only when `cygpath` exists, so on Linux an inherited value chooses the shell of every script under test.
  - b. Tripwires, so that a real `gh` cannot talk to github.com. After the unset:
    - `export GH_HOST=script-tests.invalid GH_TOKEN=not-a-token GH_ENTERPRISE_TOKEN=not-a-token GH_CONFIG_DIR="$run_dir/gh-config"`
    - `export HTTPS_PROXY=http://127.0.0.1:9 HTTP_PROXY=http://127.0.0.1:9 https_proxy=http://127.0.0.1:9 http_proxy=http://127.0.0.1:9 ALL_PROXY=http://127.0.0.1:9 NO_PROXY=`
    - The fakes ignore all of these.
  - c. Pass `--repo example-owner/example-repo` (a repository that does not exist) to every run of `rulesets` and `release-environment` without `--dry-run`, and change the expected API paths to match. Keep the default repository in dry-run tests only. `release-environment.sh:169-173` already shows that `--repo` replaces it.
  - d. Optional: a canary test that starts a two-line script through `usage bash` exactly as `run_in` does, and expects `command -v gh` to print the fake. That checks the `PATH` a child sees, not only `run.sh`'s.
- **QA** (touches no GitHub; never put the real CLI into the scratch directory):

```bash
d=$(mktemp -d)
printf '#!/usr/bin/env bash\necho called >>"%s/marker"\nexit 1\n' "$d" >"$d/gh"; chmod +x "$d/gh"
printf 'PATH="%s:$PATH"\n' "$d" >"$d/canary-env"
BASH_ENV="$d/canary-env" mise exec -- bash scripts/tests/run.sh rulesets >build/qa-bash-env.log 2>&1; echo "status $?"
[ -e "$d/marker" ] && echo "a gh other than the fake was called by a script under test"
rm -rf "$d"
```

  - Expected today: the marker exists and the rulesets tests fail.
  - Expected after fix a: no marker, and the tests pass.

### ADVISORY

**2. ADVISORY (fix commit) -- a test counts as passed when its failure file is missing, so a job that dies or never starts passes.**

- **Where:** `scripts/tests/run.sh:260-296` (`run_test`, which copies failures to `$run_dir/failures.<n>` only at its end), `:322-332` (passed means that file is missing or empty), `:301` (`source "$case_file"`, status ignored under `set -uo pipefail`), `:354` (the only count floor is 1).
- **Evidence:** Each of these leaves no `failures.<n>`, and the collector counts the test as passed:
  - the background job is killed (out of memory, a signal);
  - the fork for `run_test ... &` fails (`fork: Resource temporarily unavailable` happens under Git Bash with 8 jobs);
  - `$t` or `failures.<n>` cannot be written (a full disk).
- In each case the "made no assertion" check never runs, because it runs inside `run_test`.
- A case file that stops sourcing partway (a syntax error) defines only the tests before the error. The rest silently do not run.
- The full gate is safe from the syntax error, because the `lint` step parses every case file first. `mise run check -- test` alone is not.
- **Fix:**
  - `run_test` writes `$run_dir/result.<n>` (`pass` or `fail`) as its last action, and the collector counts a missing result as a failure.
  - `source "$case_file" || { echo "...cannot load $case_file"; exit 2; }`
  - With no filter, fail when a case file yields no test.
- **QA:**
  - Insert as the first line of `run_test`: `[ "$1" != test_happy_build_signs_checks_and_writes_the_release_files ] || kill -KILL "$BASHPID"`
  - Run `mise exec -- bash scripts/tests/run.sh release-build`.
  - Expected today: `... ran, N passed, 0 failed`, status 0. Expected after the fix: 1 failed.
  - Restore with `git checkout -- scripts/tests/run.sh`.

**3. ADVISORY (fix commit) -- shellcheck can be switched off from outside `check.sh`, without a red.**

- **Where:** `scripts/check.sh:55`.
- **Evidence** (shellcheck's manual page and its 0.12.0 changelog, read from the upstream repository):
  - `SHELLCHECK_OPTS` is prepended to every command line. `-e`/`--exclude` accumulates, so `SHELLCHECK_OPTS='-e SC2086,...'` in the environment silences those codes.
  - Unless `--norc` is given, shellcheck reads `.shellcheckrc` from the script's directory and every parent. Failing that, it reads `%APPDATA%\shellcheckrc` or `~/.shellcheckrc`. `disable=all` is valid.
  - New in 0.12.0: the `shellcheck.*` keys of `.editorconfig` are read too. This repository commits a `.editorconfig` with a `[*]` section, which reviewers read as formatting configuration. One `shellcheck.disable=...` line there applies to every script.
  - In every case the step still prints `lint: shellcheck 0 findings`.
- **Related:** Four release scripts disable SC2154 for the whole file (`release-build.sh:30`, `release-guard.sh:25`, `release-verify.sh:11`, `changelog-section.sh:12`).
  - SC2154 is the check that catches a misspelled variable.
  - `set -u` catches a plain `$name` at run time, but not `${name:-}`. `release-build.sh` reads `${usage_keystore_dir:-}` and `${usage_out:-...}` that way. The tests cover both today.
- **Fix:**
  - `SHELLCHECK_OPTS= shellcheck --norc -x --shell=bash ...`. `--norc` also turns off `.editorconfig` reading. No rc file exists today, so this changes nothing now.
  - In `run_shellcheck`, fail on a `# shellcheck disable=` line without a following `# <reason>`, and on `disable=all`.
  - Narrow SC2154: read each `usage_*` once into a named variable (`tag=${usage_tag:?}`) with the directive on that line only.
- **QA:**
  - Plant `rm -f $qa_planted` at the end of `scripts/arch-gen.sh`.
  - Control: `mise exec -- shellcheck -x --shell=bash --source-path=SCRIPTDIR --severity=style scripts/arch-gen.sh` reports SC2086.
  - Then:
    - (i) `SHELLCHECK_OPTS='-e SC2086'` before the same command: no finding, status 0.
    - (ii) Add `shellcheck.disable=SC2086` under `[*]` in `.editorconfig`, without `SHELLCHECK_OPTS`: no finding.
    - (iii) Add `--norc` to (ii): SC2086 again.
  - Restore both files with `git checkout --`.

**4. ADVISORY (run as soon as possible, independent of the merge) -- `redaction-check.sh`: the fix is right; the old form missed more than reported, and two silent misses remain.**

- **Where:** `scripts/redaction-check.sh:84`, `:86`.
- **The SIGPIPE argument holds:**
  - `pipefail` is inherited by the command substitution.
  - When `grep -q` leaves at its first match while `printf` still has more than the pipe buffer (about 64 KiB) to write, `printf` ends with SIGPIPE (status 141), or with EPIPE and status 1 if SIGPIPE is ignored.
  - The pipeline then fails, `&& echo 1` is skipped, and `|| true` reads the hit as no hit.
- **The here-string form catches everything the pipe form caught:**
  - NUL bytes: the same in both forms. `content=$(content_of ...)` had already dropped them before either form saw the text.
  - Case and encoding: the same, since both use the same `grep` flags (`-i`) and the same locale.
  - The trailing newline the here-string adds changes no match.
- **Two silent misses remain** (each makes the check print "clean"):
  - Bash 5.1 and later (5.3 here) send a here-string larger than the pipe buffer through a temporary file. If that file cannot be made (a full disk, an unwritable or missing `TMPDIR`), bash skips `grep` with status 1, which reads as no hit.
  - Any `grep` error (status 2) also reads as no hit.
  - Fix: `if grep -qiF -- "$search" <<<"$content"; then hit=1; else rc=$?; [ "$rc" -eq 1 ] || { echo "redaction-check: grep failed ($rc) on $file; not clean" >&2; exit 2; }; fi`, and the same for the `-E` branch.
- **Correction to the implementer's report** ("the files it scans are small"):
  - `docs/superpowers/specs/2026-12-04-yawta-design.md` is 254779 bytes and `gradle/verification-metadata.xml` is 217075 bytes.
  - 46 commits on `main` added or changed one of them.
  - In staged mode the whole file went through the pipe, so a term anywhere but roughly the last 64 KiB could read as clean. A large `--range` diff had the same exposure. The root commit has no file over 64 KiB.
- **Rescan with the fixed script,** with the resolver configured. Prints commits and term numbers, never terms:
  1. `mise run redact -- --range 488521f20650b712701030fc0553a5263cd901c1..origin/main`
  2. `for c in $(git rev-list --reverse --no-merges 488521f20650b712701030fc0553a5263cd901c1..origin/main); do mise run redact -- --range "$c^..$c" >/dev/null 2>&1 || echo "redaction hit or error in $c"; done`. Step 2 catches a term added and later removed.
  - Anything found is already public and cannot be rewritten (R-12): stop and ask the owner.

**5. ADVISORY (fix commit, docs; plus one read-back) -- the settings of 2026-12-17 and what `docs/release.md` and the spec now get wrong.**

- **Read with `gh api`; all as the lead stated:**

| Setting | Read |
|---|---|
| Immutable releases | `enabled: true` (`enforced_by_owner: false`) |
| Secret scanning / push protection | `enabled` / `enabled` (non-provider patterns and validity checks `disabled`) |
| Dependabot alerts | on (`vulnerability-alerts` answers 204); automated security fixes off |
| Private vulnerability reporting | `enabled: true`; `SECURITY.md` points to it, so that file is now correct |
| `release` environment | `can_admins_bypass: false`, one `branch_policy` protection rule, policies: `tag v*` only |
| Alerts today | 0 secret-scanning alerts, 0 Dependabot alerts, 0 repository advisories |

- **Can a tag be used again after its release was deleted?** No. GitHub's "Immutable releases" page: "If you delete the immutable release, you can delete the tag, but you cannot reuse the same tag name." Immutability "will only apply to future releases": v0.1.0 to v0.7.0 read `immutable: false`, and an admin token can still replace their files. v0.7.1 will be the first locked release.
- **Does a failed `gh release create` with files leave a draft?**
  - Normally no. In `cli/cli` `pkg/cmd/release/create/create.go`, files make `gh` create a draft, upload, then publish, and `cleanupDraftRelease` deletes the draft when an upload or the publish call fails.
  - A draft is left only when:
    - the job is cancelled, times out (`timeout-minutes: 10`) or loses its runner in between; or
    - the deletion fails (`cleaning up draft failed` in the log).
  - A draft is not immutable, so deleting it frees the tag. The workflow's existence check (`release.yml:169-173`) lists releases with drafts included, so a re-run refuses while the draft exists.
  - A published release that is missing its files cannot come out of this workflow.
  - Edge case: if the publish call succeeds on the server but the client sees an error, `gh`'s cleanup deletes a published, immutable release, and that tag is burned.
- **Corrected text:** Replace `docs/release.md:103` with:

> - **`publish` failed while it created the release.** `gh release create` makes the release as a draft, uploads both files, and only then publishes it; when an upload or the publish call fails it deletes the draft itself, and a re-run of the failed jobs (`gh run rerun <run id> --failed`) is all that is needed. A draft is left only when the job was cancelled, timed out, or lost its runner in between, or when that deletion failed (the log ends with `cleaning up draft failed`); a re-run then refuses, because the list of releases includes drafts. Check that it is a draft (`gh release view vX.Y.Z --repo InfiniteRoomLabs/yawta --json isDraft --jq .isDraft` prints `true`); the owner deletes it (`gh release delete vX.Y.Z --repo InfiniteRoomLabs/yawta`, without `--cleanup-tag`) and re-runs the failed jobs. A draft is not immutable, so the tag can carry the release afterwards.
> - **A published release is never deleted.** Releases are immutable since 2026-12-17: once a release is published, its tag and its files are locked, and the tag of a deleted release can never carry a release again (GitHub, "Immutable releases"). A published release that is wrong is fixed by the next patch version. If a re-run is refused for a tag that has no release, the tag is burned the same way: release the next patch version. Immutability covers releases published after it was turned on: v0.1.0 to v0.7.0 are not locked; v0.7.1 is the first that is.

- **Replace `docs/release.md:107` with:** "Never move or delete a pushed `v*` tag, never delete a published release, and never upload a release asset by hand (GitHub refuses it on an immutable release)."
- **Replace `docs/release.md:58` with:**

> The environment setting "Allow administrators to bypass configured protection rules" is off since 2026-12-17 (`gh api repos/InfiniteRoomLabs/yawta/environments/release --jq .can_admins_bypass` prints `false`). Only the environment's settings page changes it: the PUT that `mise run release:environment` sends has no such field in GitHub's REST description, and whether a PUT without it turns the setting back on is not known, so read the value back after every run of that script.

- **Also out of date:**
  - The spec 12.2 callout (`2026-12-04-yawta-design.md:644`, "The environment reports `can_admins_bypass: true`") needs a `STATE AS OF 2026-12-17` callout listing the five settings.
  - `docs/progress.md:109` still lists them as open.
- **Read-back:** `scripts/release-environment.sh:73-75` PUTs on every run without `--dry-run`, and `state()` (`:54-66`) does not print `can_admins_bypass`. Add `can_admins_bypass` to the jq of `state()` so a reset is visible before and after. Until then, the lead reads it back after the next run.
- **Optional for "Checking a downloaded APK":** An immutable release carries a release attestation, which `gh release verify vX.Y.Z` and `gh release verify-asset vX.Y.Z <file>` check, if the installed `gh` has those commands. It proves the file is the one published under the tag, not who signed the APK.

**6. ADVISORY (carry to a later phase; `release.yml` is frozen in 9.1) -- the shellcheck pins are right; the release jobs now install shellcheck too.**

- **Pins, compared with the GitHub API** (`repos/koalaman/shellcheck/releases/tags/v0.12.0`):

| Platform | URL in `mise.lock` | Asset id | SHA-256 in `mise.lock` = GitHub `digest` |
|---|---|---|---|
| linux-x64 | `.../download/v0.12.0/shellcheck-v0.12.0.linux.x86_64.tar.xz` | 825569156 (matches `url_api`) | `28827970...b5dc754`, equal |
| windows-x64 | `.../download/v0.12.0/shellcheck-v0.12.0.zip` | 825569174 (matches `url_api`) | `42c9b96f...7418507`, equal |

- **Release and trust:**
  - Both assets were uploaded by `github-actions[bot]` on 2026-12-03, 14 days before the pin (2026-12-17).
  - v0.12.0 is the newest release (previous: v0.11.0, 2025-08-04). The tag is an annotated tag object.
  - 0 published security advisories.
  - The release is not immutable, publishes no checksum file and has no attestations (the attestations API answers 404). The trust anchor is therefore GitHub's digest at pin time. A replaced asset would fail the locked install, which is fail-closed.
- **What runs at install:** a download, the SHA-256 check against `mise.lock`, and unpacking. There is no install script (aqua backend, no `postinstall` in `mise.toml`), and the PR's CI log shows no shellcheck output at install. This is inferred from the backend's design and not traced in mise's source.
- **The signing job installs it too:**
  - `jdx/mise-action` with `install: true` and no `install_args` installs every `[tools]` entry. That covers the `guard` job, the `build` (signing) job and `dependency-metadata.yml`.
  - shellcheck is never run there; it is one more checksum-pinned archive unpacked in the job that holds the secrets.
  - The spec callout's "Both tools run only on the development machine and in CI" is true for running. Add that the release jobs install it.
  - Later phase: pass `install_args` per release job (the tools `build` needs: java, usage, and whatever `mise run sdk` calls), so a tool added for the gate does not ride into the signing job.
- **Also:**
  - In the PR's `check` run, shellcheck came from the restored mise cache ("already installed"), which is not checked again (Phase 3 advisory 9, still open). This affects only the gate.
  - Dependabot does not read `mise.toml`, so no alert will ever name shellcheck, usage, node, pnpm or the JDK. Advisories for them are still read by hand at each bump.

**7. ADVISORY (fix commit, cheap) -- smaller hardening in the runner.**

- `run.sh:101` sets `repo=$repo_root` as a placeholder. Code at the top level of a case file, or a helper called outside `run_test`, would act on the real repository. Use a path that does not exist (`repo=/nonexistent/script-tests-repo`).
- `run.sh:103` (`real_state`) compares only `HEAD` and `git status --porcelain`. It misses a new or moved tag or branch, `.git/config` (a remote, `core.hooksPath`), the stash, and ignored files. Add `git for-each-ref` and `git config --local --list`.
- `run.sh:57-62` compares logical paths. Under Git Bash `/tmp` is a mount, so a `TEMP` inside the repository would show as `/tmp/...` and pass. Compare `cygpath -m` forms when `cygpath` exists. The message at `:59` says "set TMPDIR elsewhere", but `:51` has just unset it; on Windows the advice is `TEMP`/`TMP`.
- Set `GIT_CEILING_DIRECTORIES` to the parent of `$run_dir`, so a broken throwaway copy can never make `git` walk up into another repository.
- The unset list is a deny-list. Anything else in the developer's environment (a password-manager session, cloud credentials) and, in CI, `MISE_GITHUB_TOKEN` reach every script under test and every fake. The fakes record only `YAWTA_*` names, so nothing leaks today. An allow-list would be more robust: rebuild the environment from `PATH`, `HOME`, `TMPDIR`, `LANG`, and on Windows `SYSTEMROOT`, `WINDIR`, `COMSPEC`, `PATHEXT`, `TEMP` and `TMP`.
- `lib.sh:105` says "Names (not values)" for `secret_values`, which holds values.

**8. ADVISORY (claims for QA) -- WSL, `USAGE_SHELL_BASH`, and inherited `usage_*` variables.**

- **The release workflow:** It runs on Linux only, so `usage bash` reaching WSL never affects it.
- **A release script run by hand on Windows:**
  - Without `USAGE_SHELL_BASH`, `usage bash scripts/release-build.sh` lands in WSL.
  - WSL receives only the variables named in `WSLENV`, so the five inputs and the `usage_*` variables are missing, and the script stops with "empty or not set" before it writes a keystore. That is fail-closed.
  - Do not add `YAWTA_*` to `WSLENV`.
- **The gate run by hand:** In WSL, `run.sh` stops at its tool check (no `usage`, no `node`) with status 2. If WSL had those tools, the tests would run their Linux variant, which is still a real run. That is not a skip.
- **`mise run`:** The implementer's gate log (`build/impl91-gate.log`) shows no `/mnt/c` and took 29 s for the script tests, the Git Bash speed (CI: 3 s). So `mise run check` started from Git Bash did not go to WSL. Started from PowerShell it is not established.
  - QA: temporarily add `echo "shell: $(uname -s)" >&2` after `set -euo pipefail` in `scripts/changelog-section.sh`.
  - Run `mise run changelog:section -- 0.7.0` from `pwsh` and from Git Bash; both should print `MINGW64_NT...`.
  - Restore with `git checkout --`.
- **`USAGE_SHELL_BASH`** is honoured by `usage` itself, on every platform, for every script with the `usage` shebang, the gate included. Whoever sets the environment of a signing step already controls that step, and nothing in this diff sets it outside `run.sh`'s own process tree. `run.sh` should set it on every platform (finding 1a).
- **Inherited `usage_*` variables (existed before this branch):**
  - `check.sh:8` reads `${usage_step:-all}`, and the release scripts read `usage_keystore_dir`, `usage_out`, `usage_expected` and `usage_releases` the same way.
  - If `usage` does not clear an optional argument that was not given, an inherited variable stands in for it. `usage_step=lint mise run check` would then run one step and exit 0; its last line names the step, but an exit-code consumer sees green.
  - QA: `usage_step=fmt mise run check >build/qa-usage-step.log 2>&1; echo $?`. If only `== fmt ==` runs, the gate can be narrowed by the environment. A fix is then `[tasks.check] env = { usage_step = false }` (mise's way to unset a variable), and the same for the release tasks' optional flags.

## The seven questions

**1. Can a test, a fake, or a variable reach the real release path?**

- **Release scripts against `main`:**

| File | Change | Behaviour |
|---|---|---|
| `release-build.sh`, `release-guard.sh`, `release-verify.sh`, `changelog-section.sh` | one `# shellcheck disable=SC2154` comment line each | unchanged |
| `release-environment.sh`, `rulesets.sh` | one `# shellcheck disable=SC2016` comment line each | unchanged |
| `lib/release.sh` | three comment lines (`shell=bash`, SC2034) | unchanged |
| `android-sdk.sh` (runs in the signing job) | `build_tools_version=37.0.0` builds the package and the `apksigner_jar` path | unchanged: same package, same path, same pin |
| `release-version.sh` | deleted, with its task | no caller: no workflow, script or doc runs it |

- **No hook or variable for tests:** No release script gained a hook, a flag, or a variable for tests. The fakes are found through `PATH` alone. Inherited `usage_*` variables are a channel that existed before this branch (finding 8).
- **Fakes after a run:**
  - The `PATH` change lives only in `run.sh`'s process tree.
  - `$run_dir`, with the fakes, is removed by the EXIT trap. A `SIGKILL` would leave it in the system temp, but on no `PATH`.
  - `scripts/tests/fakes` is on no `PATH`: `mise.toml [env]` has no path entry and no workflow adds one.
  - In CI `run.sh` unsets `GITHUB_PATH` and `GITHUB_ENV`, so a test cannot add to a later step's `PATH` or environment.
  - Each fake refuses to run without its `FAKE_*_DIR` (`${...:?}`), so a fake that ever leaked onto a `PATH` would fail every call instead of answering.
- **The signing job:**
  - `build` is its own job on its own runner. It checks out the guard's commit fresh, with `cache-mode: none` and `cache: false`.
  - `publish` downloads only `release-apk` and `release-notes` by name. The gate's uploads have other names.
  - The script tests write only under the system temp directory and `build/gate/` of the gate's checkout, neither uploaded nor cached. They run with their own `HOME`, so nothing they start writes into the cached mise, Gradle or pnpm directories.
  - Even a cache poisoned on `main` would reach only the release `gate` (`cache-mode: read`), never `build`.
  - Confirmed: nothing a test writes reaches the signing job.

**2. Can a test reach the real thing?** Finding 1 for `gh`.
- **The rest:**
  - Every `gh` and `git` call in the scripts under test is by name; none uses an absolute path.
  - `git` is meant to be the real one. It is kept to the throwaway repository:
    - `GIT_DIR`, `GIT_WORK_TREE` and the other `GIT_*` variables are removed;
    - `GIT_CONFIG_NOSYSTEM=1` and a private `GIT_CONFIG_GLOBAL` are set, with no hooks and no signing;
    - the throwaway repository is made with `git init --template=`.
  - The real repository is touched by two reads only: `real_state` and `cases/build-tools.sh`.
  - The temporary directory comes from `mktemp -d` (0700 on Linux, the user's own temp on Windows) and is refused inside the repository (finding 7 for the logical-path gap).
- **A missing fake:**
  - `gh` or `java`: `run.sh` exits 2.
  - `aapt2`: `fake_sdk`'s copy fails and the test fails.
  - `gradlew`: an empty file in the template, so no APK and the test fails.
  - If the `gh` fake is missing from `PATH` inside a script, the next `gh` on this machine's `PATH` is the real one, logged in. That is why fix 1b matters.
- **The unset list:**
  - `GIT_*`: covered.
  - `GH_CONFIG_DIR`: covered by `GH_`.
  - `HOME`: replaced, but it does not isolate `gh` on Windows.
  - `BASH_ENV`: missing, and set on the development machine.
  - `ENV`: missing, harmless for non-interactive bash.
  - Proxy variables: missing, harmless, and better used as a tripwire.
  - Also missing: `CDPATH`, `usage_*`/`USAGE_*`, `XDG_CONFIG_HOME`, `SHELLCHECK_OPTS`.

**3. Can the gate step be skipped or neutered without a red?**
- **What goes red:**
  - An empty runner (the summary-line check at `check.sh:178`).
  - A missing runner (status 127).
  - A filter, which the gate never passes and no variable can set.
- **What passes without a red:**
  - A dead or never-started test job (finding 2).
  - `SHELLCHECK_OPTS`, `.shellcheckrc` or `.editorconfig` keys (finding 3).
  - Possibly an inherited `usage_step` (finding 8).
- **The shell:** A wrong or WSL shell fails closed or runs a valid Linux run (finding 8). A `bash` earlier on `PATH` or `USAGE_SHELL_BASH` can redirect the gate, but only for someone who already controls the environment; this diff adds nothing there.

**4. The new tool.** See finding 6. The pins are the official assets and match GitHub's digests. Installing runs no code. The signing job installs it and never runs it.

**5. The redaction change.** See finding 4. The here-string form misses nothing the pipe form caught. The SIGPIPE argument holds, and its reach was underestimated. Two silent misses remain, and history needs one rescan.

**6. The 2026-12-17 settings.** See finding 5. All five are as stated. `docs/release.md:58`, `:103` and `:107` and spec line 644 need the corrections there.

**7. Public-repository hygiene.**
- **The diff:** 2504 added lines, 0 non-ASCII, nothing found. Searched for:
  - provider token shapes, private key headers, long base64 and hex runs;
  - mail addresses, private addresses, home-directory paths, internal domains, and password-manager terms.
- **What the search turned up, all made up or public:**
  - `script-tests@example.invalid` (a reserved domain).
  - The made-up values in `lib.sh:194-213`: `made_up_keystore_b64` is the base64 of the text "made-up keystore bytes"; the passwords and alias are plain words; the digests are `0123...` and `fff...`.
  - The two shellcheck checksums.
  - `CN=Made Up Name`, `com.example.made.up`.
- **Push protection:** None of these has a provider format, and non-provider patterns are off, so push protection will not block them. Keep fakes in this style, never shaped like a provider token.
- **Messages and identity:** The 8 commit messages and pull request 13 (title, body, 0 comments, 0 reviews) are clean. Author and committer are 8 of 8 `users.noreply.github.com` addresses, unchanged from Phase 3 advisory 4.

## Implementer claims

- **Checked and hold:**
  - "No hook, flag, or variable was added to any release script."
  - "`mise.lock` gained only the shellcheck entries."
  - The unset list as stated (plus `FAKE_*` and `MISE_ORIGINAL_CWD`).
  - The `PATH` order check at `run.sh` start.
  - The temp-in-repository refusal (with the gap in finding 7).
  - Deleting `run.sh` or emptying it fails the step.
  - The check run on `b20782c` passed: `lint: shellcheck 0 findings in 27 scripts` and `script tests: 139 ran, 139 passed, 0 failed (3 s)` in run 50142515490.
- **Corrected:**
  - "Tests never reach GitHub ... or this repository" (finding 1: as built, a real `gh` that is reached writes to the real repository).
  - "the files it scans are small" (finding 4).
- **Not established:**
  - "`mise run` is not affected" from a PowerShell start (finding 8; from Git Bash it holds by the gate log).
  - The 143 mutation runs (QA's lane).

## Could not establish

- Whether a PUT on the environment without `can_admins_bypass` resets it to `true` (finding 5).
- Whether `usage` clears an optional argument that was not given or keeps an inherited `usage_*` variable (finding 8).
- Whether, with an empty `GH_CONFIG_DIR`, the real `gh` still finds a token in the Windows credential store. Fix 1b also sets `GH_TOKEN` and `GH_HOST`, so the answer does not matter after the fix.
- What a rescan of history finds (finding 4).

## What this lane ran

- **Local commands:**
  - `git` (diff, log, show, ls-tree, ls-files, rev-parse, rev-list).
  - File reads.
  - The names (not values) of a few variables in this lane's own shell, `command -v gh`, and `gh auth status`, which printed an account name that this lane withheld.
  - A read of the file `BASH_ENV` names (outside the repository; not quoted).
- **Read-only `gh` calls (GET only):**
  - This repository: settings, `immutable-releases`, `private-vulnerability-reporting`, `vulnerability-alerts`, `automated-security-fixes`, the `release` environment and its policies, the three rulesets, the releases list, and the secret-scanning, Dependabot and advisory counts (types only, no values).
  - Pull request 13 and the log of check run 50142515490.
  - `koalaman/shellcheck`: the v0.12.0 release and tag, the releases list, advisories, attestations, `CHANGELOG.md` and `shellcheck.1.md`.
  - `github/docs`: the immutable-releases pages and the REST data for the environment PUT.
  - `cli/cli` (`release create`) and `cli/go-gh` (`ConfigDir`) source.
- **Files outside the repository:** Scratch files only, in this session's scratchpad.
- **Not run:** No `mise`, no tests, no Gradle, no WSL. Nothing was written to the repository or to GitHub.
