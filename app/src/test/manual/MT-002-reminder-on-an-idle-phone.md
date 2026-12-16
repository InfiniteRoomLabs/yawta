# MT-002 -- A session reminder arrives on time while the phone has been idle and unplugged

Added in 0.7.0 for Phase 9 (spec section 11, manual tests: Doze and the battery managers of phone makers are not reproducible on an emulator, spec R-2; a reminder on the managed device with the app in the background is E2E-06, which runs on every gate run, and the Phase 9 implementer timed reminders on the emulator with the process killed, after a reboot, a package replace, and clock and zone changes, spec section 7).

- **Runner:** human, on the owner's phone (spec section 13.1, Phase 10). Every step is a manual action on the phone; no step is a tool call. Not run by the agent that wrote it: an agent never touches a physical device.
- **Placeholders:** `<current>` -- the release under test, as `x.y.z`. The plan is the bundled sample plan, whose Lift and Walk days (Monday to Friday) have a session at 6:00 PM, so nothing of the owner's plan is read or written down, and nothing here needs an `MT_` variable or a redaction term.
- **Live budget:** 7 live actions (steps 1 to 7), all manual actions on the phone. No retries, no polling, no loops: a step whose Expect fails ends the run.
- **Automate when:** never fully: an emulator does not reproduce the phone maker's battery manager or a real Doze. Phase 9.2 may rehearse it on the emulator with `adb shell dumpsys deviceidle force-idle`.
- **Preconditions:** a weekday (Monday to Friday) before 3:30 PM; `<current>` is installed and opened once since it was installed or updated (after a force stop no alarm fires until the app is opened, spec section 7); the bundled sample plan is the active plan (Settings says "Bundled sample plan"); the phone's sound is on and not in Do Not Disturb; its automatic date, time, and time zone are on; the lock screen shows notifications (with "hide sensitive content" it shows "Session reminder" without the session, which still passes the steps below).

## Steps

### 1. Turn reminders on (live 1)
Do (manual): In yawta, open Settings and scroll to Reminders. Turn "Session reminders" on; if the system asks whether yawta may send notifications, allow it.
Expect: the switch shows on and the section says "Notifications are allowed, so reminders can be shown."; otherwise FAIL.
Record: `reminders=on`

### 2. Choose the time before the session (live 2)
Do (manual): Under "Before the session starts", choose "60 minutes".
Expect: "60 minutes" is selected; the reminder is due at 5:00 PM today.
Record: `lead=60`

### 3. Leave the phone idle and unplugged (live 3)
Do (manual): By 3:30 PM, unplug the phone, close yawta (Home, do not swipe it away from the recent apps), lock the phone, and leave it face down and untouched. Do not plug it in, and do not open it before 5:00 PM.
Expect: the screen is off and stays off.
Record: `idle_from=<clock time>`

### 4. Wait for the reminder (live 4)
Do (manual): Watch a clock that is not the phone.
Expect: the phone alerts once (the default notification sound, as the channel's default importance gives it) at 5:00 PM, no more than 2 minutes late, and the lock screen shows "Lift at 6:00 PM" or "Walk at 6:00 PM" (or "Session reminder" when the lock screen hides content); no alert, or one more than 2 minutes late -> FAIL.
Record: `reminder=<minutes after 5:00 PM>`, `title=<what the lock screen showed>`

### 5. Open the app from the reminder (live 5)
Do (manual): Unlock the phone and tap the notification.
Expect: yawta opens on the Plan screen with today selected ("Today's plan"); the notification is gone; otherwise FAIL.
Record: `opened=today`

### 6. Check that only one reminder came (live 6)
Do (manual): Leave the phone until 6:00 PM, then look at the notification shade.
Expect: no second reminder for today; otherwise FAIL.
Record: `duplicates=none`

### 7. Put the settings back (live 7)
Do (manual): In Settings, set "Before the session starts" back to the value it had before step 2, and turn "Session reminders" off if it was off before step 1.
Expect: the settings show what they showed before the test.
Record: `restored=ok`

## Result

Append one line to `app/src/test/manual/MT-002-reminder-on-an-idle-phone.results`:
`ts= test=MT-002 repo=yawta result= version=<current> build= runner=human live= failed= reminders= lead= idle_from= reminder= title= opened= duplicates= restored= [note=""]`
