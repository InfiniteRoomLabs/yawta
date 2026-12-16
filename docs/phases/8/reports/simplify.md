# Phase 8 (timers): simplification lane report

Branch `phase-8/timers` at `4f28609`, diff `git diff main...phase-8/timers` (78 files, +5604 -180). Work order: `docs/phases/_templates/simplify.md`. Read-only: git, grep, and reading. Nothing was built or run, so every "stays green" below comes from reading the code and is for QA to confirm.

Read: all new and changed main code, the manifest check, every new and changed JVM and device test, the fixtures, the docs and spec callouts of the phase, and the Phase 6 and 7 stores, view model, fixture, and `DateChangeObserver` beside them. Paths below are relative to `app/src/<set>/kotlin/com/infiniteroomlabs/yawta/` unless they start with `app/` or `docs/`.

## Summary

32 findings: 14 APPLY-RECOMMENDED, 9 OPTIONAL, 9 DO-NOT-APPLY. One further note is a possible bug for the code-review lane and QA (last section). The design is sound and there is little to cut; most of the gain is in tests, in one interface nobody uses, and in a read path that now exists three times.

Answers to the brief:

- **Timer state in several places:** each copy is needed. `TimerEngine.state` is the truth in the process; the store exists for process death; the end alarm exists for a dead process or a sleeping device; the notification's end is drawn by the system; the bar holds only the time it last read. The view model holds no timer state, only the sound setting. The start announcement does travel through one step more than it needs (finding 17).
- **The timer store against the other two:** construction and corruption go through the one `stateDataStore` / `StoreFiles` path. The read-retry block is now copied a third time (finding 4) and the undispatched write exists six times (finding 15).
- **Plain integers:** the reason is sound. `JsonNumbers.saturated` returns 1e7 for a long exponent, and 1e7 ms is an uptime of 2.8 hours, so a planted end could pass the start rules. It is written down in four places, but not where the next store's author looks: `storeDecimalOf` still says such a number is "far outside every range" (finding 5).
- **Receiver, controller, scheduler:** no overlap. `TimerReceiver` maps two actions to two calls, `SystemEndAlarm` only sets and cancels, and the controller decides.
- **Three channels:** needed. An app cannot change a channel's sound after creation, and a deleted channel recreated with the same id comes back with its old settings (finding 25).
- **Duration and time formatting:** written once each: `TimerDisplay.clock` for the bar, `durationText` over `TimerDisplay.parts` for the Start buttons, and the system's chronometer for the notification.
- **Code only for Phase 9:** none of substance. The nearest is `REQUIRED_PERMISSIONS`, a second name for the same set (finding 6).

## APPLY-RECOMMENDED

### 1. Remove the `Timers` interface

`alerts/TimerController.kt:19-35`, `:92`, and the `override`s at `:95`, `:111`, `:121`, `:123`.

Nothing uses the type: `MainActivity` and the tests take `TimerController` from the container, and there is no fake. It is an abstraction with one implementation and no test double. Delete it, drop the `override`s, and move its four KDoc lines onto the members (detekt requires KDoc on public members). About 14 lines. Risk: none; the compiler finds any user.

### 2. `onStartTimer` passes an `Item` nobody reads

`ui/plan/PlanScreen.kt:70`, `ui/plan/ItemControls.kt:146`, `:212-222`, `ui/MainActivity.kt:98`.

The only handler is `{ _, timer -> ... }` and no test uses the parameter. Make it `(ItemTimer) -> Unit`, and let `TimerStarts` take `item.timers` and that callback. Clarity; 2 lines. Risk: none.

### 3. `PlanViewModel.tapSet` can use the `written` helper its siblings use

`ui/plan/PlanViewModel.kt:274-286`. The `stored` flag, the `try`, and the `takeIf` restate what `written` (`:362`) does:

```kotlin
viewModelScope.launch {
    written {
        var rest: RestRequest? = null
        progress.updateItem(ready.plan.id, date, item) { count ->
            Tracking.tapSet(ready.plan, item, count, circle, sets).also { rest = it.rest }.count
        }
        // Reached only when the write was stored (spec F-07).
        rest?.let { onRest(it.seconds) }
    }
}
```

A failed write throws before `onRest`, so a tap that was not stored still starts no rest. About 6 lines. Risk: low. The one difference is that an `IOException` thrown by `onRest` itself would be swallowed, and `TimerController.startRest` throws none. `sad_a_tap_whose_write_fails_starts_no_rest` and `corner_the_rest_starts_only_after_the_tap_s_write_is_stored` guard it.

### 4. One read path for the three stores

`data/TimerStore.kt:73-83`, `data/SettingsStore.kt:72-80`, `data/ProgressStore.kt:210-218` hold the same `retryWhen` block, which differs only in the default value. Add to `StoreFiles.kt`, beside `stateDataStore`:

```kotlin
/** The store's values; a file that cannot be read (an I/O error) shows as [unreadable] and is read again a second later. */
internal fun <T> DataStore<T>.valuesOr(unreadable: T): Flow<T> =
    data.retryWhen { failure, _ ->
        (failure is IOException).also { retry ->
            if (retry) {
                emit(unreadable)
                delay(StoreFiles.READ_RETRY_MS)
            }
        }
    }
```

Then `store.valuesOr(StoredProgress())`, `store.valuesOr(Settings())`, and `store.valuesOr(StoredTimer()).map { it.timer }`. Keep the progress store's longer comment on the helper. About 15 lines net, and Phase 9 does not copy the block a fourth time. Risk: low; each store already has a test of a read error that goes away.

### 5. Put the number-rule warning where the next store's author reads it, and refresh `StoreFiles`' KDoc

- `data/StoreFiles.kt:266-270` (`storeDecimalOf`): "such a number reads as far outside every range" is now false for one user. Say "reads as 1e7, far outside every range of the plan format and of counts and tracked values; a store whose valid values reach 1e7 must not use it (see `TimerSerializer`)".
- `data/TimerStore.kt:121-125`: then cut this to one sentence that links to `storeDecimalOf`. The history stays in spec section 6 and `CLAUDE.md`.
- `data/StoreFiles.kt:30` ("What the progress store and the settings store share") and `:45` ("both store files") are stale: there are three stores.

Comments only. Risk: none.

### 6. The manifest check names one list twice

`app/build.gradle.kts`, `CheckManifestPermissions`: `REQUIRED_PERMISSIONS = ALLOWED_PERMISSIONS`. The rule is "exactly this list", so one set (`PERMISSIONS`) states it better than two names that can drift apart. Use it in `requestProblem` and for `missing`. With it:

- the failure header "goes beyond spec section 7" is wrong for a missing permission; say "does not match spec section 7";
- spec section 7, `docs/superpowers/specs/2026-12-04-yawta-design.md:264`, says Phase 9 adds `RECEIVE_BOOT_COMPLETED` "to both lists"; it is one list.

About 3 lines. Risk: low; the check must still fail on the same four plants.

### 7. `MIN_TARGET = 48.dp` now exists three times

`ui/timer/TimerBar.kt:200` (new), `ui/settings/SettingsScreen.kt:242`, `ui/plan/ItemControls.kt:275`. Phase 6's simplification report proposed one `internal` constant in `ui/theme` (its finding 12); this phase added a third copy. Move it there with its spec F-18 KDoc. Two definitions fewer. Risk: none.

### 8. One card for the sections of Settings

`ui/settings/SettingsScreen.kt:117-126` and `:159-168` repeat the same framed column and heading. Extract `private fun SettingsSection(@StringRes heading: Int, content: @Composable ColumnScope.() -> Unit)`. It pays now with two users. About 8 lines. Also fix the KDoc at `:225`: `LabelledValue` is no longer only "of the plan section", and its value is no longer always plan content. Risk: low; `SettingsScreenTest` and `SettingsTimersTest` cover both sections at font scale 2.0.

### 9. Dead code

- `ui/YawtaApp.kt:39`: the import of `ImportActions` is unused since the shell takes `ImportUi`. Nothing in the gate flags it.
- test `alerts/TimerFakes.kt:59-63`: `FakeEndAlarm.schedules` is counted and never read.
- `ui/MainActivity.kt:46`: the factory spells out `(application as YawtaApplication).container` although the `container` getter at `:49` now exists.

About 5 lines. Risk: none.

### 10. Two comments cite the wrong spec fact

- test `alerts/TimerReceiverTest.kt:203`: "the clock itself is changed on the managed device (spec section 17, X-4)". X-4 is `canScheduleExactAlarms()`; the clock observation is in the section 7 callout.
- androidTest `e2e/TimerSetup.kt:27`: "spec section 17, X-8 row" for "revoking kills the process". X-8 is the countdown notification; the observation is in the section 7 callout.

Risk: none.

### 11. Two private copies of the test helper `iso`

test `alerts/SystemTimerNoticesTest.kt:162` and `:165-166`, test `alerts/TimerReceiverTest.kt:254` and `:262-263`. `ui/ComposeTesting.kt:62` already has it as `internal` in the same source set, independent of the production `isolate`, and `TimerBarTest` imports it. Import it in both; keep `POP_DIRECTIONAL_ISOLATE` in `SystemTimerNoticesTest`, whose override test uses it. About 8 lines. The copy in `e2e/TrackingFiles.kt` stays: another source set. Risk: none.

### 12. One permission test is written twice

test `alerts/NotificationAccessTest.kt:93-104` (`corner_a_question_swiped_away_...`) makes the same calls and the same two assertions as `:40-50` (`sad_after_a_second_denial_...`). The system reports both cases the same way, so the class cannot tell them apart. Its name, "but settings still can", also reads as if Settings could ask, while it asserts `SETTINGS`. Keep one test, named for both cases, with a comment that says the system does not distinguish them. About 12 lines. Risk: none; no input or assertion is lost. The test count and the corner tag count drop by one.

### 13. A conditional assertion that may check nothing

test `alerts/SystemEndAlarmTest.kt:103` and `:109-112`: `if (open != null) { ... }` skips the check of the open intent when there is no launcher entry. `SystemTimerNoticesTest` asserts that the same intent is not null in the same environment, so use `checkNotNull(TimerIntents.open(context))` and drop the `if`. 2 lines, and the test gets stricter. Risk: none if it passes.

### 14. Device test helpers that repeat

- The share intent: `e2e/TimerSetup.kt:46-54` and `ui/PlanImportTest.kt:63-71` are the same but for the file. Make it `TestPlanFiles.share(file)`.
- Pressing Import once it answers: `e2e/TimerSetup.kt:59-61` and `ui/PlanImportTest.kt:147-151`. One `ComposeTestRule.confirmImport()` in `e2e`.
- Scrolling to a Start button and pressing it: `ui/TimerTest.kt:71-74` and `ui/NotificationsDeniedTest.kt:72-75` are identical. Move it to `TimerSetup`.

About 20 lines. Risk: low. Keep the class names: E2E-07 depends on the class order.

## OPTIONAL

### 15. One write path for the three stores

`scope.async(start = CoroutineStart.UNDISPATCHED) { ... }.await()` exists six times (`ProgressStore.kt:226`, `:240`, `:256`; `SettingsStore.kt:93`; `TimerStore.kt:86`, `:90`). `CLAUDE.md` says to keep it on every new write, and a helper in `StoreFiles.kt` would make that automatic: `internal suspend fun <T> CoroutineScope.queued(write: suspend () -> T): T = async(start = CoroutineStart.UNDISPATCHED) { write() }.await()`. About 8 lines.

Risk: low to medium, because it touches writes whose order Phase 7 had to repair; the three `Reordering` tests guard it. `SettingsStore.setSetsChoice` (`:87`) still uses a plain `async`. Moving it onto the helper would change its ordering, so that is the lead's decision, not part of this finding.

### 16. `begin` and the resume branch repeat the same four steps

`alerts/TimerEngine.kt:83-88` and `:96-101`: set `Running`, schedule, show or cancel the notification, count down. A private `run(timer)` serves both. The resume branch would then also call `notices.cancel()` when the app is in the foreground, which the controller's foreground collector does anyway. About 4 lines. Risk: low.

### 17. The start announcement is a flow with one collector

`TimerEngine.starts` (`:52`) -> `TimerController.started` (`:98`) -> a collector in `AppContainer.kt:119` -> `notificationAccess.timerStarted()`, which ignores the `Timer`. A plain `onStarted: () -> Unit` would replace a shared flow, its buffer policy, and a coroutine. About 6 lines.

Why not recommended: the controller's constructor has six parameters and detekt's default limit flags seven, so something else has to move (for example `restLabel`, with the activity passing the label). `happy_each_timer_the_user_starts_is_announced_and_a_resumed_one_is_not` must keep its meaning.

### 18. The boot count's sentinel

`data/TimerStore.kt:168`, `:174`, `:185-186`, `:199-200`. `BAD_BOOT_COUNT = -1` stands for "present and wrong". Without it:

```kotlin
val written = timer[BOOT_COUNT]
val bootCount = plainLong(written)?.takeIf { it in 0..Int.MAX_VALUE }?.toInt()
val bootCountFits = bootCount != null || written == null || written is JsonNull
```

About 4 lines. Risk: low; the hostile table has five boot count rows and `edge_a_null_timer_or_a_null_boot_count_is_none` covers null.

### 19. `NotificationAccess` checks the API level its caller already resolved

`alerts/NotificationAccess.kt:37`, `:84`, `:90-91`. `update`'s contract is that `granted` is always true on API 32 and below, and `MainActivity.kt:128-131` does that. With `granted` true, `shouldAskInContext` is already false and `stateOf` already returns `SETTINGS`, so the two `sdk` conditions decide nothing. Removing them and the parameter saves about 5 lines, but `edge_below_api_33_...` would then repeat the test above it. Keep it if the second guard is wanted. Risk: low.

### 20. The bar asks "has it ended" three ways

`ui/timer/TimerBar.kt:105-111`, `:123`. With `val at = if (ended) timer.endsAtMs else nowMs`, the rest follows: `remaining = timer.remainingMs(at)`, the finished wording when `remaining == 0L`, and `progress = { timer.elapsedFraction(at) }`. One condition instead of three, same output. Risk: low; `TimerBarTest` covers the finished state and the last second.

### 21. `ClockSetReceiver` says the filter is the protection, and then checks the action

`alerts/ClockSetReceiver.kt:25-31`. `DateChangeObserver`, with the same comment, has no such check. Either drop the `if` to match it or reword the comment ("the filter and this check"). The comment is the safer fix; whether Lint wants the check was not verified. Risk: none for the comment.

### 22. Small items in main code

- `AppContainer.kt:41`: `context.applicationContext ?: context`. The only caller passes the application, and the KDoc says so. Keep the constructor's `context` as a property and drop `appContext`.
- `ui/plan/PlanViewModel.kt:335-339`: `timerSound` is a state property between two methods and after `init`. Move it up beside `state` and `log`.
- `domain/timer/Timer.kt:64`: `MAX_SECONDS` restates `SchemaLimits.MAX_TIMER_SECONDS`. If only the plan limit were raised, a Start button of a longer timer would throw. The spec's package table gives `domain.timer` no dependency on `domain.plan`, so do not link the constants; add one assertion in `TimerTest` that they are equal.

Risk: none to low.

### 23. The "revoking kills the process" rule is told in full five times

`CLAUDE.md` Gotchas, `TESTING.md`, spec section 11, the KDoc of `TimerSetup`, and the KDoc of `NotificationsDeniedTest`. Keep the full text in `TESTING.md` and the spec; let the other three say one sentence and point there. Risk: none.

## DO-NOT-APPLY

24. **Merge `TimerEngine` into `TimerController`.** The engine's constructor repeats five parameters, but together they have about 20 functions, past detekt's limit of 11 per class. The split also has a meaning: the engine's steps run under the lock, and the controller's operations take it.
25. **Two channels instead of three.** Changing the sound of an existing channel does nothing, and deleting and recreating one restores its old settings. It would break the Settings switch.
26. **Read the timer's numbers with `StoreFiles.wholeNumber`, or raise `HUGE` in `JsonNumbers`.** The first reopens a hole a test covers. The second changes the plan parser and what planted files of the other stores read as.
27. **End the timer only by the alarm, or only by the wait in the process.** The wait dies with the process, and the alarm can be inexact. `finish` runs once because both go through the lock and the state check.
28. **Merge `ClockSetReceiver` with `DateChangeObserver`.** One lives as long as the process, the other only while the activity is started, and the countdown matters exactly when no activity is.
29. **Drop `coerceAtLeast(0)` in `AppForeground.kt:32`.** The system pairs the callbacks, but a test covers the guard and it costs nothing.
30. **Drop the checks in `TimerStore.timerOf` because `Timer`'s `init` repeats them.** The store must drop a bad timer without a reset; an exception from `init` would reach `decoding` and reset the file with the message.
31. **Drop the `setPriority` calls in `TimerNotices.kt:75` and `:89`.** With `minSdk` 26 the channel's importance should decide, but the field is still visible to notification listeners, and the effect on a phone was not checked.
32. **Share the main-looper wait loops** (`TimerReceiverTest.settle`, `PlanViewModelTimerTest.until`, `PlanViewModelFixture.await`). They look alike, but each reports and times out differently, and a shared one would need a parameter for each.

Also left alone: `StoredTimer` (it mirrors the other stores' value types), `TimerDevice` (it keeps the constructor within detekt's limit), the split between JVM fakes and device helpers, and the long KDoc that carries evidence from the device.

## What QA can try cheaply

Redirect each run to a file under `build/`; do not pipe it.

| Findings | How |
|---|---|
| 1, 2, 7, 9 | `mise run gradle -- :app:compileDebugUnitTestKotlin :app:compileDebugAndroidTestKotlin ktlintCheck detekt` |
| 3 | `:app:testDebugUnitTest --tests '*PlanViewModelTimerTest' --tests '*PlanViewModelTest'`; then move `onRest` outside `written` once and confirm that the failed-write test goes red |
| 4, 15, 18 | `--tests '*TimerStoreTest' --tests '*SettingsStoreTest' --tests '*ProgressStoreTest' --tests '*ProgressValuesStoreTest'`; for 15, start the helper dispatched once and confirm that the three order tests go red |
| 6 | `:app:checkManifestPermissions`, then plant `RECEIVE_BOOT_COMPLETED` and remove `VIBRATE`, one at a time; both must fail |
| 8, 20 | `--tests '*SettingsScreenTest' --tests '*SettingsTimersTest' --tests '*TimerBarTest' --tests '*TimerShellTest'` |
| 11, 12, 13, 16, 17, 19, 21 | `--tests 'com.infiniteroomlabs.yawta.alerts.*'` |
| 14 | only with the `e2e` step, so once, at the end |

## For the code-review lane and QA: a possible stale countdown

Not a simplification; found while comparing the copies of the timer's state. When the process is killed in the background, its ongoing countdown notification stays in the shade. If the user then opens the app from the launcher after the end, but before the end alarm was delivered (an inexact alarm makes that window wider), `load` takes the `Ended` branch and calls `forget` (`alerts/TimerEngine.kt:78-81`, `:159-164`). `forget` cancels the alarm that would have replaced the notification and clears the store, but never calls `notices.cancel()`. The state is `Idle`, so `foregroundChanged` does nothing either, and the countdown would stay after its timer is gone. `sad_a_timer_whose_end_passed_while_the_app_was_gone_is_cleared_without_a_word` does not see this, because its fake starts with nothing shown.

Cheap check: in that test, set `notices.shown = Shown.Running(ended)` before `resume()` and assert that it is null afterwards. From reading, it goes red today; one `device.notices.cancel()` in `forget` should fix it.
