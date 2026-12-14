# Phase 3 (release-and-enforcement) -- implementer report

Branch `phase-3/release-and-enforcement`, draft pull request 4. Not merged, nothing applied to the repository's settings, no tag pushed; the lead ships.

Status: every stage 2 deliverable is on the branch. The gate is green on a clean tree on the Windows development machine (160 seconds at `f67e001`) and the pull request's `check` run is green on `f67e001` (run 48715956745). The release workflow was rehearsed end to end on the pull request with a throwaway keystore and then removed (runs 48713580956 and 48715071940, all jobs green). What is left for ship time is applying the environment policy and the rulesets, the merge, and the tag (the command list below).

## Files

Created:

- `.github/workflows/release.yml` -- the release workflow (spec 12.3; guard, gate, build, publish).
- `.github/workflows/dependency-metadata.yml` -- writes the Gradle verification metadata on Linux for pull requests that touch the Gradle build; fails when Linux adds entries and uploads them as an artifact.
- `.github/rulesets/main.json`, `.github/rulesets/tags.json` -- the rulesets as code.
- `scripts/lib/release.sh` (sourced, not executable) -- tag to version, changelog section parser, digest normalisation, the apksigner certificate check.
- `scripts/changelog-section.sh` (`mise run changelog:section`), `scripts/release-version.sh` (`release:version`), `scripts/release-guard.sh` (`release:guard`), `scripts/release-build.sh` (`release:build`), `scripts/release-verify.sh` (`release:verify`), `scripts/dependency-metadata.sh` (`deps:metadata`), `scripts/rulesets.sh` (`rulesets`), `scripts/release-environment.sh` (`release:environment`). Each has a `#USAGE` spec (`usage lint` clean) and mode 100755.
- `gradle/verification-metadata.xml` -- 804 SHA-256 entries for 477 components (Windows and Linux runs).
- `mise.lock` -- linux-x64 and windows-x64 entries for java, node, pnpm, and usage.
- `docs/release.md` -- the runbook.
- `app/src/test/manual/MT-001-update-keeps-data.md` and its empty `.results`.
- `docs/phases/3/reports/implementer.md` -- this report.

Changed:

- `app/build.gradle.kts` -- signing from the four `YAWTA_*` inputs or fail, `yawta.signed`, PKCS12, `dependenciesInfo` off.
- `scripts/android-sdk.sh` -- apksigner pinned by SHA-256 and checked on every run, `--no-emulator`, header rewritten.
- `scripts/check.sh` -- `e2e` fails when `E2E_DEVICE_SERIAL` names a serial `adb` does not list.
- `mise.toml` -- the eight new tasks.
- `docs/architecture/model.c4` (+ `generated/index.mmd`, `README.md` splice) -- `releases` and `user -> releases`.
- `docs/superpowers/specs/2026-12-04-yawta-design.md` -- callouts in sections 10, 12.2 (two), and 12.3; the lead's premise commit `58fe8ee` added the others.
- `CHANGELOG.md` (now `[0.1.0] - 2026-12-11` with an empty `[Unreleased]`), `CLAUDE.md`, `README.md`, `AGENTS.md`, `TESTING.md`.

Not touched by the implementation: `GOAL.md` and `docs/progress.md` (the lead's; `58fe8ee` changed `GOAL.md`), `.github/workflows/ci.yml` (it already had `workflow_call`).

## Tests by taxonomy tag

No Kotlin test was added: this phase's code is build configuration, shell, and workflows, proven by the failure cases below. Counts are unchanged from Phase 2.

| Tag | JVM unit | Robolectric | Device (instrumented) | Total |
|---|---|---|---|---|
| happy | 2 | 1 | 1 | 4 |
| sad | 1 | 0 | 0 | 1 |
| raging, edge, corner | 0 | 0 | 0 | 0 |

Manual tests: MT-001 written (first runnable once a second release exists; see the ambiguities).

## Coverage

`application line coverage: 90%` (floor 85), unchanged; `domain` has no sources yet.

## Last local `mise run check` (HEAD `f67e001`, clean tree before and after)

Wall time 160 seconds (managed device already set up). Step times from the same run: `fmt` 6 s, `lint` 10 s, `banned`, `test` 7 s, `cover` 24 s, `build` 4 s, `e2e` 1 m 24 s, `arch`. `mise.lock` was not changed by the run. Tail (colour codes removed, the repository path shown as `<repo>`):

```
e2e: tests ran, none skipped: app/build/outputs/androidTest-results/managedDevice/debug/api37/TEST-api37.xml
== arch ==
...
INFO  likec4.lang workspace: found 3 source files
INFO  likec4.c4:codegen format mermaid
INFO  likec4.c4:codegen outdir <repo>\docs\architecture\generated
INFO  likec4.c4:codegen generated docs\architecture\generated\index.mmd
INFO  likec4.c4:codegen generated docs\architecture\generated\yawta.mmd
INFO  likec4.c4:codegen total 2 files
INFO  likec4.c4:codegen done in 1.1s
check.sh: all OK
```

## CI runs

| Run | Workflow | Commit | Result |
|---|---|---|---|
| 48708016340 | CI | `7846581` | success |
| 48709425119 | CI | `47719bb` | success |
| 48711366734, 48711366753, 48711366943 | CI, Dependency metadata, Release rehearsal | `8e79a95` | failure: the new scripts had mode 100644 (exit code 126), and CI's dependency verification lacked the Linux-only entries |
| 48712152195, 48712152187, 48712152355 | same three | `0fbca3f` | CI failure (Linux entries still missing); Dependency metadata failure by design (Linux added entries, uploaded as an artifact); rehearsal: guard green, build and gate red on the same verification |
| 48713580929, 48713581117, 48713580956 | same three | `fb24295` | all success; CI `check` 6 m 35 s with `mise install --locked` |
| 48714587761 | Release rehearsal | `913f222` | failure that found something: see the interrupt case below |
| 48715071956, 48715071951, 48715071940 | same three | `edfd835` | all success |
| 48715956745 | CI | `f67e001` | success, `check` 6 m 16 s |
| 48715956743 | Dependency metadata | `f67e001` | failure: Maven Central answered HTTP 429 (Too Many Requests) to one jar download; transient and not caused by the change. The workflow runs again on this report's commit. |

The ruleset requires only `check`. The run for this report's own commit is not in the table.

## `git log --oneline main..phase-3/release-and-enforcement` (before this report's commit)

```
f67e001 chore(release): 0.1.0
0a8c233 ci: drop the temporary release rehearsal
edfd835 ci: wait for the interrupted build's own cleanup in the rehearsal
913f222 ci: interrupt the rehearsal's signed build while it runs
7f74d3c docs: describe releases, the rulesets, and the release gotchas
837bade docs(release): add the release runbook, manual test MT-001, and the releases element
fb24295 build: add the entries the Linux run of the dependency metadata found
870881e feat(ci): add the rulesets and the release environment policy as code
0fbca3f fix(release): mark the release scripts executable
8e79a95 ci: rehearse the release workflow on the pull request (temporary)
ccdbb79 ci(release): add the release workflow
b78130e build: verify every Gradle dependency by SHA-256 and lock the mise tools
47719bb fix(release): retry removing the keystore while Gradle releases it
250a8b7 fix(release): read apksigner's verbose output and pass Gradle an absolute keystore path
2f25b0a fix(release): create the keystore directory under umask 077
7846581 feat(sdk): pin apksigner by SHA-256 and add --no-emulator
07d0178 fix(e2e): fail when E2E_DEVICE_SERIAL names a device adb does not list
d470104 feat(release): add the release guard, build, verify, and changelog scripts
c7f932c feat(release): sign the release build from all four inputs or fail
58fe8ee docs(spec): record the Phase 3 premise check
```

`git status --porcelain`: empty before and after the last gate run. The rehearsal workflow is in the history (`8e79a95` to `0a8c233`) and not in the tree.

## How each failure case was shown

Signing in `app/build.gradle.kts` (throwaway values only; Gradle run through `mise run gradle`):

| Case | Result |
|---|---|
| No `YAWTA_*` input set | BUILD SUCCESSFUL, unsigned minified release APK (the gate's case) |
| Only `YAWTA_KEY_ALIAS` set | FAILED, names the three missing inputs |
| `-Pyawta.signed=true` with none set | FAILED |
| `-Pyawta.signed=true` with `YAWTA_KEY_PASSWORD` empty | FAILED |
| `-Pyawta.signed=true` with a blank `YAWTA_KEYSTORE_PASSWORD` | FAILED |
| `-Pyawta.signed=yes` | FAILED (`must be 'true' or 'false'`) |
| `YAWTA_KEYSTORE_FILE` naming no file | FAILED |

`release:build` with a throwaway keystore generated under `build/` with `mise exec -- keytool` (RSA 2048, 2 days, throwaway passwords; keystore and password file deleted afterwards):

- Success: version name and code read back from the APK with `aapt2` (`0.1.0` / `1000`), one v2 signer, certificate matched the throwaway digest, `yawta-0.1.0.apk` and its `.sha256` written (`sha256sum -c` OK), keystore directory removed, no alias or password in the log or in `app/build` text files.
- Refused, each with a message naming inputs and never values: an empty `YAWTA_KEY_PASSWORD`; a blank `YAWTA_CERT_SHA256`; nothing set (names all five); `YAWTA_KEYSTORE_B64` not base64 (directory removed); an existing keystore directory; a dirty tree; a local tag naming another commit than `HEAD`.
- Wrong password: Gradle fails, the directory is removed (after the Windows retry fix). Wrong expected digest: the build succeeds, the certificate check fails, no output files are written, the directory is removed.
- Interrupt (Linux, rehearsal 48715071940): SIGINT to the whole process group while the keystore was on disk ended the build with status 130 and no APK; the keystore directory was gone 1 second after `mise` exited (see discrepancy 9). The first attempt with `timeout -s INT` never interrupted anything (the second build was up to date and finished first), and on Windows the signal did not reach the script through `mise run`; both were replaced by the process-group test.

`release:verify`: passes with the digest upper-case with colons, lower-case, and space-separated; fails on a wrong last byte, `not-a-digest`, no expected digest, the debug APK (another certificate), a missing file, a tampered APK (`DOES NOT VERIFY`, chunk digest mismatch), and the gate's unsigned release APK (`DOES NOT VERIFY`, `ERROR: Missing META-INF/MANIFEST.MF`, then `release: apksigner does not verify <repo>/app/build/outputs/apk/release/app-release-unsigned.apk`).

`changelog:section` on sample files: prints the section for a good version, a second version, and a CRLF file; fails with a message on an empty `[Unreleased]`, a missing version, an empty section, a duplicated section, a dateless heading, `v0.1.0` given as a version, and a missing file. On the real file: `0.1.0` prints 55 lines (`### Added`, `### Changed`); `0.1.1` fails with `changelog: CHANGELOG.md has no section for [0.1.1]`.

`release:version`: `v0.1.0` -> `0.1.0` / 1000; `v1.2.3` -> 1002003; `v2100.0.0` -> 2100000000. Fails: `v9999.999.999` (code too large), `v0.0.0` (code 0), `v01.2.3`, `v1.1000.0`, `v1.2`, `1.2.3`, `v1.2.3-rc.1`, `v2101.0.0`.

`release:guard` (scratch clone, since deleted): passes for `v0.1.0` with no releases and with releases `v0.0.9` and `v0.0.10`; fails when not greater than `v0.1.0` or `v0.2.0`, when a release tag is not SemVer (`nightly`), when there is no changelog section, when the commit is not on main (also on Linux in the rehearsal: `release-guard: the commit of v0.0.2 (...) is not on origin/main; a release is cut from main only (spec K-11)`), on `v1.0`, on a tag that does not exist, and on `--main nosuchref`.

Dependency verification: one hex digit of the ktlint jar's checksum changed turned `mise run check -- fmt` red (`Dependency verification failed for configuration ':ktlint' One artifact failed verification: ktlint-cli-1.8.0-all.jar`); restored, green. In CI the missing Linux entries turned `check` red until they were added.

SDK script: one byte of `build-tools/37.0.0/lib/apksigner.jar` changed made `mise run sdk` fail with expected and actual digests; restored.

`e2e`: `E2E_DEVICE_SERIAL=emulator-9999` fails with `e2e: E2E_DEVICE_SERIAL names emulator-9999, which adb does not list as a usable device. adb lists: nothing` and the next-step line; `" emulator-9999 , ,emulator-9998"` names both.

Rulesets and environment scripts: besides the real dry runs below, both ran against a fake `gh` on `PATH` (canned API responses under `build/`, any write fails): an unchanged ruleset reads `the same as the file` even with API defaults added (`required_reviewers: []`, `id`, `source`); a changed one shows `enforcement` and `rules` now and in the file; without `--dry-run` the first write is attempted (`PUT .../rulesets/101`); an environment with policies `v*` and `main` and a wait timer and reviewer keeps `v*`, deletes `main`, and sends the timer and reviewer back in the PUT; a missing environment fails with `no environment 'release' ... the owner creates it`. This found a bug: a carriage return at the end of each `--jq` line (Windows `jq`) made the script delete the `v*` policy it had just kept; both scripts now strip `\r`.

Workflow syntax: `mise exec jactionlint@2.7.1 shellcheck@0.12.0 -- jactionlint .github/workflows/*.yml`, clean. actionlint 1.7.12 rejects the `cache-mode` key, so jactionlint (jdx's fork, which knows it) is the validator; recorded in `CLAUDE.md`.

## Dry runs against the repository (read-only, run again at `f67e001`; nothing applied)

`mise run release:environment -- --dry-run`:

```
release-environment: repository InfiniteRoomLabs/yawta, environment release, dry run: nothing is changed
now:
  environment: {"deployment_branch_policy":null,"name":"release","protection_rules":[]}
  deployment policies: none
PUT repos/InfiniteRoomLabs/yawta/environments/release with {"deployment_branch_policy":{"custom_branch_policies":true,"protected_branches":false}}
add the tag policy 'v*'
```

`mise run rulesets -- --dry-run`:

```
rulesets: repository InfiniteRoomLabs/yawta, dry run: nothing is changed
ruleset main: create from .github/rulesets/main.json (no ruleset has that name)
ruleset tags: create from .github/rulesets/tags.json (no ruleset has that name)
settings now:  {"allow_merge_commit":true,"allow_rebase_merge":true,"allow_squash_merge":true,"delete_branch_on_merge":false}
settings want: {"allow_merge_commit":true,"allow_squash_merge":false,"allow_rebase_merge":false,"delete_branch_on_merge":true}
```

## Ship-time commands for the lead, in order

Run from the repository root on the phase branch with the owner's admin `gh` login.

1. `mise run redact -- --range main..phase-3/release-and-enforcement` -- prints `redaction-check: clean`.
2. `mise run release:environment` -- prints the dry-run lines above (without "dry run"), then `  added: id <n>, tag v*`, then `now:` with `"deployment_branch_policy":{"custom_branch_policies":true,"protected_branches":false}` and `deployment policies (id type name):` / `<n> tag v*`.
3. `gh api repos/InfiniteRoomLabs/yawta/environments/release/deployment-branch-policies --jq '.branch_policies[] | "\(.type) \(.name)"'` -- prints exactly `tag v*`.
4. `mise run rulesets` -- prints `created: id <n>, enforcement active, 4 rules` for `main` and `... 3 rules` for `tags`, `settings set:  {"allow_merge_commit":true,"allow_rebase_merge":false,"allow_squash_merge":false,"delete_branch_on_merge":true}` (`gh` sorts the keys), and `rulesets now:` with `main (id <n>): branch, active` and `tags (id <n>): tag, active`.
5. `mise run rulesets -- --dry-run` -- now prints `ruleset main (id <n>): update from ...` / `the same as the file` for both, and `settings now` holding the same values as `settings want` in sorted key order (the idempotency check).
6. `gh pr ready 4`, then `gh pr checks 4 --watch` -- `check` passes on the head commit. If `main` moved since the branch was cut, the up-to-date rule needs `gh pr update-branch 4` and a new `check` first.
7. `gh pr merge 4 --merge --subject "Merge pull request #4: Phase 3, release and enforcement" --body "<gate summary>"` -- without `--subject` the subject is GitHub's default `Merge pull request #4 from <branch>`. The branch is deleted on merge.
8. `gh run list --branch main --workflow CI --limit 1` -- `success` on the merge commit.
9. `git fetch origin && git tag v0.1.0 origin/main && mise run release:guard -- v0.1.0` -- prints `version_name=0.1.0`, `version_code=1000`, `commit=<merge commit>`.
10. `git push origin v0.1.0`, then `gh run list --workflow Release --limit 1` and `gh run watch <id> --exit-status` -- `guard`, `gate / check`, `build`, `publish` all succeed; the `build` log ends its checks with `release: the signing certificate matches the expected SHA-256`.
11. `gh release view v0.1.0 --json assets --jq '.assets[].name'` -- `yawta-0.1.0.apk` and `yawta-0.1.0.apk.sha256`.
12. `gh release download v0.1.0 --pattern 'yawta-*' --dir build/v0.1.0 && (cd build/v0.1.0 && sha256sum --check --strict yawta-0.1.0.apk.sha256)` -- `yawta-0.1.0.apk: OK`.
13. `mise run release:verify -- build/v0.1.0/yawta-0.1.0.apk --expected "$(gh variable get YAWTA_CERT_SHA256)"` -- `Verifies`, one v2 signer, and `release: the signing certificate matches the expected SHA-256`. It also prints the certificate digest (public, but secret-shaped): keep it out of reports and commits.
14. The unmergeable pull request: a branch from `main` with one failing test (for example `assertEquals(1, 2)` in a new `happy_planted_failure`), `gh pr create` (not draft), wait for `check` to fail, then `gh pr merge <n> --merge` -- refused by the ruleset (required status check `check` failing); then `gh pr close <n> --delete-branch`.

If the release fails, `docs/release.md` ("When a release fails") applies: never move or delete the tag; fix with the next patch version.

## Spec discrepancies, ambiguities, and how they were resolved

1. Signing inputs (section 10): the keystore is PKCS12 (`storeType = "pkcs12"`); a blank value counts as unset; a new property `yawta.signed=true` (passed only by `release:build`) makes a missing input fail instead of yielding an unsigned APK. `dependenciesInfo` also sets `includeInBundle = false`. Section 10 callout.
2. Build Tools (section 10): not fetched by the script (the pinned Android CLI downloads them); `lib/apksigner.jar` is pinned by SHA-256 and checked on every `mise run sdk`, because the release check runs it; `aapt2` only reads the version back. Section 10 callout.
3. The APK carries an APK Signature Scheme v2 signature only (minSdk 26: no v1 from the Android Gradle plugin; no v3). `apksigner verify --print-certs -v` prints `V2 Signer: certificate SHA-256 digest:`, not the `Signer #1` form, so the check counts distinct digests and requires `Number of signers: 1`. Section 12.3 callout.
4. Gradle dependency verification is a first-use trust of what the repositories served; the first Linux run on an empty cache added nine entries the warm-cache Windows run had not written (the aapt2 Linux jar, eight POM and module files); all nine were cross-checked against the local Gradle cache or a fresh download. Why the Windows run left them out was not established. Section 10 callout, `CLAUDE.md` procedure.
5. `mise.lock`: `mise lock --check` does not exist in the local mise 2026.10.18; locally `mise install --locked` fails only on a tool from the user's global config (`fnox@latest`), so `CLAUDE.md` names the project's tools. CI installs with `--locked`.
6. `cache-mode` (section 12.3): used as a workflow and job key (`none` everywhere in `release.yml`, `read` for the job that calls `ci.yml`). Under `read`, the called gate restored the caches and its save attempts were refused with a warning (`cache write denied: token has no writable scope`); the job passed.
7. Ruleset details (section 12.2 callout): `check` is bound to `integration_id` 15368 (GitHub Actions, read from this pull request's check run); `can_admins_bypass` on the environment is true and cannot be set through the REST API (owner's call in the settings page); tag creation stays allowed, which leaves a residual risk (below).
8. The Android Gradle plugin's wrong-password error names the key alias (masked in CI as a secret). Section 12.3 callout, `CLAUDE.md`.
9. `mise run` exits on SIGINT at once, before the script's trap has run; the script removes the keystore once Gradle stops (1 second later on the runner). The always-run step in `release.yml` covers a cancelled job regardless. Section 12.3 callout.
10. Windows: a failed signed build keeps the keystore file open briefly (`Device or resource busy`); the script retries removal for up to 10 seconds. `mkdir -m 700` fails on Windows, so the directory is made under `umask 077`.
11. Scripts committed from Windows lacked the executable bit and failed on Linux with exit code 126 (`CLAUDE.md`, `AGENTS.md`).
12. MT-001 vs the release gate: the manual-test format says an empty `.results` is a stop at release time, and `TESTING.md` said a FAIL refuses the tag. MT-001 can only run after a release is published and needs two releases and the owner's phone, so it cannot gate v0.1.0 or any tag. `TESTING.md` now says so; whether release-prep treats MT-001 as not due until Phase 10 is the lead's call.
13. The `[0.1.0]` notes hold every entry since the project began (55 lines), as section 12.4 implies for a first release.

## Proposals (need the owner or the lead)

- Close the tag-creation gap: a `creation` rule on `v*` tags with an admin bypass (`RepositoryRole` admin, id 5), so only an admin can push a release tag. Today only the owner has write access, so the risk is theoretical; spec 12.2 says creation stays allowed, so it is not done.
- Turn off "Allow administrators to bypass configured protection rules" on the `release` environment (settings page only).
- Publish the certificate SHA-256 somewhere public (README or release notes) so users who are not collaborators can check an APK; today it is a repository variable only collaborators can read.
- Section 17, X-10: once the rulesets are applied, mark availability CONFIRMED.
- The Dependency metadata workflow's path filter is evaluated over the whole pull request, so it runs on every push to a pull request that touches the Gradle build (about 5 minutes each). It is not required by the ruleset.

## Processes

- Emulators: the managed device was shut down by Gradle after each gate run; one emulator watchdog left by the last gate run (`emulator -kill <pid> -sleep 600`, pid 32940) was stopped by its process id.
- Gradle: the Gradle 9.9.3 daemon on the mise JDK that ran this phase's builds (pid 44284) is stopped by its process id after this report's commit; no Kotlin compile daemon was running.
- The `adb` server (pid 39460) predates this work and was left running.
- Scratch under `build/` (logs, the fake `gh`, sample changelogs, the throwaway-signed and tampered APKs) is gitignored; the throwaway keystore and its password were deleted right after use, and the scratch clone used for the guard tests was untrusted in mise and deleted.

## Fix round

One commit, `fix(release-and-enforcement): apply the review-gate findings`, on top of `450de65`, by a fresh implementer with the lead's triage and the QA report as the authority. A commit cannot name its own hash or the CI runs that follow it; those, and the gate run on the final commit, are in the hand-back to the lead. Numbers are each report's own.

### Applied

| Item | What changed |
|---|---|
| QA 3 / security 7(c) | `--dependency-verification strict` on both Gradle command lines of `scripts/check.sh` (the `gradle()` function, so every step but `cover`, and the `cover` call) and on the one in `scripts/release-build.sh`. |
| QA 4 / security 2, code review 11 (trap order) | `scripts/release-build.sh`: `export -n` of the four secrets right after the input check; the Gradle subshell exports the keystore path and the three inputs Gradle reads, and unsets `YAWTA_CERT_SHA256`; `remove_keystore` runs as soon as Gradle returns. The trap is set before the directory is made, with `keystore_dir` empty until the script has made it (so a pre-existing `--keystore-dir` is still refused and never removed), returns quietly when the directory is gone (one removal line on success), and clears itself before failing so a stuck directory is not retried twice. The absolute path of `--keystore-dir` goes through a separate variable, so a failed `cd` no longer leaves an empty directory behind. |
| QA 2 / code review 2 | Fifth guard condition in `scripts/release-guard.sh`: refuse when `CHANGELOG.md` at the tagged commit has an entry under `[Unreleased]`; more than one `[Unreleased]` heading is refused too (it cannot be told empty), none is accepted. Documented in the script header, spec 12.3 callout of 2026-12-11, `docs/release.md` (tag rules and "Cutting a release" step 1), the `release:guard` task description, the `release.yml` comment, and `CLAUDE.md` Shipping. |
| QA 9 / simplification 1 | `release_newer` deleted from `scripts/lib/release.sh`; the guard compares version codes. |
| QA 6 | `scripts/release-environment.sh`: `policies()` returns non-zero when either read fails (it runs in a command substitution, where bash drops `set -e`), and every caller stops with `cannot read the deployment policies of 'release'`; the environment read in `state()` stops too. |
| QA 7 | `scripts/rulesets.sh` sorts both rule lists by `type` before comparing. |
| Security 12 | `scripts/rulesets.sh` prints the commit and branch whose files it applies and refuses a dirty tree for an apply; a dry run still runs on a dirty tree and says so. |
| Security 1 / QA 8 | `.github/rulesets/tag-creation.json` with exactly the security lane's JSON; `tags.json` untouched. Spec 12.2 callout of 2026-12-11 (role id 5 INFERRED until applied; `current_user_can_bypass` must read `always`; the `OrganizationAdmin` fallback), `docs/release.md`, `CLAUDE.md` Shipping, changelog. Spec section 3 untouched. |
| QA 1 / code review 1 | Subshell form of the checksum step in `docs/release.md` and MT-001 step 2; `docs/release.md` also says `mise run` echoes the expected digest. |
| QA 5 + security 11 | `docs/release.md` "Local signed builds": the signing variables are set for `mise run release:build` only; where the alias stays (`.gradle/` execution history after every signed build; the single-use daemon log after a failed one). |
| Code review 4 | `TESTING.md`: who runs MT-001 and when, that an unrun or older `.results` line does not stop a tag before Phase 10, and what a `result=FAIL` line requires; "a FAIL refuses the tag" now applies to manual tests that can run before publication. |
| Code review 7 | `docs/release.md`: delete a local, unpushed tag after a failed guard (the never-delete rule is about pushed tags); re-running `publish` works for seven days; the four inputs go only to `release:build`; a reader without repository access cannot check the signer. |
| Code review 11 | Spec 13.1 and 13.2 callouts: Phase 3 does not park for the signing key. |
| Simplification 2 | `CLAUDE.md` Build Tools gotcha names the four places; a comment in `scripts/lib/release.sh` says the gate does not read its line. |
| Security 5, 6, 8 (last bullet) | `CLAUDE.md` Shipping: what a green `check` proves and what to read before merging. `CLAUDE.md` dependency-metadata gotcha: take the artifact only from a maintainer's branch; the mechanical review. `docs/release.md`: a hand-made release not tagged `vX.Y.Z` makes every later guard fail. |
| QA 11 | `CLAUDE.md` Gotchas: no clone, copy, or worktree inside the repository while the gate runs; the `.worktrees/` convention line points at it. |
| Code review 3 | `[0.1.0]` lead-in (what 0.1.0 is); stale lines corrected ("Draft ... nothing locked", "Phase 1 live", "unsigned without them", "placeholders stay until Phase 1", the seven-step list, the blank line inside `### Added`); a `### Changed` line for this phase's docs and spec callouts; the release-script, verification, and ruleset lines updated for this round. Every line under `[0.1.0]`; `mise run changelog:section -- Unreleased` fails with `is empty`. |

### Declined

- QA 10 (`:app:connectedDebugAndroidTest` in the `--with-device` branch of `scripts/dependency-metadata.sh`): the edit itself is one line and leaves the default path alone, but that task runs on every device `adb` lists and removes the app and its data when it ends; `scripts/check.sh` takes a listed device only when `E2E_DEVICE_SERIAL` names it or it is an emulator without the app. Added on its own line it would bypass that rule (a phone holding the owner's data included), and with nothing listed it fails. Doing it safely needs the gate's device selection, which is more than one line. Left as is.

### Verification

- `release:guard` (local tags and synthetic commits, no clone; `--releases <file>`), 15 cases: default `--main` refuses (not on `origin/main`); no releases, `v0.0.9` + `v0.0.10`, `v0.0.999` + a CRLF line pass; `v0.1.0`, `v0.2.0`, `v0.10.0`, `v1.0.0` refuse with "not greater"; `nightly` refuses with "cannot be ordered"; `v0.1.1` refuses with no section; `--main nosuchref` refuses. New: a commit whose `[Unreleased]` holds one `### Fixed` entry refuses (`the [Unreleased] section of CHANGELOG.md at v0.1.0 is not empty; ...`, exit 1); two `[Unreleased]` headings refuse; no `[Unreleased]` heading passes; a heading with only `### Added` under it passes. Every pass prints `CHANGELOG.md has no entry under [Unreleased]`.
- Fake `gh` (canned answers, every call logged, nothing sent): `mise run rulesets` on a dirty tree refuses with 0 `gh` calls; the dry run against a canned state whose `tags` and `main` rules are in another order prints `the same as the file` for all three rulesets; `release:environment` healthy keeps `v*` and deletes the branch policy; a failed custom-policy read before any write stops with no write; QA's case (the read after the PUT fails) stops after the PUT with exit 1 and no POST; a failed policy list stops.
- Real repository, read-only: `mise run rulesets -- --dry-run` prints `ruleset tag-creation: create from .github/rulesets/tag-creation.json (no ruleset has that name)` between `main` and `tags`, exit 0; `mise run release:environment -- --dry-run` prints the same lines as before this round.
- `release:build` with a throwaway PKCS12 key under `build/` (deleted afterwards), with a temporary probe before the `aapt2` call (the file marked `assume-unchanged` for the run, then reverted): `--keystore-dir` relative path, BUILD SUCCESSFUL in 1 m 32 s with strict verification, `removed the keystore directory` once, probe `exported YAWTA_KEY* variables: 0; keystore file on disk: no`, `versionCode='1000' versionName='0.1.0'`, one v2 signer, certificate match; then `(cd <dir> && sha256sum --check --strict ...)` OK and `mise run release:verify` from the root passes in the same shell. Wrong password (default temporary directory): BUILD FAILED, `the Gradle build failed`, one removal line, no output, exit 1, no keystore left in any temporary directory. An existing `--keystore-dir` is refused and its contents are untouched; a missing input is refused before anything is written. No password in any log.
- `jactionlint` prints nothing; `usage lint` reports no issues for all 13 scripts; modes unchanged (100755, and 100644 for `scripts/lib/release.sh`); the three ruleset files parse; no non-ASCII character in an added line; `mise run changelog:section -- 0.1.0` prints the notes and `-- Unreleased` fails with `is empty`; `mise run redact` ends `redaction-check: clean`.
- Gate on the preliminary commit of this round, which differs from the final one only by this section: clean tree, exit 0 in 159 s, all eight steps, `check.sh: all OK`; unit tests 4 (`DomainImportRuleTest` 3, `MainActivityTest` 1), none skipped; `application line coverage: 90%`; `e2e` on the managed device `api37`, `tests="1" failures="0" errors="0" skipped="0"`; no "Dependency verification failed" and no new deprecation with the strict flag.

### Ship list changes (for the list above)

- Step 4: `mise run rulesets` runs from the clean phase branch and first prints `rulesets: the files of commit <sha> (phase-3/release-and-enforcement)`; it prints a third `created:` line, `tag-creation`, `1 rules`, between `main` and `tags`, and `rulesets now:` lists three rulesets.
- After step 4, before any tag: `gh api repos/InfiniteRoomLabs/yawta/rulesets/<id of tag-creation> --jq .current_user_can_bypass` prints `always`; if not, the `OrganizationAdmin` fallback in `docs/release.md`.
- Step 5: `the same as the file` for all three rulesets.
- Step 9: the guard also prints `CHANGELOG.md has no entry under [Unreleased]`; before it, `mise run changelog:section -- Unreleased` fails with `is empty`.
- Step 10: the tag push goes through the `tag-creation` bypass; a notice that a rule was bypassed is expected.

### Left behind

- `build/fixround/` (gitignored): logs without secret values, the fake `gh`, canned ruleset answers. The throwaway alias, never a real value and no password, is still in `.gradle/9.9.3/executionHistory/executionHistory.bin`; the single-use daemon log of the wrong-password build was deleted. The synthetic guard-test commits are unreachable objects (no ref names them); every local tag was deleted.
