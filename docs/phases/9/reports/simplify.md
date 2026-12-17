# Phase 9 (reminders): simplification lane report

Branch `phase-9/reminders` at `fbcb1a4`, diff `git diff main...phase-9/reminders` (58 files, +3953 -154). Work order: `docs/phases/_templates/simplify.md`. Read-only: git, grep, and reading. Nothing was built or run, so every "stays green" below comes from reading the code and is for QA to confirm. Line counts are estimates.

Read: all new and changed main code, the Phase 8 timer code beside it, the manifest and its check, the new and changed JVM and device tests, and the docs and spec callouts of the phase. Main paths are relative to `app/src/main/kotlin/com/infiniteroomlabs/yawta/`, test paths to `app/src/test/kotlin/com/infiniteroomlabs/yawta/`, unless they start with `app/` or `docs/`.

## Summary

28 findings: 11 APPLY-RECOMMENDED, 7 OPTIONAL, 10 DO-NOT-APPLY. Two further notes are possible bugs for the code-review lane and QA (last section). The scheduler's design (one idempotent step, every trigger calls it) is the right one and stays. The gain is in three places: protections copied from the timer, work done while reminders are off, and repeated test fixtures.

Answers to the brief:

- **Alarm, notices, receivers against the timer's:** two copies that can drift. The exact-or-inexact branch is written twice (finding 1), the may-post check four times, the isolating builder twice (finding 2). The channels differ in every property and the receivers in their actions, so those stay apart (findings 20, 21). The reminders use no foreground wiring, so nothing is duplicated there.
- **Two permission groups, two buttons:** the button is already one composable. Showing it once would change the screen (finding 22).
- **`ImportUi.reminders` and `SettingsScreen(reminders = null)`:** the null has a one-line fix (finding 7). A shell state object is plainer than `ImportUi.reminders` and costs five call sites (finding 12).
- **`Flow` and `current()`:** both are needed, in both stores (finding 23).
- **Three dialogs:** yes, the armed, touch-filtered dialog now exists three times; make it one (finding 6).
- **Repeated triggers:** the app start runs the step twice. Dropping one opens a race (finding 24); making the step cheap while reminders are off does not (finding 3).
- **Date and time formatting:** `clockText` is shared; only the two-line choice of the pattern is repeated (finding 25).

## APPLY-RECOMMENDED

### 1. One helper for the exact-or-inexact alarm

`alerts/ReminderAlarm.kt:36-52`, `alerts/EndAlarm.kt:36-52`. The `canScheduleExactAlarms()` branch, its API 31 check, and the comment are identical; only the alarm type and the pending intent differ. Move the branch into one internal function, for example in `alerts/WhileIdleAlarm.kt`:

```kotlin
/** Sets [operation] for [at] on [type]'s clock, while idle too: exact when the app may, else inexact. Asked before every call. */
internal fun AlarmManager.setWhileIdle(type: Int, at: Long, operation: PendingIntent, sdk: Int) {
    if (!exactAlarmsNeedPermission(sdk) || canScheduleExactAlarms()) {
        setExactAndAllowWhileIdle(type, at, operation)
    } else {
        setAndAllowWhileIdle(type, at, operation)
    }
}
```

Each `schedule` becomes `alarms?.setWhileIdle(AlarmManager.RTC_WAKEUP, atEpochMs, ReminderIntents.alarm(context), sdk)`. Keep both interfaces: their parameter names say which clock the number is on. About 10 lines net, and one place for the K-06 rule. Risk: low. `@ChecksSdkIntAtLeast` on a function with the level as a parameter needs `parameter = 0` or an inline check, or Lint reports `NewApi`. `SystemEndAlarmTest` and `SystemReminderAlarmTest` stay unchanged and cover all three branches for both.

### 2. One may-post check, and one builder with the plan-text protections

`alerts/ReminderNotices.kt:58-72` (twice in one class), `alerts/TimerNotices.kt:117-126`, `ui/MainActivity.kt:143-147`; builders at `ReminderNotices.kt:75-91` and `TimerNotices.kt:107-114`. In a new `alerts/Notices.kt`:

- `notificationsGranted(context)`: the API 33 check and `checkSelfPermission`. `permitted()` and `MainActivity.updateNotificationState` call it.
- `postWhenPermitted(context, id, notification, createChannels)`: checks, creates the channels, notifies. Both classes call it. The comment at `ReminderNotices.kt:67` says Lint wants the check next to `notify`, so keep the check inline in this one function; if Lint accepts a call to `notificationsGranted` there, use that.
- `planNotice(context, channel, icon, tap)`: small icon, `VISIBILITY_PRIVATE`, content intent, `setAllowSystemGeneratedContextualActions(false)`. The timer's `builder` and the reminder's main notification start from it.

Four copies of the check become two or one, and the next notification cannot forget a protection. About 15 lines net. Risk: low. Leave the reminder's `publicVersion()` (`:128-133`) as it is: it is a bare builder while the timer's is not, and the text is the app's own in both. `SystemTimerNoticesTest`, `SystemReminderNoticesTest`, and Lint guard it.

### 3. Return early while reminders are off, and do not read the plan

`alerts/ReminderScheduler.kt:100-117`. `on` is tested three times, and the plan file is read and parsed before anyone knows whether it is needed. Reminders are off by default, so most app starts parse the plan twice for nothing (the start trigger and the collector's first value), under the lock the screen's own read waits for (`data/PlanStore.kt`).

```kotlin
private suspend fun inStep(alarmWentOff: Boolean) {
    val reminders = settings.current().reminders
    if (!reminders.enabled || !notices.permitted()) {
        alarm.cancel()
        notices.cancel()
        return
    }
    val plan = plan()
    val now = clock()
    // due, next, and shown as today, without the three `if (on)`
}
```

The result is the same: no alarm, nothing shown. The one difference is a `cancel` of a notification that does not show, which does nothing. Clarity, and one or two plan parses fewer on each start and each broadcast while off. Risk: low. Guards: `sad_reminders_off_...`, `sad_without_the_permission_...`, `corner_an_alarm_and_a_reminder_a_dead_process_left_go_when_reminders_are_off`.

### 4. One guarded step in the scheduler instead of three wrappers

`alerts/ReminderScheduler.kt:57-98`. `mutex.withLock { guarded { ... } }` is written twice and the work travels as a lambda that only ever differs in one Boolean:

```kotlin
fun sync(done: () -> Unit = {}) = start(alarmWentOff = false, done)
fun onAlarm(done: () -> Unit = {}) = start(alarmWentOff = true, done)
suspend fun syncNow() = step(alarmWentOff = false)

private fun start(alarmWentOff: Boolean, done: () -> Unit) {
    scope.launch { try { step(alarmWentOff) } finally { done() } }
}

private suspend fun step(alarmWentOff: Boolean) = mutex.withLock { try { inStep(alarmWentOff) } catch ... }
```

Keep the three `catch` blocks and their comments. About 10 lines. Risk: low; same order, same exceptions, `done` still runs in any case.

### 5. `Reminders`: drop the unread `lead`, make `startOf` private, share the two searches

`domain/schedule/Reminders.kt`.

- `Reminder.lead` (`:25`, `:33`, `:133`) is read by no production code, only by `RemindersTest` (`assertEquals(30, friday.lead)`), whose next assertion on `at` already proves the lead. Remove the field and that line.
- `startOf` (`:146`) is called only by `on`. Make it private and point the KDoc link at `:24` to the rule in the object's KDoc.
- `next` and `latest` (`:91-119`) repeat the same three lines over two windows. One private `around(plan, chosenLead, clock): List<Reminder>` over days -8 to 8 serves both; each then filters and takes its minimum or maximum.

About 12 lines. Risk: low, with one intended difference: the wider window finds a reminder that the present one misses (note A below). Without accepting that, keep the two windows and apply only the first two points. The two-week walk in `RemindersTest` guards it.

### 6. One guarded question dialog instead of three

`ui/settings/ImportDialogs.kt:122-179`, `ui/settings/ReminderPromptDialog.kt:25-53`. The import confirmation, the restore question, and the reminder question each assemble the same protection by hand: `armedAfterAMoment(key)`, `IgnoreObscuredTouches()` inside the content, `enabled = armed` on the confirming button only. Forgetting one of the three pieces compiles.

```kotlin
internal class Answer(@param:StringRes val label: Int, val onClick: () -> Unit)

/** A question that answers yes only after [CONFIRM_ARM_MS] on screen and takes no covered touch. */
@Composable
internal fun GuardedQuestion(key: Any, @StringRes title: Int, yes: Answer, no: Answer, text: @Composable () -> Unit)
```

Five parameters, because six would trip detekt's `LongParameterList`. `onDismissRequest` is `no.onClick` in all three today. `armedAfterAMoment` and `IgnoreObscuredTouches` become private. The confirmation keeps its own `Column` with 6 dp spacing inside `text`. About 15 lines net; the real gain is that the protections cannot be left out. Risk: low to medium (layout). Every protection has its test already: the covered taps and the 700 ms arming in `ImportDialogsTest` and `SettingsRemindersTest`, and the font scale tests.

### 7. `SettingsScreen(reminders)` should not be nullable for a test

`ui/settings/SettingsScreen.kt:108-117`, `:133-137`; `ui/settings/SettingsTimersTest.kt:71`. The app always passes it, so the null is a production branch that exists for one test matcher. Make it `reminders: ReminderSettingsUi = ReminderSettingsUi()`, before `modifier`, drop the `if`, and cut the two KDoc lines. In the timer test add `and hasText("Alert sound")` to the matcher, as `SettingsRemindersTest` does for its switch. About 5 lines. This makes the timer test stricter, not weaker: it then names its switch on the screen the app really shows. Risk: low. The default permission is `ALLOWED`, so no second "Allow notifications" button appears in those tests.

### 8. `ReminderChoices`: remove `markShown`, write the store in one helper

`ui/settings/ReminderChoices.kt:54-65`, `:79-106`. `markShown()` always returns true so that it can stand in a condition. Plainly:

```kotlin
try {
    if (!settings.current().reminders.promptShown) {
        settings.setReminderPromptShown()
        shown.value = true
    }
} catch (ignored: IOException) {
    // Not known or not stored: it asks nothing.
}
```

Same order: marked first, shown after. `setEnabled` and `setLead` repeat the launch and the `catch`; one private `store(write: suspend () -> Unit)` holds both. About 15 lines. Risk: none expected; `ReminderChoicesTest` covers each path, the unreadable store included.

### 9. One covered-tap helper in the tests

`ui/settings/SettingsRemindersTest.kt:199-217`, `:242-281`, `ui/settings/ImportDialogsTest.kt:152-220`. The 40-line `tap` that builds the motion event is copied whole, and the test around it nearly so. Move `coveredThenUncoveredTap(button, nothingHappened: () -> Unit)` and `tap` into `ui/ComposeTesting.kt` as `ComposeTestRule` extensions; each caller passes its own assertion. About 50 lines. Risk: none; the same events are sent. Keep the absence assertion between the two taps.

### 10. One plan fixture for "every day has this session"

`domain/schedule/RemindersTest.kt` (`everyDay`), `alerts/ReminderSchedulerTest.kt:41-50`, `alerts/SystemReminderNoticesTest.kt:47-60`, `alerts/ReminderReceiverTest.kt:89-99`. All four edit `PlanFixtures.minimal()` at the same paths. Add `PlanFixtures.everyDay(start: String?, label: String = "Day", summary: String = "Every day.", lead: Int? = null): JsonObject` and let each test wrap it. About 25 lines. Risk: none.

### 11. Stale comments, and a test whose name promises more than it checks

- `data/PlanStore.kt`, KDoc of `parseStored`: "the file is then set aside" is no longer true for `current()`. Say that `read` then sets it aside.
- `alerts/NotificationAccess.kt:20-32`: "whether to ask in context because a timer was started" omits reminders, and the next paragraph has a broken wrap at `:24-26`. `ui/MainActivity.kt:112` ("when the first timer of the session starts") is stale in the same way.
- `domain/schedule/ClockText.kt:13-14`: "moved here from `ui.plan` in Phase 9" is history; the changelog has it. Cut.
- `app/src/main/AndroidManifest.xml:22-26`: the reminder lines stand after "requires exactly this list", so the list seems to end before them. Move that sentence to the end.
- `ui/settings/SettingsRemindersTest.kt:124`: the name says that a stored lead outside the list shows the plan's, and the body never sets one. Add that case (`chosenLead = 20`), or drop the half sentence. The sample plan's own lead is 30, the same as the default, so the test above it cannot tell the plan's lead from the fallback either; a plan with 45 would.
- `alerts/ReminderSchedulerTest.kt:297`: `assertNotNull(alarm.at)` follows an `assertEquals` on the same value. Cut it with its import.

Risk: none for the comments. The new lead case could go red only if the screen were wrong.

## OPTIONAL

### 12. A shell state object instead of `ImportUi.reminders`

`ui/settings/SettingsScreen.kt:67-79`, `ui/YawtaApp.kt:57-72`, `:153-166`, `ui/MainActivity.kt:123-125`. A tap on a notification is not part of an import, and the KDoc has to explain why it travels there. Plainer: `class ShellUi(val import: ImportUi = ImportUi(), val log: LogUiState = LogUiState.Loading, val timers: TimersUi = TimersUi(), val reminders: RemindersUi = RemindersUi())` and `YawtaApp(state, planActions, shell)`. Cost: five call sites (`MainActivity`, three in `TimerShellTest`, one in `YawtaAppTest`) and about 20 changed lines for no lines saved. Worth it before a sixth thing needs a ride, such as About. Risk: low; the timer status is still a flow read inside the bar, and `TimerShellTest`'s recomposition count guards that.

### 13. Put the reminder UI types in a file with their name

`ui/settings/ReminderPromptDialog.kt:55-96` holds `RemindersUi` and `remindersUi`, and `SettingsScreen.kt:81-98` holds `ReminderSettingsUi`. Move the three to `ui/settings/RemindersUi.kt`; the timer's counterparts sit together in `ui/timer`. A pure move. Risk: none.

### 14. One in-context question function in `NotificationAccess`

`alerts/NotificationAccess.kt:73-84`. `timerStarted` and `remindersTurnedOn` have the same body. One `askInContext()` saves about 10 lines and touches two production calls and both test classes. The two names do read well where they are called, so this is taste. If applied, keep the test that the question comes once whichever caller was first. Risk: low.

### 15. Shared helpers for the two receiver tests

`alerts/ReminderReceiverTest.kt:58-72`, `:86`, `alerts/TimerReceiverTest.kt:73-85`, `:98`. `settle`, `send`, and `Notification.title()` are copies; `title()` is also in both notices tests. Move them to `alerts/AlertTesting.kt`. Also move `FakeSettingsStore` out of `TimerFakes.kt`, since the reminder and settings tests use it too. About 20 lines. Risk: none.

### 16. Shared helpers for the import in activity and device tests

`ui/MainActivityRemindersTest.kt:96-111` repeats `MainActivityShareTest`'s provider registration and share intent; `NotificationPermissionTest`'s E2E-06 repeats the waits of `TimerSetup.importTheSharedPlan`, which could take the plan's name as a parameter. `TestPlanProvider.java` writes `java.util.regex.Pattern`, `java.io.ByteArrayOutputStream`, and `java.nio.charset.StandardCharsets` in full although the file has imports. About 25 lines. Risk: low; a change to the device test costs a full `e2e` run to confirm.

### 17. Let the timer's sound read use `current()`

`alerts/TimerEngine.kt:146-151`. `settings.settings.first()` never throws `IOException`, because the flow replaces it with the defaults, so that `catch` is dead with the real store. `settings.current().timerSound` makes it live. The result is the same in every case: no sound. Clarity only. Risk: low, but it is Phase 8 code.

### 18. Small ones

- `AppContainer.kt:162-165`: the pair `revision to settings` is never read; `combine(planStore.revision, reminderSettings) { _, _ -> }` says that.
- `data/SettingsStore.kt:195-199`: `StoreFiles.wholeNumber(root[REMINDER_LEAD])?.let { lead -> Reminders.LEADS.find { it.toLong() == lead } }` replaces `takeIf`, `any`, and `toInt`.
- `AppContainer.kt:60-69`: `reminderChoices` stands before the stores it uses, far from `reminders`. Move it beside them.

Risk: none.

## DO-NOT-APPLY

19. **Drop the permission check in `SystemReminderNotices.show` because the scheduler asked already.** Lint requires it, and the interface promises that nothing is posted without permission. Sharing the code (finding 2) is enough.
20. **One channel set-up for timer and reminders.** The four channels differ in importance, sound, vibration, and badge. A table of them would be longer than the two functions.
21. **Merge `ReminderReceiver` and `SystemEventReceiver`, or a common base class.** The reminder receiver has no intent filter on purpose, and each action check is a tested protection. The shared part is two lines.
22. **Show the permission state and its button once in Settings.** It changes what the screen shows, so it is a product decision (the implementer lists it as an open point). `PermissionButton` is already shared, and the two sentences say different things.
23. **Remove `SettingsStore.current()` or `PlanStore.current()`.** The settings flow shows the defaults on an I/O error, which the scheduler would read as "off" and then cancel the alarm. `PlanStore.read()` sets a bad file aside, so a receiver using it would use up the user's one message.
24. **`drop(1)` on the container's collector, or no `sync()` in `onStart`.** The collector's first value can already contain a change made after the starting step read the stores; dropping it would lose that change. `onStart` is the only trigger that sees a permission changed in the system settings. Finding 3 removes most of the cost.
25. **A shared function for the 12 or 24 hour pattern.** `ui/plan/PlanScreen.kt:319-323` and `ReminderNotices.kt:121-123` repeat two lines. `domain` may not import Android, and `alerts` may not import `ui`, so the function would sit in `alerts` for the Plan screen's sake.
26. **Table-drive `SystemReminderAlarmTest` with `SystemEndAlarmTest`.** They look alike, but each proves its own clock type, request code, and receiver. After finding 1 they are what shows that both callers pass the right ones.
27. **Remove a lead check** (`ReminderChoices.setLead`, `DataStoreSettingsStore.setReminderLead`, the serializer, `Reminders.leadMinutes`). Each stands at a different boundary, each is one line, and each has a test that sends the bad value.
28. **Let `SystemEventReceiver` also do `ClockSetReceiver`'s work.** It would save a class of 48 lines, but it changes behaviour: a clock set with the process dead would then repost the timer's countdown. That may be wanted, as a feature with its own device check.

## Notes for the code-review lane and QA (not simplifications)

**A. A session start that a gap moves past midnight can be missed.** `Reminders.next` starts its search at today, and the comment at `Reminders.kt:73-74` says that a reminder falls on its session's date or the day before. Where the clock jumps from 23:00 to 00:00 (America/Nuuk, on 2024-03-30, INFERRED from the time zone rules, not run), a session on that Saturday at 23:30 starts at 00:30 on Sunday. A step that runs between 00:00 and 00:30 with lead 0 does not look at Saturday and replaces the alarm with the next session's. Cheap check: a unit test with that zone, `everyDay("23:30")`, lead 0, and now 00:10 on Sunday, which first asserts the gap with `getValidOffsets`. The shared window of finding 5 fixes it.

**B. A step that runs between a reminder's time and its alarm's delivery drops that reminder.** `sync()` sets the alarm for the next reminder strictly after now, so an alarm that is due but not yet delivered is replaced and its reminder never shows. With an exact alarm the window is milliseconds. With the inexact fallback it can be minutes, and opening the app is enough to trigger it. The recorded rule "only the alarm shows a reminder" permits it; whether that is intended for a late alarm is the lead's call. Cheap check: in `ReminderSchedulerTest`, `sync()` at 17:29, then `sync()` at 17:31, then look at `alarm.at` and `notices.posted`. In the same method `now` is a running `Clock`, so `latest`, `isTimely`, and `next` each read a slightly different moment; one fixed instant for the step would rule out a reminder that falls between two reads.

## What QA can try cheaply

| Finding | How |
|---|---|
| 1 | Apply, run `SystemEndAlarmTest`, `SystemReminderAlarmTest`, and `mise run check -- lint` (the `NewApi` question) |
| 2 | Apply, run the two notices tests and `mise run check -- lint`; try `notificationsGranted` inside the post function first, and fall back to the inline check if Lint reports `MissingPermission` |
| 3, 4 | Apply together, run `ReminderSchedulerTest` and `ReminderReceiverTest`; for 3, count the calls of the `plan` lambda with reminders off (expected 0) |
| 5, note A | Write the Nuuk test first, see it red, apply the shared window, run `RemindersTest` |
| 6, 9 | Apply, run `ImportDialogsTest`, `SettingsRemindersTest`, `YawtaAppTest`; then remove the touch filter and the arming once each from the one dialog and see all three questions' tests go red |
| 7 | Apply, run `SettingsTimersTest`, `SettingsScreenTest`, `YawtaAppTest` |
| 8 | Apply, run `ReminderChoicesTest` and `MainActivityRemindersTest` |
| 10, 11 | Run the touched test classes; for the lead case, plant `chosenLead = 20` |
| Note B | The two-call scheduler test above |

None of these needs the managed device. The final gate covers the device tests.
