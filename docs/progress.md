# Progress

Living status doc. Read first, update at every phase boundary. Last updated: 2026-12-15.

## Current state

- Phase 5 is done (v0.3.0): a plan file is imported through the system document picker from Settings or through the share sheet, one flow for both. The flow reads a bounded file off the main thread, checks it with the Phase 4 reader, shows the first problem and the count in the app's own words, asks before it replaces the active plan, and writes it atomically; Settings has its plan section with Restore sample plan, and the Plan screen shows the sample banner. 310 unit tests and 5 device tests (E2E-01, E2E-08 twice, E2E-09, the Notes load measurement); line coverage is 98 percent.
- The Phase 5 fix round changed hands: the session that led Phases 3 to 5 stopped with the fix round uncommitted, and the session that led Phases 0 to 2 finished it (one agent checked the uncommitted work against the QA report, proved each blocking fix with a test that fails without it, and corrected an obscured-touch filter that did nothing). The lead's gate re-run on the fix commit was green.
- Phase 4 is done (v0.2.0): the app reads plan file format v1 (`domain.plan`: model, parser, validator that never throws on what a file holds), resolves the week (`domain.schedule`), and shows the bundled sample plan on a read-only Plan screen and a Notes screen, in light and dark, with Bricolage Grotesque and Atkinson Hyperlegible bundled. The plan store reads `files/plan/active.json` and falls back to the sample; nothing writes that file yet (import is Phase 5). 143 unit tests and one device test (E2E-01); `domain` coverage is 98 percent of lines and 96 percent of branches.
- Approved on 2026-12-14 by the owner: roadmap rows 9.1 (release script tests) and 9.2 (manual tests on the emulator), and three additions to row 10 (`GOAL.md`, spec 13.1 callout).
- CI flake seen three times on 2026-12-14: Maven Central answered HTTP 429 for Robolectric's `android-all-instrumented` jar on a runner with an empty Gradle cache; `gh run rerun <id> --failed` cleared it each time. It is not a defect of the branch.
- Phase 3 is done: releases are cut by the pipeline. A `v*` tag on a commit of `main` starts `.github/workflows/release.yml` (guard, the gate, a signed build in the `release` environment with no cache, publish), which publishes the signed APK and its SHA-256 file as a GitHub release; `docs/release.md` is the runbook. v0.1.0 is the first release: the skeleton app, signed with the organization's release key.
- `main` takes pull requests only. Three rulesets are applied from `.github/rulesets/` (`main`: pull request, the `check` run from GitHub Actions on an up-to-date branch, merge commits only, no force push, no deletion, no bypass; `tags`: a `v*` tag cannot be moved or deleted; `tag-creation`: only the repository admin role creates a `v*` tag). The `release` environment accepts only `v*` tags. Applied on 2026-12-14 with `mise run release:environment` and `mise run rulesets`.
- Gradle verifies every artifact against `gradle/verification-metadata.xml` in strict mode, forced on the command line; `mise.lock` pins the mise tools; the signed build exports the signing inputs to Gradle only and deletes the keystore as soon as Gradle returns.

- Phase 2 is done: the app builds (`com.infiniteroomlabs.yawta`, one activity that shows the app name), and the gate (`mise run check`) has eight steps -- `fmt`, `lint`, `banned`, `test`, `cover`, `build`, `e2e`, `arch` -- green on the Windows development machine and in CI on Linux. A dirty tree fails the gate. A full local gate takes about two and a half minutes.
- The `e2e` step runs one instrumented test on the Gradle managed device `api37` (emulator 37.3.10, image `system-images;android-37.0;default;x86_64`), locally through the Windows Hypervisor Platform and in CI through KVM. It fails when no test ran. It uses a device `adb` lists only when that device is an emulator without the app installed, or when `E2E_DEVICE_SERIAL` names it, because a connected run removes the app and its data from the device afterwards.
- Toolchain, pinned: Temurin 25 (`mise.toml`), Gradle 9.9.3 (wrapper), Android Gradle plugin 9.5.3, Kotlin 2.5.0, Compose BOM 2026.12.00, Robolectric 4.18.1, Kover 0.9.11, ktlint 1.8.0, detekt 1.23.8 as its CLI (`gradle/libs.versions.toml`), platform API 37 and Build Tools 37.0.0 (`scripts/android-sdk.sh`). `mise install` plus `mise run sdk -- --accept-licenses` is the whole setup.
- The merged manifest requests no platform permission, keeps androidx.core's own signature permission, and exports only the launcher activity; the `build` step checks all three.
- The repository is `InfiniteRoomLabs/yawta`.
- No template placeholder is left; Phase 2 filled `<gate-steps>` in `TESTING.md`.
- Tooling on the development machine: `mise`, `adb`, and an Android emulator image with hardware acceleration are present. `mise run redact` is wired through a gitignored `mise.local.toml`.
- The release signing key exists (created by the owner on 2026-12-10, ahead of Phase 3): the `release` environment holds the four `YAWTA_*` signing secrets and the repository variable `YAWTA_CERT_SHA256` is set. It is the organization's one Android release key (spec 12.5, STATE AS OF callout). Phase 3 confirms the names with `gh secret list --env release` instead of parking for the key.
- Every commit by the owner carries a GitHub no-reply address. New commits get it from a repository-level git setting; the earlier ones were rewritten on 2026-12-10 at the owner's request, and `main` and `phase-1/skeleton-and-gate` were force-pushed. Trees, messages, and dates did not change, but 19 of the 23 commit hashes did: the hashes cited in `GOAL.md`, in this file, and in `docs/phases/1/reports/` were updated to the new ones. The Phase 1 merge is `da444c3`. The old hashes still resolve on GitHub through pull requests 1 and 2, which keep their own copies of the old commits.

## Phase ledger

A shipped phase is identified by its pull request; the merge commit is the one `git log --merges --first-parent main` shows for that branch.

| Phase | Status | Branch / merge | Notes |
|---|---|---|---|
| 0 template-cut | SHIPPED 2026-12-09 | `phase-0/template-cut`, merge `24d0baa` | Template cut, decisions, locked spec, `GOAL.md`, work orders |
| 1 skeleton-and-gate | SHIPPED 2026-12-09 | `phase-1/skeleton-and-gate`, pull request #2 | Toolchain, Gradle skeleton, seven gate steps, CI. Reports in `docs/phases/1/reports/` |
| 2 e2e-and-ci | SHIPPED 2026-12-10 | `phase-2/e2e-and-ci`, pull request #3 | Instrumented test, `e2e` step on a managed device, KVM in CI. Reports in `docs/phases/2/reports/` |
| 3 release-and-enforcement | SHIPPED 2026-12-14 | `phase-3/release-and-enforcement`, pull request #4 | Signing, dependency verification, release workflow, rulesets, v0.1.0. Reports in `docs/phases/3/reports/` |
| 4 plan-view | SHIPPED 2026-12-14 | `phase-4/plan-view`, pull request #6 | Plan reader and validator, week calendar, read-only Plan and Notes screens, theme and fonts, v0.2.0. Reports in `docs/phases/4/reports/` |
| 5 plan-import | SHIPPED 2026-12-15 | `phase-5/plan-import`, pull request #7 | Settings plan section, picker and share import, sample banner, v0.3.0. Reports in `docs/phases/5/reports/` |
| 6 tracking | not started | `phase-6/tracking` | v0.4.0 |
| 7 tracked-values-log | not started | `phase-7/tracked-values-log` | v0.5.0 |
| 8 timers | not started | `phase-8/timers` | v0.6.0 |
| 9 reminders | not started | `phase-9/reminders` | v0.7.0 |
| 9.1 release-script-tests | not started | `phase-9.1/release-script-tests` | Approved 2026-12-14. Patch release |
| 9.2 emulator-manual-tests | not started | `phase-9.2/emulator-manual-tests` | Approved 2026-12-14. Patch release |
| 10 hardening | not started | `phase-10/hardening` | Attended (manual tests on the phone). v1.0.0 |
| 11 history-scrub | not started | `phase-11/history-scrub` | Attended. Audit only unless a leak is found |

## Carried into later phases

Findings of the review gates that were triaged as "not in this phase". Each belongs to the scope of a phase that is already approved; the lead writes them into that phase's goal block when it retargets `GOAL.md`. Sources: the reports in `docs/phases/1/reports/` and `docs/phases/2/reports/` (SEC security, CR code review, QA), and the fix rounds. The three Phase 2 rows of the Phase 1 gate were done in Phase 2.

| Into | Item | Source |
|---|---|---|
| Phase 3 | Gradle dependency verification (`gradle/verification-metadata.xml`, SHA-256), generated on Gradle 9.9.2 or later; it now also covers the androidx.test runner and UiAutomator, which ships native programs | Phase 1 SEC advisory 5; Phase 2 SEC advisory 8 |
| Phase 3 | The job that holds the signing secrets restores no cache (Actions, mise, Gradle), installs the SDK fresh from the pins, and is a separate job from the `workflow_call` to the gate: the CI caches are saved after third-party code has run | Phase 2 SEC advisory 2 |
| Phase 3 | Commit a `mise.lock`; apply the seven-day release-age rule to the mise pin at its next bump; decide in spec section 10 whether Build Tools are fetched and verified by the SDK script, and correct the script header that says a digest "cannot" be compared | Phase 2 SEC advisories 3 and 4; fix round |
| Phase 3 | A serial named in `E2E_DEVICE_SERIAL` that `adb` does not list fails the `e2e` step with a message | Phase 2 fix round |
| Phase 4 | Move the System UI dialog precondition of `ColdStartTest` into one shared JUnit rule under `androidTest` when the second device test arrives, and add to `TESTING.md` that a device precondition clicks only by a system resource name, never by text, never a destructive choice | Phase 2 CR finding 5; SEC advisory 6 |
| Phase 4 | The `e2e` selection rule can pick a managed emulator that is still shutting down after a previous run (a few seconds); wait for it to leave `adb devices`, or recognise it, if back-to-back runs ever fail on it | Phase 2 QA finding 7; fix round |
| Phase 3 | Release workflow: a signed build with empty signing secrets must fail, not produce an unsigned APK; the signed build runs without the configuration cache and the build cache; no `secrets: inherit` | SEC advisory 7 |
| Phase 3 | `dependenciesInfo { includeInApk = false }` for the release APK | SEC advisory 12 |
| Phase 3 | Restrict the `release` environment to `v*` tags before the release workflow reads a secret; it was created without any protection rule | spec 12.5 callout of 2026-12-10 |
| Phase 3 | The key alias is not `yawta` and the two password secrets are equal (PKCS12); the fingerprint variable uses keytool's colon-separated form | spec 12.5 callout of 2026-12-10 |
| Phase 10 | Backup rules (`dataExtractionRules`), with fact X-9 | SEC advisory 10 |
| Phase 4 | Add `:app:connectedDebugAndroidTest` to the `--with-device` branch of `scripts/dependency-metadata.sh` if the fix round left it out, so an empty-cache run records what the connected-device path resolves | Phase 3 QA finding 10 |
| Phase 4 | Before any parallel batch: give `likec4 validate` the project name or move worktrees outside the repository; a second copy of the model anywhere under the root turns `arch` red | Phase 3 QA finding 11 |
| Next bump of `jdx/mise-action` or the mise pin | Apply the seven-day release-age rule and re-read the action's inputs (`github_token`) | Phase 3 SEC advisories 9 and 10 |
| Phase 5 | The plan store sets a refused file aside with `Files.move(..., REPLACE_EXISTING)` and no `ATOMIC_MOVE`, while the spec section 6 callout calls it "one atomic move": add the flag (keeping the `IOException` path for a directory, which `PlanStoreTest` has) or correct the callout to "one move, a rename in practice" | Phase 4 SEC advisory 6 |
| Phase 5 | Stored and imported files: never show or log `PlanError.message` (it quotes file content, cut to 40 characters since the Phase 4 fix round); if `PlanError.path` is shown, cut it and show control and direction characters visibly; bound what import ever writes, so the only large `active.json.bad` is one made by hand. Hostile inputs for the Phase 5 lanes: a `schemaVersion` string of 200000 characters, and a property named with 100000 characters used twice | Phase 4 SEC advisories 5 and 7 |
| Phase 5 | One Notes section is one lazy item, so a valid plan of 12 sections with 50 bulleted blocks of 30 entries each composes about 1500 texts at once when a section scrolls in; measure it on a device once import can bring such a plan, and make the blocks the lazy items if it takes seconds | Phase 4 SEC advisory 9 |
| Phase 5 | Before import ships, decide with the owner whether `text` fields allow a line feed and a tab, and whether the `characters` rule also refuses direction controls and strings with no visible character (spec section 5, review-gate callout) | Phase 4 CR advisory 5; SEC advisory 4 (b) |
| Phase 10 | With the backup rules: exclude `plan/active.json.bad` and `plan/active-*.json.tmp` (a temporary file a killed import leaves; swept only after a later write) from cloud backup and device transfer | Phase 4 SEC advisory 7; Phase 5 SEC advisory 10 |
| Phase 10 | Measure the first start in a fresh process with the largest valid plans on a non-debuggable (release) build, and decide whether the parse needs work: QA measured 10 to 14.5 seconds to the plan's name on the emulator in a debuggable build (1 to 2 seconds warm), and `NotesLoadTest` now bounds it at 30 seconds | Phase 5 QA finding 5; SEC advisory 8 |
| Phase 10 | Import: on API 35 and later, require `ComponentCaller.checkContentUriPermission(uri, FLAG_GRANT_READ_URI_PERMISSION)` for a shared URI (caller from `getCurrentCaller()` in `onCreate` and `onNewIntent(Intent, ComponentCaller)`; treat `IllegalArgumentException` and `SecurityException` as unusable), so the app reads only what the sender could read; needs a test with a real sender, and the `ClipData` rule of Phase 5 is the stand-in until then | Phase 5 SEC advisory 4; QA finding 10 |
| Phase 10 | At font scale 2.0 on a 320 dp wide screen the navigation labels "Notes" and "Settings" break inside the word (nothing is clipped): `labelMedium` is 15 sp display bold for the week strip, and the navigation bar takes its labels from the same slot. A style of its own for the week strip or a smaller label, with a `YawtaApp` test at that size (Phase 5 QA saw "Setting" / "s" on the 1080 x 1920, 420 dpi emulator too, both themes) | Phase 4 QA finding 6; CR advisory 7; Phase 5 QA finding 13 |
| Phase 9.2 | With the Files app automation: share a plan from the Files app, so the grant path a file manager takes (read access granted to the one file, which also makes its provider visible to the app) is tested; E2E-08 and E2E-09 name the test APK's exported provider with no grant, and Phase 5 checked the grant path by hand only | Phase 5 CR advisory 5 (b); QA finding 11 |
| Phase 6 | Left from the Phase 5 code review, none blocking: an `Invalid` import result can carry no error (make that state unrepresentable or handle it); `PlanStore` reads the wall clock instead of an injected provider (spec section 9: time enters only through injected providers); one test that cannot fail and one view model test whose name does not say what it checks; the labels of `ui -> android` and `ui -> domain` in the architecture model; `active.json.bad` is not overwritten by the next import although spec section 6 says it is; the Restore sample plan question lives outside the import flow's state | Phase 5 CR advisories 4, 7, 8, 9, 10, 11 |
| Phase 6 | The import confirmation's obscured-touch filter sits on the dialog window's decor view because Compose's own view never applies the platform check; any new dialog that confirms a destructive or trust-crossing action does the same and gets a test that sends a covered tap, not one that reads the flag back | Phase 5 fix round |

The Phase 3 rows above are done (Phase 3 gate and fix round). The Phase 4 and Phase 5 rows are done or were re-carried in their gates.

## Waiting on the owner (not blocking any phase)

- Repository security settings that only the settings pages offer: immutable releases, secret scanning and push protection, and turning off the `release` environment's admin bypass (Phase 3 SEC advisories 3 and 8).
- The commits carry the owner's name and a no-reply address derived from a personal account name; with v0.1.0 tagged the history can no longer be rewritten (R-12). Recorded as accepted, since the owner chose that identity on 2026-12-10 (Phase 3 SEC advisory 4).
- The Phase 3 QA lane ran a cleanup that removed `.worktrees/` in the development clone without first confirming it had created it. Git showed no linked worktree; if the owner kept anything there, it is gone (Phase 3 QA finding 12).
- Publishing the signing certificate's SHA-256 somewhere outside the repository, so a downloader has a second source for it (Phase 3 CR advisory 10).

## Discoveries

- 2026-12-09: file managers share `.json` files under several MIME types, so the share filter was widened (spec section 7, STATE AS OF callout; fact X-12).
- 2026-12-09: release tags and a history rewrite exclude each other, so any rewrite must happen before v0.1.0 (spec R-12); Phase 11 is an audit.
- 2026-12-09: the development machine checks out CRLF and the repository had no `.gitattributes`; Phase 1 added it first (spec R-13).
- 2026-12-09: scripts cannot be started directly on Windows; every script needs a mise task (spec R-14). `mise run redact` was added for the redaction check.
- 2026-12-09: several platform facts are INFERRED or TODO, not confirmed; spec section 17 names the phase that must settle each.
- 2026-12-09 (Phase 1 premise): versions confirmed from primary sources (spec section 10 callout, fact X-13).
- 2026-12-09 (Phase 1): Kover 0.9.11 calls APIs that Gradle 9.8 and 9.9 deprecate, and Gradle 9.7.1, the newest release without those deprecations, is inside ten published Gradle security advisories fixed by 9.9.2. Gradle stays at 9.9.3; Kover is applied only in the `cover` step, which tolerates exactly Kover's known deprecation messages (spec section 10).
- 2026-12-09 (Phase 1): detekt 1.23.8 runs as its CLI and passes Kotlin syntax newer than 2.0 silently; in the sample QA tried, its rules still ran inside the new constructs. The phase that first uses such syntax checks that with a planted violation (spec section 10).
- 2026-12-09 (Phase 1): the command-line tools' `sdkmanager` is a wrapper that fetches an unpinned Android CLI; the SDK script installs a pinned CLI by SHA-256 instead (spec section 10).
- 2026-12-09 (Phase 1): androidx libraries add to the merged manifest. androidx.core's signature permission is kept and allowed; androidx.profileinstaller's exported receiver is removed by a build task (spec section 7).
- 2026-12-09 (Phase 1): Android Lint's "newer version available" checks are active whether or not the build names them; naming them as informational is what keeps an upstream release from failing the gate (spec section 10).
- 2026-12-10 (Phase 2 premise): the emulator runner action installs its own unpinned SDK tools and accepts licenses implicitly, so CI runs a Gradle managed device from the gate instead; the system image is `system-images;android-37.0;default;x86_64` (spec section 12.1 callout).
- 2026-12-10 (Phase 2): a device test task is green with zero tests when a runner filter or an empty source set removes them; the `e2e` step reads the result files and fails unless one reports a test and no skip (spec section 10).
- 2026-12-10 (Phase 2): `connectedDebugAndroidTest` removes the app, data included, from the device afterwards, and the Android Gradle plugin limits it to the serials in `ANDROID_SERIAL` (spec section 10).
- 2026-12-10 (Phase 2): an `aosp_atd` image for API 37 does exist; the gate keeps the `default` image because ATD images drop the system UI the later end-to-end cases need (spec section 12.1).
- 2026-12-10 (Phase 2): the managed device's boot snapshot can hold a "System UI isn't responding" dialog on a slow first boot; the device test presses Wait on it as a precondition (spec section 10).

- 2026-12-11 (Phase 3): a workflow runs from the tagged commit, so a `v*` tag on a commit that is not on `main` would run that commit's own `release.yml`, guard included; creating a `v*` tag is therefore limited to the admin role by a ruleset of its own (spec 12.2).
- 2026-12-11 (Phase 3): a `GRADLE_OPTS` or a `gradle.properties` outside the repository can set dependency verification to lenient, which turns a changed checksum into a log line; every Gradle call of the gate and of the signed build passes `--dependency-verification strict` (spec section 10).
- 2026-12-11 (Phase 3): a warm Gradle cache hides parent POMs and BOMs from the metadata generation; the Linux run from an empty cache records them, so its artifact is always taken (`CLAUDE.md` Gotchas).
- 2026-12-11 (Phase 3): Gradle keeps the key alias in the project's execution history and, after a failed signed build, in a daemon log in the Gradle user home; no password was found anywhere (`docs/release.md`).
- 2026-12-14 (Phase 3 ship): repository role id 5 is the admin role (the `tag-creation` ruleset reads `current_user_can_bypass: always` for the owner's login); fact X-10 is CONFIRMED.

- 2026-12-14 (Phase 3 ship): v0.1.0 was published by the release workflow (guard, gate, build, publish all green); the downloaded APK passed its checksum and `mise run release:verify` against the certificate variable. Pull request #5, a throwaway with a failing test, failed `check` and GitHub reported its merge state as BLOCKED; it was closed unmerged. The merge itself was not attempted: the session's permission check refused that command.
- 2026-12-14 (Phase 4 premise): the three font license files were read directly (fact X-11 CONFIRMED); kotlinx.serialization 1.13.0 is the newest stable release, without advisories, built on Kotlin 2.4.10 (spec section 5 callout).

- 2026-12-14 (Phase 4 ship): v0.2.0 was published by the release workflow on its first run; the downloaded APK passed its checksum and `mise run release:verify`. The pull request's `check` needed two re-runs for Maven Central HTTP 429 answers.
- 2026-12-14 (Phase 5 premise): the gate is green on clean `main` at `93f5e54`. What the emulator's Files app declares for a shared `.json` file (fact X-12) is observed by the Phase 5 implementer on the managed device and recorded in the spec, since the end-to-end tests need the same setup.

- 2026-12-15 (Phase 5): a touch filter set on the view inside a Compose dialog does nothing, because `AndroidComposeView` handles touches itself; the filter belongs on the dialog window's decor view (`CLAUDE.md` Gotchas). A provider that never answers is given up on after 30 seconds and its stream closed; four stuck opens make later imports wait until the process ends (spec callout of 2026-12-15).
- 2026-12-15 (Phase 5 ship): v0.3.0 was published by the release workflow on its first run; the downloaded APK passed its checksum and `mise run release:verify`. The Phase 5 merge is `d93bf46`.
- 2026-12-15 (Phase 6 premise): the gate is green on clean `main` at `d93bf46`. Jetpack DataStore 1.3.0 is the newest stable release; one instance per file per process, the replace-file corruption handler, and transactional updates are confirmed from its guide (spec section 6 callout).

## Next action

Run `/goal complete everything in @GOAL.md` to ship Phase 6 (tracking).

## How to resume in a fresh session

1. Read this file, then `GOAL.md`, then `CLAUDE.md`.
2. `git status --porcelain` must be empty and `git log --oneline -5` should match the ledger above. If not, reconcile before starting.
3. Read only the spec sections the current phase names.
4. Start the goal.
