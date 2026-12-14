# Phase 4 (plan-view) -- implementer report

Branch `phase-4/plan-view`, draft pull request 6. Not merged, no tag, nothing applied to the repository's settings; the lead ships.

Status: every stage 2 deliverable of the Phase 4 goal block is on the branch, with the deviations named under each one. The gate is green on a clean tree on the Windows development machine at `99db0fb` (exit 0, 317 seconds, all eight steps, `check.sh: all OK`); this report's own commit changes only this file and is re-gated and checked by CI as stated in the final hand-back.

## Commits

`git log --oneline main..phase-4/plan-view` before this report (newest first):

```
99db0fb fix(plan-view): keep zero as zero when its exponent is too long to read
3233de6 fix(arch): read only docs/architecture, so a second model copy cannot fail it
c6327cf test(plan-view): E2E-01 cold start shows the sample plan and today
a4986ca feat(plan-view): show the plan and its notes, read-only, with the theme
431b7da docs(goal): move the owner-approved proposed rows into the approved roadmap
ba9827e feat(plan-view): read and validate plan files, add the week calendar
ddf699c docs(phase-4): record the premise check and the Phase 3 ship results
```

`ddf699c` (the premise check) and `431b7da` (a `GOAL.md` roadmap change, committed on this branch while I worked) are the lead's; I left both as they are. My first commit was amended once before it was pushed, to drop a trailer the repository does not use.

## Deliverables and their evidence

### 1. `domain.plan`: model, parser, validator (plan file format v1)

- Files under `app/src/main/kotlin/com/infiniteroomlabs/yawta/domain/plan/`: `Plan.kt` (model), `PlanParser.kt` (entry point), `JsonShapeScan.kt` (a pass over the text before parsing), `JsonValues.kt` and `JsonNumbers.kt` (typed readers), `PlanReader.kt`, `BlockReader.kt`, `NoteReader.kt` (the schema walk), `SchemaLimits.kt`, `PlanError.kt` (errors, rule ids, JSON pointer, the 20-error sink).
- Every schema rule and V-01 to V-09; unknown properties refused at every level (one test plants an extra property at each of 18 places); at most 20 errors, each with a JSON pointer and a rule id; another `schemaVersion` (of any type) is the only error reported, and its message names version 1; a leading byte order mark is stripped, a second one is not.
- Never throws on hostile input: size (V-08 before decoding), invalid UTF-8 (`encoding`), nesting depth (`depth`, checked before the recursive JSON parser, limit 16), a property named twice (`duplicateKey`, escapes decoded), numbers of any size (compared as BigDecimal; exponents over six digits are taken as out of range, or zero when all digits are zeros), control characters and lone surrogates in strings (`characters`).
- Evidence (`mise run check`, `test` and `cover` steps): `PlanParserTest` (happy, edge, corner), `PlanValidationTest` (sad, table-driven; each case must give exactly one error with its pointer and rule id), `PlanHostileInputTest` (raging: 5 MB, 100000 levels of arrays and 40000 of objects, 10000 items, control characters, right-to-left text and overrides kept as written, lone surrogates, overflowing numbers, invalid UTF-8, duplicate keys plain and escaped, malformed escapes). The sample plan validates (`happy_the_sample_plan_parses_and_validates`).

### 2. `domain.schedule`: week calendar, day resolution, next session

- `domain/schedule/Schedule.kt`: `Week`, `PlanDay`, `NextSession`, `TodayLine`, `Schedule`.
- Evidence: `ScheduleTest` on `Clock.fixed` with fixed zones: Monday 00:00:00 and Sunday 23:59:59, the year end and 29 February, both America/New_York daylight-saving changes of 2026, a zone change (the same instant in Pacific/Kiritimati and Pacific/Pago_Pago falls in different weeks), the next session skipping today and landing a week ahead, no session anywhere, a midnight session after a year-end week. `PlanViewModelTest` covers a zone change and a new week through the view model.

### 3. Bundled sample plan and the plan store read path

- `app/src/main/assets/sample.plan.json`, byte-identical to `docs/reference/sample.plan.json` (`SampleAssetTest`).
- `data/PlanStore.kt`: no `files/plan/active.json` means the sample; a valid file is the plan; an unreadable or invalid one is moved to `active.json.bad` (one atomic move, replacing an earlier one) and the sample is shown with `recovered`, which the UI shows once as the snackbar "Saved data was unreadable and has been reset". At most 262145 bytes are read. No import (Phase 5).
- Evidence: `PlanStoreTest` (absent, valid, invalid once then quiet, not JSON, a later bad file replaces the earlier, byte order mark, random bytes, a 2 MB file, a directory named `active.json`, a directory that cannot replace a `.bad` directory, an invalid bundled sample is a programming error); `PlanViewModelTest` over the real store with the asset read through the Android asset manager; `YawtaAppTest` (snackbar shown once).

### 4. Read-only Plan screen, Notes screen, bottom navigation

- `ui/plan/PlanScreen.kt`, `ui/plan/WeekStrip.kt`, `ui/plan/PlanViewModel.kt`, `ui/plan/PlanText.kt`, `ui/notes/NotesScreen.kt`, `ui/YawtaApp.kt`, `ui/Destination.kt`, `ui/MainActivity.kt`.
- Header (tagline, name, summary). Today card (F-03): "Today is <weekday>", the day type's summary, and "Next up: <first item>." or "Next session: <weekday> at <time>, <label>." in the device's 12 or 24 hour pattern, or nothing. Week strip (F-02, F-04): Monday to Sunday, today outlined, the selection inverted, `selectedDay` held only in the view model and reset to today when the activity resumes on another date. Day title and "0 of N done" with an empty bar (F-05). Blocks with title, meta, the sets option as a line of text, and items numbered from 1 with name, dose, cue, and a muted "N sets" (F-06). Notes (F-12): every block type, bold leads. Bottom navigation with Plan, Log, Notes, Settings; Log and Settings say they arrive in a later version; back from any of them returns to Plan.
- Not built, on purpose (spec section 4 callout): set circles, the check toggle, timer buttons, and the sets option control; the complete state in the week strip; the sample banner (Phase 5); a date change while the screen stays visible (F-16, Phase 6).
- Evidence: `PlanScreenTest`, `NotesScreenTest`, `YawtaAppTest`, `MainActivityTest`, and E2E-01 on the managed device.

### 5. Theme (F-19), fonts, edge-to-edge, strings

- `ui/theme/YawtaColors.kt` (the section 8 tokens, light and dark), `ui/theme/Theme.kt` (`YawtaTheme`, following the system; Material's color scheme built from the tokens), `ui/theme/Type.kt` (Bricolage Grotesque for display, Atkinson Hyperlegible for body). `res/values(-night)/themes.xml` and `colors.xml` color the window before the first frame. `enableEdgeToEdge()` with the Scaffold's insets consumed.
- Fonts: static TTFs, unchanged from upstream: `ateliertriay/bricolage` at `84745e5b96261ae5f8c6c856e262fe78d1d6efdd` (Bold, ExtraBold) and `googlefonts/atkinson-hyperlegible` at `1cb311624b2ddf88e9e37873999d165a8cd28b46` (Regular, Bold). Their staged git blob ids equal the upstream tree entries. Each family's `OFL.txt` ships in `app/src/main/assets/licenses/fonts/`, beside `SOURCES.txt`, which records each file's upstream path, commit, and SHA-256; `FontRecordTest` checks every font file against it. The variable-font path was not needed; no fallback was used.
- All UI strings are resources (`res/values/strings.xml`, two plurals). Evidence: the theme tests in `PlanScreenTest` (dark tokens, light tokens, `+night` follows the system), `FontRecordTest`, and Android Lint clean in the gate.

### 6. Tests and coverage

- Robolectric Compose tests of the Plan and Notes screens in both themes and at font scale 2.0 on a 320 dp wide screen, in native graphics mode, with a clipping check (`assertNoTextOverflows`) that `ComposeTestingTest` shows failing on planted clipped text (too wide, cut by a line limit, too tall). The view model over the real plan store with a fake clock (`PlanViewModelTest`). The domain import rule now asserts that both scans read domain classes and sources.
- Test functions by tag (a table-driven test counts once):

| Tag | domain (JVM) | data (JVM) | ui (Robolectric and JVM) | device | Total |
|---|---|---|---|---|---|
| happy | 13 | 3 | 23 | 1 | 40 |
| sad | 18 | 3 | 6 | 0 | 27 |
| raging | 14 | 3 | 0 | 0 | 17 |
| edge | 19 | 2 | 10 | 0 | 31 |
| corner | 5 | 1 | 1 | 0 | 7 |

- From the gate at `99db0fb`: 121 JVM and Robolectric tests (`app/build/test-results/testDebugUnitTest`, 0 failures, 0 errors, 0 skipped) and 1 instrumented test (`TEST-api37.xml`: `tests="1" failures="0" errors="0" skipped="0"`).
- Coverage, `cover` step at `99db0fb` (Kover XML reports): the app without composables and generated code 98.63% of lines (floor 85); `domain` 98.48% of lines (floor 95) and 95.41% of branches (floor 90). Kover's exclusion list is unchanged.

### 7. End-to-end

- E2E-01: `ColdStartTest.happy_a_cold_start_shows_the_sample_plan_and_today` (the sample plan's name, "Today is <weekday>", today selected). `SystemDialogRule` is the one shared System UI dialog precondition. `TESTING.md` gains a "Device preconditions" section: system resource names only, never text, never a destructive choice; wait for app state through the Compose rule.
- Back-to-back `e2e`: two `mise run check -- e2e` runs, the second started as soon as the first returned, both passed, each printing `e2e: adb lists no device`. The selection rule is unchanged and the Gotcha stands as written.
- The installed debug build shows the sample plan on the managed device: E2E-01 passed on `api37` in every gate run after the fix described under "What surprised me".

### 8. Dependency verification (three-step procedure)

- New artifacts: `kotlinx-serialization-json` 1.13.0, its `-jvm` and core modules, and the BOM: 31 added lines in `gradle/verification-metadata.xml`, each a `component`, `artifact`, or `sha256 ... origin="Generated by Gradle"` line or a closing tag; 0 deleted.
- (1) Windows: written with the first commit; a full `mise run deps:metadata -- --with-device` later added nothing. (2) Linux: the `Dependency metadata` workflow passed on `ba9827e` (run 49375299935), `c6327cf` (run 49384284469), and `99db0fb` (run 49386636215); Linux added nothing. (3) The Linux artifact of run 49375299935, downloaded with `gh run download 49375299935 -n verification-metadata-linux -D build/impl-deps-linux`, is byte-identical to the committed file (`cmp`).
- Carried: `scripts/dependency-metadata.sh --with-device` now also runs `:app:connectedDebugAndroidTest`, only on the device `ANDROID_SERIAL` names (that task removes the app and its data from the device); without it the script prints that the path was not run. Not exercised against a hand-started emulator this phase.

### 9. `arch` safe against a second copy of the model

- Every LikeC4 command of the gate, of `scripts/arch-gen.sh`, and of the `arch:*` tasks passes `docs/architecture` as its workspace (`likec4 gen mermaid` has no project option, so the path is the fix for all three commands). Reproduced first: with a copy of `docs/architecture` under `build/impl-arch-copy/`, `mise run check -- arch` failed with "Specify exact project, known: [yawta, yawta-1]"; after the change the same copy left `arch` green apart from the dirty-tree banner, and the regenerated diagrams were unchanged. The copy was removed by its exact path. `CLAUDE.md` (Working conventions, Architecture, Gotchas) and `docs/architecture/README.md` describe it; the `likec4` MCP server still uses the root.

### 10. Architecture model

- `yawta.domain` (component) and `yawta.planStore` (datastore) in `docs/architecture/model.c4`, with `yawta.ui -> yawta.domain` and `yawta.ui -> yawta.planStore`; the `mise run arch:gen` output is committed with each.

### 11. Version, changelog, docs

- `CHANGELOG.md`: entries under `[Unreleased]` (Added, Changed); the heading is not renamed. `README.md`, `CLAUDE.md`, `TESTING.md`, `docs/architecture/README.md` updated; spec callouts below; X-11 updated. `docs/progress.md` and `GOAL.md` are left to the lead.

## Versions chosen

- kotlinx-serialization-json 1.13.0: the newest stable release, without an advisory (premise check). It works with the pinned Kotlin 2.5.0: the build compiles and every test passes. Only the JSON runtime is used, so the serialization compiler plugin is not applied; Phase 6's DataStore will need it.
- No other new library. Coroutines, lifecycle (ViewModel, `collectAsStateWithLifecycle`), activity (`viewModels`, `BackHandler`), and core-ktx (`toColorInt`) were already on the classpath through Compose and activity-compose.
- No Kotlin syntax newer than 2.0 is used, so the detekt planted-violation check was not needed.

## Spec callouts added (all `STATE AS OF 2026-12-14`, Phase 4 implementation)

- Section 4: what the read-only screens do and leave out (F-02 reset on resume only, F-03, F-04 below 48 dp wide on narrow screens, F-05, F-06, the F-14 banner, the placeholders).
- Section 5: kotlinx.serialization 1.13.0 with Kotlin 2.5.0 CONFIRMED; the validator's own rules (`depth`, `duplicateKey`, `characters`, `encoding`, `json`), number handling, `schemaVersion`, rule ids, error order.
- Section 6: the store's bounded read, the atomic move, the failed-move case, the five-second read on the managed device.
- Section 8: fonts (static files, commits, weights, licenses, the record), the window background, the Material color scheme.
- Section 9: the third domain import test; `domain.plan` without `java.time`; `data.PlanStore`; the view model.
- Section 10: the LikeC4 workspace; ktlint at 120 columns; no post-2.0 syntax; Robolectric native graphics and the clipping check; `ComponentActivity` registered with Robolectric instead of `ui-test-manifest`.
- Section 11: E2E-01 without the banner; the Compose `v2` waiting rule; the back-to-back result; the Robolectric screen tests.
- Section 17: X-11 records the bundled commits and is done in Phase 4.

## Gate result

`mise run check > build/impl-gate.log 2>&1` on a clean tree at `99db0fb`: exit 0, 317 seconds, the steps `fmt`, `lint`, `banned` ("banned: clean"), `test`, `cover`, `build`, `e2e` ("e2e: tests ran, none skipped"), `arch`, then `check.sh: all OK`. `git status --porcelain` was empty before and after. The run before it, on a clean tree at `3233de6`, was also green (182 seconds).

## Pull request and CI

Draft pull request 6 (https://github.com/InfiniteRoomLabs/yawta/pull/6). `CI` and `Dependency metadata` were both green on `ba9827e` (runs 49375299982, 49375299935). On `c6327cf`, `check` failed (run 49384284455) while resolving the Compose compiler Gradle plugin 2.5.0 ("could not resolve plugin artifact"), with no build file changed since the green run; the Linux metadata run passed. The runs on `3233de6` were cancelled by the next push. On `99db0fb`, `Dependency metadata` passed (run 49386636215) and `CI` was running (run 49386636095) when this file was written; the final hand-back states its result and the run on this report's commit.

## What surprised me

- The Compose `v2` test rules drive recomposition only while a test waits through them. E2E-01 first waited with UiAutomator alone and failed with the screen at "Loading the plan" for 30 seconds, although on-device logging showed the plan read had ended after about five seconds; a hierarchy dump and timing logs, both removed, found it.
- The plan read takes about five seconds on the managed device in a debug build, for 6 KB of JSON. Fine behind a progress indicator, but worth a look on a real phone in Phase 10.
- Robolectric's legacy graphics measure one pixel per character, so every text "overflowed"; native graphics fix that. And `TextLayoutResult.hasVisualOverflow` flags every short single-line text in current Compose, so the clipping check compares line extents itself, and only planted failures showed it can fail.
- `ktlint_official` joins lines up to 140 columns while detekt fails at 120; ktlint now uses 120, and the build scripts were reformatted to it.
- Lint's `PluralsCandidate` turned "%1$d of %2$d done" into a plural, and `UseKtx` wanted `toColorInt`.
- CI `check` failed once resolving a Gradle plugin, with nothing build-related changed; I read it as a transient repository fault and let the next push re-run CI rather than re-running it by hand.
- `build/deps-linux/` already existed from Phase 3, so my guard stopped before downloading; I left it alone and used `build/impl-deps-linux/`.

## What the review lanes should look at hardest

1. `domain.plan` as hostile-input parsing: `JsonShapeScan` (string and escape handling, the pointer it builds, any input on which it and kotlinx.serialization disagree about where a string ends), the number saturation for huge exponents, and the `characters` rule refusing line breaks in paragraphs, which the schema allows (a product decision recorded in the spec callout, not in section 3).
2. The week strip on narrow screens: buttons narrower than F-18's 48 dp below about 400 dp of width; and `clearAndSetSemantics` hides the strip's text from tests, so the clipping check cannot see it (only its height and scrolling are tested).
3. `PlanStore`: a failed move shows the message on every start; whether `Files.move` with `REPLACE_EXISTING` is atomic on every file system the app meets.
4. The read-only presentation: a muted "N sets" and the sets option as text, instead of the reference page's controls.
5. `ComponentActivityRegistration` instead of `ui-test-manifest`: confirm the debug APK's merged manifest still exports only `MainActivity` (the `build` step's manifest check passed).
6. The `arch` workspace change: the MCP server still sees a second copy; `arch:dev` with a path argument was not started by hand.
7. Security: strings shown in the UI are plan content as written, right-to-left overrides included; only Cc control characters and lone surrogates are refused.
