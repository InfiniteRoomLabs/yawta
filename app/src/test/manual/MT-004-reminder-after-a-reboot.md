# MT-004 -- The session reminder still fires after a reboot

Added in 0.7.0 for Phase 9 (spec section 11, manual tests: a reboot inside an instrumented test is not possible; the Phase 9 implementer rebooted an emulator it had started itself, and the boot completed broadcast reached the reminder's receiver, which set the alarm again, and the reminder came 1.2 seconds after its time, spec section 7 and section 17, X-5).

- **Runner:** human, on the owner's phone (spec section 13.1, Phase 10). Every step is a manual action on the phone; no step is a tool call. Not run by the agent that wrote it: an agent never touches a physical device. Phase 9.2 (approved) automates it on the emulator.
- **Placeholders:** `<current>` -- the release under test, as `x.y.z`. The plan is the bundled sample plan, whose Lift and Walk days (Monday to Friday) have a session at 6:00 PM, so nothing of the owner's plan is read or written down, and nothing here needs an `MT_` variable or a redaction term.
- **Live budget:** 6 live actions (steps 1 to 6), all manual actions on the phone. No retries, no polling, no loops: a step whose Expect fails ends the run.
- **Automate when:** Phase 9.2: on the emulator with `adb reboot` and the reminder's time set a few minutes ahead (the implementer's observation in spec section 7 is the recipe).
- **Preconditions:** a weekday (Monday to Friday) between 4:00 PM and 4:50 PM; `<current>` is installed and opened once since it was installed or updated (after a force stop no alarm fires until the app is opened, spec section 7); the bundled sample plan is the active plan; the phone's sound is on and not in Do Not Disturb; the lock screen shows notifications.

## Steps

### 1. Turn reminders on with a 60 minute lead (live 1)
Do (manual): In yawta, open Settings, scroll to Reminders, turn "Session reminders" on (allow notifications if the system asks), and choose "60 minutes" under "Before the session starts".
Expect: the switch shows on, "60 minutes" is selected, and the section says "Notifications are allowed, so reminders can be shown."; otherwise FAIL.
Record: `reminders=on`, `lead=60`

### 2. Restart the phone (live 2)
Do (manual): Before 4:50 PM, restart the phone (power menu, Restart).
Expect: the phone restarts.
Record: `restarted=<clock time>`

### 3. Unlock without opening yawta (live 3)
Do (manual): Unlock the phone once it has started (the reminder is set again when the phone is unlocked after a restart), then lock it again. Do not open yawta.
Expect: the phone shows its home screen after the unlock.
Record: `unlocked=<clock time>`

### 4. Wait for the reminder (live 4)
Do (manual): Watch a clock that is not the phone.
Expect: at 5:00 PM, no more than 2 minutes late, the phone alerts once and the lock screen shows "Lift at 6:00 PM" or "Walk at 6:00 PM" (or "Session reminder" when the lock screen hides content); no alert -> FAIL.
Record: `reminder=<minutes after 5:00 PM>`

### 5. Open the app from the reminder (live 5)
Do (manual): Unlock the phone and tap the notification.
Expect: yawta opens on the Plan screen with today selected ("Today's plan"); otherwise FAIL.
Record: `opened=today`

### 6. Put the settings back (live 6)
Do (manual): In Settings, set "Before the session starts" back to the value it had before step 1, and turn "Session reminders" off if it was off before.
Expect: the settings show what they showed before the test.
Record: `restored=ok`

## Result

Append one line to `app/src/test/manual/MT-004-reminder-after-a-reboot.results`:
`ts= test=MT-004 repo=yawta result= version=<current> build= runner=human live= failed= reminders= lead= restarted= unlocked= reminder= opened= restored= [note=""]`
