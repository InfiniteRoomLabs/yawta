# Phase 9.1 (release-script-tests) -- implementer report

Saved by the lead from the returned text, since the harness refused the agent its report file. Unchanged except for three non-ASCII characters.

Phase 9.1 is implemented, the full local gate is green (`check.sh: all OK`, exit 0), and the PR `check` run on the final commit passed. The report file `docs/phases/9.1/reports/implementer.md` is not written: the Write tool refused it ("Subagents should return findings as text"), and I did not work around the refusal with Bash. This message is the report, so please save it unchanged into that file.

Pull request is #13 (draft). Final commit is `bab8fd2`, the tree is clean, and nothing was merged or tagged.

## Commits (`main..HEAD`)
```
bab8fd2 test(release-scripts): the guard refuses an empty and a doubled changelog section
5e08415 docs: the script tests, the shell linter, one Build Tools variable, and why the tests are plain bash
d857380 test(release-scripts): check the trailing blank lines of a changelog body and a carriage return at the end of a file
e9b86ae test(release-scripts): see that the keystore is gone before aapt2 and apksigner start, and that a dry run shows the state once
dd5f60b build(lint): lint every script with shellcheck and run the script tests in the gate
c898f20 test(release-scripts): plain bash tests for the release scripts, with fakes for gh, Gradle, and apksigner
```

## Deliverables

| Deliverable | Evidence |
|---|---|
| Tests of all seven scripts, covering the Phase 3 failure tables | `scripts/tests/` (runner, helpers, four fakes, 8 case files). 139 tests, green on Windows and on Linux (WSL, real `usage` and `node`, 5 s). |
| Every check has a test that fails without it | 143 checks removed one at a time. 135 went red on Windows. 5 survived on Windows only and went red on Linux: Git Bash's `awk`, `sed` and `grep` drop a CR, and the build script's `umask` is a Linux-only mode. 3 are equivalent mutants. |
| Tests never reach GitHub, the real key, or this repository | Details below. No hook, flag, or variable was added to any release script. |
| Shell linter, warnings as errors, a planted violation turns the gate red | shellcheck 0.12.0 in the `lint` step over all 27 files under `scripts/`. Exclusions are comments beside their line. A planted `rm -f $unquoted` made `mise run check -- lint` exit 1 (SC2086); restored with `git checkout`. |
| Both inside the gate, count printed, fails when none ran | In the `lint` and `test` steps, no ninth step. The runner prints `script tests: 139 ran, 139 passed, 0 failed`. With no match it prints `none ran` and exits 1. An emptied `run.sh` turns `mise run check -- test` red. |
| `release:version` removed, one Build Tools variable | Task and `scripts/release-version.sh` removed; `release.yml` never used the task, so `.github/` is untouched. `build_tools_version` in `scripts/android-sdk.sh` builds the package and the apksigner path. `cases/build-tools.sh` fails when the three places differ. The CLAUDE.md gotcha now says three places. |
| New tool pinned and recorded | `shellcheck = "0.12.0"` in `mise.toml`; `mise.lock` gained only the shellcheck entries (linux-x64 and windows-x64). Recorded in a spec section 10 callout dated 2026-12-17. |
| Docs and changelog | `[Unreleased]` has Added, Changed, Removed and Fixed (the earlier IDEA entry is kept). Also updated: `CLAUDE.md`, `TESTING.md`, `README.md`, `docs/release.md`, and the spec's section 10 table rows. |

**Isolation.** Fake `gh`, `java`, `aapt2` and `./gradlew` sit first on `PATH`, and any call a fake does not expect fails the test. The scripts run in a throwaway git repository under the system temp directory (refused if it is inside this repository). Every `YAWTA_*`, `GH_*`, `GITHUB_*`, `ANDROID_*`, `E2E_*` and `GIT_*` variable is unset first. Signing values are invented, and every run is checked for them in its output. The runner compares this repository's `HEAD` and `git status` before and after.

## Runner decision
Plain bash, not bats. `mise exec aqua:bats-core/bats-core@1.14.0` fails here with `unsupported env: windows/amd64 (supported: ["darwin", "linux"])`. That reason is recorded in spec section 10.

## Surprises, now in CLAUDE.md Gotchas and the spec callout
- **`usage bash` on Windows runs the script in WSL.** It resolves `bash` to `C:\Windows\System32\bash.exe`. My first runs executed inside WSL (uname Linux, cwd `/mnt/c`) and passed, which said nothing about Git Bash. The runner now sets `USAGE_SHELL_BASH` to its own Git Bash. `mise run` is not affected.
- **Git Bash drops CRs.** `awk`, `sed`, `grep` and bash's command substitution drop the CR of a CRLF line, so CR-strip code in the scripts cannot be shown to be needed on Windows. I ran the whole suite in WSL, with `usage` and `node` downloaded to `/tmp` and checked against the SHA-256 in `mise.lock`. Removing the CR strips there turned the tests red. I shut WSL down afterwards.

## Checks removed once, with the test that went red
143 mutations in total, one at a time, with the file restored and `git diff --quiet` checked after each. Each row of the table is "mutation id, result, first failing test"; I am giving the grouped list rather than all 143 rows.

- **`scripts/lib/release.sh` (28):**
  - Tag regex and both code bounds went red in `release-version`.
  - The changelog checks went red in `changelog-section`: version argument, file exists, date format, missing, doubled, empty, leading blank trim, trailing blank trim, headings are not content.
  - The certificate checks went red in `release-verify`: digest normalisation, SHA-256 test, apk and `ANDROID_HOME` and jar exist, `-Werr`, `--enable-native-access`, apksigner failure fatal, certificate names hidden on failure, one signer, one certificate, distinct certificates, digest must match.
  - CR strip in the changelog awk and in apksigner output: survived on Windows, red on Linux (`changelog_section_reads_a_heading_that_ends_in_a_carriage_return_at_the_end_of_the_file`, `certificate_check_reads_apksigner_output_with_carriage_returns`).
- **`release-guard.sh` (22):** tag format, tag exists, main ref exists, commit on main, releases file readable, gh failure stops, `--limit 1000`, CR strip on existing releases, blank skip, existing must be a version, greater than every existing, changelog from the tagged commit, file in commit, section usable, one `[Unreleased]`, `[Unreleased]` must be empty, `--main` honoured, annotated tag peeled, `--releases` honoured, the two printed lines. All red. The `tr -d '\r'` on the changelog survived on Windows and went red on Linux (`guard_refuses_an_entry_under_unreleased_in_a_crlf_changelog`).
- **`release-verify.sh` (6) and `changelog-section.sh` (1):** all red (expected required, env default, flag outranks env, relative path from `MISE_ORIGINAL_CWD` or start directory, shared check called, `--file`).
- **`release-build.sh` (48):**
  - 43 red: each of the five inputs by name, blank counts as missing, missing input stops, each secret un-exported for other programs, tag format, clean tree, tag names HEAD, keystore directory must be new, EXIT trap, invalid base64, empty keystore, each Gradle flag and property, no expected digest passed to Gradle, alias and file passed to Gradle, Gradle failure stops, keystore gone before aapt2, stale APK removed, APK must exist, aapt2 failure, version code and name checks, certificate check, checksum file format, apk copied, `--out` honoured, `--keystore-dir` honoured, keystore parent created.
  - `umask 077` went red on Linux only: no file modes on Windows.
  - Equivalent mutants: the `-z` half of the trap test (an empty name names nothing) and the `rm -f` of older release files (the copy replaces them).
- **`rulesets.sh` (20) and `release-environment.sh` (18):** every check red, including each dry-run guard before a write, the failed-read stops (the counted second read in the environment script), the order-only ruleset difference, API defaults ignored, CR in ids and policy lines, and the repo format.
  - CR strip on the ids survived on Windows and went red on Linux (`carriage_returns_in_the_ids_of_gh_are_dropped`).
  - `canon` in `rulesets.sh` is an equivalent mutant: the projection already orders keys like the file.

## Test count and time
- 139 tests, 8 run at a time. Sequentially they take 129 s; with 4 at a time, 42 s.
- Added gate time on this machine is about 39 s: 35 s for the tests (28-29 s inside the gate) plus about 4 s for shellcheck. That is about 9 s over the "about 30 s" figure.
- On Linux the suite takes 5 s. The time is process starts in Git Bash, not the tests. Cutting further means cutting cases.

## Script bugs found
- **`scripts/redaction-check.sh`, SC2337.** `printf | grep -qiE ... && echo 1` under `pipefail`: `grep -q` leaving at its first match can end `printf` with SIGPIPE, so a hit in a large file could read as no hit. Fixed with here-strings. I read it off the pipeline and did not reproduce a miss; the files it scans are small.
- **`scripts/check.sh`, `e2e_every_test_ran`.** Same shape; a test that ran could read as missing. Fixed.
- **`scripts/check.sh`, SC1087.** `$silencers[[:space:]]` is read as an array by shellcheck; braces added, no change in behaviour.
- **Not bugs, observed.** `YAWTA_CERT_SHA256` stays exported to apksigner and aapt2 (the script says it is public), and `--repo ""` means the default repository.
- **None in the release checks.** I found no defect in the release scripts' own checks.

## Gate result
- `mise run check > build/impl91-gate.log 2>&1` on clean HEAD `bab8fd2`: every step ran, ending `check.sh: all OK`, exit 0.
- Output includes `lint: shellcheck 0 findings in 27 scripts`, `script tests: 139 ran, 139 passed, 0 failed (29 s)`, and `e2e: every instrumented test in app/src/androidTest ran and passed (14 tests)`.
- **`e2e` needed the Gotchas workaround.** `api37Setup` failed with "Another emulator instance is running" after 10 m 28 s. I killed the leftover `emulator.exe` by its process id, booted `dev37_default_x86_64_Pixel_2` by hand (`-no-window -read-only -no-snapshot`), and re-ran the gate.
- **Cleanup.** Afterwards I ran `adb emu kill`, killed the one leftover `qemu-system-x86_64` by its process id, stopped the Gradle daemon and the adb server, and shut WSL down.

## CI
- PR #13, `check` run 50142515490 on `bab8fd2`: success, in 8 m 37 s. No dependency-download failure.
- The PR is still a draft.

## What the review lanes should look at hardest
1. **`scripts/tests/run.sh` and `lib.sh`.** Whether any path reaches the real `gh`, the key, or this repository: the `PATH` order check, the unset list, the temp-directory-inside-repository refusal, `GIT_CONFIG_GLOBAL`, and the before/after repository comparison.
2. **`run_shellcheck` and `run_script_tests` in `scripts/check.sh`.** Whether the step can be skipped without a red. Deleting `run.sh` fails, and an empty one fails the line check.
3. **Tests that pass for the wrong reason.**
   - The CR cases and the `umask` case are red on Linux only. CI is the only trusted run of them, and CI went green.
   - Not tested by design: the keystore removal retry, the INT and TERM traps, and the `jq` programs handed to `gh` (the fake does not run jq).
4. **The `mise.lock` diff.** Shellcheck entries only.
5. **The new CLAUDE.md gotchas.** Especially `usage bash` and WSL. They say `mise run` is not affected; the gate depends on that, but I did not trace how mise starts tasks.
