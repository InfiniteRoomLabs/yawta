# Phase 5 (plan-import) -- implementer report

Branch `phase-5/plan-import`, draft pull request 7. Written by the implementer on 2026-12-14. Every claim below is from a command run in this session; what was not run is said so.

## Commits (`git log --oneline main..HEAD`)

```
9e36836 fix(plan-import): read through the application's resolver; say which filter claim is inferred
8c1b979 docs: Phase 5 spec callouts, X-12, MT-005, README, changelog, gotchas
87644c5 test(plan-import): E2E-08 and E2E-09 through the share intent, E2E-01 banner, Notes load
d06b96f refactor(plan-import): one import flow for the whole process
cc8281f fix(notes): every note block is a lazy item
fd0b239 feat(plan-import): Settings plan section, import flow, share target, sample banner
ffde6e3 feat(plan-import): the plan store writes, restores the sample, and the importer checks files
e9174d2 feat(plan-import): allow line feeds and tabs in free text, one enum for rule ids
d272694 docs(phase-5): record the premise check and the Phase 4 ship results   (the lead's, before this work)
```

This report is committed after them. `git diff main..HEAD` touches nothing under `.github/`, `scripts/`, `mise.toml`, `gradle/`, or `app/build.gradle.kts`. The one change outside `app/src` and the docs is the architecture model.

## Gate

`mise run check > build/impl5-gate.log 2>&1` on a clean tree at `9e36836`: exit 0, all eight steps (`fmt lint banned test cover build e2e arch`) and `check.sh: all OK`.

- After the authority fix (last commit): gate exit 0 again, 292 unit tests, 5 device tests, `app` 98.80 and `domain` 98.65 percent of lines. The figures below are from the run before it, except where this line says so.
- Unit and Robolectric tests, from the result files under `app/build/test-results/testDebugUnitTest`: 287 tests, 0 failures, 0 errors, 0 skipped. By tag (test functions in `app/src/test` and `app/src/androidTest`): happy 82, sad 61, raging 56, edge 60, corner 33.
- Device tests (`e2e`, managed device `api37`), from `app/build/outputs/androidTest-results/managedDevice/debug/api37/TEST-api37.xml`: 5 tests, 0 failures, 0 skipped: `ColdStartTest` (E2E-01), `PlanImportTest` x3 (E2E-08 twice, E2E-09), `NotesLoadTest` (E2E-10).
- Coverage, from the `cover` step: `app` 98.80 percent of lines, `domain` 98.65 percent of lines. The gate prints lines only; the branch floor of 90 percent for `domain` is enforced by Kover's verify, which passed. I did not read a branch percentage.
- One oddity, not explained: the first complete gate run (at `8c1b979`) printed `check.sh: all OK` while my wrapper reported exit 1; the log had no error line and the tree was clean. Two later runs (the second at `8c1b979`, the last at `9e36836`) reported exit 0 with the same steps. The numbers above are from the last one.
- CI: the pull request's `check` run passed on `8c1b979` (run 49436773939). The `Dependency metadata` workflow did not start (no dependency or catalog change). A run on `87644c5` was cancelled by the next push. The result for the final commit of this report is in the final message.

## Deliverables

| Deliverable | Result | Evidence |
|---|---|---|
| Settings plan section (F-13) | Done. Name, id, item count, source (bundled sample or imported), Import plan, Restore sample plan (asks first, disabled while the sample is active, removes `active.json` only). One line says the other groups arrive later. | `SettingsScreenTest` (9 tests, both themes, font scale 2.0 at 320 dp, 48 dp buttons), `PlanStoreWriteTest`, E2E-08 restores the sample through the dialog |
| Import flow (F-14), one flow, two entry points | Done. `ImportFlow` (process-wide), `PlanImporter` (bound of 262145 bytes, off the main thread, parser, no outcome throws), `PlanStore.replace` (temporary file in the same directory, fsync, `ATOMIC_MOVE`). The picker uses `OpenDocument` with `*/*`; the share uses the `ACTION_SEND` filter with the four types and decides by parsing. | `PlanImporterTest` (17), `ImportFlowTest` (21), `PlanStoreWriteTest` (18), `MainActivityShareTest` (12), E2E-08 |
| Overlaps and consumed once | Done. Latest request wins the screen; a write that started finishes; same file twice asks once; recreation, process recreation (saved state), and the recents redelivery (`FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY`) never import again. | `ImportFlowTest` corner tests; `MainActivityShareTest.corner_*`; `SharedPlanTest.raging_an_intent_the_system_re_delivers...` |
| Errors from the app's resources per rule id | Done. `domain.plan.PlanRule` is the one form (an enum, 33 entries); `problemText` maps it; `PlanError.message` is never shown or logged. The pointer is cut at 60 characters, control, direction, format, separator, private-use, unassigned characters and lone surrogates are written as `\uXXXX`. | `PlanRuleTest` (every rule has an input that reports it; every reported id is known), `ImportTextTest` (every rule has its own text), `ImportDialogsTest.raging_what_the_file_says_never_reaches_the_screen` |
| Sample banner, E2E-01 expects it | Done. Between the week strip and the day title. | `SampleBannerTest`, `ColdStartTest` |
| Line feed and tab (lead decision) | Done: validator (`JsonValues.freeText`), spec section 5 callout dated 2026-12-14 ("lead decision, the owner may reverse it"), note in `docs/reference/README.md`; the schema file is unchanged. See "Decisions" for which fields. | `PlanFreeTextTest` (10) |
| Carried: `ATOMIC_MOVE` | Done: the set-aside move uses it; the Phase 4 callout is now true and says so. | `PlanStoreTest` (unchanged, passes on Windows), spec section 6 callout |
| Carried: bound what import writes | Done: only a `PlanCandidate` is written, its constructor refuses more than 262144 bytes, and only `PlanImporter` makes one. | `PlanStoreWriteTest.raging_a_candidate_larger_than...` |
| Carried: hostile inputs | Done in tests: `schemaVersion` of 200000 characters, a property name of 100000 characters used twice, the long-number plan (`1.` and as many zeros as fit under the limit, which must now be refused as `number`); each refused in under 5 seconds on the JVM (the test bound), messages shorter than 300 characters. Not run on the device (see "What I did not do"). | `PlanImporterTest.raging_*` |
| Carried: the Notes screen | Measured on the managed device with the most crowded valid plan (12 sections x 50 bulleted blocks x 30 entries, fits the size limit): opening Notes took 5277 ms with a section as one lazy item. Every note block is now a lazy item: 676 to 687 ms, and a jump to any later section takes 218 to 373 ms. | `NotesLoadTest` (E2E-10, committed), `NotesScreenTest.raging_a_section_of_fifteen_hundred_entries_composes_only_the_blocks_in_view` |
| Tests under the taxonomy | Done for the state machine, the store's write path (a failed move that leaves the old plan, two stores over one directory, two writers at once), Settings (both themes, font scale 2.0), error texts. | see Gate |
| E2E-08, E2E-09 | Done on the managed device, through the share intent. The files are synthetic and served by a provider in the test APK only. | `PlanImportTest` |
| MT-005 | Written in the agent-ops format, `.results` empty, not run. | `app/src/test/manual/MT-005-import-through-the-picker.md` |
| Manifest | The `ACTION_SEND` filter, and `android:launchMode="singleTop"` (an attribute, see "Surprises"). The `build` step's manifest check passed: no permission, `MainActivity` the only exported component. | gate `build` step |
| Architecture | `android` (`#external`) with `yawta.ui -> android` and `android -> yawta.ui`, `arch:gen` output committed with it; `arch` passes. | `docs/architecture/` |
| Version, changelog, docs | `[Unreleased]` entries (Added, Changed); README ("Import your own plan"); CLAUDE.md (5 gotchas); TESTING.md (the provider, MT-005); spec callouts below; X-12 updated. | commits `8c1b979`, `fd0b239` |
| Acceptance on the managed device: sharing the sample plan file imports it | Done: `PlanImportTest.happy_the_sample_plan_file_shared_to_the_app_is_confirmed_and_becomes_the_active_plan` shares a byte-identical copy of the sample, confirms, and checks that the stored `active.json` equals the bundled sample's bytes. Also done by hand through the Files app on the emulator (below). | `TEST-api37.xml` |
| The reminders prompt (D-8) | Not built, as told. | |

## Spec callouts added (all dated 2026-12-14)

- Section 4, after the Phase 4 callout (F-13, F-14): what Settings shows, how "training days" is counted, that nothing stores progress yet, the banner, what a refusal shows.
- Section 5: the lead decision (line feed and tab; the second question of the Phase 4 callout decided as no for direction controls); `PlanRule` as the one form of rule ids; `PlanError.message` never shown.
- Section 6: the write path, `ATOMIC_MOVE` for the set-aside move, the temporary file sweep, `revision`.
- Section 7: what the emulator's Files app delivers (X-12), the filter without a `scheme`, the URI checks, no permission, `singleTop`, a new task on every share.
- Section 8: the Settings screen; the Notes blocks as lazy items with the measurement.
- Section 9: `ImportFlow` is process-wide, the overlap rules, the `android` element, `data` uses flows.
- Section 11: E2E-08, E2E-09, E2E-10, the test APK's provider, what the Robolectric tests cover; E2E-10 row added to the table (the table now has ten rows).
- Section 17, X-12: CONFIRMED for one app.

## X-12 observation

On the repository's emulator (API 37, `com.android.documentsui`), run by hand: a `.json` file in Downloads shared from the Files app started `cmp=com.infiniteroomlabs.yawta/.ui.MainActivity` with `act=android.intent.action.SEND`, `typ=application/json`, `flg=0xb080001`, the content URI as `dat`, in `clip`, and in the extras (read from `adb logcat`, `ActivityTaskManager: START u0 {...}`). A copy named `.txt` arrived as `text/plain` (and the share sheet listed yawta), a copy named `.bin` as `application/octet-stream`. All three opened "Import this plan?" with `Sample Week`, 5 training days, 9 items. `text/json` was not produced. X-12 is CONFIRMED for this file manager and INFERRED for others; the spec says so. The emulator I started for this (outside the gate, for the observation and the Notes measurement) was stopped with `adb emu kill`; `adb devices` listed nothing before each gate run.

## Decisions I made that the lead may want to look at

- Which fields allow a line feed and a tab: the ones in the goal's list, taken as the schema's `text` fields minus `tagline`, `meta`, and `lead`. Allowed: item `cue`, plan `summary`, day type `summary`, note paragraph `text`, list entry `text`, definition `text`, footnote `text`. Single-line: names, titles, labels, units, `dose`, `tagline`, `meta`, `lead`, `term`, subheading `text`. If the owner wants `tagline`, `meta`, or `lead` multi-line it is a one-word change per call site.
- The import flow is one object in `AppContainer`, not a view model. I first wrote a view model per activity, then watched the Files app start a second task and a second `MainActivity` on every share (two shares left tasks #20 and #22), which would have shown two confirmations in two places. `singleTop` stays for senders that do not ask for a new task.
- The picker asks for `*/*`. A type list would hide a plan from a file manager that declares an unusual type, and the parser decides anyway.
- `ImportUiState.Refused` carries the first `PlanError` and the count. At 20 the dialog says "Problems found: at least 20." since the validator stops there.
- `PlanStore.replace` takes a `PlanCandidate`, not bytes, so nothing unvalidated can be written through the public API (the constructor is `internal`, which the one module does not enforce; the tests construct one directly for the size check).
- Lint refuses "%d followed by words" in a plain string, so the problem texts put the number last ("... (levels allowed: 16)"). The wording is a little stiff for that reason.
- A share with no file (text only, no `EXTRA_STREAM`) shows "The file could not be read". I did not import `EXTRA_TEXT`; a plan pasted as shared text is not supported.

## What surprised me

- The Files app asks for a new task on every share (see above); the Robolectric tests could not have shown that.
- A Kotlin `ContentProvider` in the test APK crashes its process: the provider runs in the test package's own process, which has no Kotlin runtime (`ClassNotFoundException: kotlin.collections.SetsKt`). The provider is Java. The package-visibility rules did not get in the way: the app, running as the instrumentation, opened the test APK's provider by authority.
- ktlint rewrites the escapes of invisible and printable characters (U+2068, U+202E, an emoji) in Kotlin strings into the raw characters, which puts invisible direction controls into the source. All test strings are now built from code points, and a `grep` for non-ASCII characters in the sources is clean. Recorded in CLAUDE.md.
- The first Notes measurement looked like a disaster for both layouts. `performScrollToNode` scans items one by one, so each step took 9 to 60 seconds even after the change; only the "open" figure compared like with like (5.3 s to 0.7 s). I replaced the scroll with a jump by index for the committed test and say in the spec that only the opening number is a before and after.
- The unit tests of a screen that has a snackbar over the button under test fail silently: the click lands on the snackbar. The test waits for it to go.

## What the review lanes should look at hardest

1. `app/src/main/kotlin/com/infiniteroomlabs/yawta/ui/settings/SharedPlan.kt` and `MainActivity.handle`: the share intent as an attacker's entry point, re-checked after the lead's finding on the authority: an authority with user information (`user@host`) is refused; the provider is decided by `PackageManager.resolveContentProvider` (refused when it does not resolve or belongs to this package), with the text check kept as a second line; tests cover the user-info forms, mixed case, an alias authority of the own package, and `com.infiniteroomlabs.yawtaother`. What it accepts (a `content` URI whose provider is another package's), what it ignores (other actions, the recents redelivery), and what it never reads (the type, the display name, `EXTRA_TEXT`, clip data). Whether `openInputStream` on a hostile `content` URI can do anything but give bytes or fail: the read is bounded at 262145 bytes and runs on `Dispatchers.IO`, but a provider that blocks forever leaves a thread parked; the user can cancel and the result is dropped, the thread is not interrupted.
2. `ImportFlow` (concurrency): `generation`, `supersede`, `candidate`, and the rule that a write which started finishes while a newer request keeps the screen. It must be used on the main thread; `AppContainer` gives it `Dispatchers.Main.immediate`.
3. `PlanStore.replace` on a real Android file system: `File.createTempFile` in `files/plan/`, `FileOutputStream.fd.sync()`, then `Files.move(..., ATOMIC_MOVE)` over an existing file. I ran it on Windows (JVM tests) and on the emulator (E2E-08 stores and re-reads it), not on every file system. `restoreSample` is `Files.deleteIfExists`.
4. The test APK's exported provider (`app/src/androidTest/AndroidManifest.xml`): it is in the test APK only; please confirm the release APK's merged manifest has no provider of it (the `build` step's manifest check passed for debug and release).
5. `PlanRule` against the parser: `PlanRuleTest` finds every id the parser emits through 33 hand-made inputs, which is the proof that no id is missing only as far as those inputs reach; a rule id the parser can emit that has no input there would show as "general text" in the dialog, not as a failure.
6. The `characters` rule change (`JsonValues.string`, `firstBadCharacter`): carriage return is still refused in free text; a lone surrogate is still refused everywhere.
7. The text on the confirmation and the snackbar: the plan's name is shown as written (isolated in the snackbar and the "Where" line, plain in the dialog title block); nothing else of the file's reaches the screen.

## What I did not do

- No hostile input was run on the device other than the crowded Notes plan: the importer's parse of the 200000-character `schemaVersion`, the 100000-character property name, and the long-number plan ran on the desktop JVM only. The Phase 4 lesson says the device figure is the finding; a device test of those three would need the files in the test APK (the long-number one is 256 KB) and was not written. QA should run them through the share intent on the managed device.
- After the authority fix I re-ran the Files app share by hand on the emulator (the confirmation opened, so the provider of the Files app resolves for this app), and E2E-08 and E2E-09 resolve the test APK's provider. A sender whose provider the package manager hides from this app (package visibility, no `<queries>` in the manifest) would be refused as unreadable; I saw none.
- The share-sheet chooser was driven by hand for `.json`, `.txt`, `.bin` only; no other file manager or app was tried.
- MT-005 (the system picker) is not run: the picker's own screens were not looked at by me, and the Robolectric test only checks the intent the app starts (`ACTION_OPEN_DOCUMENT`, type `*/*`) and what happens with its result.
- No release, no tag, no secret read, no physical device, no change to `.github/`, scripts, the roadmap, or spec section 3. `docs/progress.md` and `GOAL.md` are the lead's and were not touched.

## Fix round (2026-12-15)

One commit, `fix(plan-import): apply the review-gate findings`, on top of `e41a89b`. The authority was QA's report (`docs/phases/5/reports/qa.md`). Two implementers worked on it: the first applied most of the findings and stopped before committing (its last gate run, on the dirty tree, was green on all eight steps); the second established from the diff what that work does, corrected one fix that did not work, fixed a test that could fail at random, finished the docs, and committed. Logs named below are under `build/` (not tracked).

### QA findings

| # | Finding | Result | What was done | Evidence |
|---|---|---|---|---|
| 1 | BLOCKING: a message that ends in a background task closes a newer question | fixed | `ImportFlow.messageShown(shown)` clears only when the current state is `shown` by identity; `ImportActions.onMessageShown`; `ImportMessage` keys its effect on the state and acknowledges that state; `dismiss()` stays for the dialogs | `ImportFlowTest.corner_a_message_shown_after_a_newer_question_arrived_leaves_the_question_open`, `corner_an_older_message_of_the_same_name_does_not_clear_a_newer_one`, `MainActivityShareTest.corner_a_message_that_ends_in_a_task_in_the_background_leaves_a_newer_question_open` (two activities, the first moved to `CREATED`, 40 s of the test clock); `YawtaAppTest` expects `onMessageShown`. With `messageShown` set back to clearing whatever is current, all three fail (the two-activity test: expected `Confirm(Second Plan, ...)`, was `Idle`; `fix5b-bite-b1b3.log`); restored, they pass |
| 2 | BLOCKING: rule ids in three forms | fixed | `ErrorSink.report(at, rule: PlanRule, message)` stores `rule.id`; every literal and `PlanRules` id constant at a report site is a `PlanRule` entry, `stringIn` defaults to `PlanRule.ENUM`, `PlanImporter` uses `PlanRule.JSON.id`; the `PlanRule` KDoc says what is true (simplification 2) | `git grep -nE 'report\([^,]+, *"' app/src/main` prints nothing. The guard is the type: a planted `sink.report(at, "patern", ...)` in `JsonValues.time` stops `compileDebugKotlin` ("Argument type mismatch: actual type is 'String', but 'PlanRule' was expected", `fix5b-bite-b2.log`); removed. The seven `PlanRules` id constants stay, as the source of those seven entries' ids and for the tests that name them (simplification 8, optional, carried) |
| 3 | BLOCKING: plan text escapes the isolate | fixed | `isolate` (now `ui/Isolate.kt`) drops a U+2069 that closes no isolate the text opened and closes any isolate the text leaves open, so an override stays inside the app's isolate | `PlanTextTest.raging_plan_text_cannot_close_or_leave_open_the_isolate_around_it`; with `isolate` set back to the plain wrap it fails (expected `[8296, 65, 8238, 66, 8297]`, was `[8296, 65, 8297, 8238, 66, 8297]`, `fix5b-bite-b1b3.log`); restored, it passes. Not rendered on the device again |
| 4 | Provider that never answers | fixed | QA's close-on-end form: the opened stream is closed at the deadline (30 s), on a newer request, and on Cancel; reads run on `Dispatchers.IO.limitedParallelism(4)`. Added on top: an open that never returns is given up on 2 s after the deadline (`CLOSE_GRACE_MS`) with "The file could not be read", its thread left parked in the view | `ImportFlowTest.raging_a_source_that_never_answers_is_ended_by_closing_its_stream_at_the_deadline`, `raging_a_source_whose_open_never_returns_is_given_up_on_after_the_deadline_and_the_grace`, `raging_a_newer_share_closes_the_stream_of_a_read_that_never_answers`, `raging_cancelling_a_read_that_never_answers_closes_its_stream`, all on latches (no sleep). Not measured on the device in this round: QA measured its own close-on-end form there; this form adds the grace |
| 5 | Start time with the largest plans | partly | `NotesLoadTest` asserts launch -> the plan's name in under 30 s as its first step | The release-build measurement and the decision on the parse are carried to Phase 10 (`docs/progress.md`) |
| 6 | E2E-09 passes if a refusal removes the plan | fixed | E2E-09 writes the test APK's small plan to `active.json` first, then asserts the stored bytes unchanged, "E2E Small Plan" shown, and no banner | QA's run of this form against the planted `restoreSample()` mutation failed (`build/qa5/q7-bite-e2e.log`); not planted again here; passes on the managed device in the gate |
| 7 | Picker path reads a `file:` URI of the app's own storage | fixed | `isAcceptableSource` decides both entry points; a refused pick shows "The file could not be read" | `MainActivityShareTest.raging_a_picker_result_that_names_the_apps_own_storage_is_refused_like_a_share` (QA's scratch case, which showed "Import this plan?" before), `SharedPlanTest.raging_the_picker_goes_through_the_same_check_as_a_share` |
| 8 | Swap under the finger, no obscured-touch filter | fixed | Import is enabled 700 ms after a question appears, again for each replacing question; the confirmation says when the file came through a share; the obscured-touch filter, corrected in this round (below) | `ImportDialogsTest.raging_a_question_answers_only_after_a_moment_of_its_own_and_a_replacement_starts_it_again`, `MainActivityShareTest` (the replacing question's Import is disabled), `ImportDialogsTest.raging_the_confirmation_does_not_take_a_tap_another_window_covers`, the two from-share texts. The overlay case on a device was not run (it needs a second app) |
| 9 | U+2028 in a name | fixed | `characters` refuses U+2028 and U+2029 in every string, free text included | `PlanFreeTextTest.raging_a_line_or_paragraph_separator_is_refused_in_free_text_and_in_a_name` |
| 10 | `EXTRA_STREAM` read whatever `ClipData` names | partly | With `ClipData` present, `EXTRA_STREAM` must equal its first item's URI | `SharedPlanTest.raging_a_stream_that_is_not_what_the_clip_data_grants_is_unusable`, `happy_a_stream_that_is_the_first_clip_item_is_read`. The API 35 `ComponentCaller.checkContentUriPermission` check is carried to Phase 10 (needs a real sender) |
| 11 | E2E-08/09 skip a file manager's grant | fixed (docs), carried (test) | The KDoc of `TestPlanProvider` and `PlanImportTest` no longer says "the way a file manager shares one"; spec section 11 callout | Automating a Files-app share is carried to Phase 9.2 (`docs/progress.md`) |
| 12 | Simplification 5 as written does not compile | fixed | `PlanFixtures.renamed` returns `JsonElement` | compiles; every user passes it to `bytesOf` or `parse` |
| 13 | Navigation label breaks at font scale 2.0 (Phase 4) | carried | -- | The existing Phase 10 row now cites this finding |
| 14 | Gate exit 1 after "all OK" | nothing to fix | -- | The gate after this commit is the check |

### Simplifications (APPLY-RECOMMENDED)

| # | Result |
|---|---|
| 1 | Applied, as QA finding 2 |
| 2 | Applied: the `PlanRule` KDoc, and the `ImportFlowTest` comment no longer says 18 items |
| 3 | Applied: `cardFrame` and `CardShape` in `ui/theme/Cards.kt`, `isolate` in `ui/Isolate.kt` |
| 4 | Applied: `orNullWhenItFails` in `data/TrustBoundary.kt`, used by `PlanStore.parseStored` and `PlanImporter.parse` |
| 5 | Applied: `PlanFixtures.renamed` and `bytesOf`, `candidateOf` in `test/data/Candidates.kt`; the five files the old helpers lived in had imports the move left unused, now removed |
| 6 | Applied: `iso` in `ComposeTesting.kt`, used at the nine sites and in `PlanScreenTest` |
| 7 | Applied: `ImportFlowTest` and `PlanStoreWriteTest` use the store's own move unless a test plants a failing one; `setAside` calls `moveAtomically` |

### Corrected in this round

- The obscured-touch filter did nothing. The first implementer set `filterTouchesWhenObscured` on `LocalView.current` inside the dialog, which is Compose's `AndroidComposeView`; its `dispatchTouchEvent` handles the event itself and never calls `onFilterTouchEventForSecurity` (read in the bytecode of `ui-android` 1.13.0-beta01), and its test only read the flag back. A new test dispatches a tap carrying `MotionEvent.FLAG_WINDOW_IS_OBSCURED` to the dialog window's root view: against that form the covered tap confirmed (`fix5b-obscured-before.log`: "a covered tap does not confirm expected:<[]> but was:<[confirm]>"). The flag now goes on the dialog window's decor view (`DialogWindowProvider`), a platform `ViewGroup` whose dispatch applies it; the covered tap is dropped and the same tap uncovered confirms (`fix5b-obscured-after.log`). Recorded in `CLAUDE.md` Gotchas.
- A test could fail at random. `ImportFlowTest`'s read thread was stopped with `shutdownNow()`, which can interrupt the thread of the open-never-returns test just after its latch is released; the `InterruptedException` is not an outcome the importer expects (no app thread is interrupted), escaped as an uncaught coroutine exception, and failed the next test that uses `runTest` (`MainActivityTest`, "UncaughtExceptionsBeforeTest", in one `test` run here). The thread is now shut down without an interrupt and awaited inside the test.
- Spec: the first implementer had edited two existing callouts in place (the X-12 callout of 2026-12-14 and the Phase 4 review-gate callout of section 8) and dated its new ones 2026-12-14. Those edits are undone; the singleTop correction (code review finding 3) and the isolate note are new callouts, and every callout of this round is dated 2026-12-15. The section 11 callout said the Files-app share "is on Phase 9.2's automation list", which it was not; it is now a `docs/progress.md` row.
- Docs: the `docs/reference/` note names the U+2028 and U+2029 refusal; the changelog's Added list had a blank line inside it; `CLAUDE.md` Gotchas gained the 700 ms Import button (use `confirmImport()`) and the obscured-touch trap.

### Code review advisories outside QA's list

Applied: finding 3 (the `singleTop` wording, in the `MainActivity` KDoc, the manifest comment, and a spec correction callout) and the README part of finding 12. Not addressed, for the lead's triage: 4 (an `Invalid` result with no error), 7 (`PlanStore` reads the wall clock), 8 (the test that cannot fail and the misnamed view model test), 9 (the architecture model's `ui -> android` and `ui -> domain` labels), 10 (`active.json.bad` is not overwritten by the next import), 11 (the restore question outside the flow).

### Gate

The gate on the clean tree after this commit, the pull request's `check` run, and their counts are reported to the lead with the commit; this file is part of the commit, so it cannot hold them.
