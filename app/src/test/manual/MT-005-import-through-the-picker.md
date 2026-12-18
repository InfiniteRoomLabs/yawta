# MT-005 -- A plan file chosen in the system document picker is imported, and a cancelled pick changes nothing

Added in 0.3.0 for Phase 5 (spec section 11, manual tests: the system picker's screens differ by device and API level, so a person looks at them; the share-sheet half of the same flow is E2E-08 and E2E-09, which run on every gate run).

- **Runner:** human, on a phone or an emulator. Step 1 is Bash on the development machine; steps 2 to 9 are manual on the device. Not run by the agent that wrote it: an agent never touches a physical device.
- **Placeholders:** `<current>` -- the release under test, as `x.y.z`; `<serial>` -- the serial `adb devices` shows for the device (needed only when step 1 pushes the file by cable; a phone may instead receive the file from `docs/reference/sample.plan.json` by any other means). The file is the repository's synthetic sample plan, so nothing here needs an `MT_` variable or a redaction term. The Plan screen shown after the import is the sample's own, so nothing of the owner's plan is read or written down.
- **Live budget:** 8 live actions (steps 2 to 9), all manual actions on the device and none a tool call; no MCP server is involved, and none of them navigates a system under test beyond the system picker itself. No retries, no polling, no loops: a picker that does not open is not tried again in the same run, and the run ends at the first failed Expect.
- **Automated now (Phase 9.2):** on the managed device, `PlanPickerTest` (E2E-11 and E2E-12) and `FilesShareTest` (E2E-13) run in every gate run. They run these steps, with these differences from the steps as written:
  - *Step 1:* the test makes the file through MediaStore (not `adb push`), under a name of its own with the time in it; E2E-11's file is a copy of the sample plan renamed `Picked Week`, so the app's own sample cannot stand in for it.
  - *Step 2:* the picker is opened from Settings and waited for; whether it lists every file type is not looked at (the app asks for `*/*`, nothing tests it).
  - *Step 3:* E2E-11 closes the picker with Back and checks that no dialog or message shows and that nothing is stored.
  - *Step 4:* the file is chosen from the picker's first screen, Recent, by its name, not by opening Downloads; the dialog is checked for `Picked Week`, `5 training days`, `9 items`, and "It replaces the current plan.", not for `Sample Week`.
  - *Steps 5 and 6:* as written (decline, then choose again and confirm); the message is "Imported Picked Week", the one-time reminder question that follows is answered Not now, and the stored file is checked byte for byte against the picked one.
  - *Step 7:* the banner is gone and `Picked Week` is shown.
  - *Step 8:* E2E-12 does not pick a photo or a PDF: it picks a JSON file of a plan version the app does not read, starting from an imported plan and not the sample, and checks the count of problems, the "First problem" line, the "Where" line, and "The current plan is unchanged."; it does not look for text of the file in the app, and the stored plan is checked byte for byte.
  - *Step 9:* E2E-11 restores the sample plan and looks for "The sample plan is active again" and the banner; it does not read Settings' "Bundled sample plan" line at that point.
  - E2E-13 is the Files app's Share: the file is shared from the system Files app, and the app reads it through that app's grant and asks "Import this plan?".
  **A person still does:** look at the picker of the phone or Android version in use, which differs from the managed device's, and run this file on it (steps 1 to 9 as written, on that device) when a release changes how the app opens the picker or reads a shared file. Until then an empty `.results` file does not stop a tag.
- **Preconditions:** `<current>` is installed and the sample plan is the active plan (the Plan screen shows the banner "Sample plan. Import your own in Settings." and Settings says "Bundled sample plan"; otherwise restore it first in Settings with Restore sample plan); the device has a file manager with the Downloads folder; `build/mt-005/` does not exist; step 1 runs from the repository root.

## Steps

### 1. Put the synthetic sample plan file on the device
Do (Bash): `MSYS_NO_PATHCONV=1 .android-sdk/platform-tools/adb.exe -s <serial> push docs/reference/sample.plan.json /sdcard/Download/yawta-mt005.json`
Expect: exit 0 and a line saying one file was pushed; no device -> BLOCKED.
Record: `pushed=ok`

### 2. Open the picker (live 1)
Do (manual): In yawta, open Settings and tap Import plan.
Expect: the system document picker opens, listing files of every type; yawta shows no error. The picker not opening, or yawta closing -> FAIL.
Record: `picker=open`

### 3. Cancel the pick (live 2)
Do (manual): In the picker, go back without choosing a file (the Back gesture or the picker's own close button).
Expect: yawta shows Settings again with no dialog and no message, and the plan section is unchanged (Bundled sample plan); any dialog, any message, or a crash -> FAIL.
Record: `cancel=nothing`

### 4. Open the picker again and choose the file (live 3)
Do (manual): Tap Import plan, open the Downloads folder in the picker, and tap `yawta-mt005.json`.
Expect: yawta shows a dialog "Import this plan?" with the name `Sample Week`, `5 training days`, and `9 items`, and the line "It replaces the current plan."; a refusal, an unreadable-file message, or no dialog within a few seconds -> FAIL.
Record: `confirm=shown`

### 5. Decline the import (live 4)
Do (manual): Tap Cancel in the dialog.
Expect: the dialog closes; Settings still says Bundled sample plan, and Restore sample plan is not enabled; anything else -> FAIL.
Record: `decline=nothing`

### 6. Choose the file once more and confirm (live 5)
Do (manual): Tap Import plan, choose `yawta-mt005.json` in Downloads again, and tap Import in the dialog.
Expect: the dialog closes and a message "Imported Sample Week" shows for a few seconds; Settings now says Imported plan and Restore sample plan is enabled; no crash -> otherwise FAIL.
Record: `import=ok`

### 7. Look at the Plan screen (live 6)
Do (manual): Open the Plan screen and scroll below the week strip.
Expect: the sample banner "Sample plan. Import your own in Settings." is gone; the plan's name `Sample Week` and today are shown; otherwise FAIL.
Record: `banner=gone`

### 8. Choose a file that is not a plan (live 7)
Do (manual): In Settings tap Import plan and choose any file that is not a plan, such as a photo or a PDF (the picker lists every type).
Expect: a dialog "This file was not imported" with a count of problems, a "First problem" line, a "Where" line, and "The current plan is unchanged."; the app shows no text from inside the chosen file; a crash, or the plan changing -> FAIL.
Record: `refusal=shown`

### 9. Restore the sample plan (live 8)
Do (manual): Tap OK. Tap Restore sample plan, read the question, and tap Restore.
Expect: a message "The sample plan is active again"; Settings says Bundled sample plan and the Plan screen shows the banner again; otherwise FAIL.
Record: `restore=ok`

After the run, delete `build/mt-005/` if it exists and the file `yawta-mt005.json` from the device's Downloads.

## Result

Append one line to `app/src/test/manual/MT-005-import-through-the-picker.results`:
`ts= test=MT-005 repo=yawta result= version=<current> build= runner=human live= failed= pushed= picker= cancel= confirm= decline= import= banner= refusal= restore= [note=""]`
