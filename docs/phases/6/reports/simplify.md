# Phase 6 (tracking) -- simplification lane

Branch `phase-6/tracking` at `1557c1f`, `git diff main...phase-6/tracking`. Read-only: nothing was built, run, or edited; every claim below is from reading the code, and every proposal is a hypothesis until QA runs it. Paths under `app/src/main/kotlin/com/infiniteroomlabs/yawta/` are written as `main/...`, under `app/src/test/kotlin/com/infiniteroomlabs/yawta/` as `test/...`, under `app/src/androidTest/kotlin/com/infiniteroomlabs/yawta/` as `androidTest/...`.

## Verdict

The phase is not over-built. `domain.progress` is small and the view model calls it instead of restating the rules; the restore question moved into the import flow and removed a second copy of state; the build files add only what the goal needs. What is left to cut is: two stale comments, one real duplication between the two stores (the DataStore construction and corruption path, written twice), and repeated test scaffolding. Four findings are recommended, eight are optional, ten were considered and rejected.

## APPLY-RECOMMENDED

**1. Two comments still say the activity reads the clock on resume. It no longer does.**

- `main/ui/DateChangeObserver.kt:14-15`: "the activity also calls it on resume, for what happened while it was away". `MainActivity.onResume` was removed in this phase; the observer itself calls the callback in `onStart` (line 42).
- `main/ui/plan/PlanViewModel.kt:201-202`: "The activity calls this on resume and whenever the system reports a change".
- Change: both say "when the activity becomes visible (start)"; in the observer, "it also calls it when it starts, for what happened while the screen was away".
- Gain: the comments match the code and the spec callout. Risk: none (comments only).

**2. The two stores build their DataStore, and so their corruption path, twice.**

- `main/data/ProgressStore.kt:133-150` and `main/data/SettingsStore.kt:79-96` are the same call with another type: `DataStoreFactory.create(serializer, ReplaceFileCorruptionHandler { resets.raise(); <default> }, scope, { file })`. The default is already `serializer.defaultValue`.
- Change: one function for both. Not a member of the `StoreFiles` object: it has ten functions and detekt's `TooManyFunctions` flags eleven (`CLAUDE.md` Gotchas), so make it a top-level `internal` function, in `StoreFiles.kt` or beside the reset flag in `StoreResets.kt`:

```kotlin
internal fun <T> dataStore(file: File, scope: CoroutineScope, resets: StoreResets, serializer: Serializer<T>): DataStore<T> =
    DataStoreFactory.create(
        serializer = serializer,
        corruptionHandler = ReplaceFileCorruptionHandler {
            resets.raise()
            serializer.defaultValue
        },
        scope = scope,
        produceFile = { file },
    )
```

  Each `create` becomes `DataStoreProgressStore(dataStore(file, scope, resets, ProgressSerializer), scope)`.
- Two smaller repeats can go the same way in the same commit:
  - the read fallback, `store.data.catch { failure -> if (failure is IOException) emit(<default>) else throw failure }` (`ProgressStore.kt:109-110`, `SettingsStore.kt:61-62`);
  - the top-level member check, `if (x != null && x !is JsonObject) throw CorruptionException("... is not an object")` (`ProgressStore.kt:165-166`, `SettingsStore.kt:111-112`), as a top-level `objectMember(root, key): JsonObject?`.
- Saved: about 20 lines. Gain: "a corrupt store resets to defaults and raises the one message" is one piece of code, so a third store (or a change to the handler) cannot get it half right.
- Behaviour-preserving: same factory arguments, same handler body, same exception types and messages apart from the member name being a parameter. Risk: low. `ProgressStoreTest` and `SettingsStoreTest` cover every path (random bytes, ten unreadable shapes, `plans` and `setsChoice` as arrays).

**3. Tests look an item up by id with the same four-line expression in seven places.**

- `test/domain/progress/TrackingTest.kt:21-24` (helper), and inline again at `:73-75`, `:85-88` (broken across lines by the formatter), `:97-99`; `test/ui/plan/PlanViewModelTest.kt:142-145`; `test/domain/progress/DayProgressTest.kt` uses `items.single { it.id == "..." }` six times (`:41-43`, `:55`, `:89`, `:96-97`).
- Change: one helper beside the fixtures, `internal fun Plan.item(id: String): Item = blocks.values.flatMap { it.items }.single { it.id == id }` in `test/domain/plan/PlanFixtures.kt`. `TrackingTest.kt:71-90` becomes three lines (`noDefault.item("goblet-squat")`, `ninety.item("goblet-squat")`).
- Saved: about 20 lines; `TrackingTest.happy_the_rest_is_the_item_s_then_the_plan_s_then_sixty_seconds` becomes readable. Risk: none (test helper; same lookup).

**4. `PlanViewModel.stateOf` computes the week twice on every emission.**

- `main/ui/plan/PlanViewModel.kt:173` calls `Schedule.week(plan, shown.today)` only to check the selection; `Ready.of` (`:94`) computes the same week again.
- Change: build the state first, then check against its week:

```kotlin
val ready = PlanUiState.Ready.of(plan = plan, isSample = read.isSample, today = shown.today, counts = ..., storedSets = ...)
val selected = shown.selection?.takeIf { date -> ready.week.any { it.date == date } } ?: shown.today
return ready.copy(selected = selected, showRecoveredMessage = recovered)
```

- Saved: no lines; one week computation per state, and the rule "the selection must be in the shown week" reads against the week that is shown. Risk: low; the whole of `PlanViewModelTest` covers it (selection kept on import, reset on a new date, date outside the week).

## OPTIONAL

**5. Store test scaffolding is written three times.**

- `test/data/ProgressStoreTest.kt:40-68`, `test/data/SettingsStoreTest.kt:29-59`, `test/ui/plan/PlanViewModelTest.kt:64-91`: a list of scopes, `CoroutineScope(SupervisorJob() + Dispatchers.IO).also { scopes += it }`, `cancelAndJoin` on each in `@After`, `plant(text)`, `runBlocking { withTimeout(...) }`.
- Change: one JUnit rule in the `data` test package (`class StoreScopes : ExternalResource` with `fun scope()`, `fun end()`, `after() = end()`), used by all three. The `CLAUDE.md` gotcha "a test that stands in for process death ends the first store's scope with `cancelAndJoin` before it makes the second" then has one implementation.
- Saved: about 20 lines. Risk: low, but it is a new test file and the three copies are short; worth it only if Phase 7 adds a fourth store test.

**6. `ProgressSerializer` has three small repeats.**

- `main/data/ProgressStore.kt:168-172`: two `mapValues` passes over the same map; one does it: `.mapValues { (_, dates) -> StoreFiles.byDate(dates).mapValues { (_, day) -> record(day) }.filterValues { !it.isEmpty } }`.
- `:199-211`: `recordJson` writes the `ITEMS` entry twice in an `if`/`else`; `JsonObject(buildMap { put(ITEMS, items); if (record.values.isNotEmpty()) put(VALUES, record.values) })` keeps the member order (the tests compare the file text exactly, so a wrong order fails).
- `:196`: `JsonObject(emptyMap())` repeats the private default `DayRecord.NO_VALUES` (`:38`).
- Saved: about 10 lines. Risk: low; `ProgressStoreTest` asserts the exact bytes written.

**7. The two tracking device tests share a helper that each defines.**

- `androidTest/ui/ProcessDeathTest.kt:49-52` and `androidTest/ui/TrackingTest.kt:55-58` are the same `see(matcher)`; `ProcessDeathTest.kt:54-59` and `TrackingTest.kt:77-80` are the same "launch and wait for the plan's name". `TIMEOUT_MS = 60_000L` and its comment are in both.
- Change: extensions on the Compose rule in `androidTest/e2e/` beside `TrackingFiles` (`fun ComposeTestRule.seeInPlanList(matcher)`, `fun ComposeTestRule.startOnTrackingPlan()`).
- Saved: about 12 lines. Risk: low for the code, but only the `e2e` step proves it (about six minutes). A helper file without `@Test` prints nothing in `e2e_expected_tests`, so the new rule is not affected. `ColdStartTest.kt:56` and `NotesLoadTest.kt:69` hold two more copies of the launch intent from earlier phases; they could call `TrackingFiles.launch()`, left alone here because they are not this phase's code.

**8. `scripts/check.sh` holds the "find the test functions" awk program twice.**

- Lines 100-111 (`banned`) and 222-239 (`e2e_expected_tests`); the comment at 217-219 says they are "the same reading", which nothing enforces.
- Change: one shell variable with the shared awk rules (the comment skip, the `@Test` match, the name extraction), with each caller adding its own `print`.
- Saved: about 8 lines; the two checks cannot drift apart. Risk: medium for the size of the gain. A mistake weakens two gate rules without turning anything red, so it needs both plants again (a test named without a taxonomy prefix must fail `banned`; the `notClass` filter from the implementer report must fail `e2e`). Apply only if QA has time for both.

**9. `PlanScreenTest` has two parallel pairs of helpers.**

- `test/ui/plan/PlanScreenTest.kt:82-98` (`state`, `show`, Phase 4) and `:131-149` (`progressed`, `showState`, Phase 6); the default `wrap` lambda is written in both.
- Change: `state(today, selected, plan)` is `Ready.of(plan, isSample = true, today = today).copy(selected = selected)`; `show` can call `showState` with a `selected` state. About 6 lines. Risk: none (test-only).

**10. `clamp(count.toLong())` appears five times in the domain.**

- `main/domain/progress/Tracking.kt:79, 88, 107, 108, 128` and `main/data/ProgressStore.kt:67`. Only the serializer has a real `Long` (`ProgressStore.kt:193`).
- Change: an overload `fun clamp(raw: Int): Int = clamp(raw.toLong())`. Saves no lines; removes six conversions. Risk: none.

**11. `1..Tracking.MAX_COUNT` is the settings store's range in two places.**

- `main/data/SettingsStore.kt:68` (write) and `:117` (read). One private `val SETS_RANGE = 1..Tracking.MAX_COUNT` states that the store reads back exactly what it accepts. Risk: none.

**12. `MIN_TARGET = 48.dp` is a private constant in two files.**

- `main/ui/plan/ItemControls.kt:230` (new) and `main/ui/settings/SettingsScreen.kt:147` (Phase 5). One `internal` constant in `ui/theme`. One line; risk: none.

## DO-NOT-APPLY (considered and rejected)

**13. Folding `e2e_ran_a_test` into the new `e2e_every_test_ran` (`scripts/check.sh:206-215`, `:249-270`).** They look redundant and are not. With no result file at all, the new function's loop runs zero times and it prints "every instrumented test ... ran and passed": it is correct only because `e2e_ran_a_test &&` runs first (`:317`). The old rule also counts tests the awk reader cannot see (a test written in Java; the reader takes `*.kt` only). Keep both. For the code-review lane, not this one: the dependency on that order is not written down; one comment line at `:249`, or a `return 1` when `find` lists no file, would make the new function safe by itself.

**14. A simpler form of the new `e2e` rule (compare the `tests="N"` count with the number of `@Test` functions).** It checks less: it does not name the missing test, it does not see a failed or skipped one, and a count can match while the set of tests differs. The per-test `grep` is the simplest form that checks the same thing.

**15. Removing `RestRequest` and `TapResult.rest` (`main/domain/progress/Tracking.kt:14-31`), which no production code reads** (`PlanViewModel.kt:224` takes `.count` only). The goal block asks for exactly this: the reducer reports the request and nothing starts a timer. It is the one piece of room for a later phase in the domain, and it is asked for.

**16. One mechanism for the one-shot message** (`planRecovered` in `PlanViewModel.kt:136, 148, 187, 271` next to `StoreResets`). Raising `resets` from the plan read would remove a flow and the inner `combine`, but `planRecovered` is per view model and `StoreResets` is per process: with two activities (a share starts a second task) the message would show in another activity than today. That is observable behaviour.

**17. Removing a layer of clamping.** Counts are clamped in the serializer (`ProgressStore.kt:193`), in `withCount` (`:67`), in `DayProgress` (`Tracking.kt:128`), and again in `Tracking.isDone`, `tapSet`, `toggleCheck`. Each layer has its own Appendix B test and none trusts its caller; the cost is a `coerceIn`.

**18. Removing guards the caller seems to make unnecessary.** The kind checks in `PlanViewModel.tapSet` and `toggleCheck` (`:223, :231`) repeat `Tracking.tapSet`'s, but they stop a store transaction, not only a wrong result. The in-week check in `stateOf` (`:173`) repeats `selectDay`'s (`:196`), but `selectDay` reads `state.value`, which can lag `today`, so a stale selection can reach `stateOf`. The action check in `DateChangeObserver.onReceive` (`:35`) repeats the intent filter. All three are protections. Note for QA: `DateChangeObserverTest.sad_another_broadcast_reads_nothing` (`:76-84`) sends actions the filter already excludes, so it would pass without the `onReceive` check.

**19. One home for "next up".** `DayProgress.nextUp` (`Tracking.kt:143`) and `Schedule.todayLine` (`Schedule.kt:142`) both compute "the first item not done"; production reads `nextUp` only through `isComplete`. Removing either changes a public domain signature the goal names, to save one line; the lambda parameter also keeps `domain.schedule` from importing `domain.progress`.

**20. A generic base class for the two stores.** Beyond finding 2 the stores share nothing: their value types, serializers, and write operations differ. An abstract `JsonFileStore<T>` would be an abstraction with two 40-line users.

**21. The build-file additions.** `app/build.gradle.kts:131-137` (the `jniLibs` exclusion), `:153-159` (`execution`), `:237-239` (`androidTestUtil`), and the two version-catalog entries are each needed and each comment carries evidence (why the library is never loaded, why package data is not cleared, the advisory check and its date). Nothing to cut. The exclusion also changes what the APK holds, so removing it is not a simplification.

**22. `by lazy` on the two stores in `AppContainer.kt:61-68`.** The comment says it is so "a container nobody reads progress from never opens the file". DataStore opens its file on first read, not on creation (the `CLAUDE.md` gotcha says the second store fails on its "first read"), so the `lazy` may add nothing. INFERRED, not verified against the 1.3.0 sources, and it saves two words; left alone. Also left alone: one `iso` helper each in `main`, `test`, and `androidTest` (the source sets cannot share, and a test that used the app's own `isolate` for its expected text would prove nothing).

## What QA can try cheaply

All by `mise run gradle -- :app:testDebugUnitTest --tests '<pattern>'` after the edit, then `mise run check -- fmt` and `mise run check -- lint` (ktlint and detekt; for finding 2 the `lint` step is the real check, since the `StoreFiles` object is one function below detekt's limit and the helpers must stay outside it).

- Finding 2: `--tests '*ProgressStoreTest' --tests '*SettingsStoreTest' --tests '*PlanViewModelTest'`. To prove the shared path still resets: the random-bytes tests in all three must stay green, and with `resets.raise()` deleted from the shared function all three must go red.
- Finding 3: `--tests '*domain.progress*' --tests '*PlanViewModelTest'`.
- Finding 4: `--tests '*PlanViewModelTest'`.
- Findings 5, 6, 9, 10, 11, 12: the same unit test task; finding 6 is proven by `ProgressStoreTest`'s exact-text assertions (`:99-100`, `:129`, `:247-249`).
- Finding 1: nothing to run.
- Not cheap: finding 7 (needs the `e2e` step) and finding 8 (needs `banned` and `e2e`, each with a planted failure).
