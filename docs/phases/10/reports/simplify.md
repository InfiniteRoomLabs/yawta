# Phase 10 simplification report

Saved by the lead from the returned text, since the harness refused the agent its report file. Unchanged except that non-ASCII characters were replaced.


Scope: `git diff 1f4c9e2..HEAD`, 22 commits and 66 files. This was read-only: nothing was built or run, and no file was changed.

Overall, the phase is not over-built. The app changes are small and stay within the agreed scope. The real duplication is in the emulator scripts, where `mt-backup.sh` copies blocks that `mt-reboot.sh` and `mt-update.sh` already hold, and in a few tests that repeat or prove nothing beyond another test. No proposal touches `MainActivity`, `NotificationAccess`, or `TimerEngine`.

`TrackedInput` (`TrackedFields.kt:255-314`) has about 59 lines of code, against detekt's `LongMethod` threshold of 60. That is why D2 and D3 below are rejected.

## APPLY-RECOMMENDED

**1. `scripts/check.sh:428,443-445,449-450,453` -- drop the copies of the library's results.**
- What it does now: `run_e2e` copies `e2e_serials` into `serials` and `e2e_listed` into `listed`. The refactor removed `listed` from the `local` line, so it now leaks into global scope.
- Change: use `$e2e_serials` and `$e2e_listed` directly, delete both copy lines, and remove `serials` from `local`.
- Effect: about -2 lines. No behaviour change. `cases/e2e-device.sh` `test_corner_the_gate_script_uses_this_choice...` matches `e2e_pick_devices "$adb"`, which stays. Risk: none.

**2. `scripts/mt-backup.sh:244` -- the kept list is written twice in the same script.**
- The `-e plan/active.json -e datastore/progress.json -e datastore/settings.json` list repeats `$kept` from line 64.
- Change: `for path in $kept profileInstalled; do printf '%s\n' "$path"; done >"$work/expected"` then `extra=$(grep -vxFf "$work/expected" "$work/restored" || true)`.
- Effect: +1 line, one fewer copy of the list. The CLAUDE.md gotcha tells a phase that adds a store to update `mt:backup`'s checks, so fewer copies means fewer places to miss.
- No behaviour change: same set, same exact-line match. Tests unchanged: `test_sad_a_file_no_rule_names_that_comes_back_fails_the_restore` and the happy path. Risk: low.

**3. `AboutSection.kt:44,47` -- remove the `versionName` parameter.**
- Nothing passes it: the only caller is `SettingsScreen.kt:135`, and no test calls `AboutSection(...)`.
- Change: `internal fun AboutSection()`, using `BuildConfig.VERSION_NAME` in the `stringResource` call, and drop the `@param`.
- Effect: about -2 lines. No behaviour change. Risk: none.

**4. `NotificationsSection.kt:60` -- make `PermissionButton` `private`.**
- It is used only at line 53 of the same file, and no test references it.
- Effect: 0 lines, file function count unchanged (2). No behaviour change.

**5. `AccessibilityAuditTest.kt:143-150` -- delete `happy_each_destination_opens_from_its_name`.**
- It clicks each label, then asserts that the same clickable label exists. That holds whether or not the destination opened.
- `audit()` already does the same click through `open()` for every destination, in more combinations, and `performClick` fails if the node is missing.
- NavigationLabelsTest's last test is the one that checks a destination's content (Notes shows "Rules").
- Also drop the second `compose.waitForIdle()` at line 84; `open()` already waits.
- Effect: about -9 lines. The test count drops by one, and nothing is proven less.

**6. `SettingsRemindersTest.kt:153-159, 149-150` -- remove a duplicate test and two vacuous assertions.**
- Lines 153-159: `happy_about_is_a_group_of_the_screen_and_the_old_line_that_it_arrives_later_is_gone` is in the wrong class. It repeats `SettingsScreenTest.happy_the_screen_ends_with_about_and_promises_nothing_for_a_later_version`, and `AboutSectionTest.happy_about_shows_the_name_the_version...` covers About again.
- Lines 149-150: these assert the absence of "Notifications are (not) allowed". Both strings were deleted from `strings.xml` in this phase, so they cannot appear.
- Effect: about -9 lines. Tests changed: those two. Neither one could fail.

**7. `ImportSameIdTest.kt:11,126,149` -- use the existing test helper `iso()` (`ComposeTesting.kt:67`) instead of production `isolate()`.**
- Every other dialog test uses `iso()` (ImportDialogsTest, PlanScreenTest, TrackedFieldsTest, and others). ImportSameIdTest is the only one outside `PlanTextTest` that builds its expected text with the production function.
- Effect: 0 lines. It changes what two tests prove: `happy_the_confirmation_says_it_and_names_the_plan_inside_an_isolate` and `raging_a_name_with_a_direction_override_stays_inside_the_apps_own_sentence` would also fail if `isolate` itself stopped isolating. That makes them stronger, not weaker.
- For these inputs, `iso(x) == isolate(x)` (no PDI in them), so both still pass. Risk: low.

**8. `scripts/lib/device.sh` -- one helper for the install block that is now copied four times.**
- The copies: `mt-reboot.sh:88-93`, `mt-update.sh:184-189`, `mt-backup.sh:127-132`, `mt-backup.sh:222-227`. Each is `dev_install ... || { tr ... | tail -n 3; dev_fail <step> "<msg>"; }; installed=1; first_install=$(dev_first_install)`.
- Add `dev_install_or_fail <step> <apk> <detail>` to `device.sh`, holding exactly those lines. Each call site becomes one line, passing its current message.
- Effect: about -11 lines net.
- No behaviour change: same messages and statuses. `cases/mt-reboot.sh:144,398` and `cases/mt-backup.sh:131` assert the messages and still pass. Risk: low.

## OPTIONAL

**9. Move two more `mt-backup.sh` helpers into `device.sh`.**
- `dev_start_app`: `mt-backup.sh:142-151` (`start_app`) is `mt-update.sh:217-227` (`run_app`) without the final sleep. Put one copy in `device.sh` and keep mt-backup's stricter pid pattern. mt-update's `run_app` becomes `dev_start_app && sleep "$usage_run"`.
- `dev_run_as`: `mt-backup.sh:104` (`run_as`), beside `dev_root`, so `mt-reboot.sh:120` can use it too.
- Effect: about -10 lines.
- Behaviour: mt-update would then treat a non-numeric `pidof` answer as "did not start". That is stricter, and only reachable from a broken or hostile device. The fake answers 4242, so no test changes. Risk: low.

**10. `mt-reboot.sh:98-101` and `mt-backup.sh:133-137` -- one version check.**
- The same version-name pattern check and "not one" FAIL appear in both. Add `dev_checked_version <step>` in `device.sh`.
- Effect: about -3 lines. Messages are kept, so the raging tests are unchanged.

**11. `BackupRulesTest.kt:41-45, 143-148, 157-166` -- one XML parse helper.**
- There are three `DocumentBuilderFactory` setups, and only one sets `disallow-doctype-decl`.
- Change: one `private fun root(path: String, namespaces: Boolean = false): Element` with the hardening, used by all three.
- Effect: about -8 lines. No change on the repository's own files.

**12. `UserGuideTest.kt:21,31` and `:79-80,83,86`.**
- Lines 21 and 31: the json-block regex is written twice. Use one `private val`.
- Lines 79-80, 83, 86: the code-side halves (`AppContainer`/`PlanStore` contain the store names) repeat `BackupRulesTest.corner_the_names_in_the_rules_are_the_names_the_code_writes` (lines 177-189), which covers all four names. Keep the "in the guide" half.
- Effect: about -6 lines.
- Test affected: `happy_the_four_files_the_guide_names_are_the_stores_the_code_has` would then tie the guide to the code only through BackupRulesTest.

**13. `NavigationLabelsTest.kt:85-86` -- the 48 dp height check is covered by the audit.**
- `AccessibilityAuditTest` checks every control at 48x48 at the same width, scales, and themes.
- Effect: -2 lines. Test affected: the three `assertLabelsFit` tests (the suite keeps the proof).

**14. `ContrastTest.kt:61-72` -- the outline test cannot fail on its own.**
- Every pair that `happy_every_outline_that_identifies_a_control...` checks at 3:1 (muted/bg, muted/surface, done, ink, and accent on surface) is already checked at 4.5:1 in the text test.
- Effect: about -12 lines if deleted. Keep it only if the lead wants the outline roles named. The Material-roles test (lines 88-89) is not redundant: it checks the `outline` mapping.

**15. `FocusMemory.kt` micro-cleanups.**
- Inline `focusKeyOf` (lines 153-158, one caller at `TrackedFields.kt:95`, no test uses it): about -6 lines.
- Make `wanted` `private var`: the companion's `Saver` can still read it.
- Use `staticCompositionLocalOf`: the provided instance never changes.
- No behaviour change.

**16. Comments and docs that repeat each other or tell history (no code effect).**
- `YawtaApp.kt:63-68`: the NavigationLabel KDoc retells the old `labelMedium` breakage, which the spec section 8 callout and NavigationLabelsTest's KDoc already hold. Trim it to what the label is: about -2 lines.
- `check.sh:407-415` and `:439-441`: they restate the `e2e-device.sh` header twice. Point to the library once: about -6 lines.
- `data_extraction_rules.xml:2-17`: repeats the spec section 6/7 callouts and the new CLAUDE.md gotcha almost verbatim. Keep one sentence and the pointer: about -10 lines. BackupRulesTest ignores comments.
- `CLAUDE.md:226`: the appended sentence repeats the spec section 10 callout and the library header. One clause with the file names is enough.

**17. `docs/user-guide.md:112-114` and `:86-91` -- the guide repeats README.**
- The "Reminders and timers" section repeats README "Timers" and "Session reminders" and ends by pointing there. It is outside the four topics the Phase 10 goal names.
- Lines 86-91 restate README lines 39-42 almost word for word.
- Option: keep one copy of each and link to it.
- Tests: `UserGuideTest`'s required words ("notifications", "restarted") are also at `user-guide.md:106`, so no test changes. See cross-lane note A first.

**18. Device and Robolectric test micro-cleanups.**
- `NumberInputTest.kt:158`: `assertTrue("the keyboard is still shown", keyboardTop() != null)` repeats the `checkNotNull(keyboardTop())` at line 149. -1 line.
- `NumberInputAccessTest.kt:111-113, 146-148`: give `show()` a `state` parameter instead of two inline `setContent` blocks. About -4 lines.

## DO-NOT-APPLY (considered and rejected)

- **D1. Fold `FocusMemory` into `InputText.Saver`.** The lazy list restores an item's saved state when it scrolls back, so a per-input flag would take the focus back on every scroll-back. That is the case the screen-level memory exists to prevent. It would break `NumberInputAccessTest.edge_showing_another_day_and_coming_back_does_not_take_the_focus_back`. `FocusMemory` is three methods and a Saver, so it is not over-built.
- **D2. Compute the input's `problem` once in `TrackedInput` and pass it to `NumberInput`.** That would remove the duplicate refused-or-unsaved mapping at `TrackedFields.kt:356-361` versus `:311-312`, but it adds about 6 lines to `TrackedInput`, which is at 59 of 60 for `LongMethod`. Driving the error lines from it would also show one line where two show today, which is observable.
- **D3. Remove `InputText.focusKey` (`TrackedFields.kt:161,268`).** One way is to build the focus modifier in `TrackedInput` (fails `LongMethod`). The other is to pass `focusKey` to `NumberInput` (six parameters fails `LongParameterList`). The field is the cheapest place.
- **D4. Restore `TrackedInput`'s `locale` parameter.** It was swapped for `focusKey` to stay at five parameters. Bringing it back makes six.
- **D5. One app-absence probe shared by `e2e-device.sh:22-38` and `device.sh:143-152`.**
  - The two guards act differently: e2e skips an emulator that has the app and fails on "cannot tell", while `dev_pick` refuses with a message for each cause.
  - Those messages are asserted at `cases/mt-reboot.sh:370,380`.
  - `device.sh` cannot be sourced by `check.sh`: it sets globals and exits.
  - Keeping the messages needs a probe with several return codes, so the net saving is about 0 lines.
- **D6. Shorten `NotificationsSection`'s `channelOff` to `reminders.permission != timers.permission`.** That changes `SettingsNotificationsTest.edge_the_apps_own_permission_wins_over_the_channel_when_both_are_off`. The section does re-derive what `NotificationAccess.kt:145` encodes. Exposing that flag instead needs a new field through `MainActivity`, which is at 10 of its 11 allowed functions.
- **D7. Drop mt-backup's phone and app-present refusal tests (`cases/mt-backup.sh:89-116`) as repeats of mt-reboot's.** They prove this script's own wiring never touches a phone. They are refusal tests, so they stay.
- **D8. Drop `BackupRulesTest.happy_the_manifest_names_both_rule_files`** because the `build` step now checks both attributes on the merged manifest. The test also holds `allowBackup="true"`, which the build check does not.
- **D9. Drop `readLicence`'s IOException fallback.** A missing asset would then end the screen instead of showing text, which is observable.
- **D10. Shorten `about_licences_summary`** where it overlaps the four licence titles. That is text the user sees.
- **D11. Merge the paired tests in `NumberInputAccessTest`.** The repository keeps one property per test, and merging loses failure diagnosability.
- **D12. Generate `assets/licenses/yawta-mit.txt` from `LICENSE` in Gradle.** That is more build logic than a 21-line copy plus a byte-equality assertion.
- **D13. Move ImportSameIdTest's polling helpers into ImportFlowTest.** ImportFlowTest is 674 lines, near `LargeClass`, and its fixture is private there. Moving it costs about what it saves.
- **D14. Fold NavigationLabelsTest into the audit.** Its `lineCount == 1` check guards `maxLines = 1`, which the audit's overflow check does not catch. The Phase 10 goal also asks for this test.

## What is not over-built

- **Number inputs:** `ErrorLine` (one bring-into-view request and a live region), `imePadding` (one modifier), and `FocusMemory` with its CompositionLocal (plumbing a parameter through the list would hit `LongParameterList` in several functions).
- **Navigation labels:** one composable and three constants. No new style was added to `Type.kt`, and the week strip is untouched apart from `maxOf(cell, MIN_TARGET)`.
- **Contrast:** a token swap from `line` to `muted`, with no new token.
- **Notifications:** `NotificationsSection` replaces two state blocks. `SettingsScreen` lost about 60 lines, and the timers tests moved rather than being copied.
- **Same-id import:** one field and one read.
- **e2e device choice:** moved out of `check.sh` (-31 lines there) so it can be tested.
- **Release workflow:** `release.yml`, 15 lines.
- **Backup rules:** three includes and one exclude per section.
- **Reminder scheduler:** the three new `ReminderSchedulerTest` cases pin the `lastReminder` decision; there is no code change.
- **Licence texts:** shipping them is what Apache 2.0 section 4(a) asks.
- **`mt-backup.sh`:** apart from items 8 to 10, it already uses `device.sh` throughout (exclusive lock, adb path, device pick, install, first install, version, pass/fail/blocked, finish).

## For other lanes (not simplifications)

**A. README is wrong after this phase.**
- `README.md:23` says Settings, Timers shows whether the alerts are allowed.
- `README.md:29` says Settings, Reminders shows whether notifications are allowed.
- Since this phase, that state is only in Settings, Notifications. The user guide's line 114 is correct.

**B. `mt:backup` is missing from the lock messages.**
- `device.sh:5,52,72` and `TESTING.md:97` say "another run of mt:reboot or mt:update", but `mt:backup` takes the same lock.
- Check `cases/mt-update.sh:343` before rewording the message.

**C. `SettingsRemindersTest.happy_the_reminders_group_holds_the_switch_and_the_lead_and_no_notification_state` passes only because the Notifications group is off-screen in the lazy list.**
- With timers ALLOWED and reminders ASK, that group would show "Not allowed" and "Allow notifications" if it were composed.

**D. `NavigationLabelsTest` would still pass with `autoSize` removed, because `maxLines = 1` makes `lineCount` 1 by construction.**
- I expect `AccessibilityAuditTest`'s overflow check (`didExceedMaxLines`) is what would catch it. QA can confirm by deleting `autoSize`.

**E. Not from this phase:** `CLAUDE.md:224-225` are two near-identical gotchas ("a value read from a device is data"), left from Phase 9.2.
