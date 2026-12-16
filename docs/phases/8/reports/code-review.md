REQUEST CHANGES

# Phase 8 code review (timers)

Branch `phase-8/timers` at `4f28609`, read against `main`. By reading only: no Gradle, test, gate, or device run. One BLOCKING finding (small fix), ten ADVISORY. Paths under `app/src/main/kotlin/com/infiniteroomlabs/yawta/` are shortened to `alerts/...`, `ui/...`, `domain/...`; test paths are shortened the same way.

## BLOCKING

### 1. A countdown notification left by a killed process is never removed when the stored timer is cleared, and it then counts below zero

- Where: `alerts/TimerEngine.kt:159-164` (`forget`) and `:72-82` (the `None`, `EarlierBoot`, and `Ended` branches of `load`).
- Evidence: the countdown is posted by the system's notification manager and outlives the process. When a new process finds the stored timer ended, `load(forEndAlarm = false)` calls `forget`, which cancels the alarm and clears the store but never calls `device.notices.cancel()`. Nothing else removes it: the state stays `Idle`, `foregroundChanged` (`:126-131`) acts only on `Running`, and the end alarm that would have replaced it was just cancelled. The ongoing notification stays, with a chronometer past its end, until the user presses its Stop, dismisses it where the platform allows that, or starts another timer.
- How it happens:
  - The process was killed in the background and the user opens the app after the end but before the alarm is delivered. With an exact alarm the window is short. With the inexact fallback (`alerts/EndAlarm.kt:42`), the documented path when exact alarms are not allowed, it is as long as the system's delay.
  - The store write failed (`TimerEngine.written` swallows the `IOException`) and the process was then killed. The alarm starts a process that finds nothing stored (`StoredTimerFate.None`), so no alert is posted and the countdown stays.
- Why the tests miss it: `TimerControllerTest.sad_a_timer_whose_end_passed_while_the_app_was_gone_is_cleared_without_a_word` starts with nothing shown and asserts only that nothing was posted.
- Fix: call `device.notices.cancel()` in `forget`, and in the `None` branch when `forEndAlarm` is true. Optionally also give `showRunning` a `setTimeoutAfter(remaining + a short grace)`, so the system removes the countdown even when no process of the app runs.
- Test: in the case above set `notices.shown = Shown.Running(ended)` before `resume()` and assert it is null afterwards; add the same for `onEndAlarm` over an empty store. Both should be red before the fix.
- For QA to run: start a 60-second timer, go home, `am kill` the app, then open it just after the end with the alarm held back (exact alarms denied on an API 31 or 32 image, or a timer file edited so its end has passed while the notification still shows). Look at the shade.

## ADVISORY

### 2. The finished step decides on the foreground before a suspending read, and cancels the alarm before the alert is posted

- Where: `alerts/TimerEngine.kt:134-151`.
- Evidence: in the background branch, `foreground.value` is read first, then `settings.settings.first()` suspends (a cold disk read in a process the alarm started), then `showFinished` runs unconditionally. If the activity starts during the read, the alert is posted while the app is visible, against spec section 7, and it stays, since `foregroundChanged(true)` ignores `Finished`. Also, `device.alarm.cancel()` runs before the read: if the process dies in between, the stored timer has ended, its alarm is gone, and the end is never announced. Both windows are milliseconds.
- Fix: read the sound setting first, then check the foreground, set the state, and post or vibrate without suspending; cancel the alarm after that. An alarm that still arrives finds `Finished` and does nothing.
- Test: a settings store whose flow waits on a gate; end a timer in the background, set the foreground true, open the gate, and expect one vibration and no notification.

### 3. The 4-second hide does not count time the device sleeps

- Where: `alerts/TimerEngine.kt:151-155`.
- Evidence: `delay` on the main dispatcher runs on uptime, which stops in deep sleep. `countDown` (`:167-175`) rechecks the elapsed time after its delay; the hide does not. A timer that ends on a sleeping phone can leave `Finished` in the process, and opening the app minutes later shows "<label> finished" for the rest of the 4 seconds. MT-003 step 5 expects no bar at that point, so this could fail the manual test.
- Fix: in `foregroundChanged(true)`, set `Idle` when the state is `Finished` and the elapsed time is at or past `endsAtMs + HIDE_AFTER_MS`.
- For QA to run: whether the managed device sleeps deeply enough to show it (screen off, timer ends, wait a minute, open the app).

### 4. E2E-05 passes without any countdown notification

- Where: `app/src/androidTest/kotlin/com/infiniteroomlabs/yawta/ui/TimerTest.kt:103-105`.
- Evidence: the countdown assertion waits up to 30 seconds for text containing "E2E away". The finished alert's title, "E2E away finished", contains it too. If `showRunning` posted nothing, the wait would find the alert after 8 seconds and the test would stay green. Spec section 17, X-8 cites this test as finding the countdown in the shade. The Robolectric tests do cover the post; the device claim is what is unproven.
- Fix: assert that the first node found does not contain "finished". If 8 seconds is too short on a slow emulator, use a longer timer.
- For QA to run: make `showRunning` return at once and run E2E-05. I expect it to pass today and fail after the fix.

### 5. E2E-07 depends on class-name order; there is a safer form

- Where: `NotificationsDeniedTest.kt:158-201`, `TimerTest.kt:92-94`, and `TESTING.md` "Device preconditions".
- Evidence: class order is what the runner was observed to do, not something the tests state. The precondition assert makes a wrong order fail loudly, which is good, but a new class that grants the permission and sorts earlier breaks an unrelated test. `TimerSetup.grantNotifications` has exactly one caller.
- Fix: put E2E-07 and E2E-05 in one class with `@FixMethodOrder(MethodSorters.NAME_ASCENDING)` and names that sort the denied case first, as `ProcessDeathTest` already does for E2E-03. Keep the assert, and state in `TESTING.md` that only this class may grant the permission.

### 6. The bar keeps ticking while the app is in the background

- Where: `ui/timer/TimerBar.kt:99-104`.
- Evidence: `produceState` starts an effect that the activity's stop does not cancel; only the frame clock pauses. `collectAsStateWithLifecycle` stops too, so the bar keeps its last `Running` value and loops every 200 ms on the main thread until the timer's end or until the system freezes or kills the process, up to an hour for the longest timer. Nothing shows wrong; it is wasted work.
- Fix: run the loop inside `repeatOnLifecycle(Lifecycle.State.STARTED)` and read the time once before the first delay, so the bar is also right on its first frame back.
- For QA to run: count the calls of the injected `ElapsedTime` with the activity moved to CREATED.

### 7. `AppForeground` can stay true if a recreated activity never starts

- Where: `alerts/AppForeground.kt:31-34`.
- Evidence: the last stop with `isChangingConfigurations` leaves the flag true and relies on the next start. `ProcessLifecycleOwner` has a 700 ms timeout that corrects itself; this counter has none. If the start never came, the countdown would not show and the end would vibrate in the app instead of posting the alert. From my knowledge of the platform a relaunch does start the new instance, so I have no reproduction. The ordinary cases read correctly: two activities (start before stop), a permission dialog on top (paused, not stopped), and split screen. The spec section 7 callout records the deviation.
- For QA to run: rotate and press Home at once; rotate and turn the screen off at once; resize in split screen. After each, with a timer running, check that the countdown notification appears once the app has left.
- Fix, only if one reproduces: on such a stop, recheck `started == 0` after 700 ms.

### 8. The architecture model misses what the UI now asks of Android

- Where: `docs/architecture/model.c4`, `yawta.ui -> android`.
- Evidence: the relationship names only the document picker and the content resolver. `ui/MainActivity.kt:141-170` now also shows the system's permission question and opens the app's notification settings. `yawta.ui -> yawta.alerts` says "asks for the notification permission", but `alerts` only decides when to ask; the activity does the asking. The other new elements and relationships match the code.
- Fix: add "asks for the notification permission and opens the app's notification settings" to `yawta.ui -> android`, reword the `alerts` one to "reads when to ask", run `mise run arch:gen`, and stage its output.

### 9. The claim about an unreadable boot count is too strong

- Where: `CHANGELOG.md` (the `domain.timer` entry) and the KDoc at `domain/timer/Timer.kt:131-137`.
- Evidence: the changelog says a timer from an earlier boot is discarded "also when the boot count cannot be read, since its start would then lie after now". That holds only while the new uptime is below the old start. A timer started one minute after boot, then a reboot, then the app opened two minutes after the new boot has `null == null` and a start before now, so it resumes. `TimerTest.corner_a_reboot_the_boot_count_cannot_tell_...` shows both sides of that limit. The setting exists on every supported API level, so the effect is negligible, but the changelog becomes permanent release notes.
- Fix: say "when the boot count cannot be read, only one whose start would lie after now is discarded".

### 10. The controller's interleavings are tested only with stores that never suspend

- Where: `alerts/TimerFakes.kt:11-52`, `TimerControllerTest.kt`.
- Evidence: the fakes answer at once, so no controller test covers a start, a Stop, or a foreground change that arrives while the first store read is under way, which is what the mutex and the `loaded` flag are for. By reading, the code handles each: operations queue on the mutex in order, and the foreground collector runs after `load` and removes a countdown that `load` posted. `TimerReceiverTest`'s thousand starts covers only starts queued behind the first read.
- Fix: give `FakeTimerStore` an optional gate on its first read and add two cases: the foreground turns true during the read (no countdown remains), and Stop during the read of a running timer (nothing stored, scheduled, or shown).

### 11. Small corrections

- `alerts/NotificationAccess.kt:77-81`: two activities visible at once (split screen) may both see `pendingQuestion` true and both launch the question, since `asking()` does not say who was first. Let it return whether this caller claimed the question, and launch only then.
- `TimerReceiverTest.kt:203` cites section 17, X-4 for the clock change, and `e2e/TimerSetup.kt:27` cites the X-8 row for the revocation that kills the process. Both facts are in the section 7 callout.
- `CHANGELOG.md`: a blank line splits the "Added" list before the MT-003 entry.

## What I checked and found right

- Ownership of the end: `finish` runs only under the mutex. From the countdown and from the end alarm it runs only while the state is `Running` for that timer, and from `load` at most once per process. I found no path that announces one timer twice. A late alarm for a replaced timer sets the new timer's alarm again and changes nothing else.
- Replace and Stop: both cancel the wait and the hide, and the order of alarm, notification, and write is sound. `clear(only = ...)` protects a newer timer.
- Rest after a set: `onRest` runs only after `updateItem` returned. A refused or failed write throws `IOException` by the store's contract, and then no rest starts.
- Start rules: a timer exactly at its end is `Ended`; a start after now, including an end at `Long.MAX_VALUE`, is discarded.
- Exact alarm fallback: the check comes before the call, with the same type and request code. API 31 and 32 were not run, and the spec says so (X-3).
- Permission flow: one denial gives a rationale, so no timer asks again and Settings can; a denial for good points to the system settings; a swipe-away is not asked again in the session, and its Settings button opens the system settings, as the callout says. A session is the life of the process, so recreation does not ask again and a new process may.
- The tick test: the counted week is walked by the Plan list's composition, the bar's new time proves the ticks ran, and the control proves the count moves. It would fail if the list recomposed on a tick. It would not notice the shell alone recomposing, which the criterion does not ask.
- The bar is tested on every destination and, separately, in both themes at font scale 2.0 on 320 dp. The navigation labels are left out there and carried to Phase 10.
- Taxonomy tags are present on every new test I read, the Kover exclusions are unchanged, and the manifest check requires exactly the four permissions.

## Not checked

The security lane's surface (hostile senders, label text in the shade) beyond what is above, the bodies of `TimerStoreTest` and `DeviceTimeTest` (names only), the CI runs, and every timing claim of the implementer's report.
