# Phase 4 (plan-view) -- QA lane report

Verdict: **NEEDS WORK** (3 blocking, 13 advisory). The gate is green twice on a clean tree and every stage 2 deliverable is on the branch and works on the managed device. What blocks is small and each fix was run here: the number reader accepts and alters values the schema forbids (finding 1), `schemaVersion` accepts text that is not JSON (finding 2), and the architecture model states a relationship the code does not have (finding 3). Finding 4 is advisory only because Phase 4 has no way to deliver a file; on the device it is far worse than the other lanes estimated (a valid plan that keeps the app at "Loading the plan" for 154 seconds on every start), its fix is two lines, tested, and it must not reach Phase 5 open.

Subject: branch `phase-4/plan-view` at `58bfb49`, clean tree, draft pull request 6. The pull request's head on GitHub is `e8cfe46` (`check` and `linux` both SUCCESS there); `58bfb49` adds only the three lane reports and is not pushed, so the CI evidence is for `e8cfe46`.

Limits kept: no physical device; no secret, `fnox`, vault, or `YAWTA_*` value read; nothing changed on GitHub (one read-only `gh pr view`); nothing committed, staged, or pushed. Before 16:35 local time nothing ran except reading, a process listing, one `javap` of a cached library jar, and one `adb devices`; no Gradle, gate, or emulator. Every temporary edit was reverted before the next; the evidence files are under `build/qa4/` (ignored by git).

## Gate runs (work order item 1)

| Run | Tree | Exit | Time | Result |
|---|---|---|---|---|
| gate 1, 16:35 | clean at `58bfb49`, `git status --porcelain` empty before and after | 0 | 212 s | `fmt`, `lint`, `banned` ("banned: clean"), `test`, `cover`, `build`, `e2e` ("e2e: tests ran, none skipped"), `arch`, `check.sh: all OK` |
| gate 2, 17:23, after every temporary edit was reverted | clean at `58bfb49`, empty before and after | 0 | 165 s | the same eight steps, `check.sh: all OK` |

From the result files, both runs: 121 unit tests in 14 files under `app/build/test-results/testDebugUnitTest` (0 failures, 0 errors, 0 skipped); `TEST-api37.xml` `tests="1" failures="0" errors="0" skipped="0"` (`ColdStartTest.happy_a_cold_start_shows_the_sample_plan_and_today`, 17 s). Coverage from the Kover XML reports: the app without composables and generated code 862 of 874 lines, 98.63 percent (floor 85); `domain` 582 of 591 lines, 98.48 percent (floor 95) and 561 of 588 branches, 95.41 percent (floor 90). The implementer's numbers are confirmed to the digit.

In both runs the `test` step printed `> Task :app:testDebugUnitTest FROM-CACHE` (finding 14); the tests themselves ran in the `cover` step.

## Findings

### 1. BLOCKING -- a valid plan can carry a `step` of 0.0, and an exponent written with leading zeros changes the number (code review 1, confirmed)

`app/src/main/kotlin/com/infiniteroomlabs/yawta/domain/plan/JsonNumbers.kt:42-52` and `:76-112`. Run: `PlanParser.parse` of the sample with one raw literal replaced (`build/qa4/probe-domain-probe-2.txt`).

| Where | Literal | Expected | Observed |
|---|---|---|---|
| `step` | `1e-400` | refused, `exclusiveMinimum` (it is 0 as a double) | VALID, `step=0.0` |
| `step` | `1e-324` | refused | VALID, `step=0.0` |
| `step` | `5e-0000000001` | 0.5 | VALID, `step=1.0E-7` |
| `step` | `1e-99999999` | refused | VALID, `step=1.0E-7` |
| `start` | `1e-99999999` | 0.0 | VALID, `start=1.0E-7` |
| `defaultRestSeconds` | `1e+0000000002` | 100 | INVALID `maximum` |
| `defaultRestSeconds` and `restSeconds` | `1e-00000000` | 1 | INVALID `type` |
| `defaultRestSeconds` | `1e9999999` (seven digits, the comment says six) | `maximum` | `maximum` (handed to BigDecimal as written; doc drift only) |

Fix, tested form (`build/qa4/tested-fix-findings-1-2.patch`, tests in `build/qa4/tested-fix-QaFixTest.kt.txt`): strip the leading zeros of the exponent before measuring it; after `toDouble()`, refuse a value that is not above an exclusive minimum; keep the saturation value for a huge negative exponent positive but below the smallest double (`1e-400`), so it reads as 0.0 and still fails `exclusiveMinimum`, `minimum` when negative, and `type` on an integer. With it: `fmt` clean, `lint` (detekt and both Lint variants) BUILD SUCCESSFUL, the full unit suite 125 tests, 0 failures (121 plus the 4 proposed tests), and the table above reads as expected (`build/qa4/probe-domain-cap-probe.txt`). The assertion at `PlanHostileInputTest.kt:105` has to change with it (it becomes `exclusiveMinimum`).

The fix as the code-review lane wrote it does NOT work: "with that, `TINY` can go: a saturated negative exponent can be read as zero" turns two existing tests red (`build/qa4/fix12-variant.log`): `-1e-99999999` on `start` becomes a valid 0 instead of `minimum`, and `1e-999999999999` on an integer field becomes a valid 0 instead of `type`.

### 2. BLOCKING -- `schemaVersion` accepts text that is not a JSON number (code review 2, security 3, simplification 19; confirmed)

`app/src/main/kotlin/com/infiniteroomlabs/yawta/domain/plan/PlanReader.kt:39-46`. Run: the sample's text with `"schemaVersion":1` replaced by each literal.

| Literal | Expected | Observed |
|---|---|---|
| `01`, `+1`, `1.`, `.1e1`, `001.000` | refused (not JSON) | VALID |
| `1.0`, `1e0`, `10e-1` | valid (JSON numbers equal to 1) | VALID |
| `0x1`, `1d`, `1f`, `1_0`, `true`, `"1"`, `2` | refused | INVALID `/schemaVersion schemaVersion` |

Fix, tested (same patch): `val number = version?.let { JsonNumbers.numberOf(it) }`, with `numberOf` made reachable. After it the five literals of the first row report `/schemaVersion schemaVersion` and the second row stays valid; suite green as under finding 1. The related nit holds as read: the message at `PlanReader.kt:52` quotes the whole value ("this file says 01"; for an array or object, up to the whole file).

### 3. BLOCKING -- the architecture model says `ui` validates the plan; only `data.PlanStore` calls the parser (code review 3, confirmed by reading)

`docs/architecture/model.c4:37-38`. `grep -rn PlanParser app/src/main/kotlin` outside `domain/plan`: `data/PlanStore.kt:5, 53, 63` and nothing else; no file under `ui/` imports `PlanParser`, `PlanParseResult`, `PlanError`, or `PlanRules`. The model has `yawta.ui -> yawta.domain 'validates the plan, resolves the week'` and no relationship from `yawta.planStore` to `yawta.domain`. The gate cannot see this (`arch` is green). The proposed relabel plus the new edge plus `mise run arch:gen` was NOT run here.

### 4. ADVISORY (fix commit; hard deadline Phase 5) -- a very long number costs over a minute on the device, and one such plan is VALID, so it is paid on every start (security 1, code review 4; confirmed, and worse than estimated)

`JsonNumbers.kt:85-98`, `PlanReader.kt:41-45`. No test has a number longer than 26 digits.

| Input (file under 262144 bytes) | Desktop JVM (JDK 25) | Managed device api37, debug build |
|---|---|---|
| the sample | under 1 ms warm | 221 to 261 ms |
| A: `defaultRestSeconds` = 1 then about 255000 zeros | INVALID `maximum`, 1307 ms | Invalid, 69579 ms |
| B: `defaultRestSeconds` = `1.` then about 255000 zeros | VALID, value 1, 1172 ms | Valid, 72172 ms |
| C: `schemaVersion` of about 255000 digits | INVALID `schemaVersion`, 1049 ms | not run |
| `1.` then 100000, 50000, 10000 zeros | 195, 70, 3 ms | 14274, 5487, 10137 ms (the 10000 case ran first and paid a one-time cost) |

Desktop: `build/qa4/probe-domain-probe-2.txt`. Device: a planted instrumented test whose failure message carries the timings (`build/qa4/plant-e2e.log`, source in `build/qa4/QaPlantedDeviceTest.kt.txt`). Then the real thing, on a hand-started emulator from the managed device's image (`build/qa4/device-session-2.txt`): input B written to `files/plan/active.json` with `run-as` -> the app shows "Loading the plan" (`build/qa4/device-slow-plan-loading.png`) and the plan appears after 154 seconds, on the first start and again on the second; nothing crashes and nothing is set aside, because the file is valid.

Nobody can put that file there in Phase 4 (no import; I needed `run-as` on a debuggable build), which is the only reason this is not blocking. Fix, tested (`build/qa4/tested-fix-findings-1-2-and-length-cap.patch`): in `numberOf`, refuse a literal longer than 40 characters before the pattern and before `BigDecimal` (`it.content.length <= MAX_NUMBER_LENGTH`), with `schemaVersion` read through `numberOf` as in finding 2. After it, on the desktop: A 16 ms, B 12 ms, C 7 ms, each refused (`type` on the field, `schemaVersion` for C); `fmt`, `lint`, the 125 unit tests, and the `cover` step all pass (app 98.63 percent of lines; `domain` 98.56 percent of lines, 96.37 percent of branches). The tested form reports `type` ("expected an integer, found a number"); the security lane's own rule id (`number`) would read better and was not run. Not re-timed on the device with the cap.

### 5. ADVISORY -- two-digit item and list numbers break onto two lines at font scale 2.0 (code review 7, confirmed for most numbers)

`app/src/main/kotlin/com/infiniteroomlabs/yawta/ui/plan/PlanScreen.kt:245-250`, `app/src/main/kotlin/com/infiniteroomlabs/yawta/ui/notes/NotesScreen.kt:123-128`. Temporary Robolectric test (native graphics, 320 dp wide, `FontScale(2f)`), a block of 50 items and a list of 30 entries (`build/qa4/probe-ui-probe-3.txt`): the 28 dp column holds "10" exactly (27.0 px of 28), so 10 to 19, 21, 31, and 41 stay on one line, and 28 of the 41 two-digit item numbers (20, 22 to 30, 32 to 40, 42 to 50) are laid out as two lines, "2" over "0" (box 28 x 65); in Notes, 20 and 22 to 30. `assertNoTextOverflows` does not flag a wrap, and the sample has at most four items, so no test sees it. The code-review lane's reading "10 wraps" is refuted for 10 itself and confirmed for the rest.

Fix, tested (`build/qa4/w7.patch`): `Modifier.widthIn(min = 28.dp)` at both places -> 0 numbers on more than one line, `PlanScreenTest` and `NotesScreenTest` green. Side effect to decide on: the column then is 34 to 36 px wide on those rows only, so the item text of rows 20 and up starts 6 to 8 px further right than on rows 1 to 19.

### 6. ADVISORY -- at font scale 2.0 on a 320 dp screen the navigation labels break inside the word; nothing is clipped (code review 7, second part)

`app/src/main/kotlin/com/infiniteroomlabs/yawta/ui/YawtaApp.kt:71`, `app/src/main/kotlin/com/infiniteroomlabs/yawta/ui/theme/Type.kt:45`. `YawtaApp` at 320 x 640 dp and `FontScale(2f)` (`build/qa4/robolectric-app-320x640-scale2.png`, described: the header and today card fill the screen; the bar shows Plan and Log on one line and "Note" over "s", "Setti" over "ngs"). Measured: labels at 27 px; "Notes" and "Settings" are two lines in 74 px tabs; the bar grows from 80 to 106 px and `assertNoTextOverflows` on the whole app passes. So F-18's "without clipping or overlap" holds, the reading is poor, and no test in the suite composes `YawtaApp` at font scale 2.0. Phase 10's accessibility pass, or a smaller label style now.

### 7. ADVISORY (decide before Phase 5) -- a right-to-left override in plan text reorders the app's own characters (security 4, confirmed for two of its three cases)

`PlanScreen.kt:98, 104, 191, 222`. A plan with `setsOption.label` = U+202E + `tluafed` and `dayTypes.rest.label` = U+202E + `yad` validates. As composed (Robolectric native text layout, characters sorted by their drawn position, `build/qa4/probe-ui-probe-2.txt`):

- `sets_option`: logical `<U+202E>tluafed: 3` is drawn `3 :default` -- the app's colon and the chosen value sit in front of the label, every run right-to-left. Confirmed.
- `day_type_day`: logical `<U+202E>yad day`, every character in a right-to-left run, so the app's " day" is reversed. Confirmed (the lane's example happens to be a palindrome, so it looks unchanged).
- `next_up` with an item name ending in U+202E: the full stop is in a right-to-left run but is drawn in the same place. Not a visible change; that case is refuted.

Proposed fix (a), checked as a composed text, not as an edit of the screens: the same three strings with the plan text wrapped in U+2068 ... U+2069 are drawn `default: 3`, `day day`, `Next up: Goblet squat.` with the app's characters in left-to-right runs. So a first-strong isolate around every substituted plan string works. Part (b), refusing direction controls in the validator, is a product decision and was not run.

### 8. ADVISORY -- the 24-hour branch of the session time works but no test of the suite runs it; one locale's pattern is refused by `java.time` under Robolectric (code review 6)

`PlanScreen.kt:283-287`, `app/src/main/kotlin/com/infiniteroomlabs/yawta/ui/plan/PlanText.kt:30-34`.

- Robolectric with `ShadowSettings.set24HourTimeFormat(true)`: "Next session: Monday at 18:00, Lift."; with false: "Next session: Monday at 6:00 PM, Lift.". On the emulator with the date set to a Saturday: the same two texts for `time_12_24` 12 and 24 (`build/qa4/device-session-3.txt`). Claim confirmed; the suite asserts only the 12-hour text.
- Every available locale (1158) through `getBestDateTimePattern` and then `DateTimeFormatter.ofPattern`: 6 failures, all for the locale `tok`, whose patterns are `#HH:mm` and `#h:mm` with the day period ("Pattern includes reserved character: '#'"). With `@Config(qualifiers = "b+tok")` composing the Plan screen on a rest day throws that `IllegalArgumentException`. On the emulator with the app locale set to `tok` the screen showed "Next session: Monday at 18:00, Lift." and nothing crashed, so this is shown for Robolectric's ICU data and the host's `java.time` only. The cheap guard (catch `IllegalArgumentException` and fall back to `HH:mm`, or format with the platform's own time format) was not run.

### 9. ADVISORY -- the snackbar does not take token colors, against the section 8 callout (code review 8, confirmed)

`app/src/main/kotlin/com/infiniteroomlabs/yawta/ui/theme/Theme.kt:16-30`. `colorSchemeOf(...)`: light `inverseSurface` `#322f35` and `inverseOnSurface` `#f5eff7`, dark `#e6e0e9` and `#322f35`; none equals any of the nine tokens (ink is `#1e1929` light, `#eee9f4` dark). On the emulator the message itself shows as specified (`build/qa4/device-recovered-message.png`). The proposed two assignments were not run.

### 10. ADVISORY -- one real sleep in the JVM tests; it did not flake in ten runs (code review 9)

`app/src/test/kotlin/com/infiniteroomlabs/yawta/ui/plan/PlanViewModelTest.kt:180-191`. The class run ten times, each a fresh run of the test task (`--rerun --tests '*PlanViewModelTest'`): 10 of 10 green, 10 tests each, the factory test 0.086 to 0.105 s against its 10 s bound (`build/qa4/flake-summary.txt`). The work order's "no real sleep" is still not met by this one loop; `MainActivityTest` waits on the same background read through `compose.waitUntil` with a 10 s bound.

### 11. ADVISORY -- three hostile-input tests assert less than their names say (code review 9, security question 1)

`app/src/test/kotlin/com/infiniteroomlabs/yawta/domain/plan/PlanHostileInputTest.kt:46-51, 163-179`. The stronger cases, run on the full sample: `defaultRestSeconds` as `NaN` -> `/defaultRestSeconds type`; `name` as an unquoted `hello` -> `/name type`; `showSetsOption` as `TRUE` -> `type`. So all three would pass as written by the lane. 40 blocks of 50 items (88947 characters) -> `/blocks V-07` (after five V-02 errors of my edit) in 5 ms, so a count over V-07 under the size limit is handled; the existing "ten thousand items" test is refused by size and never reaches that. My own 7000-item text was 285971 characters and so also only hit V-08.

### 12. ADVISORY -- nothing found that makes the parse of a stored file throw; the wide catch stays a belt (security 2)

150000 seeded mutations of the sample (insert, delete, replace, repeat, cut; brackets, quotes, escapes, digits, control and direction characters): `PlanParser.parse` threw nothing, the JSON library alone threw nothing but `IllegalArgumentException`, no text the library accepted was deeper than the scan allowed without a `depth` error (deepest tree 9), 18715 were valid. Through `PlanStore` on real files: 31 named hostile files (empty, a NUL, byte order marks, UTF-16, 100000 open or closing brackets, 200000-character literals, names, slugs, times, and exponents, the exact size limit and one byte over) and 3000 mutations: nothing thrown, each either read as a plan or set aside (`build/qa4/probe-domain-probe-2.txt`). On the emulator a corrupt `active.json` gave the message once, `active.json.bad` kept, no message on the second start. The proposed catch of `RuntimeException` in `PlanStore.read` was not run (it needs an injected parser). The regular expressions on the device's engine with long input were exercised only as far as the timing test of finding 4 goes (a 253054-digit number passes through `NUMBER` there without an error).

### 13. ADVISORY -- the library has its own nesting guard (code review claim 7, confirmed)

`Json.parseToJsonElement` alone: 16 and 100 nested arrays parse; 500, 1000, 10000, and 100000 give `JsonDecodingException: Json input is too nested and may be impossible to parse without stack overflow`, an `IllegalArgumentException`, on the desktop JVM. So the scan is not the only thing between deep input and the stack; it is what gives the `depth` rule and the pointer.

### 14. ADVISORY -- the gate's `test` step can be served from the build cache

`scripts/check.sh:147-150`, `gradle.properties:5`. Both clean gate runs printed `> Task :app:testDebugUnitTest FROM-CACHE` in `test`; the 121 tests ran once, in `cover` (a different task input). A planted failure still turns `test` red (below), so nothing is hidden today; but a test whose result depends on time or the machine is not run again by this step, while `e2e` passes `--rerun` for exactly that reason. Not new in this phase; one `--rerun` would settle it.

### 15. ADVISORY -- the font scale wrapper is not linear (simplification 27's reason, refuted; no change needed)

`app/src/test/kotlin/com/infiniteroomlabs/yawta/ui/ComposeTesting.kt:13-21`. Under `FontScale(2f)`: `density.fontScale` 2.0, 15 sp = 27.0 px, an 18 sp line 32 px. So the wrapper already applies Android's non-linear scaling for large text; "the wrapper scales text linearly ... the stricter test" does not hold. Leaving it is still right.

### 16. ADVISORY -- carried as read, not run

- The `characters` rule refuses a line break or a tab in a note paragraph (observed: `/notes/2/blocks/2/text characters` for both). It is as documented; the owner's decision before Phase 5 (code review 5).
- `scripts/dependency-metadata.sh:41-49` keys the connected-device run on `ANDROID_SERIAL` (security 8); confirmed by reading; not run, since it would need a device and no refusal exists to observe.
- The plan store's move without `ATOMIC_MOVE` (security 6), the `.bad` file in backup (security 7), the one-shot message's edge cases (code review 10), and the Notes screen with 18000 text nodes (security 9): not run; the last needs a phone to mean anything.

## Deliverables (work order item 2)

| Deliverable | Verdict | Evidence |
|---|---|---|
| `domain.plan` | met, except findings 1 and 2 | 20 hand-derived cases below; fuzz of finding 12; "every schema rule" fails for `step` and for `schemaVersion` |
| `domain.schedule` | met | cases F1 to F7 below |
| Bundled sample and plan store read path | met | `SampleAssetTest` goes red on one changed byte (below); the fallback on real files and on the emulator (finding 12) |
| Plan and Notes screens, navigation | met | the emulator in light and dark (below); `YawtaAppTest`; Log and Settings say they arrive later |
| Theme, fonts, edge-to-edge, strings | met | screenshots; `FontRecordTest`; no `Text("...")` literal in `app/src/main/kotlin`; finding 9 is a callout that overstates |
| Tests and coverage | met | counts and floors above; finding 10 |
| End-to-end | met | `TEST-api37.xml` in both gates; a planted device failure goes red |
| Dependency verification | met as read | `git diff --numstat main...HEAD -- gradle/verification-metadata.xml` is `31 0`; the Linux step not re-run here |
| `arch` safe against a second copy | met | run with a copy and a control (below) |
| Architecture model | met with finding 3 | both elements exist; one label is untrue and one edge is missing |
| Version, changelog, docs | met for this stage | entries under `[Unreleased]`; no non-ASCII byte in any changed text file |
| Acceptance | met locally; CI green on `e8cfe46` | gates 1 and 2; the installed debug build shows the sample plan (below) |

## Fidelity to the oracle (work order item 3)

Expected values derived by hand from the spec and `docs/reference/sample.plan.json`, observed through a temporary test (`build/qa4/probe-domain-probe-2.txt`). All 20 match.

| # | Case | Expected = observed |
|---|---|---|
| F1 | Saturday 2026-12-19 | week 12-14 to 12-20 (strength, walk, strength, walk, strength, rest, rest); next session Monday 12-21 18:00, Lift |
| F2, F3 | Sunday 12-20; Tuesday 12-15 | next session Monday 12-21; next up `walk-30` |
| F4, F5 | 2028-02-29; 2027-01-01 | weeks 2028-02-28 to 03-05; 2026-12-28 to 2027-01-03 |
| F6 | New York, both 2026 changes | 03-09T03:59:59Z is still Sunday 03-08 (week of 03-02), 04:00:00Z is Monday 03-09; 11-02T04:59:59Z is Sunday 11-01 (week of 10-26), 05:00:00Z is Monday 11-02 |
| F7 | no session anywhere, a rest day | no line |
| F8 to F11 | end equals start; default 4; `week.monday` unknown; an extra property in a timer | `/dayTypes/strength/session/end V-05`; `/setsOption/default V-04`; `/week/monday V-01`; `.../timers/0/extra additionalProperties` |
| F12 | `schemaVersion` 2 in a file with other errors | one error, message "this app reads plan files of schemaVersion 1 only; this file says 2" |
| F13, F14 | 262144 and 262145 bytes; one and two byte order marks | valid and `V-08`; valid and `json` |
| F15 | 25 unknown top-level properties | 20 errors |
| F16 to F20 | a block twice in a day; an item id twice; no `setsOption`; lead 20; start `24:00` | `V-06` at index 2; `V-03` at the second use; `V-04` at the root; `enum`; `pattern` |

On the emulator (API 37 image of the managed device, started by hand read-only, the debug APK of a fresh build installed; `build/qa4/device-session.txt` and the `device-*.png` files):

- Plan, light (`device-plan-light.png`): the tagline in the accent color, "Sample Week", the summary, an accent card "Today is Monday" with the day's summary and "Next up: Goblet squat.", seven day buttons with Mon inverted, "Today's plan" with "0 of 8 done" in green and an empty bar, the "Strength circuit" card, and the bar with Plan selected; the content runs under a transparent status bar and stops above the navigation bar.
- Plan, dark (`device-plan-dark.png`): the same layout on a near-black background, the card in the lighter pink accent with dark text, Mon as the light inverted button.
- Notes, light and dark (`device-notes-light.png`, `device-notes-dark.png`): sections under strong rules ("Rules", "Leave these out", "When you miss a session"), numbers in the accent color, bold leads, bullets, a subheading, and a muted footnote.
- Log and Settings show their placeholder sentences; back from Notes returns to Plan; 0 fatal exceptions in logcat. The first start needed the snapshot's "System UI isn't responding" dialog closed with Wait, by its resource name.

## Seams and test quality (work order items 4 and 5)

- Seams: `PlanStoreTest` and my corpus use real files in a temporary directory; `PlanViewModelTest` reads the asset through the Android asset manager into the real store; `MainActivityTest` runs the app's own container; no mocking library is on the classpath (`grep` for mockk and mockito: nothing).
- 122 test functions, each starting with a tag (the `banned` step, and a `grep` of every function after `@Test`): happy 40, sad 27, raging 17, edge 31, corner 7, as the implementer's table says. No ignore, assumption, retry, or flaky marker. One real sleep (finding 10). The Kover exclusion lines are unchanged against `main`.

## The gate still bites (work order item 6)

| Plant | Step run | Expected | Observed |
|---|---|---|---|
| a failing unit test | `mise run check -- test` | red | `QaPlantedFailingTest > happy_qa_planted_unit_failure FAILED`, `122 tests completed, 4 failed`, `BUILD FAILED`, exit 1, no dirty-tree line |
| a domain object that imports `android.util.Log` (an inlined constant and a call) | the same run | the import rule fails | both halves: `...QaPlantedAndroidImport.class -> android/util/Log` and `...QaPlantedAndroidImport.kt:3: android.util.Log` |
| one byte of the bundled sample changed | the same run | `SampleAssetTest` fails | `arrays first differed at element [208]; expected:<87> but was:<119>` |
| `DOMAIN_PATH` pointed at a package that does not exist | `:app:testDebugUnitTest --tests '*DomainImportRuleTest'` | the scan must not pass empty | the two scan tests pass on nothing and `sad_the_domain_scans_read_classes_and_sources_so_an_empty_scan_cannot_pass FAILED`: "no class read under ..." (`4 tests completed, 1 failed`) |
| a failing device test | `mise run check -- e2e` | red | `> Task :app:api37DebugAndroidTest FAILED`, `e2e: FAILED ...QaPlantedDeviceTest.happy_qa_planted_device_failure` with its message, `TEST-api37.xml` `tests="2" failures="1"`, exit 1 |
| a copy of `docs/architecture` under `build/qa4/arch-copy` | `mise run check -- arch` | green | `loaded 1 projects`, `check.sh: arch OK`, exit 0 |
| control: the same copy, LikeC4 given the repository root | `likec4 validate .` | fails as before the fix | `loaded 2 projects`, `Specify exact project, known: [yawta, yawta-1]`, exit 1 |

The copy was removed by its exact path after each run.

## Manifest (work order item 7; security question 5, confirmed on a fresh build)

`--rerun-tasks :app:assembleDebug :app:assembleRelease :app:checkManifestPermissions` (91 tasks executed), then `aapt2 dump xmltree` of both APKs (`build/qa4/apk-manifest-*.txt`): one `permission` and one `uses-permission`, both `com.infiniteroomlabs.yawta.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION` at protection level 2 (signature); no `INTERNET`; one activity, `ui.MainActivity`, exported; one provider, `androidx.startup.InitializationProvider`, not exported; no receiver, no service, no `ComponentActivity`. Debug and release agree; `allowBackup` is true in both.

## Claims and proposed fixes that were run

| Lane and item | Claim or fix | Result |
|---|---|---|
| Code review 1 | `step` of `1e-400` is a valid 0.0; `5e-0000000001` is read as 1e-7; `1e+0000000002` and `1e-00000000` are refused | confirmed (finding 1) |
| Code review 1, fix | strip zeros, check the double, drop `TINY` | works only with a tiny positive value kept; as written it breaks 2 tests |
| Code review 2, security 3, simplification 19 | `01`, `+1`, `1.` validate; also `.1e1` | confirmed; fix works |
| Code review 3 | model label and missing edge | confirmed by reading; fix not run |
| Code review 4, security 1 | long digit strings are slow; input B is valid | confirmed: about 1.2 s desktop, 72 s in a device test, 154 s per start in the app |
| Security 1, fix | a length cap before `BigDecimal` | works at 40 characters: 7 to 16 ms, suite and `cover` green |
| Code review 6 | the 24-hour text | confirmed correct, on Robolectric and on the emulator; the pattern risk shown for one locale on Robolectric only |
| Code review 7 | two-digit numbers wrap at font scale 2.0; navigation labels | confirmed for 28 of 41 numbers, not for 10 to 19; labels wrap inside the word, nothing clipped |
| Code review 7, fix | `widthIn(min = 28.dp)` | works; ragged text column on rows 20 and up |
| Code review 8 | snackbar colors are not tokens | confirmed; fix not run |
| Code review 9 | the polling loop may flake | not seen in 10 runs |
| Code review 9 | three stronger hostile cases; a count over V-07 under the size limit | all behave as the lane expects |
| Code review claim 7 | the library does not overflow the stack by itself | confirmed up to 100000 levels |
| Security 2 | another throwable from parsing a stored file | none found in 150000 + 3031 inputs; fix not run |
| Security 4 | an override reorders app text | confirmed for two cases, refuted for the trailing full stop; isolates work |
| Security question 1 | the scan and the library never disagree on depth | no disagreement in 150000 mutations |
| Security question 5 | manifest claims | confirmed on a fresh build |
| Simplification 1 | `decodeToString(throwOnInvalidSequence = true)` | applies cleanly; `fmt`, `lint`, `test` (121) green |
| Simplification 2 | drop `?.let` at 16 sites | applies cleanly; green |
| Simplification 3 | one factory for `PlanUiState.Ready` | applies (as `Ready.of(...)`); green |
| Simplification 4 | shared `samplePlan`, `BOM`, `found(...)` | applies cleanly; green |
| Simplification 5 | one `text(...)` and one `literalOf(...)` | applies cleanly; green |
| Simplification 6 | `withLead` private in `NotesScreen.kt` | applies cleanly; green |
| Simplification 7 | exhaustive `when (destination)` | applies cleanly; green |
| Simplification 27 (reason) | the wrapper scales linearly | refuted (finding 15) |
| Implementer | coverage, test counts, tag table, `arch` with a copy, manifest | confirmed |

Each simplification was applied alone on a clean tree and followed by `mise run check -- fmt`, `-- lint`, `-- test`, each step's own result read (every `BUILD SUCCESSFUL`; the last line is the dirty-tree one); the diffs are `build/qa4/s1.patch` to `s7.patch`. Findings 2 and 5 of that lane touch the same lines as the fix for findings 1 and 2 here, so apply the fix first.

## State of the machine

- Tree: `58bfb49`, index untouched; `git status --porcelain` shows only `docs/phases/4/reports/qa.md`. No temporary file is left in the tree.
- `build/qa4/` (ignored) holds the logs, probe outputs, patches, screenshots, and the 256 KB test plan; the copy of `docs/architecture` made there is removed. One scratch directory of prepared edits is left outside the repository, in this session's scratch area.
- Processes: every Gradle call here reused a Gradle daemon and a Kotlin daemon that were already running before 16:35; I started none and stopped none. The emulator I started was stopped with `emu kill`; its two processes are gone and the repository's `adb devices` lists nothing. One emulator watchdog from the last gate's managed device run exits by itself within ten minutes. The `adb` server, which predates this work, was left running.
- The managed device's image was used read-only (date, locale, and `adb root` changes on that emulator were discarded with it); gate 2's `e2e` passed on the managed device afterwards.
