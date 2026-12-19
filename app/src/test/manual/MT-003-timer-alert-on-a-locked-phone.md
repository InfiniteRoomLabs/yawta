# MT-003 -- A timer finished alert arrives with the screen locked

Added in 0.6.0 for Phase 8 (spec section 11, manual tests: Doze and the battery managers of phone makers are not reproducible on an emulator, spec R-2; the same alert on the managed device with the app in the background is E2E-05, which runs on every gate run).

- **Runner:** human, on the owner's phone (spec section 13.1, Phase 10). Every step is a manual action on the phone; no step is a tool call. Not run by the agent that wrote it: an agent never touches a physical device.
- **Placeholders:** `<current>` -- the release under test, as `x.y.z`. The timers used are the bundled sample plan's own (the front plank's "Start 20 seconds" and the rest after a set of the goblet squat), so nothing of the owner's plan is read or written down, and nothing here needs an `MT_` variable or a redaction term.
- **Live budget:** 9 live actions (steps 1 to 9), all manual actions on the phone. No retries, no polling, no loops: a step whose Expect fails ends the run.
- **Automate when:** never fully: an emulator does not reproduce the phone maker's battery manager or a real Doze. Phase 9.2 may rehearse steps 3 to 6 on the emulator with the screen turned off by `adb shell input keyevent KEYCODE_SLEEP`.
- **Preconditions:** `<current>` is installed and opened once since it was installed or updated (after a force stop no alarm fires until the app is opened, spec section 7); the bundled sample plan is the active plan (Settings says "Bundled sample plan"); the phone is unplugged, its sound is on and not in Do Not Disturb; the lock screen shows notifications (the phone's own setting; with "hide sensitive content" it shows the app's own words, "Timer finished" or "Timer running", without the label, which still passes the steps below).

## Steps

### 1. Allow the timer's notifications (live 1)
Do (manual): In yawta, open Settings and scroll to Notifications. If "Timer alerts and session reminders" says Not allowed, tap the button under it and allow notifications.
Expect: "Timer alerts and session reminders" says Allowed, and the "Alert sound" switch in the Timers section is off (its default); otherwise FAIL.
Record: `permission=allowed`

### 2. Start the plank timer (live 2)
Do (manual): Open the Plan screen, select Monday in the week strip, scroll to "Front plank", and tap "Start 20 seconds".
Expect: the timer bar appears above the navigation bar with 0:20 counting down and the label "Plank hold"; nothing else on the screen moves; otherwise FAIL.
Record: `bar=counting`

### 3. Lock the phone at once (live 3)
Do (manual): Within five seconds of step 2, press the power button and leave the phone face up, untouched. Note the time on a clock that is not the phone.
Expect: the screen is off.
Record: `locked=<clock time>`

### 4. Wait for the alert (live 4)
Do (manual): Wait without touching the phone.
Expect: about 20 seconds after step 2 (no more than 10 seconds late), the phone vibrates once, makes no sound, and the lock screen lights up with a notification "Plank hold finished" (or "Timer finished", without the label, when the lock screen hides content); no alert, or one more than 10 seconds late -> FAIL.
Record: `alert=<seconds after step 2>`, `sound=none`

### 5. Open the app from the alert (live 5)
Do (manual): Unlock the phone and tap the notification.
Expect: yawta opens; the notification is gone; no timer bar shows; otherwise FAIL.
Record: `opened=ok`

### 6. Turn the alert sound on (live 6)
Do (manual): In Settings, turn "Alert sound" on.
Expect: the switch shows on; otherwise FAIL.
Record: `sound_setting=on`

### 7. Start the rest after a set and lock the phone (live 7)
Do (manual): On the Plan screen (Monday), tap set circle 1 of "Goblet squat", check that the bar shows "Rest" counting down from 1:00, then lock the phone within five seconds and leave it untouched for two minutes.
Expect: about 60 seconds after the tap (no more than 10 seconds late), the phone vibrates and makes the default notification sound, and the lock screen shows "Rest finished" (or "Timer finished"); otherwise FAIL.
Record: `rest_alert=<seconds after the tap>`, `sound=default`

### 8. Stop a timer from the lock screen (live 8)
Do (manual): Unlock, tap "Start 20 seconds" again, lock the phone, and wake the screen without unlocking. If the countdown notification shows on the lock screen, tap Stop on it (unlock if the phone asks). If it does not (a lock screen may leave out an ongoing notification, as the API 37 emulator's did), open the notification shade, expand the countdown notification (it shows collapsed), and tap Stop. Note which of the two it was.
Expect: the countdown notification goes away, and no alert comes in the next 30 seconds; otherwise FAIL.
Record: `stop=ok`, `stop_from=<lock screen|shade>`

### 9. Put the settings back (live 9)
Do (manual): In Settings, turn "Alert sound" off again; on the Plan screen, tap set circle 1 of "Goblet squat" once more so the day holds no set.
Expect: the switch shows off and the squat shows no set done.
Record: `restored=ok`

## Result

Append one line to `app/src/test/manual/MT-003-timer-alert-on-a-locked-phone.results`:
`ts= test=MT-003 repo=yawta result= version=<current> build= runner=human live= failed= permission= bar= locked= alert= sound= opened= sound_setting= rest_alert= stop= stop_from= restored= [note=""]`
