# Phase 6 (tracking) -- implementer report

Branch `phase-6/tracking`, draft pull request 8. Written by the implementer on 2026-12-15. Every claim below is from a command run in this session; what was not run is said so.

## Commits (`git log --oneline main..HEAD`)

```
(this report, with the store-load measurement callout, is the commit after these)
9bf0c80 docs(tracking): record what Phase 6 built and what the platform did
ffb37ce test(e2e): add E2E-02 and E2E-03 and require every device test to pass
3650c60 fix(plan-import): apply the findings carried from the Phase 5 gate
cd8a241 feat(tracking): follow a change of the local date (day rollover)
1f5a4ce feat(tracking): make the Plan screen record sets and checks
5e84b01 feat(stores): add the progress and settings stores on DataStore
7a61876 feat(progress): add the tracking rules of domain.progress
b5695db build(deps): add Jetpack DataStore and the Android Test Orchestrator
757b0a3 docs(phase-6): record the premise check   (the lead's, before this work)
```

Files outside `app/src` and the docs that changed: `gradle/libs.versions.toml`, `gradle/verification-metadata.xml`, `app/build.gradle.kts` (DataStore, the orchestrator, `androidTestUtil`, one `jniLibs` exclusion), `scripts/check.sh` (the `e2e` step), `docs/architecture/*`. Nothing under `.github/`, `mise.toml`, or `gradle.properties` changed.

## Gate

`mise run check > build/impl6-gate.log 2>&1` on a clean tree at `9bf0c80`: exit 0, all eight steps (`fmt lint banned test cover build e2e arch`), last line `check.sh: all OK`, 6 minutes 30 seconds (08:58:51 to 09:05:21 UTC, the managed device's snapshot already made). `git status --porcelain` was empty before and after. This report and one spec paragraph (the store-load measurement below) were committed after that run; they touch documentation only.

- Unit and Robolectric tests (`app/build/test-results/testDebugUnitTest`): 399 tests, 0 failures, 0 errors, 0 skipped (Phase 5 ended at 310).
- Device tests (`e2e`, managed device `api37`, `TEST-api37.xml`): 8 tests, 0 failures, 0 skipped: `ColdStartTest` (E2E-01), `NotesLoadTest` (E2E-10), `PlanImportTest` x3 (E2E-08 twice, E2E-09), `ProcessDeathTest` x2 (E2E-03), `TrackingTest` (E2E-02). The step printed `every instrumented test in app/src/androidTest ran and passed (8 tests)`.
- By tag, from the result files: happy 117 unit + 4 device, sad 70 + 1, raging 83 + 1, edge 84 + 2, corner 45 + 0.
- Coverage (Kover reports of that run): `domain` 660 of 669 lines (98.7 percent) and 569 of 586 branches (97.1 percent); the whole app outside composables 1629 of 1646 lines (99.0 percent) and 1010 of 1064 branches (94.9 percent).
- New test classes: `TrackingTest` 14 and `DayProgressTest` 12 (`domain.progress`), `ProgressStoreTest` 15, `SettingsStoreTest` 6, `PlanViewModelTest` 29 (rewritten over the real stores), `PlanScreenTest` 23 (8 new), `DateChangeObserverTest` 5, `DayRolloverTest` 3; `ImportFlowTest` (31) and `ImportDialogsTest` (23) gained the restore question.

## Stage 1 observations (made on the managed device)

- Two instrumentation invocations with the process killed between them: the Android Test Orchestrator (`testOptions.execution = "ANDROIDX_TEST_ORCHESTRATOR"`) runs each test as its own `am instrument`. A temporary probe (removed) wrote a file and its process id in one test (pid 2992) and read both in the next (pid 3407). In the gate's E2E-03 the halves ran as pids 4558 and 4608 (`logcat-*ProcessDeathTest*`). Two Gradle invocations would not do: each managed device run boots its snapshot read-only and shuts down (spec section 10, Phase 2 observation), and the connected-device run removes the app at its end. That last point is from the recorded facts, not re-run here.
- Date, time, and zone broadcasts to a receiver registered at run time and not exported (`ContextCompat.registerReceiver(..., RECEIVER_NOT_EXPORTED)`), API 37: `cmd alarm set-timezone` delivered `TIMEZONE_CHANGED` within 25 ms with `ZoneId.systemDefault()` already the new zone inside `onReceive`; `cmd alarm set-time` delivered `TIME_SET` within 20 ms; at local midnight `TIME_TICK` and, 56 ms later, `DATE_CHANGED` arrived with the new date. Recorded in spec section 7.
- Jetpack DataStore 1.3.0 and the orchestrator 1.6.1 / test-services 1.6.0: no advisory in the GitHub advisory database (`gh api advisories`) or in OSV (`api.osv.dev`), queried 2026-12-15. The only hit among their dependencies is okio `GHSA-w33c-445m-f8w7` (below 3.4.0), which is not on the classpath (`datastore-core` does not use okio; `datastore` would bring okio 3.17.0).

## Deliverables

1. `domain.progress` -- met. `Tracking` (clamp to 0..10, the F-07 tap rule, the F-08 toggle, the done rule, the rest a tap asks for: the item's, else the plan's, else 60, 0 asks for none; `RestRequest` cannot hold 0 or less) and `DayProgress` (done, total, next up, complete). Table-driven tests seeded by Appendix B, including circle 1 from 0, a count above N, the option dropping from 3 to 2, counts -5 and 2147483647. Nothing starts a timer; the view model does not surface the rest request and the screen says nothing about one. `Schedule.todayLine` gained `AllDone` and takes "is this item done" from the caller.
2. Progress and settings stores -- met. `data.ProgressStore`, `data.SettingsStore` (interfaces), `DataStoreProgressStore`, `DataStoreSettingsStore`, `StoreFiles`, `StoreResets`; made once, lazily, in `AppContainer`. Shapes, clamps, corruption, and size bound are in spec section 6 (2026-12-15). Tested against real files: random bytes, ten unreadable shapes (empty, not JSON, array, no version, version 2, version as a string, `plans` not an object, a name twice, 100000 levels deep), a file over 8 MiB, a file exactly at 8 MiB, counts of every odd kind, keys that are not ids or dates, `values` carried through a write, a cancelled caller, two active stores, ten parallel increments. Dependency verification: all three steps (below).
3. Interactive Plan screen -- met. Circles, the check toggle, strike-through plus "done" state, progress text and bar, next up and "Everything is done for today.", the complete week-strip state, the sets option (radio buttons with the plan's labels, stored per plan id). Survives recreation (E2E-02, Robolectric activity tests) and process death (E2E-03; Robolectric "two stores" view model test). An import and a restore keep other plans' progress (`PlanViewModelTest.happy_an_import_and_a_restore_keep_the_progress_of_other_plan_ids`).
4. Day rollover -- met. `ui.DateChangeObserver`, registered while the activity is started, not exported, no permission, no manifest change (the `build` step's manifest check is green). Tested by the view model on a fake clock (midnight, a new week, a zone change, a clock set back) and by the real activity under a real `TimeZone` change from Pago Pago to Kiritimati (broadcast while visible; change while stopped, seen when started again; no broadcast, no change until the tick).
5. Accessibility (F-18) -- met for what this phase adds, by test: circles, the check toggle, and the sets choices are at least 48 dp; circles announce "Set i of N, done" / "not done"; today's week button announces, for example, "Wednesday, Lift, today, complete"; no text clips at font scale 2.0 on a 320 dp wide screen (light and dark, everything done, five long sets choices with ten circles). "Nothing by color alone" is by design (shape, text, and state description carry every state) and was not checked with a color-vision simulation.
6. Carried from Phase 5 -- met, all seven: `Invalid` with no error is refused with the general reason and `ImportCheck.Refused` cannot be empty; `PlanStore` takes the injected clock (a test with the store's clock an hour ahead sweeps files the wall clock calls young); the test that could not fail is replaced by an activity built from saved state with a share intent whose stream must stay unread; the misnamed view model test now holds the first read while the plan changes; `ui -> android` and `ui -> domain` relabelled; a successful import removes `active.json.bad`; the restore question is the flow's `ConfirmRestore`, its dialog filters covered touches on the dialog window's root view and arms its button after 700 ms, each with a test that sends the covered tap or the late answer.
7. Tests -- met as listed under Gate; E2E-02 and E2E-03 pass on the managed device.
8. Post-2.0 Kotlin syntax -- none used (no `when` guards, multi-dollar interpolation, context parameters, non-local `break` or `continue`), so no planted detekt check was needed.
9. Architecture -- met: `yawta.stateStore`, `yawta.ui -> yawta.stateStore`, plus `yawta.stateStore -> yawta.domain` (the stores use the plan's shape scan and the clamp; not in the spec's list, recorded in section 9), and `android -> yawta.ui` now names the broadcasts. `mise run arch:gen` output committed with each change.
10. Changelog and docs -- met: `[Unreleased]` entries; README (tracking), CLAUDE.md (eight gotchas), TESTING.md (orchestrator, lazy lists, files), spec callouts in sections 4, 6, 7, 9, 11. `docs/progress.md` is left for the lead's ship step.
11. E2E-03 and the `e2e` step -- met. Both rules kept (every result file reports a test and no skip) and a new one added: every `@Test` in `app/src/androidTest` must appear as passed in every result file. It bites: with `android.testInstrumentationRunnerArguments.notClass=...ProcessDeathTest#edge_b...` planted in `gradle.properties`, Gradle and the old rule were green and the step failed naming the missing test (`build/impl6-bite-e2e-a.log`); with the first half removed instead, the second failed with "the first half of E2E-03 did not run before this one" (`build/impl6-bite-e2e-b.log`). Both plants reverted; `gradle.properties` is unchanged in the diff.

## Dependency verification (the three steps)

1. Windows: `mise run deps:metadata -- --with-device` (the device path resolves the `androidTestUtil` APKs). `git diff --numstat`: 42 added, 0 deleted; every added line is a `component`, `artifact`, or `sha256 ... origin="Generated by Gradle"` line or a closing tag. Components: `datastore-core` and `datastore-core-android` 1.3.0, `orchestrator` 1.6.1, `test-services` 1.6.0, `tracing` and `tracing-android` 2.0.1.
2. Linux: the `Dependency metadata` workflow passed on `7a61876` (run 49494121015) and on `9bf0c80` (run 49502768767), so Linux added nothing.
3. Nothing to take from the Linux artifact. The workflow does not run the device path, but the pull request's `check` on Linux runs `e2e`, which resolved the two APKs against the committed checksums (run 49494120983, green).

## Decisions and why

- The orchestrator for E2E-03, not two Gradle invocations (above). Side effect: every device test runs in its own process and the app's data persists between tests, so each test sets up its own files; `ColdStartTest` now clears them first.
- `datastore-core` only, and DataStore's native library left out of the APK: only its multi-process store loads it (read from the 1.3.0 sources); the plugin would otherwise warn that it cannot strip it.
- The store files are read as a JSON tree (`Json.parseToJsonElement`), not with the serialization compiler plugin: no new plugin, and a bad entry is dropped instead of resetting the whole history. Structural damage resets the store. The plan parser's `JsonShapeScan` runs first (depth 16, no name twice), so hostile nesting never reaches the recursive parser.
- `version` must be the number 1; a newer file is reset. A downgrade over a higher version code is refused by Android and a newer backup is not restored by default, so this costs a real user nothing.
- 8 MiB limit, kept after measuring (spec section 6): a smaller one would reset a long-used real file, which loses data; a large file only slows the start.
- Writes run in the store's own scope: DataStore runs the transformation in the caller's context, so a cancelled caller would lose its write (a test fails without it).
- A count of 0 removes its entry (and an empty day and plan); that is not pruning (F-17).
- The settings file's later members are named in the spec callout (`remindersEnabled`, `reminderLeadMinutes`, `timerSound`, `reminderPromptShown`) so later phases add them without a format change.
- Set circles show their number and announce "not done" as well as "done"; the sets option is radio buttons, and its label is a text of its own (no isolate needed; the Phase 4 RTL test now checks the label is shown as written and keeps the day-type case).
- Rollover reads the clock in `onStart` instead of `onResume` (earlier, and the receiver covers a pause without a stop).
- `PlanUiState.Ready.of` lost `selected` and `showRecoveredMessage` (set by `copy`) to stay under detekt's parameter limit.

## What the platform did differently from the spec or my expectation

- DataStore shows a new value in memory, and so on screen, before it renames the written file into place (sources and Robolectric on Windows). A process killed in that moment loses a tap the screen showed. E2E-03 waits for the file.
- DataStore runs `updateData`'s transformation in the caller's context (above).
- The managed device's time zone is the host's (`persist.sys.timezone`), with automatic time and zone on.
- Measured on the managed device (debug build): a valid progress file at the 8 MiB limit takes 15.3 seconds to read; a year of daily data 56 ms; a hostile 8 MiB single-string file 0.9 seconds. The Plan screen waits for the progress store, so a file at the limit holds every start at "Loading the plan" that long. Recorded in spec section 6 and left to Phase 10 (release build) as an open point.

## Open points

- On a device the step uses because `E2E_DEVICE_SERIAL` names it, the orchestrator's two APKs stay installed after the run (INFERRED; not observed; I did not create an emulator for it). The security lane should look.
- Below API 33, `ContextCompat` registers the rollover receiver with androidx.core's signature permission; that path never ran (Robolectric and the managed device are API 37).
- The 15-second read at the 8 MiB limit (above), and the screen waiting for the progress store before it shows the plan.
- `values` are carried through unvalidated; Phase 7 validates them.
- A file at the limit that grows past it by a write: DataStore writes it, the next read refuses it and resets. Not tested; at a kilobyte a day this is decades away.
- `e2e_expected_tests` assumes one test class per file with `class` at the start of a line; a second class in a file would be read under the first's name and the step would fail (loudly, not silently).

## Claims a reviewer should distrust

- "Nothing is carried by color alone" was judged by reading the composables, not with a color-vision simulation or TalkBack.
- The orchestrator runs two tests of one class back to back in name order: seen in three managed-device runs (the first probe, the `e2e` step alone, the full gate), not read from the orchestrator's source.
- The 8 MiB timing is one run of a debug build on the emulator.
- The DataStore behaviours (in-memory before rename, transformation in the caller's context) are read from the 1.3.0 sources and matched by tests; the rename window on a real device was not measured.
- Robolectric sends the date and time broadcasts with `sendBroadcast` from the app itself; that they come from the system with `RECEIVER_NOT_EXPORTED` is the device observation above, made once.

## State at hand-off

`git status --porcelain`: empty after this report's commit. The pull request's `check` for the final commit is in the hand-off message.
