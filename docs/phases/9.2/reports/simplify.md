# Phase 9.2 simplification lane report

Saved by the lead from the returned text, since the harness refused the agent its report file. Unchanged except that non-ASCII characters were replaced.


I reviewed `git diff 748fdda..HEAD`: 10 commits covering the device tests and helpers, the two emulator scripts and their library, the fake `adb`, the case files, and the docs. I only read files and ran git; nothing was run or changed. There is a moderate amount to cut. The biggest real duplication is the scripts' two identical `finish` exit handlers (item 5). Items 6 (a script test that repeats another) and 12 (an expected-text oracle) change what a test proves; both name the test. Everything else changes no behaviour.

## APPLY-RECOMMENDED

**1. `PlanPickerTest.startApp` copies `TrackingFiles.launch()`.**
- **Where:** `app/src/androidTest/kotlin/com/infiniteroomlabs/yawta/ui/PlanPickerTest.kt:93-99`, which copies `e2e/TrackingFiles.kt:61-64`.
- **Do:** make the body `TrackingFiles.launch(); waitForText(plan)`, and drop the `packages` local and the `Intent` import.
- **Removes:** about 3 lines and an import.
- **Behaviour:** none. The context (the instrumentation's `targetContext`), the launcher intent, the `NEW_TASK | CLEAR_TASK` flags and the "no launcher entry" check are all the same.

**2. The outer `runCatching` in `waitUntilGone` can never fire.**
- **Where:** `PlanPickerTest.kt:90-91` and `FilesShareTest.kt:75-76`.
- **Why it is dead:** `shown` already returns false on any Throwable, so `runCatching { !shown(text) }.getOrDefault(false)` never takes its default.
- **Do:** write `compose.waitUntil(TIMEOUT_MS) { !shown(text) }`.
- **Removes:** about 1 line each. The wrapper also suggests that "no node tree" means "not gone yet", which is not true (see "For the code-review lane").
- **Behaviour:** none.

**3. Dead state and a stale comment in the script code.**
- `scripts/lib/device.sh:19, 106, 114, 196`: `dev_pass`, `dev_fail` and `dev_blocked` add to `step_names`, and nothing reads it. Delete the array and the three appends (4 lines).
- `scripts/tests/fakes/adb:124, 140`: the fake writes `granted` and `seeded` files that no test reads; the tests check the calls with `expect_call`. Leave those case bodies empty (`;;`) (2 lines).
- `scripts/mt-reboot.sh:61, 65`: `due_s=0` and `session_start=""` are reassigned before any read, and `finish` reads neither. Delete them (2 lines).
- `scripts/mt-update.sh:209`: the comment `# sums <file>...:` says it takes files, but the function takes no arguments. Make it `# sums:`.
- **Behaviour:** none; no test asserts any of these.

**4. A comment in the `device.sh` header is wrong.**
- **Where:** `scripts/lib/device.sh:9-12`.
- **What it says:** the device is "chosen exactly as the `e2e` step chooses one, and stricter in one point".
- **What is true:** the choice differs in four ways:
  - A named phone: `e2e` uses it; this refuses it.
  - An emulator that has the app: `e2e` skips it, or uses it when named; this refuses the whole run.
  - Several emulators: `e2e` uses all of them; this refuses without `--serial`.
  - `e2e` takes a comma-separated list; this takes one serial.
- **Do:** replace the comparison with "stricter than the `e2e` step's choice (TESTING.md, Scripts that drive an emulator)". `TESTING.md:95` states it correctly.
- **Removes:** about 2 lines. It is a comment only, so no behaviour change.

**5. The two `finish` exit handlers are the same code.**
- **Where:** `scripts/mt-reboot.sh:67-89` and `scripts/mt-update.sh:97-120`.
- **Same in both:**
  - remove the app if it was installed, with the `clean` PASS or the "could not be removed" message
  - `rm -rf "$work"`
  - the exit-2 guard
  - PASS, FAIL or BLOCKED (`blocked` is always 0 in mt-reboot, so BLOCKED is harmless there)
  - `--no-record`
  - the final verdict line
- **Different:** only the results line, and mt-update's `rm -rf "$dir"`.
- **Do:**
  - Add `dev_finish <status>` to `scripts/lib/device.sh` with the shared body. It calls a `results_line <result>` function that each script defines. The line has to be built after `clean`, because `live=$steps_run` counts that step.
  - Each script keeps `finish() { local status=$?; trap - EXIT; <its own extra cleanup>; dev_finish "$status"; }`.
  - `dev_record` then has one caller and can be folded in.
- **Removes:** about 12 lines net.
- **Behaviour:** none, as long as the messages and their order stay. Moving mt-update's `rm -rf "$dir"` before the uninstall prints nothing.
- **Tests that pin each branch:**
  - `cases/mt-reboot.sh` `test_happy_every_step_passes_and_one_line_is_recorded`: clean PASS, results line, verdict.
  - `test_sad_a_restart_that_does_not_set_the_alarm_again_fails_rearmed`: uninstall after a FAIL.
  - `test_happy_no_record_leaves_the_results_file_alone`.
  - `test_sad_a_failed_install_stops_before_anything_else`: no uninstall.
  - `cases/mt-update.sh` `test_sad_an_image_without_root_is_blocked_and_nothing_stays_installed` and `test_sad_a_failed_download_is_blocked_before_the_device_changes`: BLOCKED, and `$dir` removed.
- **Note:** no path reaches the "exit 2 with no step" guard today, because `dev_pass device` runs right after `trap finish EXIT`. Keep the guard in the one shared copy.
- **Risk:** low to medium, since this handler removes the app from the emulator. The tests above cover every branch.

**6. One script test repeats another, and the branch it is named for is never tested. This changes one test.**
- **Test:** `test_raging_a_reminder_later_than_the_grace_is_no_pass`, at `scripts/tests/cases/mt-reboot.sh:167-174`.
- **What happens (traced by hand through the fake adb):**
  - The fake's clock moves 40 seconds on each `date +%s`.
  - The posted loop's last look inside the grace is at due+100 seconds, and its next look is at due+140.
  - The reminder planted at due+200 is never seen.
  - So the run fails at `mt-reboot.sh:179` ("no session reminder was posted within 120 seconds"). That is the same branch as `test_sad_no_reminder_posted_fails_posted`; the loose `expect_out "FAIL  posted    "` hides it.
  - `mt-reboot.sh:184` (posted more than 120 seconds late) is reached by no test.
- **Do:**
  - Use `adb_flag notice_when_ms "$((($(due_of 6) + 121) * 1000))"` and keep tick 40.
  - Assert `expect_out "FAIL  posted    the reminder was posted 121 seconds after its time (more than 120)"`.
- **Removes:** 0 lines.
- **Behaviour:** this one test then proves line 184 instead of repeating line 179. No script changes.
- **Check:** my trace is by hand. QA should run this one test, and once more with line 184 removed to see it go red.

## OPTIONAL

**7. One copy of `shown`, `waitForText` and `waitUntilGone`.**
- **Where:** `PlanPickerTest.kt:84-91` and `FilesShareTest.kt:69-76` are identical.
- **Do:** make them `ComposeTestRule` extensions beside `confirmImport` in `e2e/TestPlanFiles.kt`, with the timeout as a parameter. Update the `CLAUDE.md` gotcha that names `PlanPickerTest.shown`.
- **Removes:** about 8 lines. Behaviour: none.
- **Why optional:** the existing device tests each keep a private `waitForText`, and two callers is the threshold.

**8. `DocumentsUi`: one retry-tap helper for its three loops.**
- **Where:** `e2e/DocumentsUi.kt:52-56, 72-76, 78-82` all find something, press it, and wait up to `TAP_WAIT_MS` for a condition, up to `TAPS` times.
- **Do:**
  - Add `private fun pressUntil(target: BySelector, done: SearchCondition<Boolean>, press: (UiObject2) -> Unit) = (1..TAPS).any { device.findObject(target)?.let(press); device.wait(done, TAP_WAIT_MS) }`.
  - Make `PACKAGE` (`:23`) private; nothing outside uses it.
  - Use one `By.pkg(PACKAGE)` value for its four uses.
- **Removes:** about 6 lines.
- **Behaviour:** none; the same selector, action, condition and count.

**9. Asset readers in one place.**
- **Where:** `e2e/DownloadFiles.kt:50-60` adds the third and fourth copies of reading an asset from the test APK and from the app. The others are `PlanImportTest.kt:145-157` and the inline reads in `TrackingFiles.installPlan`. These readers have nothing to do with Downloads.
- **Do:** move `testApkAsset` and `appAsset` to `e2e/TestPlanFiles.kt`, and drop `PlanImportTest`'s private `testApkBytes` and `sampleBytes`.
- **Removes:** about 12 lines. Behaviour: none.
- **Note:** this touches `PlanImportTest`, which is outside this phase's diff.

**10. `restoreSample` in one place.**
- **Where:** `PlanPickerTest.kt:110-118` repeats `PlanImportTest.kt:114-120`.
- **Do:** add `ComposeTestRule.restoreSample()` beside `confirmImport` and use it in both.
- **Removes:** about 6 lines.
- **Behaviour:** none while the app is in front, which it is in both tests.

**11. Use `TrackingFiles` for the app's own files.**
- **Where:** `PlanPickerTest.kt:50, 54, 56-57` and `FilesShareTest.kt:44, 48, 50-51` rebuild `plan/active.json` and `datastore/settings.json`. `TrackingFiles.activePlan` and `.settings` (`TrackingFiles.kt:25, 31`) are those same files.
- **Removes:** about 5 lines per class; with item 1, `PlanPickerTest`'s `context` goes too.
- **Behaviour:** none.
- **Why optional:** the exemplar `PlanImportTest` keeps its own, and "Tracking" reads oddly in import tests. Do not switch to `TrackingFiles.clear()` (item 21).

**12. Use the test's own isolate helper for the expected text. This changes what one test compares against.**
- **Where:** `PlanPickerTest.kt:19, 158` builds the expected "Imported ..." text with the production `isolate`. The other device tests use the test helper `TrackingFiles.iso`.
- **Do:** use `TrackingFiles.iso("Sample Week")`.
- **Removes:** 0 lines.
- **Effect:** the string is the same, and `happy_a_plan_chosen_in_the_picker_...` no longer depends on the function it tests.

**13. `device.sh` functions with one caller.**
- **mt-reboot only:** `dev_epoch` (`:100`), `dev_alarm_ms` (`:137-147`), `dev_reminder_notice` (`:152-167`), about 30 lines.
- **mt-update only:** `dev_root` (`:204`), `dev_has_root` (`:207`), `dev_version_code` (`:210-213`).
- `dev_blocked` and `blocked` become shared once item 5 lands.
- **Do one of these:** move each function into its only caller, or keep them and reword `TESTING.md`'s "is what they share" to "holds their device helpers".
- **Removes:** 0 lines net. Behaviour: none. Lowest value of this list.

**14. One "look until it answers" helper for the two plain loops.**
- **Where:** `mt-reboot.sh:126-131` (40 looks for the alarm) and `mt-update.sh:221-225` (40 looks for the process id) have the same shape.
- **Do:** add `dev_await <tries> <command...>` to the library.
- **Removes:** about 3 lines.
- **Behaviour:** none; neither loop reads the fake's clock.

**15. Merge one happy-path script test into the other.**
- **Where:** fold `test_happy_the_plan_it_seeds_has_its_session_where_the_reminder_is_due` (`cases/mt-reboot.sh:54-67`) into `test_happy_every_step_passes...` (`:23-52`). The latter already runs the same setup and checks that the pushed plan exists.
- **Effect:** the same assertions, with one fewer full run of the script.
- **Removes:** about 5 lines. Behaviour: none.

**16. `mt-update.sh:136-141` calls `release_version` twice per tag.**
- `release_version` prints nothing on success and sets the name and code itself, so one call can both check and read.
- **Keep the order:** read the from-tag's values into a temporary and assign `from_name` only after both tags pass, so the results line still says `from=none` when only `to_tag` is invalid.
- **Also:** in the three `for pair in "$from_tag:$from_name" ...` loops (`:145-147, 157-159, 171-173`), the name is always the tag without its `v`. They can become `for tag in ...; do name=${tag#v}`.
- **Removes:** about 5 lines. Behaviour: none.

**17. Fake adb settings no test uses.**
- **`boot_calls`** (`fakes/adb:17, 106`): no test ever sets it, so make it a fixed 2.
- **The clock start 1797589000** is written in three places (`fakes/adb:127, 132` and `tests/lib.sh:386`), and `due_of` is right only while they agree. Have `adb_setup` write the clock file from `adb_clock_start`.
- **Removes:** about 2 lines. Behaviour: none.

**18. Docs that say the same thing.**
- `MT-001-update-keeps-data.md:8` and `MT-004-reminder-after-a-reboot.md:8` ("Automated now") restate `TESTING.md:96-97` almost word for word, and the script headers say it too.
  - Keep in the manual test files: which steps the script covers, the command, and what a person still does.
  - Point to `TESTING.md` for how it works.
- `TESTING.md:53`: drop the "(90 to 150 until Phase 9.2, which measured ...)" history. The 2026-12-18 callout in spec section 11 and the comment at `NotificationPermissionTest.kt:236-237` already hold it.
- `TESTING.md:98`: replace the list of every failure case with one sentence; the case files are the list, and this copy goes stale with the next test.
- `CLAUDE.md`, the `mt:reboot` gotcha: cut its last sentence (where adb is found, what is refused). It repeats `TESTING.md:95`, and it is a description, not a trap.
- **Accuracy, for the code-review lane to confirm:**
  - The Active list at `TESTING.md:79` still describes MT-001 and MT-005 without `mt:update` or E2E-11 to E2E-13.
  - `TESTING.md:89` "(or until Phase 9.2 automates the part of it an emulator can do)" is now out of date.
- **Removes:** about three long doc lines. Behaviour: none.

## DO-NOT-APPLY

**19. One polling helper for every wait in mt-reboot.**
- The restart loop (`:141-148`), rearmed (`:160-166`) and posted (`:172-178`) stop on different rules:
  - a number of tries
  - the device clock, with `-lt` for rearmed and `-le` for posted
  - a property and the boot id together, with the sleep first
- The fake adb's clock moves on every `date +%s`. A merged loop that changes the order or number of clock reads changes which script tests pass; item 6 shows how tight that is.
- All that risk for about 6 lines.

**20. Sharing item 8's helper with `NotificationPermissionTest`'s deny loop (`:131-135`).** It saves 4 lines, in the class whose test order and permission handling are the most fragile in the suite, and that class is outside this diff.

**21. `TrackingFiles.clear()` in the new tests' `@Before` and `@After`.** It also deletes `progress.json` and `timer.json`, which changes what the tests start from and saves nothing.

**22. Sharing `dev_pick` with the `e2e` step's choice (`scripts/check.sh:422-482`).**
- The policies differ on purpose (item 4).
- `check.sh` is a file the lead must read before every merge.
- The `e2e` choice has no script tests, and the two sides' messages differ.

**23. Sharing `dev_find_file` (`device.sh:172-190`) with `release-verify.sh:20-22`.**
- `release-verify` has no fallback to the repository root, and `cases/release-verify.sh:265` pins how it resolves the path.
- Sharing would either pull the emulator library into the release scripts or change `release-verify`.

**24. Dropping the refusal tests in `cases/mt-update.sh:217-235`.** They also prove that mt-update refuses before its first `gh` call (`expect_no_calls gh`). Removing them weakens coverage of a refusal at that call site.

**25. Polling instead of `sleep "$usage_settle"` (`mt-reboot.sh:135`).**
- `dumpsys` shows the launched state in memory at once, but the restart needs it written to disk.
- There is nothing on the device to poll, so a poll would pass too early (`CLAUDE.md`, mt:reboot gotcha).

**26. A shared install-and-show-the-last-lines helper** for `mt-reboot.sh:98-101` and `mt-update.sh:186-189, 236-239`. It saves about 1 line, and each failure message is different.

**27. Merging `PlanPickerTest` and `FilesShareTest`, or treating the `@After`'s `if (DocumentsUi.isShowing()) device.pressBack()` as a second `cancelPick`.**
- The two classes drive different system apps and flows.
- `@After` must not throw over the test's own failure, which `cancelPick`'s check would do.

## Not over-built

- **`DocumentsUi`** is the one place that touches the system's file screens, and it finds things only by resource id or by the name of the test's own file. That boundary is what `TESTING.md` and the security lane rely on.
- **`DownloadFiles`** works through MediaStore, which is required: a file pushed with `adb push` does not appear in the picker's Recent. The app owns its rows, so deleting them needs no permission.
- **The retry-tap loops** are required because taps on a screen that is still sliding in get dropped (`CLAUDE.md` gotcha).
- **Reused, not copied:** `confirmImport` and `SystemDialogRule`.
- **The fake adb's decoys** each make one of the scripts' filters necessary and tested:
  - another package's REMINDER alarm
  - the app's TIMER_END alarm
  - the app's timers-channel notice with a REMINDER_START extra
  - CR LF line endings in the devices list
- **Script design choices that are justified:**
  - `a_to` reads through a file instead of a pipe (SIGPIPE).
  - Every adb call gets `</dev/null`.
  - The boot is confirmed by the boot id together with `sys.boot_completed`.
  - `--settle` is a fixed wait (item 25).
  - BLOCKED is its own verdict and never a PASS.
  - `release_version` and `release_check_certificate` are reused from `release.sh`, not rewritten.
- **Every flag of both scripts is used,** by the tests or by a message a person follows (`--minutes`, `--settle`). None to drop.
- **`expect_device_untouched`** is one helper used six times.
- **The E2E-06 change** is one constant and its comment.

## For the code-review lane (not simplifications)

- **`waitUntilGone` treats "no node tree" as gone.** In both new classes, when another app is in front, `shown` returns false, so the wait passes at once. Every call today happens with the app in front.
- **`mt-update.sh:231` (`before=$(sums)`) gives an unclear message when `settings.json` is missing.**
  - `settings.json` is read last, so its absence makes `sums` return non-zero.
  - `set -e` then ends the run through the error trap, printing "mt-update: FAIL (5 steps, 0 failed)" with no FAIL line for the step.
  - A missing plan or progress file is caught properly by the line count at `:232`.
  - The run is still a FAIL, never a PASS; only the message is unclear.
