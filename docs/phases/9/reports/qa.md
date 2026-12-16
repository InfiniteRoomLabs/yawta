NEEDS WORK

# Phase 9 (reminders) -- QA lane report

Branch `phase-9/reminders` at `9b2f2b6`, 2026-12-15 and 2026-12-16. Four BLOCKING findings, all reproduced, all with a tested fix. Security finding 2 stays ADVISORY. The gate is green on the clean tree, at the start and at the end.

All fixes except patch 04 (not needed) also work together: `build/qa9/patches/all-fixes-combined.patch` passes 799 unit tests and the 14 device tests.

"Device" is the managed device's definition (API 37, debug build), booted read-only from the repository's SDK. "JVM" is the unit suite. No physical device was listed or used. Main code paths are relative to `app/src/main/kotlin/com/infiniteroomlabs/yawta/`.

## The gate

| | Gate 1 (start) | Gate 2 (end, everything reverted) |
|---|---|---|
| Exit code, last line | 0, `check.sh: all OK` | 0, `check.sh: all OK` |
| Duration | 14 min 56 s | 14 min 55 s |
| `git status --porcelain` before and after | empty, empty | empty, empty |
| Unit tests, from the result files | 769, 0 failed, 0 errors, 0 skipped | 769, 0 failed, 0 errors, 0 skipped |
| Device tests, from the result file | 14, 0 failed, 0 skipped | 14, 0 failed, 0 skipped |
| Coverage as printed | app 99.0641 percent, `domain` 99.2655 percent | the same |

All eight steps ran both times: `fmt`, `lint`, `banned`, `test`, `cover`, `build`, `e2e`, `arch`. The `build` step's manifest check still bites: with `RECEIVE_BOOT_COMPLETED` removed it fails with "does not request android.permission.RECEIVE_BOOT_COMPLETED".

## BLOCKING

### 1. The 24-hour switch removes a true reminder, also with the app closed

- **Where:** `alerts/ReminderNotices.kt:104-109`, `alerts/ReminderScheduler.kt:113-116`. Code-review 1 and security 3.
- **Device, HEAD, process killed, "Lift at 6:00 PM" in the shade:**
  - "Use 24-hour format" tapped in the system's own date settings: the system started `SystemEventReceiver` and the reminder was gone within 5 s.
  - `settings put system time_12_24 24` alone changed nothing; opening the app afterwards removed the reminder.
- **JVM, HEAD:** red for the 24-hour format and for a change of language.
- **Fix, patch 01:** compare the raw date, label, start, and summary, kept as extras. JVM green. On the device (combined build) the reminder stays in both cases with its post time unchanged.

### 2. The README promises a reminder after the phone was off; the app shows none

- **Where:** `README.md:29`. Code-review 2.
- **Device, HEAD:** reboot 8 s before a reminder's time, session 15 minutes later. The boot receiver ran 71 s after the due time. No reminder came, also not after opening the app, and the alarm was set for the next day.
- **"None comes twice" is untrue as well.** JVM, HEAD: lead 30, reminder at 17:30 dismissed, lead set to 15 at 17:35, a second one at 17:45.
- **Fix:** correct the sentence, or make it true with patch 02, which I recommend (finding 5). With it the same reboot test showed the reminder 59 s after its time, as soon as the boot broadcast arrived.

### 3. The one-time question is asked although reminders are on, and "Not now" leaves them on

- **Where:** `ui/settings/ReminderChoices.kt:53-66`. Code-review 3.
- **Device, HEAD:** fresh data, the switch turned on in Settings, a plan shared and imported. "Turn on session reminders?" showed. After "Not now" the file still held `"remindersEnabled":true` and the alarm was set.
- **JVM, HEAD:** red for that case, and for a plan without a session imported while the question is open (it would say "This plan has session times").
- **Fix, patch 03:** the first import of a plan with a session uses the question up, and shows it only when reminders are off. A plan without a session takes an open question back. JVM green, and no question on the device.

### 4. E2E-06 gives itself 30 to 90 seconds, not "one to two minutes"

- **Where:** `app/src/androidTest/kotlin/com/infiniteroomlabs/yawta/ui/NotificationPermissionTest.kt:167-174, 210-211`. Code-review 4. The wrong range is also in `TESTING.md:44`, `CHANGELOG.md:20`, and spec section 11.

| Case, test alone on the device | Share sent at | Result |
|---|---|---|
| HEAD, three runs | second 24, 27, 28 | passed, reminder 32 to 36 s later |
| HEAD with a planted 35 s delay before "Turn on" | second 27 | FAILED after 4 minutes: "the reminder appears before its session" |
| Fix with the same delay | second 29 | passed |
| Fix without a delay | second 30 | passed |

- A fast machine passes; a slow CI runner would fail at random, with a misleading reason.
- **Fix, patch 05:** the reminder is due 90 to 150 s ahead, and a run that is too slow fails with its own reason. It changes the test only, so the three documents still need the right range.

## ADVISORY

### 5. Events that lose, double, or end the chain of reminders

Code-review 5, 6, and 7, simplification note B.

| Event on HEAD | JVM | Device |
|---|---|---|
| Any trigger between the due time and the alarm | lost | not seen: the clock set past the due time, 20 of 20 shown with the process dead and 20 of 20 alive |
| Phone off across the due time | lost | lost (finding 2) |
| Lead lengthened inside the new lead | today's is lost | not run |
| Lead shortened after a dismissed reminder | comes twice | not run |
| `show` throws | no next alarm is set, the chain ends | not run |
| I/O error on the settings file when the alarm goes off | -- | no reminder and no alarm, until the app is opened |
| Stale reminder of another label while the alarm fires | lost when reads lag behind the post | not seen in 50 of 50 |

**Patch 02a** (small): the next alarm first, then the removal, then the post; one fixed moment for the step; no plan read while reminders are off; a reminder goes once it is no longer timely. It fixes the throwing post, the lagging read, and finding 6. Five chain cases stay red with it.

**Patch 02** (includes 02a): the code-review lane's proposal. `settings.json` gains `"lastReminder": {date, start, label}`, compared for equality, and every trigger posts the latest reminder when it is timely and not the stored one. All 16 tests of the new `ReminderChainTest` pass.

**I recommend patch 02 over recording the limits.** It makes the README true, and F-15 promises one reminder for each session day. Plain equality was not enough, so I added three rules:

- **A session more than 60 minutes ahead does not count as handled.** Otherwise a plan with one session a week, a clock set a week forward, and back again loses the real reminder a week later.
- **Turning reminders on clears the stored one in the same write,** and the next step stores the current one without posting it.
- **The process also remembers what it posted.** With a full disk a tap on the reminder would otherwise bring it back at every start of the app.

Tested and sound: a clock years ahead and back, a zone there and back, the same plan imported again, reminders off and on, a v0.6.0 file, 2000 triggers at once, hostile values of the new member.

Limits to record with it:
- After a move of up to an hour west, a session that was already announced is not announced again (seen on the device).
- While the file cannot be written, each new process may post once more.
- A changed label or start counts as another session.
- An import or a longer lead inside the lead posts at once.
- An I/O error on the settings file still skips until the next trigger.

It changes the recorded rules in spec lines 129 and 130, and two existing tests that asserted them.

### 6. A reminder stays, and is confirmed as true, for days

- **Where:** `alerts/ReminderScheduler.kt:113-116`. Code-review 8 and security 6.
- **Device, HEAD, one session a week:** "Lift at 6:00 PM" of Wednesday still showed on Thursday and Saturday after opening the app.
- **Fix, patch 02a:** still there 14 minutes into the session, gone at 20 minutes.

### 7. A settings reset in the background is never told

- **Where:** `data/StoreResets.kt`. Security 1 and code-review 13.
- **Device, HEAD:** `{` as `settings.json`, a zone change, the process killed, the app opened: the file was reset, reminders were off, and no message showed.
- **Fix, patch 07:** a marker file. The message shows on the next start and the marker goes after about 6 s. If the process dies before that, the message shows once more.

### 8. The settings file may be 2 MiB, and every event reads it (stays ADVISORY)

- **Where:** `data/SettingsStore.kt:181, 224`. Security 2.

| Event, largest plan and 2 MiB settings file | Flags | Receiver time |
|---|---|---|
| Zone change | `0x25200010` | 21.1 s |
| `adb install -r` | `0x4000010` | 13.8 s |
| Reboot | `0x89000010` | 11.2 s |

- Gradle was running on the same machine, so these are slower than the implementer's 5.8 and 6.6 s. They are well over the 10 s he compared with.
- No `am_anr`, `am_crash`, or `OutOfMemoryError`. None of the three has the foreground flag `0x10000000`, so the long limit applies (60 s or more, by the security lane's source).
- **Fix, patch 06:** 64 KiB for reading and writing. 65536 bytes are read, 65537 reset, 1000 choices with 40-character ids survive, and a write past the limit fails and changes nothing. On the combined build the same zone change took 0.5 s.

### 9. An unreadable plan sets the sample's alarm before the user is told

- **Where:** `data/PlanStore.kt:118`. Security 4.
- **Device, HEAD:** the plan's alarm was 08:45. After `{` in `active.json` and a zone change it was the sample's, 17:45.
- **Fix, patch 08 (contains 02):** no alarm until the screen has set the file aside and told the user, then the sample's. Device: no alarm, then the message and the alarm.

### 10. The confirmation does not say that reminders will follow the new plan

- **Where:** `ui/settings/ImportDialogs.kt:122-150`. Security 5. Seen on the device with reminders on.
- **Fix, patch 09:** one line, "Session reminders are on and will follow this plan."

### 11. A start that a gap moves past midnight is missed

- **Where:** `domain/schedule/Reminders.kt:91-102`. Simplification note A.
- **JVM, HEAD:** America/Nuuk on 2024-03-30, session at 23:30, now 00:10 on the 31st: next is the session of the 31st instead of the 30th. The test checks its own premise (23:30 does not exist that day).
- **Fix, patch 10:** one window of days for both searches. It also covers simplification 5.

### 12. Three test gaps

- **Where:** code-review 15. With each of these planted on HEAD, the tests I ran for it stayed green:
  - `MainActivity.kt:154` without `sync()`.
  - The question marked as asked only after it shows.
  - A Settings screen that ignores the plan's lead.
- `corner_an_alarm_and_a_reminder_a_dead_process_left_go...` also passed with a receiver that does not call `sync`.
- **Fix, patches 15 and s7:** the missing tests. Those of patch 15 are green on HEAD and red with their plants. The plan's lead test of s7 was not run against its plant.

### 13. Smaller points

- `docs/architecture/model.c4:65` does not name the reminder's tap (code-review 16, confirmed by reading).
- The "Dependency metadata" run on `fbcb1a4` is still red (security 8). `gh run list` showed no run for `9b2f2b6`.

## Timing on the device

| Case | HEAD | Combined build |
|---|---|---|
| Background, process alive | +129 ms (+3602 ms just after the emulator booted) | +138 ms |
| Process killed | +2950 ms | +1799 ms |
| Forced deep idle, IDLE just before and just after | +1269 ms | +1332 ms |
| Clock set forward past it, from the set | +1970 ms | +2027 ms |
| Clock set back before it | alarm set again for 17:30, no second post while it shows | the same |
| Zone change | +1878 ms | +1638 ms |
| After `adb install -r` | +1329 ms | +1432 ms |
| After a reboot, due about a minute after the boot | +213 ms | +230 ms |

Single observations; unit tests ran on the same machine during part of them. This closes the implementer's open point about deep idle.

## Lane claims

| Claim | Result |
|---|---|
| Code-review 1, security 3 | confirmed, device and JVM |
| Code-review 2 | confirmed, device (phone off) and JVM (twice) |
| Code-review 3 | confirmed, device and JVM |
| Code-review 4 | confirmed with a delay; without one HEAD passes |
| Code-review 5, note B | confirmed on the JVM; the clock-forward case not seen in 40 runs |
| Code-review 6, failed post | confirmed on the JVM |
| Code-review 6, removal after the post | JVM with a lagging fake only; 50 of 50 right on the device |
| Code-review 7 | confirmed on the device: no alarm is left |
| Code-review 8, security 6 | confirmed, device and JVM |
| Code-review 9 (tap after midnight) | refuted: JVM and device select the new day |
| Tap with the process killed while Settings was open | works: the Plan screen on today |
| Code-review 10 and 11 | not run |
| Code-review 12 | read only: `permitted()` does not look at the channel |
| Code-review 13, security 1 | confirmed on the device |
| Code-review 14 | longer and shorter lead confirmed on the JVM; two sessions around midnight not run |
| Code-review 15 | confirmed with plants; no test for the restore of the sample was written |
| Code-review 16 | confirmed by reading |
| Security 2 | confirmed as slow; no ANR, so ADVISORY |
| Security 4, 5 | confirmed on the device |
| Security 7 | confirmed on the JVM: no plan read while off with 02a. The cold starts against `main` were not timed |
| Security 8 | confirmed |
| Security check 7, what stays behind | sound after reminders off, restore, revoke, force stop, cleared data, uninstall. After a revoke the alarm stays until its time, then shows nothing. An import is covered by the JVM only |
| Security check 8, shell broadcasts | the four system actions end in an exception. The reminder action from the shell posts nothing, while the same intent from the app's own user id posts |
| Security check 9, twenty zone changes | one alarm, no new post, no crash |
| Security check 10, hostile text | no button, the app's words in order in the shade. The lock screen was not looked at |
| Security check 11, the question | five taps on Import turn nothing on; the question returns after a cancelled second share. My UI reads are too slow to see the 700 ms, which the JVM tests cover |
| Simplification 1 | applies; alarm tests and Lint green |
| Simplification 2 | applies with a nullable tap intent and the inline check; I did not try Lint without it |
| Simplification 3, 4 | 3 is in 02a; 4 was not tried |
| Simplification 5, note A | confirmed and fixed |
| Simplification 6, 9 | apply; removing the touch filter or the arming from the one dialog turns all three questions' tests red |
| Simplification 7 | applies, but `reminders` must stay after `modifier` (Lint `ModifierParameter`), and the timer test also has to scroll |
| Simplification 8, 11 | apply, except the `parseStored` comment, which is in patch 08 |
| Simplification 10 | not run |
| Implementer: three protections sampled | the event receiver's action check, the late rule, and the label's isolate each turn a test red when removed |

## Deliverables of GOAL.md stage 2

| Deliverable | Result |
|---|---|
| Next reminder in the domain | met, except finding 11 |
| Reminder settings in the store | met |
| Scheduling and `ReminderReceiver` | not met: finding 1 |
| `SystemEventReceiver` | met: not exported, all four events start it; advisory 7 to 9 |
| One-time question and Settings group | not met: finding 3 |
| Manifest | met: the merged release manifest has the five permissions plus androidx.core's, and only `MainActivity` is exported |
| A notification outlives its process | met for the paths named; advisory 6 |
| Tests | partly: findings 4 and 12. Every test name has a tag, and none is skipped or assumption-gated |
| MT-002, MT-004 | written; I read the first part of MT-004 only |
| Architecture, docs | not met: findings 2 and 4, advisory 13 |
| Gate green here and in CI | green here; CI `check` is green on `fbcb1a4`, not yet run on `9b2f2b6` |

## Fixes tried

All under `build/qa9/patches/`. Each applies to `9b2f2b6` on its own.

| Patch | What was run | Overlaps |
|---|---|---|
| `01-true-reminder-stays` | reminder tests | s2 (same file) |
| `02a-order-timely-early-return` | reminder tests | contained in 02 and 08 |
| `02-chain-stored-identity` | all unit tests | contains 02a; same files as 06, 07, 10, 15, s7 |
| `03-one-time-question` | question and activity tests | s7, 15 |
| `04-show-today` | view model and activity tests | **do not apply**: finding refuted, and it breaks detekt's `TooManyFunctions` |
| `05-e2e06-margin` | E2E-06 on the device | none |
| `06-settings-64-kib` | store tests | 02, 07 |
| `07-reset-notice-on-disk` | store, receiver, and activity tests | 02, 06, 08 |
| `08-unreadable-plan-on-top-of-02` | reminder, plan store, and activity tests | contains 02 |
| `09-confirmation-says-reminders` | dialog and shell tests | s6 |
| `10-one-window-of-days` | reminder tests | 02 (`Reminder.lead`) |
| `15-missing-tests` | green on HEAD, red with plants | 02, 03, 08 |
| `s1-one-alarm-helper` | alarm tests | none |
| `s2-one-post-helper` | notice, timer receiver, and activity tests | 01, s7 |
| `s6-one-guarded-question` | settings and shell tests, two plants | 09, s7 |
| `s7-small-simplifications` | settings and scheduler tests | 02, 03, 15, s2, s6 |
| **`all-fixes-combined`** | everything but 04 | -- |

The combined patch:
- 799 unit tests and the 14 device tests pass; app coverage 99.07 percent, `domain` 99.26 percent.
- Every gate step was run on it, and each ended in "FAILED (dirty tree)" and nothing else.
- It was formatted with `ktlintFormat`; the single patches were not, and neither formatting nor Lint was checked on them alone.
- It holds code and tests only. Still to write: the README, the changelog, `TESTING.md`, the spec callouts (sections 4, 6, 7, 11), the architecture labels, and the KDoc of `StoreFiles.kt:119-123`, which needs a re-wrap.

## Not run

Code-review 10 and 11, the lock screen, the muted channel, cold starts against `main`, simplification 4 and 10, the OPTIONAL findings, anything below API 37, and a run of the real-clock tests exactly across midnight.

## State of the machine

- Tree at `9b2f2b6`, clean apart from this report. Nothing was committed or pushed.
- `adb devices` lists nothing. Both emulators I started were stopped with `adb emu kill`. They ran read-only, so the clock, zone, 12/24 hour, permission, and screen timeout changes went with them. The managed run's own kill helper may remain for ten minutes.
- Mine, left in place: `build/qa9/` (patches, scripts, logs, APKs), `build/qa9-gate-1.log`, `build/qa9-gate-2.log`.
