# MT-006 -- A backup and a restore keep the plan, the progress, and the settings, and leave out the rest

Added in 0.8.0 for Phase 10 (spec section 6 and section 7, backup: the rule files `data_extraction_rules.xml` and `backup_rules.xml` keep `plan/active.json`, `datastore/progress.json`, and `datastore/settings.json`, and leave out the timer, the set-aside plan, the reset notice, and the temporary files; fact X-9).

- **Runner:** human, on the owner's phone, for the cloud backup of Google Play services and a restore on a second phone. Never a factory reset of the phone that holds the real data: a restore that fails (a backup without the app, a restore set that is gone) would lose it for good. Every step is a manual action on the phone; no step is a tool call. Not run by the agent that wrote it: an agent never touches a physical device.
- **Placeholders:** `<current>` -- the release under test, as `x.y.z`. The plan is the bundled sample plan or any plan file the person already has; nothing here is read or written down by an agent, and nothing needs an `MT_` variable or a redaction term.
- **Live budget:** 6 live actions (steps 1 to 6), all manual actions on the phones. No retries, no polling, no loops: a step whose Expect fails ends the run.
- **Automated now (Phase 10):** `mise run mt:backup` (`scripts/mt-backup.sh`) does the emulator half and records a line here with `runner=script`: it writes the three files a backup keeps and six it must leave out into the debug build's private files, takes a real backup with the emulator's local transport (`bmgr backupnow`), removes the app and installs it again, and checks that each kept file is back byte for byte, that none of the six is, that nothing else came back, and that the restored app runs and resets nothing (steps 2 to 5 for the plan, the progress, and the settings). The `device-transfer` section and the Android 11 file are held equal to the cloud section by `BackupRulesTest`. Run it before a release that touches the stores, the rule files, or the manifest (TESTING.md). **A person still does:** this file as written on the owner's phone: Google's own cloud backup transport, a transfer between two phones, and the owner's real data, none of which an emulator image has.
- **Preconditions:** `<current>` is installed on phone A (the phone in use) and a plan has been imported (any plan), with at least one set tapped on today's plan and the reminders switch turned on; phone A has a lock screen and Google backup turned on (Settings > Google > Backup); phone B, a second phone, is signed in to the same Google account and set up from the backup.

## Steps

### 1. Take a backup on phone A (live 1)
Do (manual): On phone A start a timer on any item and leave it running, then open Settings > Google > Backup, tap Back up now, and wait until it says the backup finished.
Expect: the backup finished and lists yawta among the apps backed up; otherwise BLOCKED (not a FAIL of the app).
Record: `backed_up=ok`

### 2. Set up phone B from the backup (live 2)
Do (manual): Set up phone B with the same Google account and choose the backup of phone A when asked; let the apps restore. yawta is not on Google Play, so setup does not install it: install the `<current>` APK on phone B from the Releases page. Do not open yawta yet.
Expect: yawta is installed on phone B.
Record: `restored_apps=ok`

### 3. Open yawta on phone B (live 3)
Do (manual): Open yawta.
Expect: the Plan screen shows the imported plan (not the sample banner), the set tapped on phone A is shown as done, and no message "Saved data was unreadable and has been reset" shows; otherwise FAIL.
Record: `plan=restored`, `progress=restored`

### 4. Look at the settings (live 4)
Do (manual): Open Settings.
Expect: the reminders switch and the lead time are as they were on phone A; the timer sound switch too if it was on; otherwise FAIL.
Record: `settings=restored`

### 5. Look for the timer on phone B (live 5)
Do (manual): On phone B look for a timer bar and a countdown notification.
Expect: phone B shows no timer bar and no timer notification (a timer does not travel, spec section 6); a timer on phone B -> FAIL.
Record: `timer=absent`

### 6. Put things back (live 6)
Do (manual): Turn the reminders switch back to the state it had on phone B before the test, and stop any timer.
Expect: the settings show what they showed before.
Record: `restored=ok`

## Result

Append one line to `app/src/test/manual/MT-006-backup-and-restore.results`:
`ts= test=MT-006 repo=yawta result= version=<current> build= runner=human live= failed= backed_up= restored_apps= plan= progress= settings= timer= restored= [note=""]`
