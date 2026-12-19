# Phase 10 (hardening) -- QA lane report

I'm returning **NEEDS WORK** for Phase 10 on `phase-10/hardening` at `8d543f5`. Four findings block the merge: code-review 1 / security 1, code-review 2, code-review 3, and QA-1, which raises code-review 5 to BLOCKING. Each has a tested patch under `build/qa-10/patches/`.

Saved by the lead from the returned text, since the harness refused the agent its report file. Unchanged except that non-ASCII characters were replaced.


CI's `check` on this commit is green. Locally, `lint`, `banned`, the script tests, `e2e` (18 device tests), `mt:backup` and `mt:reboot` all pass. Everything ran on this desktop. I did not run a whole gate here: CI is the gate evidence.

## 1. Baseline

- **CI on HEAD (`8d543f5`):** run 50392790277 (`pull_request`), `check` pass in 12m52s, `linux` (Dependency metadata) pass.
  - All eight steps OK, last line `check.sh: all OK`.
  - Script tests: 399 ran, 399 passed (19 s).
  - Unit tests: `unit tests: 866 ran in 75 result files, 0 failed, 0 skipped, every test of app/src/test`.
  - Coverage: `application line coverage` 99.2063% (Debug) and 99.2647% (Domain).
  - e2e: `every instrumented test in app/src/androidTest ran and passed (18 tests)`.
- **Two earlier red runs on this branch, for the gate-red issues (both `cause:ci-flake`):**
  - CI on `175f8de` (run 50366670191) failed in `fmt` with `Plugin [id: 'org.jetbrains.kotlin.plugin.compose', version: '2.5.0'] was not found`.
  - Dependency metadata on `92abdc9` (run 50370053799) failed the same way.
- **Local runs, tree clean before and after (`git status --porcelain` 0 / 0):**
  - `mise run check -- banned`: `banned: clean` (13 s).
  - `mise run check -- lint`: `shellcheck 0 findings in 58 scripts`, lint OK (59 s).
  - `mise exec -- bash scripts/tests/run.sh -t`: `399 ran, 399 passed, 0 failed (345 s)`. This is about 18 times slower than CI's 19 s; process starts on Windows.
  - `mise run check -- e2e` against my hand-booted emulator: it chose `emulator-5554`, `every instrumented test ... ran and passed (18 tests)`, 329 s.
- **Emulator:** the managed device's definition, booted read-only with `-no-snapshot`, started detached with its process id kept. No JVM crash or unexplained failure happened, so nothing needed a second run.

## 2. Verdicts on the other lanes' blocking findings

**Code-review 1 / security 1 (lock-screen claim false on Android 8 to 11): CONFIRMED.**
- By reading: `minSdk` 26, and `app/src/main/res/xml/backup_rules.xml:8-13` has no `requireFlags`.
- On the API 37 emulator, a backup with the local transport set to `is_encrypted=false` (a phone without a screen lock):
  - HEAD answered `Transport rejected package because it wasn't able to process it at the time` and stored nothing.
  - With the attribute removed, the same backup gave `Success` and an archive holding `progress.json` and `settings.json`.
- So on Android 12 and later, HEAD makes no cloud copy at all without a lock, which narrows K-20.
- Fixed by your decision in `backup-lock.patch` (section 5).

**Code-review 2 (Notifications group contradicts itself): CONFIRMED.**
- With HEAD's code and the tightened tests, both tests fail with `Did not expect any node but found '1' node ... Text = '[Not allowed]'`:
  - `SettingsNotificationsTest.sad_only_the_reminders_channel_switched_off...`
  - `MainActivityRemindersTest.sad_a_reminders_channel_switched_off...`
- They pass with `notifications-value.patch`.

**Code-review 3 (restored focus memory never expires): CONFIRMED.**
- Robolectric, red on HEAD (`Focused = 'true'`), green with `focus-restore.patch`:
  - `edge_a_rotation_while_another_day_shows_does_not_take_the_focus_when_the_day_comes_back`
  - `edge_an_input_scrolled_away_at_the_rotation_does_not_take_the_focus_when_it_comes_back`
- On the device (HEAD): I typed into a low input, scrolled it away, and rotated. The keyboard was hidden after the rotation. Scrolling back down then opened the keyboard with no tap (`mInputShown=true`, `shots/f3b-3-scrolled-back-head.png`). With the patch, the same steps left it closed (`f3b-3-scrolled-back-patched.png`).
- Path (d) is also confirmed on the device: keyboard hidden with Back, then a rotation, brings it back. The patch does not fix (d) (QA-2).

## 3. QA findings

**QA-1. BLOCKING (raises code-review 5): in landscape with the keyboard up and a timer running, nothing of the list is visible.**
- Where: `app/src/main/kotlin/com/infiniteroomlabs/yawta/ui/YawtaApp.kt:97` (`Modifier.imePadding()` on the Scaffold, which lifts the timer bar and the navigation bar above the keyboard).
- On the device (HEAD, 411 dp, landscape), I started a rest timer and focused an input. The timer bar and the navigation bar fill the whole space above the keyboard, and the input being typed into is not on screen (`shots/f5-landscape-keyboard-timer-head.png`). Without a timer, the list keeps about 223 px (`f5-landscape-keyboard-navbar-head.png`).
- Deliverable B (the refusal comes into view above the keyboard) fails in that state. Typing a weight during a rest is the app's main path.
- `imepadding-content.patch` pads only the content. The keyboard then covers the two bars, and the list keeps about 432 px with the focused input visible (`f5-landscape-keyboard-timer-patched.png`). With it, `NumberInputTest` passed on the device, and the full `e2e` (18) passed.
- The [0.8.0] line 25 should say the bars sit behind the keyboard while typing. I left that sentence to the fix round, because `errorline-bring.patch` edits the same line.

**QA-2. ADVISORY: a keyboard hidden with Back comes back after a rotation.**
- Where: `FocusMemory.kt` with `TrackedFields.kt:354`.
- On the device: `ime after Back: mInputShown=false`, then `ime after rotation: mInputShown=true`. This happens on HEAD and with `focus-restore.patch` (`shots/f3d-2-after-rotation.png`, `f3d-patched-after-rotation.png`).
- Possible fix, not tested: save whether the keyboard was visible, and restore the focus only then.

**QA-3. ADVISORY: what `mt:backup` leaves in the emulator's transport (security 6), CONFIRMED in one of two states.**
- Where: `scripts/mt-backup.sh:81-93` (`put_back`, `finish`) and the claim in `CLAUDE.md:229`.
- The image starts with the backup manager disabled. Before: disabled, local transport selected, parameters `null`, nothing stored. After a normal `mt:backup` PASS: the same state, and the local transport is empty.
  - That is because `put_back` runs `bmgr enable false`, which wipes the whole transport, every app's backups.
- With the manager enabled before the run: after a PASS, the app's set stays in the transport (`_full/com.infiniteroomlabs.yawta`, 5632 bytes).
  - A later plain `adb install` of the debug APK restored the seeded plan, progress, and settings (`remindersEnabled:true`, `lastReminder` 2026-12-17).
  - An `e2e` run or a manual test on that emulator would then start from seeded data.
- The fix the lane proposed (`bmgr wipe <transport> <app>` in `finish`) is not patched: the fake `adb` needs a rule for it, plus a script test.

**QA-4. ADVISORY: a directory at a kept store path never crash-loops, but it fails silently and stays (security 3).**
- Where: `StoreFiles.kt:238` (`valuesOr`: an I/O error is retried forever).
- On the device (HEAD), I planted a directory at `files/datastore/settings.json`, and in a second run at `files/datastore/progress.json`. Three cold starts each: the process stayed up and logcat had no `FATAL`.
- No reset and no message, and the directory stays. Writes fail silently:
  - With settings a directory, the reminders switch stays off after the tap and the permission question (`shots/sec3-settings-dir-after-deny.png`).
  - With progress a directory, a tapped set stays "not done" (`sec3-progress-dir-after-tap.png`).
- The restore-side filter is now shown, no longer only inferred:
  - A set made by a build whose rules carry everything (the archive held `profileInstalled`, `datastore/reset`, `timer.json`, and three `.tmp` files) was restored into HEAD's build.
  - Only `plan/active.json`, `datastore/progress.json`, and `datastore/settings.json` were written.
- I did not craft a hostile archive that carries a directory through a real restore. The spec sentence is corrected in `docs-accuracy.patch`; an issue to treat a directory at a store path as corrupt is a decision for you.

**QA-5. ADVISORY: what is exposed for the number input (accessibility). TalkBack is not on the image, so speech could not be captured.**
- Where: `TrackedFields.kt:302`.
- `pm list packages` shows only `accessibilitymenu`, no TalkBack. I read the node tree two ways: `uiautomator dump`, and a throwaway instrumentation probe through UiAutomation (deleted afterwards).
- On HEAD, after typing `-`:
  - The field is an `EditText` with `text=[-]`, `error=[Enter a number from 0 to 100000.]`, `invalid=true`, and an empty `contentDescription`.
  - The name `Weight, lbs` is on a separate non-focusable child `View` with the same bounds. The `.semantics { contentDescription = described }` on the field's outer modifier did not merge into the field's own node.
  - The refusal is a `TextView` with `live=1` (polite).
- Whether TalkBack says "Weight, lbs" for the field, or announces the refusal twice (error state and live region), is unknown. A person on a phone has to check it, or the label moves onto the field's own node.

**QA-6. ADVISORY: the week strip's unselected day buttons still draw their outline in the divider colour.**
- Where: `WeekStrip.kt:88` (`else -> colors.line`, about 1.3 to 1).
- The other control outlines moved to `muted` this phase. The day name is a visible label, so the button is still identifiable; this is consistency only.

**QA-7. ADVISORY: the `e2e` guard on the real emulator.**
- I probed it every 2 s while `mt:reboot` restarted the emulator:
  - App installed: "not using ... installed there".
  - Restarting: "adb reports it as 'offline'", status 0, no serial (`scripts/lib/e2e-device.sh:59`).
  - Booting: "cannot tell ... has not finished booting", status 1.
  - Clean after the run: takes `emulator-5554`.
- An `offline` emulator is skipped, so the step falls through to the managed device, which hangs on this desktop. This is documented behaviour, not a regression.

## 4. The eleven checks

**1. Baseline:** section 1.

**2. Code-review 2 and 3:** section 2. New tests, red on HEAD in run 1:
- `NumberInputAccessTest`: three tests, the two focus tests and `edge_a_refusal_the_user_moved_on_from...`.
- `SettingsNotificationsTest` and `MainActivityRemindersTest`: the tightened assertions.
- `PlanScreenTest.edge_on_a_360_dp_screen_today_s_button_is_whole...`.
- Run 1 was 58 tests, 9 failed: exactly these, plus the three audits hit by my first probe.
- Run 2, with the fixes: 141 tests, 1 failed (only the QA probe below).

**3. Code-review 4 to 7:**
- **4 CONFIRMED.** A refused text left by moving the focus to the next input pulls the list each time the row returns: the item name moved from y 228 to y 33 px, against the control. Green with `errorline-bring.patch`, which brings the line into view only under the focused input. The could-not-be-saved test was rewritten to the focused case.
- **5:** see QA-1.
- **6 CONFIRMED.**
  - Robolectric at 360 dp with Sunday as today: `expected:<48.0> but was:<16.0>`.
  - Device at `wm size 1080x2400` and `wm density 480` (360 dp): Sunday selected shows 48 of its 144 px (`shots/f6-360dp-sunday-selected-head.png`). With the patch it is whole (`-patched.png`). Size and density were reset afterwards.
  - At font scale 2.0 on 320 dp, today (Friday) was cut at first show (`shots/sheet-fs2-320-plan.png`, third frame).
- **7(a) CONFIRMED:** the four control outlines put back to `colors.line` -> `ContrastTest` (4) and `AccessibilityAuditTest` (4) all green.
- **7(b) CONFIRMED:**
  - `autoSize` removed -> HEAD's `NavigationLabelsTest` 4/4 green.
  - The audit goes red: `texts that overflow their bounds ... [Settings (74 x 31)]`.
  - With `navlabels-test.patch`, 3 of its 4 tests go red: "Plan is cut". It passes on HEAD and with every patch.
- **7(c) REFUTED as stated, partly true:** with `requester.bringIntoView()` removed, `NumberInputTest` fails on the device ("is not displayed"), so the test bites. A refusal that is only partly visible would still pass, because `boundsInWindow` is clipped.
- **7(d) CONFIRMED:** a QA probe scrolled each list to its end after the audit's view. At font scale 2.0 on `w320dp-h3000dp` the Plan list held "25 texts" the audit never composed (for example "Glute bridge"). Settings, Notes, and Log were whole.

**4. Backup:**
- `mise run mt:backup -- --no-record`: PASS, 8 steps, 39 s.
- Break: rules changed to `path="."` -> `FAIL restore datastore/timer.json came back, and must not travel`.
- The archive on HEAD holds only `_manifest` and the three kept files. That confirms code-review claim 6. `profileInstalled` does not travel under HEAD's rules, so the allowance at `mt-backup.sh:244` is never used.
- With the combined patch, `mt:backup` also PASSes.
- Security 3 and 6: QA-4 and QA-3.

**5. Accessibility and large text:**
- Node tree: QA-5.
- At font scale 2.0 on a 320 dp configuration (`wm size 960x1920`, density 480), I took screenshots of Plan (12 frames), Log, Notes, and Settings with About and the licence texts (contact sheets `shots/sheet-fs2-320-*.png`):
  - Nothing clipped or overlapping.
  - The navigation labels fit on one line.
  - The set circles wrap onto two lines.
  - The week strip scrolls, with today cut (finding 6).
- The import dialog at 2.0 on 411 dp is whole (`tp-12-import-dialog-fs2.png`).

**6. Timing:**
- Release build signed with a throwaway key: `keytool` into `build/qa-10/ks`, made-up password, passed as `YAWTA_KEYSTORE_FILE`, `YAWTA_KEYSTORE_PASSWORD`, `YAWTA_KEY_ALIAS`, `YAWTA_KEY_PASSWORD` in my own shell only. One temporary log line was added (`timing-probe-log-line.patch`). The APK was 1.8 MB and not debuggable.
- Largest valid plan (261939 bytes, 200 items, a session every day; synthetic, script `build/qa-10/make_largest_plan.py`).
- Six cold starts to the log line: 1.50, 1.58, 1.62, 1.64, 1.50, 1.51 s. The spec gives 2.2 to 3.2 s on the second machine. Same conclusion: well under the 5 s bar.
- The key and both signed APKs are deleted. My first attempt had no `setsOption`; the app set it aside and showed the sample, and those figures are discarded.

**7. `release.yml`:**
- `jactionlint` prints nothing.
- By reading every script on the release path:
  - The guard job needs `usage`, plus `git` and `gh` (the runner's; `--jq` is gh's own).
  - The build job needs `usage` and `java` (Gradle, `keytool`, `apksigner`), plus the SDK's `aapt2` and the runner's `curl`, `unzip`, `sha256sum`, and `base64`.
  - No job lacks a tool.
- The pinned action, read with `gh api`, still runs `mise install --locked <install_args>` when `mise.lock` exists.
- Local mise 2026.10.18 maps `MISE_TASK_RUN_AUTO_INSTALL=false` to `task.run_auto_install=false`. In a run on empty mise directories, it installed nothing beyond `usage`.
- A real rehearsal is not possible here: on Windows, with the global config emptied, mise cannot start the task's script.
- `release-rehearsal-workflow.patch` (`jactionlint`-clean) proposes a rehearsal workflow:
  - Triggers on `workflow_dispatch`, or a pull request that changes `release.yml`, the rehearsal file, `mise.toml`, or `mise.lock`. No secret, no tag push.
  - Guard tools: installs only `usage` and runs `changelog:section`.
  - Build tools: installs `usage` and `java`, then `sdk` and `release:build` with a key made in `RUNNER_TEMP` and a local unpushed tag.
  - Asserts the installed tool lists, and includes a wrong-java-checksum control that must stop `mise install --locked`.

**8. `e2e` guard:**
- The script tests cover all four cases the work order names: another user, still booting, a phone, two emulators.
- Each check bites when removed:
  - Boot check out -> `test_raging_an_emulator_that_has_not_finished_booting...` red.
  - `package:android` control out -> two `raging` tests red.
  - `dumpsys package` out -> `test_raging_an_emulator_whose_app_is_installed_for_another_user_only...` red.
- Real emulator: QA-7, and both of my `e2e` runs took the clean emulator.

**9. `[0.8.0]` notes and the user guide:** `mise run changelog:section -- 0.8.0` passes on HEAD and with the combined patch. Sentences that are wrong or overstated, all corrected in patches:
- `CHANGELOG.md:16`: false (finding 1) -> `backup-lock.patch`.
- `:11`: "now keeps" (they were kept before).
- `:20`: overstates the audit and contrast tests (7a, 7d).
- `:27`: omits the change of typeface and weight.
- `:24`: now says "Timer alerts only".
- `:25`: under the input being edited (`errorline-bring.patch`); the bars-behind-the-keyboard sentence is still to write (QA-1).
- `docs/user-guide.md:93`: "kept on the phone only".
- `:97`: "four files" (the app also writes `active.json.bad` and `datastore/reset`).
- `:27-28`: `end`, `unit`, `start`, and `step` are optional.
- `:108`: the lock sentence; a transfer does not install a sideloaded app; the permission sentence is unverified.
- `README.md:23,29`: still the old Settings layout.
- `strings.xml:170` (About): leaves out phone-to-phone transfer.
- `TESTING.md:81-88` contradicts the waiver; `:97` does not name `mt:backup`.
- `MT-006` offers a factory reset of the phone that holds the data.

Sentences confirmed by my runs:
- About, the licence texts, the import confirmation (name, 5 training days, 9 items), and "Settings, Notifications" (seen on the device).
- The kept and left-out files (`mt:backup`), the restored app resetting nothing, the timer failure under carry-everything rules.
- `NumberInputTest` as the 18th device test, and the `e2e` guard.
- The labels no longer breaking at 320 dp / 2.0, and that reminders come back after a restart (`mt:reboot`).

**10. `mt:reboot`:** `mise run mt:reboot -- --no-record` PASS, 8 steps, 6m50s, "posted 0 seconds after its time". Script tests: 399 ran, 399 passed, 345 s here (296 s in the later run with the simplification patch).

**11. Ten minutes as a tired person (HEAD debug build):**
- I imported the sample through the picker. Reminders on asked for the permission, and I allowed it.
- Tapped a set (the rest timer started), typed 25 key by key, Done, rotated, went Home, ran `am kill`, reopened.
- The stored `progress.json` held 1 set and 25.0, and the screen showed both.
- I opened Settings, About, and the licence texts at normal and large font.
- Nothing wrong beyond QA-1, QA-2, and finding 6.
- One cold start of the debug build took 5.4 s while the unit tests ran alongside; not a finding.

## 5. Patches

All are under `build/qa-10/patches/`. Each passes `git apply --check` against HEAD, and `combined.patch` gives exactly the tested tree (compared through a throwaway index).

| Patch | What it proved |
|---|---|
| `backup-lock.patch` | Your decision: the attribute is out of `data_extraction_rules.xml`; `BackupRulesTest` asserts neither section sets it; the guide, the spec section 6 callout, the `[0.8.0]` line, and a `mt-backup.sh` comment now say only what holds on Android 8 and up (Google Drive, Google Account credentials, end-to-end with PIN/pattern/password on 9 and up with a screen lock), plus the transfer/sideload, reminders-after-restore, and permission sentences of guide `:108`. On the device, a backup to a no-lock transport now succeeds. |
| `notifications-value.patch` | "Timer alerts only" when only the reminders' channel is off; 2 tests red on HEAD, green with it; spec F-13 and changelog updated. |
| `focus-restore.patch` | `dropRestore` after two frames, and forgetting the edit on a day change; 2 tests red on HEAD, green with it; the device's late keyboard is gone; spec section 8 callout and the `CLAUDE.md` gotcha corrected. |
| `errorline-bring.patch` | The line comes into view only under the focused input; new test red on HEAD (195 px pull), green with it; the could-not-be-saved test rewritten to the focused case. |
| `weekstrip-selected.patch` | The strip scrolls the selected day into view (measured positions, horizontal only); test red on HEAD (16 of 48 dp), green with it; whole on the device at 360 dp. |
| `imepadding-content.patch` | `imePadding` on the content only (QA-1); `NumberInputTest` and the full `e2e` pass; about 432 px of list in landscape with a timer, against 0 on HEAD. |
| `navlabels-test.patch` | The label test also asserts no overflow; it goes red when `autoSize` is removed; green on HEAD. |
| `docs-accuracy.patch` | Code-review 8, 9, 10, 11 and security 2, 3, 7 text fixes (guide, README, TESTING, MT-006, About and its test, release notes, spec 216); `AboutSectionTest` 6/6. |
| `simplify-1-to-8.patch` | The simplification lane's APPLY-RECOMMENDED items 1 to 8, separate from `combined.patch` (it applies on top of it): `lint` and `fmt` pass, the 6 touched test classes pass, script tests 399/399. |
| `release-rehearsal-workflow.patch` | Proposed rehearsal workflow (check 7); `jactionlint`-clean; not run. |
| `combined.patch` | All of the above except simplify, rehearsal, probes, and breaks. With it: `cover` gave 870 unit tests, 0 failed, 0 skipped, every test accounted for, coverage 99.2422% (Debug) and 99.2647% (Domain); `lint`, `fmt`, and `banned` pass; `e2e` 18 of 18; `mt:backup` PASS. It has not had a whole gate here: CI and the second machine are the place for that. |
| `break-*.patch`, `probe-audit-rows.patch`, `timing-probe-log-line.patch` | Throwaway breaks and probes used above. Never apply. |

## 6. Not done on this machine
- No `check:remote` and no whole local gate (the managed device hangs here); CI is the gate evidence.
- No TalkBack speech: not on the image.
- No Android 8 to 11 image: the 9 to 11 behaviour is by reading.
- No cloud, device-transfer, or cross-platform transport on the image, so security 4 is unchecked.
- No Linux rehearsal of the release jobs with mise 2026.12.6.
- No crafted directory-in-archive restore.
- No patch for security 5 or 6.
- Code-review finding 7(d)'s fuller audit (dialogs, timer bar, error lines) and a rendered-pixel contrast test (7a) are not written.
- The individual patches were checked with `git apply --check`, and their tests ran together in the combined tree, not each patch alone.

## 7. Housekeeping and what is left running
- An earlier QA run's files (2446 files) were in `build/qa-10/`. I moved them unchanged into `build/qa-10/first-run-not-kept/` so they are not mixed with this run's patches.
- My emulator was stopped with `adb emu kill`; its process id and the `qemu-system` process are gone; `adb devices` lists nothing.
- Its settings (keyboard, rotation, font, `wm`, backup manager) were put back first.
- I stopped the Gradle daemon with `mise run gradle -- --stop`; no java, emulator, or qemu process of mine is left.
- The only process still running is the repository's adb server, started on 2026-12-17 by someone else; I used it as a client and left it.
- The tree is at `8d543f5`, `git status --porcelain` is empty, and nothing is staged, stashed, or committed.
