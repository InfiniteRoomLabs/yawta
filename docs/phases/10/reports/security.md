# Phase 10 security lane report

Saved by the lead from the returned text, since the harness refused the agent its report file. Unchanged except that non-ASCII characters were replaced.


**Verdict: BLOCK.** There is one blocking finding (1). It is a false statement about privacy, and it would go into the permanent `[0.8.0]` notes. The fix is a text change, plus two lines per path in one rule file if the lead wants the behaviour to match the text. Every other finding is advisory.

Scope: `git diff 1f4c9e2..HEAD` on `phase-10/hardening` (HEAD `175f8de`, 23 commits), read with git, grep and file reads only. Nothing was run on a device or in Gradle.

## Answers to A to I

**A. Backup as an attack surface.**
- **What a restore can write.** The restoring app's own rules decide, and they include exactly three paths: `files/plan/active.json`, `files/datastore/progress.json` and `files/datastore/settings.json` (`data_extraction_rules.xml:21-23,27-29`, `backup_rules.xml:9-11`).
- **How the platform filters a restore (INFERRED from AOSP, not shown by any test).** `BackupAgent.onRestoreFile` resolves domain plus path to a canonical path and drops anything outside the domain's base directory. `isFileEligibleForRestore` then checks that canonical path against this app's excludes first, then its includes, across all domains.
  - So `root:files/datastore/timer.json` and the `sharedpref`, `database`, `external`, `device_*` and `cache` forms are dropped, because none of them falls under an include.
  - `root:files/plan/active.json` lands on the same kept file.
  - Tar entries other than file and directory (symlinks, for example) are refused by the platform's tar reader.
- **API 31+ versus below.** The include semantics are the same on both: when any include exists, only named paths travel.
  - On API 26 to 30, `dataExtractionRules` is ignored. `backup_rules.xml` governs cloud backup, device transfer, and `adb backup`, with the same list.
  - Nothing gates encryption on API 26 to 30 (finding 1).
- **Do restored files reach the hardened readers?** Yes, for file content.
  - The plan: `PlanStore.readActive` reads at most 262145 bytes, then parses, then sets the file aside (`PlanStore.kt:198-214`).
  - Progress and settings: `StoreFiles.read` applies the size cap, the 250000-value cap, the shape scan and the version check, and resets through `ReplaceFileCorruptionHandler` (`StoreFiles.kt:85-106,208-223`).
  - A directory at a kept path does not reach those readers (finding 3).
  - A restored plan skips the import confirmation (the user never consented to that file), but it passes the same parser.
  - `datastore/reset`, `timer.json`, `.bad` and the temporary files cannot be planted, given the INFERRED filter above.

**B. Backup as a privacy change.**
- **Before Phase 10.** The manifest had `allowBackup="true"` with no rules, so Auto Backup took everything under the data directory except cache, code_cache and no_backup: all of `files/` (plan, `.bad`, temporary files, progress, settings, timer, reset). That went to cloud backup with or without a screen lock, to device transfer, and to `adb backup` on Android 11 and earlier.
- **Now.** Only the three files travel. On Android 12+, the cloud copy requires end-to-end encryption (`data_extraction_rules.xml:20`). On Android 8 to 11 the cloud copy is made with or without a lock screen, and on Android 8.0/8.1 it is never end-to-end encrypted (finding 1).
- **Where the data goes.** To the backup transport (Google's, on Google phones) under the user's account, and to the user's new phone by transfer. Readable by Google only when there is no client-side encryption.
- **Does this contradict a locked decision?** No.
  - C-1 (`spec:35`) is about the public repository: "The owner's real plan is a private JSON file that the owner imports on the device."
  - K-20 (`spec:55`) is "On: cloud backup and device-to-device transfer include all four stores". D-6 (`spec:836`) is "Android backup of app data | On".
  - Leaving out the timer was in the owner-agreed scope (`GOAL.md:15`).
  - The lock-screen condition is a further narrowing the owner did not agree to (finding 9).
- **Are the docs and About truthful?** Not fully (findings 1 and 2).

**C. `lastReminder` and the timer across phones.**
- No timer state crosses: `timer.json` is not kept, and alarms and notifications are never backed up.
- `lastReminder` can hold back only the reminder of the one session the other phone already handled. One that is ahead of now is ignored (`ReminderScheduler.kt:159-167`).
- No alarm is set for a past time (`Reminders.next` is strictly after now), and no notification that cannot be dismissed can arrive.
- What does cross:
  - `remindersEnabled`.
  - `reminderPromptShown`, so the new phone is never asked again.
  - The fact that nothing fires until the app has been opened once on the new phone (INFERRED: a freshly installed app is in the stopped state).
- That is functional, not a security issue; the doc gap is finding 2d.

**D. Manifest.**
- The only change is the two attributes (`AndroidManifest.xml:39-40`). No new permission, component, intent filter, `queries` or `allowBackup` change.
- The `build` check still pins the permissions and the exported set, and now pins the two rule names (`app/build.gradle.kts:474,522-528,560-564`).
- It does not pin the attributes that change what those rules mean (finding 5). The rule files' content is checked only by `BackupRulesTest`, against the source tree.

**E. About and user docs.**
- Nothing needs the network: the repository address is a plain `Text` (`SettingsScreen.kt:294-295`), the fonts are bundled (`res/font/*.ttf`), and the licence texts are assets. No new intents or logs in the changed code.
- No private value is shown. `yawta-mit.txt` is identical to `LICENSE`.
- "Collects nothing" is true of the code: no network permission, and the version catalog is unchanged.
- "The one way they leave it" is not quite true (finding 2b).

**F. `release.yml`, line by line.** The change adds only:
- the header comment (`:11-18`);
- `env: MISE_TASK_RUN_AUTO_INSTALL: "false"` on `guard` (`:52-53`) and `build` (`:114-115`);
- `install_args: usage` (`:67`) and `install_args: usage java` (`:126`).

What did not change:
- Secrets are still step-scoped (`:133-138`), and no job gains one.
- No cache is restored in `build`: `cache-mode: none` (`:30,113`) and `cache: false` (`:127`).
- Nothing new is downloaded. `build` downloads less than before.

Every tool the release scripts call is either installed by the job (`usage`, `java`) or on the runner image (git, gh, awk, curl, unzip, base64, sha256sum).

Two things only a run can show (finding 8):
- whether mise 2026.12.6 only warns about the configured but missing node, pnpm and shellcheck;
- whether the action still applies the lockfile checksums when `install_args` is given.

`docs/release.md:71` requires a rehearsal for "a change to what a release does", and none was done (`implementer.md:72`). **Recommendation: rehearse before the tag push, with a throwaway key and no real secret** (commands below).

**G. `mt-backup.sh`, `device.sh`, the `e2e` guard.**
- **Which devices it acts on.**
  - `mt:backup` only takes an emulator (`ro.kernel.qemu`) that is booted, passes the positive control and holds no copy of the app (`device.sh:113-153`). It installs with `-R` and removes only its own copy (`device.sh:157,168,304-322`).
  - `e2e` takes a named serial as given (by design), and otherwise only an emulator where the app is shown to be absent. It fails closed when it cannot tell (`e2e-device.sh:22-38,64-77`).
- **Values read from the device.** Every one is checked before use:
  - date `:157`, pid `:147,252`, file names `:113`, digests `:122`, version `:134`;
  - transport parameters `:198-201`, which go back to the device shell only;
  - selected transport `:205`, which also goes back to the device shell only.
  - Counters are local. No `sed` or `eval` touches device text, and the results line gets only checked or sanitised values (`device.sh:296`).
  - There are "raging" tests for the digest, file names, parameters and version (`cases/mt-backup.sh:228-265`).
- **What it changes on the device.** `bmgr enable true`, `settings put secure backup_local_transport_parameters is_encrypted=true`, `bmgr transport <local>` and `bmgr backupnow`. The first three are undone in the EXIT trap (`:80-93`). The app's backup set in the transport is not removed, and a transport name outside the pattern is switched with no undo (finding 6).
- **What is left behind.**
  - On the host: nothing after a normal end (scratch directory and lock removed); a tracked results line unless `--no-record`.
  - On the device: the backup set; and `/data/local/tmp/mt006-*.json` (synthetic) if the seed step fails after the push.

**H. The throwaway key and private values.**
- Nothing of the throwaway key is in the diff or the history. I scanned every commit's patch in the range: no files deleted, no transient files, no binaries, no `.p12`/`.jks`, no key paths or passwords. The spec and the report mention the key only as "made for the measurement and deleted".
- All 23 commits have no-reply author and committer addresses.
- `.results` lines, fixtures and docs hold no host name, user name, home path, IP or real serial. The serials are `emulator-5554/5556`, `PHONE0000SERIAL` and `0123456789AB`.
- No finding.

**I. `[0.8.0]` notes and user docs.**
- `CHANGELOG.md:16` says "The copy in a Google account is made only on a phone that can encrypt it (one with a screen lock)". That is false on Android 8 to 11 and must change before the tag (finding 1).
- Nothing private is in the notes.
- The user guide's smaller inaccuracies are finding 2.

## Findings

**1. BLOCKING: the lock-screen claim for the cloud copy is false on Android 8 to 11, which the app supports.**
- **Evidence.**
  - minSdk is 26 (`app/build.gradle.kts:79`), and the guide says the app supports Android 8.0 (`docs/user-guide.md:7`).
  - On API 26 to 30 only `backup_rules.xml:8-13` applies, and its includes carry no `requireFlags`. So Google backup copies the plan, the progress (tracked health-adjacent values) and the settings with or without a screen lock on Android 9 to 11, and never end-to-end encrypted on Android 8.0/8.1.
  - The claim appears in `CHANGELOG.md:16` (permanent once tagged), `docs/user-guide.md:108` ("made only when the phone has a screen lock") and `spec:217` ("so a phone without a lock screen does not back up to the cloud").
- **Fix.**
  - Text: correct all three places. The lock-screen rule holds on Android 12 and later. State what happens on 9 to 11 (as the rules end up) and on 8.x (the Google copy is not encrypted with the screen lock; the only rule-file alternative there is no backup at all, which also stops transfer).
  - Rules, to make 9 to 11 match the decision: in `backup_rules.xml`, write each include twice, once with `requireFlags="clientSideEncryption"` and once with `requireFlags="deviceToDeviceTransfer"`.
    - This needs `requireFlags` to exist from API 28 and require every flag an include names. That is INFERRED from the Auto Backup guide and AOSP `FullBackup`; the implementer has the page and should confirm.
    - Adjust `BackupRulesTest:134-139`: compare the sets of paths, and assert both flags on every path.
- **QA.** After the fix, run `mise run check -- lint` and see what Lint's `FullBackupContent` check says about `requireFlags` with minSdk 26.

**2. ADVISORY: other privacy sentences that overstate.**
- a. `user-guide.md:93`: "kept on the phone only" contradicts `:108`. Fix: "kept on the phone, and in Android's backup if it is on (below)".
- b. The About text, `strings.xml:170`: "the one way they leave it is Android's own backup". But reminders carry the session label and summary, and timer notices carry the timer label. They are not `setLocalOnly` (no call anywhere under `alerts/`), so a paired watch or a notification-listener app the user allowed receives them. Phone-to-phone transfer is not named either. Fix: reword, or make `setLocalOnly(true)` an `owner-decision` issue.
- c. `user-guide.md:108`: "The notification permission is not part of a backup". INFERRED false on Android 10+, where the platform backs up and restores runtime-permission grants. Fix: "may not come back with a restore".
- d. `user-guide.md:108` says a transfer "copies them to the new phone", and `MT-006:19-20` expects "yawta is installed on phone B". INFERRED: setup reinstalls Google Play apps only. A sideloaded APK must be installed on the new phone, the data is restored at that install, and reminders start only after the app is opened once. Fix both texts accordingly.

**3. ADVISORY: the restore-side guarantee rests on platform behaviour nobody showed, and a directory at a kept path escapes the readers.**
- **The claim.** `spec:216` says a hostile backup can only "put any bytes into the three kept files" and "cannot put the timer ... there". That depends on the INFERRED restore filter (answer A). `mt:backup` cannot show it: its backup is made under the same rules, and the "include `.`" experiment changes both sides.
- **The directory case (INFERRED).** A crafted archive can create a directory at `datastore/progress.json` or `datastore/settings.json`, because a directory entry equal to an include path is eligible.
  - The store then reads an I/O error forever (`StoreFiles.kt:238-246`): no reset, no message, every write fails, and the reminders stop silently. `CLAUDE.md:158` uses exactly that trick to switch them off.
  - The plan store handles a directory (`PlanStore.kt:206-214`).
  - This existed before Phase 10, when everything was restorable.
- **Fix.**
  - Correct the spec sentence.
  - File an issue: treat a directory at a store path as corrupt (remove it, raise the reset notice) when the container starts.
- **QA, to show the filter.** In a scratch worktree (never committed):
  1. Set `<include domain="file" path="." />` in both rule files and build the debug APK.
  2. Run the `mt:backup` seed and `bmgr backupnow` with it.
  3. `adb uninstall`, then `adb install -R` the committed debug APK (same debug key, same version code).
  4. `run-as com.infiniteroomlabs.yawta find files -type f` must list only the three kept files.

**4. ADVISORY: no `cross-platform-transfer` section.**
- `spec:300` quotes the platform: "if there are no rules for a particular backup mode ... that mode is fully enabled for all content". By that rule, the absent section carries the timer, `.bad` and the temporary files to iOS on Android 16 QPR2 and later.
- Whether that mode moves anything for an app with no iOS mapping was not checked (INFERRED).
- Fix: add the section with the same list (if AGP and Lint at compileSdk 37 accept it, and extend `BackupRulesTest`), or record a source showing it is not needed.

**5. ADVISORY: the manifest check pins the rule file names, not what makes them mean what they say.**
- `backupProblems` (`app/build.gradle.kts:522-528`) checks only `dataExtractionRules` and `fullBackupContent`.
- `allowBackup` is checked only in the source manifest (`BackupRulesTest:170`).
- A library manifest can merge `android:backupAgent`, `fullBackupOnly`, `restoreAnyVersion` or `backupInForeground` into `<application>` when the app sets none.
- Fix: in the merged-manifest check, require `allowBackup == "true"` and those four to be absent.

**6. ADVISORY: `mt:backup` leaves the app's backup set in the emulator's transport.**
- `put_back` (`mt-backup.sh:80-93`) restores the enabled state, the transport and the parameters, but never the data set. Yet the gotcha says "puts the backup manager back as it found it".
- The script's own restore step shows that a set survives an uninstall. So the next debug install with the same key on that emulator, in the same boot, can be restored from it. For example, `e2e` takes "an emulator without the app" (`e2e-device.sh:71-73`). The device tests would then start from the seeded plan, with reminders on and a `lastReminder`.
- Whether that still happens after `put_back` has disabled the manager again is INFERRED.
- Also: `:203-206` switches a selected transport whose name fails the pattern, or when none is selected, with no undo and no FAIL.
- Fix:
  - In `finish`, once the backup step ran: `a shell bmgr wipe "$transport" "$app_id"` before `put_back`, with a script test expecting that call.
  - Make the transport pattern miss a FAIL, as at `:200-202`.
- QA:
  1. After `mise run mt:backup -- --no-record`, run `adb shell dumpsys backup`.
  2. `adb install -R app-debug.apk`.
  3. `adb shell run-as com.infiniteroomlabs.yawta ls -R files`.
  4. `adb uninstall com.infiniteroomlabs.yawta`.

**7. ADVISORY: MT-006 risks the owner's only copy of their data.**
- `MT-006:9,19` offer "reset phone A". A factory reset of the phone that holds the private history, followed by a restore that fails, loses it for good. Ways it can fail: a sideloaded app that setup does not reinstall, a restore set that is gone, or a backup that never held the app.
- Fix: require a second phone and drop the reset option.

**8. ADVISORY: rehearse the release before the tag push.**
- `docs/release.md:71` requires a rehearsal. The static reading in answer F finds no secret, cache or new download issue.
- What remains is mise's behaviour with configured but missing tools, and whether `jdx/mise-action@c2a8761` with `install_args` still installs with `--locked` and lockfile checksums. The CLAUDE.md gotcha says it adds `--locked` when `mise.lock` exists, but not with `install_args`, and this matters most for `java` in the signing job.
- A failure here burns `v0.8.0` (no harm, a patch version).
- Rehearse on the second machine, in a throwaway clone of the merge commit:
  1. Use empty `MISE_DATA_DIR`, `MISE_CACHE_DIR` and `MISE_STATE_DIR`, `MISE_TASK_RUN_AUTO_INSTALL=false`, and mise exactly 2026.12.6.
  2. Run the exact install command the action runs (read its `src/` at that SHA), for `usage` and for `usage java`.
  3. Run `mise run changelog:section -- 0.8.0`, then `mise run sdk -- --accept-licenses --no-emulator`.
  4. With a keystore made for the rehearsal in a temporary directory outside the clone, its four `YAWTA_*` values and its `YAWTA_CERT_SHA256`, and a local tag `v0.8.0` that is never pushed, run `mise run release:build -- v0.8.0 --out build/release --keystore-dir <tmp>/ks`. Then delete the temporary directory.
  5. Positive control: change one hex digit of java's linux-x64 checksum in that clone's `mise.lock`. The install command must then fail on an empty `MISE_DATA_DIR`.
  6. Optional comparison: `gh run view <v0.7.2 release run> --log | grep -m3 "mise install"`.

**9. ADVISORY (decision): the lock-screen condition narrows K-20 beyond the owner-agreed scope.**
- `GOAL.md:15` agreed to leave out the timer, not the lock-screen condition.
- With `disableIfNoEncryptionCapabilities`, "a new phone keeps the history" through the cloud no longer holds for a phone without a screen lock.
- Fix: file it as `owner-decision` and name it in the pull request text.

## Not checked without running (for QA)

Each comes with its command above:
- the restore filter (finding 3);
- Lint's handling of `requireFlags` (finding 1);
- the leftover backup set (finding 6);
- the release rehearsal and the `--locked` question (finding 8);
- whether the `cross-platform-transfer` mode moves anything (finding 4).
