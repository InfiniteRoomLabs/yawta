# Phase 7 (tracked-values-log): QA lane report

NEEDS WORK

Branch `phase-7/tracked-values-log` at `37b1e28` (one docs commit ahead of pull request 9's head `9767b44`, whose `check` run passed; the pull request is a draft). Work order `docs/phases/_templates/qa.md`. Every figure below comes from a command I ran on 2026-12-15 on this Windows machine, on the JVM or on the managed device's definition booted read-only from the repository's SDK (`-read-only -no-snapshot-save`, debug builds). No physical device was used. Nothing was committed, pushed, or changed on GitHub. Scratch and evidence are under `build/qa7/` (gitignored); the two gate logs are `build/qa7-gate-1.log` and `build/qa7-gate-2.log`.

Summary: the gate is green on the clean tree twice, and most deliverables hold, but five things block. Two lane findings reproduce (the write-order race on the JVM, and "1,000" stored as 1 on the device), the rotation test cannot fail for the bug it guards, a valid plan the schema allows (one block of 50 items with four stepped fields) puts the app into an ANR on the device, and a refused text typed key by key leaves its last valid prefix stored, which breaks a GOAL acceptance criterion as written. Each blocking finding has a tested patch (or, for finding 4, a decision for the lead).

## Gate

| Run | Tree | Start -> end (UTC) | Exit | Steps | Unit tests (result files) | Device tests | Coverage (printed; XML) | `git status --porcelain` after |
|---|---|---|---|---|---|---|---|---|
| 1 | clean, `37b1e28` | 14:07:49 -> 14:14:47 (6 min 58 s) | 0, `check.sh: all OK` | fmt lint banned test cover build e2e arch, all OK | 39 files, 522 tests, 0 failed, 0 errors, 0 skipped, written 14:11:23 (inside the run; `testDebugUnitTest` executed in `test` and in `cover`, not from the cache) | 9 of 9 passed on `api37` ("every instrumented test in app/src/androidTest ran and passed (9 tests)"), result file written 14:14:32 | app 99.3292 percent, domain 99.1745 percent; XML: app lines 1925 of 1938, branches 1262 of 1324; domain lines 660 of 669, branches 569 of 586 | empty |
| 2 | clean, `37b1e28`, after every patch was reverted | 15:30:11 -> 15:36:37 (6 min 26 s) | 0, `check.sh: all OK` | fmt lint banned test cover build e2e arch, all OK | 39 files, 522 tests, 0 failed, 0 errors, 0 skipped, written 15:33:17 (executed in `test` and `cover`; no scratch class among them) | 9 of 9 passed on `api37`, result file written 15:36:24 | app 99.3292 percent, domain 99.1745 percent; XML: app lines 1925 of 1938, branches 1261 of 1324 (one branch fewer than run 1); domain lines 660 of 669, branches 569 of 586 | empty |

The printed domain figure (99.17) and the domain XML line counter (98.65) still differ, as the implementer noted; I did not establish why.

## Deliverables (GOAL stage 2)

| Deliverable | Met? | Evidence |
|---|---|---|
| Tracked values in the domain (F-20 order, write rule, clearing, range, refusals, "Last time") | Partly | The order, write rule, clearing, and range hold (unit tests; device: hostile numbers, finding 15). Not met as written: "a typed negative number, text, or 1e9 is refused and the stored value is unchanged" fails for `1e9` typed on the device (finding 4), and "1,000" is stored as 1 (finding 2). |
| Progress store `values` inside the Phase 6 limits, hostile shapes dropped entry by entry, v0.4.0 files unchanged | Met, with advisories | Store tests green; device: hostile numbers dropped or read as 0 with no reset and counts untouched (finding 15); limits refuse silently (finding 7); writes are unordered (finding 1). |
| Plan screen fields: labelled input with unit, steps, "Last time"; text survives scroll, rotation, store emission; device separator; 48 dp; font scale 2.0 | Partly | Rotation survival observed on the device for `abc` and `33` (finding 3), but its unit test cannot fail. Comma locale: unit tests and patch B. A valid plan of one block of 50 items with four stepped fields ANRs (finding 5). |
| Log screen (F-21) | Met, with advisories | Device: dates newest first, unknown items named "(no longer in the plan)", read-only; 233009 counts on one date open in two frames of about 1.4 s each (finding 6). Item order differs from the Plan screen's (finding 11). |
| Carried from Phase 6 | Met | `corner_a_write_finishes_even_when_its_caller_is_cancelled`: 10 of 10 Gradle runs green and a 100-round loop with 0 lost, before and after patch D; code-review verified the other carried rows by reading. |
| Tests under every tag; a protection's test fails without it | Partly | Three protections bite (finding 14); the rotation protection does not (finding 3); the refusal tests send whole strings only, never key by key (finding 4). |
| Acceptance: gate green locally and in CI; on the managed device a weight typed on one day is "Last time" later and in the Log | Met | Gate 1 green; PR 9 `check` passed on `9767b44`; `TrackedValuesLogTest` passed in both gates (9 of 9 device tests each), 10 of 10 hand runs on the HEAD build and 5 of 5 on the patched build. |

## Findings

1. **BLOCKING -- Two writes to one field can be stored in the other order (security 1, code-review 3): reproduced on the JVM, fixed by `CoroutineStart.UNDISPATCHED`.** `app/src/main/kotlin/com/infiniteroomlabs/yawta/data/ProgressStore.kt:221`, `:235`, `:248` (`scope.async { ... }` with the default start on `Dispatchers.IO`).
   - JVM, security check 1 exactly (a scratch test over the real store and `StoreScopes`, each call `launch(Dispatchers.Unconfined)` as `Main.immediate` runs it): 200 rounds of 20 `setValue` calls -> 20 rounds stored an earlier value (for example round 31 expected 3120.0, stored 3119.0; round 58 expected 5820.0, stored 5818.0); 100 rounds of `null` then a value -> 1 round ended with the value removed (expected 95.0, stored null).
   - DataStore 1.3.0 (`datastore-core-android-1.3.0-sources.jar`, not in the Gradle cache, downloaded from Google's Maven into `build/qa7/dl-datastore-src/`): `DataStoreImpl.updateData` builds the message and calls `writeActor.offer(updateMsg)` before its first suspension (`ack.await()`); the `withContext(childContextElement)` around it adds only a context element on the same dispatcher, so it runs undispatched; `trace` with no tracer calls the block directly (the app's `DataStoreFactory.create` call passes none); `SimpleActor.offer` is `trySend` on an unlimited channel and launches the consumer in the store scope. So with `UNDISPATCHED` the offer happens on the caller's thread in call order.
   - With patch D: 0 of 200 and 0 of 100 rounds mismatched; the cancelled-caller loop (100 rounds) lost 0; `corner_a_write_finishes_even_when_its_caller_is_cancelled` 10 of 10 separate Gradle runs green; `ProgressStoreTest` 26 and `ProgressValuesStoreTest` 27 green; ktlint and detekt clean.
   - The protection's test (in patch D): a dispatcher that holds the first task dispatched from the test thread and runs it after the next (what a busy pool may do), no sleep. Without the fix it fails every time: `expected:<{weight=42.5}> but was:<null>`; with it, green in all 10 reruns.
   - Device: not reproduced. 20 rounds of `input keyevent` deletes and `input text 10nn` on the HEAD build: 0 mismatches; `TrackedValuesLogTest` (clear, then type, in one frame) 10 of 10 on HEAD. Key events arrive tens of milliseconds apart; the JVM shows the window exists. Security's condition ("BLOCKING if any round ends stale") is met by the JVM rounds.

2. **BLOCKING -- A typed group separator is read as the decimal separator (code-review 1): reproduced on the JVM and the device.** `app/src/main/kotlin/com/infiniteroomlabs/yawta/domain/progress/TrackedValues.kt:120` (`SEPARATORS`), `:205`.
   - JVM: `parse("1,000", '.')` = `Valid(1.0)`; `parse("12,500", '.')` = `Valid(12.5)` (a factor of 1000); `parse("1.000", ',')` (de-DE) = `Valid(1.0)`; `parse("12,5", '.')` = `Valid(12.5)`.
   - Device, HEAD build, en-US: `input text 1,000` into the squat's weight -> the input shows `1,000`, no message, `progress.json` holds `"weight":1.0`; Done shows `1`; Wednesday shows `1` and "Last time: 1 lbs on Dec 15, 2026."
   - en-US "12,5" -> 12.5 today, and the F-20 callout says a comma is accepted in any locale ("at most one separator, a point, a comma, or the device's own"), so it is intended; the callout also says "a group separator ... is refused whole", which the code does not do.
   - Patch B (the code-review lane's fix: the locale's grouping separator passed into `parse`; a text whose only separator is that grouping separator, followed by exactly three digits, is refused): two new `TrackedFieldsTest` cases (en-US "1,000", de-DE "1.000" then "12.5") red on HEAD ("Failed: assertExists" of the message), green with the fix; a new `TrackedValuesTest` case for both locales; `TrackedFieldsTest` 21 and `TrackedValuesTest` 19 green; detekt needed the check moved into a function of its own (`parse` reached complexity 15); ktlint and detekt clean. "12,5" in en-US and "12.5" in de-DE are still 12.5.
   - Device with patch B: "1,000" now shows the message, but `progress.json` still holds 1.0, written by the keystrokes "1,0" and "1,00" before the text became refused (finding 4). Patch B makes the error visible; it does not keep the stored value.

3. **BLOCKING -- The rotation test passes with the rotation bug it is meant to catch (code-review 2): confirmed; patch C bites.** `app/src/test/kotlin/com/infiniteroomlabs/yawta/ui/plan/TrackedFieldsTest.kt:313-326`.
   - Plant (`build/qa7/patches/C-plant-reset-on-focus-loss.diff`, the reset when the input goes from focused to unfocused): all 19 `TrackedFieldsTest` tests green, the rotation test included (compiled with the plant, run at 14:24:30).
   - Patch C: the test captures `LocalFocusManager`, asserts the input is focused, clears the focus, then `emulateSavedInstanceStateRestore()`, for a refused text (`-7`) and a valid one (`33`). Red with that plant and with the implementer's own first variant (reset only while the window has the focus, `C-plant2-window-focused-variant.diff`); green without (20 of 20); ktlint and detekt clean.
   - Note: the code-review lane's plant as written (`if (!it.isFocused) input.settle(shown)`) also fires on the first composition after a restore, so it would make even the old test fail; the plant has to reset only on a focused -> unfocused change to show the gap.
   - Device, HEAD build: `abc` typed, then `settings put system accelerometer_rotation 0` and `user_rotation 1`: after the rotation the input holds `abc` with the message, `focused="false"`; `33` typed in landscape, rotated back: `33` kept and stored as 33.0, `focused="false"`. The implementer's "focus is not restored after rotation" is confirmed. Rotation settings were restored to 1 and 0.

4. **BLOCKING (acceptance criterion as written) -- A refused text typed key by key leaves its last valid prefix stored.** New; no lane reported it. `app/src/main/kotlin/com/infiniteroomlabs/yawta/ui/plan/TrackedFields.kt:233-243` (every accepted change writes).
   - Device, HEAD build, each typed with `input text` after the input was cleared (so nothing was stored before): `1e9` -> input `1e9`, refused (red border), file `"weight":1.0`; `100001` -> file 10000.0; `12345678901234567` -> input `1234567890123456` (the 17th character refused whole), file 12345.0; `5.5.5` -> file 5.5; `-5` (key events) and `abc` -> nothing stored. Done then shows the stored prefix value.
   - GOAL stage 2 says "a typed negative number, text, or 1e9 is refused and the stored value is unchanged". That holds only for a paste. Every refusal test sends the whole string in one change (`performTextInput(text)`, `TrackedFieldsTest.kt:184-191`), which no keyboard does.
   - Not fixed or tested here. Options for the lead: keep the value stored when the input gained the focus and write it back when the text turns refused or is left refused; or write only on Done, focus loss, and `onStop` (losing the kill safety the implementer chose); or change the criterion and the F-20 callout to say what a keyboard does. It also decides what patch B is worth (finding 2).

5. **BLOCKING -- A valid plan of one block of 50 items with four stepped fields puts the app into an ANR (security 4, code-review 7b): reproduced; patch E (each item a lazy row) removes it.** `app/src/main/kotlin/com/infiniteroomlabs/yawta/ui/plan/PlanScreen.kt:92` (one lazy item per block) and `:251-254` (every item composed inside it).
   - Plan: `build/qa7/files/e-plan-50.json` (synthetic, valid: one day type on all seven days, one block of 50 sets items, each with four fields with `step` 1, 80-character labels, 24-character units); `e-plan-200.json` has four such blocks.
   - HEAD debug build, font scale 1.0: "Davey! duration=7488ms" and 7336 ms, "Skipped 429 frames"; font scale 2.0: 7670 and 7608 ms, "Skipped 446 frames". With a tap once a second during the start: `am_anr ... Input dispatching timed out ... Waited 5002ms` and the "yawta isn't responding" dialog. Rotation with the block on screen: frames of 4718 ms and 3652 ms. The 200-item plan's start showed the plan in 10.6 s (the first block composes alone).
   - Patch E (measurement only: it drops the card's frame and has no tests): the largest frame is the cold-start frame (3201 ms at 1.0, 2284 ms at 2.0; HEAD's own cold-start frame was 2270 ms), scrolling frames at most 1718 ms, no ANR with the same taps; all 200 items scrolled in 200 swipes (77 s) with no skipped-frame or Davey line; a rotation with the saved state of 800 inputs: no `TransactionTooLargeException`, no crash (same process), and a `77` typed into the first input was still there after rotating back. Settings restored: font scale 1.0, auto-rotate 1, rotation 0.
   - These are debug builds on the emulator; the release build was not measured. Phase 4's lesson says measure on the device, and the plan is one the schema accepts and any app can share.

6. **ADVISORY -- The Log on a date of 233009 counts holds the main thread for about 1.4 s twice; no ANR (security 3, code-review 7c).** `app/src/main/kotlin/com/infiniteroomlabs/yawta/ui/log/LogUiState.kt:51-60`, `domain/progress/ActivityLog.kt:105-119`.
   - Device, HEAD: opening the Log on `e-dense-counts-one.json` (Phase 6's densest shape, 233009 four-character ids, 2097144 bytes, values plan active): slowest frames 1451 ms and 1396 ms ("Skipped 73 frames"), a tap during the load gave no ANR, Java heap 55 to 75 MB (PSS) across the dense-counts runs. Five crossings between a date of 5 entries and one of 233002 (an uneven split, since an even split puts the boundary 116503 rows down, out of reach by swiping): no frame over 700 ms was logged, but I did not establish that each crossing rebuilt the large day.
   - JVM lower bound: `rowAt(1)` 218 ms, heap +56 MiB; alternating across a two-date boundary 41 to 88 ms a call.
   - Below security's line (5 s or an ANR). The cheap fix (cap a day's counts at 200 on read and write, as values) was not tried.

7. **ADVISORY -- A value the store does not keep is refused silently (security 2, code-review 4): confirmed on the device; the size budget measured.** `domain/progress/DayRecord.kt:48-51`, `ui/plan/PlanViewModel.kt:296-302`.
   - Today's `values` with 200 foreign item ids (`f6-foreign.json`), 25 typed: the input shows 25, no message, the file's checksum unchanged, Done shows 20, Wednesday shows 20 and "No earlier session is logged."
   - A file 4 bytes under 2 MiB (`g4-near-limit.json`), 65 typed: the same (the `IOException` is swallowed).
   - JVM: an item that already holds four keys drops a fifth key silently (`{a, b, c, weight}` kept, `load` not).
   - Size budget, generated by the real `withProgress`/`withValue` and `ProgressSerializer.writeTo`: the sample plan with every item done and every field typed, every day for a year: 193 bytes a day on average, 29.7 years to 2 MiB, 52.5 years to 250000 values. Ten items of four fields every day: 1058 bytes a day, 5.4 years to 2 MiB, 10.9 years to 250000 values. The code-review lane's "roughly 15 years" for the sample plan is about half what this measures; its "roughly 6 years" for the heavy plan holds (5.4).

8. **ADVISORY -- At about 2 MB every keystroke costs about 4 s of writing, and a kill loses every edit of that window; the start takes about 30 s (security check 2; refutes the implementer's 3 s).**
   - `f2-dense-values.json` (600 earlier days of 200 items, today with the squat, 1825284 bytes, values plan): the start took 30.5 to 36.5 s to show the plan in seven starts; `input text 99999.99` (eight accepted keystrokes, injected in 0.84 s) reached the file 31.7 s later; frames up to 700 ms meanwhile.
   - Five times: type `4nnn`, `kill -9` the process 1.5 s later, start again. Each time the file was valid JSON, no temporary file was left, the next start showed no reset message; and each time none of the keystrokes had reached the file (the screen showed `4111`, the file kept 30.0). The file is never torn; the spec's "a kill loses the last edit" is "loses every edit of the last several seconds" at this size.
   - The implementer's own `build/impl7/dense620.json` (sample plan active) took 32.9 s to the Plan screen here, with an empty start at 3.9 s, not "about 3 seconds". Phase 6's densest counts file took 34 to 38 s here, and 33.9 s when the counts sit under another plan id, so this is the Phase 6 read path (unchanged by Phase 7: only `values` parsing was added) on a slower session than Phase 6's (16 s there), not a Phase 7 regression. The GOAL line "a hostile `values` object neither holds the start" holds relative to counts (the 200-item cap works), not in absolute terms: any 2 MiB file holds the start about 30 s on this debug build. For the Phase 10 store-limits row.

9. **ADVISORY -- A renamed field key: the Plan screen hides the old values and the Log shows them (code-review 5, and 10).** JVM, the sample plan with the squat's key renamed to `load`, 27.5 stored under `weight` on Monday: Wednesday's `load` shows the start 20 with no earlier value ("No earlier session is logged."), while the Log's Monday line lists `weight 27.5` by key without a unit. The reference README ("unseen") and Appendix B ("without showing them") disagree with the Log.

10. **ADVISORY -- The range has three readings (code-review 8): confirmed.** JVM: a stored `100000.004` is dropped (`TrackedNumbers.kt:28`), a stored `99999.995` reads as 100000.0, typed `100000.004` is `Valid(100000.0)`, and `normalized(100000.004)` is 100000.0. A stored `-1e-400` is dropped.

11. **ADVISORY -- The Log's item order differs from the Plan screen's (code-review 9): confirmed.** JVM, the sample plan with the strength day listing `daily-mobility, cooldown-walk, strength-circuit`: the Plan order is `plank, walk-10, goblet-squat`, the Log order `goblet-squat, walk-10, plank` (`ActivityLog.kt:91` uses the `blocks` object's order).

12. **ADVISORY -- The refusal message can sit off screen.** On the device, with the input at the bottom of the visible list, the red border shows but "Enter a number from 0 to 100000." is below the fold (`build/qa7/dev/typed-1e9.png`); the list does not bring it into view. With a soft keyboard up it would be hidden. For Phase 10's pass.

13. **ADVISORY -- The simplification lane's cheap checks hold.** Finding 1 and 2 (patch `H-simplify-2-range-row.diff`): the new row `"100000.004" to null` is green as is; without `|| number > MAX` it fails (`k10=100000.0` kept); without `number.signum() < 0 ||` key `d` of the huge-exponent test fails (`d=0.0` kept). Findings 3, 4, 5, 9, 10 (patch `H-simplify-3-4-5-9-10.diff`, one patch): every one of the 14 imports had the import line as its only use; ktlint and detekt clean (after `ktlintFormat` removed one blank line); `ProgressStoreTest` 26, `ProgressValuesStoreTest` 26, `SettingsStoreTest` 9, `PlanViewModelTest` 40, `TrackedFieldsTest` 19, `LogScreenTest` 12 green. Finding 12 (`H-simplify-12-setValue.diff`): detekt clean (no `ReturnCount`), 40 green, and with `?: return` deleted `raging_a_value_that_is_not_a_number_from_zero_to_the_limit_is_never_sent_to_the_store` fails. Findings 6, 7, 8 and the optional ones were not run.

14. **ADVISORY -- The implementer's protections bite; one claim about them does not hold.** Planted together (`I-plants-three-protections.diff`, one plant per layer): the view model's refusal made always true -> `raging_a_value_that_is_not_a_number_...` fails; the store's 200-item `break` removed -> `raging_a_day_with_far_more_items_than_a_plan_can_have_...` fails; `parse`'s refusal branch ignored -> `sad_a_typed_negative_number_text_or_an_exponent_is_refused` and two `TrackedFieldsTest` cases fail. The implementer's "removing the bounded range check in `TrackedNumbers.read` left every test green" holds for its upper half only (finding 13).

15. **ADVISORY (no defect) -- Hostile numbers on the device behave as the store tests say (security check 5).** Two files of `values` for squat/weight on today and three earlier dates, two starts each: `1000e2147483647`, `-1000e2147483647`, `100000.01` dropped; `1e-2147483647` and `-0` read as 0; a 39-character literal as 12345.68; `1e5` as 100000; no crash, no reset message, today's count untouched ("Set 1 of 2, done"), the Log listing the same, the file not rewritten. Unquoted `NaN` is not reset either: the parser keeps an unquoted literal and the store drops it, which is what `raging_numbers_that_are_not_finite_or_not_numbers_are_dropped_and_the_others_are_kept` expects. Typed: `12,5` and `12.5` -> 12.5; the rest is finding 4. Security check 7 (JVM): `stepped` over 288 combinations (current null, 0, 0.01, 99999.99, 100000, NaN, infinity, -1; start null, 0, 100000; step 1e-300, 0.005, 1, 1000, 100000, null; both directions): no exception, every result from 0 to 100000, so security finding 6's message is unreachable.

## Lane claims

| Lane | Claim | Status | Evidence |
|---|---|---|---|
| Implementer | Gate green; 522 unit, 9 device tests; coverage figures | Confirmed | Gate 1 and 2 |
| Implementer | Three protections bite | Confirmed | Finding 14 |
| Implementer | Removing the range check in `TrackedNumbers.read` left every test green | Refuted (lower half bites) | Finding 13 |
| Implementer | Densest values file shows the Plan screen in about 3 s | Refuted in this session (32.9 s for the same file) | Finding 8 |
| Implementer | About 50 s before the 200-item limit | Not run (the pre-limit build was not rebuilt) | -- |
| Implementer | Text (and refused text) survives a rotation; focus is not restored | Confirmed on the device | Finding 3 |
| Implementer | Scroll keeps the text | Not re-run on the device (unit test green; patch E scroll kept `77`) | Finding 5 |
| Implementer | de-DE shows 27,5 and stores 12,5 and 7.25 | Not re-run on the device | -- |
| Implementer | `corner_a_write_finishes...` never failed | Confirmed (10 of 10 and 100-round loop, before and after patch D) | Finding 1 |
| Code review 1 | "1,000" stored as 1 | Confirmed (JVM and device); fix tested | Finding 2 |
| Code review 2 | Rotation test cannot fail | Confirmed; fix tested | Finding 3 |
| Code review 3 | Writes unordered; `UNDISPATCHED` is right for 1.3.0 | Confirmed on the JVM and in the 1.3.0 sources; not reproduced on the device | Finding 1 |
| Code review 4 | Silent "not kept"; 2 MiB is years away | Confirmed; the sample-plan estimate is about half the measured 30 years | Finding 7 |
| Code review 5 | Renamed key hidden on Plan, shown in Log | Confirmed | Finding 9 |
| Code review 6 | `domain.progress` imports `java.time` | Confirmed by reading (`TrackedValues.kt:9`, `Tracking.kt:7`, `ActivityLog.kt:6`) | -- |
| Code review 7a | Cost per keystroke | Confirmed at about 2 MB: about 4 s a write | Finding 8 |
| Code review 7b | 200 inputs in one lazy item | Confirmed: ANR | Finding 5 |
| Code review 7c | Log builds a dense day on the main thread | Confirmed, about 1.4 s, no ANR | Finding 6 |
| Code review 8 | Three range rules | Confirmed | Finding 10 |
| Code review 9 | Log order differs | Confirmed | Finding 11 |
| Code review 10 | "No earlier session" can be untrue | Confirmed (renamed key) | Finding 9 |
| Code review 11 | Smaller points | 11c first smell fixed in simplify 9 (green); rest not run | Finding 13 |
| Security 1 | Write order | Confirmed (JVM), BLOCKING by its own condition | Finding 1 |
| Security 2 | Silent refusal | Confirmed on the device | Finding 7 |
| Security 3 | Log with dense counts | Not BLOCKING by its condition (1.45 s, no ANR) | Finding 6 |
| Security 4 | 200 inputs in one item | BLOCKING by its condition (7.5 s, ANR) | Finding 5 |
| Security 5 | Unit or label continues the app's sentence | Not run (reading only) | -- |
| Security 6 | Exception message unreachable | Confirmed by the grid | Finding 15 |
| Security, checked and sound | Hostile numbers, saved state size | Confirmed on the device (numbers; no `TransactionTooLargeException` with 800 inputs) | Findings 15, 5 |
| Simplify 1, 2 | Both halves of the range check matter | Confirmed | Finding 13 |
| Simplify 3, 4, 5, 9, 10, 12 | Green, no behaviour change | Confirmed | Finding 13 |
| Simplify 6, 7, 8, 13 to 19 | -- | Not run | -- |

Not run: a detekt plant inside post-2.0 Kotlin syntax (the implementer says none is used; not verified), de-DE on the device, the release build, TalkBack.

## Fixes tried (`build/qa7/patches/`)

| Patch | What it changes | What was run | What it proved |
|---|---|---|---|
| `D-write-order-undispatched.diff` | `ProgressStore.kt`: the three writes start `UNDISPATCHED`, with a KDoc line; `StoreScopes.newScope(dispatcher)`; a deterministic ordering test in `ProgressValuesStoreTest` | JVM rounds before and after; the new test red without the fix and green with it; 10 Gradle reruns of it and of the cancelled-caller test; store classes; ktlint, detekt; a debug APK with B and D on the device (`TrackedValuesLogTest` 5 of 5) | Finding 1 is fixed and guarded |
| `B-group-separator-refused.diff` | `TrackedValues.parse(text, decimal, grouping)`, `groupingSeparator(locale)` in `NumberText.kt`, both call sites in `TrackedFields.kt`, tests in both locales | UI tests red before, green after; `TrackedValuesTest`, `TrackedFieldsTest`; ktlint, detekt; device with B and D | The text is refused with a message; the stored value still takes the typed prefix (finding 4) |
| `C-rotation-test-clears-focus.diff` | The rotation test clears the focus before the save, for a refused and a valid text | Red with both plants, green without; ktlint, detekt | Finding 3's test now bites |
| `C-plant-reset-on-focus-loss.diff`, `C-plant2-window-focused-variant.diff` | Plants, not fixes | As above | -- |
| `E-plan-items-as-lazy-rows-MEASUREMENT.diff` | `PlanScreen.kt`: one lazy row per item, block head as its own row; the card frame is not drawn and the old `BlockCard` is left unused | Device only (50 and 200 items, font 1.0 and 2.0, taps, scroll, rotation); no unit test or lint run | The ANR goes; a shippable version needs the card drawn as row segments and its tests |
| `H-simplify-2-range-row.diff` | One table row | Three runs | Simplify 1 and 2 |
| `H-simplify-3-4-5-9-10.diff` | `storeDecimalOf`, `TrackedValues.DECIMALS` in `NumberText.kt`, 14 imports, one assertion, one annotation | ktlint, detekt, six classes | Simplify 3, 4, 5, 9, 10 |
| `H-simplify-12-setValue.diff` | `PlanViewModel.setValue` in the shape of `withValue`, with its reason | detekt, `PlanViewModelTest`, a plant | Simplify 12 |
| `I-plants-three-protections.diff` | Plants, not fixes | Four classes | Finding 14 |

Overlaps: B, C, and the H batch all touch `TrackedFieldsTest.kt`; D, `H-simplify-2`, and the H batch all touch `ProgressValuesStoreTest.kt`; B and the H batch both touch `NumberText.kt`; `H-simplify-12` and the I plants touch `PlanViewModel.kt`. Each patch applies alone to `37b1e28`, and `git apply --check` of B, C, D, H-2, the H batch, H-12, and E in that order reports no conflict; they were not built or tested together. Finding 4 has no patch: it needs a decision first, and its fix decides what B is worth.

## State I left the machine in

- Tree: `git status --porcelain` shows only `docs/phases/7/reports/qa.md` (this report, uncommitted). HEAD `37b1e28`, branch `phase-7/tracked-values-log`. Every temporary edit was reverted with `git checkout --`; the scratch test class was in `app/src/test` only during its two runs.
- Emulator: one started by me (read-only boot of the managed device's definition), stopped with `adb emu kill`; its `-kill ... -sleep 20` helper has exited; `adb devices` lists nothing. Settings I changed and restored: font scale (1.0 -> 2.0 -> 1.0), auto-rotate (1 -> 0 -> 1), rotation (0 -> 1 -> 0). The emulator synced its own clock and time zone to the host after boot; I changed neither, nor the locale. Nothing was saved into the snapshot.
- Processes: the Gradle daemon, the Kotlin daemon, and the repository's adb server that were running before I started (from 2026-12-14 and 2026-12-15 01:31 local) were reused by my runs and left running. Gate 2's `e2e` step left the managed device's `emulator -kill <id> -sleep 600` watchdog (started 15:36 UTC), which exits by itself after ten minutes (CLAUDE.md Gotchas). No other emulator, qemu, or Gradle process of mine is running.
- Files I created: `build/qa7/` (patches, scratch test copy, fixture generator and generated files, device dumps and screenshots, JVM outputs, copies of the three APKs I installed, the downloaded DataStore sources jar and its extracted files), `build/qa7-gate-1.log`, `build/qa7-gate-2.log`. My builds also rewrote `app/build/` outputs, which gate 2 rebuilt from the clean tree. Nothing else under `build/` was touched.
- GitHub: read-only `gh pr view 9` and `gh pr checks 9` only.
