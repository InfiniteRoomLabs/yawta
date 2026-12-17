# Phase 9.1 (release-script-tests) -- QA lane report

Saved by the lead from the returned text, since the harness refused the agent its report file. Unchanged except that non-ASCII characters were replaced.


**Verdict: NEEDS WORK.** There are 3 BLOCKING findings and 13 ADVISORY ones. Every blocking finding has a tested fix in `build/qa91/all-fixes-combined.patch`, which applies to HEAD `f3bad6a`. With it applied, lint gives 0 findings and the script tests passed 145 of 145 in 4 full runs, plus one run with hostile variables set. The full gate on the clean HEAD passed on its second run, using the CLAUDE.md `api37Setup` workaround. The real settings did not change.

Scope: branch `phase-9.1/release-script-tests` at `f3bad6a` (code head `bab8fd2`). Nothing was committed or pushed. Every tracked file is back at HEAD.

## Safety first: what I ran and why the brief's shell was not enough

- **The prescribed shell works on its own:** `env -u BASH_ENV -u ENV GH_TOKEN=invalid-for-tests GITHUB_TOKEN=invalid-for-tests GH_CONFIG_DIR=$(mktemp -d) gh api user` gives exit 1, `gh: Bad credentials (HTTP 401)`.
- **It stops working inside `scripts/tests/run.sh`.** The runner removes every `GH_*` and `GITHUB_*` variable it inherits, including those three tripwires. In the environment the runner builds (those variables removed, `HOME` replaced), `gh auth status` gives **exit 0**: the real gh is logged in there.
- **So every test and gate run went through `build/qa91/safe.sh`.** It adds two tripwires the runner does not remove:
  - an empty `XDG_CONFIG_HOME` (`tests` mode);
  - `HTTPS_PROXY`/`HTTP_PROXY` pointing at an unresolvable host (both modes; `gate` mode exempts only the npm registry).
- **Proof that this held:** in both modes, with `GH_*` removed as the runner does, `gh api user` failed. In `tests` mode exit 4, "gh auth login"; in `gate` mode exit 1, "error connecting to qa-tripwire.invalid". Evidence: `build/qa91/safe-shell-proof.txt`.

## Findings

### 1. BLOCKING: a script under test can reach the real gh, and nothing stops a write to the real repository (security 1, code review 2)

**Where:** `scripts/tests/run.sh:48-54` (the unset list), `:91-94` (the PATH check runs in the runner's own shell only), `scripts/tests/lib.sh:118`, `cases/rulesets.sh:8`, `cases/release-environment.sh:8`.

**Reproduction (HEAD):**
- I put a harmless stand-in `gh` (it logs its arguments and exits 1) in `build/qa91/standin/bin` and a `BASH_ENV` file that puts that directory first on PATH.
- Command: `safe.sh tests env BASH_ENV=<canary> mise exec -- bash scripts/tests/run.sh rulesets`, then the same for `release-environment`.
- Expected: the runner refuses. Observed: it did not refuse. The stand-in received **24 calls, 23 naming the real repository**; rulesets showed 9 failed, release-environment 12 failed.
- With the real gh in that place, the reads succeed and the PUT, POST and PATCH follow.

**Fix** (`a1-runner-isolation.patch`; in the combined patch), four layers:
- **L1, a guard in each script's own shell.** The runner points `BASH_ENV` at a guard file. The guard checks, in that shell, that `gh` and `java` are the fakes (`hash` plus `-ef`). If not, it exits 97 before the script's first line and leaves a marker that fails the run. A probe started exactly as `run_in` starts scripts must see the guard run, a usage flag arrive, and the fake gh answer; otherwise the run exits 2 before any test.
- **L2, dangerous variables removed:** `BASH_ENV`, `ENV`, `CDPATH`, `XDG_CONFIG_HOME`, `SHELLCHECK_OPTS`, the proxy variables, and `usage_*`/`USAGE_*`/`USAGECLI_*`. `USAGE_SHELL_BASH` is then set again on every platform (`$BASH` on Linux).
- **L3, write runs never name the real repository.** Every rulesets and release-environment run passes `--repo example-owner/example-repo`. One new dry-run test per file still reads the default repository.
- **L4, a real gh cannot log in even if reached:** `GH_CONFIG_DIR` is an empty directory, `GH_HOST=script-tests.invalid`, and `GH_TOKEN`/`GH_ENTERPRISE_TOKEN` are not tokens.

**Each layer shown on its own:**

| Layer | Experiment | With the layer | Without it |
|---|---|---|---|
| L1 | a test that puts the stand-in first on PATH, then runs rulesets | status 97 "gh or java is not the fake in the shell of scripts/rulesets.sh", the run fails, stand-in calls **0** | stand-in calls **1** |
| L1 probe | `BASH_ENV` pointed at a missing file (a shell that never reads the guard) | run exits 2 before any test | not applicable |
| L2 | canary `BASH_ENV`, with L1 and the probe removed | 18 of 18 pass, stand-in calls **0** | (HEAD) 24 calls |
| L2 | relative `CDPATH` into a decoy repository | 141 of 141 pass | **71 failed** |
| L2 | inherited `usage_dry_run=true` | green | (HEAD) 2 apply tests failed |
| L3 | HEAD runner plus the new case files, canary `BASH_ENV` | the stand-in is reached, but **23 of 25 calls name example-owner/example-repo**; the other 2 are the default-repository dry-run reads | 23 of 24 named the real repository |
| L4 | the real gh with only L4's variables, outside the runner | `GH_CONFIG_DIR` alone: exit 4, not logged in. `GH_HOST` alone: exit 1, cannot connect. `GH_TOKEN` alone: exit 1, HTTP 401 | runner-like environment: `gh auth status` exit 0 |
| L4 | a planted test calling the real gh by path inside the fixed runner (GET /user) | exit 1 naming `script-tests.invalid`; inside the runner my safe shell's tripwires are confirmed gone | not run, by design |

### 2. BLOCKING: `rulesets.sh` ignores a failed read and a failed write of the merge settings (code review 1)

- **Where:** `scripts/rulesets.sh:107` and `:110-112`.
- **Reproduction:** I added two tests: the settings read fails on a dry run; the PATCH fails on an apply. Run against the HEAD script, both FAILED with "exit status: expected 1, got 0". The apply printed `rulesets now:` after a failed PATCH.
- **Fix** (`a2-rulesets-settings.patch`): assign each call first, then `|| fail "cannot read/set the merge settings of $repo"`. Both tests go green, and the rulesets cases pass 20 of 20.
- **The same shape elsewhere:** no other `echo` or `printf` argument holds a command substitution whose status matters (the 6 that exist are display-only). A related masked status is finding 4.

### 3. BLOCKING: on Windows the redaction check silently skips every term without `==>` except the last one (new finding)

- **Where:** `scripts/redaction-check.sh:40` (`mapfile -t terms <<<"$terms_raw"`).
- **Cause:**
  - The resolver is Python run through `uv`. On Windows its output lines end in CR LF.
  - `$(...)` and `mapfile -t` keep the CR.
  - A term ending in CR never matches (shown with grep directly).
  - `${term%%==>*}` removes the CR only from terms that have a `==>` part.
  - Contrary to what CLAUDE.md Gotchas suggests, Git Bash's command substitution does not drop the CR here.
- **Reproduction with made-up terms** (a resolver printing `qamadeuplongterm91`, `qamadeupother91==>a made-up label`, `qazq91`, in a scratch repository):
  - A range whose only file contains term #0 gives "redaction-check: clean", exit 0.
  - A range containing all terms reports only term #2.
- **Two more silent misses (security 4):**
  - Any grep error reads as "no hit". A stand-in grep that exits 2 gives "clean", exit 0 (reproduced).
  - A failed temporary file for a large here-string also reads as "no hit". Not reproducible on this machine: `ulimit -f` is refused in Git Bash, and bash falls back to /tmp when `TMPDIR` is unusable.
- **Fix** (`c-redaction-check.patch`): remove CRs from the term list; write each file once to a `mktemp` file whose creation and write are checked; read grep's status (0 hit, 1 none, anything else exit 2 "not clean"). Results with the made-up terms:
  - all terms present: terms #0 and #2 found in both files, exit 1;
  - only the first term present: found, exit 1;
  - grep fails: "grep failed (status 2) ... not clean", exit 2;
  - `TMPDIR` missing: "cannot make a temporary file; not clean", exit 2;
  - an empty range: "clean", exit 0;
  - shellcheck: 0 findings.
- **Why BLOCKING:** the "clean" result of the lead's whole-history rescan does not cover terms without `==>` if the rescan ran on this machine. The v0.7.1 tag makes the history permanent. Repeat the rescan with the fixed script before tagging. I did not run it: the real resolver may read a vault.
- **Disclosure:** one trace run of mine, started through `mise exec`, picked up the real resolver from `mise.local.toml`. It printed the real term list into this lane's session output, though no file, report, or commit. That run showed the CR LF line ends. After that I ran the check only through `usage` directly, with the made-up resolver.

### 4. ADVISORY: a failed `git status` passes both dirty-tree checks (new, pre-existing)

- **Where:** `scripts/release-build.sh:56` and `scripts/rulesets.sh:74`, written as `[ -z "$(git status --porcelain)" ]`.
- **Reproduction:** an unreadable `.git/index` in an own repository with a changed file.
  - The build went on and called Gradle (exit 0, keystore created).
  - The rulesets apply sent PUT and PATCH.
- **Fix** (`a2b-masked-git-status.patch`): `dirty=$(git status --porcelain) || fail "cannot read the state of the working tree"`, plus 2 tests. Without the fix: 2 ran, 0 passed. With it: 2 of 2 pass.

### 5. ADVISORY: the runner can report passes that did not happen (security 2, code review 5 and 6)

Each was reproduced on HEAD; with the B fix each goes red.

| Fault | HEAD | With the fix |
|---|---|---|
| a killed test job (`kill -KILL` on the happy build test) | 24 ran, 24 passed, exit 0 | FAILED "did not finish", exit 1 |
| a top-level `return` in release-verify | 1 of 25 tests ran, exit 0 | FAILED "declares 25 tests and defines 1" |
| a test name without a tag | passes | FAILED |
| a test name declared twice | passes silently | FAILED "declares 5 and defines 4" |
| a non-.sh file in `cases/` | ignored | exit 2 |
| a new `scripts/release-qa.sh` without a case file | not detected | exit 2 |
| a deleted case file | runner green with 114 or 122 tests; the step's line check passes, and the step would go on to Gradle | exit 2, "cases/rulesets.sh is missing" |
| a test that tags the real repository (`qa-probe-91`) | 1 of 1 passed with the tag created | FAILED; `real_state` now also compares branches, tags, stash, local config, and fails when git does |

- **Interrupted run (6d):** on HEAD, 6 jobs kept running and the temporary directory was left with 12 entries. Two fix attempts did not work reliably on Windows (the second still left 449 entries), so they are **not** in the combined patch.

### 6. ADVISORY: the lint step can be relaxed from outside (security 3, code review 4)

- **Reproduction:** with a single planted SC2086, shellcheck exits 0 under each of `SHELLCHECK_OPTS='-e SC2086'`, an `.editorconfig` `[*.sh] shellcheck.disable = SC2086`, and a `scripts/.shellcheckrc` `disable=SC2086`. With `--norc` (and without the variable) it exits 1 again.
- **Fix** (in `b-runner-and-lint.patch`, `scripts/check.sh:55`): `env -u SHELLCHECK_OPTS shellcheck --norc ...`, plus a check that every directive names its codes and a reason, and none is `disable=all`.
- **Result:** every relaxation above stays red, a directive without a reason is red, and `disable=all` is red. The clean tree gives 0 findings in 27 scripts.

### 7. ADVISORY: the fake apksigner prints line shapes the real tool does not (code review 3)

- **Real apksigner 37 on the debug APK prints:** `Verifies`, scheme lines for v1, v2, v3, v3.1, v3.2, v4, `Verified for SourceStamp`, `Number of signers`, and 9 `V2 Signer:` lines (including `public key SHA-256 digest`). It prints no `Signer #1` form.
- **Gap:** narrowing `lib/release.sh:142` to `^Signer #` passes all 17 certificate tests. The real `release:verify` on the debug APK then fails "has 1 signers and 0 distinct signing certificates" (the control run matches).
- **Fix** (`x1-real-shaped-apksigner.patch`): the fake prints the real shapes, plus a public key digest line with another value. 139 of 139 still pass. The narrowed sed is then red (8 of 17), and a sed that also takes the public key digest is red (6 of 17).

### 8. ADVISORY: inherited `usage_*` variables (security 8)

- usage 6.0.0 started directly keeps an inherited `usage_opt` or `usage_dry_run` for a flag that was not given. A flag with a default is overwritten.
- On HEAD, `usage_dry_run=true` makes 2 apply tests fail. L2 fixes that.
- Through `mise run` on this machine, from Git Bash and from pwsh, the variables arrive unset and the task runs in MINGW64. So `usage_step` cannot narrow the gate here.

### 9. ADVISORY: `CDPATH`

- A relative `CDPATH` with no drive colon sent the scripts' `cd scripts/..` into a decoy directory: 70 of 139 HEAD tests failed.
- An absolute `CDPATH` arrives on Windows as `C:/...` and is split at the colon, so it has no effect here. On Linux it would act. L2 removes it.

### 10. ADVISORY: `mise run` depends on user-level settings (code review 7, confirmed)

- With `MISE_WINDOWS_DEFAULT_*_SHELL_ARGS="cmd /c"`, a task fails with "'.' is not recognized". The failure is loud.
- mise also warns that these settings are "ignored for security reasons" outside the global configuration.
- Documentation only.

### 11. ADVISORY: simplification timings

See table E below. Nothing saved measurable suite time. I recommend s1, s2, s3 and s6 as clean-ups, and not s7, s8 or s11.

### 12. ADVISORY: `docs/release.md` corrections (security 5)

Confirmed from GitHub's docs source (read with `gh api` from `github/docs`):
- "If you delete the immutable release, you can delete the tag, but you cannot reuse the same tag name."
- "immutability will only apply to future releases." The releases v0.1.0 to v0.7.0 all read `immutable=false`.
- Assets and tag are locked, and title and notes stay editable.
- A release attestation exists, with `gh release verify` and `gh release verify-asset`; gh 2.83.0 has them.

Confirmed from `cli/cli` `create.go`: with files, gh creates a draft, uploads, then publishes; on failure `cleanupDraftRelease` deletes the draft, and its message is "cleaning up draft failed". `gh release list` includes drafts (`--exclude-drafts` exists).

Not established:
- That a deleted draft's tag can carry a release. The docs only say assets go on a draft "before the release becomes immutable"; my text says so.
- Whether the environment PUT knows `can_admins_bypass`. The web-fetch agent returned no report twice, and code search found nothing.

The corrected text is in the combined patch.

### 13. ADVISORY: hostile `SHELLOPTS` and exported functions

- **An exported `gh` function:** the HEAD runner exits 2. It fails closed.
- **`SHELLOPTS=xtrace`:** `release-build.sh` traces the made-up secrets, the leak check catches it, and the tests fail.
- **Outside the tests:** a real local signed build with an inherited `SHELLOPTS=xtrace` would print the real secrets. This predates 9.1.

### 14. ADVISORY: e2e environment

- `api37Setup` hung again (CLAUDE.md gotcha).
- Stopping the hung check early did not help: all 5 plugin retries failed with "Another emulator instance is running".
- The plugin then deleted the managed device's boot snapshot ("Deleting unbootable snapshot", `qemu-img` exit code 1). The next managed-device run will rebuild it, which takes a few minutes.

### 15. ADVISORY: stale documentation

- The variable lists in TESTING.md and CLAUDE.md, the "137 tests" in CLAUDE.md, and the `lib/release.sh:8-12` comment are corrected in the combined patch.
- CLAUDE.md:193 still recommends a here-string for `grep -q`. Its temporary-file failure also reads as "no hit", so that line should be reworded in the fix commit.

### 16. ADVISORY: process notes

- The combined patch has **not run on Linux or CI** (no push). The guard uses only bash builtins and `-ef`; watch the first CI run.
- The web-fetch agent type ended twice without a report.

## Lane claims

| Claim | Status | Evidence |
|---|---|---|
| Implementer: 139 tests green on Windows | confirmed | 3 baseline runs at 30, 32, 31 s; gate 31 s |
| Implementer: tests never reach GitHub or this repository | **refuted** | findings 1 and 5 (real-repository tag) |
| Implementer: mutation table | confirmed for a sample of 13 | table F |
| Implementer: planted lint violation red; empty runner red | confirmed | F |
| Implementer: "files it scans are small" | refuted by security; worse (finding 3) | |
| Implementer: about 39 s added | measured about 35 s | lint 4 s plus tests 31 s in the gate |
| Code review 1 | confirmed and fixed | finding 2 |
| Code review 2 (WSL) | confirmed through `BASH_ENV`; WSL not run (forbidden); the probe covers it | |
| Code review 3 | confirmed | finding 7 |
| Code review 4 | confirmed | finding 6 |
| Code review 5 | confirmed (b, a real tag); (a) by reading | |
| Code review 6a, b, c, e | confirmed and fixed | |
| Code review 6d | confirmed; fix not reliable on Windows | |
| Code review 7 | confirmed | finding 10 |
| Code review 8 (single pool) | refuted: no gain | E |
| Code review 9 | partly (PATCH failure test added) | the `[Unreleased]` cases were not run |
| Code review 10 | partly applied | |
| Security 1, 2, 3 | confirmed | |
| Security 4 | confirmed; the temporary-file miss was not reproducible; plus finding 3 | |
| Security 5 | confirmed except `can_admins_bypass` | |
| Security 6 | not run | |
| Security 7 | `repo` default and refs fixed; `TEMP` inside the repository not reproduced (/tmp stayed the system temp); `GIT_CEILING_DIRECTORIES` and an allow-list not tried | |
| Security 8 | confirmed | finding 8 |
| Simplify 1 to 13 | see E | 5 rejected (it conflicts with L3); 9, 10, 12, 13 not run |

## Tried fixes

All files are under `build/qa91/`.

| Patch | Covers | Red without, green with | Combines |
|---|---|---|---|
| `a1-runner-isolation.patch` | finding 1 | yes, every layer alone (table above) | yes |
| `a2-rulesets-settings.patch` (on top of a1) | finding 2 | yes | yes |
| `a2b-masked-git-status.patch` (on top of a1 and a2) | finding 4 | yes | yes |
| `b-runner-and-lint.patch` (on top of the above) | findings 5 and 6 | yes, each fault | yes |
| `c-redaction-check.patch` (from HEAD) | finding 3 | yes, made-up terms | yes |
| `x1-real-shaped-apksigner.patch` (from HEAD) | finding 7 | yes | yes |
| `e/s1` ... `e/s11` | simplifications | see E | s1, s2, s3 and s6 included |
| **`all-fixes-combined.patch`** | all of the above, plus case-file presence, s1, s2, s3, s6, and corrections to CLAUDE.md, TESTING.md, `docs/release.md` and `lib/release.sh` | lint 0 findings; 145 of 145 four times; hostile run green | applies to `f3bad6a` |

## E: timings

Script-test seconds from the summary line; one run each unless stated.

| Variant | Time |
|---|---|
| HEAD | 30, 32, 31 (later 27); wall about 30 |
| s1, gh_rule counter | full 33; rulesets 8 -> 6; release-environment 5 -> 4 |
| s2, build_ready once | full 31; the build_names test 2754 -> 1097 ms; removing the alias check still turns both tests red |
| s3, s4, s6 together | 32 |
| s7, single pool | 30, 33, 32 |
| s8, one fake SDK | 30 |
| s11, process trims | 32 |
| 4 jobs / 12 jobs | 35 / 28 |
| **Recommended: all fixes plus s1, s2, s3, s6** | **28, 25, 26, 29 (wall 31, 28, 28, 33), plus 4 s lint: about 32 s** |

## F: mutations on HEAD (patches in `build/qa91/f/`)

| Mutation | Result |
|---|---|
| M01 guard: the commit is on main | red (2 of 25) |
| M02 guard: `--limit 1000` | red (1) |
| M03 guard: `[Unreleased]` must be empty | red (2) |
| M04 guard: CR strip of the release list | red on Windows (2) |
| M05 verify: the flag outranks the variable | red (1) |
| M06 `-Werr` | red (13 of 17) |
| M07 one signer | red (1) |
| M08 keystore gone before aapt2 | red (1) |
| M09 environment: dry-run guard before the PUT | red (2) |
| M10 rulesets: sort the rules by type | red (2) |
| E1 trap: the `-z` half | survives; equivalent (`[ ! -e "" ]` is true) |
| E2 `rm -f` of older release files | survives; equivalent |
| E3 `canon` | survives; equivalent |
| X1 signer line narrowed to `Signer #` | **survives, not equivalent** (finding 7) |

Gate steps without Gradle:
- A planted SC2086 makes `mise run check -- lint` exit 1, with shellcheck failing before Gradle.
- An emptied `run.sh` makes `mise run check -- test` exit 1: "did not report at least one test run". No `:app` task ran.
- A deleted case file stays green on HEAD (finding 5).

## G: hostile surroundings (HEAD unless stated)

- **Six throwaway `YAWTA_*` values set:** 140 of 140 pass (139 plus a probe test). No output line holds a value. The fake apksigner saw no `YAWTA_*` name, and the test's shell had 0 of them.
- **Hostile PATH** (stand-in gh first, `.`, an empty entry, a directory with spaces, the real gh's directory): 139 of 139; stand-in calls 0.
- **Other working directories:** from `build/qa91` with a relative runner path, 3 of 3; from a directory outside the repository, 139 of 139.
- **Variables:** `BASH_ENV`, `CDPATH`, `usage_*`, `SHELLOPTS` and an exported function: see findings 1, 8, 9 and 13.

## H: the full gate (clean tree, `f3bad6a`, `build/qa91/gate.log`)

- **Run 1:** exit 1 after 1864 s.
  - fmt, lint, banned, test (script tests 139 of 139, 33 s), cover and build were OK.
  - e2e failed in `api37Setup` (finding 14).
  - I stopped the hung `-check-snapshot-loadable` emulator, a child of this gate's own Gradle daemon.
  - Log: `gate-run1-e2e-setup-failed.log`.
- **Run 2,** after booting the device by hand per CLAUDE.md:
  - **Exit 0** in **986 s**, ending `check.sh: all OK`; `git status --porcelain` empty before and after.
  - Every step ran: fmt; lint (shellcheck 0 findings in 27 scripts); banned clean; test (script tests 139 ran, 139 passed, 0 failed in 31 s); cover; build; e2e on emulator-5554; arch.
  - Unit tests: 808, with 0 skipped, 0 failures and 0 errors (result files of the cover run).
  - Device tests: 14 ran and passed.
  - Coverage: app line coverage 99.1887%, domain 99.2647%.
  - No `hs_err_pid` file.
- Per the earlier reports, the implementer's full run and CI run 50142515490 are green. I did not re-read them.

## Real settings, read before and after

| | 20:58:39Z | 22:50:18Z |
|---|---|---|
| ruleset `main` updated_at | 2026-12-14T13:23:39.607-05:00 | same |
| ruleset `tag-creation` updated_at | 2026-12-14T13:23:41.109-05:00 | same |
| ruleset `tags` updated_at | 2026-12-14T13:23:42.492-05:00 | same |
| SHA-256 of each ruleset body | recorded | identical |
| merge settings | merge only; squash and rebase off; delete branch on merge on | same |
| `release` environment | updated_at 2026-12-17T18:51:33Z, `can_admins_bypass:false`, custom policies on, one `branch_policy` rule, policy `tag v*` | same |

## State I left the machine in

- **Repository:** tree clean at `f3bad6a`, stash empty. No commit, push, or tag. The local tag `qa-probe-91` was created and deleted; it was never pushed.
- **Processes:**
  - Gradle daemon stopped.
  - The adb server I started is stopped.
  - The hand-booted emulator was stopped with `adb emu kill`; its front-end and its 20 s helper exited.
  - No emulator, qemu, java or adb process is left.
- **Not touched:** WSL. Nothing else was stopped except the hung emulator child of my own gate.
- **Managed device:** its boot snapshot was deleted by the plugin in run 1 (finding 14).
- **Files:**
  - Scratch is under `build/qa91/` (gitignored): patches, logs, and the helpers `safe.sh`, `reset-to.sh`, `timeit.sh`, `mutate.sh`, `snap.sh`, `redact.sh`.
  - Scratch repositories and stand-ins are removed, and so are the 3 temporary directories my interrupted runs and one experiment left.
  - Older `/tmp/tmp.*` directories that predate this session are untouched.
