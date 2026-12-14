# Phase 4 (plan-view) -- simplification report

Branch `phase-4/plan-view` at `e8cfe46`, `git diff main...HEAD` (81 files). Read-only lane: nothing was built, run, edited, staged, or committed; every claim below comes from reading the sources, and none was checked by running a test. Paths are relative to the repository root; `main/` stands for `app/src/main/kotlin/com/infiniteroomlabs/yawta/` and `test/` for `app/src/test/kotlin/com/infiniteroomlabs/yawta/`.

## Verdict

The phase is not over-built. The parser is split along real seams (text scan, typed readers, schema walk), the three resources files hold nothing unused, the build change is one dependency that is needed, and the tests are already table-driven. There is no finding that removes a file or a class. What is worth doing before Phases 5 to 9 copy it: seven small changes (1 to 7) that remove a second way of doing the same thing. Together they touch about 120 lines and delete about 60. Everything else is optional or rejected.

Asked about specifically, and the answer:

- **Scan, parser, validator duplicating each other:** no rule is checked twice. `JsonShapeScan` checks only depth and duplicate keys, which the kotlinx.serialization tree cannot show; the readers check everything else. The scan lexes strings a second time, by necessity (finding 18). The only real duplication is inside the readers: three copies of "unquoted primitive" and four of "typed string" (finding 5), and two number readers for `schemaVersion` versus every other number (finding 19, which changes behaviour and went to the code-review lane).
- **Hand-written code the pinned libraries provide:** one case, the UTF-8 decoder (finding 1). The bounded read in `PlanStore` is not one (finding 22).
- **Abstractions with one user:** none that should go now. Four public members of the model have only tests as users (finding 14).
- **Dead code, unused resources:** none found. Every string, plural, drawable, color, and font added is referenced.
- **Build-file additions:** `kotlinx-serialization-json` is used; the rest of the build diff is the 120-column reformat. Nothing to remove.

## What QA can try cheaply

Findings 1, 2, 4, 5, 6, and 7 are each a few lines, covered by existing tests, and need only `mise run check -- fmt`, `lint`, and `test` to confirm. Finding 3 is small as well but touches the view model and two test files. Finding 19 is one planted test input, to settle whether it is a bug. Findings 8 to 13 are larger or judgement calls and are not worth QA's time unless the lead picks them.

## APPLY-RECOMMENDED

### 1. Use the standard library's strict UTF-8 decoder -- APPLY-RECOMMENDED

- Where: `main/domain/plan/PlanParser.kt:53-67`, imports at lines 5 to 7.
- Change: replace the `Charsets.UTF_8.newDecoder().onMalformedInput(REPORT).onUnmappableCharacter(REPORT).decode(ByteBuffer.wrap(bytes)).toString()` chain with `bytes.decodeToString(throwOnInvalidSequence = true)`, keep the `catch (ignored: CharacterCodingException)`, and drop the `ByteBuffer` and `CodingErrorAction` imports.
- Why it preserves behaviour: on the JVM that standard library function is the same decoder with the same two `REPORT` actions, and it throws the same exception type. It does not strip a byte order mark, so the `removePrefix` step stays as it is.
- Size: 7 lines become 1, 2 imports go. Risk: low. The three inputs of `raging_bytes_that_are_not_utf8_are_refused` (`test/domain/plan/PlanHostileInputTest.kt:119-130`), the byte order mark tests, and the size-limit test cover it.

### 2. Drop the `?.let` wrapper around optional scalar members -- APPLY-RECOMMENDED

- Where (16 sites): `main/domain/plan/PlanReader.kt:63, 64, 66-69, 71, 209`; `main/domain/plan/BlockReader.kt:58, 59, 82, 83, 85-86, 143, 144, 145, 146`; `main/domain/plan/NoteReader.kt:79, 93`.
- Change: `obj["tagline"]?.let { values.string(it, root.child("tagline"), 1, TEXT) }` becomes `values.string(obj["tagline"], root.child("tagline"), 1, TEXT)`, and the same for `boolean`, `time`, `integer`, `integerIn`, and `number`.
- Why it preserves behaviour: every scalar reader already takes a nullable element and returns null without a report when it is null. `JsonValues` says so in its own comment (`main/domain/plan/JsonValues.kt:11-14`) and `ErrorSink.typed` implements it (lines 138-147); the required members right beside these lines rely on exactly that. A JSON `null` is a `JsonNull` element, not a Kotlin null, so it is a `type` error in both forms. `carry` keeps its `?: true`.
- Keep the wrapper at `PlanReader.kt:65, 75, 177` and `BlockReader.kt:87, 88`: those readers (`setsOption`, `notes`, `session`, `timers`, `track`) take a non-null element.
- Size: 16 one-line edits, three of them unwrap a two-line expression. Risk: low; `happy_a_plan_with_only_the_required_properties_is_valid` and the whole validation table cover absent and present members.
- Weight: this is the reader idiom. Today there are two spellings for "read a member that may be absent" on adjacent lines.

### 3. One place that builds `PlanUiState.Ready` -- APPLY-RECOMMENDED

- Where: `main/ui/plan/PlanViewModel.kt:97-111` (`refreshToday`) and `120-131` (`ready`); `test/ui/plan/PlanScreenTest.kt:65-77`; `test/ui/YawtaAppTest.kt:38-47`.
- What is duplicated: the rule "`week` is `Schedule.week(plan, today)` and `todayLine` is `Schedule.todayLine(plan, today)`" is written four times: twice in the view model and once in each of two test files, which rebuild the state by hand and so can drift from the view model.
- Change: add a factory beside the state, for example `fun PlanUiState.Companion.ready(plan, isSample, today, selected = today, showRecoveredMessage = false): PlanUiState.Ready` (or a companion function on `Ready`), and call it from the view model's `ready`, from `refreshToday` (`ready(state.plan, state.isSample, today, showRecoveredMessage = state.showRecoveredMessage)`), and from both tests.
- Why it preserves behaviour: the same seven values reach the same constructor. `refreshToday` today copies `today`, `week`, `selected`, and `todayLine` and keeps the other three, which is what the factory call produces.
- Size: about 12 lines added, about 30 removed. Risk: low; `PlanViewModelTest` checks each field after start, after a new week, and after a zone change.
- Weight: every later phase adds a field to `Ready` (the sample banner in Phase 5, progress in Phase 6). Each one would otherwise be added in four places. Finding 10 is the stronger form of this.

### 4. Share three test fixtures that are copied between files -- APPLY-RECOMMENDED

- `PlanFixtures.planOf(PlanParser.parse(PlanFixtures.sampleBytes))` is written five times: `test/ui/plan/PlanScreenTest.kt:63`, `test/ui/notes/NotesScreenTest.kt:41`, `test/ui/YawtaAppTest.kt:35`, `test/domain/schedule/ScheduleTest.kt:24`, `test/domain/plan/PlanParserTest.kt:22`. Add `val samplePlan: Plan by lazy { planOf(PlanParser.parse(sampleBytes)) }` to `test/domain/plan/PlanFixtures.kt` (a `Plan` is immutable, so sharing one instance is safe).
- The UTF-8 byte order mark is written twice: `test/domain/plan/PlanParserTest.kt:330-333` and `test/data/PlanStoreTest.kt:99`. Move it to `PlanFixtures` as `BOM`.
- `PlanValidationTest` rewrites `errorsOf(parse(x)).map { it.path to it.rule }` six times (`test/domain/plan/PlanValidationTest.kt:53, 305, 320-322, 346-347, 355, 368`) although `PlanFixtures.found(x)` is that expression and the other two parser test files use it. Line 305 maps to the rule only and lines 320-324 also read the message, so those two keep `errorsOf`; the other four become `found(...)`.
- Why it preserves behaviour: test code only, the same values compared. At line 346 the failure message would print pairs instead of whole errors; no assertion changes.
- Size: about 12 lines changed, about 8 removed. Risk: low.

### 5. One reader for "a string" and one for "an unquoted primitive" -- APPLY-RECOMMENDED

- `sink.typed(element, at, "a string") { stringOf(it) }` is written four times in `main/domain/plan/JsonValues.kt` (lines 74, 91, 101, 123). Make it a private `text(element, at)` and call it from `string`, `slug`, `time`, and `stringIn`.
- `(element as? JsonPrimitive)?.takeIf { it !is JsonNull && !it.isString }?.content` is written three times: `main/domain/plan/JsonValues.kt:113` (`boolean`), `main/domain/plan/JsonNumbers.kt:86-87` (`numberOf`), `main/domain/plan/PlanReader.kt:42-44` (`versionSupported`). Make it one internal function next to `stringOf`, for example `literalOf(element): String?`, and use it in all three. In `versionSupported` replace only that part and keep `toBigDecimalOrNull()` as it is, so nothing about which versions are accepted changes (see finding 19).
- Why it preserves behaviour: the extracted expressions are textually the same.
- Size: about 10 lines changed, 2 small functions added, 3 imports of `JsonNull` and `JsonPrimitive` may go from `PlanReader.kt`. Risk: low.
- Weight: "is this primitive quoted" is the one subtle point of the tree API (an unquoted `true`, a number, and an unknown bare word all arrive as the same class), so it should be decided in one place.

### 6. Put `withLead` where its only user is -- APPLY-RECOMMENDED

- Where: `main/ui/plan/PlanText.kt:36-47`; its three calls are all in `main/ui/notes/NotesScreen.kt:96, 129, 143`, which imports it from `ui.plan` (line 35).
- Change: move the function into `NotesScreen.kt` as `private`, and move its four Compose text imports with it. `PlanText.kt` then holds only the weekday and clock formatting the Plan screen uses.
- Why it preserves behaviour: a move. No test names it.
- Size: 12 lines moved. Risk: none beyond a missed import, which the compiler reports.
- Weight: it stops `ui.notes` depending on `ui.plan` for a notes-only function, before Phases 5 to 9 add screens that would copy the cross-import. The other shared helpers (`cardFrame`, `CardShape`, `currentLocale` in `main/ui/plan/PlanScreen.kt:278-296`) have no user outside `ui.plan` yet; move them to a shared file when the first one appears, not now.

### 7. Make the destination switch exhaustive -- APPLY-RECOMMENDED

- Where: `main/ui/YawtaApp.kt:78-84`.
- Change: from a subject-less `when` whose `else` branch means "Settings" to

```kotlin
if (state !is PlanUiState.Ready) {
    Loading()
} else {
    when (destination) {
        Destination.PLAN -> PlanScreen(state, onSelectDay)
        Destination.NOTES -> NotesScreen(state.plan)
        Destination.LOG -> Placeholder(R.string.log_placeholder)
        Destination.SETTINGS -> Placeholder(R.string.settings_placeholder)
    }
}
```

- Why it preserves behaviour: the same four branches for the same four values; `Loading` still wins while the state is not ready.
- Size: 7 lines become 10. Risk: low; `YawtaAppTest` visits every destination and the loading state.
- Weight: Phases 5, 7, and 9 replace the placeholders one at a time. With `else`, a destination added or renamed silently shows the Settings placeholder; with the subject form the compiler refuses.

## OPTIONAL

### 8. A `Heading` composable for the seven heading texts -- OPTIONAL

- Where: `main/ui/plan/PlanScreen.kt:81-86, 123-128, 155-160, 190-195, 211-216`; `main/ui/notes/NotesScreen.kt:71-76, 87-92`. Each is `Text(text, style = ..., color = ..., modifier = Modifier.semantics { heading() })` over six lines.
- Change: `@Composable fun Heading(text: String, style: TextStyle, color: Color, modifier: Modifier = Modifier)` in `ui/theme`, which applies `semantics { heading() }`.
- Behaviour-preserving if the modifier order is kept (`NotesScreen.kt:91` has `padding` before `semantics`). Size: 1 function added, 7 sites shrink from 6 lines to 1. Risk: low.
- Why optional and not recommended: it is a new shared component on the strength of one phase. It earns its place if spec F-18 wants every title announced as a heading in the phases to come, because then forgetting the modifier is the likely defect; the lead should decide with that in mind.

### 9. Pass the leaf composables what they show, not the whole state -- OPTIONAL

- Where: `TodayCard(state)` (`main/ui/plan/PlanScreen.kt:92`), `DayTitle(state)` (line 137), `WeekStrip(state, onSelectDay)` (`main/ui/plan/WeekStrip.kt:40-43`), `BlockCard(plan, block)` (`PlanScreen.kt:201-204`, which uses `plan` only for `setsOption`).
- Change: `TodayCard(today, dayType, todayLine)`, `DayTitle(day, isToday)`, `WeekStrip(week, today, selected, onSelectDay)`, `BlockCard(block, setsOption)`.
- Behaviour-preserving: the same values are read. The gain is clarity (each signature says what the composable depends on) and that a composable whose inputs did not change can be skipped; today selecting a day makes a new `Ready`, so the today card recomposes although nothing on it changed.
- Size: 4 signatures and 4 call sites, about 20 lines. Risk: low.
- Why optional: no user-visible effect now. It matters from Phase 6, when every tap on a set changes the state and every composable that takes the whole state recomposes; changing the pattern then costs more because more composables will have copied it.

### 10. Derive `week` and `todayLine` instead of storing them -- OPTIONAL

- Where: `main/ui/plan/PlanViewModel.kt:43-57`.
- Change: `Ready(plan, isSample, today, selected, showRecoveredMessage)` with `val week by lazy { Schedule.week(plan, today) }` and `val todayLine by lazy { Schedule.todayLine(plan, today) }` in the body. `refreshToday` becomes `state.copy(today = today, selected = today)`, the private `ready` function goes, and a state whose week does not match its `today` can no longer be built.
- Behaviour-preserving for the screens; equality of two states is unchanged in effect, since both properties are functions of `plan` and `today`.
- Size: about 25 lines removed across the view model and two tests. Risk: low to medium: it changes the constructor of a public class, which the work order counts as a signature change, so it is the lead's call. If taken, it replaces finding 3.

### 11. Readers that take the object and the member name -- OPTIONAL

- Where: every member read in `PlanReader.kt`, `BlockReader.kt`, and `NoteReader.kt` names the member twice, `values.string(obj["name"], at.child("name"), 1, SHORT_TEXT)`: about 45 sites.
- Change: overloads such as `values.string(obj, at, "name", 1, SHORT_TEXT)` that do the lookup and build the pointer.
- Behaviour-preserving. Size: about 8 overloads added, about 45 one-line edits. Risk: low; the validation table checks a pointer for nearly every member, which is also why the present form is safe.
- Why optional: mechanical and wide, and this parser is the only hand-written tree walk the roadmap has (Phase 6 stores go through the serialization plugin), so the pattern is not copied much.

### 12. `firstBadCharacter` without the manual loop -- OPTIONAL

- Where: `main/domain/plan/JsonValues.kt:160-171`.
- Change: `text.indices.firstOrNull { i -> val c = text[i]; c.isISOControl() || (c.isHighSurrogate() && text.getOrNull(i + 1)?.isLowSurrogate() != true) || (c.isLowSurrogate() && text.getOrNull(i - 1)?.isHighSurrogate() != true) }`.
- Same result by reasoning: a low surrogate preceded by a high one is always that high one's pair, because a high surrogate can never be the second half of a pair. Size: 11 lines become about 6. Risk: medium for what it buys: this is a hostile-input check, the gain is cosmetic, and I did not run it. Take it only with the eight cases of `raging_control_characters_and_lone_surrogates_in_text_are_refused` green, or leave it.

### 13. Rule ids: constants for some, string literals for the rest -- OPTIONAL, decide in Phase 5

- Where: `PlanRules` (`main/domain/plan/PlanError.kt:41-77`) holds constants for the parser's own six ids; V-01 to V-09 and the sixteen JSON Schema keywords are literals at their report sites (`"V-04"` four times in `PlanReader.kt:78, 132, 139` and `"V-04"`, `"V-08"` in tests; `"required"` in `JsonValues.kt:32` and again in `NoteReader.kt:50`).
- Phase 5 maps rule ids to user-facing text (the `PlanError` comment and the spec section 5 callout both say so), so it will switch over these strings. Constants or an enum for all of them would make that switch checkable; doing it now, before the consumer exists, would be a guess at its shape.
- Recommendation: leave as is in this phase; have the Phase 5 implementer choose one form for all ids when writing the mapping. No behaviour change either way as long as the id strings stay the same.

### 14. Four model members that only tests use -- OPTIONAL

- `Plan.itemsOf` (`main/domain/plan/Plan.kt:43`; users: `PlanParserTest.kt:95-96`). It duplicates `PlanDay.items` (`main/domain/schedule/Schedule.kt:55`), which is the one production code uses.
- `Plan.itemCount` (`Plan.kt:46`; users: four test assertions).
- `Week.contains` (`Schedule.kt:30`; users: `ScheduleTest.kt:48-49`).
- `ClockTime.minuteOfDay` is used by `compareTo` and one test; it could be private.
- Removing them means rewriting the six assertions against the remaining API, which keeps them as strong. Size: about 8 lines removed, 6 test lines changed. Risk: low.
- Why optional: they are small, documented, and plausibly used by Phases 6 to 8. The one I would act on is `itemsOf` versus `PlanDay.items`: two ways to get a day's items, and the next phase will pick one at random. If nothing else, delete `itemsOf`.

### 15. Small things, each a line or two -- OPTIONAL

- `main/domain/plan/PlanParser.kt:88-90`: `BYTE_ORDER_MARK_CODE` plus `Char(...).toString()` can be one `private const val BYTE_ORDER_MARK` whose value is a string literal holding the Kotlin unicode escape for U+FEFF (backslash, `u`, `FEFF`); the package already writes a character this way at `JsonShapeScan.kt:141`.
- `main/domain/schedule/Schedule.kt:130-141`: `todayLine` is `day(plan, today).items.firstOrNull()?.let { TodayLine.NextUp(it) } ?: nextSession(plan, today)?.let { TodayLine.Upcoming(it) } ?: TodayLine.Nothing`; the present form computes two locals and then switches on them.
- `main/domain/schedule/Schedule.kt:93`: `TodayLine.Nothing` shares its name with `kotlin.Nothing`; `None` or `Empty` reads better. A rename of a public name, with three test references.
- `main/ui/notes/NotesScreen.kt:67, 82`: the private composables `Section` and `Block` share their names with the domain's `NoteSection` and `Block`; `NoteSectionView` and `NoteBlockView` (or similar) would not need a second look.
- `main/domain/plan/PlanError.kt:108`: `isFull` has one user, the line below it.
- `main/domain/plan/BlockReader.kt:78-90, 139-148`: `item` and `trackField` build the object with stand-in values (`id.orEmpty()`, `kind ?: ItemKind.CHECK`) and then discard it with `takeIf`, while `block`, `dayType`, `timers`, and `setsOption` use `if (a != null && b != null) X(...) else null`. The second form never holds an object with made-up fields; converting the two costs about four locals each.

### 16. `CLAUDE.md` tells the LikeC4 workspace change three times -- OPTIONAL

- Where: `CLAUDE.md:28` (Working conventions), `CLAUDE.md:44` (Architecture), `CLAUDE.md:111` (Gotchas). The full account (root workspace, ignored directories, the error text, the fix) is also in the spec section 10 callout, the changelog, `docs/architecture/README.md:3`, and the comments at `scripts/check.sh:360-363` and `scripts/arch-gen.sh:19-20`.
- Change: the Gotcha is now history, not a trap. Cut it to what still bites: "The `likec4` MCP server reads from the repository root, so a second copy of the model (a clone under `build/`, a worktree) still shows up there as a second project; the gate and the `arch:*` tasks pass `docs/architecture` and are not affected (spec section 10, 2026-12-14)." Drop the last sentence of line 28; line 44 already states the rule.
- Size: about 60 words removed. Risk: none. The spec callouts repeat one another in a few places too (the five-second plan read is in sections 6 and 11, the Compose `v2` waiting rule in section 11 and `TESTING.md`), but each sits where a reader of that section needs it; leave those.

## DO-NOT-APPLY

### 17. Folding the rule chain and the graphics mode into one helper or a global setting -- DO-NOT-APPLY

`RuleChain.outerRule(ComponentActivityRegistration()).around(compose)` with `@GraphicsMode(NATIVE)` opens four test classes. A helper saves one line per class. Setting native graphics for every Robolectric test would change how `YawtaAppTest` and `MainActivityTest` run, and a clipping test that forgets the annotation already fails loudly (legacy graphics make every text "overflow"), so the repetition is doing no harm.

### 18. Merging or removing `JsonShapeScan` -- DO-NOT-APPLY

It lexes strings a second time and builds pointers a second way (`main/domain/plan/JsonShapeScan.kt:82-129`), and it is the only thing between hostile nesting and a recursive parser, and the only place a duplicate key is visible at all (the tree is a map). `here()` treats the innermost frame differently from the outer ones (lines 117-129); unifying the two branches would change the pointer reported for malformed text. Both are defences or observable output. Leave it.

### 19. Reading `schemaVersion` with `JsonNumbers.numberOf` -- DO-NOT-APPLY as a simplification; sent to the code-review lane

`PlanReader.versionSupported` (`main/domain/plan/PlanReader.kt:39-56`) is a second number reader: it calls `toBigDecimalOrNull()` on any unquoted primitive, without the RFC 8259 pattern that guards every other number (`JsonNumbers.kt:73`), and nothing type-checks `schemaVersion` afterwards. Using `numberOf` would remove the duplicate, but it changes what is accepted: if the tree parser passes unquoted non-JSON literals through (the hostile tests at `PlanHostileInputTest.kt:172-174` suggest it does), then `+1`, `01`, or `1.` is version 1 today. That is a correctness question, not a refactor. QA can settle it with one input, `{"schemaVersion": +1, ...}` on the sample plan's text; if it validates, the fix and this simplification are the same change.

### 20. Flattening the nested `if` in `PlanReader.plan` -- DO-NOT-APPLY

`main/domain/plan/PlanReader.kt:80-88` returns null from two `else` branches. One condition with five `!= null` terms trips detekt's `ComplexCondition` (default threshold 4; `config/detekt/detekt.yml` does not change it), and early returns trip `ReturnCount`. The nesting is the cheapest form that keeps the smart casts.

### 21. `java.time.DayOfWeek` and `LocalTime` instead of `Weekday` and `ClockTime` -- DO-NOT-APPLY

They look like duplicates of the platform types, and `Schedule.kt:126, 145` converts between them. The spec section 9 callout records it as a decision: `domain.plan` uses only Kotlin and kotlinx.serialization, and `domain.schedule` turns its values into `java.time` ones.

### 22. `InputStream.readNBytes` or a `length()` check instead of `PlanStore.readAtMost` -- DO-NOT-APPLY

`main/data/PlanStore.kt:91-104`. `readNBytes` needs API 33 and `minSdk` is 26 (`app/build.gradle.kts:79`); the comment says so. Checking `File.length()` first would skip the parser's V-08 path and trust a number a directory or a special file can report wrongly. The bounded read is a hostile-input defence with its own tests.

### 23. `ui-test-manifest` or a debug manifest entry instead of `ComponentActivityRegistration` -- DO-NOT-APPLY

Either would add an activity to the debug APK, which the manifest check exists to refuse; the 21-line rule is the smaller cost (`test/ui/ComponentActivityRegistration.kt`).

### 24. Removing the explicit `color = colors.ink` on texts -- DO-NOT-APPLY

Inside the app's `Scaffold` the content color is already the ink token, so about fourteen `color` arguments look redundant. The screen tests show `PlanScreen` and `NotesScreen` without a scaffold, where the default content color is black, so removing them changes what is drawn there and in any future preview.

### 25. `Color(0xFF...)` literals instead of `token("#rrggbb")` -- DO-NOT-APPLY

`main/ui/theme/YawtaColors.kt:35-66`. The helper is three lines, Lint asked for `toColorInt`, and the tokens stay searchable in the exact form spec section 8 writes them. One thing that is not a simplification but the lead may want: the two `window_background` values in `res/values/colors.xml` and `res/values-night/colors.xml` repeat the `bg` tokens by hand, and no test ties them together.

### 26. The plural with two identical forms and the `0..60 step 15` range -- DO-NOT-APPLY

`day_progress` (`app/src/main/res/values/strings.xml`) has the same text for `one` and `other` because Lint's `PluralsCandidate` requires a plural there; `SchemaLimits.LEAD_MINUTES` (`main/domain/plan/SchemaLimits.kt:58-64`) is a range, not `listOf(0, 15, 30, 45, 60)`, because detekt's `MagicNumber` refuses the list. Both are the tools' shape, not the author's.

### 27. Robolectric's own font scale setting instead of the `FontScale` wrapper -- DO-NOT-APPLY

`test/ui/ComposeTesting.kt:13-21` scales text linearly through the density. A system-level font scale of 2.0 is non-linear on current Android (large text is scaled less), so the wrapper is the stricter test, and swapping it would weaken the clipping check.

## Left alone, and why

- `PlanReader.dayTypes` and `BlockReader.blocks` share the shape "an object whose keys are slugs" (`PlanReader.kt:159-163`, `BlockReader.kt:39-43`): two uses, four lines each, not worth a helper that takes a lambda.
- `NoteReader.listEntries` and `definitions` are parallel but read different members; merging them would need a parameter for every difference.
- `PlanFixtures` has three `found` and two `parse` overloads (tree, text, bytes); each is one line and all are used.
- `Schedule.today(clock)` is a one-line wrapper over `LocalDate.now(clock)`; it keeps the choice of "what is today" in the domain, which Phase 6 (the date change at midnight, F-16) will need.
- `ActivePlan.isSample` and `PlanUiState.Ready.isSample` are read by no screen yet; the sample banner of Phase 5 is their user and the tests already pin them.
- `scripts/dependency-metadata.sh --with-device` gained a connected-device branch that the implementer reports as not exercised. It is a carried Phase 3 item, guarded by `ANDROID_SERIAL`, and says so when it does not run; not a simplification target.
- The build file diff apart from the one dependency is the 120-column reformat; `.editorconfig` explains it in a comment.
- Comments: the ones I read carry a reason, a spec reference, or evidence (the API level for `readNBytes`, why `startApp` is not used, why `hasVisualOverflow` cannot be trusted). None restates its code closely enough to cut.
