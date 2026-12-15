# Phase 7 (tracked-values-log): simplification lane report

Branch `phase-7/tracked-values-log` at `9767b44`, diff `git diff main...phase-7/tracked-values-log` (46 files, +3876 -178). Work order: `docs/phases/_templates/simplify.md`. Read-only: git, grep, and reading only. Nothing was built or run, so every "goes red" below is from reading the code, and QA should confirm it.

Read: `CLAUDE.md`, `GOAL.md` stage 2, `docs/phases/7/reports/implementer.md`, the spec callouts this phase added (F-20, F-21, section 6 `values`, section 11 tests), all new and changed main code (`domain/progress/TrackedValues.kt`, `DayRecord.kt`, `ActivityLog.kt`, `Tracking.kt`, `data/ProgressStore.kt`, `TrackedNumbers.kt`, `StoreFiles.kt`, `ui/NumberText.kt`, `ui/plan/TrackedFields.kt`, `ItemControls.kt`, `PlanScreen.kt`, `PlanViewModel.kt`, `ui/log/`, `YawtaApp.kt`, `MainActivity.kt`, `Destination.kt`, `strings.xml`), every new and changed test (including `StoreScopes`, `ValuesFiles`, the device test), and the Phase 5 and 6 code next to it for consistency (`NotesScreen.kt`, `JsonNumbers.kt`, `PlanText.kt`, `ProgressStoreTest`, `TrackingTest`, `ProcessDeathTest`).

## Summary

27 findings: 10 APPLY-RECOMMENDED, 8 OPTIONAL, 9 DO-NOT-APPLY. Of the APPLY-RECOMMENDED ones, two are small main-code changes (3, 4), one is a doc comment plus a test row (2), six are test-only (5 to 10), and one is docs (11). None of them changes what a screen shows, a stored format, or a public signature.

Answers to the questions in the brief:

- **The range check in `TrackedNumbers.read`** is neither dead code nor only a duplicate. It has two halves. The lower half (`signum() < 0`) is a protection that a test already enforces: `-1000e-2147483647` becomes `-0.0` as a double, and `normalized` keeps that as 0. The upper half (`> MAX`) is the only code that drops a file value in (100000, 100000.005); `normalized` would round it onto 100000. No test covers that band, which is why removing it left everything green. The data layer owns the rule for the written decimal (spec section 6 callout), and the domain owns the rule for doubles already in memory. Keep both halves, give the upper half a test, and say why in one comment (findings 1, 2).
- **Value formatting** is written once: `numberText` serves the input, "Last time", and the Log. The precision is written twice, though (`DECIMALS` in `NumberText.kt` and in `TrackedValues`), which is finding 4.
- **State held in two places** (`InputText.text`, `lastShown`, `focused`) is justified. Each piece fixes a failure the device showed (finding 23).
- **The view model's `normalized` call** is not the domain rule restated. It is a second protection with a different job: a refused value must not reach the store as `null`, because `null` would erase the stored value. It stays. Its reason is not written down anywhere, and finding 12 fixes that.
- **Log rows vs Notes items**: these are two patterns. The Notes screen uses the LazyListScope DSL. The Log builds its own prefix-sum index and binary search over one flat `items(count)`. The DSL would serve the Log too (finding 13). That change is OPTIONAL and best left to a later phase, because the device timings were measured on the current shape.
- **Repeated fixtures**: the file at the value bound is built twice, `idOf` exists twice, there are three fakes of `TrackedHistory`, and the device test's `see` helper now has three copies. The `StoreScopes` refactor left 14 unused imports in three test files, and nothing in the gate flagged them.
- **Dead code**: `ValuesFiles.values()` and its `itemsPerDay` parameter are dead. `ProgressStore.updateCount` is no longer called by production code (DO-NOT-APPLY this round, because it is a public interface method).
- **Stale docs**: `docs/reference/README.md` says a renamed field's old values stay "unseen", but this phase's Log shows them. The `PillShape` KDoc also no longer matches its uses.

## Findings

### 1. DO-NOT-APPLY -- remove the range check in `TrackedNumbers.read`

`app/src/main/kotlin/com/infiniteroomlabs/yawta/data/TrackedNumbers.kt:28` (`number.signum() < 0 || number > MAX -> null`).

The implementer reported that removing it "left every test green". By my reading, that holds only for the upper half:

- **Lower half, `signum() < 0`.** `JsonNumbers.numberOf` reads `-1000e-2147483647` as `-1e-400`. Its `toDouble()` is `-0.0`. `normalized(-0.0)` passes `it >= MIN`, because IEEE comparison treats -0.0 as equal to 0.0, so it returns 0.0. Without this half, the value under key `d` in `raging_a_number_with_a_huge_exponent_is_dropped_or_read_as_zero_without_a_reset` (`ProgressValuesStoreTest.kt:336`, file text at :340) would be kept as 0.0, and that test would go red. The spec section 6 callout says "`-1000e2147483647` and any other negative number are dropped". This half is what makes that sentence true.
- **Upper half, `> MAX`.** Without it, a file value in (100000, 100000.005) would round onto 100000 and be kept. `TrackedValuesTest.kt:134` pins exactly that for `normalized(100000.004)`. Today the store drops it, and the spec callout says a value is kept "only when it is a finite number from 0 to 100000". No test sends a number in that band. The three inputs the implementer named (`1e400`, `100000.01`, `HUGE`) are refused by `normalized` as well, which is why everything stayed green.
- **Which layer owns what.** The data layer owns the rule for the decimal as it is written in the file: the range is checked on the `BigDecimal`, and rounding is delegated. The domain owns rounding and the range of a double already in memory, whether typed, stepped, a plan's `start`, or a view-model or store write. The two rules agree everywhere except the two bands above, and in both bands the decimal check is what matches the spec. Removing either half changes what a planted file shows. That is a behaviour change, not a simplification, and the lower half is a tested protection.

### 2. APPLY-RECOMMENDED -- make the upper half of that check a tested rule, and say why it exists

- `TrackedNumbers.kt:13-20` (KDoc of `read`): add one sentence, for example: "The range is checked on the decimal before it becomes a double: `-1e-400` would become `-0.0` and `100000.004` would round onto the limit, and neither is a number from 0 to 100000 as written (spec section 6)." This keeps the next reviewer from removing the check as a duplicate.
- `ProgressValuesStoreTest.kt:302-323` (the number table of `raging_numbers_that_are_not_finite_or_not_numbers_are_dropped_and_the_others_are_kept`): add `"100000.004" to null`. It passes today and should fail without `|| number > MAX`. Optionally add `"-1e-400" to null` as a direct case for the lower half (today it is covered only through the saturated `d` case).
- This is a test addition, not a simplification. It is here because the brief says to refuse a removal that weakens a protection, and today half of this protection has no test. Lines: +1 table row, +2 KDoc lines. Risk: none.
- **QA (cheap):** add the row, then run `mise run gradle -- :app:testDebugUnitTest --tests 'com.infiniteroomlabs.yawta.data.ProgressValuesStoreTest' > build/qa7-values.log 2>&1` three times: as is, with `|| number > MAX` deleted (the new row should go red), and with `number.signum() < 0 ||` deleted (key `d` should go red). Restore the line after each run.

### 3. APPLY-RECOMMENDED -- one store number reader for counts and tracked values

`StoreFiles.kt:157-160` (inside `wholeNumber`) and `TrackedNumbers.kt:22-25` contain the same three lines:

```kotlin
(element as? JsonPrimitive)
    ?.takeIf { !it.isString && it.content.length <= StoreFiles.MAX_NUMBER_CHARS }
    ?.let { JsonNumbers.numberOf(it) }
```

Extract them as a top-level `internal fun storeDecimalOf(element: JsonElement?): BigDecimal?` in `StoreFiles.kt`, moving the RFC 8259 and exponent comment from `wholeNumber` onto it. Then `wholeNumber` and `TrackedNumbers.read` each start with `val number = storeDecimalOf(element)`.

- **Why top-level:** the `StoreFiles` object already has 10 functions, and detekt's `TooManyFunctions` flags 11 (`CLAUDE.md`). The file has 4 top-level functions.
- **Gain:** GOAL stage 2 asks for values "read by the same bounded number rule as counts", and this makes that rule one function, so a later change to the store's number rule cannot diverge between counts and values. About 4 lines saved.
- **Behaviour:** identical. The same filter runs on the same element in both callers.
- **Leave the string and length filter alone,** even though `JsonNumbers.numberOf` checks both again (`literalOf` drops strings, and `PlanRules.MAX_NUMBER_LENGTH` is also 40). It is the store's own bound and holds even if the plan's constant changes.
- **Risk:** low.
- **QA (cheap):** `mise run gradle -- detekt`, then `:app:testDebugUnitTest --tests '*ProgressStoreTest' --tests '*ProgressValuesStoreTest' --tests '*SettingsStoreTest'`.

### 4. APPLY-RECOMMENDED -- the shown precision and the kept precision are two constants

`app/src/main/kotlin/com/infiniteroomlabs/yawta/ui/NumberText.kt:21` and `:41` (`private const val DECIMALS = 2`) duplicate `TrackedValues.DECIMALS` (`domain/progress/TrackedValues.kt:100`). `numberText` is used only for tracked values (`TrackedFields.kt:100, 108, 175, 184`; `LogScreen.kt:165`).

Change it to `maximumFractionDigits = TrackedValues.DECIMALS` and delete the private constant. Same value, one rule, and what is shown can no longer drift from what is kept. Lines: -1. Risk: none. **QA:** compile, plus `TrackedFieldsTest` and `LogScreenTest`.

### 5. APPLY-RECOMMENDED -- 14 unused imports left by the `StoreScopes` refactor

Moving scope handling into `StoreScopes` left these imports with no use. In each case the import line is the only occurrence of the name in the file at HEAD, while on `main` the name was also used:

- `app/src/test/kotlin/com/infiniteroomlabs/yawta/data/SettingsStoreTest.kt:4, 5, 6, 7, 10, 14`: `CoroutineScope`, `Dispatchers`, `SupervisorJob`, `cancelAndJoin`, `job`, `org.junit.After`.
- `app/src/test/kotlin/com/infiniteroomlabs/yawta/data/ProgressStoreTest.kt:7, 18`: `SupervisorJob`, `org.junit.After`.
- `app/src/test/kotlin/com/infiniteroomlabs/yawta/ui/plan/PlanViewModelTest.kt:32, 34, 35, 38, 39, 40`: `CoroutineScope`, `SupervisorJob`, `cancelAndJoin`, `job`, `runBlocking`, `org.junit.After`.

Delete them. There is no behaviour change, and this was the cleanup the refactor meant to finish. Note that the gate passed with these imports present, so no gate step catches an unused import: neither ktlint as configured nor detekt's defaults. Enabling detekt `style > UnusedImports` would be a gate change, so it belongs on the lead's "Proposed" list, not in this fix round. **QA (cheap):** delete them, then run `mise run gradle -- ktlintCheck detekt` and the three test classes.

### 6. APPLY-RECOMMENDED -- dead and speculative parts of `ValuesFiles`

`app/src/test/kotlin/com/infiniteroomlabs/yawta/data/ValuesFiles.kt`:

- `values(days, itemsPerDay)` (:52-56) has no caller anywhere in `app/src`.
- The `itemsPerDay` parameter of `text` (:41) is never passed.

Delete both, and use `TrackedValues.MAX_ITEMS_PER_DAY` in place of the literal 200 inside `text`. Keep the formula in the KDoc. About 7 lines saved. Risk: none (test-only, same output). **QA:** the two store test classes.

### 7. APPLY-RECOMMENDED -- the file at the value bound is built twice

- `ProgressStoreTest.kt:371-376` plants `ValuesFiles.text(days = 620, fillers = List(137) { ValuesFiles.idOf(it) })` with literal numbers and no check that the file really holds exactly 250000 values.
- `ProgressValuesStoreTest.kt:441-448` builds the same file as `valuesFileAtTheBound()`, with that check, and with the constants at :519-521.

Move `valuesFileAtTheBound()`, its exactness assertion, `DAYS_AT_THE_VALUE_BOUND` and `FILLERS_AT_THE_VALUE_BOUND` into `ValuesFiles` (for example `ValuesFiles.atTheValueBound()`), and call it from both tests. The magic numbers go, and the Phase 6 test gains the exactness check, so it gets stronger. About 6 lines saved. Risk: low. **QA:** the two store test classes.

### 8. APPLY-RECOMMENDED -- `ProgressStoreTest` keeps its own copy of `ValuesFiles.idOf`

`ProgressStoreTest.kt:305-314`, together with `ID_ALPHABET` (:504) and `ID_CHARS` (:499), produces exactly the strings of `ValuesFiles.idOf` (`ValuesFiles.kt:18-31`). Line 346 builds `"a".repeat(FILLER_ID_CHARS - ID_CHARS) + idOf(index)` by hand, which is `ValuesFiles.idOf(index, FILLER_ID_CHARS)`.

Use `ValuesFiles.idOf` at :281 and :346, then delete the private function and both constants. The strings are identical, so the planted files are byte for byte the same. About 12 lines saved. Risk: none. **QA:** `ProgressStoreTest`.

### 9. APPLY-RECOMMENDED -- a convoluted assertion

`ProgressValuesStoreTest.kt:228-233`:

```kotlin
assertNull(stored.history("other-plan").lastBefore(WEDNESDAY, ...)?.takeIf { it.value != 99.0 })
```

The 99.0 is stored on WEDNESDAY itself, and `lastBefore` looks only at strictly earlier dates, so the `takeIf` can never matter.

Replace it with `assertNull(stored.history("other-plan").lastBefore(WEDNESDAY, "goblet-squat", "weight"))`. To show that the other plan's value really is there, add `assertEquals(mapOf("goblet-squat" to mapOf("weight" to 99.0)), stored.history("other-plan").storedOn(WEDNESDAY))`. The test gets stronger and clearer, and the formatter's wrap of `it.value !=` / `99.0` goes away. Risk: none.

### 10. APPLY-RECOMMENDED -- a repeated annotation

`TrackedFieldsTest.kt:224` `@Config(qualifiers = "w411dp-h3000dp")` repeats the class's own `@Config` (:58). Delete it. Robolectric applies the same qualifiers either way. Lines: -1. Risk: none.

### 11. APPLY-RECOMMENDED -- stale docs

- **`docs/reference/README.md:16`** says that renaming a field's `key` "keeps the old values in the progress store, unseen". This phase's Log shows them: by key, without a unit, after the plan's fields (spec F-21 callout, `ActivityLogTest.edge_a_field_the_plan_no_longer_has_is_shown_by_its_key_after_the_plan_s_fields`, `LogScreenTest.edge_an_item_and_a_field_the_plan_no_longer_has_are_named_by_what_is_stored`). Make it: "unseen on the Plan screen; the Log lists them by their old key, without a unit". The Appendix B seed in the spec (section 11, "keeps the old values in the store without showing them") has the same gap. That is for the lead to note in the section 11 callout if wanted.
- **`app/src/main/kotlin/com/infiniteroomlabs/yawta/ui/plan/ItemControls.kt:238`**: the KDoc reads "The sets option buttons' shape". This phase made `PillShape` internal so the step buttons could use it too (`TrackedFields.kt:272`). Make it "The pill shape of the sets option and step buttons".

Docs only. Risk: none.

### 12. OPTIONAL -- write `PlanViewModel.setValue` in the shape of `StoredProgress.withValue`, with its reason

`app/src/main/kotlin/com/infiniteroomlabs/yawta/ui/plan/PlanViewModel.kt:251-267` evaluates `ready != null` twice and folds four conditions into one boolean. Nowhere does it say why a refused value must not be sent. After:

```kotlin
val ready = state.value as? PlanUiState.Ready ?: return
// A value the store would not keep stops here: sent as null, it would erase the stored value.
val kept = value?.let { TrackedValues.normalized(it) ?: return }
if (item in ready.selectedDay.items && field in item.track) {
    val date = ready.selected
    viewModelScope.launch { written { progress.setValue(ready.plan.id, date, item.id, field.key, kept) } }
}
```

- **Behaviour:** the same for every input. `in` is the same `equals` as `any { it == ... }`.
- **Gain:** about 5 lines, and the only protection the implementer showed biting in the view model gets its reason next to it.
- **detekt:** the function has two returns, which is `ReturnCount`'s limit. An unlabeled `return` inside `let` counts toward it. Do not add a member helper for "the day shows the item": `PlanViewModel` has 10 functions, and an eleventh would trip `TooManyFunctions`.
- **QA (cheap):** `raging_a_value_that_is_not_a_number_from_zero_to_the_limit_is_never_sent_to_the_store` must stay green, and must go red with `?: return` deleted. Then run `mise run gradle -- detekt`.

### 13. OPTIONAL (later phase) -- the Log's row index re-implements what the lazy-list DSL already does

`app/src/main/kotlin/com/infiniteroomlabs/yawta/ui/log/LogUiState.kt:36-60` keeps:

- a prefix-sum `IntArray` (`starts`) and `rowCount`,
- `rowAt`, which uses `Arrays.binarySearch`,
- a one-day cache,
- a `LogRow` sum type (:64-83).

`LogScreen.kt:84` feeds all of it through one unkeyed `items(state.rowCount)`. The Phase 5 Notes screen (`NotesScreen.kt:67-72`) solves the same problem, many small items under headings, with the DSL instead: one `item` for each heading and an `items(...)` per group. LazyList's own interval list already does the offset lookup by binary search.

The Log fits that shape:

```kotlin
state.dates.forEach { date ->
    item { DateRow(date) }
    items(state.entryCount(date)) { index -> EntryRow(state.entry(date, index)) }
}
```

Here `entryCount` and `entry` keep the one-day cache. This removes `starts`, `rowCount`, `rowAt`, and `LogRow` (about 30 lines, plus a sum type), and leaves one lazy-list pattern in the app.

- **Behaviour:** the same rows, in the same order, composed one at a time. Stay unkeyed to keep scroll behaviour identical; adding keys would be a change.
- **Tests:** `LogScreenTest.kt:186, 200` and `PlanViewModelTest.kt:614-618` would use `entryCount` and `entry` instead of `rowCount` and `rowAt`, with no loss of strength.
- **Why not now:** the device timings in the F-21 callout (5000 dates, a date with 200 lines, the densest file) were measured on the current shape. The JVM tests are cheap to rerun, but the device re-measure is not. I recommend leaving it for a phase that touches the Log anyway.

### 14. OPTIONAL -- three fakes of `TrackedHistory`, one of them inconsistent

- `TrackedValuesTest.kt:25-42` (`Values`, one item and one field)
- `DayProgressTest.kt:147-158` (anonymous)
- `TrackedFieldsTest.kt:75-92` (`history`, triples of date, `item/key`, value: the general form)

Put one fake in the test source set (for example `domain/progress/FakeHistory.kt`) and use it in all three. About 25 lines saved.

The `DayProgressTest` fake stores 25 on Wednesday but answers `lastBefore(Thursday)` with Monday's 22.5, a history no store can produce. With the shared fake, `happy_a_later_day_shows_the_earlier_value_and_equal_inputs_give_equal_tracked_fields` (:183-192) would expect Wednesday's 25.0. The test is just as strong and the fixture becomes possible. Risk: low. **QA:** the three classes.

### 15. OPTIONAL -- `values` and `numbersOf` are one loop written twice

`app/src/main/kotlin/com/infiniteroomlabs/yawta/data/ProgressStore.kt:319-337`: both walk an object's members up to a limit, keep slug keys only, and keep a non-null reading. A private generic does both:

```kotlin
bounded(element, MAX_ITEMS_PER_DAY) { bounded(it, MAX_FIELDS_PER_ITEM, TrackedNumbers::read).ifEmpty { null } }
```

Here `bounded(element, limit, read)` holds the one loop. Both limits stay visible at the call. About 7 lines saved, and the iteration, the `break`, the slug check, and the non-empty rule are unchanged.

- **Risk:** low. The 200-item and four-field limits each have a test (`raging_a_day_with_far_more_items_...`, `raging_an_item_with_more_fields_...`).
- **QA:** re-plant the removal of each `break` and watch its test go red.

### 16. OPTIONAL -- small UI tidies

- **`TrackedFields.kt:282-292`:** `fieldLabel` and `fieldDescription` differ only in the resource id. Merge them into one `fieldText(field, @StringRes withUnit: Int)`. About 5 lines.
- **`TrackedFields.kt:84-115`:** `LastTime` formats the number and the date in two branches. Format them once, then pick the resource with `unit?.let { ... } ?: ...` as `LogScreen.valueText` (:160-169) does. About 8 lines.
- **`LogScreen.kt:152-156`:** `listOf(values, progress).filter { it.isNotEmpty() }.joinToString(...)` filters a list in which only `values` can ever be empty. Write `if (values.isEmpty()) progress else values + separator + progress`. About 3 lines.

All three produce the same strings, and `TrackedFieldsTest` and `LogScreenTest` assert those exact strings (with and without a unit, with isolates). Risk: low.

### 17. OPTIONAL -- repeated waits and steps in the tests

- **`PlanViewModelTest.kt:734-743`:** `awaitLog` is `await` (:115-127) over another StateFlow. Make one generic wait.
- **`PlanViewModelTest.kt:579-651`:** `selectDay(d)` followed by `await("... selected") { it.selected == d }` appears 8 times in the new tests. Add a `select(d)` test helper (a test-class function, so no detekt limit applies).
- **`TrackedValuesLogTest.kt:51-59`:** `see` and `seeInLog` differ only in the list tag. Make one `see(matcher, tag = PLAN_LIST_TAG)`. The same `see` also lives in `TrackingTest.kt:55-58` and `ProcessDeathTest.kt:49-52`, so one shared androidTest helper would serve three classes.

About 25 lines in all. The device change costs an `e2e` run, which QA runs anyway.

### 18. OPTIONAL -- the size-limit filler loop is written twice

`ProgressStoreTest.kt:337-352` and `ProgressValuesStoreTest.kt:464-478` both fill a file to just under 2 MiB with forty-character count ids, then one last shorter id. A `ValuesFiles.fillers(bytes, idChars = 40)` would serve both, with each test keeping its own length assertion. It is fiddly: one appends with a leading comma, the other joins. It is only worth doing together with findings 7 and 8. About 8 lines.

### 19. OPTIONAL -- where the locale helpers live

- `currentLocale()` sits in `ui/plan/PlanScreen.kt:260`, and the Log package now imports it from there (`LogScreen.kt:33`).
- `ui/NumberText.kt` also holds `dateText` and `shortDateText`.

Moving `currentLocale` into that file and renaming it (for example `LocaleText.kt`) would be a pure move with no behaviour change. Value is low.

A comment that was already stale before this phase: `Destination.kt:26` calls Settings "a placeholder in this version", but it has had the plan section since Phase 5.

### 20. DO-NOT-APPLY -- drop the view model's or the store's `normalized` call

`PlanViewModel.kt:257` and `ProgressStore.kt:77` are two protections at two boundaries, and the F-20 callout names both ("The view model refuses ..., and so does the store").

- The view model's call is what stops a refused value from being sent as `null`, which would erase the stored value. The implementer showed it biting.
- The store's call guards every caller of `ProgressStore.setValue`.

Neither restates the other.

### 21. DO-NOT-APPLY -- one rounding path for typed text, the file, and memory

- **`TrackedValues.parse` (`TrackedValues.kt:223-228`)** rounds the decimal text directly. Rewriting it as `normalized(BigDecimal(plain).toDouble())` would give the same results today, but only because of the 16-character cap: 15 significant digits survive a double exactly. The exact rule would become one that is exact only by coincidence of the cap.
- **`TrackedNumbers.read` (40 characters allowed)** goes through a double, and rounding the `BigDecimal` itself instead would change results. Example: `2.67499999999999999999` in a file reads as 2.68 today, and as 2.67 if rounded on the decimal.

Both rewrites trade an exact rule for a fragile one or change behaviour. See also "Noticed, not mine".

### 22. DO-NOT-APPLY (this round) -- remove `ProgressStore.updateCount`

Since this phase the view model calls `updateItem`, and production code no longer calls `updateCount` (`ProgressStore.kt:146-158`, implementation :214-226). Its only callers are `ProgressStoreTest.kt:73, 453, 480` and the recording store (`PlanViewModelTest.kt:752`).

It is a public interface method, the work order counts public signatures as behaviour, and Phase 6's store tests are written against it, including `corner_a_write_finishes_even_when_its_caller_is_cancelled`. It is a candidate for a later cleanup, not this fix round.

### 23. DO-NOT-APPLY -- collapse `InputText`'s second copies of state

`TrackedFields.kt:125-164` keeps `lastShown` beside the composition's `shown`, and keeps `focused`:

- `lastShown` is what lets a restored input tell a real store change apart from its own first composition after a rotation. Without it, a restore would overwrite the typed text.
- `focused` keeps a store emission (for example a valid keystroke that came back as "12.5" for typed "12.50") from replacing the text mid-edit.

Both answer failures the device showed (implementer report, "Rotation").

### 24. DO-NOT-APPLY -- build `track_refused`'s "100000" from `TrackedValues.MAX`

`app/src/main/res/values/strings.xml` (`track_refused`): formatting the number in would change the visible text in locales with other digits, such as Arabic-Indic. That is a behaviour change.

### 25. DO-NOT-APPLY -- `entry.values.joinToString(sep) { valueText(it, locale) }`

`LogScreen.kt:128`: `valueText` is `@Composable`, and `joinToString`'s transform is not inline, so this does not compile. `map` then `joinToString` is required.

### 26. DO-NOT-APPLY -- pass the decimal separator into `NumberInput`

`TrackedFields.kt:229` recomputes `decimalSeparator(currentLocale())`, which `TrackedInput` (:178) already has. Passing it in would give `NumberInput` six parameters, and detekt's `LongParameterList` flags six. The recomputation is one cached lookup.

### 27. DO-NOT-APPLY -- fold the field-list overload of `writtenOnProgress` into the item overload

`TrackedValues.kt:147-155` is the pure rule that the table tests drive with bare fields (`TrackedValuesTest.kt:119, 125`). Folding it into the item overload would force an `Item` fixture for each bare field and save about 4 lines.

## Deliberately left alone

- **`TrackedValues.MAX_ITEMS_PER_DAY` and `MAX_FIELDS_PER_ITEM`** (aliases of `PlanRules.MAX_ITEMS` and `SchemaLimits.MAX_TRACK_FIELDS`): they name what the limits mean to the store, and their KDoc carries why.
- **`StoredPlan` and `PlanActions.onRecoveredMessageShown`:** both are restructures that detekt forced (seven parameters, then six). They are fine.
- **`ActivityLog.progressOf` re-clamping counts, and `ActivityLog.dates` dropping empty records,** which the store never keeps: `DayRecord`'s constructor is public, the tests build records directly, and `DayProgress` follows the same pattern from Phase 6.
- **`TWO_MIB` in `ProgressStoreTest`:** it is independent of `StoreFiles.MAX_BYTES` on purpose (Phase 6), so a silent change to the constant is caught.
- **The `endScopes() = scopes.end()` aliases** in `ProgressStoreTest` and `SettingsStoreTest`: they keep the Phase 6 call sites unchanged.
- **The timing assertion in `raging_a_hostile_values_object_neither_holds_the_start_nor_reaches_the_screen_as_text`** (`ProgressValuesStoreTest.kt:363-368`): it is nearly redundant with `withTimeout`, but harmless.
- **`StepButton`:** it follows the `SetCircles` pattern (Box, border, clickable, cleared semantics) from Phase 6. It is consistent.
- **The `StoreScopes` rule itself and its `RuleChain` comment:** they deliver the carried item cleanly. The comment carries the reason for the order.
- **The length of the spec callouts:** the implementer flagged it. It is the lead's call.

## Cheap checks for QA

Redirect Gradle output to a file under `build/`, never to `tail` (`CLAUDE.md` Gotchas). Test class filters use the full name, for example `--tests 'com.infiniteroomlabs.yawta.data.ProgressValuesStoreTest'`.

| Finding | What to run | Expected |
|---|---|---|
| 1, 2 | Add the `"100000.004"` row. Run `ProgressValuesStoreTest` as is, then with `\|\| number > MAX` deleted, then with `number.signum() < 0 \|\|` deleted. | Green; then the new row red; then key `d` red in the huge-exponent test. |
| 3 | Extract `storeDecimalOf`. Run `mise run gradle -- detekt` and the `ProgressStoreTest`, `ProgressValuesStoreTest`, and `SettingsStoreTest` classes. | Green, with no `TooManyFunctions`. |
| 4 | Use `TrackedValues.DECIMALS` in `NumberText.kt`. Run `TrackedFieldsTest` and `LogScreenTest`. | Green. |
| 5 | Delete the 14 imports. Run `mise run gradle -- ktlintCheck detekt` and the three test classes. | Green. |
| 6, 7, 8, 9 | Apply the test-only edits. Run `ProgressStoreTest` and `ProgressValuesStoreTest`. | Green. |
| 10 | Delete the annotation. Run `TrackedFieldsTest`. | Green. |
| 12 | Rewrite `setValue`. Run `PlanViewModelTest` and `detekt`, then delete `?: return` after `normalized(it)`. | Green, then `raging_a_value_that_is_not_a_number_...` red. |
| 14, 15, 16, 17 | Optional; each touches only the classes named. | Green. |

## Noticed, not mine (for the code-review lane)

- **Rounding path.** The F-20 callout says a value is rounded "half up, on the decimal text of the number". That holds for typed text. A file value goes through a double instead (`TrackedNumbers.read` -> `normalized`), so `2.67499999999999999999` (22 characters, inside the 40-character limit) reads as 2.68, not 2.67. The app never writes such a number. Either the callout should say "for typed text", or the lead should accept the difference.
- **The implementer's claim.** The report says removing the range check "left every test green". By reading, that holds for the `> MAX` half only (see finding 1).
- **README.** `README.md` (new "Track weights" section) says "Marking a set done or an item done writes the shown values into the day". It does not mention that a `carry: false` field is not written that way, which F-20 and the CHANGELOG do say.
