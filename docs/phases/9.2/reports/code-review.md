# Phase 9.2 (emulator-manual-tests) -- code-review lane report

Saved by the lead from the returned text, since the harness refused the agent its report file. Unchanged except that non-ASCII characters were replaced.


**Verdict: REQUEST CHANGES** -- 1 blocking finding, 11 advisory.

**What I read:** the whole diff `748fdda..HEAD` (10 commits, 27 files), every file you listed, and these to check claims: `MainActivity.kt`, `SystemEventReceiver.kt`, `ReminderNotices.kt`, `AppContainer.kt`, the manifest, `scripts/lib/release.sh`, and `docs/release.md`.

**What did not change:**
- `app/src/main`, `app/build.gradle.kts` and the androidTest manifest are untouched (the diff is empty for all three).
- `versionName` comes from `-Pyawta.versionName` (`app/build.gradle.kts:22`), so 0.7.2 comes from the tag.
- The phase adds tests and scripts only, and `docs/architecture/*.c4` models no tooling, so the model needs nothing.
- The changed files are ASCII-only. The new scripts are 100755 in git; `device.sh` is 100644 because it is sourced.

## Answers to your questions

**What each new test would still pass on if the feature were broken**
- **E2E-11** (`PlanPickerTest` happy):
  - It would still pass if the import read the bundled sample instead of the picked file, because the file it picks is the sample, byte for byte (finding 3).
  - It proves the trigger before the absence: the picker is shown, then Back, then gone (`DocumentsUi.kt:38-47`).
  - The cancel absence check (`:130-136`) runs once, after `waitForIdle()`. That is enough today, because the cancel path is synchronous: `MainActivity.kt:68-71` drops a null URI.
  - Leftovers cannot make it pass. `@Before` deletes the plan and settings, file names carry the time, and deleting settings turns the one-time reminder question into a positive wait (`:160`).
  - It cleans up only its own MediaStore rows and the app's two files.
- **E2E-12** (`PlanPickerTest` sad):
  - It passes only if the first error is shown and the stored plan keeps its bytes (`:191-201`).
  - It starts from an imported plan, so a refusal that fell back to the sample fails at `:200` and `:201`.
  - `:202` checks nothing (finding 2).
- **E2E-13** (`FilesShareTest`):
  - It proves the share arrived (the "shared to this app by another app" line, `:89`), the Files app's grant (without it the app would show "could not be read"), and the stored bytes.
  - The implementer's mutation of `isAcceptableSource` turned it red.
  - Nothing is left over. It leaves the Files app's task in the background, which is harmless.

**Selectors**
- They use resource ids plus a file name the test made with the time in it. No system text is read, so the locale does not matter.
- In the picker, another Documents UI package or API level fails before any press.
- The Files path has two gaps, both in finding 4: a long press can land in whichever app handles `VIEW_DOWNLOADS`, and a share tap can be repeated into a sharesheet on a device with more than one target.

**E2E-06: the slack is real, and the reminder is still the real alarm's**
- `due = truncate(now + 100 s)` lies in (now + 40 s, now + 100 s] (`NotificationPermissionTest.kt:189`).
- After the alarm is set from the stored settings, the test asserts `now < due` (`:204-205`), so a slow device fails with its own message and never passes on a reminder it did not wait for.
- After that, nothing in the test starts the activity again. The only foreground sync is `MainActivity.onStart -> updateNotificationState -> container.reminders.sync()` (`MainActivity.kt:140-161`), and it next runs on the tap at `:218`. So the reminder in the shade is posted by the alarm.
- The 40 s floor is five times the 7 to 8 s measured, but that was measured only on the second machine. CI's time for the same steps was not recorded (QA item 3).

**The IDE's "No value passed for parameter 'plan'" at `PlanPickerTest.kt:122` and `:181`: the compiler is right**
- The only function with a `plan` parameter in androidTest is `startApp(plan: String)` at `:94`, and both of its calls (`:123`, `:187`) pass it.
- Line 122 is a call of `download(label, bytes)` with both arguments, and line 181 is a comment. Neither holds a call that could be missing `plan`, so the marker does not describe the committed text.
- The likely cause is a stale analysis or the IDE's model of the androidTest source set. CLAUDE.md gotcha 211 says IntelliJ 2026.3 supports the Android Gradle plugin only up to 9.3.0, and this build uses 9.5.3.
- The implementer reports that CI's `check` and `check:remote` (17 device tests) compiled and ran both tests. Re-sync or invalidate caches; the code needs no change. QA item 1 confirms the compile cheaply.

**`mt-reboot.sh`: can a step print PASS without the thing having happened?**
- **armed / rearmed:** compare the alarm's `origWhen` exactly with the due time, and no alarm survives a restart.
- **restart:** needs a new `boot_id` together with `sys.boot_completed`, the device clock before the due time, and the app not stopped.
- **posted:** needs the app's `session_reminders` record, with `REMINDER_START` equal to the seeded start and a `when` between due and due + 120 s. `when` is the build time, since `planNotice` sets none (`ReminderNotices.kt:63-73`).
- All of these times are on the device's own clock, so no comparison crosses clocks. An empty dumpsys answer ends in FAIL, never PASS.
- The one gap is what re-armed the alarm (finding 5).

**`mt-update.sh`: checks before the install, on the installed file**
- The order is download, then checksum, then signer, then install.
- Checksum: `sha256sum --check --strict` must print exactly one line, `yawta-<v>.apk: OK` (`:160-164`).
- Signer: `release_check_certificate` (`:174`), the same function `release-verify.sh:35` calls. It demands a 64-hex expected digest and exactly one signer.
- Both checks run on both files before the first install, and the installs use the same paths (`:184-186`, `:236`).
- The one gap is that a draft release can be taken for a published one (finding 7).

**Refusal paths**
- A phone is refused on every path. A failed `getprop` or any value other than 1 means "not an emulator", and a named serial skips every other device before any query.
- The check for "an emulator that already has the app" fails open (finding 6).

**Docs:** findings 1, 5, 9 and 10. The README is unchanged.

## Findings

**1. BLOCKING -- The release rules in `TESTING.md` now contradict `MT-005.md` and say nothing about the new script lines in `.results`.**
- *The contradiction:* `TESTING.md:89` says "until Phase 10 (or until Phase 9.2 automates the part of it an emulator can do), an empty `.results` file does not stop a tag".
  - Phase 9.2 has now automated that part. Read literally, the exemption has ended, and the still-empty `MT-005-import-through-the-picker.results` would stop the v0.7.2 tag.
  - `MT-005.md:8` says the opposite: an empty file does not stop a tag until a release changes how the picker is opened.
- *The script lines:* `TESTING.md:81-87` judges a tag by "the last line" of a `.results` file. `MT-001.results` and `MT-004.results` now hold `runner=script` lines: an emulator PASS of 0.7.0 -> 0.7.1, and a PASS on a `0.0.0-dev` debug build.
  - Nothing says whether such a line counts as the phone run those rules mean, for example `TESTING.md:85`: "a `result=PASS` line for that patch must follow before any further minor release".
- *Why now:* the lead meets these rules at the ship step (release-prep Step 4a), and they can only be fixed on this branch, because `main` takes pull requests only.
- *Fix:*
  - Remove the "(or until Phase 9.2 ...)" clause from `TESTING.md:89` and say what `MT-005.md:8` says.
  - After `TESTING.md:85`, add: "A `runner=script` line records an emulator rehearsal; these rules read only `runner=human` lines." The owner may choose the other way; either way, write it down.
  - Update the Active list at `TESTING.md:79`: MT-001 -> `mise run mt:update`; MT-005 -> E2E-11 to E2E-13.

**2. ADVISORY -- E2E-12 checks for the banner on a screen that never shows it.**
- `PlanPickerTest.kt:202` asserts zero `BANNER` nodes while the app is on Settings: `openPicker` navigates there at `:104`, and the dialog closes back to it.
- The banner is drawn only by `ui/plan/SampleBanner.kt:20`, so the assertion passes whatever the plan is.
- The real checks are `:200` (Settings shows the plan's name) and `:201` (the stored bytes).
- *Fix:* replace `:202` with `compose.onNodeWithText("Imported plan").assertIsDisplayed()` (the source line at `SettingsScreen.kt:173`). Alternatively, go to the Plan screen, wait for "Today's plan", and assert the count there, which has a positive control in the happy test (`:171`, `:176`).

**3. ADVISORY -- E2E-11's happy half cannot tell the picked file from the bundled sample.**
- The Downloads file is `appAsset("sample.plan.json")` (`:122`), the same bytes as the bundled sample.
- So "5 training days", "9 items", "Imported Sample Week" and the byte comparison (`:143-145`, `:158`, `:164`) would all hold if the import read the bundled asset instead of the picked URI.
- Only "Imported plan" and the missing banner tell the two apart, and those only show that the file exists.
- E2E-12 shows the picked URI is read on the refusal path, so the import as a whole is covered. But this test does not prove MT-005's "the chosen file becomes the plan".
- *Fix:* put the sample in Downloads with its plan-name value changed (for example to `Picked Week`). Then wait for "Imported" plus the isolated new name, compare the stored bytes with the changed bytes, and wait for the new name on the Plan screen.

**4. ADVISORY -- The Files share can tap into a sharesheet on a device with more than one share target, and the Files selectors are not tied to the Documents UI.**
- *The repeated share tap:* `DocumentsUi.kt:78-83` finds `action_menu_share` again and taps its centre whenever the button is not gone within 3 s.
  - With a sharesheet in front, UiAutomator still searches the Files app's window behind it, so the node can still be found. The tap then lands on whatever covers it: usually the scrim, which closes the sheet, or, on an expanded sheet, one of its targets.
  - Not verified on a device: I have no multi-target device here.
- *The untied selectors:* `:67` starts `VIEW_DOWNLOADS` without a package, and `title()` at `:32` names no package.
  - So on a device whose file manager is another app, the long press at `:74` lands in that app before the share lookup fails.
  - The KDoc at `:13-15` promises such a device fails "with a message that names the package, not with a click".
- *Reach:* none of this happens on the managed device, which has one target (spec `:606`). But `e2e` takes any emulator without the app, or a named phone (CLAUDE.md gotcha 148). `CHANGELOG.md:15` states "press only what they can name" as a property of the tests.
- *Fix:*
  - Add `.setPackage(PACKAGE)` to the intent, and use `By.pkg(PACKAGE).res("android", "title").text(name)`.
  - In the share loop, tap again only while `device.currentPackageName == PACKAGE`.
  - If another package is in front after the tap and the app is not, fail with "this device offers more than one share target; E2E-13 needs the app to be the only one", without pressing anything.
- *Also:* `DownloadFiles` uses `MediaStore.Downloads` and `RELATIVE_PATH`, both API 29+. On an API 26 to 28 emulator, both new classes would die with `NoSuchFieldError` rather than a message. A `check(Build.VERSION.SDK_INT >= 29) { ... }` in `create` would say why.

**5. ADVISORY -- `rearmed` does not prove that the boot completed broadcast set the alarm.**
- `mt-reboot.sh:158-169` accepts any alarm at the due time after the restart.
- `SystemEventReceiver.kt:39-45` (manifest `:103-106`) acts the same on `TIME_SET` and `TIMEZONE_CHANGED`. An emulator can send these after a boot, for example when network time corrects the clock.
- So with `BOOT_COMPLETED` removed from the manifest, a boot that brings a `TIME_SET` would pass `rearmed` and `posted`.
- The implementer's mutation went red on the second machine's emulator, so it did not happen there, but nothing guarantees it.
- *Where it is claimed:* `TESTING.md:96` "(only the boot completed broadcast can have set it)", `mt-reboot.sh:17-19`, and `CHANGELOG.md:16` "set again by the boot broadcast", which becomes permanent at the tag.
- *Fix, one of:*
  - (a) Before `rearmed` passes, read `dumpsys activity broadcasts history` (gotcha 158) and require a `BOOT_COMPLETED` delivery to `com.infiniteroomlabs.yawta/.alerts.SystemEventReceiver`. If a `TIME_SET` or `TIMEZONE_CHANGED` reached the receiver first, end FAIL or BLOCKED with "re-armed by <action>".
  - (b) Reword all three places to: "a broadcast of the boot (boot completed, or a clock or zone change the boot brought) reached the receiver".

**6. ADVISORY -- The "already has the app" refusal fails open, and the install after it is no second guard.**
- *Fails open:* `device.sh:94` reads any failure of `pm path` as "not installed": an adb error, or a package service that is not up yet while `adb devices` already lists the booting emulator as `device`.
- *No second guard:* on current Android, `adb install` without `-r` (`mt-reboot.sh:98`, `mt-update.sh:186`) replaces an installed package signed with the same key; `pm install` ignores `-r` and refuses a replace only with `-R`. The script would then seed over that app's files, and `finish` would uninstall it with its data. `TESTING.md:95` says this never happens.
- *The fake hides it:* `fakes/adb:75-79` refuses an install without `-r` (`INSTALL_FAILED_ALREADY_EXISTS`), and its header line 26 says "as on a device". The platform has no such guard.
- *Fix:*
  - In `dev_pick`, refuse unless `getprop sys.boot_completed` is 1.
  - Decide from `pm list packages`: it must exit 0 and print at least one `package:` line, or refuse with "the package manager did not answer". The app counts as installed only on an exact `package:com.infiniteroomlabs.yawta` line.
  - Make the fake replace without `-r`, as the platform does, so the script tests depend only on the guard.
  - Optionally install with `-R` if QA confirms adb passes it through (QA item 5).

**7. ADVISORY -- `mt:update` can take a draft release for a published one.**
- `mt-update.sh:130` runs `gh release list --limit 2`, which includes drafts and pre-releases by default.
- `docs/release.md:103` says a cancelled publish leaves a draft, that "the list of releases includes drafts", and that a draft's files can still be replaced. A PASS line would then record `to=` a version that is not published.
- Tags given with `--from` / `--to` are not checked either.
- *Fix:* add `--exclude-drafts --exclude-pre-releases`. Before downloading each tag, require `gh release view <tag> --repo InfiniteRoomLabs/yawta --json isDraft,isPrerelease --jq '.isDraft or .isPrerelease'` to print `false`, and otherwise FAIL with "not published". Add a gh rule and a test to `cases/mt-update.sh`.

**8. ADVISORY -- A FAIL line in `.results` says less than a PASS line, and some fields are written whether or not they happened.**
- `mt-reboot.sh:85` writes `reminders=on lead=15 unlocked=not-needed restored=not-needed` on every run, including one that failed at install.
- `reminder=` is in seconds (`MT-004.results:1` has `reminder=0`), but `MT-004.md:31,46` records it in minutes.
- Neither script records which step failed or why. `step_names` (`device.sh:19,106,114,196`) is filled and never read.
- An exit through `set -e` records `result=FAIL failed=0`. So does a failed uninstall on an otherwise passing run (`mt-reboot.sh:74-75`, `mt-update.sh:104-105`).
- *Fix:*
  - On FAIL, add `step=${step_names[-1]}` and put the FAIL detail in `note=`.
  - Write `reminders=` / `lead=` only after `seed` passed, else `none`.
  - Write `reminder=<n>s`, or convert to minutes.
  - Count an ERR-trap exit and a failed clean as a failed step, so a FAIL never shows `failed=0`.

**9. ADVISORY -- `mt-update`'s seed, data and launch steps claim more than they check.**
- *seed:* `:230-233` passes with "and $from_name has read them" as soon as the three files exist after the old version ran. If the old version had reset a file it did not accept, `seed` would pass and `launch` (`:257-260`) would later blame the new version.
- *data:* `:35-36` and `TESTING.md:97` say the files are compared "right after the update, before the new version runs". But `install -r` sends `MY_PACKAGE_REPLACED`, which starts the new version's `SystemEventReceiver` at once (`SystemEventReceiver.kt:44`), and its sync may write `settings.json` before `:244` reads the hashes.
- *launch:* `:251` reads all of logcat without clearing it, so a crash of the app from an earlier run on the same emulator fails `launch` (a false FAIL).
- *Overclaims:* `CHANGELOG.md:17` "still read by the new version" and `MT-001.md:8` "does steps ... 7 to 9" rest only on file contents. Step 9 compares screens (`MT-001.md:55`).
- *Fix:*
  - Run the content checks of `:257-260` in `seed`, right after the old version ran.
  - Reword `data` to: "right after the update (the new version's update receiver may already have run)".
  - Run `ad logcat -c` before the update.
  - Reword `CHANGELOG.md:17` to "and that they are still there, unchanged, after the new version has run", and `MT-001.md:8` to "step 9 on the stored files, not the screens".

**10. ADVISORY -- `MT-005.md:8` says steps 2 to 9 run as `PlanPickerTest`, but three of them differ.**
- *Step 2* expects the picker to list every type (`MT-005.md:20`). `PICKER_TYPES` is `*/*` (`MainActivity.kt:258`), but no test looks.
- *Step 4* opens Downloads and expects the dialog to name `Sample Week` (`:29-30`). The test picks from Recent and checks only the counts (`PlanPickerTest.kt:141-145`).
- *Step 8* picks a photo or a PDF and expects no text from inside the file (`:49-50`). E2E-12 picks a JSON plan of another version (`:186`).
- *Fix:* list the exceptions in `MT-005.md:8`, or make E2E-12 pick a non-JSON file (MediaStore takes any type, for example a few bytes as `image/png`) and have E2E-11 assert the plan name in the question.

**11. ADVISORY -- The spec's cap on the end-to-end list is gone.**
- Spec `:562` changed "keep this list at ten or fewer; every other behaviour belongs in a lower layer" to "ten at first; Phase 9.2 added three ...". The cap was the rule, and the implementer asked about this change.
- *Fix:* "keep this list at thirteen or fewer: ten at first, and three in Phase 9.2 that drive the system's own file screens, which no lower layer reaches; every other behaviour belongs in a lower layer."

**12. ADVISORY (minor) -- Two small script slips.**
- *Temporary directory left behind:* both scripts make their scratch directory before setting the EXIT trap (`mt-reboot.sh:64` vs trap at `:94`; `mt-update.sh:93` vs `:125`). Every refusal by `dev_adb_path` / `dev_pick` in between leaves an empty temporary directory on the host. *Fix:* set `trap finish EXIT` right after `mktemp`; `finish` reads `$serial` only when `installed` is 1.
- *Misleading message for `--to` alone:* `mt-update.sh:129-135` tells a run given only `--to` "there is no release older than <to> to update from", and records a FAIL. *Fix:* fill `--from` from the release list in that case too, or refuse with exit 2 and "--to needs --from".

## Claims I could not check without running something (commands for QA, on the second machine)

1. **The androidTest set compiles** (settles the IDE question): `mise run gradle -- :app:compileDebugAndroidTestKotlin`
2. **Five runs in a row of each new device test**, against a hand-booted emulator of the managed device's definition: `ANDROID_SERIAL=emulator-5554 mise run gradle -- :app:connectedDebugAndroidTest -Pandroid.testInstrumentationRunnerArguments.class=com.infiniteroomlabs.yawta.ui.PlanPickerTest`, five times. Repeat with `...ui.FilesShareTest` and with `...ui.NotificationPermissionTest`. This task removes the app at the end.
3. **E2E-06's margin in CI:**
   - Find the run: `gh run list --repo InfiniteRoomLabs/yawta --branch phase-9.2/emulator-manual-tests --limit 3`.
   - Then: `gh run view <run id> --repo InfiniteRoomLabs/yawta --log > build/qa/ci.log`.
   - Read the duration of `NotificationPermissionTest.happy_c_...` (or its log timestamps). It must stay well under 40 s plus the alarm wait.
4. **The two scripts, without dirtying a tracked file** (a recorded line makes the gate fail on a dirty tree): `mise run mt:reboot -- --no-record` and `ANDROID_ADB_SERVER_PORT=15037 mise run mt:update -- --no-record`. The second runs on the development machine through the tunnel described in CLAUDE.md.
5. **`adb install` replaces by default** (finding 6). On an emulator without the app, with `MSYS_NO_PATHCONV=1` set:
   - `.android-sdk/platform-tools/adb -s <emulator> install app/build/outputs/apk/debug/app-debug.apk`, twice. Expect `Success` twice.
   - Then the same with `install -R`. Expect a refusal if adb passes `-R` through.
   - Then `adb -s <emulator> uninstall com.infiniteroomlabs.yawta`.
6. **`pm path` while the emulator boots:** while `adb devices` says `device` but `adb -s <emulator> shell getprop sys.boot_completed` prints nothing, run `adb -s <emulator> shell pm path com.infiniteroomlabs.yawta; echo $?`. Expect empty output, which the script reads as "not installed".
7. **What re-arms after a boot** (finding 5): after an `adb reboot` of the emulator, run `adb -s <emulator> shell dumpsys activity broadcasts history </dev/null > build/qa/bcast.txt`. Look for `act=android.intent.action.(BOOT_COMPLETED|TIME_SET|TIMEZONE_CHANGED)` deliveries to `.alerts.SystemEventReceiver`.
8. **Drafts are listed by default** (finding 7), read-only: `gh release list --help | grep -i draft` shows `--exclude-drafts`.
9. **A stale crash fails `launch`** (finding 9):
   - `adb -s <emulator> shell log -p e -t AndroidRuntime "FATAL EXCEPTION: main"`
   - `adb -s <emulator> shell log -p e -t AndroidRuntime "Process: com.infiniteroomlabs.yawta, PID: 1"`
   - Then `mise run mt:update -- --no-record`. Expect `FAIL launch` although nothing crashed.
10. **The script tests:** `mise exec -- bash scripts/tests/run.sh mt-`
