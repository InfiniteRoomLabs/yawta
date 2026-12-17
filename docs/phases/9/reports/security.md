PASS

# Phase 9 (reminders) -- security lane report

Nothing I found is established as blocking. Findings 1, 2, and 3 should be fixed in this phase. Finding 2 becomes BLOCKING if QA check 2 ends in an ANR or an `OutOfMemoryError`.

Branch `phase-9/reminders` at `fbcb1a4`, draft pull request 11, `git diff main...phase-9/reminders`. Read-only lane: nothing was built, run, or changed. Evidence is the tree, `git`, read-only `gh`, the merged manifests an earlier gate run left under `app/build/`, and two public Android documentation pages. Anything I could not establish by reading is marked INFERRED or NOT RUN and has a QA check at the end.

Code paths are relative to `app/src/main/kotlin/com/infiniteroomlabs/yawta/` unless they start with another directory.

## Findings

### 1. ADVISORY -- a corrupt settings file is reset in the background and the user is not told

- **Where:** `alerts/ReminderScheduler.kt:101` (`settings.current()`), `AppContainer.kt:86` and `data/StoreResets.kt` (the notice lives only in memory).
- **Attack or accident:** a restored or damaged `settings.json` is unreadable. A boot, a clock or zone change, an app update, or the reminder alarm starts the process with no screen. The corruption handler replaces the file with defaults and raises the notice in that process. If the process dies before the app is opened, the notice is lost.
- **Effect:** reminders are off, the lead, sets choices, and timer sound are gone, and the one-time question may be asked again. The user only notices that no reminder comes.
- **Evidence:** spec section 6 promises "a one-shot message" for a reset. The Phase 9 callout there admits that a receiver's reset "is not shown later" and calls that old behaviour. It was rare before, because only a timer's end read settings in the background. Every boot and update now does, so the silent path is likely to come first. `ReminderReceiverTest` (`raging_boot_with_a_corrupt_settings_file_...`) checks the notice only in the process that did the reset. The plan store already avoids this with `PlanStore.current()`.
- **Fix:** keep the notice on disk. `StoreResets.raise()` also creates an empty marker file in the app's private files, a new process starts with `pending` true when the marker exists, and `shown()` deletes it.

### 2. ADVISORY (BLOCKING if QA check 2 ends in an ANR or `OutOfMemoryError`) -- the settings file may be 2 MiB, and every background event reads it

- **Where:** `data/SettingsStore.kt:181` (`StoreFiles.read(input)`) and `:224` (`StoreFiles.write`).
- **Attack:** a restored backup holds a dense, valid `settings.json` just under 2 MiB. Each alarm, boot, clock change, and update in a new process then parses it before the broadcast can finish.
- **Evidence:** the implementer measured 5.84 s, and 6.56 s with the largest plan, on the emulator in a debug build. The limit is longer than the 10 s he compared with: the Android ANR page gives a background-priority broadcast 60 seconds up to Android 13 and 60 to 120 seconds later, cold start and `goAsync` included, and it uses `TIME_SET flg=0x25200010` as its example of the long limit. The flags the spec records have no foreground bit. So an ANR needs a phone about nine times slower. The flags of `MY_PACKAGE_REPLACED`, and all flags below API 37, were not recorded.
- **What a valid file can hold:** one sets choice for each plan id the user tapped a choice in, at most 46 bytes each (a 40-character id), and under 150 bytes for the other members. 64 KiB holds about 1400 plans with the longest ids.
- **Fix:** yes, a smaller limit is right: 64 KiB for `settings.json`. Pass the same limit to the read and to `StoreFiles.write`, which today checks only the shared 2 MiB. With the read alone limited, one tap could write a file the next start resets. Land it with finding 1, since an oversized file is then reset.

### 3. ADVISORY -- changing the 12 or 24 hour format, or the language, removes a true reminder

- **Where:** `alerts/ReminderNotices.kt:104` (`shows` compares the rendered title) and `alerts/ReminderScheduler.kt:113-115`.
- **How:** a reminder shows "Lift at 6:00 PM". The user switches to the 24-hour format. The next trigger renders "Lift at 18:00", finds the titles differ, and cancels the reminder as no longer true. Nothing posts it again, because only the alarm posts.
- **Evidence:** by reading, any trigger after the change does this, opening the app included. From memory, the system's own 24-hour switch also sends `TIME_SET`, which would remove it at once: NOT RUN. `SystemReminderNoticesTest` covers another label, summary, start, and date, but not another format.
- **Fix:** compare what the reminder describes, not how it is written. Store the raw label and the `HH:mm` start as extras beside the date, and compare those and the summary in `shows`.

### 4. ADVISORY -- an unreadable plan file produces reminders for the sample plan

- **Where:** `data/PlanStore.kt:118` (`current()`) and `alerts/ReminderScheduler.kt:102`.
- **Attack or accident:** reminders are on and `active.json` is damaged, or one read of it fails with an I/O error. `readActive` turns the I/O error into null, so both cases give the sample plan. The process cancels the true reminder, sets an alarm for the sample's session, and may wake the phone with a session the user does not have.
- **Evidence:** `ReminderReceiverTest` (`raging_boot_with_a_corrupt_plan_file_sets_the_samples_alarm_...`) asserts it. Settings get the opposite rule: an I/O error "changes nothing". `GOAL.md` asks that an alarm post nothing false.
- **Bound:** once the app is opened, the sample really is the active plan and the user is told.
- **Fix:** let `current()` return null when `active.json` exists but gives no valid plan. The scheduler then cancels the alarm and the shown reminder and posts nothing. The next activity start schedules again, after the screen has set the file aside.
- **Order to check in that fix:** the start's own sync can run before the screen's read. `setAside` does not change `revision`, so the fix must also sync after a recovered read.

### 5. ADVISORY -- an imported plan inherits the yes given for another plan

- **Where:** `ui/settings/ImportFlow.kt:206`, `ui/settings/ReminderChoices.kt` (`imported`), `ui/settings/ImportDialogs.kt` (`ConfirmDialog`).
- **Attack:** reminders are on. Another app shares a plan with a session at 03:00 on all seven days and a summary such as "Account problem: call the number below". The user confirms the import, which shows only a name, the training days, and the item count. The phone then alerts every night with the attacker's text under yawta's name.
- **Evidence:** the question is asked once, ever, and reminders follow the active plan by design. Nothing in the confirmation mentions reminders.
- **Bound:** the user must confirm the import, there is at most one alert a day, the system shows the app's name and icon, there is no button or link, and one switch ends it.
- **Fix:** when reminders are on and the plan has a session, add one line to the confirmation: "Reminders are on: this plan's sessions will be announced." Do not ask the one-time question again.

### 6. ADVISORY -- a reminder stays on the lock screen after its session

- **Where:** `alerts/ReminderScheduler.kt:113-115`: the truth check ignores time.
- **Effect:** an untouched reminder stays until the next one replaces it, for days in a plan with few sessions. Its title has no date, so "Lift at 6:00 PM" reads as today's. Opening the app from its icon does not remove it either, which Phase 8 fixed for the timer's alert.
- **Fix:** also cancel when `!Reminders.isTimely(truth, now.instant())`. Every trigger then removes a reminder whose session began more than 15 minutes ago, with no new alarm.

### 7. ADVISORY -- each start parses the plan up to two more times, under the lock the screen needs

- **Where:** `data/PlanStore.kt:118` (the parse is inside `synchronized(lock)`), `ui/MainActivity.kt` (`updateNotificationState`), `AppContainer.kt:165`.
- **How:** a new process starts one sync from `onStart` and one from the settings collector. Each parses the whole plan and holds the lock that the screen's `read()` and an import's `replace()` wait for. Each return to the app parses it again, also with reminders off.
- **Attack:** a valid plan at the size limit. Phase 5 QA measured 10 to 14.5 s to the plan's name with such a plan. The implementer's largest-plan receiver run took 1.04 s in all, so the added wait is probably about a second: INFERRED.
- **Fix:** read the plan only when reminders are on and the app may post. Both answers are already known before the parse.

### 8. ADVISORY -- the "Dependency metadata" run on this commit is red

- **Where:** pull request 11, workflow "Dependency metadata" on `fbcb1a4`.
- **Evidence:** it failed after 16 seconds because the Kotlin Compose plugin 2.5.0 could not be resolved from any repository. The log gives no HTTP status, so the cause is unknown. `check` on the same commit passed, so this looks like a fetch failure, not a changed artifact. The run never reached its comparison, so it proves nothing about the metadata file.
- **Fix:** rerun it with `gh run rerun <id> --failed` and have it green before the merge.

## Checked and found sound

- **Receivers.** Both are `exported="false"` in the merged manifests of debug and release, and `MainActivity` is the only exported component of either.
  - Another app cannot reach them, although `SystemEventReceiver` has an intent filter. The documentation calls `BOOT_COMPLETED` a protected intent only the system can send. That the other three are protected is from memory (check 8).
  - Each receiver compares the action and reads nothing else. No extra reaches text or a decision.
  - A replayed alarm shows a reminder only when it is true, timely, and not already shown. At worst it brings back one the user dismissed, until 15 minutes after the start.
- **Pending intents.** Both are `FLAG_IMMUTABLE`, name their component, use fixed request codes (901, 902), and carry no data.
- **`ACTION_SHOW_TODAY`.** Any app may send it to the exported activity. It selects today and shows the Plan screen. It reads no extra and does not touch the import flow or the question.
- **The boot path.**
  - Only `settings.json` and `active.json` are read. `timer.json` and `progress.json` are not: their stores are made on first use, and nothing on this path uses them.
  - Random bytes, deep nesting, and oversized files end in a reset or the sample. A directory in place of `settings.json` changes nothing, and one in place of `active.json` gives the sample.
  - `finish()` runs in a `finally`, also after a failure.
  - The receiver is not direct-boot aware, so it runs only after the first unlock.
  - An `OutOfMemoryError` is not caught and would end the process at each such event. The two files together are less than a normal start reads, and Phase 8 measured three dense files without one.
- **Alarm storms.**
  - There is one request code, and the next alarm is always strictly after now. A day has at most one session, so a plan can cause at most one reminder a day.
  - A burst of clock or zone broadcasts repeats the same work, one at a time, and sets the same alarm.
  - A clock or zone moved back can bring one reminder again after the user removed it. Only the user or the system can do that.
- **What stays behind.** Turning reminders off, an import, a restore, and a lost permission all cancel the alarm and an untrue reminder. After the permission is revoked, an alarm already set can wake the phone once, shows nothing, and is then cancelled. After cleared data, an uninstall, or a force stop nothing should remain, by platform rules (check 7).
- **The text.**
  - The label is at most 12 characters, on one line, and isolated. The summary is at most 500 characters and may hold line feeds and direction controls, but it stands alone in its own field.
  - System-made buttons are off. The notification is `VISIBILITY_PRIVATE`, and its public version holds only the app's words.
  - With "show all content" the summary is readable on the lock screen: the user's setting, and the Phase 8 choice.
- **The one-time question.**
  - Only a confirmed import raises it; a share alone cannot.
  - Turn on waits 700 ms, counted again each time the question returns to the screen. A share that arrives meanwhile hides it, and its own dialog has its own wait.
  - The window drops fully covered touches, the Phase 5 rule. Not now has no wait, so an accidental tap can only answer no.
  - It is one question for the process, and the first answer wins when two activities show it.
- **Hostile settings values.** `"reminderPromptShown": true` can suppress the question, and Settings still has the switch. `"remindersEnabled": true` turns reminders on without a new yes. That is right for a restored backup (K-20): the yes was the user's, and nothing is scheduled without the notification permission. One gap: the app does not ask for that permission after a restore, and only Settings says it is missing.
- **Permissions.** `RECEIVE_BOOT_COMPLETED` is used only for the boot event. The check's one list gained exactly that name and still rejects one more, one less, an unexpected `maxSdkVersion`, and an exported component. The manifest gained the two receivers and nothing else.
- **Accepted residue.** The receiver also starts the process on these events when reminders are off. With the `session_reminders` channel blocked in the system's settings, the alarm still wakes the phone once a session and Settings still says reminders can be shown.
- **Logging.** There is no logging call in `app/src/main`, and no label or setting reaches an exception message.
- **Test provider.** It is in the test APK only and absent from both merged app manifests. The file name must equal a known one, `start` must match `HH:mm` in full, and only that value goes into the synthetic plan.
- **Supply chain.** `gradle/`, `gradle/verification-metadata.xml`, `scripts/`, `.github/`, `mise.toml`, and `mise.lock` are unchanged. `app/build.gradle.kts` changed only in the manifest check. No dependency was added.
- **Leaks.** I searched the added lines for home paths, mail addresses, internal hosts, IP addresses, serials, and key material, and read the six commit messages and the pull request's title and body (no comments or reviews). I found none. MT-002 and MT-004 use the bundled sample plan's times only. I did not run `mise run redact`; the lead's run is still needed.

## Checks for QA

Use the managed device only. Plant files with the app stopped, after it was opened once, and kill the process with `am kill` before each trigger.

1. **Finding 1.** Device: turn reminders on, replace `settings.json` with `{`, trigger `cmd alarm set-timezone`, confirm the file was reset, run `am kill`, and open the app. Expect no message today and the message with the fix. JVM: a second `StoreResets` over the same directory is pending until `shown()`.
2. **Finding 2 (decides its tag).** Device: with the 2 MiB settings file and the largest plan, trigger a zone change, `adb install -r`, and a reboot. Read `dumpsys activity broadcasts history` for the time and the flags (is `0x10000000` set on `MY_PACKAGE_REPLACED`?), and look for `am_anr`, `am_crash`, and `OutOfMemoryError`. JVM, with the fix: a file of 65537 bytes resets, 1000 choices with 40-character ids survive a round trip, and a write past the limit fails and leaves the file as it was.
3. **Finding 3.** JVM: show a reminder with `TIME_12_24` at `12`, set it to `24`, and call `shows` with the same reminder. Expect false today and true with the fix. Device: with a reminder in the shade, switch the 24-hour format in the system's settings without opening yawta, and look at the shade.
4. **Finding 4.** Device: with reminders on and an imported plan, write `{` into `active.json`, trigger a zone change, and read the alarm's time in `dumpsys alarm`. Expect the sample's session today and no alarm with the fix. Then open the app: expect the message once and the sample's alarm.
5. **Finding 6.** JVM: in `ReminderSchedulerTest`, show a reminder, move the clock to 16 minutes after its start, and sync. Expect it to stay today and go with the fix. At 14 minutes it must stay in both.
6. **Finding 7.** Device: with the largest valid plan and reminders off, time five cold starts to the plan's name on `main` and on this branch. JVM: count the `parseActive` calls of one start.
7. **What stays behind.** Device: with an alarm set and a reminder shown, check `dumpsys alarm` and `dumpsys notification` after each of: reminders off, an import, a restore of the sample, `pm revoke` of the notification permission, `am force-stop`, `pm clear`, and an uninstall.
8. **Receivers.** Device, as the shell user and not root: send `TIME_SET` and `BOOT_COMPLETED` with `am broadcast`, and expect a `SecurityException` for each. Send the reminder action to `.alerts.ReminderReceiver` by component while a dismissed reminder is still timely, and expect no notification. "Completed" alone proves nothing (Phase 8).
9. **Storm.** Device: with a reminder shown, change the zone twenty times in a row. Expect one alarm, no new post time, and no crash.
10. **The text.** Device: import a plan with the label `Call 5550100` and a 500-character summary with line feeds, a right-to-left override, and `https://example.com`. Look at the shade, and at the lock screen with content hidden and shown. Expect no button, no link, the app's words in order, and only "Session reminder" when hidden.
11. **The question.** Device: confirm an import and tap the same spot five times within half a second. Expect reminders to stay off. Then share a second plan while the question shows, cancel that import, and expect the question again, with Turn on disabled at first.
