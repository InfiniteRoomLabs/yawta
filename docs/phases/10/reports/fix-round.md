# Phase 10 (hardening) -- fix-round report

Phase 10 fix round: the one commit `6526d9a` (`fix(hardening): apply the review-gate findings`) is pushed to `phase-10/hardening`. The whole gate, both device scripts and CI are green. I did not run QA-2 (Back, then rotation) on a physical phone or by hand on an emulator. The two new device tests for it passed in the gate's `e2e` step.

Saved by the lead from the returned text, since the harness refused the agent its report file. Unchanged except that non-ASCII characters were replaced.


## Starting state
- The tree was on a throwaway branch `qa/10-combined` when I began, so I switched it to `phase-10/hardening` at `5fc8d8a`. That branch is untouched.
- I applied `combined.patch`, then `simplify-1-to-8.patch`, then everything below. No `break-*`, `probe-*`, `timing-probe-*` or rehearsal patch was applied.
- `ProbeTmpTest.kt` was mine and is gone.

## Verification
- **Gate, second machine, `check:remote` at `6526d9a`:** all OK, about 13.4 minutes.
  - Steps: fmt 39 s, lint 132 s, banned 2 s, test 30 s, cover 172 s, build 93 s, e2e 330 s, arch 6 s.
  - Counts: unit 876 ran in 76 result files, 0 failed, 0 skipped. Device tests 20 of 20 passed. Script tests 404 of 404.
  - Coverage: 99.2458% (Debug), 99.2647% (Domain).
- **`mt:backup -- --no-record`:** PASS, 8 steps, on the second machine's emulator, with no `profileInstalled` allowance in the restore check.
  - After it, the local transport's tree held no yawta set (0 matches), and the backup manager was disabled again, as the image starts.
  - A plain `adb install` of the debug APK afterwards left `files/` absent: nothing restored.
- **`mt:reboot -- --no-record`:** PASS, 8 steps, reminder posted 0 seconds after its time.
- **CI on PR #18:** `check` pass (18m13s), `linux` pass (8m20s). No known flake hit.
- **Here:**
  - Script tests 404 of 404 (314 s).
  - `fmt` and `banned` clean, `lint` 0 findings (shellcheck 0 in 58 scripts), apart from the dirty-tree line.
  - The unit classes I touched, run before the commit, are green. The one failure on the way was `AccessibilityAuditTest` (fixed, see QA-5).
- **Cleanup on the second machine:** tunnel stopped by its process id, emulator ended with `adb emu kill`, adb server killed, temp files removed. The last `pgrep` showed only my own ssh and `bash -c` check commands. No clone or mise trust entry was added.

## Findings

| Finding | Result |
|---|---|
| Code-review 1 / security 1 (lock claim) | **FIXED** by `backup-lock.patch`. `BackupRulesTest` asserts neither section sets the attribute. |
| Code-review 2 (Notifications group) | **FIXED** by `notifications-value`. The two tightened tests were red on HEAD per QA. |
| Code-review 3 (focus never expires) | **FIXED** by `focus-restore`. Two Robolectric tests were red on HEAD per QA. |
| Code-review 4 (error line pulls the list) | **FIXED** by `errorline-bring`. |
| Code-review 5 / QA-1 (`imePadding`) | **FIXED** by `imepadding-content`. `NumberInputTest` (device) passes. Sentences corrected in `[0.8.0]`, the user guide, the spec callout and the `CLAUDE.md` gotcha. |
| Code-review 6 (week strip) | **FIXED** by `weekstrip-selected`. |
| Code-review 7(a)-(c) | **FIXED** as QA patched them. The `NavigationLabelsTest` strengthening is in `navlabels-test`. |
| Code-review 7(d) fuller audit, rendered-pixel contrast test | **NOT FIXED**, listed below for filing. |
| Code-review 8-11 | **FIXED** by `docs-accuracy`. I re-read them against the patched tree and found nothing left. |
| Code-review 12 | **FIXED**. `LocalFocusMemory` is now `staticCompositionLocalOf<FocusMemory?> { null }` with `?.` calls, and the first `model.c4` description was already corrected. Gate green. |
| Security 2 | **FIXED** by `docs-accuracy`. About now names the phone-to-phone transfer, and the guide's sentences were corrected. |
| Security 3 (directory at a store path) | **FIXED**, see QA-4. |
| Security 4 | **Nothing added.** The spec section 6 callout now says the `cross-platform-transfer` section is left at the platform default and why: nothing was checked or tried. |
| Security 5 | **FIXED**, see below. |
| Security 6 | **FIXED**, see QA-3. |
| Security 7 (MT-006 factory reset) | **FIXED** by `docs-accuracy`. MT-006 now says never to reset the phone that holds the real data. |
| Security 8 | Done as asked (reading only). The jobs-and-tools table is below. |
| Security 9 | Nothing to change in code. It is the lead's decision on `owner-decision`, and the lock-screen condition is gone. |

- **QA-2 (Back, then rotation).**
  - `FocusMemory` is saved with nothing to give back once the keyboard went while the screen was resumed (`TrackKeyboard` in `FocusMemory.kt`).
  - Robolectric tests insert real window insets in `NumberInputAccessTest`: a keyboard still up at the rotation comes back with the focus, and one put away with Back does not. Breaking the rule, so that putting the keyboard away is never recorded, fails exactly the Back test.
  - Device: two new `NumberInputTest` tests turn the screen on its side and read the keyboard's insets. Both passed in the gate, which also shows the resumed-state check does not drop a keyboard at a real rotation.
- **QA-3 (`mt:backup` clean-up).**
  - It runs `bmgr wipe <transport> <package>` before putting the manager back, once the transport step has started.
  - A manager found enabled is never turned off. The image's start state (disabled and empty) is put back.
  - The fake `adb` gained `bmgr wipe` and `wipe-fails`, and `bmgr enable false` now wipes the set. Five new script tests cover it.
  - Breaking it (`wipe=0`) turned five tests red, and the originals are green.
  - The `CLAUDE.md` gotcha and `TESTING.md` are corrected.
  - The `profileInstalled` allowance is gone from the restore check (code-review 10), and the device run passed without it.
- **QA-4 (directory at a store path).**
  - `StoreResets.clearDirectoryAt` removes the directory and raises the one-time message. `AppContainer` calls it for the progress, settings and timer files only. I did not put it in `stateDataStore`, because the read-retry tests make their I/O error with a directory there.
  - The plan store already set a directory aside with the message (`PlanStoreTest`).
  - `StoreDirectoryTest` has three tests, one per store, each checking the default value, the message, and that a write then works. Removing the call turns all three red.
  - The spec section 6 callout dated 2026-12-18 is updated.
- **QA-5 (the field's name).**
  - The accessibility service sets a node's content description only for a node without children, and a text field merges its children. So the `contentDescription` could never reach the node. The Robolectric `AccessibilityNodeInfo` showed the same thing QA saw.
  - A label also ends up as a child node, so it does not help. The name is now the field's `hintText`.
  - The new test `happy_the_field_s_own_accessibility_node_has_its_name_its_value_and_its_error` reads the node as the service does (`createAccessibilityNodeInfo`) and fails with `contentDescription`.
  - `AccessibilityAuditTest` had counted the old, unreachable description as a name, so I added the hint to its name check.
  - I did not hear TalkBack. The user guide (new section "Large text, screen readers, and the keyboard"), `[0.8.0]`, the spec and the `CLAUDE.md` gotcha say so. No MT document fits an accessibility note.
- **QA-6 (unselected day outline).** `WeekStrip` now draws `muted`. A pixel test on the day button's left edge goes red with `line`. `ContrastTest`'s comment lists it.
- **QA-7.** Documented behaviour, no change.
- **Security 5.** The manifest check now requires `allowBackup="true"` and fails on `backupAgent`, `fullBackupOnly`, `restoreAnyVersion` or `backupInForeground`. A temporary `restoreAnyVersion` in the manifest made `checkManifestPermissions` fail, and the manifest is restored. The spec section 7 callout and `[0.8.0]` say so.
- **Docs and changelog.**
  - `[0.8.0]` was read against the code and the tests: bars behind the keyboard, the keyboard coming back, the field's name as its hint, the week strip's outlines, the clean-up of `mt:backup`, the directory fix, and device tests 18 to 20. `[Unreleased]` is empty and `mise run changelog:section -- 0.8.0` passes.
  - `CLAUDE.md` gained or changed: `imePadding` on the content, a restored focus must expire, a keyboard put away with Back, the field's name, `bmgr enable false` wipes the transport, and the directory handling. It also lost an instruction that no longer works: the `CLAUDE.md` line 158 trick of replacing `settings.json` with a directory is now replaced by an untried `chmod 000`. `AGENTS.md` needed nothing.

## `release.yml` after Phase 10 (by reading)

| Job | Installs from `mise` | Commands it runs | Where the tools come from |
|---|---|---|---|
| guard | `usage` only (`install_args: usage`, `MISE_TASK_RUN_AUTO_INSTALL=false`) | `mise run release:guard` (`git rev-parse`, `merge-base`, `show`, `gh release list --jq`, `tr`, `grep`, `mktemp`), then `mise run changelog:section` (the `awk` section reader) | `mise` is downloaded by the pinned action at 2026.12.6 and checked against its signed checksum list. `usage` comes from `mise.lock` (URL and SHA-256, `--locked`). `git`, `gh`, `bash`, `awk`, `tr`, `grep` and `mktemp` are the runner image's. |
| gate | the whole of `ci.yml` (it installs everything, as before) | `mise run check` | as in CI |
| build | `usage` and `java` | `mise run sdk -- --accept-licenses --no-emulator` (`curl`, `unzip`, `sha256sum`), then `mise run release:build` (`git`, `base64`, `tr`, `./gradlew --no-daemon`, `aapt2`, `apksigner` through `java -jar`, `sha256sum`, `cp`) | `java` is from `mise.lock`. The SDK packages and the `apksigner` jar are pinned by SHA-256 in `scripts/android-sdk.sh`. The Gradle distribution is pinned by `distributionSha256Sum`. Dependencies are verified by `verification-metadata.xml`. `curl`, `unzip`, `sha256sum` and `base64` are the runner's. The script runs no `keytool`. |
| publish | none | `sha256sum --check`, `gh release list`, `gh release create` | `gh`, `sha256sum` and `grep` are the runner's. |

- Whether `MISE_TASK_RUN_AUTO_INSTALL=false` installs nothing beyond `usage` and `java` with mise 2026.12.6 on Linux is untested. QA showed it only with 2026.10.18 on Windows, and the action's `--locked` behaviour was only read. A rehearsal is the lead's decision.

## Decisions I took
- `hintText` for the field's name, instead of relying on the merged `contentDescription`.
- Dropped the `profileInstalled` allowance. This was verified on the second machine.
- Directories are cleared in `AppContainer`, not in `stateDataStore`. This is a small change, so I did not stop at item d's limit.
- The hint-name test reads the `AccessibilityNodeInfo` rather than the merged semantics, because the semantics tree was never wrong.
- The new "Large text, screen readers, and the keyboard" section in the user guide, since no accessibility paragraph existed to extend.

## Not done, for the lead to file
- The code-review 7(d) fuller audit (dialogs, timer bar, error lines, "can the list scroll") and a rendered-pixel contrast test for the other controls (only the day button has a pixel test).
- The process-list exposure of the redaction terms.
- Anything needing an Android 8 to 11 image or a phone: the 9-to-11 rule behaviour, TalkBack's actual speech, and the untried `chmod 000` store-unreadable trick.
- Simplification findings beyond 1 to 8.
- A real backup archive that carries a directory (QA-4 and security 3: the restore path itself is still unshown).
- Cross-platform transfer (security 4).
- A release rehearsal (security 8).

## Anything new
- `AccessibilityAuditTest` was passing the number input on a description no screen reader receives.
- `mt-backup.sh`'s header still names the earlier rule; it is updated.
- `bmgr enable false` wipes the whole transport. It is recorded in the `CLAUDE.md` gotchas. Because the image starts disabled, the script ends up disabled again.

Files are under `app/src/main/kotlin/com/infiniteroomlabs/yawta/ui/plan/` (`FocusMemory.kt`, `TrackedFields.kt`, `WeekStrip.kt`, `PlanScreen.kt`), `app/src/main/kotlin/com/infiniteroomlabs/yawta/data/StoreResets.kt`, `app/src/main/kotlin/com/infiniteroomlabs/yawta/AppContainer.kt`, `app/build.gradle.kts`, `scripts/mt-backup.sh`, `scripts/tests/fakes/adb`, `scripts/tests/cases/mt-backup.sh`, `app/src/androidTest/kotlin/com/infiniteroomlabs/yawta/ui/NumberInputTest.kt`, `app/src/test/kotlin/com/infiniteroomlabs/yawta/data/StoreDirectoryTest.kt`, `CHANGELOG.md`, `CLAUDE.md`, `TESTING.md`, `docs/user-guide.md`, and the spec.
