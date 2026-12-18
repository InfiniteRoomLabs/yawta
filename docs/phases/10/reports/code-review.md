# Phase 10 (hardening) -- code-review lane report

**Phase 10 code review: REQUEST CHANGES**

Saved by the lead from the returned text, since the harness refused the agent its report file. Unchanged except that non-ASCII characters were replaced.


I read the full diff `1f4c9e2..HEAD` (22 commits, 66 files). That covers every changed file under `app/src/main`, every new and changed test, both backup rule files and the manifest, `scripts/check.sh`, `scripts/lib/e2e-device.sh`, `scripts/mt-backup.sh`, `.github/workflows/release.yml`, `model.c4`, the user guide, the About strings, the spec callouts and the `[0.8.0]` section. I ran nothing except git and file reads. All paths below are relative to the repository root.

Three findings block the merge. Each has a small fix:
1. A backup privacy sentence is false on Android 8 to 11, and it is about to go into permanent release notes.
2. The Notifications group shows two contradictory lines when only the reminders' channel is off.
3. After a rotation, the focus memory's pending restore never expires, so the keyboard can pop up minutes later.

## User-visible changes, checked against the GOAL block

1. About group in Settings (deliverable D): in scope.
2. One Notifications group; the Reminders and Timers groups no longer show the permission state (G): in scope, but see finding 2.
3. A line in the import confirmation when the file has the active plan's id and another name (F): in scope. The sentence matches `ImportFlow.kt:195-201`.
4. The refusal and "Could not be saved." lines are brought into view (B): in scope. Side effect: this also happens every time the line is composed again (finding 4).
5. The screen ends above the keyboard (B): in scope. Side effect: the navigation bar and the timer bar now sit above the keyboard (finding 5).
6. Focus comes back after a rotation (B): in scope. Side effect: the restore can fire much later (finding 3).
7. The input carries `error` semantics and the refusal line is a live region (B): in scope. Not yet heard with TalkBack.
8. Navigation labels changed from `labelMedium` (display bold, 15 sp) to `labelSmall` (body regular, 12 sp) with auto-size (C): in scope. The changelog mentions only the size, not the typeface and weight change.
9. Week strip buttons are at least 48 dp, and the strip scrolls sideways below about 392 dp (C): in scope. Side effect: today can be off-screen (finding 6).
10. Control outlines, and Material's `outline` role (switches, every OutlinedButton, text fields), now use `muted` instead of `line` (C): in scope.
11. Backup: the timer, the reset notice, the set-aside plan and temporary files no longer travel. Before this phase, Android's default with `allowBackup="true"` copied all of them (A): in scope.
12. On Android 12 and later, a phone without a screen lock makes no cloud copy at all. The implementer's own decision, beyond K-20, and listed as reversible. See finding 1.
13. The "About arrives in a later version" line is gone.

Nothing else outside the agreed scope changed.

## Findings

### 1. BLOCKING: "The cloud copy is made only with a screen lock" is false on Android 8 to 11

- **Evidence:**
  - `app/build.gradle.kts:79` sets `minSdk` 26.
  - `docs/user-guide.md:7` says the app supports Android 8.0 and newer.
  - `app/src/main/res/xml/backup_rules.xml:8-13` (the only file Android 11 and earlier read, for cloud and transfer alike) has no `requireFlags`.
  - Only `data_extraction_rules.xml:20` (Android 12 and later) sets `disableIfNoEncryptionCapabilities`.
  - So on Android 9 to 11 a phone without a lock, and every Android 8.x phone, copies the plan, progress and settings to the Google account without end-to-end encryption.
- **Where it is claimed anyway:**
  - `docs/user-guide.md:108`: "The copy in your Google account is made only when the phone has a screen lock".
  - `CHANGELOG.md:16`: "made only on a phone that can encrypt it (one with a screen lock)". This becomes permanent release text at the tag.
  - Spec section 6 callout, `docs/superpowers/specs/2026-12-04-yawta-design.md:217`: "so a phone without a lock screen does not back up to the cloud".
- **The test misses it:** `BackupRulesTest.kt:134-139` "the three sections say the same" compares only the include and exclude lists. `:141-153` checks the attribute only in the Android 12 file.
- **What `disableIfNoEncryptionCapabilities` changes for a user:**
  - On Android 12 and later without a screen lock, there is no cloud copy of the plan, progress or settings. Before this phase there was one.
  - Phone-to-phone transfer is unaffected, and so is Android 11 and earlier.
  - The app never tells the user.
- **Fix A (recommended now):** reword all three places. For example: "On Android 12 and newer the copy in your Google account is made only when the phone has a screen lock; on Android 8 to 11 Android makes it either way (on 9 to 11 encrypted with the screen lock when there is one)."
- **Fix B (as a proposed issue):**
  - In `backup_rules.xml`, give each include `requireFlags="clientSideEncryption"`, plus a second include with `requireFlags="deviceToDeviceTransfer"` so transfers keep working on Android 9 to 11.
  - Check that both values are accepted against the Auto Backup guide and Lint.
  - Assert it in `BackupRulesTest`.
  - Android 8.x ignores the attribute, so the docs still need the 8.x caveat.

### 2. BLOCKING: the Notifications group contradicts itself when only the reminders' channel is off

- **Evidence:** `NotificationsSection.kt:31-40`. When `channelOff` is true, `permission` becomes `reminders.permission`, so the value line reads "Timer alerts and session reminders: Not allowed". The line under it (`settings_notifications_reminders_off`, `strings.xml:164`) says "Timer alerts are not affected."
  - Two adjacent sentences contradict each other, and the first is false for timer alerts.
  - Spec section 8's F-13 callout does not say the value line reads "Not allowed" here.
  - Two tests lock the wrong text in: `SettingsNotificationsTest.kt:117` and `MainActivityRemindersTest.kt:217` both assert that "Not allowed" appears once in this case.
- **Fix:**
  - Add a value string for this case, for example `settings_notifications_timers_only` = "Timer alerts only". Show it when `channelOff`; keep the explanatory line and the reminders' button.
  - Change both tests to assert the new value and that "Not allowed" appears 0 times.
  - `CHANGELOG.md:24` stays true.

### 3. BLOCKING: a restored `FocusMemory` waits forever, so focus and the keyboard can be taken long after the rotation

- **Evidence:** `FocusMemory.kt:37-50`, `TrackedFields.kt:352-354`, `PlanScreen.kt:94`.
  - `restore` is cleared only by `takeRestore(key)` from an input with that key, or by `gained`/`released`.
  - `wanted` is cleared only by Done. Hiding the keyboard with Back, switching day or switching destination all leave it set.
- **Paths:**
  - (a) Edit an input on day D without Done, show day E, rotate, then return to D. That input takes the focus and the keyboard opens.
  - (b) Rotate to landscape when the edited input's lazy row starts below the shorter viewport. No focus at the rotation; the input grabs it when the user later scrolls to it.
  - (c) Process death where the remembered input is on a day other than the one shown after the restart: it grabs the focus when the user opens that day.
  - (d) The keyboard was hidden with Back before the rotation. The restored `requestFocus` opens it again.
- **Docs that claim otherwise:** spec section 8 callout (`...design.md:414`: "showing another day and returning, never takes it") and the `CLAUDE.md:231` gotcha both say the opposite.
- **Why the tests miss it:** `NumberInputAccessTest.edge_showing_another_day...` tests only a live memory, and `typeAndRotate` scrolls to the input after the restore, which is exactly the late-restore path.
- **Fix:**
  - Let a restored memory hand the focus over only in the first frames: add `fun dropRestore() { restore = null }`, and in `PlanScreen` use `LaunchedEffect(focusMemory) { withFrameNanos {}; withFrameNanos {}; focusMemory.dropRestore() }`.
  - Forget `wanted` when the day changes: `LaunchedEffect(state.selected) { if (focusMemory.wanted?.startsWith("${state.selected}/") == false) focusMemory.released() }`.
  - Add the test given under QA claim 3 (red now, green after the fix).
  - Correct the spec callout and the gotcha.

### 4. ADVISORY: `ErrorLine` scrolls the list every time it is composed again, not only when it appears

- **Evidence:** `TrackedFields.kt:311-312` and `:321-331`.
  - `LaunchedEffect(Unit) { requester.bringIntoView() }` runs whenever the line enters composition: after a scroll back to the row, a day switch, or a rotation.
  - A refused text stays after the focus leaves (only Done resets it), and so does "Could not be saved."
  - So scrolling down past such a row pulls the list until the line shows, and with the same mutate priority it can stop a fling.
  - `NumberInputAccessTest.happy_an_input_that_could_not_be_saved...` passes precisely because a plain `performScrollToNode` triggers it.
- **Fix:** bring the line into view only when the input has the focus. Pass `bring = input.focused` to `ErrorLine` and use `LaunchedEffect(Unit) { if (bring) requester.bringIntoView() }`. Add a test: refused text, focus moved to another input, scroll away and back, and the list offset is unchanged.

### 5. ADVISORY: `imePadding` on the whole Scaffold lifts the 80 dp navigation bar and the timer bar above the keyboard

- **Evidence:** `YawtaApp.kt:93-97`.
  - In landscape, with the keyboard up and a timer running, the list keeps only a few dp, so the focused input and its refusal cannot both show.
  - The spec callout records this as intended. The changelog (`CHANGELOG.md:25`) does not mention it.
- **Fix:** pad only the content so the keyboard covers the bars and the list keeps the rest: `Box(Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding).imePadding())`. Alternatively, hide `BottomBars` while `WindowInsets.isImeVisible`. If kept as is, say it in the changelog.

### 6. ADVISORY: on 360 to 391 dp screens (common phone widths) today's day button can start off-screen

- **Evidence:** `WeekStrip.kt:51-66`.
  - 7 x 48 + 6 x 4 = 360 dp, which is more than the roughly 328 dp available on a 360 dp phone.
  - Nothing scrolls the strip to the selected day, so on a Sunday the selected, outlined button is off-screen.
- **Fix:** keep the `ScrollState` and run `LaunchedEffect(state.selected) { scroll.animateScrollTo(index * (cellPx + gapPx)) }`. Do not use `bringIntoView`, which would also scroll the Plan list vertically. Add a test at `w360dp` that the Sunday button is displayed when Sunday is selected.

### 7. ADVISORY: tests that stay green with their feature broken

- **(a) `ContrastTest.kt:61-72`** computes contrast from token constants. It never measures a rendered color, and it never checks that the controls use `muted`.
  - Reverting `ItemControls.kt:84,196,267` and `TrackedFields.kt:408` to `colors.line` keeps `ContrastTest` and `AccessibilityAuditTest` green.
  - Only the Material `outline` mapping (`Theme.kt`) is caught, at `:88-89`.
  - **Fix:** a pixel test in the style of `PlanScreenTest`'s frame test. `captureToImage()` the empty set circle and a step button, read the border pixel against the card pixel, and require at least 3 to 1.
- **(b) `NavigationLabelsTest.kt:66-84`** asserts `lineCount == 1`, which `maxLines = 1` (`YawtaApp.kt:168`) guarantees.
  - With `autoSize` removed, "Settings" is clipped and the test stays green; only `AccessibilityAuditTest`'s overflow check catches it.
  - **Fix:** also assert `!laid.didExceedMaxLines && !laid.hasVisualOverflow`.
- **(c) `NumberInputTest.kt:104-107` and `:144-157`** use `boundsInWindow`, which is clipped to the parent.
  - With `imePadding`, every node in the list ends above the keyboard, and `assertIsDisplayed` accepts a refusal that is only partly visible at the list's edge.
  - So the test proves `imePadding`, not that the refusal is whole on screen.
  - **Fix:** compare the unclipped bottom (`positionInWindow.y + size.height`) with the list node's `boundsInWindow.bottom`.
- **(d) `AccessibilityAuditTest.kt:39` and `:82-112`** measure real layout sizes, semantics and text layout, but with gaps:
  - Only the first state of each screen is audited: no dialogs, no timer bar, no "Not allowed" branch, no error lines.
  - Nothing shows that the 3000 dp window composes every lazy row at font scale 2.0.
  - `:89` is always satisfied by the four navigation items.
  - **Fix:** per destination, assert the list cannot scroll (`VerticalScrollAxisRange.maxValue == 0f`). Add passes with an import confirmation, a running timer bar, and `NotificationPermission.ASK`.
- **(e) The three scheduler tests** (`ReminderSchedulerTest.kt:284-325`) are honest. Their names describe behaviour, not new Phase 10 work, and the earlier-session test is the control for the due-now test.
  - **Nit:** the KDoc's "(spec section 6, Phase 10: ...)" could say "pins the rule of the 2026-12-16 callout; no Phase 10 code".

### 8. ADVISORY: user guide and About sentences the code does not show

- `docs/user-guide.md:97` and `:106` say "in four files" and "the only copy the app keeps". The app also keeps `plan/active.json.bad` (`PlanStore.kt:76`) and `datastore/reset` (`AppContainer.kt:183`).
- `:108`, "The notification permission is not part of a backup", is unverified and likely wrong: Android's permission controller backs up runtime permission grants and applies them when the app is installed again. **Fix:** say "after a restore, Settings, Notifications says whether it is allowed".
- `:108`, "a phone-to-phone transfer copies them to the new phone": yawta is sideloaded, and a transfer installs apps from Google Play. MT-006 step 2 (`MT-006-backup-and-restore.md:19-21`) expects "yawta is installed on phone B" after setup from backup, which a sideloaded app will not be. **Fix:** rephrase both; step 2 becomes "install the APK on phone B, then check that the data was restored".
- Missing sentence: after a restore on a new phone, reminders start only once the app has been opened. A newly installed app is in the stopped state and gets no boot broadcast.
- `:27-28` reads as if `end`, `unit`, `start` and `step` were always given. The schema requires only `start` in `session` and `key`/`label` in `trackField`. Add "optionally".
- About (`strings.xml:170`), "the one way they leave it is Android's own backup, if you have it on": a phone-to-phone transfer is a second way, and it does not depend on that switch. **Fix:** "Android's own backup and phone-to-phone transfer".

### 9. ADVISORY: the README still describes the old Settings layout

- `README.md:23`: "Settings, Timers says whether the alerts are allowed and has a button...".
- `README.md:29`: "Settings, Reminders has ... whether notifications are allowed".
- Both should now say Settings, Notifications.

### 10. ADVISORY: `[0.8.0]` notes (permanent once tagged)

Besides the false sentence at `CHANGELOG.md:16` (finding 1):
- `:20`, "every control of the four screens ... every text and control colour meets its contrast ratio", overstates the tests (finding 7). Suggest "each screen as it first shows" and "the theme's colour pairs".
- `:18`, "nothing else came back": `scripts/mt-backup.sh:244` lets `profileInstalled` through. Either show where it comes from (QA claim 6) or drop the clause.
- `:25` says nothing about the bars sitting above the keyboard (finding 5).
- `:27` says nothing about the typeface and weight change of the navigation labels.
- `:11`, "A backup now keeps your plan, ...": it kept them before too. What changed is what is left out.

### 11. ADVISORY: `TESTING.md` contradicts the 2026-12-17 waiver

- `TESTING.md:81-88` still says MT-001 and MT-003 run on the phone "at the latest in Phase 10, which parks", and "Until Phase 10, an empty `.results` file ... does not stop a tag".
- Neither MT-001's nor MT-003's results file has a `runner=human` line, so as written the text can be read to refuse the v0.8.0 tag.
- Spec section 13.1's callout of 2026-12-17 waives both phone runs and makes Phase 10 unattended. **Fix:** rewrite these lines to match the waiver.
- Separately, `TESTING.md:97` should name `mt:backup` in the list of runs that hold the shared lock.

### 12. ADVISORY (low): small inaccuracies

- `FocusMemory.kt:58`: the default of `compositionLocalOf { FocusMemory() }` is created once and shared by every composition without a provider. It is a hidden global instance, not "one made on the spot". Harmless today, because `restore` is never set on it. **Fix:** `staticCompositionLocalOf<FocusMemory?> { null }` with `memory?.` calls.
- `model.c4:61`: `ui -> planStore` says "sets an unreadable one aside". The import flow now also reads `PlanStore.current()`, which never sets a file aside (`ImportFlow.kt:195-201`). Add that to the description.

## Checked and found sound (no finding)

- **Backup paths:**
  - `domain="file"` is `getFilesDir()`.
  - `plan/active.json` and the temporary-file names match `PlanStore.kt:217-221`.
  - `datastore/progress.json`, `datastore/settings.json`, `datastore/timer.json` and `datastore/reset` match `AppContainer.kt:178-183`; `File(filesDir, ...)` is passed to DataStore as `produceFile`.
  - The cloud section, the transfer section and the Android 11 file hold the same lists.
- **`lastReminder` decision:** sound (`ReminderScheduler.kt:141`, `:160`, `:166-167`).
  - A restored `lastReminder` dated after now (another clock or zone): `isAhead` makes it stale, it never equals the latest reminder, the due reminder shows if still timely, and the restored value is overwritten.
  - An older one holds back nothing, and `turnedOn` is false because it is not null, so the due reminder shows.
  - One equal to the latest reminder holds back only that session's reminder, which the other phone handled. The alarm for the next session is still set.
- **`release.yml`:** exactly 15 added lines, no deletions.
  - The guard job runs `release:guard` (usage, git, and the runner's own `gh`) and `changelog:section` (usage).
  - The build job runs `sdk` (curl, unzip and sha256sum from the runner; java for the Android CLI) and `release:build` (java for Gradle and apksigner, plus base64 and sha256sum).
  - The publish job runs only `gh` and `sha256sum`.
  - The gate job is `ci.yml`, unchanged, so it still runs the full gate.
  - By reading, no job lacks a tool. Only a real tag run, or QA claim 8 below, proves the `MISE_TASK_RUN_AUTO_INSTALL` name.
- **`e2e` guard** (`scripts/lib/e2e-device.sh`):
  - It fails closed. The emulator must report boot completed, the `package:android` control must be present, and `dumpsys package` covers other users and data kept after uninstall.
  - Every `adb` call has `</dev/null`, and nothing relies on `set -e` inside the `||` list.
  - A usable booted emulator is still taken; one that is booting now fails the step (documented) instead of being taken.
  - There is no path where the step is skipped or passes with fewer tests; the results check is unchanged.
- **Strings:** no new string has a leading or trailing space, apostrophes are escaped, and there is no hard-coded UI text in `app/src/main/kotlin`.
- **About:** there is no INTERNET permission (the manifest check enforces it), and no `java.net`, URL, `ACTION_VIEW` or outbound share anywhere in `app/src/main`.
- **Plan screen regressions:** a timer tick still composes nothing outside the bar, because the provided `FocusMemory` instance is stable. A focused input keeps its text across a rotation. The focus restore does not conflict with the rule that only Done resets the text: `wanted` is not touched on blur, and the blur during teardown writes back a refused value as before.
- **Architecture model:** matches the code apart from finding 12.

## Claims that need a run (for QA)

1. **Finding 2, already shown:**
   - `mise run gradle -- :app:testDebugUnitTest --tests '*SettingsNotificationsTest*'` passes while asserting "Not allowed" once beside "Timer alerts are not affected."
2. **Finding 7(a) and (b), show the tests do not catch a revert:**
   - (a) Change `colors.muted` to `colors.line` at `ItemControls.kt:84,196,267` and `TrackedFields.kt:408`. Run `mise run gradle -- :app:testDebugUnitTest --tests '*ContrastTest*' --tests '*AccessibilityAuditTest*'`. Expected: green. Then `git checkout -- app/src`.
   - (b) Remove the `autoSize = ...` argument at `YawtaApp.kt:169-174` and run `--tests '*NavigationLabelsTest*'` (expected green), then `--tests '*AccessibilityAuditTest*'` (expected red at font scale 2). Revert.
3. **Finding 3, add this test to `NumberInputAccessTest` and run `--tests '*NumberInputAccessTest*'` (expected red now, green after the fix):**
   ```kotlin
   @Test fun edge_a_rotation_while_another_day_shows_does_not_take_the_focus_when_the_day_comes_back() {
     var current by mutableStateOf(ready()); val tester = StateRestorationTester(compose); lateinit var focus: FocusManager
     tester.setContent { focus = LocalFocusManager.current; YawtaTheme(darkTheme = false) { PlanScreen(current, PlanActions()) } }
     scrollTo("Goblet squat"); type("33"); input().assertIsFocused()
     current = ready().copy(selected = MONDAY); compose.waitForIdle()
     compose.runOnIdle { focus.clearFocus() }; tester.emulateSavedInstanceStateRestore()
     current = ready(); compose.waitForIdle(); scrollTo("Goblet squat")
     input().assertIsNotFocused()
   }
   ```
4. **Findings 3(b), 5 and 6 on the second machine's emulator, debug build installed, `MSYS_NO_PATHCONV=1`, the repository's `adb`:**
   - Setup: `adb shell settings put secure show_ime_with_hard_keyboard 1`, then `adb shell settings put system accelerometer_rotation 0`.
   - Rotation checks:
     - Focus a lower input in portrait and hide the keyboard with Back.
     - Rotate with `adb shell settings put system user_rotation 1`.
     - Check whether the keyboard returns (3d), and whether scrolling to a not-yet-focused input pops it (3b).
   - Bars above the keyboard (finding 5): start a rest timer from the timers plan, focus an input in landscape, then `adb exec-out screencap -p > build/qa/landscape-ime.png`.
   - Week strip (finding 6): `adb shell wm size 1080x2400 && adb shell wm density 480` (360 dp wide), select Sunday, take a screenshot, then `adb shell wm size reset; adb shell wm density reset`.
   - Restore rotation afterwards: `user_rotation 0`, `accelerometer_rotation 1`.
5. **Finding 4 on the same emulator:** type `-` into one input, tap another input, then fling the list past the first input's row. Watch whether the list jumps or the fling stops at its error line.
6. **Backup archive contents (findings 1 and 10):**
   - After `mise run mt:backup -- --no-record`, run `adb shell su 0 tar -tf /data/cache/backup/1/_full/com.infiniteroomlabs.yawta` (or `su 0 ls -R /data/cache/backup` first, since the path may differ by image).
   - Expected: only `_manifest` and the three `f/...` files. Anything else, for example `f/profileInstalled`, means a file no rule names travelled.
   - Optional: repeat the backup after `adb shell settings put secure backup_local_transport_parameters is_encrypted=false`. Expected: no app files, which is what a phone without a lock gets on Android 12 and later.
7. **Finding 7(c):** remove `LaunchedEffect(Unit) { requester.bringIntoView() }` at `TrackedFields.kt:324` and run only `NumberInputTest` on an emulator without the app: `mise run gradle -- :app:connectedDebugAndroidTest -Pandroid.testInstrumentationRunnerArguments.class=com.infiniteroomlabs.yawta.ui.NumberInputTest`. If it stays green, the test does not prove the refusal is whole on screen.
8. **Release jobs, on a Linux machine with empty mise directories:**
   - `export MISE_DATA_DIR=$(mktemp -d) MISE_CACHE_DIR=$(mktemp -d); mise install --locked usage && MISE_TASK_RUN_AUTO_INSTALL=false mise run changelog:section -- 0.8.0 >/dev/null && ls "$MISE_DATA_DIR/installs"` should list only `usage`.
   - Repeat with `mise install --locked usage java` and `MISE_TASK_RUN_AUTO_INSTALL=false mise run sdk -- --accept-licenses --no-emulator`. It should list only `usage` and `java`.
9. **Finding 7(d):** temporarily add, in `AccessibilityAuditTest.audit` for Plan and Settings at font scale 2, `check(compose.onNodeWithTag(PLAN_LIST_TAG).fetchSemanticsNode().config[SemanticsProperties.VerticalScrollAxisRange].maxValue() == 0f)` (and the same with `SETTINGS_LIST_TAG`). If it is red, the audit skipped rows.
10. **TalkBack** (the implementer's open point, part of the QA work order): on each number input, check whether TalkBack reads the typed value or only the field's label and unit, and whether a refusal is announced twice (once from the error state, once from the live region).
11. **Gate:** `mise run check:remote` on the committed HEAD, and `mise run mt:reboot`, since the manifest changed.
