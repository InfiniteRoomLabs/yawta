# Phase 3 (release-and-enforcement) -- code-review lane

Verdict: **APPROVE** (0 blocking, 11 advisory). Findings 1, 2, 3, and 4 are worth taking before the tag, because a `v*` tag and the changelog section it carries cannot be changed afterwards (spec R-12); 1 and 2 are cheap. Findings 3, 4, and 10 need a decision from the lead or the owner. The rest are small or belong in "Proposed".

Subject: `phase-3/release-and-enforcement` at `57fd538`, `git diff main...phase-3/release-and-enforcement`, 33 files, draft pull request 4. Read-only review: this lane ran no gate, Gradle, emulator, build, test, or script of this phase and changed no repository setting. It ran `git` read commands and these read-only `gh` commands: `gh pr checks`, `gh pr view`, `gh api` GET on the rulesets list and on the head commit's check runs, `gh release list`, `gh workflow list`, and `gh run view --log` (filtered) on two runs. One slip: a `mkdir -p build` on the gitignored `build/` directory, which already existed; nothing was written there. Paths are relative to the repository root.

## What was checked, and how

By reading the code at `57fd538` (not taken from the implementer report):

- Every new script line by line under `set -euo pipefail`: `scripts/lib/release.sh`, `scripts/release-build.sh`, `release-guard.sh`, `release-verify.sh`, `release-version.sh`, `changelog-section.sh`, `rulesets.sh`, `release-environment.sh`, `dependency-metadata.sh`, and the changed parts of `android-sdk.sh` and `check.sh`. Modes: `git ls-files -s scripts/` shows 100755 for every script and 100644 for the sourced `scripts/lib/release.sh`, as `CLAUDE.md` says.
- `.github/workflows/release.yml` against spec 12.3 step by step, `dependency-metadata.yml`, and `ci.yml` as the called workflow.
- `app/build.gradle.kts:37-64` and `:85-114` for every combination of the signing inputs.
- `.github/rulesets/main.json` and `tags.json` against spec 12.2 and the REST shape as this lane remembers it (not re-read from the documentation; this lane has no web access under its rules).
- `gradle/verification-metadata.xml`: the header and configuration block (`:1-11`), a sample of components, and greps for `also-trust`, `<trust`, `<ignored`, and key servers. `mise.lock` whole.
- `docs/release.md`, `MT-001`, `TESTING.md`, `CLAUDE.md`, `README.md`, `AGENTS.md`, `CHANGELOG.md`, the spec callouts in sections 10, 12.2, 12.3, and the model files in `docs/architecture/`.
- The agent-ops `manual-test` skill text (a sibling clone on this machine) for the `.results` rules MT-001 is written against.

Confirmed from GitHub (read-only):

- Head commit `57fd538`: `check` and `linux` (Dependency metadata) both pass; both check runs come from app id 15368 (`github-actions`), which is the `integration_id` in `main.json:38`. The pull request is a draft and its merge state is clean.
- No ruleset exists yet, no release exists, no tag exists (`git tag -l` is empty). So nothing is applied, as the implementer says.
- The CI log of the head commit's `check` run shows `Detected a mise lock file, running mise install --locked`.
- The rehearsal run 48715071940: `Number of signers: 1`, `release: the signing certificate matches the expected SHA-256`, `release-build: removed the keystore directory`, and for the interrupt case `status after the interrupt: 130` followed by the removal line and `no keystore directory left, and no APK written`.
- The removed rehearsal workflow, read from history (`git show 913f222:.github/workflows/release-rehearsal.yml`): the throwaway password is made on the runner from `/dev/urandom` and masked; no keystore, password, or digest literal is in the file, so nothing secret-shaped entered the history with it.
- The added lines of the diff hold no colon-separated digest and exactly one 64-digit hex value outside the metadata file and the lock file: the apksigner pin in `scripts/android-sdk.sh`, a public file digest. No non-ASCII character was added.

Not verified by this lane (needs a run, the network, or the documentation):

- That `cache-mode` is a workflow and job key GitHub documents, and what `read` does to a called workflow. The rehearsal ran green with it; the line the implementer quotes (`cache write denied: token has no writable scope`) is not in the log of run 48715071940 as `gh run view --log` returns it (it may be an annotation, or in the other rehearsal run). QA: confirm where that line is.
- Every local failure case in the implementer's tables (signing combinations, `release:verify`, `changelog:section`, `release:version`, `release:guard`, the fake-`gh` runs). The code agrees with each claimed outcome as far as reading can tell; none was run here.
- The REST behaviour of rulesets and environment policies at apply time, and that `jactionlint`, `usage lint`, and `shellcheck` are clean.
- The real release path: the `release` environment, its secrets, and `gh release create` were by design never exercised. The first real run is v0.1.0 itself.

## The lead's questions

### Scripts: failure paths, quoting, idempotence, both operating systems, the keystore, printed values

- **Can a failure leave the keystore on disk?** Not through any path the script controls. Nothing secret is written before `trap remove_keystore EXIT` is set (`release-build.sh:84`; the keystore is written at `:88`). Every later failure goes through `fail` -> `exit 1` -> the trap: bad base64 (`:88-89`), an empty decode (`:91`), a failed Gradle build (`:110`), no signed APK (`:112`), `aapt2` failing, a version mismatch, a failed signature or certificate check (`:122`), and a failed copy (errexit). `INT` and `TERM` are turned into `exit 130` and `exit 143` (`:85-86`), which run the same trap once the foreground Gradle process has ended. The trap fails loudly (`exit 1`) if the directory is still there after ten tries (`:81-82`), and it does not change a successful exit status otherwise. An existing `--keystore-dir` is refused before the trap exists (`:61`), so the script never deletes a directory it did not make. What it cannot cover is `SIGKILL` or a lost runner; `release.yml:127-129` covers the first on a runner that survives, and a hosted runner is discarded in any case.
- **Can a value be printed?** No path found. Input checks print names only (`:41-46`); `value` is unset afterwards. The base64 text goes through the `printf` builtin, not a process argument (`:88`). Gradle gets the passwords through the environment only, with the base64 copy and the expected digest removed first (`:101`). `release_check_certificate` prints the scheme lines and the certificate digest, which is public, and filters `certificate DN:` lines out of a failed verification (`release.sh:141`). The known exception is the one the implementer recorded: the Android Gradle plugin names the key alias when the password is wrong.
- **Quoting and `set -u`:** every expansion that can hold a space is quoted; optional `usage_*` variables are read with `${var:-}`; arrays that can be empty use the `${a[@]+"${a[@]}"}` form (`check.sh:326`). `grep -c` results that exit 1 on zero are guarded (`rulesets.sh:70`) or sit inside a test.
- **Windows Git Bash and Linux:** carriage returns are stripped where a Windows tool can add them (`gh --jq` output in `rulesets.sh:69` and `release-environment.sh:43`, the releases list in `release-guard.sh:55`, `aapt2` and apksigner output, Gradle's metadata file). Paths are converted with `cygpath` where a Windows program needs them (`release-build.sh:93`, `release.sh:131-137`). `umask 077` replaces `mkdir -m 700`.
- **Idempotence:** `rulesets.sh` updates by id when exactly one ruleset has the name, creates when none has, and stops when two have (`:71-86`); `release-environment.sh` adds `v*` before it deletes anything else and keeps an existing `v*` (`:68-81`), and it sends the wait timer and reviewers back so the PUT does not clear them (`:34-38`). The order is safe: between the PUT and the POST no ref can deploy at all. Two small points are in finding 8.
- **`release_version` and `release_newer`:** the regular expression forbids leading zeros, so the arithmetic never reads an octal number; the comparison uses decimal tests. The guard's loop over existing releases keeps the tag's own `release_version_name` intact, because each existing tag is parsed in a command substitution (`release-guard.sh:58`).
- **`changelog_section`:** correct for the committed file. `### ` headings do not end a section, CRLF is tolerated, a dateless or duplicated heading fails with its own message. Link reference lines at the end of a changelog would become part of the last section's body; the file has none.

### `release.yml` against spec 12.3

| Spec 12.3 | As built | Verdict |
|---|---|---|
| Trigger: tag `v[0-9]+.[0-9]+.[0-9]+` | `release.yml:11-14`, the same filter pattern | matches |
| `guard`: full-history checkout; ancestor of `origin/main`; strict SemVer; greater than every release; minor and patch below 1000; changelog section for exactly this version | `fetch-depth: 0` (`:50`); `release-guard.sh:38-70`. Also hands the notes on as an artifact | matches, and stricter (no leading zeros, version code range, one dated non-empty section) |
| `gate`: calls `ci.yml` on the tagged commit | `:77-83`, `needs: guard`, `contents: read`, no `secrets:` key at all | matches |
| `build`: needs both; `release` environment; keystore to the runner temp directory; version properties; apksigner; certificate against `YAWTA_CERT_SHA256`; file names; `.sha256`; always-run removal | `needs: [guard, gate]` (`:95`), `environment: release` (`:98`), checkout of exactly `needs.guard.outputs.commit` (`:106`), secrets in one step's `env:` only (`:117-123`), `if: always()` removal (`:127-129`) | matches |
| `publish`: `contents: write`; fails if a release exists; `--verify-tag`; APK, checksum, notes | `:142-175`; the only job with write permission; no checkout, so it runs no repository code | matches; no attestation (optional in the spec, recorded) |

Carried rules: the signing job has no cache action, `jdx/mise-action` with `cache: false`, no Gradle setup action, a fresh SDK install, `--no-configuration-cache --no-build-cache --no-daemon`, and is a separate job from the `workflow_call`. Every `uses:` is pinned to a 40-digit commit with a version comment. The tag name and version reach shell lines only through `env:`. `publish` is skipped when `gate` or `build` fails, because it needs `build`. Artifact names of the called gate (`test-reports` and so on) do not collide with `release-notes` and `release-apk`.

One thing the workflow cannot do by itself, already written into the spec 12.2 callout by the implementer: the "commit is on main" check lives in the tagged commit's own workflow file. See finding 10.

### `dependency-metadata.yml`

- **What it is for:** `gradle/verification-metadata.xml` needs entries that only a Linux resolution with an empty cache writes (the `aapt2` Linux jar and some parent POMs). The workflow runs `mise run deps:metadata` on Linux for a pull request that touches the Gradle build, uploads the resulting file, and fails when it differs from the committed one.
- **Can it write anything?** No. `permissions: {}` at the top and `contents: read` on the job, `persist-credentials: false`, no secret, no environment, `pull_request` (never `pull_request_target`). Its only output is an artifact. A pull request from a fork gets the same read-only token `ci.yml` gets.
- **Does it belong?** Yes, as support for the dependency verification deliverable: without it the Linux entries can only be found by a red `check`. It is outside the deliverable list of `GOAL.md` stage 2, so it should be named in `docs/progress.md` at ship. Small points in finding 9.

### `app/build.gradle.kts` signing

"Set" means set and not blank (`:46`). `yawta.signed` is read first; anything but `true` or `false`, the empty string included, stops the build (`:48-53`).

| The four `YAWTA_*` inputs | `yawta.signed` absent or `false` | `yawta.signed=true` |
|---|---|---|
| none set | unsigned release APK (the gate's case) | fails, names all four (`:54-56`) |
| one to three set | fails, names the missing ones (`:57-59`) | fails, names the missing ones (`:54-56`) |
| all four set, the file exists | signed | signed |
| all four set, the path names no file | fails (`:62-64`) | fails (`:62-64`) |

No message prints a value; the keystore path, which is not secret, is the only input echoed. `signingConfigs` creates `release` only when signed, and the build type refers to it under the same condition, so the unsigned case cannot trip over a missing config. The version code range in Kotlin (`:29-32`) is the range in `release.sh:25`. One consequence worth a sentence in `docs/release.md`, for the security lane to weigh: with all four inputs in the environment and no `yawta.signed`, every Gradle call signs, the gate included, and those calls run with the configuration cache and the daemon on. `release:build` is the only path that turns both off.

### Version code mapping

`major * 1000000 + minor * 1000 + patch`, implemented identically in `release.sh:24` and checked again in the APK with `aapt2` (`release-build.sh:116-121`). It is monotonic with SemVer order as long as minor and patch stay below 1000, which the tag pattern enforces. Limits: major up to 2099 with any minor and patch, and exactly `v2100.0.0`; `v0.0.0` is refused (code 0); pre-release and build suffixes are refused by the guard, and the workflow's tag filter does not even start for them. A local or gate build has code 1, below every release, and is signed with another key anyway. No defect.

### Rulesets against spec 12.2, and the phase loop

| Spec 12.2 | File | Verdict |
|---|---|---|
| Pull request required, zero approvals | `main.json:19-29` | matches |
| Required check `check`, branch up to date | `:30-42`, `strict_required_status_checks_policy: true`, bound to app 15368 (confirmed on the head commit) | matches |
| Merge commits only | `allowed_merge_methods: ["merge"]` (`:27`) and the repository settings in `rulesets.sh:93-95` | matches |
| No force push, no deletion, no bypass | `non_fast_forward`, `deletion`, `bypass_actors: []` | matches |
| `v*` tags: no update, no deletion, no force push; creation allowed | `tags.json:12-22` | matches |

The loop in `CLAUDE.md` still works once these are applied: `ci.yml` has no path filter, so `check` reports on every pull request, drafts included; one maintainer needs no approval; the lead's `gh pr merge --merge` makes the merge commit; the tag is created, never moved; the changelog, `docs/progress.md`, and the retarget are committed on the phase branch. Three places where the loop meets the ruleset are worth knowing, none a defect:

- With no bypass actor, `gh pr merge --admin` is refused too. The planned demonstration with a failing pull request should try it once, so the claim "no bypass" is shown and not only "the normal merge is refused".
- A parking commit (`## Blocked on user` in `GOAL.md`) can no longer be pushed to `main`. It has to be made on the phase branch, which is where the lead is in every attended step of the roadmap; the sentence in `CLAUDE.md` ("commit, say so once, stop") does not say so.
- Spec section 17, X-10, can only be marked CONFIRMED after the rulesets are applied, which the ship order puts after the last documentation commit. Either one more commit before `gh pr ready`, or the Phase 4 premise check records it.

### Architecture model

`docs/architecture/model.c4:19-26` adds `releases` (system, `#external`, "Signed APK distribution", technology "GitHub Releases") and `user -> releases` "downloads the APK": exactly the element row and the relationship spec section 9 lists. The landscape view includes it (`include *`), and `generated/index.mmd` and the README splice carry both lines; `yawta.mmd` is rightly unchanged. It is true once v0.1.0 is published, which is this phase's exit. It is complete against the spec: the app has no relationship with `releases` (no network permission), and the pipeline that publishes there is not an element of the model by the spec's own list. Nothing is modelled that the code lacks.

### MT-001 and the `TESTING.md` change

The new sentence is sound about a FAIL: MT-001 tests a release that is already published, and its fix is itself a tag, so "a FAIL refuses the tag" would deadlock; "fixed by a new patch release" is the only reading that works. It is not complete about the unrun state: finding 4. The file itself follows the format (runner `human` with only Bash and manual steps, six live steps and a budget of six, an `Automate when` condition, BLOCKED and FAIL classified, no personal datum recorded); one command sequence in it does not work as written: finding 1.

### Docs against code

`docs/release.md`, `CLAUDE.md` (Shipping, Key locations, Commands, six new gotchas), `README.md`, `AGENTS.md`, and the spec callouts describe the scripts and the workflow as they are in the diff; the key section of `docs/release.md` matches the spec 12.5 callout and names no vault item and no value. Differences found: findings 1, 3, and 7.

## Findings

### 1. ADVISORY -- the runbook and MT-001 change directory and then use a path from the repository root

`docs/release.md:80-81` and `app/src/test/manual/MT-001-update-keeps-data.md:19` and `:24`. Step 2 is `cd build/check && sha256sum --check --strict ...` (MT-001: `cd build/mt-001 && ...`); step 3 is `mise run release:verify -- build/check/yawta-X.Y.Z.apk ...`. A person who types both in one shell is in `build/check` for step 3. `release-verify.sh:15-23` resolves a relative path against `MISE_ORIGINAL_CWD`, so it looks for `build/check/build/check/yawta-X.Y.Z.apk` and ends with `release: no APK at ...`. In MT-001 that outcome is in no Expect list (not FAIL, not BLOCKED), and the format ends the run at the first failed Expect. The implementer's own ship-time list uses a subshell for the same step, which is the fix: `(cd build/check && sha256sum --check --strict yawta-X.Y.Z.apk.sha256)` in both files (the check file names the APK without a directory, so `sha256sum` has to run inside that directory). The MT-001 preamble also says "Bash steps run from the repository root", which the unbracketed `cd` breaks.

QA can run this cheaply: any APK will do (the gate's unsigned one), since the path error comes before the signature check.

### 2. ADVISORY -- the release commit is already made, so every later changelog line must go under `[0.1.0]`, and nothing checks that

`CHANGELOG.md:7-9`, `scripts/release-guard.sh:64-70`. `f67e001` renamed `[Unreleased]` to `[0.1.0] - 2026-12-11` before the review gate. The fix commit and the ship commit will add changelog lines; the habit of Phases 1 and 2 (and of the changelog guard's wording) is to write them under `[Unreleased]`. Lines written there are left out of the v0.1.0 release notes, stay under `[Unreleased]` in the tagged commit, and show up again in the notes of v0.2.0. The guard only asks that `[0.1.0]` exists and is not empty, so it passes.

Proposed: (a) say so in the fix round's work order; (b) at ship, `mise run changelog:section -- Unreleased` must fail with "is empty" before the tag is made; (c) optionally make that a fifth guard condition (the tagged commit's `[Unreleased]` holds no entry), which costs a few lines in `release-guard.sh` and turns a silent omission into a refused tag. The date in the heading also has to be the day the tag is pushed if that slips past 2026-12-11; nothing checks it and it is cosmetic.

QA can run (b) cheaply. (c) is a code change for the fix round; QA can run its plant (one line under `[Unreleased]`, a local tag, `mise run release:guard -- <tag> --releases <empty file> --main HEAD`).

### 3. ADVISORY (a decision before the tag) -- the `[0.1.0]` section reads as a development log, with lines that are no longer true

`CHANGELOG.md:11-65` becomes the public release notes of the first release, unchanged, and the section in the tagged commit can never be edited. As notes for a release whose app shows its name, it has three kinds of problems:

- Lines that later lines in the same section contradict: `:13` ("Draft ... nothing locked") against `:62` ("Design spec locked"); `:17` ("Phase 1 live, approved 12-phase roadmap"); `:65` ("The toolchain and gate-step placeholders stay until Phase 1 makes them true"); `:23` ("the release APK is unsigned without them") against `:48`; `:28` lists seven gate steps, `:30` adds the eighth.
- A `### Changed` list in a first release: nothing was released before, so "changed" compares with states no user ever had (`:54` "fails on a dirty tree instead of printing a banner and passing", `:59` the history rewrite, `:63` the repository move).
- Shape: a blank line splits the first list (`:16`); the Phase 3 entries are at the end of `Added` but at the start of `Changed`.

It is also a convention drift from Phases 1 and 2: there is no entry for this phase's documentation and spec callouts (`CLAUDE.md`, `README.md`, `AGENTS.md`, `TESTING.md`, spec sections 10, 12.2, 12.3), which the two earlier phases each recorded with one line.

The implementer flagged the length (discrepancy 13) and spec 12.4 does imply "everything since the start". Options for the lead: accept as is; or, cheaply, put two or three plain sentences above `### Added` saying what v0.1.0 is for a person who installs it (the first signed build, it shows the app name, it fixes the signing identity every later release must match) and correct the four stale lines; or condense the section. `changelog_section` prints text above the first `###` heading, so the lead-in needs no script change.

QA can print the notes cheaply (`mise run changelog:section -- 0.1.0`) and read them as a release page.

### 4. ADVISORY (the lead's call the implementer asked for) -- `TESTING.md` does not say what an unrun MT-001 means at each release before Phase 10

`TESTING.md:38`, `MT-001-update-keeps-data.md:9`. The format MT-001 is written in says an empty `.results` file is an unrun test and the release gate treats it as a stop, and that the gate reads the last line. `TESTING.md` keeps the general rule ("They run at release (release-prep Step 4a) and a FAIL refuses the tag") and then says MT-001 is first runnable after v0.2.0 and that its file is empty until then. Left open:

- Who runs it and when. It needs the owner's phone, and the roadmap parks for manual tests only in Phase 10 (spec 13.1). Phases 4 to 9 each ship a release unattended; at each of them the file is either empty or holds a line about an older version.
- Whether that state stops a tag. Read literally with the format, it stops v0.2.0 and every release after it until the owner has run the test; read with the new sentence, it stops nothing, ever, which makes "active" mean nothing.

Proposed wording, to settle it in one place: MT-001 is run by the owner on the phone, at will after any release and at the latest in Phase 10; before Phase 10 an empty or older `.results` line does not stop a tag; a last line with `result=FAIL` is fixed by the next patch release and must be followed by a PASS line for that patch before any further minor release. If the lead prefers that nothing but Phase 10 looks at it, say exactly that. Either way the sentence "a FAIL refuses the tag" should say "for every manual test that can run before publication".

Not something QA can run.

### 5. ADVISORY (for "Proposed") -- the release path's shell logic has no automated test, and its linters are not in the gate

`scripts/lib/release.sh` holds pure functions (tag to version, version order, the changelog parser, digest normalisation) that were each tried by hand once, on samples that are not committed. The gate never runs them, so a later edit that breaks one is found when a tag is pushed, and the price of that is a burned version number (the tag stays, spec R-12). `TESTING.md` puts such logic at the base of the pyramid. Likewise `jactionlint`, `usage lint`, and `shellcheck` were run by hand; `CLAUDE.md` gives the command but no gate step runs it, and CI would not notice a workflow that no longer parses until the tag.

Proposed as a row under "Proposed (needs user approval)", not for this phase: a small table-driven self-test of `release.sh` on committed sample changelogs, and a gate step for the three linters. For now QA can cheaply re-run the implementer's linter command and a handful of the listed cases (`release:version` on `v0.1.0`, `v01.2.3`, `v2100.0.1`; `changelog:section` on `0.1.0` and `Unreleased`), which also checks the report's claims.

### 6. ADVISORY -- the connected-device path of `e2e` was not shown to pass under dependency verification

`scripts/dependency-metadata.sh:39-41`, `scripts/check.sh:337`. The metadata was written from the gate's tasks and, with `--with-device`, from `:app:api37DebugAndroidTest` only. `e2e` runs `:app:connectedDebugAndroidTest` instead whenever `adb` lists an emulator without the app or `E2E_DEVICE_SERIAL` names a device. Verification is strict, so if that task resolves any artifact the managed-device task does not, the step fails there with "Dependency verification failed" on the first developer who has an emulator open. The report's only `e2e` case with a named serial stops before Gradle. The risk is low (the metadata holds the test platform's `gradle-work-action` entries, and the managed-device run added nothing), but it is a path of the gate that nobody ran after verification was switched on.

QA can run it at the cost of one emulator start: start the managed device's image by hand, or any emulator without the app, then `mise run check -- e2e`. If it resolves more, add `:app:connectedDebugAndroidTest` to the `--with-device` branch.

### 7. ADVISORY -- small gaps in `docs/release.md`

- `:69-73` and `:96`. When `mise run release:guard` fails on the local, unpushed tag, the tag has to be removed (`git tag -d vX.Y.Z`) before anything else; the page's last line, "Never move or delete a `v*` tag", reads as forbidding that. One clause fixes it: the rule is about a pushed tag.
- `:93`. Re-running `publish` works only while the `release-apk` and `release-notes` artifacts exist (`retention-days: 7` in `release.yml:73` and `:137`). After that the only way is a new patch version; the page should say "within seven days".
- `:57-59` (see the signing table above): say that the four inputs are only ever given to `release:build`, never exported into a shell that then runs the gate or `mise run gradle`.
- `:83`. A reader without access to the repository cannot read the variable, so cannot check the certificate at all; the `.sha256` file from the same page proves an intact download, not who signed it. The implementer's proposal to publish the certificate SHA-256 in the README is the fix and is the owner's decision (finding 10).

No run needed.

### 8. ADVISORY -- two soft spots in the apply scripts

- `scripts/rulesets.sh:43`. The comparison maps arrays by position. If the API returns the rules of a ruleset in another order than the file, `--dry-run` prints "differs from the file as shown" for `rules` although nothing differs. Ship step 5 uses exactly that output as the idempotence check. It cannot cause a wrong write (the PUT at `:77` always sends the file), but the lead should read a "differs" whose two lines hold the same rules in another order as a pass, or the script should sort rules by `type` before comparing.
- `scripts/release-environment.sh:42`. `policies()` tests a `gh api` call inside `[ ... ]` in an `if`, where a failed call is not an error: it reads as "custom policies are off", the function returns nothing, and the caller goes on to add the `v*` policy. The surrounding calls would most likely fail too, so the window is small; assigning the result to a variable first makes a failed read stop the script.

QA can run the first cheaply with the implementer's fake `gh` (swap two rules in the canned response).

### 9. ADVISORY -- `dependency-metadata.yml` details

`.github/workflows/dependency-metadata.yml:10-16`. The path filter leaves out `scripts/dependency-metadata.sh`, `scripts/check.sh` (a new Gradle task in the gate changes what is resolved), and the workflow file itself, so a change to any of them is not rehearsed. The workflow's red is redundant with `check`, which already fails on a missing Linux entry; what only it provides is the artifact. A transient download error turns it red on an unrelated push (run 48715956743); it is not a required check, so that blocks nothing, but the lead will see red runs that mean nothing. `CLAUDE.md` already says the reviewed diff must hold additions only and that a changed checksum is a stop; the file holds no `also-trust` entry today, which is the thing to look for in such a diff.

No run needed.

### 10. ADVISORY (owner's decisions, for the security lane to rank) -- what the tag rules and the environment policy do not stop

Spec 12.2 says creation of `v*` tags stays allowed, and `tags.json` follows it. As the implementer's callout says, the consequence is that the guard is self-attested: a `v*` tag on a commit that is not on `main` runs that commit's `release.yml`, which need not contain the guard, and the environment's `v*` policy admits it. With one person holding write access this is the same trust as today; it stops being so the day a second collaborator or a write-scoped token exists, and the key is shared by every app of the organization (spec 12.5). The three proposals in the implementer's report (a `creation` rule with an admin bypass, turning off the administrator bypass on the environment, publishing the certificate digest) are each small and this lane agrees with all three; none is required by the spec, so none blocks.

Not something QA can run without changing repository settings.

### 11. ADVISORY -- leftovers

- The Actions list of the repository still shows "Release rehearsal" as an active workflow. Its file is gone from the branch, so it cannot start from the head; it stays listed because it has runs. Disabling it is a repository setting, so the lead's or owner's call.
- Spec 13.1 row 3 and 13.2 still say Phase 3 parks for the signing key; the 12.5 callout overrides both, so this is only a reader's trap.
- `scripts/release-build.sh:62-65`: the keystore directory is made before the trap is set; if the `cd` at `:65` failed, an empty directory would stay. Nothing secret is in it. Moving the `trap` above the `mkdir` (with the variable set first) closes it; not worth a commit on its own.

## Summary for triage

| # | Tag | Subject | Before the tag? | QA can run cheaply |
|---|---|---|---|---|
| 1 | ADVISORY | `cd` then a root-relative path in `docs/release.md` and MT-001 | yes | yes |
| 2 | ADVISORY | changelog lines after the release commit; `[Unreleased]` unchecked | yes | yes |
| 3 | ADVISORY | `[0.1.0]` as release notes | decide | prints only |
| 4 | ADVISORY | what an unrun MT-001 means before Phase 10 | decide | no |
| 5 | ADVISORY | no automated test or lint step for the release path | Proposed row | spot checks |
| 6 | ADVISORY | connected-device `e2e` under dependency verification | optional | one emulator start |
| 7 | ADVISORY | `docs/release.md` gaps | yes, small | no |
| 8 | ADVISORY | array order in the dry-run comparison; a swallowed read | optional | first one |
| 9 | ADVISORY | Dependency metadata path filter and noise | optional | no |
| 10 | ADVISORY | tag creation, administrator bypass, public digest | owner | no |
| 11 | ADVISORY | leftovers | no | no |
