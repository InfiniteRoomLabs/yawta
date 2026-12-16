# Phase 9 implementer report (reminders)

Branch `phase-9/reminders`, cut from `main` at `9d164bd` (v0.6.0), premise commit `bf5456d`. Draft pull request #11 ("Phase 9: reminders"). Work order: `docs/phases/_templates/implementer.md`, with the lead's dispatch prompt as the authority where it is more specific (it asked for the push and the draft pull request, which the template's "do not push" predates).

## Commits

- `6873864` feat(reminders): compute the next reminder and store the reminder settings
- `bb2e9fc` feat(reminders): schedule the next reminder and post it from its alarm
- `6ffb5f5` feat(reminders): ask once after the first import and add the Settings group
- `260f97e` test(reminders): add E2E-06, MT-002, MT-004, and the reminder docs
- this report (docs commit)

## Deliverables

| Deliverable | Status | Evidence |
|---|---|---|
| Next reminder in the domain (F-15) | met | `domain/schedule/Reminders.kt`; `RemindersTest` (12 tests, table-driven): lead 0, now exactly at a reminder, a nanosecond before, 00:00 with a 30 minute lead on the day before describing its own day, one day type on all seven days, year end, 29 February (onto and off it, and a leap-day session a week ahead), a skipped and a repeated start (New York 2019, the test checks its own premise with `getValidOffsets`), a lead across the gap, DST plus a lead crossing midnight (Havana 2019, changes at midnight, both directions), no session, a day type no weekday names, the lead rule with hostile values, the late rule, and a walk over two weeks every 17 minutes in three zones (four plans, three leads, over 10000 moments) asserting next > now, latest <= now, and nothing between |
| Reminder settings in the settings store | met | `data/SettingsStore.kt` (`ReminderSettings`, `remindersEnabled`, `reminderLeadMinutes`, `reminderPromptShown`, `current()`); `ReminderSettingsStoreTest` (9): defaults, the exact file text, a v0.6.0 file read and written back byte for byte, every lead, a lead outside the list not stored, 16 hostile lead values and 7 hostile switch values dropped one by one with the rest of the file untouched and no reset, the write order, `current()` failing on an I/O error where the flow shows defaults |
| Scheduling in `yawta.alerts` | met | `ReminderScheduler`, `SystemReminderAlarm` (RTC_WAKEUP, `canScheduleExactAlarms()` checked first, inexact fallback, request code 901, immutable, no extras), `SystemReminderNotices` (`session_reminders`, title "<label> at <time>" in the device's 12/24 h format with the label isolated, summary as text, `VISIBILITY_PRIVATE` with "Session reminder" as the public version, no system-generated actions, tap = `ACTION_SHOW_TODAY` to the launcher activity, request code 902); `ReminderSchedulerTest` (15), `SystemReminderAlarmTest` (7), `SystemReminderNoticesTest` (7), `ReminderReceiverTest` (8). All triggers call one idempotent operation; it is serialized by a mutex and reads plan and settings afresh |
| `SystemEventReceiver` | met | not exported, four actions, ignores the rest (tested), survives a corrupt plan (sample used, file left for the screen) and a corrupt settings file (reset, nothing scheduled) at boot, leaves a stored timer alone at boot (tested), work measured on the device (below) |
| Reminder prompt (K-22) and Settings group (F-13) | met | `ui/settings/ReminderChoices.kt`, `ReminderPromptDialog.kt`, `SettingsScreen.kt`; `ReminderChoicesTest` (6), `SettingsRemindersTest` (10, both themes and font scale 2.0 on 320 dp, a covered tap, the 700 ms arming), `MainActivityRemindersTest` (2), `NotificationAccessRemindersTest` (3). The "later" line now says only About |
| Manifest | met | `RECEIVE_BOOT_COMPLETED` and the two receivers; the check's one list gained it in the same commit; planted: one less (`RECEIVE_BOOT_COMPLETED` removed) -> "does not request ...", one more (`WAKE_LOCK`) -> "not in the permission table", `SystemEventReceiver` exported -> "exports receiver ..." |
| Carried: notifications outlive the process | met | every forgetting path cancels the alarm and the shown reminder; the scheduler tests and the receiver tests start from a set alarm and a shown reminder left by a "dead process" and prove the trigger ran by the change |
| Tests | met | 766 unit tests at the last full JVM run before the gate (690 before this phase); 14 device tests (13 before); gate figures below |
| MT-002, MT-004 | met (written, not run) | `app/src/test/manual/MT-002-reminder-on-an-idle-phone.md`, `MT-004-reminder-after-a-reboot.md`, empty `.results` |
| Kotlin syntax newer than 2.0 | not used | no `when` guards, multi-dollar interpolation, context parameters, or non-local break/continue, so no planted detekt check was needed |
| No new dependency | met | none added; `gradle/verification-metadata.xml` untouched |
| Architecture | met | no new element; `yawta.alerts -> yawta.planStore` added; labels of `ui -> alerts`, `ui -> stateStore`, `alerts -> domain`, `alerts -> stateStore`, `alerts -> android`, `android -> alerts`, and the `alerts` and `android` descriptions updated; `mise run arch:gen` output committed with each change |
| Docs | met | README (Session reminders section, force stop limit), CLAUDE.md Gotchas (four entries), TESTING.md (E2E-06 placement, MT-002/MT-004), spec callouts in sections 4, 6, 7, 9, 11, rows X-5 and X-6 of section 17, CHANGELOG `[Unreleased]` |

## Settled facts (observed on the managed device's definition booted read-only from the repository's SDK, API 37, debug build; process killed with `am kill`, `pidof` empty)

- X-5 CONFIRMED by observation: `cmd alarm set-timezone` (TIMEZONE_CHANGED), `cmd alarm set-time` (TIME_SET), and `adb reboot` of the emulator I started (BOOT_COMPLETED) each logged `Start proc ... for broadcast {.../.alerts.SystemEventReceiver}` with the process not running, and the alarm was set from the current files. The boot broadcast reached our receiver 27.9 s after dispatch (receiver number 59 of a serial delivery); `dumpsys` shows `exported=false`.
- X-6 CONFIRMED by observation: `adb install -r` with the process not running logged `Start proc ... for broadcast {.../.alerts.SystemEventReceiver}` and the alarm was set.
- RTC_WAKEUP across a clock change, isolated by making `settings.json` a directory (so the app's handling changed nothing): set forward an hour and back, the alarm kept its wall-clock time (`origWhen` 21:40, `whenElapsed` +1h10m -> +10m -> +1h10m); set past it, it went off at once (enqueued 21:45:00.088 for 21:40). With the handling on, the clock set back across a shown reminder set the alarm again, it went off at 21:40:00.006, and the notification kept its post time (no second post).
- Arrival (alarm at hh:mm:00): background with the process alive 40 and 129 ms; process killed: new process +23 ms, posted +1.20 s; after a zone change +1.15 s (at the session's local time in the new zone); after `adb install -r` +1.20 s; after a reboot +1.24 s. `window=0 exactAllowReason=policy_permission`.
- Receiver time with the process not running (`dumpsys activity broadcasts history`, delivery to finish): ordinary files 0.6 to 1.3 s; largest valid plan (260769 bytes, 200 items, 3 timers and 4 fields each, sessions every day) 1.04 s; 2 MiB valid settings file 5.84 s; both 6.56 s. These are background broadcasts on API 37 (no FLAG_RECEIVER_FOREGROUND), so the platform's limit is longer than 10 s; the worst case fits 10 s anyway.
- Forced deep idle: not completed (see open points).

## Recorded rules (spec section 4, F-15 callout of 2026-12-15)

Late reminder: shown only before its session's start plus 15 minutes; never on a later day. Lead before now: the next reminder is strictly after now, so a lead that puts today's reminder in the past moves to the next session. Lead outside 0/15/30/45/60: a stored one is dropped on read (the plan's or 30 applies); a plan one cannot pass the parser, a hand-made model gets 30. DST: `ZonedDateTime.of` places the start (gap: later by the gap; overlap: earlier offset), the lead is real minutes before it; exactly one reminder per session. Clock set back across a shown reminder: no second post while it shows, at most once more if the user removed it; the next alarm is always strictly after now (no storm). Only the alarm posts; a reminder missed while no alarm could fire is not posted later.

## Decisions

- One place (`ReminderScheduler.inStep`) for every trigger; mutex-serialized; reads `SettingsStore.current()` (new) so an I/O error is not taken for "off"; reads `PlanStore.current()` (new) so the background never sets a bad plan aside and the screen still shows the message once.
- Dedupe by the notification itself (date, title, text), not by a stored marker: a stored "last shown" marker would let a clock set far forward and back skip a week of reminders.
- A shown reminder is cancelled by any trigger once it is no longer true of the current plan (date, label, start, summary), reminders are off, or the app may not post.
- App start trigger = the activity's `onStart` (via `updateNotificationState`, which also runs after the permission answer); the scheduler, once made, follows the plan store's revision and the reminder settings.
- Tap on a reminder: `ACTION_SHOW_TODAY` to the launcher activity, which selects today and returns to the Plan screen; nothing else of the intent is read.
- The permission is asked when reminders are turned on at once on the tap, not after the write (a Robolectric activity test showed the post-write step never ran under the Compose v2 test dispatcher; asking on the tap is also what the user sees).
- `SettingsScreen(reminders = null)` leaves the reminders group out, so the timers' own tests (`SettingsTimersTest`), which match the only `Role.Switch` on the screen, stay unchanged. The app always passes it. A reviewer may prefer a one-line matcher change in that timer test instead.
- The reminders' UI rides in `ImportUi.reminders` because a sixth `YawtaApp` parameter fails detekt's `LongParameterList`; `YawtaApp`'s bottom bars moved into `BottomBars` for `LongMethod` (the timer status is still read inside the bar's own scope; `TimerShellTest` stays green).
- The reminders' Settings permission line is one sentence and reuses the Timers section's button labels; with the permission missing, both sections show a button.
- `clockText` moved to `domain.schedule` so `alerts` need not import `ui`.

## What the platform did differently from the spec

Nothing contradicted the spec; the callouts record the observations. The boot broadcast is serial and arrived 27.9 s after dispatch; the receivers' broadcasts are background broadcasts on API 37.

## Open points

- Forced deep idle for a reminder was started and cut short: the hand-started emulator ran as a background Bash command, which the harness stops after 30 minutes. The timer's alert passed forced deep idle in Phase 8 with the same alarm call. QA should run it (`dumpsys deviceidle enable deep` first on this image).
- A store reset noticed by a receiver's process (the boot receiver reading a corrupt settings file) shows no message later; true of the timer's sound read since Phase 8.
- The dense 2 MiB settings file costs 5.8 s in the receiver on a debug build; Phase 10 decides on the store's read.
- With the permission missing, Settings shows two identical permission buttons (Reminders and Timers).
- E2E-06 waits for a real-time reminder, 1 to 2.5 minutes of a gate run (51.8 s in my run, because the start rounds down).

## Claims a reviewer should distrust

- "Triggers that arrive together end with one alarm": shown with fakes and the shadow alarm manager (one request code), not under a real broadcast storm on the device.
- `ReminderReceiverTest` uses the real clock; a run that straddles midnight or a DST change on the development machine was not tried.
- The absence checks in `ReminderReceiverTest` are time-bounded (5 s); the action-check bite went red only after I lengthened it from 0.5 s.
- The "1.2 s" arrival figures are single observations on a read-only emulator of a debug build.
- The settings members' reading of `15.0` as 15 follows the sets choice's whole-number rule; it is a choice, not a requirement.

## Gate

`mise run check > build/impl9-gate.log 2>&1` on the clean, committed tree at `260f97e`: exit 0, last line `check.sh: all OK`, 03:49:44 to 04:05:55 UTC (16 min 11 s; E2E-06 waits for a real reminder). Read from the result files: 769 unit tests, 0 skipped, 0 failures, 0 errors (`app/build/test-results/testDebugUnitTest/`); 14 device tests on the managed device `api37`, 0 failures, 0 skipped (`TEST-api37.xml`); the step printed "every instrumented test in app/src/androidTest ran and passed (14 tests)". Coverage as printed by the `cover` step: domain 99.2655 percent of lines, the app 99.0641 percent. `git status --porcelain` empty afterwards. (`app/build/reports/kover/reportDomain.xml` is stale and not quoted.)

Protections shown to bite (each removed once, its test red, then restored; `build/impl9/bites.py`, not committed): the reminder receiver's action check (only after its absence check was lengthened from 0.5 s to 5 s, see above), the system event receiver's action check, no second post of a shown reminder, no late reminder, nothing scheduled without the permission, a reminder that is no longer true goes, a stored lead outside the list dropped, the label's isolate in the title, the question's 700 ms arming, its obscured-touch filter, and the background plan read that never sets a bad file aside; the manifest check with `RECEIVE_BOOT_COMPLETED` removed, `WAKE_LOCK` added, and `SystemEventReceiver` exported.
