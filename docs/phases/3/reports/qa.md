# Phase 3 (release-and-enforcement) -- QA lane report

Verdict: **PASS** (0 blocking, 12 advisory). Findings 1, 2, and 3 should go into the fix commit, because they are cheap, each was run here, and a `v*` tag and its release notes cannot be changed afterwards. Finding 12 is an incident of this lane's own and needs the lead's eye.

Subject: branch `phase-3/release-and-enforcement` at `4bd6115`, clean tree, draft pull request 4. The pushed branch and the pull request's head are still `57fd538`; `4bd6115` adds only the three lane reports and is not pushed, so the green `check` and `linux` runs on the pull request are for `57fd538`. What PASS covers: everything that can be shown before ship. What it does not cover, because only the ship step can show it: the rulesets and the environment policy applied, the unmergeable pull request, and the real release run (`release` environment, real secrets, `gh release create`), which has never run.

No real signing input was used or read: the shell held 0 variables whose name starts with `YAWTA_` before this lane set throwaway ones, and no `fnox`, vault, secret, or `YAWTA_CERT_SHA256` read was made. Nothing on GitHub was changed (read-only `gh` calls and `--dry-run` only; every apply ran against a fake `gh`). No physical device was used.

## Gate runs (work order item 1)

| Run | Tree | Exit | Time | Result |
|---|---|---|---|---|
| 1 | clean, `4bd6115` | 1 | 189 s | `fmt` to `e2e` green; `arch` RED, caused by this lane (finding 11): a scratch clone under `build/` gave LikeC4 a second project. Not a defect of the branch. |
| 1b | clean, scratch clone removed | 0 | 142 s | all eight steps green, `check.sh: all OK` |
| 2 (final, after every experiment was reverted) | clean | 0 | 150 s | all eight steps green, `check.sh: all OK` |

`git status --porcelain` was empty before and after each run. From the result files, not the exit codes, in runs 1b and 2: unit tests 4 in 2 suites (`DomainImportRuleTest` 3, `MainActivityTest` 1), 0 skipped, 0 failed; `e2e` on the managed device `api37`, `TEST-api37.xml` reports `tests="1" failures="0" errors="0" skipped="0"` (`ColdStartTest.happy_a_cold_start_shows_the_launcher_label`). Coverage: `application line coverage: 90%` (floor 85); `domain` has no sources, so `koverVerifyDomain` ran and printed no figure. Step times in run 2: `fmt` 11 s, `lint` 8 s, `test` 4 s, `cover` 24 s, `build` 4 s, `e2e` 1 m 18 s. Tail of run 2:

```
e2e: tests ran, none skipped: app/build/outputs/androidTest-results/managedDevice/debug/api37/TEST-api37.xml
== arch ==
...
check.sh: all OK
```

Linters: `mise exec jactionlint@2.7.1 shellcheck@0.12.0 -- jactionlint .github/workflows/*.yml` prints nothing, exit 0. `mise exec -- usage lint <script>` prints `No issues found.` for all 13 scripts. Modes: 100755 for every script, 100644 for `scripts/lib/release.sh`. `mise run redact -- --range main..phase-3/release-and-enforcement` ends `redaction-check: clean`. Plain `shellcheck -x scripts/*.sh` is NOT clean (exit 1): it rejects the `usage` shebang of every script (SC1008), and reports SC1087 at `scripts/check.sh:86` (Phase 2 code; harmless inside the quoted pattern) and SC2148 for the sourced library. Nobody claimed that command; it is here because the code-review lane asked.

## Findings

### 1. ADVISORY (fix commit) -- the documented download check does not work as written

`docs/release.md:80-81`, `app/src/test/manual/MT-001-update-keeps-data.md:19` and `:24`. Code-review finding 1, confirmed by running it. With an APK and its checksum file in a scratch directory under `build/`, in one shell:

- Command: `cd <dir> && sha256sum --check --strict yawta-0.1.0.apk.sha256`, then `mise run release:verify -- <dir>/yawta-0.1.0.apk --expected <digest>`.
- Expected by the page: the verification runs.
- Observed: `yawta-0.1.0.apk: OK`, then `release: no APK at <repo>/<dir>/<dir>/yawta-0.1.0.apk`, exit 1.
- With the proposed fix, `(cd <dir> && sha256sum --check --strict yawta-0.1.0.apk.sha256)` followed by the same second command from the root: apksigner runs (`Verifies`, `Number of signers: 1`).

In MT-001 the broken outcome is in no Expect list. Small addition: `mise run` echoes its command line, so step 3 of both pages prints the expected digest on the `[release:verify] $ ...` line as well; the value is public, but the ship list says to keep it out of reports.

### 2. ADVISORY (fix commit or the ship step) -- the guard passes while `[Unreleased]` still holds entries

`scripts/release-guard.sh:64-70`, `CHANGELOG.md:7-9`. Code-review finding 2, confirmed.

- Now: `mise run changelog:section -- Unreleased` prints `changelog: the [Unreleased] section of CHANGELOG.md is empty`, exit 1. So today the proposed ship check (b) holds.
- Plant, in a scratch clone under `build/` (since deleted): one `### Fixed` entry under `[Unreleased]`, committed, tagged `v0.1.0`. `mise run release:guard -- v0.1.0 --main HEAD --releases <empty file>`: expected by a careful reader, a refusal; observed `release-guard: CHANGELOG.md has a section for 0.1.0`, the three output lines, exit 0. `mise run changelog:section -- Unreleased` there prints the planted entry, exit 0.

So a line the fix round or the ship commit writes under `[Unreleased]` is left out of the v0.1.0 notes for good and nothing stops the tag. Take proposal (b) as a ship step at the least ("`changelog:section -- Unreleased` must fail with `is empty` on the commit to be tagged"); proposal (c), a fifth guard condition, is the durable form.

### 3. ADVISORY (fix commit) -- dependency verification can be switched to lenient from outside the tree; the proposed flag closes it

`scripts/check.sh:17` and `:168`, `scripts/release-build.sh:103`. Security finding 7(c). The lane proposed the flag; this lane also ran the attack it guards against. Plant: one hex digit of the `ktlint-cli-1.8.0-all.jar` checksum changed in `gradle/verification-metadata.xml`, then `mise run check -- fmt`:

| Case | `check.sh` | Environment | Observed |
|---|---|---|---|
| C | as committed | none | BUILD FAILED, `Dependency verification failed for configuration ':ktlint'` |
| D | as committed | `GRADLE_OPTS=-Dorg.gradle.dependency.verification=lenient` | the message is printed and the build goes on: **BUILD SUCCESSFUL** |
| A | with `--dependency-verification strict` | none | BUILD FAILED |
| B | with `--dependency-verification strict` | the same `GRADLE_OPTS` | BUILD FAILED |

Without the plant and with the flag in both Gradle command lines of `scripts/check.sh`, the steps `fmt`, `lint`, `test`, `cover` (90%), and `build` each ended BUILD SUCCESSFUL with no new deprecation (their exit 1 was only `FAILED (dirty tree)`, as designed for an edited script). `e2e` goes through the same `gradle()` function and was not re-run with the flag. Case D means a variable or a `gradle.properties` outside the repository turns the gate's verification into a log line. A fresh runner has neither, so CI is not affected today; the flag costs three words per command line. `scripts/release-build.sh` was not run with the flag (same option, same Gradle). Plant and edit reverted; `fmt` green afterwards.

### 4. ADVISORY (fix commit) -- the signing secrets reach `aapt2` and apksigner; the proposed fix works

`scripts/release-build.sh:100-122`. Security finding 2, confirmed with a probe line in front of the `aapt2` call and a throwaway keystore (RSA 2048, two days, made-up password and alias, under `build/`, deleted):

- As committed: `exported YAWTA_KEY* variables: 4; keystore file on disk: yes`.
- With `export -n` of the four secrets after the input check, the three Gradle needs exported inside the Gradle subshell, and `remove_keystore` called right after Gradle: `exported YAWTA_KEY* variables: 0; keystore file on disk: no`; the build still ends with `Number of signers: 1` and `release: the signing certificate matches the expected SHA-256`; `sha256sum -c` OK; `mise run release:verify` on the output passes; the APK is byte-identical to the one the unedited script built.
- The failure path with the fix (wrong password): BUILD FAILED, `release-build: the Gradle build failed`, `removed the keystore directory`, directory gone.

One cosmetic effect for the fix round: on success `release-build: removed the keystore directory` prints twice (the early call and the EXIT trap); make the trap quiet when the directory is already gone. The script refuses a dirty tree, so the edited script was run with `git update-index --assume-unchanged` on that one file, undone afterwards.

### 5. ADVISORY -- where a signed build leaves the alias; no password found anywhere

Security finding 11, searched after throwaway signed builds (file names and counts only):

| Where | Password | Alias |
|---|---|---|
| `.gradle/` | 0 files | 1 file: `.gradle/9.9.3/executionHistory/executionHistory.bin` |
| `app/build/`, `build/` (scratch excluded), `.kotlin/`, `.android-user/` (AVD excluded) | 0 | 0 |
| Gradle user home `daemon/9.9.3/*.out.log` after a successful `release:build` | 0 | 0 |
| The same logs after a wrong-password `release:build` | 0 | 1 file per failed build |

Two things the other lanes did not have. (a) Gradle records the key alias as a task input in the project's execution history, also for `release:build` (`--no-daemon --no-configuration-cache --no-build-cache` do not turn the history off). (b) `--no-daemon` still forks a single-use daemon (the security lane said so), and its log in the Gradle user home keeps the Android Gradle plugin's wrong-password message, alias included. On a hosted runner both go away with the runner and neither is uploaded. For a local signed build (spec 12.5 step 4, not set up yet) the alias, which is a secret, stays in `.gradle/` and in the user's Gradle home; `docs/release.md` "Local signed builds" should say so.

The security lane's inference that a plain Gradle call with the configuration cache on would store the passwords was also run: `mise run gradle -- :app:assembleRelease` with the four throwaway inputs, `Configuration cache entry stored`, BUILD SUCCESSFUL, then the same search: password in 0 files, plain or UTF-16, in `.gradle/` (the configuration cache included), `app/build/`, `build/reports/`, and the daemon logs. So no plain-text password was found; whether the stored entry holds it in another encoding was not established, and the advice (set the signing variables for `release:build` only) stands.

### 6. ADVISORY -- `scripts/release-environment.sh` reports success after a failed read and leaves another policy in place

`scripts/release-environment.sh:41-45`. Code-review finding 8, second part, reproduced with a fake `gh` (canned environment with policies `v*` tag and `main` branch; the one read inside `policies()` made to fail; writes logged, nothing sent):

- Expected: the script stops.
- Observed: `deployment policies: none`, `add the tag policy 'v*'`, a POST for a `v*` policy that already exists, NO delete of the `main` branch policy, a final `deployment policies: none`, exit 0. The healthy run against the same canned state does `keep the tag policy 'v*'` and `DELETE .../deployment-branch-policies/12`.

A transient API failure therefore ends in exit 0 with a branch still admitted to the environment that holds the signing secrets. The read-back in ship step 3 would catch it, so it stays advisory, but the fix is one assignment (`custom=$(gh api ...)` before the test, so `set -e` stops the script).

### 7. ADVISORY -- the dry run calls a ruleset different when only the order of its rules differs

`scripts/rulesets.sh:43`. Code-review finding 8, first part, reproduced with the fake `gh`: the canned `tags` ruleset with its three rules in another order gives `rules now: [deletion, non_fast_forward, update]`, `rules file: [update, deletion, non_fast_forward]`, `differs from the file as shown`. The unchanged canned state gives `the same as the file` for both. Ship step 5 reads this output as the idempotence check; sort both sides by `type` before comparing, or read such a "differs" as a pass.

### 8. ADVISORY (owner and lead) -- the proposed `tag-creation` ruleset is picked up by the script; role id 5 is confirmed only from a third-party page

Security finding 1. With `.github/rulesets/tag-creation.json` holding exactly the proposed JSON (temporary, deleted):

- `mise run rulesets -- --dry-run` against the repository (read-only): `ruleset tag-creation: create from .github/rulesets/tag-creation.json (no ruleset has that name)` between `main` and `tags`, the settings lines as in the implementer's report, exit 0.
- Apply against the fake `gh`: three `POST repos/InfiniteRoomLabs/yawta/rulesets` (one per file, in name order), then the settings `PATCH`, exit 0. No script change is needed.

Role id: GitHub's rulesets REST page gives `actor_id`, `RepositoryRole`, `bypass_mode: always`, and the `creation` rule ("Only allow users with bypass permission to create matching refs"), but no number for any role. The Terraform GitHub provider's `repository_ruleset` documentation lists `maintain` -> `2`, `write` -> `4`, `admin` -> `5`, "at the time of writing". The organization's custom-roles endpoint answers "Feature not available". So 5 = admin is INFERRED from a third-party source; whether GitHub accepts the file, and whether the owner's login matches the bypass, shows only at apply time. The lane's one-line check after applying (`current_user_can_bypass` must be `always`) is the right gate before the tag push.

### 9. ADVISORY -- simplification 1 is behaviour-preserving

`scripts/lib/release.sh:33-45`, `scripts/release-guard.sh:58-60`. With `release_newer` deleted and the version-code comparison in its place, the 14 guard cases below gave byte-identical output and exit codes (`diff` of the two logs is empty). Safe to apply.

### 10. ADVISORY -- the connected-device path of `e2e` passes under dependency verification (warm cache only)

Code-review finding 6, run. The repository's emulator, started by hand from the managed device's image (read-only, no window), without the app: `mise run check -- e2e` printed `e2e: on the device(s) <the emulator's serial> (passed to Gradle as ANDROID_SERIAL)`, `:app:connectedDebugAndroidTest` BUILD SUCCESSFUL in 49 s, the result file under `connected/debug` reports `tests="1" failures="0" errors="0" skipped="0"`, `check.sh: e2e OK`, and the app was removed afterwards. No "Dependency verification failed". Limit: this machine's Gradle cache is warm; the implementer found that an empty-cache run records entries a warm one does not, so adding `:app:connectedDebugAndroidTest` to the `--with-device` branch of `scripts/dependency-metadata.sh` is still worth doing.

### 11. ADVISORY (existing behaviour, found by accident) -- any second copy of the model under the repository root turns `arch` red, `.worktrees/` included

`scripts/check.sh:357-358`, `CLAUDE.md` ("Parallel batches ... run as worktrees under `.worktrees/`"). LikeC4's workspace is the repository root and it also reads ignored directories. Gate run 1 failed because a scratch clone sat under `build/`: `workspace: found 6 source files`, `Layout validation failed: Specify exact project, known: [yawta, yawta-1]`. Reproduced on purpose with a copy of `docs/architecture` under `.worktrees/qa/`: `mise run check -- arch` exit 1 with the same message; removed, `check.sh: arch OK`. So the worktree convention in `CLAUDE.md` and the gate cannot both hold: the first parallel batch will see a red `arch` in the main tree. Not from this phase and it blocks nothing now; it needs a Gotchas line at least (no clone or worktree of this repository inside it while the gate runs), or a project name passed to `likec4 validate`.

### 12. ADVISORY (incident of this lane) -- a `.worktrees` directory may have existed and been removed by this lane

For finding 11 this lane ran one chained command: test that `.worktrees` does not exist, create `.worktrees/qa/docs`, copy the model, run the `arch` step; then, unconditionally, `rm -rf .worktrees`. The chain stopped before the `arch` step (its log was never created) and the removal still ran. Every link succeeded when repeated one by one right afterwards, so the likeliest reading is that `.worktrees` existed and the existence test stopped the chain, in which case the `rm -rf` deleted a directory this lane had not made. What is known: `git worktree list` shows only the main tree, `.git/worktrees` does not exist, and `git worktree prune --dry-run` has nothing to prune, so no linked worktree was there; gate run 1b saw 3 LikeC4 source files, so the directory held no checkout with a model. What is not known: whether the directory existed at all, and if so what was in it (the NTFS change journal could not be read without elevation). If the lead or the owner kept anything in `.worktrees/` of this clone, it is gone. The second attempt removed only `.worktrees/qa` and then the empty parent.

## Failure cases run (item C)

`release:guard`, on local tags `v0.1.0` and `v0.1.1` at `HEAD` (deleted afterwards), `--releases <file>`:

| Case | Expected | Observed |
|---|---|---|
| default `--main` (the phase branch is not on `origin/main`) | refuse | `the commit of v0.1.0 (<sha>) is not on origin/main; a release is cut from main only (spec K-11)`, exit 1 |
| `--main HEAD`, no releases | pass | `version_name=0.1.0`, `version_code=1000`, `commit=<sha>`, exit 0 |
| releases `v0.0.9`, `v0.0.10` | pass | exit 0, "greater than every existing release (2)" |
| releases `v0.0.999` and a CRLF line | pass | exit 0 |
| release `v0.1.0` (same) | refuse | `v0.1.0 is not greater than the existing release v0.1.0`, exit 1 |
| release `v0.2.0`; `v0.10.0`; `v1.0.0` | refuse | `not greater than the existing release ...`, exit 1, each |
| release `nightly` | refuse | `the existing release nightly is not tagged v<major>.<minor>.<patch> ...`, exit 1 |
| tag `v1.0`; tag `v0.1.0-rc.1` | refuse | `is not a release tag: ...`, exit 1 |
| tag `v0.3.0` (absent) | refuse | `no tag v0.3.0 in this repository`, exit 1 |
| tag `v0.1.1` (no changelog section) | refuse | `CHANGELOG.md at v0.1.1 has no section for [0.1.1]`, exit 1 |
| scratch clone, tag `v0.1.2` on a section with only `### Added` | refuse | `the [0.1.2] section of CHANGELOG.md at v0.1.2 is empty`, exit 1 |
| `--main nosuchref` | refuse | `no ref nosuchref to check the tagged commit against`, exit 1 |

`changelog:section`: `0.1.0` prints 55 lines, exit 0; `Unreleased` -> `is empty`, exit 1; `0.1.1` -> `has no section for [0.1.1]`, exit 1; `v0.1.0` -> `is neither a version ... nor 'Unreleased'`, exit 1.

`release:version`: `v0.1.0` -> `0.1.0` / `1000`; `v01.2.3` and `v1.1000.0` -> `is not a release tag`; `v2100.0.1` -> `gives the version code 2100000001`; `v0.0.0` -> `gives the version code 0`; exit 1 each.

`release:build` (throwaway inputs): each of the five inputs unset in turn, `YAWTA_KEY_PASSWORD` and `YAWTA_KEYSTORE_B64` empty, `YAWTA_KEYSTORE_PASSWORD`, `YAWTA_KEY_ALIAS`, and `YAWTA_CERT_SHA256` blank, and none set: every case `release-build: empty or not set: <exactly the missing names>; ...`, exit 1, no keystore directory, no Gradle start, no value printed (11 cases). Success: `BUILD SUCCESSFUL`, `versionCode='1000' versionName='0.1.0'`, v2 only, `Number of signers: 1`, certificate match, both files written, `sha256sum -c` OK, `removed the keystore directory`, 100 s. Wrong password: `Failed to read key <alias> from store "...": keystore password was incorrect`, BUILD FAILED, `the Gradle build failed`, directory removed, no output files, no password in the log; the alias is in the log once, as the Gotcha says.

Gradle signing inputs (`mise run gradle -- ... :app:assembleRelease --dry-run`): only the alias set -> `Release signing needs all of ...; empty or not set: <the other three>`; `-Pyawta.signed=true` with none -> `yawta.signed=true needs every one of ...`; `-Pyawta.signed=yes` -> `must be 'true' or 'false', got 'yes'`; all four set and no file -> `YAWTA_KEYSTORE_FILE names no file`; none set -> BUILD SUCCESSFUL.

`release:verify` with a wrong expected digest on a throwaway-signed APK: `Verifies`, `Number of signers: 1`, `release: the signing certificate is not the expected one`, exit 1.

`e2e` with `E2E_DEVICE_SERIAL` naming a serial that is not listed: `e2e: E2E_DEVICE_SERIAL names <serial>, which adb does not list as a usable device. adb lists: nothing`, the next-step line, exit 1, Gradle not started.

Gate steps this phase changed, shown to bite (work order item 6): dependency verification (finding 3, case C: red) and the `e2e` serial check (above).

## GOAL stage 2 deliverables (work order item 2)

| Deliverable | State | Evidence |
|---|---|---|
| Signing from four inputs, all or none, fails when demanded | met | Gradle cases and the `release:build` cases above |
| `dependenciesInfo` off | met by reading | `app/build.gradle.kts:100-103`; not checked in the APK's signing block |
| Dependency verification; a changed checksum is red; regeneration documented | met, with finding 3 | case C; `CLAUDE.md` Gotchas |
| `mise.lock`; SDK header; Build Tools decision | met by reading | not re-tested; CI log claim taken from the other lanes |
| `changelog:section` | met | cases above |
| `release.yml` | not runnable here | linter clean; rehearsal runs taken from the other lanes; the real path is unproven until v0.1.0 |
| `release` environment accepts only `v*` | script works against the fake; NOT applied | ship step; finding 6 |
| Rulesets as code, idempotent script | script works against the fake and the real dry run; NOT applied | ship step; finding 7; the unmergeable pull request is a ship step |
| `e2e` leftover | met | case above |
| `docs/release.md`, MT-001 | met, with finding 1 | run literally |
| Changelog and version from the tag | met, with finding 2 | `[0.1.0] - 2026-12-11`, empty `[Unreleased]`; `0.1.0` / `1000` read back from the APK |
| Architecture | met | `arch` green in runs 1b and 2 |
| Docs | met by the other lanes' reading | not re-read here |
| Acceptance: gate green locally and in CI; v0.1.0 published | local: met; CI: green on `57fd538`; release: ship step | runs above; `gh pr checks 4`: `check` pass, `linux` pass |

Work order items 3 to 5 and 7: this phase adds no Kotlin, no test, and no Kover exclusion (`git diff main...HEAD -- app/` touches only `app/build.gradle.kts` signing and the MT-001 files), and nothing under `app/src/main`, so the manifest surface, the seams, and the taxonomy are as Phase 2 left them; `banned` is green.

## Lane claims run

| Claim | Lane | Result |
|---|---|---|
| The gate is green on a clean tree (160 s) | implementer | confirmed: 142 s and 150 s |
| jactionlint clean; `usage lint` clean; script modes | implementer | confirmed |
| `release:guard`, `changelog:section`, `release:version` failure tables | implementer | confirmed for every case listed above |
| `release:build` refusals, success, wrong password | implementer | confirmed; interrupt, bad base64, existing directory, dirty tree, and wrong-commit tag not run |
| Gradle signing combinations | implementer | confirmed for 5 of 7 |
| `release:verify` wrong digest | implementer | confirmed; tampered, unsigned, and debug APK not run |
| `e2e` with an unlisted serial | implementer | confirmed |
| Both dry runs; fake-`gh` runs | implementer | confirmed (the rulesets dry run against the repository; both scripts against a fake) |
| `cache write denied` line in the rehearsal | implementer, doubted by code review | confirmed: present once in the log of run 48713580956, absent from run 48715071940 |
| 1: `cd` then a root-relative path breaks | code review | confirmed (finding 1) |
| 2: `[Unreleased]` unchecked | code review | confirmed (finding 2) |
| 3: the `[0.1.0]` notes read as a development log | code review | printed: 55 lines, `### Added` and `### Changed`, the stale lines are there; a decision, not a defect |
| 6: connected-device `e2e` under verification | code review | run: passes on a warm cache (finding 10) |
| 8: array order; swallowed read | code review | both confirmed (findings 7 and 6) |
| 1: replace `release_newer` | simplification | confirmed identical (finding 9) |
| 1: `tag-creation.json` is applied with no script change | security | confirmed against the dry run and the fake; role id 5 INFERRED (finding 8) |
| 2: secrets visible to `aapt2`; `export -n` and early removal fix it | security | confirmed: 4 -> 0, build still verifies (finding 4) |
| 7(c): `--dependency-verification strict` keeps the gate green | security | confirmed for 5 of 6 Gradle steps, and shown necessary (finding 3) |
| 11: passwords in the configuration cache or daemon logs | security | not reproduced in plain text: 0 files; the alias is in the execution history and, after a failed build, in a daemon log (finding 5) |
| 3, 4, 5, 6, 8, 9, 10, 12, 13 | security | not run: settings, CI-only, or reading |
| 4, 5, 7, 9, 10, 11 | code review | not run: decisions or documentation |
| 2 to 7 | simplification | not run: documentation or optional |

## State left behind

- `git status --porcelain`: only `docs/phases/3/reports/qa.md` (this file, untracked, not committed). `HEAD` is `4bd6115`. No local tag (`git tag -l` is empty), no stash, no index flag left set.
- Every temporary edit was reverted with `git checkout --` (`scripts/release-build.sh`, `scripts/release-guard.sh`, `scripts/lib/release.sh`, `scripts/check.sh`, `gradle/verification-metadata.xml`); `.github/rulesets/tag-creation.json` was deleted.
- Removed: the throwaway keystore, its base64 copy, password, and digest; every throwaway-signed APK; the scratch clone; the fake `gh`; every log that held the throwaway alias. Kept under the ignored `build/`: `qa-gate-1.log`, `qa-gate-1b.log`, `qa-gate-2.log` and their timing files, and `build/qa3/` with scrubbed logs.
- Still holding the throwaway alias (never a real value, no password): `.gradle/9.9.3/executionHistory/executionHistory.bin`, and two single-use daemon logs in the Gradle user home, outside the repository. Left in place; say if they should go.
- `app/build/outputs/apk/release/` holds the gate's unsigned APK again. `.gradle/configuration-cache` was dropped after the signing experiments and rebuilt by the final gate.
- Processes: the emulator this lane started was stopped with `adb emu kill` and is gone; `adb devices` lists nothing. The Gradle daemon the gate runs started (pid 10656) was stopped by its process id; no Gradle or Kotlin daemon is running. One emulator watchdog from the final gate (`emulator -kill <pid> -sleep 600`, pid 43372) exits by itself within ten minutes. The `adb` server was left running.
- `.worktrees/`: does not exist now; see finding 12.
- GitHub: nothing changed. Read-only calls: `gh pr checks`, `gh pr view`, `gh run view --log` on two runs, `gh api` GET on the rulesets list, the organization's custom roles, the repository (through the dry run), and a documentation file of another public repository.
