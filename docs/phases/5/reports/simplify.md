# Phase 5 (plan-import) -- simplification report

Branch `phase-5/plan-import` at `e79efd9` (`git diff main...e79efd9`, 63 files). Read-only lane: nothing was built, run, edited, staged, or committed apart from this file; every claim below comes from reading the sources, and none was checked by running a tool. Paths are relative to the repository root; `main/` stands for `app/src/main/kotlin/com/infiniteroomlabs/yawta/`, `test/` for `app/src/test/kotlin/com/infiniteroomlabs/yawta/`, and `androidTest/` for `app/src/androidTest/kotlin/com/infiniteroomlabs/yawta/`. Every line number is at `e79efd9`.

The review began at `18b191d`; two commits landed while it ran, and both were read. `0ddb2c9` ("decide a share's provider by resolving it, refuse user information in the authority") changes `main/ui/MainActivity.kt`, `main/ui/settings/SharedPlan.kt`, `SharedPlanTest`, `MainActivityShareTest`, the changelog, the spec, and the implementer report; it changes no finding here and adds one small item (16). `e79efd9` ("docs: Phase 5 implementer report, authority fix") adds one line to the implementer report and changes no code.

## Verdict

The phase follows Phase 4's patterns closely and is not over-built. It builds UI state only through `PlanUiState.Ready.of` (Phase 4 simplification 3), uses the shared `PlanFixtures.samplePlan` and `BOM` (Phase 4 simplification 4), moved the bounded read into one helper that both readers call (`main/data/BoundedRead.kt`) instead of copying it, keeps the destination switch exhaustive, adds no build-file change, and adds no unused string (every name in `strings.xml` is referenced from `main/`; `settings_placeholder` was removed with its placeholder). There is no second error-text mechanism and no second way to build UI state.

Where it departs from a settled pattern without a reason, and what is worth doing before Phases 6 to 9 copy it (findings 1 to 7, together about 150 lines touched and 90 removed, most of it test code):

- The "one form" of rule ids that Phase 4 simplification 13 asked for is an enum next to the old string constants and 32 string literals at the report sites: three spellings of one thing, and the enum's own comment claims a compiler check that does not exist (1, 2).
- Two helpers of `ui.plan` now have users in other packages, which is the trigger Phase 4 simplification 6 set for moving them (3).
- The store and the importer each carry the same parser guard (4).
- Test helpers are copied across five files (5, 6), and two test files run a different move than the app does (7).

Asked about specifically, and the answer:

- **A second way to build UI state, a second error-text mechanism, a second bounded read:** none. `ProblemText` is the only rule-to-text map; the unreadable, save, and restore failures are fixed strings. Both readers call `readAtMost`.
- **Duplication between the importer, the store, and the Phase 4 parser:** V-08 lives in the parser only. The duplicate is the try/catch around the parser (finding 4). `PlanCandidate`'s own size check repeats V-08 on purpose: it is the deliverable "bound what import writes" (21). Routing the store's read through the importer was considered and rejected (20).
- **State in two places (the process-wide flow versus view models):** no. The plan store is the one source of the plan; `ImportFlow` holds only the import conversation and the waiting candidate; each `PlanViewModel` follows the store's `revision`. The only residue of the earlier per-activity view model is that the flow's tests still call it `model` (14).
- **Abstractions with one user:** `SharedPlan` (one user, but it is the pure, unit-tested half of the share defence: keep); `SampleBanner` (one user, its own file, as `WeekStrip` is: keep); `UnreadableReason` (no screen reads it: finding 11).
- **Over-long composables:** none. The longest is `YawtaApp` at about 50 lines; `SettingsScreen` and `PlanSection` are about 40 each.
- **Test helpers copied between files, or between `test` and `androidTest`:** yes within each source set (5, 6, 14). Between the two source sets there is no shared source set, and adding one is a build change for one-line helpers (23).
- **Dead code, unused resources and strings:** no unused resource. Three members only tests read or nobody reads (13).
- **Build-file or manifest additions not needed:** no build file changed. `singleTop`, the `ACTION_SEND` filter with its four types, and the test APK's exported provider are each needed (25).
- **Docs that repeat themselves:** the reason the test provider is Java is written in five places; the changelog's first bullet carries implementation detail into what becomes permanent release notes (15).

## What QA can try cheaply

Findings 1, 3, 4, 5, 6, and 7 are each mechanical, covered by existing tests, and need only `mise run check -- fmt`, `lint`, and `test` to confirm. Finding 2 is two comments and needs nothing run. Finding 7 is the one worth running even if it is not applied: if `ImportFlowTest` turns red with the app's real move instead of `File.renameTo`, that is a finding about the tests, not about the change. Findings 8 to 16 are optional and not worth QA's time unless the lead picks them; 11 and 12 change constructors or signatures and are the lead's call.

A pointer for QA that is not a simplification: since `0ddb2c9` the app resolves a share's authority through the package manager before it reads it. On the managed device the authority is the test APK's provider (`e2e.yawta.testplans`); whether the app's process can see that provider under the package visibility rules is something only the device run of E2E-08 and E2E-09 shows (the Robolectric test registers the provider by hand).

## APPLY-RECOMMENDED

### 1. The parser reports a `PlanRule`, not a string -- APPLY-RECOMMENDED

- Where: `ErrorSink.report` (`main/domain/plan/PlanError.kt:137-143`) and its 41 call sites: `main/domain/plan/JsonValues.kt:32, 35, 44, 58, 59, 82, 83, 84, 95, 106, 127, 158` (and the default at 124), `main/domain/plan/JsonNumbers.kt:38, 66, 80, 94, 95, 96`, `main/domain/plan/JsonShapeScan.kt:58, 70`, `main/domain/plan/PlanParser.kt:41, 47, 58, 77`, `main/domain/plan/PlanReader.kt:44-46, 71, 98, 125, 132, 148, 150, 188, 189, 204`, `main/domain/plan/BlockReader.kt:37, 45, 98, 124`, `main/domain/plan/NoteReader.kt:48, 50`; and the importer's fallback error at `main/data/PlanImporter.kt:153`.
- Today: `PlanRule` (`main/domain/plan/PlanRule.kt`, 32 entries) is a lookup table the user interface uses, but the parser never uses it. It writes 32 report sites as string literals (`"V-04"` three times, `"pattern"` twice, `"required"` in two files) and 9 through the seven `PlanRules` id constants. So an id can still be emitted that the enum lacks; the implementer's report (item 5) names exactly that gap, and `PlanRuleTest` closes it only as far as its hand-made inputs reach.
- Change: `fun report(at: Pointer, rule: PlanRule, message: String)`, which stores `PlanError(at.toString(), rule.id, message)`; `stringIn(..., rule: PlanRule = PlanRule.ENUM)`, with `NoteReader` passing `PlanRule.ONE_OF`; each literal becomes its entry (`sink.report(at, PlanRule.V04, ...)`); `PlanImporter` builds its fallback with `PlanRule.JSON.id`.
- Why it preserves behaviour: `PlanError.rule` stays a `String` and every id string stays exactly as it is, so the stored format, the tests that compare ids, and the dialog are unchanged. `ErrorSink` is `internal`.
- Size: one internal signature, about 41 one-token edits. Risk: low; a misspelled entry is a compile error, and `PlanValidationTest`, `PlanHostileInputTest`, and `PlanRuleTest` pin every id string. Keep `PlanRuleTest.happy_every_rule_the_parser_reports_is_known` although it becomes true by construction; it costs nothing.
- Follow-on: finding 8 removes the seven constants the enum now repeats.

### 2. Two comments that say something false -- APPLY-RECOMMENDED

- `main/domain/plan/PlanRule.kt:4-5`: "the user interface switches over this enum, so the compiler checks that each rule has a text". `problemText` (`main/ui/settings/ProblemText.kt:23-66`) is a `Map` with a general-text fallback, and `ImportTextTest.happy_every_rule_has_its_own_text_that_formats_with_its_numbers` is what fails when an entry lacks a text. Write: "the user interface maps each to a text of its own, and a unit test fails when one has none". Do not turn the map into a `when` (finding 17).
- `test/ui/settings/ImportFlowTest.kt:451`: "The sample plan has 18 items in its four blocks". The sample has 9 items (MT-005 and the implementer's X-12 observation both say 9); the value below the comment is computed, so only the comment is wrong. Drop the number.
- Size: two lines. Risk: none.

### 3. Move the shared card frame and the isolate out of `ui.plan` -- APPLY-RECOMMENDED

- Where: `cardFrame` and `CardShape` at `main/ui/plan/PlanScreen.kt:290-297`, now also used by `main/ui/settings/SettingsScreen.kt:32, 108`; `isolate` with its two code point constants and the Lint comment at `main/ui/plan/PlanText.kt:51-64`, now also used by `main/ui/settings/ImportDialogs.kt:21, 143` and `main/ui/YawtaApp.kt:36, 115`.
- Phase 4 simplification 6 settled this: move these helpers "when the first one appears" outside `ui.plan`. Both have now appeared.
- Change: `cardFrame` and `CardShape` to `ui/theme` (a `Cards.kt` beside `YawtaColors.kt`, or `Theme.kt`); `isolate` and its constants to one shared file outside `ui.plan` (for example `ui/theme/` or the `ui` package). `PlanTextTest.raging_plan_text_is_isolated_with_a_first_strong_isolate` follows `isolate` or only changes an import.
- Why it preserves behaviour: a move. Size: about 25 lines moved, 6 imports. Risk: none beyond a missed import, which the compiler reports.
- Weight: Phases 6 to 9 add screens that will draw cards and put plan text into their own sentences; without the move each imports `ui.plan` for it.

### 4. One parser guard for the store and the importer -- APPLY-RECOMMENDED

- Where: `PlanStore.parseStored` (`main/data/PlanStore.kt:163-177`) and `PlanImporter.parse` (`main/data/PlanImporter.kt:134-149`). Both encode one trust-boundary policy, each with its own KDoc: an unchecked exception or a stack overflow from reading or parsing is a refusal, and any other error (out of memory) is not caught.
- Change: one internal helper in `data`, for example `internal inline fun <T : Any> orNullWhenItFails(block: () -> T?): T? = try { block() } catch (ignored: RuntimeException) { null } catch (ignored: StackOverflowError) { null }`, with the policy's KDoc once. `parseStored()` becomes `orNullWhenItFails { readActive()?.let(parseActive) }` (the read stays inside the guard, as now); `PlanImporter.parse` uses `orNullWhenItFails { parser(bytes) }`.
- Why it preserves behaviour: the same two catch clauses around the same calls; the `ignored` names keep detekt's `TooGenericExceptionCaught` quiet as they do today.
- Size: about 12 lines and one KDoc paragraph removed. Risk: low; `PlanStoreTest`'s planted parsers and `PlanImporterTest.raging_a_parser_that_throws_is_a_refusal_not_a_crash` and `raging_a_parser_that_runs_out_of_memory_is_not_swallowed` cover both.
- Weight: Phase 6 adds stores that are read at every start; each would copy whichever guard is nearer.

### 5. Shared fixtures for a renamed sample and a candidate -- APPLY-RECOMMENDED

- "The sample with another id and name" is written five times: as bytes at `test/data/PlanStoreWriteTest.kt:33-42`, `test/ui/settings/ImportFlowTest.kt:46-55`, `test/ui/MainActivityShareTest.kt:58-64`, `test/ui/plan/PlanViewModelTest.kt:169-176`, and as a `Plan` at `test/ui/settings/SettingsScreenTest.kt:43-51`. Add `fun renamed(id: String, name: String): JsonObject` and `fun bytesOf(json: JsonElement): ByteArray` to `PlanFixtures` (`test/domain/plan/PlanFixtures.kt`); `bytesOf` also replaces `PlanRuleTest`'s private `json` (`test/domain/plan/PlanRuleTest.kt:101`) and the `.toString().encodeToByteArray()` chains at `test/data/PlanImporterTest.kt:46-51, 155-160` and `test/ui/settings/ImportFlowTest.kt:100-106`.
- "A `PlanCandidate` from bytes" is written three times: `test/data/PlanStoreWriteTest.kt:44-45`, `test/ui/settings/ImportFlowTest.kt:415-416`, `test/ui/plan/PlanViewModelTest.kt:169-183`. Make it one `internal fun candidateOf(bytes: ByteArray): PlanCandidate` in a small file under `test/data/` (the type belongs to `data`, and `PlanFixtures` stays domain-only).
- Why it preserves behaviour: test code only; the same values reach the same assertions. Size: about 45 lines removed, 10 added. Risk: low.
- Weight: this is Phase 4 simplification 4 again; Phase 6's store tests will need the same two helpers.

### 6. One spelling of the expected isolate in tests -- APPLY-RECOMMENDED

- `test/ui/plan/PlanScreenTest.kt:94` has `private fun iso(text)`. The Phase 5 tests spell `${Char(0x2068)}...${Char(0x2069)}` by hand nine times: `test/ui/MainActivityShareTest.kt:120, 126, 197, 219, 280, 285`, `test/ui/YawtaAppTest.kt:165`, `test/ui/settings/ImportDialogsTest.kt:89, 101`.
- Change: move `iso` (built from code points, so ktlint leaves it alone; `CLAUDE.md` Gotchas) into `test/ui/ComposeTesting.kt` as `internal`, with `PlanScreenTest`'s two code point constants, and use it at all nine sites. Keep the tests off the production `isolate`, so the expected text stays independent of the code under test.
- Size: one function moved, nine lines shorter. Risk: none.

### 7. Tests run the store's real move -- APPLY-RECOMMENDED

- `test/ui/settings/ImportFlowTest.kt:57` gives the store `commit = { from, to -> from.renameTo(to) }`: a rename that ignores its own failure and is not what the app runs. `test/data/PlanStoreWriteTest.kt:47-55` copies the production `moveAtomically` (`main/data/PlanStore.kt:211-217`) as its private `move`. `test/ui/plan/PlanViewModelTest.kt` already uses the store's default under Robolectric.
- Change: both helpers pass `commit` only when a test plants a failure, for example `store()` with the default and `store(commit)` for the planted ones, so every other test runs `ATOMIC_MOVE`. In `PlanStore` itself, `setAside` (`main/data/PlanStore.kt:191-199`) writes the same `Files.move(..., ATOMIC_MOVE)` inline; it can call `moveAtomically(activeFile, badFile)`.
- Why it preserves behaviour: production code is unchanged apart from `setAside` calling the identical function. Size: about 12 lines. Risk: low. QA: run `test`; a red `ImportFlowTest` would mean the flow's tests were passing on a move the app never makes.

## OPTIONAL

### 8. Remove the seven rule-id constants the enum repeats -- OPTIONAL (follows 1)

- Where: `PlanRules.ENCODING`, `JSON`, `DEPTH`, `DUPLICATE_KEY`, `SCHEMA_VERSION`, `CHARACTERS`, `NUMBER` (`main/domain/plan/PlanError.kt:63-88`, leaving the limits in place). `PlanRule` (`main/domain/plan/PlanRule.kt:89-107`) takes the strings as literals.
- After finding 1 no production code reads them; 36 test references do (`PlanHostileInputTest` 13, `PlanValidationTest` 10, `PlanImporterTest` 6, `PlanFreeTextTest` 5, `PlanParserTest` 1, `ImportDialogsTest` 1), each becoming `PlanRule.X.id`. Four KDoc links (`JsonShapeScan.kt:8, 10`, `JsonNumbers.kt:12`) point at the entries instead.
- Why optional: mechanical and wide, for the last of the three spellings. Risk: low.

### 9. One dialog shape for a refusal and a notice -- OPTIONAL

- Where: `RefusedDialog` and `Notice` in `main/ui/settings/ImportDialogs.kt:118-169`. Both are an `AlertDialog` with a title, a `Column` spaced 8 dp of lines, the "current plan is unchanged" line, and an OK button.
- Change: `Notice(@StringRes title: Int, lines: List<String>, onDismiss)`; `RefusedDialog` computes its three lines and calls it; the unreadable notice passes one line and the two failures none.
- Behaviour-preserving: the same texts in the same order with the same spacing. Size: about 12 lines removed. Risk: low; `ImportDialogsTest` covers every state.

### 10. One helper for a one-shot snackbar -- OPTIONAL

- Where: the recovered-plan message (`main/ui/YawtaApp.kt:64-71`) and `ImportMessage` (`main/ui/YawtaApp.kt:106-125`) both show a text once in the snackbar and then call back.
- Change: generalise `ImportMessage` to `SnackbarMessage(text: String?, snackbar, onShown)` and call it twice, once with `stringResource(R.string.data_reset).takeIf { recovered }`.
- Behaviour-preserving: the effect's key changes from a Boolean to the text that is null exactly when the Boolean is false. Size: about 8 lines. Risk: low; `YawtaAppTest` covers both messages.

### 11. Drop `UnreadableReason`, which no screen reads -- OPTIONAL, the lead's call

- Where: the enum (`main/data/PlanImporter.kt:35-42`), the private `Read` type that exists to carry it (`PlanImporter.kt:99-108`), `ImportCheck.Unreadable.reason`, and `ImportUiState.Unreadable.reason` (`main/ui/settings/ImportFlow.kt:44-51`). The dialog shows the same text for both values (`ImportDialogs.kt:56-58`).
- Change: `ImportCheck.Unreadable` and `ImportUiState.Unreadable` become data objects; `readBytes` returns `ByteArray?`.
- Size: about 30 lines removed; seven test assertions drop the argument. Risk: low.
- Why optional: it changes two public constructors (the work order counts that as a signature change), and `PlanImporterTest` stops telling an open failure from a read failure, though both tests still check that each is an outcome and that the stream is closed. A later phase that wants to log the difference would add it back.

### 12. Give the Settings screen only what it uses -- OPTIONAL

- `SettingsScreen` (`main/ui/settings/SettingsScreen.kt:60-98`) takes all of `ImportActions` and uses two of its five members; `ImportActions` (lines 38-53) is documented as "What the Settings screen can ask for" while its main users are the import dialogs.
- Change: `SettingsScreen(state, onPick, onRestoreSample)`; move `ImportActions` beside `ImportDialogs` with a doc that names both users.
- Behaviour-preserving. Size: about 10 lines. Why optional: a signature, and the same choice Phase 4 simplification 9 left optional.

### 13. Members only tests read, or nobody reads -- OPTIONAL

- `PlanCandidate.size` (`main/data/PlanImporter.kt:28-29`): read only by `test/data/PlanImporterTest.kt:31`, whose next line compares the whole bytes. Delete both lines.
- The defaults `imports = ImportUiState.Idle` and `actions = ImportActions()` of `YawtaApp` (`main/ui/YawtaApp.kt:59-60`): both callers pass both.
- `SETTINGS_LIST_TAG` (`main/ui/settings/SettingsScreen.kt:35-36, 68`): set, never queried; the Settings tests scroll by node. Keep it if the lead prefers every screen's list to carry a tag, as Plan and Notes do.
- Size: about 6 lines. Risk: none.

### 14. Test helpers within one source set -- OPTIONAL

- In `test`: `nav(label)` is written in `test/ui/YawtaAppTest.kt:77` and `test/ui/MainActivityShareTest.kt:107`; `waitFor` and `waitGone` (`MainActivityShareTest.kt:99-103`) fit beside them in `test/ui/ComposeTesting.kt`.
- In `androidTest`: the banner text is a constant twice (`androidTest/ui/ColdStartTest.kt:90`, `androidTest/ui/PlanImportTest.kt:146`); `activeFile` twice (`androidTest/ui/NotesLoadTest.kt:51`, `PlanImportTest.kt:47`); "wait until this text shows" four times (`ColdStartTest.kt:65`, `NotesLoadTest.kt:71, 73, 86`, `PlanImportTest.kt:71-75`). `TestPlanFiles` or a small helper file holds them. `PlanImportTest.kt:64, 145` names the activity as a string; `MainActivity::class.java` is the same class in the same process.
- `ImportFlowTest` still calls the flow a `model` (`model()`, `ImportFlow.shown()`, `happy_a_new_model_over_the_same_store_starts_idle_and_imports_nothing`), left from the view model it was before commit `d06b96f`; `flow` reads truer.
- Size: about 25 lines. Risk: none.

### 15. Docs -- OPTIONAL

- Why `TestPlanProvider` is Java is written in five places: `CLAUDE.md:139` (Gotchas), `TESTING.md:38`, the provider's class doc, `app/src/androidTest/AndroidManifest.xml`, and the spec section 11 callout. Keep the Gotcha and the class doc; cut the `TESTING.md` sentence "That provider is written in Java: ... fails to load." to "(written in Java; `CLAUDE.md` Gotchas say why)". About 40 words.
- `CHANGELOG.md`, the first `Added` bullet under `[Unreleased]` is about 230 words and carries implementation detail (the temporary file, the atomic rename, the recents-list redelivery) into what becomes the permanent `[0.3.0]` release notes. The lead reads that section at ship anyway; trimming it to what a user sees there is the cheaper moment.
- `app/src/test/manual/MT-005-import-through-the-picker.md`: the precondition "`build/mt-005/` does not exist" and the closing "delete `build/mt-005/` if it exists" name a directory no step creates.
- `docs/phases/5/reports/implementer.md:39, 94` says `PlanRule` has 33 entries; it has 32.

### 16. Small code things, each a line or two -- OPTIONAL

- `main/ui/settings/SharedPlan.kt:84-90`: `acceptable` asks the package manager before it checks the scheme, so a `file` or other URI with an authority costs a package manager query before it is refused. Fold `uri.scheme == ContentResolver.SCHEME_CONTENT` into `textOk`. The same three checks, the same result; every defence stays. This is the security lane's code; the lead may leave it to them.
- `main/domain/plan/NoteReader.kt:54-55, 65-73`: `textBlock(obj, at, maxLength, multiline)` is always called as `(SHORT_TEXT, false)` or `(TEXT, true)`; one Boolean (or `freeText` versus `string` chosen inside) says it once.
- `main/ui/settings/ImportDialogs.kt:57`: `Notice` takes a resolved `String?` for its line where its title is a `@StringRes Int`; one form for both (moot if finding 9 is taken).

## DO-NOT-APPLY

### 17. `problemText` as an exhaustive `when` -- DO-NOT-APPLY

It would make the enum's comment true by compiler rather than by test, but a `when` of 32 branches exceeds detekt's `CyclomaticComplexMethod` default threshold of 15 (`config/detekt/detekt.yml` keeps the defaults; INFERRED from detekt 1.23's defaults, not run), and a suppression needs an issue link to pass the `banned` step. The map plus `ImportTextTest` is the cheaper check; finding 2 corrects the comment instead.

### 18. `freeText` as a member of `JsonValues` -- DO-NOT-APPLY

It is the one reader defined outside the class (`main/domain/plan/JsonValues.kt:193-197`). Inside, it would be the class's eleventh function, which is detekt's `TooManyFunctions` default threshold for classes (INFERRED, not run). The extension is the tool's shape, not the author's.

### 19. Merging `cancel` into `dismiss`, or dropping `reading?.cancel()` -- DO-NOT-APPLY

`ImportFlow.dismiss` (`main/ui/settings/ImportFlow.kt:170-177`) does nothing while reading or saving, so a late snackbar callback cannot end a newer read; `cancel` (lines 162-168) acts only while reading. Different guards on purpose. `generation` alone would keep the results right, but cancelling the job stops a queued read before it opens its source, so two shares in a row open only the second; that is observable by the sender.

### 20. Reading the stored plan through `PlanImporter.check` -- DO-NOT-APPLY

It would leave one read-and-parse path for stored and imported files. But the store's read runs on every start (Phase 4's 154-second lesson), the importer copies the bytes into a `PlanCandidate` whose size check a planted test parser could trip, and the owner of the start-up trust boundary would move from the store to the importer. Finding 4 shares the part that is duplicated without any of that.

### 21. Dropping `PlanCandidate`'s own size check -- DO-NOT-APPLY

`main/data/PlanImporter.kt:24-26` repeats V-08 in a constructor. It is the carried deliverable "bound what import writes", with its own test (`PlanStoreWriteTest.raging_a_candidate_larger_than_a_plan_may_be_is_refused_at_construction`).

### 22. `kotlinx-coroutines-test` instead of `QueueDispatcher` -- DO-NOT-APPLY

`test/ui/settings/ImportFlowTest.kt:418-434` is 15 lines; the library is a new dependency, which the work order puts out of scope.

### 23. One helper source set for `test` and `androidTest` -- DO-NOT-APPLY

`app/build.gradle.kts` declares no shared source set, and the copies across the two (a wait, a navigation item, the active file) are one-liners. A build change for them costs more than it saves.

### 24. Serving the app's own sample from the test provider -- DO-NOT-APPLY

`app/src/androidTest/assets/e2e/sample.plan.json` (361 lines) is a committed copy with a byte-identity test (`test/data/SampleAssetTest.kt`), the same pattern Phase 4 used for the app's own asset. Reading the app's asset from the test APK's process needs the target package's context across processes and package visibility, and is not smaller.

### 25. Removing a filter type, `singleTop`, or the authority's text check -- DO-NOT-APPLY

`text/json` is not produced by the emulator's Files app but the goal names all four types and X-12 stays INFERRED for other file managers. `singleTop` decides which task a share lands in, which a user sees. The text check in `acceptable` is a second line behind the provider resolution of `0ddb2c9`. Each is a defence or observable behaviour.

### 26. `ImportUiState.Refused` without `PlanError` -- DO-NOT-APPLY as a simplification

`Refused` carries the whole `PlanError` (`main/ui/settings/ImportFlow.kt:36-42`), file-quoting `message` included, into the UI layer, where the dialog never reads it. Carrying `path` and `rule` only would make "never shown" a fact of the type, but it changes a public constructor and turns `ImportDialogsTest.raging_what_the_file_says_never_reaches_the_screen` into a test that cannot fail. It is a design choice for the security lane to weigh, not a cut.

### 27. Folding `SampleBannerTest` into `PlanScreenTest` -- DO-NOT-APPLY

It would save a 15-line setup, but `PlanScreenTest`'s `state()` fixes `isSample = true` for every test there; the banner tests need both values. One file per feature is fine.

## Left alone, and why

- `ImportFlow` keeps both `candidate` and the `is ImportUiState.Confirm` check in `confirm()` (`ImportFlow.kt:138-150`); on the main thread they say the same thing. It is a cheap belt on the only path that writes.
- The restore confirmation is local `rememberSaveable` state in `SettingsScreen`, while the import confirmation lives in the process-wide flow. Restore asks before any work starts and depends on no file, so it needs no process-wide state.
- `PlanStore.sweepStaleTemporaries` (`PlanStore.kt:137-148`) is the only thing that removes a temporary file a killed process left.
- The `SectionHeader` top padding in `main/ui/notes/NotesScreen.kt` is the cheapest way to keep 28 dp between sections once every block is its own lazy item.
- The nine-line comment on the `ACTION_SEND` filter in `app/src/main/AndroidManifest.xml` repeats spec section 7, but it sits where someone edits the filter.
- The spec callouts repeat a few measurements (the Notes screen's 5.3 to 0.7 seconds is in sections 8 and 11, the changelog, and a code comment); each sits where a reader of that section needs it, which is how Phase 4 simplification 16 ruled.
- `TestPlanProvider`'s list of three file names: the provider is exported on the test device, and the list is cheaper than reasoning about which asset names `getLastPathSegment` can produce.
- Comments: the ones I read carry a reason, a spec reference, or a measurement; apart from the two in finding 2, none restates its code closely enough to cut.
