# Phase 8 implementer report (timers)

Branch `phase-8/timers`, pull request #10 (draft). One implementer, alone, 2026-12-15.

## What was built, per deliverable

| Deliverable | State | Evidence |
|---|---|---|
| `domain.timer` (pure Kotlin) | met | `Timer` (label, seconds 1 to 3600, end on the elapsed time, boot count), `TimerStatus`, `TimerRules.onStart` (one from an earlier boot discarded, also when the boot count cannot be read and the start would lie after now; an ended one cleared; a running one resumed), `TimerDisplay` (`m:ss` rounded up, 0:00 at the end, 60:00 for an hour, no overflow at `Long.MAX_VALUE`; the minutes and seconds of a Start button). Time only through `ElapsedTime` and `BootCount`. `TimerTest` (10) and `TimerDisplayTest` (5), table-driven |
| Timer store | met | `data/TimerStore.kt`, `files/datastore/timer.json`, made once in `AppContainer`, with the Phase 6 store rules through `StoreFiles`; writes start undispatched. 36 hostile timers dropped without a reset (labels empty, of 81 and of 1000000 characters, with a control character, a line feed, U+2028, a lone surrogate, not text, missing; durations 0, -5, 3601, past 3600, with a huge exponent either way, 2.5, `"60"`, `6e1`, `60.0`, `060`, next to zero; ends before the duration, with a huge exponent either way, `1e7`, past a Long, fractional, text, `true`; boot counts -1, past an Int, text, fractional, huge); 7 corrupt shapes and random bytes reset with the message; an end far in the future read and discarded by the start rules; a save and a clear kept in order under a reordering dispatcher. `TimerStoreTest` (13) |
| Item timers, the rest timer, the bar | met | Start buttons in `ui/plan/ItemControls.kt`; the rest after a stored tap in `PlanViewModel.tapSet`; `ui/timer/TimerBar.kt` in the shell's bottom bar. `TimerBarTest`, `TimerShellTest`, `PlanViewModelTimerTest`, `MainActivityTimerTest` |
| `yawta.alerts` | met | `TimerController` and `TimerEngine`, `SystemEndAlarm`, `SystemTimerNotices`, `TimerReceiver`, `ClockSetReceiver`, `TimerIntents`, `AppForeground`, `NotificationAccess`, `DeviceTime.kt`. `TimerControllerTest` (20, virtual clock), `SystemEndAlarmTest`, `SystemTimerNoticesTest`, `TimerReceiverTest` (the app's own container, broadcasts), `AppForegroundTest`, `NotificationAccessTest`, `DeviceTimeTest` |
| Permission flow and Settings | met | the in-context question in `MainActivity` (a `LaunchedEffect` on `NotificationAccess.pendingQuestion`, the system's `RequestPermission` contract); Settings' Timers section (alert sound switch, permission state and button); the settings store's `timerSound`. `MainActivityTimerTest`, `SettingsTimersTest`, `SettingsStoreTest`, E2E-07 |
| Manifest and its check | met | exactly the four permissions; `TimerReceiver` not exported, no intent filter; the check requires the four and fails on anything else |
| Tests | met | counts and seeds below; E2E-04, E2E-05, E2E-07 on the managed device |
| MT-003 | met | `app/src/test/manual/MT-003-timer-alert-on-a-locked-phone.md` with an empty `.results`; not run |
| Kotlin syntax newer than 2.0 | not used | no `when` guard, multi-dollar string, context parameter, or non-local `break`; no detekt plant needed |
| New dependency | none | `ProcessLifecycleOwner` replaced by the app's own count of started activities (decision 1) |
| Architecture | met | `yawta.alerts`; `yawta.ui -> yawta.alerts`, `yawta.alerts -> yawta.domain`, `yawta.alerts -> yawta.stateStore`, `yawta.alerts -> android`, `android -> yawta.alerts` (async); `mise run arch:gen` output in the same commits. No `yawta.alerts -> yawta.planStore`: the timer does not read the plan |
| Changelog and docs | met | `[Unreleased]`; README Timers section with the force-stop limit; `CLAUDE.md` Gotchas; `TESTING.md`; spec callouts in sections 4, 6, 7, 8, 9, and 11 and the section 17 rows X-1 to X-4 and X-8 |

## Gate and counts

- Local gate on the clean, committed tree at `ea7a34a` (Windows, the managed device `api37`): exit 0, `check.sh: all OK`, 850 seconds. 666 unit tests, none skipped or failed; 13 device tests (the 9 before this phase, `NotificationsDeniedTest`, and the three of `TimerTest`), every one ran and passed. Coverage (Kover, the `cover` step): `domain` 98.7 percent of lines (660 of 669) and 97.1 percent of branches (569 of 586); the app without UI composables and generated code 98.9 percent of lines (2467 of 2495). The final gate on the report's own commit, the e2e step's second run, is in the hand-back to the lead.
- The device tests also ran on the repository's emulator through `E2E_DEVICE_SERIAL` (13 passed). There the first form of E2E-07 failed: it waited for the system question with UiAutomator alone, which does not let the app's composition run, so the question (an effect of the composition) never came. It now waits through the Compose rule.
- Unit tests by tag, the whole suite after this phase (from the sources, 671): happy 211, sad 116, raging 128, edge 153, corner 63; added in this phase 127: happy 50, sad 19, raging 18, edge 24, corner 16. Device tests: happy 7, sad 2, raging 1, edge 3.
- Appendix B seeds covered: a timer started before a reboot (`TimerTest`, `TimerControllerTest`); a clock change during a timer (`SystemTimerNoticesTest`, `TimerControllerTest`, `TimerReceiverTest`, and the clock set back an hour on the device, which Robolectric cannot do); date rollover with a timer active and a plan import while a timer runs (`MainActivityTimerTest`); 1000 timer starts in a row leave one alarm and one notification (`TimerControllerTest`, `TimerReceiverTest`); a 1-second timer; a rest of 0 seconds; a time zone change while a timer runs; exact alarms not permitted, so the inexact fallback is used.
- Protections shown to bite (each removed once, its test went red, the file restored and compared byte for byte): the receiver's action check (`raging_actions_and_extras_...`), the exact alarm check (`sad_when_exact_alarms_are_not_permitted_...`), the notification permission check (two `sad_` tests of the notices), the isolate in the finished alert, the start rule for a start after now (`raging_a_stored_end_far_in_the_future_...`), the rest only after a stored write (`sad_a_tap_whose_write_fails_starts_no_rest`), the clock-set receiver, the timer store's plain integers (the first form, `StoreFiles.wholeNumber`, read `1000e2147483647` as 1e7 and the hostile-file test went red), and the manifest check with four plants (`RECEIVE_BOOT_COMPLETED` requested, `VIBRATE` missing, `TimerReceiver` exported, `maxSdkVersion` removed).
- A tick composes nothing but the bar: `TimerShellTest.corner_a_tick_does_not_recompose_the_plan_list_move_it_or_drop_the_text_being_typed` gives the shell a state whose week list counts its walks (the Plan screen, the today card, and every item row walk it when they compose), types "31" key by key into a focused tracked input, runs fifty 200 ms ticks, and asserts the bar's new time, an unchanged count, the same text with the focus, and the same position; a control shows that a new state raises the count.

## CI

- Pull request #10. The first push (`f05c519`): `check` run 49616408653 passed. The push of `ea7a34a`: `check` run 49636532500 and `Dependency metadata` run 49636532559 both failed, each in a different test of `TimerReceiverTest`, with a 10-second timeout in the test's own blocking read of the timer store (`DataStoreImpl` waiting in `RunOnce.runIfNeeded`): the test read the store with `runBlocking` on the main thread while the controller's first read of the same store, started on the main thread, waited for the main looper. A race of the test, not of the app, which never blocks its main thread; fixed in `8bb8ba7` by reading the store from a collector on another thread. The `Dependency metadata` job failed in the unit tests it runs, not on new entries: no dependency was added. The runs of the head commit are in the hand-back.

## Settled facts

- X-1: CONFIRMED again ("Schedule alarms": "Granted automatically", "Cannot be revoked by the user"); `granted=true` at install on the managed device.
- X-2: CONFIRMED from the `USE_EXACT_ALARM` entry of the `Manifest.permission` reference, read directly: "only one of USE_EXACT_ALARM or SCHEDULE_EXACT_ALARM should be requested on a device ... SCHEDULE_EXACT_ALARM should be declared with a max-sdk attribute", with `android:maxSdkVersion="32"`. On API 37 `dumpsys package` lists `USE_EXACT_ALARM` and no `SCHEDULE_EXACT_ALARM`.
- X-3: stays INFERRED; no page states what API 31 and 32 grant, and no such image was run. The code does not depend on it.
- X-4: CONFIRMED by observation: `canScheduleExactAlarms()` is true with `USE_EXACT_ALARM` alone on API 37 (`dumpsys alarm`: `window=0 exactAllowReason=policy_permission`); a device test keeps it.
- X-8: CONFIRMED by observation: the ongoing countdown (`ONGOING_EVENT|ONLY_ALERT_ONCE|SILENT`, the chronometer counting down) was posted from the background with no service of the app; E2E-05 finds it in the shade.
- R-1: the API 35, 36, and 37 behaviour change pages (read from the pages' text) name nothing new for exact alarms; API 35's stopped state (pending intents cancelled on a force stop) is the documented known limit; API 37's background audio hardening does not touch a notification channel's sound.

## Decisions and why

1. Foreground is the app's own count of started activities (`AppForeground`), not `ProcessLifecycleOwner`: `lifecycle-process` reaches the APK only as another library's runtime dependency at 2.10.0 and is not on the compile classpath; the newest stable is 2.11.1, and declaring it would move every lifecycle artifact and need the three-step dependency verification round for one counter. The rule is the same; a rotation (`isChangingConfigurations`) does not count as leaving.
2. Three channels: `timer_finished_sound` beside `timer_finished`, because an app cannot change a channel's sound after the channel exists.
3. A label with direction controls is kept (a plan may hold them, the Phase 5 decision) and isolated everywhere it shows, also alone; the store drops only what a plan's short text could not hold.
4. The timer store reads its numbers as plain integers: the plan parser's rule saturates a huge exponent to 1e7, a plausible elapsed time.
5. The bar's label takes at most two lines and then an ellipsis, and the time sits over the label, not beside it: an 80-character label at font scale 2.0 on 320 dp otherwise grew the bar past the screen.
6. The rest timer's label is the app's word "Rest", resolved in the device's language when it starts and stored as text.
7. The countdown is posted again when the clock is set (a run-time receiver for the life of the process), found on the device.
8. The notification permission row lives in Settings' Timers section until Phase 9.
9. Settings' button says "Allow notifications" while the system can still show its question, else "Open notification settings".
10. E2E-07 denies on the real permission screen and runs before `TimerTest` by class name, because taking the permission back kills the app's process.
11. The tracking tests' plan rests 0 seconds, so their set taps start no timer and no system question.
12. The controller queues its store writes without holding its lock (a thousand writes take some 8 seconds on Windows); an operation of the receiver waits for its write before it ends the broadcast.

## What the platform did differently from the spec

- Revoking `POST_NOTIFICATIONS`, or switching the app's notifications off in the system settings, kills the app's process.
- A notification's countdown is drawn from a wall-clock end: a clock set back an hour left it an hour off until it was posted again.
- A channel's sound cannot be changed once the channel exists.
- Robolectric refuses to set its clock back, and `System.currentTimeMillis` does not follow it forward.
- The navigation bar's labels "Notes" and "Settings" were reported clipped at font scale 2.0 on 320 dp in one `TimerShellTest` run with a tall bar ticking while destinations were switched; static checks with a bar (short or 80-character label) and without one reported nothing. The test now checks the bar's own texts (open point 3).

## Open points

1. MT-003 is written and not run (Phase 10, the owner's phone).
2. X-3 stays INFERRED; no image below API 33 was run. The code asks `canScheduleExactAlarms()` first, so it does not depend on the answer.
3. The navigation labels at font scale 2.0 on 320 dp with a tall timer bar: seen clipped once, not reproduced statically. Phase 10's accessibility pass already carries these labels.
4. E2E-07 depends on running before `TimerTest` (class-name order) and fails with that reason if the order changes. A runner order not by class name would need another way to deny (a revoke that does not kill exists only as a test API).
5. A process that is not running misses the clock-set broadcast: its countdown notification keeps the old wall-clock end until the timer ends (the alert itself is on time). Phase 9's system event receiver could post it again.
6. The timer store takes part in backup like the other stores (K-20); a timer restored on another device is discarded only when its boot count or start says so. Phase 10's backup rules could exclude `datastore/timer.json`, which means nothing on another device.
7. `docs/progress.md` is the lead's at ship; its two Phase 8 rows of "Carried into later phases" are done (the tick test; the timer store's undispatched writes and the rest ordered after its tap's write).

## Claims a reviewer should distrust

- The device timings were polled with `uiautomator dump` and `dumpsys` (1 to 2 seconds a poll), so "16 seconds after the tap of a 15-second timer" and "about 5 seconds after the alarm" are good to a few seconds, and the killed-process run used a timer started before the kill was arranged (its end was read from `dumpsys alarm`, not from the tap).
- "Revoking kills the app" was observed for `pm revoke` and the Settings switch on API 37 only.
- `AppForeground` replaces `ProcessLifecycleOwner` on the claim that the rule is the same; the library delays its stop by 700 ms, which this counter replaces with `isChangingConfigurations`. Multi-window and picture-in-picture were not tried.
- The two-line ellipsis of the bar's label is a design choice, not a spec rule.
- In the foreground the timer ends by the controller's wait on the main thread or by its end alarm, whichever comes first; with the screen off and the app in the foreground, only the background and killed cases were observed.
- `setExactAndAllowWhileIdle` sits behind a helper annotated `@ChecksSdkIntAtLeast`; Lint passed it, and its `ScheduleExactAlarm` check was not seen to fire either way.
