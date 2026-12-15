# Phase 7 (tracked-values-log): implementer report

Branch `phase-7/tracked-values-log`, cut from `main` at `e22f59d` (v0.4.0), draft pull request 9. Work order: `docs/phases/_templates/implementer.md`; contract: `GOAL.md` stage 2.

## Gate

`mise run check > build/impl7-gate.log 2>&1` on the clean, committed tree at `5a917e4`: exit 0, all eight steps (`fmt lint banned test cover build e2e arch`), last line `check.sh: all OK`, 13:31:27 to 13:39:17 UTC (7 minutes 50 seconds; the managed device's snapshot already existed). `git status --porcelain` was empty before and after. This report is the one commit made after that run, and it touches documentation only.

- Unit and Robolectric tests: 522 run, 0 skipped, 0 failed (`app/build/test-results/testDebugUnitTest`, summed over the 39 result files; 420 at the start of the phase, so 102 added).
- Device tests: 9 ran and passed on the managed device `api37` (8 before, plus `TrackedValuesLogTest`); the `e2e` step's own line: "every instrumented test in app/src/androidTest ran and passed (9 tests)".
- Coverage: the gate's two floors passed. Printed: application line coverage 99.33 percent (debug) and 99.17 percent (the domain task's line). The domain report's own counters (`app/build/reports/kover/reportDomain.xml`, totals) are 660 of 669 lines (98.7 percent) and 569 of 586 branches (97.1 percent); I did not work out why the printed domain figure and the XML lines differ.
- Warnings are errors held: the first lint run had eight detekt findings (a function with seven parameters, two classes over the function limit, a long and complex composable, a return count, `YawtaApp` with six parameters, a long test line); each was fixed by restructuring (`StoredPlan`, `TrackedNumbers`, `InputText`, `onRecoveredMessageShown` moved into `PlanActions`), none suppressed.

## What was built, per deliverable

All of stage 2's deliverables are met; the evidence is the test named, and for the device claims, a log line or a screenshot noted under "What the platform did".

1. **Tracked values in the domain** (`domain/progress/TrackedValues.kt`, `DayRecord.kt`, `Tracking.kt`): met. `TrackedValues.shown` is the order of F-20 (`TrackedValuesTest.happy_a_field_shows_its_start_...`, `edge_a_field_with_carry_false_never_shows_an_earlier_value`, `edge_a_field_with_no_start_and_no_history_is_empty`), `writtenOnProgress` is the write rule (`happy_completing_a_set_writes_the_shown_weight_...`, `edge_a_field_with_carry_false_is_never_written_without_an_edit`), `normalized` and `parse` are the range and the typed text (`raging_normalized_refuses_...`, `sad_a_typed_negative_number_text_or_an_exponent_is_refused`, `raging_very_long_text_is_refused_before_it_is_read`, with `1000e2147483647` among the inputs), and the "Last time" line is the first field's `TrackedState.last`. Clearing removes the value and the earlier one shows again (`PlanViewModelTest.happy_clearing_an_input_...`).
2. **The progress store's `values`** (`data/ProgressStore.kt`, `TrackedNumbers.kt`): met. `ProgressValuesStoreTest` (26 tests): round trip in the spec's shape, a file of the last release reads as it is and its counts are untouched, every wrong shape and number dropped one entry at a time with no reset, `1000e2147483647` and its neighbours (dropped, or 0 when next to zero), limits at exactly 250000 values and 24 bytes under 2 MiB, a failed write changes neither the count nor the values. A hostile `values` object neither holds the start nor reaches the screen as text: see the decision on the 200-item limit below.
3. **The fields on the Plan screen** (`ui/plan/TrackedFields.kt`): met. `TrackedFieldsTest` (19 tests): label with unit, start, the "Last time" line (with and without a unit), typing and clearing, refusal of `-5`, `abc`, `1e9`, `100001`, `1.2.3`, `5 5`, a paste of 100000 characters, the steps and their floor, a comma locale (`de-rDE`: shows 27,5, accepts "12,5" and "12.5"), the text surviving a store emission, a scroll away and back, and a rotation (`StateRestorationTester`), both themes at font scale 2.0 on 320 dp with an 80-character label and a 24-character unit, 48 dp targets, and a right-to-left override in a label and a unit.
4. **The Log screen** (`ui/log/`): met. `LogScreenTest` (12 tests, both themes, font scale 2.0, 5000 dates, a date with 200 lines, read-only, empty, loading, an item and a field the plan no longer has). On the device: `TrackedValuesLogTest`, a weight typed on Monday is "Last time" on Tuesday and a line in the Log.
5. **Carried items**: `DayProgress` is a data class over its inputs (`DayProgressTest.happy_two_days_made_from_equal_inputs_are_equal`); the import-keeps-progress test asserts the progress file's bytes across `replace` and `restoreSample` (`PlanViewModelTest.happy_an_import_and_a_restore_keep_the_progress_of_other_plan_ids`); `DayRolloverTest` says where it reads the real clock; one JUnit rule, `StoreScopes` (with a `RuleChain` so the scopes end before the temporary folder goes), now serves `ProgressStoreTest`, `ProgressValuesStoreTest`, `SettingsStoreTest`, and `PlanViewModelTest`. The Phase 6 `corner_a_write_finishes_even_when_its_caller_is_cancelled` did not fail in any of about ten runs, so there was no exception to record.
6. **Tests under the taxonomy tags**: the Appendix B seeds are all there (first-day start, stored value, last earlier value; a set writes the shown weight; `carry: false`; clearing; no start and no history; days newest first; a renamed field key keeps its old values unseen, covered by `ActivityLogTest.edge_a_field_the_plan_no_longer_has_...` and the store tests, which never remove what they cannot show).
7. **Kotlin newer than 2.0**: none used (no `when` guard, no multi-dollar interpolation), so no detekt plant was needed.
8. **Architecture**: no new element; three labels corrected in `docs/architecture/model.c4` (the state store holds tracked values, the UI asks the domain for what a field shows and for the log, the state store keeps only values from 0 to 100000), `mise run arch:gen` output committed with it, `arch` green.
9. **Docs**: `CHANGELOG.md` `[Unreleased]`, `README.md` (a new section), `docs/reference/README.md` (a note on `track`), `TESTING.md`, `CLAUDE.md` (three gotchas), four spec callouts (F-20, F-21, section 6 `values`, section 11 tests). Section 3 is untouched. `docs/progress.md` and `GOAL.md` are not changed: the phase-boundary update and the retarget are the lead's.

Protections shown to bite: I removed three, one at a time, and watched the test for each go red, then restored the line.
- The view model's refusal of a value that is not a number from 0 to 100000 (`(value == null || kept != null) &&` made always true): `raging_a_value_that_is_not_a_number_from_zero_to_the_limit_is_never_sent_to_the_store` failed with seven `null`s reaching the store, which would have erased the stored value for each refused text. (A recording store is why the test can see this: the real store refuses the same values a second time, so a test over the real store could not tell the layer was gone.)
- The store's limit of 200 items a day (`if (kept.size >= ...) break` removed): `raging_a_day_with_far_more_items_than_a_plan_can_have_is_read_up_to_the_limit_and_the_rest_dropped` failed with 80000 kept instead of 200.
- The typed text's refusal of a character that is not a digit or a separator (the branch ignored): `sad_a_typed_negative_number_text_or_an_exponent_is_refused` failed (`-5` read as 5), and two `TrackedFieldsTest` cases with it.
- One I tried that did not bite: removing the bounded range check in `TrackedNumbers.read` left every test green, because `TrackedValues.normalized` refuses the same numbers a second time. It is defence in depth, not a gap; the number tests (`1e400`, `100000.01`, `HUGE`) would fail only if both went.

## Decisions (and why)

- **The range is 0 up to and including 100000**, not "below": a plan's `start` may be 100000, and what is shown must be a value the store keeps. Rounded half up on the decimal text to two decimals. Recorded in the F-20 callout.
- **A day keeps values for at most 200 items of four fields each** (the most a plan may have): not in the goal, found on the device. A valid 1.87 MB file with one day of 124990 items of values (249989 values, inside the value bound) took about 50 seconds to show the Plan screen with the heap at 160 MB of 192 MB; the read now stops after 200 items and four fields and the same file shows the screen in about 3 seconds. A write that would pass the limit is not kept, so the store never writes what it reads differently. This is the real answer to "a hostile `values` object does not hold the start"; the Phase 6 value bound alone does not give it, since two values for each item fit 125000 items under it.
- **The Log is a list of rows** (a date row, then a row for each entry), not a card for each date. First version: a card for each date; on the device the Log spinner stayed for about five seconds with a date of 200 lines (the Phase 5 Notes lesson again). The log state makes a row when the list asks (`LogUiState.Ready.rowAt`, a prefix-sum index and a binary search, one day cached).
- **What the Log says about what the plan lacks**: an item by its stored id with "(no longer in the plan)", "count n", values by key without a unit; a field by its key after the plan's fields. Nothing is guessed, nothing is removed (spec F-21 callout). An item with values and no count says "not marked done".
- **Writes happen on every valid keystroke**, so a rotation or a killed process loses nothing; clearing the text removes the value; refused text writes nothing and the input says so. The consequence is one whole-file write for each keystroke (the file is a few KB in real use; up to 2 MiB in the worst case the limits allow).
- **The label is a text above the input**, not the input's own `label`, which does not wrap and clipped at font scale 2.0.
- **The input's saved text is scoped with `key(date, item id, field key)`**, because `rememberSaveable(key = ...)` is deprecated in Compose UI 1.13.1 and fails under warnings as errors.
- **The earlier-value index is built per field on the first question** (`PlanHistory`), not for the whole plan: my first version indexed every value and would have cost memory in proportion to a hostile file.
- **Detekt restructures** rather than suppressions (see Gate).

## What the platform did differently

All on the managed device's definition (API 37, `dalvik.vm.heapgrowthlimit` 192m), booted read-only from the repository's SDK (`-read-only -no-snapshot-save`), the debug build, files planted with `run-as`; the process was stopped with `adb emu kill` and is gone. Timings were polled with `uiautomator dump` and are good to a few seconds.

- **Decimal keyboard and separator**: the input's `inputType` is 0x2002 (number plus the decimal flag) and its IME action Done. With the app's language de-DE (`cmd locale set-app-locales`), the input showed `27,5` for 27.5; typed `12,5` was stored as 12.5 and typed `7.25` as 7.25. Compose does not filter characters: key events (`input text`) reach the field, so `abc` is shown, refused, and not stored. The soft keyboard itself did not draw in the screenshots of this headless emulator, so what a real number keyboard offers for the separator in a comma locale is INFERRED, not observed; the parser accepts a point, a comma, and the device's own separator for that reason.
- **Rotation**: Compose clears the focus while the window still has it, and the activity then saves its state a second time. My first design reset the text when the focus left; the log (a temporary probe, removed) showed `save abc`, then `focusChanged isFocused=false windowFocused=true`, then `save 20`, and the restored input read 20: the typed text was lost on every rotation. Robolectric's `StateRestorationTester` does not clear the focus, so the unit test passed with the bug. Now the input resets only on the keyboard's Done, and after a rotation the refused text `abc` and its message were still there. The focus itself is not restored by a rotation (`focused="false"` afterwards): the user taps the input again.
- **Scroll**: after the Plan list was scrolled until the field left the screen (the field was not in the accessibility tree) and back, the typed `31` was there and the field still reported focus.
- **A string resource loses its outer spaces**: the Log's separators `"; "` and `", "` came out as `;2 of 3` until they were quoted in `strings.xml`.
- **`rememberSaveable(key = ...)`** is deprecated in Compose UI 1.13.1 (compile error under `-Werror`).
- **The Log at the limit**: the densest legal file (620 days of 200 items each, 1.88 MB, exactly 250000 values with 137 counts) showed the Plan screen in about 3 seconds and the Log in about 3 seconds more, with the Java heap at 101 MB of 192 MB (one `dumpsys meminfo` reading after the Log was open).

## Open points

- The focus is not restored after a rotation (the text is).
- An input whose text was cleared or refused and that is left without Done keeps that text (the earlier value shows as the placeholder) until a store emission changes what is shown or Done is pressed. A refused text such as `-5` stays visible with its message until then.
- Accessibility was not reviewed beyond the Robolectric assertions: the input announces "<label>, <unit>" through its content description (the `uiautomator` dump shows it as a child of the edit text); how TalkBack combines that with the visible label above the input and the field's own text is INFERRED. The Log's rows are plain texts with the date row as a heading. Phase 10's pass should look at both.
- Whole-file write on every keystroke (see Decisions).
- `docs/progress.md` rows for Phase 7 (the four carried rows) are done as listed in item 5 of the deliverables; updating the ledger, the Retarget table, and `GOAL.md` is left to the lead.
- Pull request 9 is a draft; its `check` run is reported in the hand-back.

## Claims a reviewer should distrust

- The 50 second and 3 second figures are one measurement each of one file, polled at about a second; the first included a lot of garbage collection (the heap sat near the limit). They show that the limit helps, not how long a phone takes.
- "Protections bite" is shown for three protections and for the removal of one line each; the other tests (limits, shapes) were not each broken.
- The rotation unit test cannot show the focus-then-save sequence; the device observation is by hand, with a temporary probe that is not in the tree. No device test covers it.
- The font-scale and 48 dp tests run on Robolectric with a synthetic plan; no TalkBack, no real keyboard.
- The memory claim for a hostile `values` object is about the limits (200 items, four fields); a file of many days each at the limit is legal and tested only at the 250000-value bound (the 101 MB reading).
- `TrackedValues.parse` reads any script's decimal digits (`Character.digit`); I tested Arabic-Indic and full-width digits, not every script, and a digit outside the basic plane is refused (a surrogate pair).
- The spec callouts are long single lines by the repository's rule; they hold decisions and observations together and may want splitting by the lead.

## Commits

```
5a917e4 docs(tracked-values-log): record the decisions, the device observations, and the new gotchas
cf2eae3 fix(tracked-values-log): bound a day's values, list the Log by rows, keep typed text on rotation
303e0ec feat(tracked-values-log): show tracked fields on the Plan screen and add the Log screen
1dd5126 feat(tracked-values): add the tracked-value rules, the log model, and the store's values
```

Scratch: `build/impl7/` (screenshots, the dense and hostile progress files, a helper script) and `build/impl7-*.log`, all mine, all under `build/` (gitignored). The emulator I started (process 24232) was stopped with `adb emu kill`; its `emulator -kill ... -sleep 20` helper exits by itself. No timer, notification, permission, manifest change, or new dependency was added, and nothing on GitHub was touched except this branch and pull request 9.
