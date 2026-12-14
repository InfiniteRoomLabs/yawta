# Phase 4 (plan-view) -- code-review report

Verdict: **REQUEST CHANGES**

Branch `phase-4/plan-view` at `e8cfe46`, `git diff main...HEAD` (81 files). Read-only lane: nothing was built, run, or edited except this file. Every statement below comes from reading the code; where a statement needs a run to be certain it is marked **QA to run**.

Three findings are blocking. All three are small (a few lines each plus a test), and none questions the design. The rest of the phase reads as sound: the schema walk matches `docs/reference/plan.schema.json` rule for rule, V-01 to V-09 each have code and a test, `domain` has no Android dependency, time enters only through the injected clock, and the screens match F-02 to F-06 and F-12 as amended by the section 4 callout.

## Findings

### 1. BLOCKING -- a valid plan can carry a `step` of 0.0, and a long exponent can change a number's value

`app/src/main/kotlin/com/infiniteroomlabs/yawta/domain/plan/JsonNumbers.kt:42-52` and `:85-112`.

Evidence, by reading:

- `number()` checks the range on the `BigDecimal` and then returns `toDouble()`. `"step": 1e-400` passes `exclusiveMinimum` as a decimal (it is above 0) and becomes the double `0.0`. The result is `PlanParseResult.Valid` with `TrackField.step == 0.0`, which breaks the model's own promise (`Plan.kt:4-7`: every instance satisfies the schema; `TrackField.step` is "above 0"). Phase 7 builds the minus and plus buttons on that value. The same holds for any exponent from about `e-324` down to the saturation cut.
- `numberOf()` decides by the length of the exponent text (`MAX_EXPONENT_LENGTH = 8`), not by its value. Leading zeros make a small exponent "long": `5e-0000000001` is 0.5 and is read as `TINY` (1e-7), silently, in a valid plan; `1e+0000000002` is 100 and is refused as `maximum` on `defaultRestSeconds`; `1e-00000000` is 1 and is refused as `type` on an integer field. No real plan is written this way, but a validator that returns a different number than the file holds is wrong where it matters most (hostile input).
- The saturation value for a negative exponent, `TINY`, is accepted on `step` and `start` and stored as 1e-7. `PlanHostileInputTest.kt:105` asserts only that the plan is valid, not which value it got.
- Doc drift: the constant's comment and the spec section 5 callout say "more than six digits"; an unsigned exponent of seven digits (`e9999999`, eight characters) is handed to `BigDecimal` as written. Harmless, but the text and the code disagree.

Proposed fix (one place, `JsonNumbers`):

1. Strip the leading zeros of the exponent digits before measuring its length, so only a truly large exponent saturates.
2. In `number()`, check the double too: after `toDouble()`, when `exclusiveMinimum` is set and the double is not above the minimum, report `exclusiveMinimum` (a `step` that underflows to zero is zero for the app). With that, `TINY` can go: a saturated negative exponent can be read as zero, which `start` accepts and `step` refuses.
3. Tests: `step` of `1e-400` and of `1e-99999999` report `exclusiveMinimum`; `5e-0000000001` on `step` reads 0.5; `1e+0000000002` on `defaultRestSeconds` reads 100; the assertion at `PlanHostileInputTest.kt:105` names the expected outcome.

**QA to run:** parse the sample with `step` set to the raw number `1e-400` and print `track[0].step`; expected today: a valid plan with `0.0`.

### 2. BLOCKING -- `schemaVersion` accepts text that is not JSON

`app/src/main/kotlin/com/infiniteroomlabs/yawta/domain/plan/PlanReader.kt:39-46`.

Evidence: `Json.parseToJsonElement` in its default (strict) mode still reads an unquoted value as a non-string literal with its text as written (the test at `PlanHostileInputTest.kt:174` relies on this for `hello`). Every other numeric field goes through `JsonNumbers.numberOf`, whose RFC 8259 pattern refuses such text. `versionSupported` does not: it calls `toBigDecimalOrNull()` on the literal, which accepts `01`, `+1`, and `1.`. So `{"schemaVersion": 01, ...}` with an otherwise valid plan is `Valid`, although the file is not JSON, and the changelog and the section 5 callout say text that is not JSON is refused (`json`). `schemaVersion` is the only value read this way, and nothing checks it afterwards.

Proposed fix: read the version with the same reader as every other number (`JsonNumbers.numberOf(version)?.compareTo(BigDecimal.ONE) == 0`; make `numberOf` reachable from `PlanReader`). Add `01`, `+1`, `1.` as raw literals to `sad_another_schema_version_is_refused_alone...` (they then report `schemaVersion`, which is acceptable, or `json` if the lead prefers; either way not `Valid`).

A related nit at `PlanReader.kt:52`: the message interpolates the whole offending value (`this file says $version`), which for an object or array is up to the whole file. Cut it to a short prefix as `PlanParser.json` does for the parser's message.

**QA to run:** `PlanParser.parse` of the sample text with `"schemaVersion":1` replaced by `"schemaVersion":01`; expected today: `Valid`.

### 3. BLOCKING -- the architecture model says `ui` validates the plan; the code has `data` do it, and that dependency is not modelled

`docs/architecture/model.c4:37-38`; `app/src/main/kotlin/com/infiniteroomlabs/yawta/data/PlanStore.kt:3-6, 53, 63`.

Evidence: the only caller of `PlanParser.parse` in main code is `data.PlanStore` (the sample at line 53, the active file at line 63). `ui` uses the domain's model types and `Schedule` (the week, the day, the today line) and never the parser. The model has `yawta.ui -> yawta.domain 'validates the plan, resolves the week'` and no relationship from `yawta.planStore` to `yawta.domain`. So one label is untrue and one real dependency (allowed by the section 9 table: `data` may depend on `domain`) is missing. The gate cannot see this; `CLAUDE.md` makes it this lane's check ("a relationship that did not exist updates `docs/architecture/*.c4` in the same commit").

Proposed fix: relabel to `yawta.ui -> yawta.domain 'reads the plan model, resolves the week'`; add `yawta.planStore -> yawta.domain 'parses and validates the plan file'`; `mise run arch:gen`, stage the output; add the edge to the section 9 Mermaid graph and relationship list with a `STATE AS OF` line. If the lead would rather keep the datastore a passive element, then the honest alternative is to keep the model as is except for the label and say in the section 9 callout that `planStore` stands for the file and `data.PlanStore` together and that its use of `domain.plan` is inside that element; but the label still has to change.

Smaller, same file, advisory: `domain`'s description ("Plan, schedule, progress, timer, and reminder rules") is the spec's final wording; today the code has plan and schedule only. The work order says nothing may be modelled that the code does not have; a description is not an element, so I leave it to the lead.

### 4. ADVISORY -- a number with a very long digit string is slow to check (**QA to run**)

`JsonNumbers.kt:85-98`. `BigDecimal(String)` on a literal of up to 262144 digits is quadratic, and `wholeNumberOf` then calls `stripTrailingZeros()`, which divides by ten once per trailing zero: for `1` followed by about 260000 zeros (or `5.` followed by that many zeros, which is in range and so is not cut off by a range check first) that is about 260000 divisions of a 27000-word number. By my estimate that is many seconds on a desktop and far more on a phone; it runs on the I/O dispatcher, so no ANR, but the screen stays at "Loading the plan" and, from Phase 5, an import hangs. Nothing throws, so the "never throws" criterion holds.

Proposed fix: refuse a number literal longer than a small bound (40 characters covers every value the schema allows, written any sane way) before `BigDecimal` sees it, with rule `maximum` for an integer part that long or `type` otherwise; add a raging test with a 260000-digit literal under a time bound. **QA to run:** time `PlanParser.parse` with `defaultRestSeconds` set to `1` followed by 260000 zeros.

### 5. ADVISORY (owner decision before Phase 5) -- the `characters` rule refuses files the published schema accepts

`app/src/main/kotlin/com/infiniteroomlabs/yawta/domain/plan/JsonValues.kt:81, 161-171`. A line break or a tab in any string is refused, including in note paragraphs and cues, where a plan author may well write one. The schema (`docs/reference/plan.schema.json`) allows them, the implementer flagged it, and it is recorded in the section 5 callout; but it is a product decision, not a platform fact, and the owner's real plan is imported on the device only, so nobody can check it against this rule beforehand. If it holds a `\n` in one paragraph, Phase 5's import fails on it.

Proposed: decide now. Either allow U+000A (and U+0009) in the `text` type only, which Compose renders as a line break, or keep the rule and put it where authors look: a `pattern` in the schema's string definitions or at least its `description`, so the schema and the validator agree.

### 6. ADVISORY -- the 24-hour branch of the session time is untested, and the pattern crosses two formatters

`app/src/main/kotlin/com/infiniteroomlabs/yawta/ui/plan/PlanScreen.kt:283-287`, `PlanText.kt:30-34`. Only "6:00 PM" is asserted (`PlanScreenTest.kt:173`); no test sets the device to 24 hours, and composables are outside the coverage floor, so the gate does not notice. Section 5 names both formats. Add one Robolectric test with the 24-hour setting expecting "Next session: Monday at 18:00, Lift.".

Also: the pattern comes from `android.text.format.DateFormat.getBestDateTimePattern` (ICU letters) and is given to `java.time.format.DateTimeFormatter.ofPattern`. For the skeletons `hm` and `Hm` the letters I know of (`h`, `H`, `m`, `a`, quoted literals) mean the same in both; a locale whose pattern used a letter `java.time` does not know would throw inside composition. I could not verify every locale by reading. Cheap guard: format with `android.icu.text.SimpleDateFormat` or `DateFormat.getTimeFormat(context)` instead, or catch `IllegalArgumentException` and fall back to `HH:mm`.

### 7. ADVISORY -- fixed 28 dp number columns and the navigation bar at font scale 2.0 (**QA to run**)

- `PlanScreen.kt:245-250` and `NotesScreen.kt:123-128`: the item number and the list number sit in `Modifier.width(28.dp)` in `labelMedium` (15 sp, display bold). At font scale 2.0 a two-digit number is wider than 28 dp and, by my reading, breaks into two lines ("1" over "0"). A block may hold 50 items and a list 30 entries; the sample has at most four, so no test shows it, and `assertNoTextOverflows` would not flag a wrap. Proposed: `widthIn(min = 28.dp)` (the column then grows with the text), and one test with a block of ten items at font scale 2.0.
- `Type.kt` sets `labelMedium` to 15 sp display bold for the week strip. Material's `NavigationBarItem` takes its label style from the same slot, so the four destination labels are 15 sp bold as well. The font scale tests render `PlanScreen` and `NotesScreen` alone, never `YawtaApp`, so the navigation bar at 320 dp and font scale 2.0 ("Settings" at 30 sp in a quarter of the width) is untested. The goal block asks for the two screens only, so this is not a miss against the criterion; it is an F-18 risk for Phase 10. Proposed: one `YawtaApp` test at 320 dp and font scale 2.0 with the clipping check, or a dedicated style for the week strip so `labelMedium` keeps Material's size.

### 8. ADVISORY -- the snackbar does not take the token colors the spec callout says it does

`app/src/main/kotlin/com/infiniteroomlabs/yawta/ui/theme/Theme.kt:16-30`. The section 8 callout says the navigation bar and the snackbar take the tokens through the Material color scheme. Material's snackbar uses `inverseSurface` and `inverseOnSurface`, which `colorSchemeOf` leaves at the baseline defaults. Proposed: `inverseSurface = tokens.ink`, `inverseOnSurface = tokens.bg` (the "ink" token is defined for exactly such bars), and assert both in the two theme tests; or correct the callout.

### 9. ADVISORY -- test quality

- `app/src/test/kotlin/com/infiniteroomlabs/yawta/ui/plan/PlanViewModelTest.kt:180-191`: a polling loop on `System.nanoTime()` with `Thread.sleep(10)`, over the real `Dispatchers.IO`. It is the only real sleep in the JVM tests. It asserts only the plan id, so the system clock cannot make it wrong, but it can be slow or flaky under load. Proposed: let `PlanViewModel.factory` take the dispatcher (default `Dispatchers.IO`) and pass `Dispatchers.Unconfined` here, or accept it with a comment that names the bound.
- `app/src/test/kotlin/com/infiniteroomlabs/yawta/domain/plan/PlanHostileInputTest.kt:163-179`: the cases `{"week": NaN}`, `{"week": Infinity}`, and `{"schemaVersion": 1, "id": hello}` assert only "some error". Each of those files lacks required properties, so the assertion would hold even if the unquoted literal were accepted as a value. The test's name ("do not throw") is honest, but nothing pins what a lenient literal does. Proposed: three cases on the full sample (`defaultRestSeconds` as `NaN` -> `type`, `name` as an unquoted `hello` -> `type`, `showSetsOption` as `TRUE` -> `type`), each with its exact pointer and rule. Finding 2 is the hole this would have shown.
- `PlanHostileInputTest.kt:46-51`: "ten thousand items ... without reading them all" is refused by size (V-08), which is correct, but it means no test sends a hostile item count that fits the size limit. `PlanParserTest` covers 201 items (V-07); a case with 40 blocks of 50 items (about 100 KB) would pin that V-07 and the error cap hold together.
- Taxonomy: every `@Test` function in `app/src/test` and `app/src/androidTest` starts with one of the five tags (checked by grep). The table-driven validation cases assert the exact list of pointer and rule, so each can fail; `ComposeTestingTest` shows the clipping check failing on three planted cases. The week strip's texts are outside that check (`clearAndSetSemantics`), as the implementer said; by construction they cannot clip, since the row gives them unbounded width and scrolls.
- Kover: the exclusion list is unchanged from Phase 3 (`BuildConfig`, `@Composable` functions, `ComposableSingletons`), each with its reason (`app/build.gradle.kts:300-307`). Note for the lead: `timePattern` and `currentLocale` are composables only because they read composition locals, so the branch in finding 6 is excluded with them.

### 10. ADVISORY -- the plan store's one-shot message, edge cases

`app/src/main/kotlin/com/infiniteroomlabs/yawta/data/PlanStore.kt:62-78, 84-89`; `app/src/main/kotlin/com/infiniteroomlabs/yawta/ui/YawtaApp.kt:54-59`.

- The file is moved aside during `read()`, and the flag lives only in the view model. If the process dies between the read and the snackbar, the user is never told (the next read finds no file). If the activity is recreated while the snackbar shows, the effect restarts and the message shows a second time. Both are narrow; a line in the section 6 callout is enough.
- Any `IOException` while reading (not only a corrupt file) sets a possibly valid plan aside. That matches section 6 ("unreadable"), and the file is kept as `.bad`, so nothing is lost; noted so Phase 5 does not assume `.bad` always means invalid content.
- Threading is as specified: `read()` runs on the injected dispatcher (`PlanViewModel.kt:80`), the asset and the file are read there, `samplePlan` is a synchronized lazy, and the main thread touches only `context.filesDir` in `AppContainer`. `Files.move` with `REPLACE_EXISTING` inside one directory is a rename; whether it is atomic on every file system is not something I can verify by reading (**QA** cannot either; leave it INFERRED).

## Checked and found sound

- Validator against the schema: every keyword of every definition has a reader call with the schema's limit (`SchemaLimits.kt` matches the schema number for number: 80, 500, 12, 24, 7, 40, 12, 50, 3, 4, 600, 3600, 10, 5, 20, 50, 30, 100000, 1000, the lead-minute enum), `additionalProperties: false` at all 18 object shapes, `required` everywhere, `propertyNames` on both maps, `oneOf` by `type`. Slug and time patterns use whole-match, so a trailing line break does not slip through. String length counts code points.
- V-01 to V-09: code and a test each (V-01 `PlanReader.kt:103-107`, V-02 and V-06 `:186-199`, V-03 `BlockReader.kt:94-100`, V-04 `PlanReader.kt:76-79, 130-140`, V-05 `:210-212`, V-07 `BlockReader.kt:44-46`, V-08 `PlanParser.kt:41-44`, V-09 `BlockReader.kt:121-127`).
- Error cap (20, `ErrorSink`), JSON pointers with `~0` and `~1` escaping (tested), rule ids as the callout lists them, another `schemaVersion` reported alone with "schemaVersion 1" in the message (apart from finding 2), a single leading byte order mark stripped.
- `JsonShapeScan` as a scanner: it tracks strings with escapes (so braces, brackets, commas, and quoted colons inside strings are skipped), ignores numbers and literals, keeps array indexes per frame, and compares member names after decoding escapes. I looked for an input on which it and the JSON parser disagree about where a string ends and found none that the parser accepts: an unquoted literal ends at a quote or a backslash in the parser, which then fails, so nesting cannot be hidden from the scan inside something the parser reads as a value. Keys must be quoted in the parser's strict mode, so the scan sees every key the parser does. On malformed text the scan may report `duplicateKey` or `depth` where the parser would have said `json`; that is a refusal either way.
- `domain` has no Android dependency: the imports are `kotlinx.serialization.json`, `java.math`, `java.nio` (in `domain.plan`) and `java.time` (in `domain.schedule`), as the section 9 table and callout say; the import rule's third test pins that both scans read real files.
- Time: the only clock is `AppContainer.clock` (a new system clock per call, so a zone change is seen), read in `PlanViewModel` at load and in `refreshToday()` on resume. `Schedule` is pure over `LocalDate`, so daylight saving cannot move anything except through `LocalDate.now(clock)`, which the tests pin on both 2026 changes in America/New_York and on a zone change. The next session looks at days +1 to +7, as F-03 says ("the next seven days"), including the same weekday a week ahead.
- F-03 to F-06 and F-12 texts against the spec and the section 4 callout, word for word: "Today is <weekday>", "Next up: <name>.", "Next session: <weekday> at <time>, <label>.", "Today's plan", "<Weekday>'s plan", "<done> of <total> done" hidden with the bar when the day has no items, "<label> day" with the summary for a day type without blocks, items numbered from 1 per block, dose in accent, cue muted, week buttons announced as "<weekday>, <label>" plus ", today". `selectedDay` lives only in the view model state (no saved state, no store), is today on cold start, and resets when `refreshToday()` sees another date; only the navigation destination is saved (`rememberSaveable`), which the spec does not forbid.
- `scripts/` and `.github/`: no file under `.github/` changed. `scripts/check.sh` and `scripts/arch-gen.sh` only add the `docs/architecture` argument to the three LikeC4 calls; the `mise.toml` tasks do the same. `scripts/dependency-metadata.sh` runs `:app:connectedDebugAndroidTest` only when `ANDROID_SERIAL` is set and says so otherwise. Every script keeps mode 100755 (`scripts/lib/release.sh` 100644, as before).
- Docs: no non-ASCII byte in any changed text file (grep over the diff's file list); the changelog entries sit under `[Unreleased]`; the spec callouts are single unwrapped paragraphs and match the code except where findings 1, 3, and 8 say otherwise. The bundled asset is byte-identical to `docs/reference/sample.plan.json` (`cmp`). Commit messages carry no trailer the repository does not use.

## Claims for QA to run (collected)

1. Finding 1: `step` of `1e-400` gives a valid plan whose `step` is `0.0`; `5e-0000000001` gives `1e-7`.
2. Finding 2: `"schemaVersion":01` (also `+1`, `1.`) with the rest of the sample gives `Valid`.
3. Finding 4: time to parse the sample with a 260000-digit integer in `defaultRestSeconds`, and with `5.` followed by 260000 zeros.
4. Finding 6: with the device set to 24 hours, the today card reads "Next session: Monday at 18:00, Lift.".
5. Finding 7: a block with ten or more items at font scale 2.0 and 320 dp (does "10" wrap?), and `YawtaApp` at the same size (are the navigation labels clipped?).
6. Finding 8: the snackbar's container color in the dark theme equals none of the tokens.
7. My reading that the JSON library's tree reader does not overflow the stack by itself at great depth is from memory of its source, not from this tree; the scan makes it moot, and `raging_nesting_one_hundred_thousand_levels...` covers the scan.
