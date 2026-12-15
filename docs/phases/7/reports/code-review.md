# Phase 7 (tracked-values-log): code-review lane

REQUEST CHANGES

Branch `phase-7/tracked-values-log` at `9767b44`, reviewed as `git diff main...phase-7/tracked-values-log` (commits `b0dcb97`, `1dd5126`, `303e0ec`, `cf2eae3`, `5a917e4`, `9767b44`). Read-only lane: no Gradle, test, build, or gate run. Every claim below comes from reading the code, the tests, and the spec; a claim I could not settle by reading is marked "for QA to run" with the exact check.

## Summary

F-20 is implemented rule by rule as the spec and its Phase 7 callout say, the store's `values` path is bounded and drops bad entries one at a time, the Log matches F-21 and its callout, and a v0.4.0 file reads unchanged. Two findings block: a typed group separator is read as a decimal separator, so "1,000" is stored as 1 (the F-20 callout says a group separator is refused), and the rotation test cannot fail for the rotation bug the implementer found on the device. Finding 3 (writes of one field are not ordered) is advisory only because I could not show it happens; it costs one line to remove and should go into the fix commit.

Verified by reading, no finding:

- What is shown, in order: the stored value, else the earlier value unless `carry: false`, else the normalized `start`, else empty (`domain/progress/TrackedValues.kt:135-139`; `TrackedState.shown`, `Tracking.kt:60-67`).
- What is written on progress: only when the count goes up (`data/ProgressStore.kt:96`, `after <= before` returns before any value is written), only fields that carry (`TrackedValues.kt:153`), only fields the day has none stored for, and in the same `updateData` as the count (`ProgressStore.kt:237`). A test covers each case (`ProgressValuesStoreTest.kt:145-194`, `PlanViewModelTest` `edge_a_field_with_carry_false_is_written_only_by_an_edit`).
- Clearing: the view model sends null, the store removes the key, and an item, day, or plan left empty goes with it (`DayRecord.kt:32-57`, `ProgressStore.kt:101-110`). The earlier value shows again (`PlanViewModelTest` `happy_clearing_...`).
- The range: the decision "0 up to and including 100000" has a callout (spec section 4, F-20 callout of the Phase 7 implementation), matches the schema's `start` maximum of 100000 (`docs/reference/plan.schema.json:475-479`), and holds at every entry point except one boundary difference (finding 8).
- The view model refuses a value that is not a number from 0 to 100000, an item the selected day does not show, and a field the item does not have (`ui/plan/PlanViewModel.kt:256-266`). The recording-store test would fail without the refusal: the real store refuses the same values a second time, which is why it needs the recording store.
- "Last time" uses the first field of the plan and its latest value on a date strictly before the selected day, keyed by plan id, item id, and field key. A new plan id or a renamed first key starts over, and a reordered `track` list moves the line to the new first field. This is consistent with F-20 and the callout.
- The Log lists the active plan id's dates whose record is not empty, newest first (`ActivityLog.kt:98-99`). Rows are made when the list asks for them (`LogUiState.kt:51-57`). `entryCount` equals the number of entries `day()` makes, because V-03 makes item ids unique, so `rowAt` cannot index past a day. It is read-only, and the empty text and the decision on items and fields the plan no longer has are both recorded (F-21 callout).
- The limit of 200 items and four fields uses the same constants on read (`ProgressStore.kt:319-337`, the first ones in file order) and on write (`DayRecord.kt:48-55`), so the store writes nothing it would read back differently. It is recorded in the spec section 6 callout of the Phase 7 implementation. It can drop only data the app never wrote, except in the same-day case of finding 4.
- A v0.4.0 file: v0.4.0 never created `values`, a count-only day reads with the same counts, and it is written back without a `values` member (`ProgressStore.kt:341`, `ProgressValuesStoreTest.kt:237-253`).
- The four Phase 7 rows of `docs/progress.md` (lines 79-82) are done. Every new test name starts with a taxonomy tag. No build file and no coverage exclusion changed. No new architecture element was added, and the three relabels in `docs/architecture/model.c4` are true (finding 11b has one omission).
- The implementer's open point that a refused text stays until Done is acceptable for v1: the error message sits under the text, so the input does not claim a stored value.

## Findings

1. **BLOCKING -- A typed group separator is read as the decimal separator, so "1,000" is stored as 1, and the spec says the opposite.**
   - Evidence:
     - `domain/progress/TrackedValues.kt:120` accepts both `.` and `,` in every locale (`SEPARATORS`), and `:205-208` counts either one as the decimal separator.
     - `parse("1,000", '.')` therefore becomes the digits `1.000` with one separator, passes `:218`, and returns `TypedValue.Valid(1.0)` from `:223-228`.
     - The same happens in de-DE, where the point is the group separator: "1.000" is stored as 1, not 1000.
     - The F-20 callout of the Phase 7 implementation (spec section 4) says "a sign, an exponent, a group separator, a space inside ... is refused whole". The code refuses `1_000` and two separators (`TrackedValuesTest.kt:197`, `:202`), not a single group separator.
     - While the input has the focus it keeps showing "1,000" (`ui/plan/TrackedFields.kt:233-243`; the text is never reconciled before Done). The store, "Last time" on the next day, and the Log say 1. The mismatch is silent, by a factor of 1000.
     - A paste or a hardware keyboard reaches the field, since Compose does not filter characters (the implementer's device note). Fields that run into the thousands are plausible, for example steps or metres; `start` may be up to 100000.
   - Fix, preferred:
     - Pass the device's grouping separator (`DecimalFormatSymbols.getInstance(locale).groupingSeparator`, beside `decimalSeparator` in `ui/NumberText.kt`) into `parse` as a `Char` parameter, so `domain` stays pure.
     - Refuse a text whose only separator is that grouping separator, when it differs from the decimal separator and exactly three digits follow it. In en-US, "1,000" and "12,500" are then refused with the message and "12,5" is still 12.5. In de-DE, "1.000" is refused and "12.5" is still 12.5, which keeps the implementer's reason for accepting both separators.
     - Add both locales to `TrackedValuesTest`, and one case to `TrackedFieldsTest` in `de-rDE`.
   - Fix, minimum: correct the callout to say what the code does, add tests that pin the current behaviour, and record the lead's decision.
   - For QA to run:
     - On the JVM: `TrackedValues.parse("1,000", '.')` returns `Valid(1.0)` today.
     - On the managed device, with the app in en-US: focus the squat input, `adb shell input text 1,000`, then `adb shell run-as com.infiniteroomlabs.yawta cat files/datastore/progress.json`. Expect `"weight":1.0` today.

2. **BLOCKING -- The rotation test passes with the rotation bug it is meant to catch.**
   - Evidence:
     - `TrackedFieldsTest.kt:313-326` (`edge_what_is_typed_survives_a_rotation_even_when_it_is_refused`) uses `StateRestorationTester`.
     - The implementer's report (lines 51 and 70) says this tester does not clear the focus. The real sequence on the device is: focus cleared, then the state saved a second time. A unit test of that kind passed while the first design lost the typed text on every rotation.
     - So the test fails if the `Saver` goes, but not if someone brings back the reset on focus loss, which is the one regression already seen on the device. No device test covers it either.
     - GOAL stage 2 asks that "a protection gets a test that sends the bad input and fails without the protection", and the acceptance asks that the text "survives ... a rotation". The Phase 5 lesson in `GOAL.md` (a test that reads a setting back proves the setting, not the behaviour) is the same trap.
   - Fix:
     - In the test, capture `LocalFocusManager.current` inside `setContent`.
     - After `performTextInput("-7")`, run `compose.runOnIdle { focusManager.clearFocus() }`, then `tester.emulateSavedInstanceStateRestore()`.
     - Assert "-7" and the message as now. Add the same order for a valid text ("33"), so a "reset to shown on blur" variant is caught too.
   - For QA to run:
     - Plant the first design (`Modifier.onFocusChanged { input.focused = it.isFocused; if (!it.isFocused) input.settle(shown) }` in `NumberInput`) and run `TrackedFieldsTest`. Today it stays green; with the changed test it must go red.
     - On the managed device: type `abc` in the squat input, then rotate (`adb shell settings put system accelerometer_rotation 0`, then `adb shell settings put system user_rotation 1`). The UI dump must still show `abc` and the message.

3. **ADVISORY (fix it in the fix commit; BLOCKING if QA reproduces it) -- Two writes to one field may reach the store in the other order, and the input then shows a value that is not stored.**
   - Evidence:
     - Each write runs in its own `scope.async { store.updateData { ... } }` (`data/ProgressStore.kt:220-226`, `:234-239`, `:248`) on the store scope, which uses the multi-threaded `Dispatchers.IO` (`AppContainer.kt:55`).
     - Two `async` calls made in order from the main thread are two tasks on a thread pool, with no guarantee about which one reaches DataStore's write queue first. DataStore serializes writes; it does not order them by call.
     - `setValue` writes an absolute value, so the last one to run wins. The focused input shows the typed text, not the store (`TrackedFields.kt:139-145`), so a lost race is invisible until Done.
     - The device test makes exactly that pair of calls back to back: `performTextClearance()` (writes null) then `performTextInput("42.5")` (`TrackedValuesLogTest.kt:82-83`). A user who backspaces to empty and types again does it more slowly, which narrows the window but does not close it.
     - Phase 6 taps have the same latent issue: circle 1 then circle 2, applied in the other order, ends at 1. With absolute writes the order matters on every edit.
   - Fix, robust: give `DataStoreProgressStore` one `Channel(UNLIMITED)` of write requests, each with a `CompletableDeferred` for its result. One coroutine in the store scope drains it and awaits each `updateData` before the next. Callers `trySend` on their own thread and await their deferred. Call order is then store order, whatever DataStore does inside.
   - Fix, simpler: `scope.async(start = CoroutineStart.UNDISPATCHED)` on the three calls. This is right only if `updateData` hands its message to the write actor before its first suspension. That is my reading of DataStore 1.1 and later, but I could not check it against 1.3.0 here: for QA to confirm from the 1.3.0 sources, which the Phase 6 callout says were read.
   - For QA to run:
     - A Robolectric test over the real stores (`StoreScopes`, `Dispatchers.IO`): 500 rounds of `model.setValue(squat, weight, null); model.setValue(squat, weight, n)` with no wait between the two calls, then await the file. The stored value must be `n` every round.
     - Run `TrackedValuesLogTest` 20 times on the managed device.

4. **ADVISORY -- A write that does not take leaves the input showing a value that is not stored, with no message, and the size limit is now years away for a heavy tracker, not decades.**
   - Evidence: two paths write nothing and tell nobody.
     - (a) `PlanViewModel.kt:296-302` swallows the `IOException` of a write past 2 MiB or 250000 values. For a tap that is fine, because the screen shows the stored count. A tracked input shows its own text (`TrackedFields.kt:139-145`), so the user sees "65" while 60 is stored.
     - (b) `DayRecord.kt:48-55` silently drops a value for a 201st item of a day or a fifth field of an item: no exception, nothing the view model can see. `ProgressValuesStoreTest.kt:398-411` documents it. A user reaches (b) by importing a plan with the same id whose field key is renamed, on a day the item already holds four values.
   - Evidence: the size budget.
     - The Phase 6 callout justified 2 MiB as "about 37 years" at 150 bytes a day of counts.
     - With tracked values, a strength day of the sample plan writes about 380 bytes (its four weights and the walk's two carried fields, counted by hand from the shape the store writes), so 2 MiB is roughly 15 years.
     - A plan that tracks four fields on ten items a day writes about 1 KB a day, which fills 2 MiB in roughly 6 years. After that every write fails as in (a). These figures are INFERRED; for QA to measure with a generated file.
   - Fix:
     - Let the store report "not kept" for (b) as it already does for (a): throw `IOException` from the transform when `withValue` would drop the value.
     - In the view model, turn a failed `setValue` into a state the input shows, for example "Not saved", or settle the text to the shown value with a one-shot message.
     - Add a spec section 6 callout with the revised estimate, and put the 2 MiB decision on the owner's or Phase 10's list in `docs/progress.md`.
   - For QA to run: plant the file of `ProgressValuesStoreTest.sad_a_value_write_that_would_take_the_file_past_the_size_limit_...` (24 bytes under 2 MiB) on the managed device and type `65` into the walk's speed input. Expect today: the input keeps `65`, no message appears, and `progress.json` is unchanged.

5. **ADVISORY -- The Appendix B seed "a plan import that renames a field key keeps the old values in the store without showing them" has no test, and the docs disagree on whether old values are shown.**
   - Evidence:
     - The implementer's report (line 23) cites `ActivityLogTest.kt:117-134` and the store tests. That test shows the old key's value in the Log, which is the opposite of "without showing them", and no test imports a plan whose key is renamed.
     - `docs/reference/README.md:16` says the old values stay "unseen". The F-21 callout shows them in the Log by key. The Appendix B seed (spec line 709) says "without showing them".
   - Fix:
     - Add a test in `PlanViewModelTest`: store `weight` 27.5 on Monday, then `store.replace` a plan with the same id whose squat field key is `load`.
     - Assert that Wednesday's `load` shows the start of 20, not 27.5, with "no earlier" as its last time; that the file still holds `"weight":27.5`; and that the Log row names `weight 27.5` by key.
     - Reword the reference README: "not shown on the Plan screen; the Log names them by their key".
     - Add one sentence to the F-21 callout saying it supersedes "without showing them" for the Log.

6. **ADVISORY -- `domain.progress` now depends on `java.time`, which the spec section 9 table does not allow, and there is no callout.**
   - Evidence:
     - `TrackedValues.kt:9`, `Tracking.kt:7`, and `ActivityLog.kt:6` import `java.time.LocalDate`.
     - The table (spec line 289) lets `domain.progress` depend on `domain.plan` only, and names `java.time` only for `domain.schedule`. The Phase 6 callout (spec line 305) says `domain.progress` "depends on `domain.plan` only, as the table says".
     - The domain import test checks `android.*` and `androidx.*` only, so it cannot catch this.
   - Fix: add a section 9 callout saying that `LocalDate` keys the tracked history and the log, or add `java.time` to the table row in the same commit.

7. **ADVISORY (for QA to measure) -- The cost per keystroke and of the densest valid plan were not measured.**
   - (a) The index is rebuilt on the main thread for every emission.
     - Every store emission is a new `StoredProgress`, so its `PlanHistory` and the per-field index are built again (`ProgressStore.kt:52`, `:131-136`). The "index built on first question" saves nothing across keystrokes.
     - The build runs in the state `combine` on `viewModelScope`, which is the main thread (`PlanViewModel.kt:160-167`). Each pass costs the tracked fields of the week times the dates of the plan.
     - Each valid keystroke also writes the whole file, up to 2 MiB.
   - (b) A block is one lazy item (`PlanScreen.kt:92`). A valid plan with one block of 200 items, each with four fields that have a step, composes 800 `OutlinedTextField`s and 1600 buttons as one item. That is the shape that took about five seconds for the Log's 200 lines before they became rows.
   - (c) The Log caches one day (`LogUiState.kt:48`, `:59-60`), and counts are not capped per day (a Phase 6 decision). A date holding the Phase 6 densest counts file (one day of 233010 items) therefore builds and sorts 233010 entries on the main thread when its first row is asked for.
   - For QA to run, on the managed device:
     - With the densest values file and a plan of one block of 200 items with four stepped fields: time the Plan screen's first frame, a day switch, and ten keystrokes in one input (`dumpsys gfxinfo`, or uiautomator polling as before).
     - Open the Log with the Phase 6 densest counts file.
   - Fix, if slow:
     - Make each item row a lazy item, as the Log's rows are.
     - Build one index per emission in a single walk over the values of the items in the week, or move the state `combine` off the main thread (`flowOn(Dispatchers.Default)` before `stateIn`).
     - Cache `LogDay` per date.

8. **ADVISORY -- The range is applied by three rules.**
   - Evidence:
     - The store's read checks `number > 100000` before rounding (`data/TrackedNumbers.kt:28`), so a stored `100000.004` is dropped.
     - Typed "100000.004" rounds first and is kept as 100000 (`TrackedValues.kt:226-227`), and so is the same value sent by the view model or written by the store (`TrackedValues.kt:123-128`).
     - It is harmless for files the app writes, which never hold more than two decimals, but one range now has three readings.
   - Fix: in `TrackedNumbers.read`, refuse a negative sign and anything above `MAX + 1` (as `normalized` does), then return `TrackedValues.normalized(number.toDouble())`. The bound still keeps huge numbers from reaching `toDouble`, and every path then rounds before it compares.

9. **ADVISORY -- The Log's item order can differ from the Plan screen's.**
   - Evidence:
     - `ActivityLog.kt:91` orders known items by the plan's `blocks` object.
     - The Plan screen renders blocks in the day type's order (F-05). A plan whose day type lists `["cooldown", "strength"]` while `blocks` lists `strength` first shows cooldown first on the Plan screen and last in that date's Log lines.
     - The F-21 callout says "in the plan's order" without saying which.
   - Fix: order a date's known items by the day type its weekday has in the active plan (`plan.week`), then the plan's other items in `blocks` order. Or state in the F-21 callout that the `blocks` order is meant.

10. **ADVISORY -- "No earlier session is logged." can be untrue on screen.**
    - Evidence: `strings.xml:89`, `TrackedFields.kt:93-95`. The line shows whenever the first field has no earlier value. That includes a first field with no `start` that was never typed, and a renamed first key, while the Log lists earlier sessions of the same item. F-20 words it this way, so the implementer followed the spec.
    - Fix: "No earlier value is logged." with a callout, or carry it to Phase 10's pass.

11. **ADVISORY -- Smaller points.**
    - (a) The step glyphs `"-"` and `"+"` are literals (`TrackedFields.kt:195`, `:208`). Spec section 8 says every UI string is a resource; move them to `strings.xml`.
    - (b) `docs/architecture/model.c4:52` (`yawta.stateStore -> yawta.domain`) does not say that the store applies the F-20 write rule through the domain (`StoredProgress.withProgress` -> `TrackedValues.writtenOnProgress`, `ProgressStore.kt:97`). The label is incomplete, not untrue: optional.
    - (c) Test smells:
      - `ProgressValuesStoreTest.kt:228-233` asserts `assertNull(... ?.takeIf { it.value != 99.0 })`, which also passes when the other plan's history leaks 99.0. The 99.0 is stored on Wednesday itself, so `lastBefore(WEDNESDAY)` is null either way and the assertion tests nothing. Assert `stored.history(PLAN).storedOn(WEDNESDAY)` has no `99.0`, and `stored.history("other-plan").storedOn(WEDNESDAY)` has it.
      - `PlanViewModelTest` `sad_a_value_for_a_day_the_screen_does_not_show_is_not_stored` sends an item the selected day does not show, not another day. Rename it, or add the other-day case: `selectDay` cannot reach a date outside the week, so the test needs a stale `Ready`.
      - `TrackedFieldsTest.kt:224` repeats the class's `@Config`.

## What QA should run (summary)

- Finding 1: the JVM `parse("1,000", '.')` check, and "1,000" typed on the managed device in en-US.
- Finding 2: plant the reset-on-blur design and run `TrackedFieldsTest` before and after the test change; rotate on the device with `abc` typed.
- Finding 3: the 500-round Robolectric loop, and 20 runs of `TrackedValuesLogTest`.
- Finding 4: a value typed with the near-2-MiB file planted on the device.
- Finding 7: the Plan screen with a 200-item, four-field plan, and the Log with the Phase 6 densest counts file, both timed on the managed device.
- The GOAL's own checks are unaffected by this lane: `1000e2147483647` and the files at the limit, on the device and the JVM.
