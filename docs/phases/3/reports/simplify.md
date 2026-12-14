# Phase 3 (release-and-enforcement) -- simplification lane report

Branch `phase-3/release-and-enforcement` at `57fd538`, diff `main...phase-3/release-and-enforcement` (33 files), draft pull request 4. Propose only: no tracked file was changed, nothing was committed, and no Gradle, mise, script, test, or build command was run. Evidence is from reading the files and `git diff`. `gradle/verification-metadata.xml` and `mise.lock` are generated and their content was not reviewed. Claims I could not check without running something are marked "not verified".

## Verdict

Eight scripts and one sourced library is about the right number. Three library functions have two or three callers each (`release_version`: guard, build, version; `changelog_section`: guard, changelog-section; `release_check_certificate`: build, verify), and a sourced library is the only way to share them here, because a `#USAGE` script cannot be started from another script on Windows. No workflow step re-implements a script: `release.yml` holds 12 lines of shell in total, and the two places where a step repeats a script (the always-run keystore removal, the "release exists" check) are each asked for by the spec and cover a case the script cannot. What I found to cut: one library function with one caller that an integer comparison replaces (item 1), one stale gotcha that this phase made wrong (item 2), one script and task that nothing calls (item 3), and four small tidy-ups (items 4 to 7). Everything else I considered is under DO-NOT-APPLY with the reason, including the second workflow (item 8), which I expected to cut and now think should stay.

## APPLY-RECOMMENDED

1. **`scripts/lib/release.sh:33-45` and `scripts/release-guard.sh:58-60` -- delete `release_newer`; compare version codes.** `release_newer` has one caller. Both of its arguments have already passed `release_version`, so both have a version code, and the code (`major * 1000000 + minor * 1000 + patch`, minor and patch below 1000) orders exactly as the version does: that is what K-12 chose the formula for.

   Before (`scripts/release-guard.sh:58-60`):
   ```bash
   existing_name=$(release_version "$existing" 2>/dev/null && echo "$release_version_name") ||
     fail "the existing release $existing is not tagged v<major>.<minor>.<patch>, so it cannot be ordered against $tag"
   release_newer "$release_version_name" "$existing_name" || fail "$tag is not greater than the existing release $existing"
   ```
   After:
   ```bash
   existing_code=$(release_version "$existing" 2>/dev/null && echo "$release_version_code") ||
     fail "the existing release $existing is not tagged v<major>.<minor>.<patch>, so it cannot be ordered against $tag"
   [ "$release_version_code" -gt "$existing_code" ] || fail "$tag is not greater than the existing release $existing"
   ```
   and delete lines 33 to 46 of `scripts/lib/release.sh` (the comment, the function, and the blank line after it). Net: 13 lines fewer, one function fewer, no array parsing. Behavior-preserving because the pass and fail sets are the same and both messages are unchanged; the command substitution still runs in a subshell, so the outer `release_version_name` and `release_version_code` are untouched. Risk: **low**. QA can run it cheaply (no network, no Gradle): on a local tag, `mise run release:guard -- <tag> --releases <file>` with a file holding a lower version (pass), the same version (fail), a higher one (fail), `v0.0.9` and `v0.0.10` against `v0.1.0` (pass; the pair a string comparison would get wrong), and `nightly` (fail with the "cannot be ordered" message).

2. **`CLAUDE.md:124` -- the Build Tools gotcha says "the two"; this phase made it four.** Not a cut but a correction that belongs with this lane's reading of the duplication: the version is now written in `app/build.gradle.kts:73`, `scripts/android-sdk.sh:66`, `scripts/android-sdk.sh:80` (with the jar's SHA-256 at `:81`), and `scripts/lib/release.sh:8`. No gate step reads `scripts/lib/release.sh`, so a bump that misses line 8 passes the gate and CI and fails only in the release `build` job, after the tag is pushed (`release: no apksigner at ...`), which costs a version number (R-12).

   Before:
   ```
   - The Android Gradle plugin defaults to Build Tools 36.0.0, which `mise run sdk` does not install; `buildToolsVersion` in `app/build.gradle.kts` names the installed 37.0.0. Bump the two together.
   ```
   After:
   ```
   - The Android Gradle plugin defaults to Build Tools 36.0.0, which `mise run sdk` does not install; `buildToolsVersion` in `app/build.gradle.kts` names the installed 37.0.0. The version is written in four places; bump them together: `buildToolsVersion`, the package and `apksigner_jar` (with a new `apksigner_sha256`) in `scripts/android-sdk.sh`, and `release_build_tools_version` in `scripts/lib/release.sh`. The gate does not read the last one: a miss there fails only the release build, after the tag is pushed.
   ```
   Risk: **none** (documentation). QA: nothing to run. Whether the gate should check the four agree is a question for the code-review lane, not a simplification.

## OPTIONAL

3. **`scripts/release-version.sh`, `mise.toml:58-60`, `CHANGELOG.md:35` -- remove the `release:version` task.** Nothing in the tree calls it: `release.yml` takes `version_name` from the guard's output, `release-build.sh` calls `release_version` from the library itself, and neither `docs/release.md` nor the `CLAUDE.md` Commands block names it. It is not a GOAL deliverable. The guard prints the same two lines. Change: delete the script, delete the task block, and cut the clause "`release:version` turns a tag into the version name and code (`major * 1000000 + minor * 1000 + patch`); " from the changelog entry. That leaves seven scripts.

   Why only OPTIONAL: it is the one way to ask "what does tag X give" for a tag that does not exist here, and the implementer's version cases (`v2100.0.0`, `v9999.999.999`, `v01.2.3`) were shown through it; the guard needs a real tag before it reaches the same code. There are no committed tests for the shell scripts, so the small entry points are the test seams. If the lead values that, keep it and add it to nothing; if not, cut it before `v0.1.0`, since the task has never been on `main`. Risk: **none** for the release path. QA: `mise run check -- arch` is not affected; `mise tasks` no longer lists it; `mise run release:guard` on a local tag still prints `version_name=` and `version_code=`.

4. **`scripts/android-sdk.sh:66` and `:80` -- one variable for the Build Tools version inside the script.**

   Before:
   ```bash
   build_packages=(
     "platforms/android-37.2@2"
     "build-tools/37.0.0@37.0.0"
   ...
   apksigner_jar="build-tools/37.0.0/lib/apksigner.jar"
   ```
   After:
   ```bash
   build_tools_version=37.0.0
   build_packages=(
     "platforms/android-37.2@2"
     "build-tools/$build_tools_version@$build_tools_version"
   ...
   apksigner_jar="build-tools/$build_tools_version/lib/apksigner.jar"
   ```
   Takes item 2's four places to three. Behavior-preserving: the same strings. Risk: **none**. QA: `mise run sdk` on the installed SDK (a no-op that ends "apksigner checked by SHA-256", seconds). Note that changing this file changes the CI SDK cache key, so the next CI run downloads the SDK once.

5. **`CLAUDE.md:85` -- delete the `release:build` line from "Commands you'll want".**
   ```
   fnox exec -- mise run release:build -- v0.1.0         # signed release APK into build/release/ (owner only; docs/release.md)
   ```
   The file is loaded into every agent session, the heading says "you'll want", and the command is one an agent must never run with the real key (`AGENTS.md:21`); `docs/release.md:59` says local signed builds are not set up. The `mise.toml:67` description and `docs/release.md` still carry it for the owner. The GOAL deliverable for the Commands block is met by the other seven new lines. Risk: **none**. QA: nothing to run.

6. **`CLAUDE.md:109` -- delete the Windows keystore-removal gotcha.**
   ```
   - On Windows a failed signed build can leave the keystore file open for a moment, and `rm` fails with "Device or resource busy"; `scripts/release-build.sh` retries the removal for up to ten seconds and fails loudly if the directory is still there.
   ```
   Applying the test Phase 1 set ("would a future agent see a symptom or take a wrong action without this line"): no. The script handles the case itself, prints what to do if it cannot, the comment at `scripts/release-build.sh:69-70` says why, and implementer discrepancy 10 and the fix commit `47719bb` record it. The neighbouring new gotchas (executable bit, `cache-mode` and jactionlint, `gate / check`, the alias in the Gradle error) all pass the test and stay. Risk: **none**. QA: nothing to run. The lead may prefer to keep it under "Gotchas gains every trap hit".

7. **`.github/workflows/release.yml:124` -- `--out build/release` is the script's default.** Dropping the flag saves nothing measurable and I list it only because the lane was asked about options that repeat a default. I would leave it: the upload step ten lines below names `build/release/`, and having both in one file is worth the six words. Risk: **none**. QA: cannot be run before a release.

## DO-NOT-APPLY (considered and rejected)

8. **Drop `dependency-metadata.yml`, or make it `workflow_dispatch` only**, because the required `check` run already fails on Linux with "Dependency verification failed" when an entry is missing (the implementer saw exactly that on `8e79a95` and `0fbca3f`). Rejected for two reasons. First, the workflow's product is the artifact, not the red mark: it is the only way a Windows machine gets the Linux-written file. Second, and the stronger one: `check` runs with a restored Gradle cache, the release `build` job runs with an empty one, and the implementer found that an empty-cache run records parent POMs and BOMs a warm-cache run does not (why was not established; whether a warm-cache `check` would pass with those entries missing is not verified). This workflow is the only empty-cache Linux resolution that happens before a tag is pushed. Without it, a dependency bump could be green everywhere and fail in the signing job, which costs a version number. The price is about 5 minutes per push to a pull request that touches the Gradle build; that is the right trade. Folding it into `ci.yml` as a second job is worse: `release.yml` calls `ci.yml`, so it would also run in every release, and a job cannot carry a path filter.

9. **A composite action for the three setup steps** (checkout, `jdx/mise-action`, `mise run sdk`) that `ci.yml`, both jobs of `release.yml`, and `dependency-metadata.yml` repeat, with the mise version `2026.12.6` written four times (`ci.yml:38`, `release.yml:54`, `release.yml:110`, `dependency-metadata.yml:43`). The inputs differ where it matters (`cache: true` in CI, `false` elsewhere; `fetch-depth` and `ref`; `--no-emulator`), so the action would take four parameters to save nine lines, and the signing job would run one more file before the secret is in scope. Keep the copies; a mise bump is a four-line search and replace.

10. **Remove the always-run "Remove the keystore" step** (`release.yml:127-129`) because the script's EXIT trap does it. The spec asks for the step by name (12.3 item 3, GOAL), and discrepancy 9 shows the case the trap does not cover in time: `mise run` returns on a signal before the trap has run.

11. **Remove the "release exists" check in `publish`** (`release.yml:169-173`) because the guard already refuses a version that is not greater than every release, and `gh release create` fails on an existing release anyway (the latter not verified). The guard does not run again on `gh run rerun --failed`, which is the case `docs/release.md:93` describes, and the step's message points at the runbook. Spec 12.3 item 4 asks for it. Observable failure output: not a simplification.

12. **Remove the job-level `cache-mode: none` on `build`** (`release.yml:101`), which repeats the workflow-level key at line 21. One line that keeps the signing job cache-free if someone later changes the workflow default for the other jobs. Anything that could widen what reaches the signing job is out of bounds for this lane.

13. **Have the guard script write the release notes** (a `--notes <file>` flag) and drop the "Take the release notes" step (`release.yml:64-67`). It trades one two-line step for a flag and a branch in the script, and the guard's stdout contract (three `key=value` lines for `$GITHUB_OUTPUT`) is cleaner without a second output channel.

14. **Remove the guard's `--main` and `--releases` flags** (`scripts/release-guard.sh:19-20`, `:30`, `:48-52`), which no committed caller passes. They are how checks 2 and 3 are exercised without real releases or a real `origin/main` (the implementer's scratch clone, the rehearsal, item 1's QA recipe). Six lines; keep.

15. **Remove `--with-device` from `scripts/dependency-metadata.sh`** (`:19`, `:39-41`), which nothing calls and whose own help says it resolved nothing more. It is the only way to re-check that claim when a phase adds an `androidTestImplementation` dependency; without it the first sign would be a red `e2e` in CI. Four lines; keep, and the first phase that adds an instrumented-test dependency should run it once.

16. **Remove `--repo` from `scripts/rulesets.sh` and `scripts/release-environment.sh`** (and with it the `owner/name` check, which exists only because of the flag). Nobody passes it, but it is three lines per script, it is what a fork or a scratch repository would use to try the scripts without touching the real one, and removing it changes the command line.

17. **Merge `scripts/rulesets.sh` and `scripts/release-environment.sh`** into one "apply repository policy" script. They share a `fail`, a `--dry-run`, and a `--repo`, about eight lines. They are applied at different points (the environment policy before any secret-reading workflow reaches `main`; the rulesets once `check` is green), talk to different APIs, and each is under 100 lines. One script with two modes would be longer than the two.

18. **Fold `release-verify.sh` into `release-build.sh`** (a `--verify-only` mode) or drop it as a thin wrapper. It is the documented check for a downloaded APK (`docs/release.md:81`, MT-001 step 3) and needs none of the build's inputs. Likewise `changelog-section.sh` is a one-call wrapper, and a named GOAL deliverable.

19. **Make `release-verify.sh` resolve a relative APK path against the repository root** like every other path option in these scripts (`--file`, `--releases`, `--out` all say "relative to the repository root"), deleting `scripts/release-verify.sh:13-23`. It would remove ten lines and an inconsistency, but it changes what the command does when started from a subdirectory. Behavior change: refused. If the lead wants the scripts consistent, that is a decision, not a cleanup.

20. **A shared helper for the SDK directory** (`scripts/lib/release.sh:131` and `scripts/release-build.sh:115` are the same line; `scripts/check.sh:192-194` has it as `sdk_dir`). A `release_sdk_dir` function removes one line and adds five. Worth doing if a third release script needs the SDK. The four copies of `fail()` (five lines each, each with its own prefix) and of the `repo_root` preamble are the same kind of thing: the exemplar scripts from Phases 1 and 2 repeat them too.

21. **Replace the `when` that parses `yawta.signed`** (`app/build.gradle.kts`, `signedBuildDemanded`) with `toBooleanStrict()`. Four lines fewer, but the error for `-Pyawta.signed=yes` would no longer name the property. Observable message, and one the implementer's failure table shows.

22. **Merge the two `require` calls on the signing inputs** in `app/build.gradle.kts` (demanded-and-missing; some-but-not-all). They fail on different conditions with different messages, and each is a GOAL acceptance case.

23. **Drop the input check in `release-build.sh:39-46`** because Gradle makes the same check under `-Pyawta.signed=true`. The script checks five inputs, two of which Gradle never sees (`YAWTA_KEYSTORE_B64`, `YAWTA_CERT_SHA256`), and it refuses before a keystore is written to disk. Both stay.

24. **Say "a `v*` tag is never moved or deleted" once and link to it** (`CLAUDE.md:32`, `AGENTS.md:21`, `docs/release.md:20` and `:96`, `release.yml:140-141`, spec 12.3 and R-12). It is the one rule in this phase whose breach cannot be undone, the files have different readers, and each copy is one clause.

25. **Shorten the dependency-verification gotcha** (`CLAUDE.md:94`, about 230 words) by pointing at the header of `scripts/dependency-metadata.sh`, which says much of the same. The GOAL deliverable puts the procedure in `CLAUDE.md`, the three numbered steps are the part an agent needs at the moment the gate goes red, and the workflow's failure message sends the reader there. The script header, the workflow header, and the spec section 10 callout each keep to their own subject (what the task does; what the workflow does; what is trusted).

26. **Trim `docs/release.md`** where it repeats the spec (the four jobs, the tag rules, the 12.5 callout). It is the runbook the GOAL asks for, written for a reader who will not open the spec, and at 96 lines it has no section I would cut. `README.md:17` and `TESTING.md:38` add a paragraph each and point at it.

27. **Limit the `guard` job to the tools it uses** (`install_args` on `jdx/mise-action`, so it does not install the JDK, node, and pnpm to run two bash scripts). Whether `mise run` would then install the missing tools by itself is not verified, and the saving is seconds once per release.

28. **Name the four merge settings once in `scripts/rulesets.sh`** (`:89`, `:91`, `:94` each list them). Building the `-F` arguments and the "want" line from one list needs a loop and string assembly for four fixed names; the three lines sit within six lines of each other.

## Left alone because it is already minimal

- `.github/workflows/release.yml`: four jobs, each with the least permissions; the only inline shell is the notes redirect, the keystore `rm`, the checksum check, and the publish step. Every comment says why (which job sees a secret, why full history, why no checkout in `publish`).
- `scripts/release-build.sh`: five numbered stages that match its header and the spec; the two keystore-directory branches each have a caller (the workflow's fixed path for the always-run step, `mktemp` for a local build); the retry loop is the Windows fix with its reason beside it.
- `scripts/lib/release.sh`: after item 1, four functions, each with more than one caller or (for `release_normalise_digest`) two uses inside one function and a name that documents the two digest forms. The `awk` program in `changelog_section` is long because each of its four failure messages is a shown acceptance case.
- `scripts/check.sh`: the `E2E_DEVICE_SERIAL` change is 17 lines, reuses the existing loop's `serials`, and adds no helper.
- `scripts/android-sdk.sh`: one function and two call sites for the apksigner check; splitting `sdk_packages` in two arrays is what `--no-emulator` needs and nothing more.
- `.github/rulesets/*.json`, `docs/architecture/model.c4`, `app/src/test/manual/MT-001-update-keeps-data.md`, `mise.toml`, `AGENTS.md`, `README.md`, `TESTING.md`: each change is the minimum its deliverable asks for.
- Comments across the scope carry a reason, a spec id, or what was observed. I found none that only restates the code.

## Outside this lane (for the lead and the other lanes)

- Item 2's underlying problem: nothing in the gate ties `release_build_tools_version` (`scripts/lib/release.sh:8`) to the installed Build Tools, so the first place a mismatch shows is the signing job. A one-line check in `scripts/android-sdk.sh` or the `build` gate step would move it before the tag; that is new behavior, so it is a code-review or lead decision.
- `Dependency metadata` is not a required check (the ruleset requires only `check`), and item 8 argues it is the only empty-cache resolution before a release. A red run of it can therefore be merged past, and its last run on `f67e001` was red for an unrelated reason (HTTP 429). The lead may want "look at that run before tagging" in `docs/release.md`, "Cutting a release".
- `release:guard` prints `version_code=`, which no job output maps (`release.yml:43-45` maps `version_name` and `commit` only). Harmless; listed so nobody looks for a consumer.
- `scripts/release-environment.sh:69` writes the policy name into its pattern by hand (`v\\*`) although `policy_name` holds it, because the name is a glob and the pattern is a regular expression. Correct as written; a change to `policy_name` alone would not change the "keep" test.
