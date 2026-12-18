# Phase 9.2 (emulator-manual-tests) -- implementer report

Phase 9.2 is done: all eight deliverables are in and pushed on `phase-9.2/emulator-manual-tests`, with the tree clean at `abb956d`. CI's `check` passed on that commit. One full `mise run check:remote` also passed on the second machine for that commit, with 17 device tests and 327 script tests.

Saved by the lead from the returned text, since the harness refused the agent its report file. Unchanged except that non-ASCII characters were replaced.


## Deliverables

**A. MT-005 as a device test.** `PlanPickerTest` is E2E-11 and E2E-12.
- It makes its plan files in Downloads through MediaStore, and removes them afterwards. A file pushed with `adb push` is listed in Downloads but not in the picker's Recent screen, which only shows what MediaStore indexes.
- It clicks only the file it made, found by its name (the framework's `android:id/title`), and cancels with the Back gesture.
- Cancel, decline, confirm, the plan shown as imported, restore, and the refused file are all covered.

**B. Files app share.** `FilesShareTest` (E2E-13) works, so E2E-08 and E2E-09 stay as they are.
- It starts `VIEW_DOWNLOADS`, long-presses the file by name, and presses the toolbar's Share by resource id. Nothing finds the "Delete forever" button.
- On this image the app is the only share target, so no sharesheet appears and the app starts at once. The grant on the Downloads document is a real one, not the test APK's provider.

**C. `mise run mt:reboot` (MT-004).**
- **Steps:** it checks that the alarm is set, restarts the emulator, checks the alarm is set again with the app not started, and checks the reminder is posted by that alarm.
- **Safety:** it refuses a phone even when named, and an emulator that already has the app.
- **Result:** PASS on the second machine's emulator, the reminder 0 seconds after its time. The line is recorded in the `.results` file.

**D. `mise run mt:update` (MT-001), run against two published releases.**
- **Steps:** it downloads v0.7.0 and v0.7.1, checks each against its `.sha256` and against the repository variable `YAWTA_CERT_SHA256` read with `gh`, installs the older and seeds state as root, updates with `adb install -r`, and compares the stored files.
- **Result:** PASS, and the line is recorded.
- **Debug build over a release:** it is refused. With the default debug versionCode of 1 the refusal is `INSTALL_FAILED_VERSION_DOWNGRADE`, which hides the signature check. With versionCode 9000000 it is `INSTALL_FAILED_UPDATE_INCOMPATIBLE`. `--debug-apk` shows the second case.
- **Stays a phone test:** the phone's own installer and the owner's real data.
- **Cannot be run yet:** the update to v0.7.2 itself, until that tag is published. Run `mt:update -- --from v0.7.1 --to v0.7.2` afterwards.
- **No keystore or signing input was read.**

**E. E2E-06.** The reminder is now due 40 to 100 seconds after the test starts, not 90 to 150. The steps before the alarm took 7.1, 8.0 and 7.6 seconds in three runs, so there is still five times that in slack. The real alarm still posts the reminder, and a mutation (below) still turns the test red.

**F. Five-in-a-row runs, docs.**
- `NotificationPermissionTest`, `PlanPickerTest` and `FilesShareTest` ran five times in a row under the orchestrator on the second machine, all green. I used a hand-booted emulator of the managed device's definition for those loops, and the managed device ran in the full gate.
- The tests are listed in `TESTING.md` and spec section 11 (rows E2E-11 to E2E-13, a callout dated 2026-12-18, the manual-tests table).
- MT-001, MT-004 and MT-005 now say what is automated and what a person still does.
- `CLAUDE.md` has three new gotchas.

**G. Version and changelog.** `[Unreleased]` is now `[0.7.2] - 2026-12-18` with a lead-in and a new empty `[Unreleased]` above it. There is no version file to edit: the version comes from the tag, as in 0.7.1.

## Times

`e2e` went from 284 s (the lead's premise run on this machine) to 269 s in the final gate, even with three more device tests (14 to 17). The full gate steps were: fmt 16, lint 38, banned 1, test 19, cover 151, build 3, e2e 269, arch 8 seconds.

## Breaking each feature once

Each mutation was made only in my clone on the second machine and never committed.

| Broken | Result |
|---|---|
| Picker result dropped in `MainActivity` | Both picker tests time out waiting for "Import this plan?" and "This file was not imported". |
| Cancel treated as an unreadable file | The happy picker test fails: `a cancelled pick shows no "The file could not be read" expected 0 but was 1`. |
| Refusal also restores the sample plan | The refused-file test times out waiting for "E2E Small Plan". |
| App refuses the Downloads authority in `isAcceptableSource` | `FilesShareTest` red; `PlanImportTest` stays green. |
| `BOOT_COMPLETED` removed from the manifest | `mt:reboot` fails at `rearmed`. |
| `ReminderReceiver` ignores its action | E2E-06 fails with "the reminder appears before its session", and `mt:reboot` fails at `posted`. |

The script tests have seven more mutations, each turned red by a named test: the phone refusal, the boot-id check, the stopped-app check, the checksum check, the data comparison, the app-installed refusal, and the before-its-time check.

## Decisions and open points

- **Stricter than `e2e`.** The scripts refuse a non-emulator even when its serial is named, since they install, restart and remove the app.
- **Restart before the launched state is written.** An `adb reboot` right after the app starts leaves it in the stopped state, which no broadcast reaches. The script waits 20 s, requires a new boot id, and fails the restart step naming the harness if the app is stopped.
- **`mt:update` runs on the desktop.** `gh` is logged in only there, so I ran it against the second machine's emulator through an ssh tunnel to its adb server, then stopped the tunnel. Documented in `CLAUDE.md`.
- **The "ten or fewer" E2E list.** I reworded that sentence for the three new rows. This touches a locked-ish spec sentence, so say if you disagree.
- **CI red once, my slip.** I pushed a ktlint blank-line error in a comment above `LEAD_SLACK_S`. It is fixed in `871a42f`; the earlier run was red only for that. No flaky CI failure occurred.
- **Changelog history is untidy.** Three small commits fixed my own changelog edits (a duplicated lead-in and a heading I deleted by mistake). The result is correct, and `changelog:section` for 0.7.2 passes.
- **Not done by me:** `docs/progress.md`, `GOAL.md`, and the beads work, as instructed.

## Left behind

Nothing on either machine:
- **Second machine:** my clone, its mise trust entry, my emulator and its Gradle daemon are gone.
- **This desktop:** the ssh tunnel is stopped.

## Files

Commit order: `9deb984` device tests, `765ca34` reboot script, `85ced8b` update script, `6e8626c` E2E-06 and changelog, `871a42f` format fix, `abb956d` recorded runs.

- `app/src/androidTest/kotlin/com/infiniteroomlabs/yawta/ui/PlanPickerTest.kt`
- `app/src/androidTest/kotlin/com/infiniteroomlabs/yawta/ui/FilesShareTest.kt`
- `app/src/androidTest/kotlin/com/infiniteroomlabs/yawta/e2e/DocumentsUi.kt`
- `app/src/androidTest/kotlin/com/infiniteroomlabs/yawta/e2e/DownloadFiles.kt`
- `scripts/mt-reboot.sh`
- `scripts/mt-update.sh`
- `scripts/lib/device.sh`
- `scripts/tests/fakes/adb`
- `scripts/tests/cases/mt-reboot.sh`
- `scripts/tests/cases/mt-update.sh`
- `CHANGELOG.md`, `TESTING.md`, `CLAUDE.md`, `docs/superpowers/specs/2026-12-04-yawta-design.md`, `mise.toml`
