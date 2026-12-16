REQUEST CHANGES

# Phase 9 code review (reminders)

Branch `phase-9/reminders` at `fbcb1a4`, diff `main...phase-9/reminders`. Read-only: nothing was built or run. Everything below comes from reading the code; a claim that rests on platform behaviour I could not observe is marked "for QA to run" with the check.

Four blocking findings, all with small fixes. The domain rule, the manifest, the settings members, and the one-operation design are sound; the problems are in how "still true" is decided, one untrue public sentence, the one-time question, and the timing margin of E2E-06.

Paths: `main/` is `app/src/main/kotlin/com/infiniteroomlabs/yawta/`, `test/` is `app/src/test/kotlin/com/infiniteroomlabs/yawta/`, `spec` is `docs/superpowers/specs/2026-12-04-yawta-design.md`.

## Blocking

### 1. BLOCKING -- a reminder that is still true is removed when its wording changes, for example by the 12/24 hour switch

`main/alerts/ReminderNotices.kt:104-109` (`shows` compares the rendered title), `main/alerts/ReminderScheduler.kt:113-116` (anything that does not `shows` is cancelled).

`titleOf` renders the start in the device's current 12/24 hour format and language, and `shows` compares that fresh text with the text posted earlier. When the format changed in between, the same session on the same date gives another title, `shows(truth)` is false, and `inStep` cancels the reminder. Nothing posts it again, because only the alarm posts. This contradicts spec line 131: it stays while the plan has "that same session on that date with the same label, start, and summary".

Paths into it, with a reminder showing:
- The user flips "Use 24-hour format". From my knowledge of AOSP, the system's date settings send `TIME_SET` for that switch, so `SystemEventReceiver` would remove the reminder at once, with the app closed.
- The user flips it and then opens the app (`onStart` -> `sync`). This needs no broadcast.
- The device language changes ("6:00 PM" against another locale's text), then any trigger.
- An app update that changes the `reminder_title` string or its translation, then any trigger.

`FakeReminderNotices.sameText` compares the raw label, start, and summary, so the scheduler tests model the intended rule and cannot see that the real class does something else.

Fix: store the raw label, the start (`HH:mm`), and the summary as extras next to `EXTRA_DATE`, and compare those in `shows`. Add a case to `SystemReminderNoticesTest`: show with `TIME_12_24` = 12, set it to 24, assert `shows(same)` is still true. The same change fixes the duplicate check, which today would post again after a format change.

For QA to run: with a reminder in the shade and the process killed, `adb shell settings put system time_12_24 24`, then open the app: the reminder disappears. Then toggle the switch in the system's own settings screen to see whether the broadcast alone does it.

### 2. BLOCKING -- the README says a reminder missed while the phone was off is shown later; the code never shows it

`README.md:29`: "a reminder that could not come on time (the phone was off) shows only until 15 minutes after its session started". Spec line 129 and the code say the opposite. The system cancels alarms at shutdown, boot calls `sync` (`main/alerts/SystemEventReceiver.kt:33`), and `sync` never posts (`ReminderScheduler.kt:105`, `alarmWentOff` only). A phone off at 17:30 and on again at 17:35 gets nothing for its 18:00 session. The same sentence ends "and none comes twice", which is also untrue for two recorded or reachable cases: a clock set back after the user dismissed the reminder (spec line 130), and a lead shortened after a dismissed reminder (lead 30 at 17:30, dismissed, lead set to 15 at 17:35: a second one at 17:45).

Fix, one of two:
- (a) Correct the README: a late alarm still shows the reminder until 15 minutes into the session; a reminder whose time passed while the phone was off is not shown. Soften "none comes twice".
- (b) Make the README true with the marker of finding 5, which is the better behaviour: F-15 promises one notification for each session day, and the late rule already calls a reminder useful up to 15 minutes after the start.

### 3. BLOCKING -- the one-time question is asked when reminders are already on, and "Not now" then leaves them on

`main/ui/settings/ReminderChoices.kt:57-60` checks only `promptShown`. The Reminders switch is available before any import, on the sample plan, which has sessions. Path: fresh install -> Settings -> switch on -> first import -> "Turn on session reminders?" although they are on. "Not now" calls `answer(false)`, which changes nothing, so the user who just said no keeps getting reminders.

A second path into an untrue question: while the question is open, a share of a plan without any session is confirmed. `asking` stays true, so the question comes back saying "This plan has session times" about a plan that has none (`YawtaApp.kt:162-165` only hides it while an import dialog shows).

Fix: in `imported`, ask only when `!enabled && !promptShown`; have `setEnabled(true)` also store `promptShown`, or leave it and let `enabled` suppress it, and record which. On an import of a plan without a session, set `shown` to false. Tests: enabled in advance -> `asking` stays false; question open, then `imported(noSession)` -> `asking` false.

### 4. BLOCKING -- E2E-06 gives itself as little as 30 seconds, not "one to two minutes", so a slow run misses the reminder and fails

`app/src/androidTest/kotlin/com/infiniteroomlabs/yawta/ui/NotificationPermissionTest.kt:167-174, 210-211`. The start is `now + 16 min + 30 s` truncated to the minute, and the plan's lead is 15 minutes, so the reminder is due at `truncate(now + 90 s)`:
- at hh:mm:29 that is hh:mm+1:00, 31 seconds ahead;
- at hh:mm:30 it is hh:mm+2:00, 90 seconds ahead.

The range is 30 to 90 seconds. Within it the test must start the app, read and confirm the share (700 ms arming), wait for the question (700 ms arming), and turn reminders on. Each of those waits allows 30 to 60 seconds. When "Turn on" is stored after the due time, the next reminder is tomorrow's, the test waits its full 4 minutes, and it fails with "the reminder appears before its session". The 51.8 second run in the implementer's report is what the arithmetic predicts. The code comment, `TESTING.md:44`, the spec's section 11 callout (line 532), the changelog, and the report ("1 to 2.5 minutes") all state a wrong range.

Fix: raise `LEAD_SLACK_S` to 90 (due 90 to 150 seconds ahead) or more, assert after "Turn on" is stored that the due time is still ahead so that a slow run fails with its own reason, and correct the range everywhere it is stated. `REMINDER_WAIT_MS` (240 s) still covers it.

For QA to run: start the case at second 25 to 29 of a minute, and once with a planted 35 second delay before "Turn on".

## Advisory

### 5. ADVISORY -- any other trigger between a reminder's due time and its alarm's delivery drops that reminder silently

`ReminderScheduler.kt:111-112`. `sync` sets the alarm for the next reminder strictly after now, through the same pending intent, which replaces the alarm that is due and not yet delivered. `sync` does not post, so the reminder is lost. Paths:
- The app is opened, or a setting changes, in the delivery gap of an exact alarm (40 to 129 ms by the implementer's figures).
- The clock is set forward past the due time: the alarm goes off and `TIME_SET` arrives together, and whichever reaches the mutex first decides. If `onAlarm` is first, the reminder shows; if `sync` is first and the alarm was not yet dispatched, it does not.
- The inexact fallback (API 31 and 32 without the permission): the platform documents delivery within an hour, so opening the app any time in that hour drops the reminder.
- Doze or the per-app quota for allow-while-idle alarms delays the alarm, and the user opens the app first.

The same missing knowledge ("was this one handled?") causes the phone-off case of finding 2, a reminder cleared by an app update or a reboot before its session, and the repeat after a dismissal.

Fix: store the identity of the last reminder handled (its date, start, and label, compared for equality) in the settings file, and let every trigger, not only the alarm, post `latest` when it is timely and not the stored one. The implementer rejected a marker because a clock set far forward and back would skip a week; that holds for an "up to this date" marker, not for an equality check. Turning reminders on should store the current `latest` as handled, or the switch would post at once. If the lead prefers not to change the rule in this phase, record the race in the F-15 callout and carry it.

For QA to run: reminder due 17:30 for an 18:00 session, process killed at 17:20, `cmd alarm set-time` to 17:35, repeated about 20 times: count how often the reminder shows.

### 6. ADVISORY -- the next alarm is set after the post, so a failed post ends the chain; and a stale reminder is removed after the new one is posted

`ReminderScheduler.kt:105-116`. Order today: post, schedule, remove what is stale.
- `guarded` expects a post to fail ("a platform that refuses a notification it cannot draw"). When `notices.show`, `shows`, or `permitted` throws, `alarm.schedule` is never reached. The alarm that went off is spent, so no alarm is set until the app is opened or a system broadcast arrives. A process that dies between the post and the schedule ends the same way. The class comment "leaves the alarm as it was" does not hold here: there is none.
- The removal reads `activeNotifications` right after `notify`. The system queues a post, so that read may still return the earlier reminder. If the earlier one is no longer true (a process that died between the plan write and its sync; finding 1's format or language change), `cancel()` removes the id both share, and the new reminder goes with it.

Fix: schedule first, then remove a stale reminder, then post. "Next" is strictly after now, so scheduling first is safe. Test: a fake whose `show` throws must still leave the next alarm set; a fake whose reads lag one post behind must still end with the new reminder shown.

For QA to run: post yesterday's reminder with another label, then send the alarm, about 50 times, and check that today's reminder is there each time.

### 7. ADVISORY -- the test for an unreadable settings file models something the platform cannot do

`test/alerts/ReminderSchedulerTest.kt:246-265` with `test/alerts/ReminderFakes.kt:7-22`. The test calls `onAlarm()` at 17:30 and asserts that the 17:30 alarm is still set. A real alarm is gone once it goes off, so on the device "changes nothing" means "no alarm is set". In a live process this heals: the container's collector reads the store again every second and syncs once it works (`AppContainer.kt:161-166`, `valuesOr`). With the process gone it does not, until the next trigger, and the reminder that was due is not shown in either case. The same holds for an I/O error at boot.

Fix: have the fake drop its alarm when the test fires it, and decide what an I/O error on the alarm or at boot does, for example one retry alarm some minutes later. At least say in the spec that the reminder stops until the next trigger.

### 8. ADVISORY -- a reminder stays in the shade, and is judged "true", on the days after its session

`ReminderScheduler.kt:113-116` asks only whether the plan has that session on that date, never whether the date is over. "Lift at 6:00 PM" left in the shade on Friday is still there on Saturday, a rest day, and opening the app confirms it instead of removing it. The title names no date. The late rule says a reminder is never shown on a later day, and this shows one there.

Fix: treat a reminder whose session's date is before today as no longer true, and set `setTimeoutAfter` to the end of that date so it goes without a trigger. Spec section 7 (Phase 8 review gate) records doubts about `setTimeoutAfter` on an updated notification; the date check alone already covers every trigger. Test: shown for yesterday, `syncNow`, gone. The existing `sad_a_settings_file...` test uses yesterday's reminder as its leftover and is unaffected, since nothing runs there.

### 9. ADVISORY -- a tap on a reminder after midnight may select yesterday

`main/ui/MainActivity.kt:203-204`. `refreshToday()` moves today and clears the selection, and the next line reads `state.value`, which is built by two nested `combine`s and a `stateIn`. If that has not caught up, `it.today` is yesterday, and `selectDay` sets the selection back to yesterday after the reset. `onStart` does not repair it, because the date no longer differs. The path is a process alive in the background since the day before, which is the normal case for a session shortly after midnight: reminder at 23:30, tapped at 00:05. On `Main.immediate` the flows may well catch up in time; I could not establish that by reading.

Fix, whatever the answer: give the view model a `showToday()` that refreshes today and sets the selection to null (null already means today). It needs no state and also covers the loading state. Test: the view model on Tuesday with Monday selected, clock moved to Wednesday, `showToday()`, selected is Wednesday.

For QA to run: app on the Plan screen, Home, clock set past midnight with the process alive, then the tap.

Otherwise the tap reads correctly: a killed process with saved state gets the intent through `onNewIntent` after the restore, so the saved Settings tab is replaced by Plan; rotation does not replay it, because the count belongs to the activity instance; another tab and another day are covered by a test. For QA to run: the tap with the process killed by `am kill` while Settings was open.

### 10. ADVISORY -- with a small lead the inexact fallback and the 15 minute rule together drop reminders, and nothing says so

`main/alerts/ReminderAlarm.kt:42`, `main/domain/schedule/Reminders.kt:72`. An inexact allow-while-idle alarm may come up to an hour late on API 31 and later, by the `AlarmManager` documentation. With a lead of 0 a delay over 15 minutes shows nothing; with a lead of 15, over 30 minutes. This affects only API 31 and 32 with "Alarms and reminders" off. On those versions the platform also cancels the app's exact alarms when the user turns that off, and no trigger in F-15 sees it, so no reminder comes until the app is opened or a system event arrives.

Fix: record both in the F-15 callout and in the README's known limits. Listening for the system's exact-alarm permission broadcast is a proposal for a later phase, not a fix here.

### 11. ADVISORY -- turning reminders on without the permission can end in silence

`ReminderChoices.kt:69-88`, `main/alerts/NotificationAccess.kt:82-84`. Not asking again is right by section 7, but on the one-time question the user presses Turn on and sees nothing further, although no reminder will be scheduled. Paths: the permission was denied for a timer earlier in this session; denied in an earlier session (the rationale is reported); denied for good; notifications switched off for the app; or denied on the question that Turn on itself brings. Only Settings says so.

Fix: when reminders are turned on from the question and the permission ends up missing, show a snackbar that says notifications are not allowed and where to change it.

### 12. ADVISORY -- Settings: two identical buttons, and "allowed" ignores a muted channel

`main/ui/settings/SettingsScreen.kt:227, 322`. With the permission missing, Reminders and Timers each show a button with the same text and the same action. A screen reader user hears "Allow notifications" twice with no difference. Give the state and the button one shared place, as the Phase 8 callout suggested, or have the second section only state the consequence.

`ReminderNotices.kt:58-64`: when the user switches off only the "Session reminders" channel, `permitted()` is true and Settings says "Notifications are allowed, so reminders can be shown", but none shows. Read the channel's importance too, or record the limit.

### 13. ADVISORY -- a settings reset found in the background is never told, and it now does more than before

`main/data/StoreFiles.kt:213-217` (the flag is in memory), recorded in the spec's section 6 callout. The callout calls it an existing gap, but two things are new: the boot receiver reads this file on every boot, so the background is now the likely place to find the corruption; and the reset turns reminders off and forgets that the question was asked, so reminders stop with no word and the "once, ever" question comes back on the next import. The plan store got `current()` for exactly this reason.

Fix: have the corruption handler leave a marker file that the next start of the screen reads and clears. If it is deferred, add it to "Carried into later phases" in `docs/progress.md`, which does not have it.

### 14. ADVISORY -- rules that exist only in the implementer's report or nowhere

Add to the F-15 callout:
- A longer lead can skip today: at 17:35 with an 18:00 session, changing the lead from 15 to 30 moves the next reminder to the next session, and today has none. The same applies to turning reminders on inside the lead. The report has this; the spec does not.
- A shorter lead after a dismissed reminder gives a second one for the same session (finding 2).
- Two sessions less than an hour apart around midnight (23:45, then 00:00 with lead 60): the second reminder replaces the first in the shade, and an alarm delayed past the second due time shows only the second, since `latest` returns one.

### 15. ADVISORY -- tests that do not prove what their names say

- `test/alerts/ReminderReceiverTest.kt:193-204` (`corner_an_alarm_and_a_reminder_a_dead_process_left_go_when_reminders_are_off`): nothing is left by a dead process. The container's own collector reacts to `setReminders(false)` and removes both, so the test passes without `SystemEventReceiver`. Plant the settings file, the alarm, and the notification before the container's scheduler exists, then send the broadcast.
- `test/ui/settings/ReminderChoicesTest.kt:34-45` ("marks it asked first"): both values are read after both steps ran, so the reversed order passes. No test makes the write fail, although "a write that fails asks nothing" is claimed. One fake whose `setReminderPromptShown` throws covers both.
- `test/ui/settings/SettingsRemindersTest.kt:110-128`: the sample plan's lead is 30, the same as the default, so a screen that ignored the plan's lead would pass. The second test's name promises a stored lead outside the list and never sets one. Use a plan with 45 and a `chosenLead` of 20.
- No JVM test covers two F-15 triggers: the app's start (`MainActivity.kt:154`) and the restore of the sample. Without the `sync()` line only E2E-06 would turn red, and nothing covers the sync on a return to the app after the permission was granted in the system settings. Add an activity test that asserts the alarm after start, and after stop, grant, start; and a container test with `planStore.restoreSample()`.

The other absence tests do prove their trigger first, or start from a planted alarm or reminder whose change proves it. Every new test carries a taxonomy tag, and the diff adds no coverage exclusion.

### 16. ADVISORY -- the architecture model misses the tap

`docs/architecture/model.c4:65`: `android -> yawta.ui` still says only the shared plan file and the date broadcasts. This phase added a new entry point, the notification's tap with `ACTION_SHOW_TODAY` that `MainActivity.handle` acts on. Add it to the label and run `mise run arch:gen` in the same commit. `yawta.stateStore -> yawta.domain` could also name the lead list, since `SettingsStore` now uses `Reminders.LEADS`. The other relationships match the code.

## Checked and found right

- Next reminder: strictly after now, `minBy` over nine days, and the midnight, year end, leap day, gap, and overlap cases hold by hand. Subtracting the lead in real minutes departs from F-15's "in local time" only across a daylight saving change, gives the user the lead they chose, and is recorded with its reason. A plan with no session gives null everywhere. A lead longer than the gap between two sessions keeps the order of the reminders.
- Interleaving: each run reads the stores inside the mutex. A settings change or an import during a run is followed by another run, through the settings flow or the plan revision, so the last state wins. Triggers queued from a receiver and the collector of a new process are harmless in either order. A process that dies after the plan write leaves the old alarm, which then shows only what the current plan says; until that alarm or an app start, an earlier reminder of the new plan is missed.
- Every F-15 trigger reaches `inStep`: `onStart`, the alarm, the settings flow, the plan revision (import and restore), and the four broadcasts.
- A reminder that arrived just before the user opens the app stays, also after a lead change, a zone change, or the same plan imported again, apart from finding 1.
- The one-time question: marked before it shows, serialized by a mutex, shared by all activities, not used up by a plan without sessions. A process death between the mark and the question means it is never asked, which is the recorded choice.
- The permission question: one `asked` flag for timers and reminders, claimed by one activity; a user's own press of the Settings button is the only other way to the system's question.
- Permission withdrawn while reminders are on: the alarm goes off once, posts nothing, and is not set again; Settings keeps the switch on and says no reminder is shown.
- E2E-06 near midnight and near an hour: the time wraps correctly, the plan has a session every day, and "today" is checked by the screen's own text. The orchestrator gives each case a new process, so deleting `settings.json` between cases is enough. The fixed order `edge_a`, `edge_b`, `happy_c` holds by name.
- Package rules, immutable pending intents with their own request codes, KDoc on public members, strings as resources, the manifest check's one list: no finding.

## For QA to run, in one list

1. Finding 1: the 12/24 hour change with a reminder showing, by `settings put` plus app start, and by the system's own switch with the process killed.
2. Finding 4: E2E-06 started at second 25 to 29, and with a 35 second delay before "Turn on".
3. Finding 5: the clock set forward past the due time, repeated.
4. Finding 6: the alarm with a stale reminder of another label showing, repeated; and a `show` that throws.
5. Finding 9: the tap after midnight with the process alive; the tap with the process killed while Settings was open.
6. Finding 3: reminders turned on in Settings first, then the first import.
7. The implementer's open point: a reminder in forced deep idle.
