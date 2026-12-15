# Phase 5 (plan-import) -- code review

Branch `phase-5/plan-import`, `git diff main...HEAD`, read at `e79efd9`. The brief named `18b191d`; two commits landed while this review ran (`0ddb2c9`, the authority fix of `SharedPlan`, and `e79efd9`, one line of the implementer report) and both are included. Read-only: nothing was built, run, or changed apart from this file. Every claim that needs a run is marked **QA** with the input or steps.

## Verdict: REQUEST CHANGES

2 BLOCKING, 11 ADVISORY, and 8 claims for QA. The import flow, the bounded read, the store's write path, the consumed-once logic, the error texts, and the line-feed fields are sound (see "Checked and sound" at the end). The two blocking findings are a dismissal from a background activity that can close a newer import question in another task, and the "one form of rule ids" deliverable, which is not met on the side that produces the ids. Both fixes are small.

## Findings

### 1. BLOCKING -- a finished snackbar in a stopped activity closes a newer import question in another task

`app/src/main/kotlin/com/infiniteroomlabs/yawta/ui/YawtaApp.kt:72` and `:106-125`, `app/src/main/kotlin/com/infiniteroomlabs/yawta/ui/settings/ImportFlow.kt:170-177`, `app/src/main/kotlin/com/infiniteroomlabs/yawta/ui/MainActivity.kt:48,53`.

Evidence: `ImportMessage` shows the snackbar for `Imported`/`Restored` in a `LaunchedEffect(text)` and then calls `actions.onDismiss`, which is `importFlow::dismiss`. `dismiss()` clears whatever the process-wide flow holds unless it is `Reading` or `Saving`: a `Confirm`, a `Refused`, an `Unreadable`, a `SaveFailed`. Each activity reads the flow with `collectAsStateWithLifecycle`, which stops collecting at `ON_STOP`, so a stopped activity keeps its last value and its effect is never cancelled; the snackbar's timer (Material3 `SnackbarHost`, a `delay` in a `LaunchedEffect`) keeps running while the activity is stopped. Sequence: share plan A from the Files app (task 2), tap Import, the snackbar "Imported A" starts in task 2; go Home or to Recents and share plan B from the Files app, which starts task 3 (the Files app always asks for a new task, spec section 7 callout); task 3 shows "Import this plan?" for B; when task 2's snackbar times out, its effect calls `dismiss()` and B's question disappears in task 3 without the user touching it. The window is the snackbar's duration: 4 seconds by default, and up to the user's accessibility "time to take action" (Material3 asks `calculateRecommendedTimeoutMillis`), which can be minutes. The same happens after "The sample plan is active again". The flow was made process-wide precisely for the two-task case, and the goal asks that a share arriving while the app runs "behaves predictably and is tested"; no test has two activities.

Fix: acknowledge the message that was shown, not "whatever is current".

```kotlin
// ImportFlow
/** The message [shown] ([ImportUiState.Imported] or [ImportUiState.Restored]) has been shown; it is cleared only if it is still the current state. */
fun messageShown(shown: ImportUiState) {
    if (mutableState.value === shown) mutableState.value = ImportUiState.Idle
}
```

`ImportActions` gains `onMessageShown: (ImportUiState) -> Unit`; `ImportMessage` keys its effect on the state and calls `onMessageShown(imports)` after `showSnackbar`; `dismiss()` stays for the dialogs, which only a person in the visible activity can press. Identity (`===`) rather than equality, so an older `Imported("A")` never clears a newer one of the same name. Tests: in `ImportFlowTest`, import and confirm one file, keep the `Imported` state, import a second file to `Confirm`, call `messageShown(oldState)`, assert the `Confirm` is still shown; in `MainActivityShareTest`, two `ActivityScenario`s (first moved to `Lifecycle.State.CREATED` after its import, second launched with another share), wait past the snackbar, assert the second question is still shown. **QA** (see Q1) to reproduce before the fix and to show the fix.

### 2. BLOCKING -- rule ids are still in three forms; the "compiler checks" claim is false

`app/src/main/kotlin/com/infiniteroomlabs/yawta/domain/plan/PlanRule.kt:3-9`, `app/src/main/kotlin/com/infiniteroomlabs/yawta/domain/plan/PlanError.kt:137-143` (and `:63-88`), `app/src/main/kotlin/com/infiniteroomlabs/yawta/ui/settings/ProblemText.kt:23-66`, spec section 5 callout (line 138), `CHANGELOG.md:14`.

Evidence: the goal block asks for "one form for all rule ids (constants or an enum), chosen here (Phase 4 simplification 13)". The enum was added on the consuming side only. `ErrorSink.report` still takes a `String`; the readers pass 24 distinct string literals at about 30 call sites (`"pattern"`, `"required"`, `"maxProperties"`, `"exclusiveMinimum"` appear twice each, `"V-04"` three times), and the parser's own rules go through the seven `PlanRules.<ID>` string constants. So there are now three forms: literals, `PlanRules` constants, and `PlanRule`. `PlanRule`'s KDoc says "the user interface switches over this enum, so the compiler checks that each rule has a text"; `problemText` is a `Map` lookup with a fallback, so the compiler checks nothing (a unit test does). `PlanRuleTest.happy_every_rule_the_parser_reports_is_known` reaches one call site per rule, so a misspelled id at a second site (`"patern"` in the other `pattern` report) passes every test and shows the general text. The spec callout and the changelog repeat "the one form of rule ids". No id string changed: I compared every enum id with every literal and constant and they are identical, so the fix below is not observable.

Fix (mechanical, compile-checked): `ErrorSink.report(at: Pointer, rule: PlanRule, message: String)` storing `rule.id` in `PlanError.rule`; every literal and every `PlanRules.<ID>` becomes `PlanRule.<X>`; `PlanImporter.kt:153` uses `PlanRule.JSON.id`; drop the seven id constants from `PlanRules` (keep the limits), or keep them only as `PlanRule.X.id` aliases if tests need them; make `problemText` an exhaustive `when (rule)` so a new entry without a text does not compile. Keep `PlanRuleTest` and `ImportTextTest`. **QA**: after the fix, `git grep -nE 'report\([^,]+, *"' app/src/main` prints nothing and the gate is green.

### 3. ADVISORY -- `singleTop` is described backwards; the manifest change is beyond the goal's "nothing else new"

`app/src/main/kotlin/com/infiniteroomlabs/yawta/ui/MainActivity.kt:21-26`, `app/src/main/AndroidManifest.xml:21-29`, spec section 7 callout (line 187, last sentence).

Evidence: the KDoc says "a share that comes from a sender that does not ask for a new task reaches the running instance through onNewIntent", and the spec says "`singleTop` helps only senders that do not ask for a new task". It is the other way round. `singleTop` routes to an existing instance only when it is at the top of the task the activity is being started into. A sender that does not set `FLAG_ACTIVITY_NEW_TASK` starts the activity into its own task, whose top is the sender, so a new `MainActivity` is created there. A sender that sets `FLAG_ACTIVITY_NEW_TASK` (and neither `NEW_DOCUMENT` nor `MULTIPLE_TASK`) is routed to the app's existing task by affinity, and if `MainActivity` is its top it gets `onNewIntent`. The manifest comment ("a plan shared while the app is open arrives in onNewIntent of the running activity instead of starting a second one") contradicts the Files-app observation and the new Gotcha. Separately, the goal says "Manifest: the `ACTION_SEND` filter on `MainActivity` and nothing else new"; `launchMode="singleTop"` is a second change, which the implementer reports openly.

Fix: reword the three places to "`singleTop` helps a sender that starts the share with `FLAG_ACTIVITY_NEW_TASK` but without `NEW_DOCUMENT` or `MULTIPLE_TASK` while `MainActivity` is the top of the app's own task; a sender without `NEW_TASK` gets a new `MainActivity` in its own task, and the Files app always starts a new task". The lead accepts or drops `singleTop` explicitly; I would keep it (it stops a second instance stacking in the app's own task, and later notification taps benefit), with the corrected text. **QA** Q2.

### 4. ADVISORY -- an `Invalid` result with no error would crash the main thread

`app/src/main/kotlin/com/infiniteroomlabs/yawta/ui/settings/ImportFlow.kt:196`, `app/src/main/kotlin/com/infiniteroomlabs/yawta/data/PlanImporter.kt:150-154`.

Evidence: `show()` calls `check.errors.first()`. `PlanParser.parse` returns `Invalid(sink.errors)` whenever no plan came out; its comment guarantees "a plan only when nothing was reported", not the converse. An `Invalid` with an empty list (a reader path that returns null without reporting) throws `NoSuchElementException` on the main thread inside the flow's `SupervisorJob` scope, which has no handler: the app crashes. `PlanImporter`'s KDoc promises that "a parser that fails in an unforeseen way" is an outcome. Not known to be reachable.

Fix: in `PlanImporter.parse`, `is PlanParseResult.Invalid -> if (result.errors.isEmpty()) <the existing "could not be checked" refusal> else ImportCheck.Refused(result.errors)`, and `require(errors.isNotEmpty())` in `ImportCheck.Refused`. Test: plant a parser that returns `Invalid(emptyList())` in `PlanImporterTest`.

### 5. ADVISORY -- E2E-09 can pass for the wrong reason; E2E-08 is not "the way a file manager shares one"

`app/src/androidTest/kotlin/com/infiniteroomlabs/yawta/ui/PlanImportTest.kt:30-36,61-69,120-135`, spec section 11 callout (line 397).

Evidence: (a) every test starts by deleting `active.json`, so E2E-09 refuses a file while the sample is active and then checks only that `active.json` still does not exist and the banner shows. A regression that removed the active plan on a refusal (for example a refusal that called `restoreSample`) passes E2E-09. The behaviour is covered at a lower layer (`ImportFlowTest.sad_a_refused_file_shows_the_first_error_and_the_count_and_changes_nothing` starts from an imported plan), but the device case does not assert what the spec says. (b) The KDoc says the file is shared "the way a file manager shares one". The test APK's provider is exported with no permission, the intent carries no `FLAG_GRANT_READ_URI_PERMISSION`, and it is sent from the app's own uid (the instrumentation runs in the app's process). The grant path of a real sender (the grant on `EXTRA_STREAM` migrated to clip data, and since `0ddb2c9` the grant also being what makes the sender's provider visible to `resolveContentProvider`) is exercised only by the implementer's hand run with the Files app.

Fix: (a) give E2E-09 a non-sample starting plan: write the test APK's `e2e/small.plan.json` bytes to `active.json` in the test (as `NotesLoadTest` does), share the invalid file, then assert the stored bytes are unchanged, "E2E Small Plan" is shown, and the banner is absent. (b) Correct the KDoc and the spec callout ("a share intent naming the test APK's exported provider; the grant path of a real file manager is checked by hand"), and add "share from the Files app" to Phase 9.2's automation list (it already plans to drive the Files app). **QA** Q7.

### 6. ADVISORY -- the line-feed decision: rendering is untested, and isolates need a rule

`app/src/main/kotlin/com/infiniteroomlabs/yawta/ui/plan/PlanScreen.kt:88,130,197,267`, `app/src/main/kotlin/com/infiniteroomlabs/yawta/ui/notes/NotesScreen.kt:105-180`, spec section 8.

Evidence: the fields are exactly the goal's (I checked every `string`/`freeText` call: cue, plan summary, day-type summary, paragraph, list entry and definition `text`, footnote; lead, term, title, dose, tagline, meta, subheading stay single-line), each renders in a `Text` of its own, and no free-text field goes through `isolate()` (every call site takes a name or label). But no UI test shows a line feed rendering as a line break, which the spec callout and `docs/reference/README.md` state. And the isolate guarantee of section 8 silently breaks for multi-line text: a line feed is a paragraph separator (bidi class B) and ends every isolate, so direction controls after it would apply to the app's own words that follow.

Fix: a Robolectric test on the Plan screen (cue `"One\nTwo"`) and the Notes screen (paragraph with a lead and `"\n"`) asserting two lines, with the existing `lineCountOf` helper (`NotesScreenTest.kt:197`); one sentence in spec section 8: "a free-text field (section 5, 2026-12-14) is never placed inside an isolate in one of the app's sentences, since a line feed ends the isolate". **QA** Q4 for hostile line-feed input on the device.

### 7. ADVISORY -- `PlanStore` reads the wall clock directly (K-05)

`app/src/main/kotlin/com/infiniteroomlabs/yawta/data/PlanStore.kt:142`.

Evidence: `sweepStaleTemporaries` uses `System.currentTimeMillis()`; spec section 9 says time enters only through injected providers, and `AppContainer.clock` exists. The test (`PlanStoreWriteTest.kt:280-294`) works around it with real file times an hour apart.

Fix: a constructor parameter `now: () -> Long = System::currentTimeMillis` (or `clock: () -> Clock` from `AppContainer`), and the test passes a fixed time.

### 8. ADVISORY -- tests that cannot fail, overclaiming names, mirrored fixtures

- `app/src/test/kotlin/com/infiniteroomlabs/yawta/ui/settings/ImportFlowTest.kt:401-413` `happy_a_new_model_over_the_same_store_starts_idle_and_imports_nothing` cannot fail: a new `ImportFlow` is `Idle` by construction and the first model never confirmed. It is the only stand-in for process death. Replace it with a Robolectric test that builds `MainActivity` with a share intent and a non-null saved bundle in a fresh application (`Robolectric.buildActivity(MainActivity::class.java, share).setup(Bundle())`) and asserts the flow stays `Idle` and the stream is never opened, or delete it.
- `app/src/test/kotlin/com/infiniteroomlabs/yawta/ui/plan/PlanViewModelTest.kt:224` `corner_a_change_of_the_plan_before_the_first_read_ends_is_not_lost` changes the plan before the model exists; nothing happens during a read. Rename it, or hold the injected dispatcher during the first read, call `replace`, release, and assert the new plan.
- `app/src/test/kotlin/com/infiniteroomlabs/yawta/data/PlanStoreWriteTest.kt:47-55` uses its own copy of the production move, so a change of `moveAtomically` (`PlanStore.kt:212-217`) is invisible to the store's tests; use the store's default `commit` unless a test plants one. `ImportFlowTest.kt:57` plants `renameTo`, whose `false` return is ignored, so a failed move there would be reported as `Imported`; use the default too.
- `ImportFlowTest.kt:451` says the sample has 18 items; it has 9 (`SAMPLE_ITEMS` is computed, so only the comment is wrong).

### 9. ADVISORY -- the architecture model omits what `ui` now does

`docs/architecture/model.c4:43,46`.

Evidence: `yawta.ui -> android` says only "opens the system document picker"; the app also reads the chosen or shared file from another app's provider through the content resolver (the stream `MainActivity` hands the flow), which is the edge a hostile sender uses. `yawta.ui -> yawta.domain` ("reads the plan model, resolves the week") now also maps rule ids to texts through `domain.plan.PlanRule`. Everything else the phase added is modelled and nothing is modelled that the code lacks.

Fix: `yawta.ui -> android 'opens the system document picker, reads the chosen or shared file through the content resolver'` and `yawta.ui -> yawta.domain 'reads the plan model, resolves the week, names the rule a refused file breaks'`; `mise run arch:gen`, stage the output.

### 10. ADVISORY -- `active.json.bad` is not "overwritten by the next import"

`docs/superpowers/specs/2026-12-04-yawta-design.md:153`, `app/src/main/kotlin/com/infiniteroomlabs/yawta/data/PlanStore.kt:114-135`.

Evidence: section 6 says the set-aside file is "overwritten by the next import"; `replace` leaves it and `restoreSample` keeps it, so a copy of an earlier real plan stays in app storage until another file is set aside. No Phase 5 callout says which is meant.

Fix: either remove `active.json.bad` after a successful commit in `replace` (it was kept for inspection; a new import ends that), or add to the Phase 5 section 6 callout that it stays until the next set-aside.

### 11. ADVISORY -- the restore question lives outside the flow

`app/src/main/kotlin/com/infiniteroomlabs/yawta/ui/settings/SettingsScreen.kt:66,89-97`.

Evidence: `confirmRestore` is screen state, so the restore question can be open together with a flow dialog (a share reaching the same activity through `onNewIntent` while it is open, which split screen allows). "Restore" then drops the new file's question, or, if the user imported first, removes the plan just imported; "the latest request wins" does not cover it.

Fix: show `RestoreDialog` only while `imports == ImportUiState.Idle`, or move the question into the flow (`askRestore()` -> a `ConfirmRestore` state) so the one rule covers it.

### 12. ADVISORY -- docs

- `README.md:14` "any app that shares a `.json` file works": X-12 is CONFIRMED for one file manager, and since `0ddb2c9` a sender whose provider the app cannot see and that grants nothing is refused. Say "a file manager's Share action" and drop "any app".
- `CHANGELOG.md:11` is a development log of about 1500 characters in a permanent release note (Phase 3 lesson), and E2E-10 (`NotesLoadTest`) is missing from Added; `:14` repeats the "one form" claim (finding 2). Trim at the ship step.
- `docs/reference/README.md:17` lists what stays single-line as "names, labels, ids, units, `tagline`, `meta`, and `lead`", which omits `dose`, `term`, titles, and subheadings (the spec callout omits some too). Write "every other string stays on one line".

### 13. ADVISORY -- the gate's exit 1 after "all OK" is not in `scripts/check.sh`

`scripts/check.sh:394-411`.

Evidence: the script runs under `set -euo pipefail`, has no `trap`, checks every step before the dirty-tree check, and its last statement is `echo "check.sh: $step OK"`; nothing after that line can set a non-zero status, and a failing test fails its own step before the banner. So the 1 the implementer's wrapper saw came from outside the script: mise, or the caller's process tree. One candidate, unproven: the managed device run leaves an `emulator -kill <pid> -sleep 600` watchdog (CLAUDE.md Gotchas) that outlives the run. **QA** Q6.

## Claims for QA to run

- **Q1 (finding 1).** Before the fix, either (a) a scratch Robolectric test: share plan A to one `MainActivity` scenario, tap Import, wait for "Imported A", `moveToState(Lifecycle.State.CREATED)`, launch a second scenario with a share of plan B, wait for "Import this plan?", let 10 seconds pass (real time, then idle the main looper), assert B's question is still shown (expected: it is gone); or (b) on the managed device: `adb shell settings put secure accessibility_non_interactive_ui_timeout_ms 60000`, push two synthetic plan files to Downloads, share A from the Files app, tap Import, press Home within the minute and share B from the Files app; expected: B's "Import this plan?" closes by itself about a minute after A's message appeared. Restore with `adb shell settings delete secure accessibility_non_interactive_ui_timeout_ms`. After the fix the question stays.
- **Q2 (finding 3).** With the app open on the Plan screen: `MSYS_NO_PATHCONV=1 adb shell am start -a android.intent.action.SEND -t application/json --eu android.intent.extra.STREAM content://e2e.invalid/x -n com.infiniteroomlabs.yawta/.ui.MainActivity` (`am start` adds `FLAG_ACTIVITY_NEW_TASK`), then `adb shell dumpsys activity activities | grep 'yawta/.ui.MainActivity'`: expected one `MainActivity` record (the share reached `onNewIntent`, shown as "The file could not be read" in the running instance).
- **Q3 (goal, carried hostile inputs).** The implementer ran the three Phase 4 hostile inputs on the desktop JVM only. Through the share intent on the managed device (a scratch instrumented test with the files in the test APK, or `adb push` plus the Files app): `schemaVersion` of 200000 characters, a property name of 100000 characters used twice, the long-number plan (`defaultRestSeconds` `1.` and zeros to the size limit). Expected: each refused (`schemaVersion`, `duplicateKey`, `number`), the dialog within a few seconds, the active plan unchanged. Record the device time.
- **Q4 (finding 6).** A valid plan whose item `cue` and every Notes paragraph/list-entry `text` are 500 line feeds, up to the size limit, made the active plan; `adb shell settings put system font_scale 2.0`; open Plan and Notes and scroll to the end. Expected: no crash, each screen in seconds. Restore the font scale.
- **Q5 (consumed once, process death).** Share a synthetic plan, leave "Import this plan?" open, press Home, `adb shell am kill com.infiniteroomlabs.yawta`, reopen the task from Recents. Expected: no dialog, no import, the active plan unchanged (the question is lost by design; the spec says only that it never imports twice).
- **Q6 (finding 13).** Run the gate as `mise run check > build/qa5-gate.log 2>&1; echo "exit=$?" > build/qa5-gate.exit` in one shell command and compare the last log line with the exit file; if `all OK` and `exit=1` appear together again, list the processes still alive right after (`ps -W | grep -i emulator`).
- **Q7 (finding 5).** With the strengthened E2E-09, plant a mutation (call `store.restoreSample()` on a refusal in `ImportFlow.show`) and confirm E2E-09 fails; today's E2E-09 passes with that mutation.
- **Q8 (after `0ddb2c9`).** E2E-08 and E2E-09 pass on the managed device with the provider check in place, and a hand share from the Files app still opens the confirmation (the implementer reports both; `resolveContentProvider` depends on package visibility, which the test APK and the Files app reach by different routes).

## Checked and sound

- F-14: the read is bounded at 262145 bytes (`BoundedRead.readAtMost`), opened and read on `Dispatchers.IO` inside `PlanImporter.check`, never throws for an unreadable source, a failing stream, or a throwing parser; a refusal shows the count ("at least 20" at the limit), the first error's text by rule, and the bounded pointer; the confirmation shows name, training days (weekdays whose day type has items), and item count; only `confirm()` writes, from the validated bytes in `PlanCandidate` (at most 262144 bytes, copied in and out).
- F-13 plan part: name, id, item count, source, Import plan (picker `*/*`), Restore sample plan (asks first, disabled on the sample, removes `active.json` only); strings are resources; 48 dp buttons; both themes and font scale 2.0 tested.
- The store's write path: unique temporary file in `files/plan/`, `fd.sync()`, `ATOMIC_MOVE` over `active.json`, temporary file removed on any failure, old plan intact, writes and reads of one instance serialized, two instances over one directory tested, `setAside` now `ATOMIC_MOVE`; no main-thread file I/O (the view model and the flow both use injected dispatchers).
- Consumed once: `handle(intent)` only when `savedInstanceState == null` and in `onNewIntent`, `FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY` ignored, the picker result through the activity result registry; the recreation tests would fail on a second read (the shadow stream is drained).
- The overlap rules of `ImportFlow` (generation, supersede, a started write finishes) hold as written and each is tested with a hand-driven dispatcher.
- Errors: no `PlanError.message` reaches the screen or a log in `app/src/main`; the pointer is cut at 60 characters with control, format, separator, private-use, unassigned characters and lone surrogates written as `\uXXXX`, and isolated in its sentence; no rule id string changed.
- Notes: section titles and every block are lazy items with unique keys (`section-N`, `section-N-block-M`), the title keeps `heading()`, the 28 dp and 12 dp gaps are unchanged.
- E2E-01 expects the banner after scrolling to it; E2E-10 jumps by the right index (51 items per section) and matches section titles exactly.
- `domain` gained no Android import; `app/build.gradle.kts` is unchanged, so no Kover exclusion was added; no real sleep in any test; every new test name carries a taxonomy tag; every changed file is ASCII; the docs are not hard-wrapped; the test APK's exported provider is in the test APK only.
- `0ddb2c9`: an authority with `@` is refused before the provider is resolved, so the `userId@authority` form the content resolver strips cannot reach the app's own provider; the provider is decided by `resolveContentProvider`, with the text check kept as a second line.
