# Phase 6 (tracking) -- QA lane report

Verdict: **NEEDS WORK**

Branch `phase-6/tracking` at `031e31a` (clean tree, draft pull request 8; its head on GitHub is `1557c1f`, whose `check` and `linux` runs are green -- `031e31a` adds only the three lane reports and is not pushed). Written by the QA lane on 2026-12-15. Every statement below is from a command run in this session on this Windows machine, on the desktop JVM (Robolectric) or on an emulator started from the repository's own SDK (API 37, `dalvik.vm.heapgrowthlimit` 192m, `dalvik.vm.heapsize` 576m); no physical device was used. What was not run says so.

The gate is green twice on the clean tree (section "Gate"). The verdict is NEEDS WORK because four findings block: two inputs that make the installed app fail on every start (findings 1 and 2, against "a corrupt store never crash-loops the app"), a touch target 37 dp wide (finding 3), and a rule of F-02 that no test holds (finding 4). Findings 1, 3, and 4 have a tested patch; finding 2 has measurements and one measured option, not a finished fix.

## Gate

| | Run 1 (before any change) | Run 2 (after everything was reverted) |
|---|---|---|
| Command | `mise run check > build/qa6-gate-1.log 2>&1` | `mise run check > build/qa6-gate-2.log 2>&1` |
| Exit code | 0 | 0 |
| Duration | 5 min 7 s (09:30:11Z to 09:35:18Z) | 4 min 41 s (10:29:05Z to 10:33:46Z) |
| Steps | `fmt lint banned test cover build e2e arch`, each green; last line `check.sh: all OK` | the same eight, each green; last line `check.sh: all OK` |
| Unit tests (`app/build/test-results/testDebugUnitTest`, 32 result files) | 399 tests, 0 failures, 0 errors, 0 skipped | 399 tests, 0 failures, 0 errors, 0 skipped |
| Device tests (`TEST-api37.xml`, managed device) | 8 tests, 0 failures, 0 errors, 0 skipped; E2E-03 `edge_a` before `edge_b` | 8 tests, 0 failures, 0 errors, 0 skipped; `edge_a` before `edge_b` |
| Coverage (Kover log lines) | app 98.9672 percent lines, `domain` 98.7465 percent lines; both floors verified (`koverVerifyDebug`, `koverVerifyDomain`) | the same two figures; both floors verified |
| `git status --porcelain` before and after | empty, empty | empty, empty |

Before each run: no other `mise run check` was running and the repository's `adb devices` listed nothing.

Read from the result files, not the exit codes. One thing they showed: in both runs the `test` step took 5 to 6 seconds and Gradle printed `:app:testDebugUnitTest FROM-CACHE` -- the step restored its result files from the build cache and ran no test (finding 12). The 399 tests did run in each gate, once, in the `cover` step (13 tasks executed; 1 min 23 s and 1 min 10 s).

## Findings

### 1. BLOCKING -- a 27-byte store file crashes the installed app on every start (security finding 1: CONFIRMED on the JVM and on the device)

- Where: `app/src/main/kotlin/com/infiniteroomlabs/yawta/data/StoreFiles.kt:124` (the throw), `:71` and `:58` (outside `decoding`), `data/ProgressStore.kt:110` and `data/SettingsStore.kt:62` (only `IOException` becomes the default), `ui/plan/PlanViewModel.kt:143-150`.
- Input: `{"version":1000e2147483647}` (27 bytes) as `files/datastore/progress.json` or `files/datastore/settings.json`.
- JVM (temporary Robolectric test, `build/qa6/Qa6StoreProbeTest.kt`, tests `raging_qa6_b1...` and `raging_qa6_b2...`; `mise run gradle -- :app:testDebugUnitTest --tests '*Qa6StoreProbeTest'`, log `build/qa6/b-before.log`). Expected by the spec: a reset and the one-shot message. Observed: `java.lang.ArithmeticException: Overflow` at `StoreFiles.wholeNumber(StoreFiles.kt:124)` <- `rootOf(StoreFiles.kt:71)` <- `read(StoreFiles.kt:58)` <- `ProgressSerializer.readFrom(ProgressStore.kt:163)` (and `SettingsSerializer.readFrom(SettingsStore.kt:109)`); no reset.
- Device (debug build of HEAD, file planted with `adb push` and `run-as`, `am start` twice, events and crash buffers of logcat; saved in `build/qa6/b-device-progress-crash.log`). `progress.json`: `am_crash ... java.lang.ArithmeticException,Overflow,BigDecimal.java,4542` on the first start and again on the second (two process ids), `FATAL EXCEPTION: main`, the file still 27 bytes afterwards. `settings.json`: the same, twice. Only clearing the app's storage ends it.
- The same number as a count (`{"version":1,"plans":{"sample-week":{"<today>":{"items":{"<id>":1000e2147483647,"<id>":1,"<id>":1}}}}}`): no crash, but the whole progress file is reset (JVM: `counts={} pending=true`; device: the file became `{"version":1,"plans":{}}`), where spec section 6 says such an entry is dropped or clamped one by one. A sets choice written that way resets the whole settings file the same way (JVM: `choices={} pending=true`).
- Fix tried: `build/qa6/patches/b-storefiles-exponent-and-decoding.diff` (section "Fixes tried"). With it the four probe tests go from red to green, and on the device both files give a start that survives, the file replaced by the default, and "Saved data was unreadable and has been reset" shown once (not on the second start, no `am_crash`); on the JVM the count reads as 10 with the day's other counts kept and nothing reset (`counts={goblet-squat=10, walk-10=1} pending=false`), and on the device the file with such a count is left as it is, with no message.

### 2. BLOCKING -- an 8 MiB progress file exhausts the heap and crashes the app on every start, also when every entry in it is valid (security finding 2: CONFIRMED, and wider than reported)

- Where: `data/StoreFiles.kt:43` (`MAX_BYTES`, 8 MiB), `:62-71` (the whole file becomes a `String`, then a JSON tree), `data/ProgressStore.kt:162-175` (then the stored map). Nothing bounds the number of values.
- Device, debug build of HEAD, heap growth limit 192 MB. Files generated under `build/qa6/files/`, each exactly 8388608 bytes:

| File as `progress.json` | Result | Largest heap seen in the GC lines |
|---|---|---|
| `dense-array.json`: `{"version":1,"x":[0,0,...]}`, 4194294 elements | `OutOfMemoryError` 30 s after launch, `am_crash`; second start the same after 31 s; file still there. A crash loop. | 191 MB of 192 MB |
| `dense-items-short-ones.json`: one day of `sample-week`-shaped data, 932061 items with four-character ids, each count 1 -- every key and value passes the store's own rules | `OutOfMemoryError` 66 s after launch (`LinkedHashMap.newNode` under `MapsKt.putAll`), `am_crash`; file still there. A crash loop. | 191 MB of 192 MB |
| `dense-items-short.json`: the same with every count 0 (dropped on read) | survives, plan shown after 66 s | 175 MB of 188 MB |
| `dense-items.json`: 708305 items, ids up to seven characters, count 0 | survives, plan shown after 50 s | 130 MB of 142 MB |
| `valid-limit.json`: 55187 days of the sample plan, every item done (the shape the implementer measured) | survives, plan shown after 44 s and 46 s (two starts) | 112 MB of 136 MB |

- A start with no store files showed the plan in 3.4 s in the same emulator session; the screen is polled with `uiautomator dump`, so each time is good to about 4 s.
- Two facts for the fix round. First, the first crash's fatal exception was raised on the main thread inside Compose's frame callback (`SnapshotStateObserver.sendNotifications`), not in the store's read: the read had filled the heap and another thread paid. Catching `OutOfMemoryError` around the read would not have saved that start. Second, the security lane's proposed bound (refuse more than 2 million JSON values) stops the array but not the second file: 932061 values, each a valid entry. A member costs about 185 bytes of heap here (the name in the shape scan's set, the tree's map entry, the literal), so a bound on values has to be near 250000 to keep the peak under a third of this heap, and a valid file at the size limit already holds about 550000.
- One option measured, not recommended over the others: a debug build with `MAX_BYTES = 2 * 1024 * 1024` (nothing else changed; `ProgressStoreTest` and `SettingsStoreTest` green with it). The densest valid-shape file of that size (233010 items, count 1) survives at 56 MB of 69 MB, the array of that size at 63 MB of 87 MB, and `valid-limit.json` is reset with the one-shot message. That trades the crash loop for the limit the implementer kept at 8 MiB so a long-used file is never reset (spec section 6, line 177): a decision for the lead. The alternatives are a value bound sized from the numbers above or a streaming read that never builds the tree. Whatever is chosen needs its test on the device, with the second file of the table.
- Starts in that session were slower overall (10.6 s with no store files), so its times are not comparable with the table: 32 s for the 2 MiB items file, 22 s for the 2 MiB array. A hostile file under any limit still holds every start at "Loading the plan" for tens of seconds, with Settings (import, restore) not reachable meanwhile.

### 3. BLOCKING -- a one-character sets choice is 37 dp wide (code-review finding 1: CONFIRMED)

- Where: `ui/plan/ItemControls.kt:80` (`heightIn(min = MIN_TARGET)`, no minimum width).
- Plant: `.assertHeightIsAtLeast(48.dp).assertWidthIsAtLeast(48.dp)` on `hasText("3") and isSelectable()` in `PlanScreenTest.happy_the_plan_screen_shows_the_header_the_today_card_and_the_day_plan` (`PlanScreenTest.kt:115`). Expected by F-18 and the spec callout at line 104 ("at least 48 dp in both directions"): pass. Observed: `AssertionError: Actual width is 37.0.dp, expected at least 48.0.dp` (`build/qa6/c1-before.log`).
- Fix tried: `defaultMinSize(minWidth = MIN_TARGET, minHeight = MIN_TARGET)` in place of the `heightIn`; the assertion passes, and all 17 `ui` test classes (201 tests, both font scale 2.0 tests included), `ktlintCheck`, and `detekt` are green (`build/qa6/c1-after.log`). Patch: `build/qa6/patches/c1-sets-choice-min-width.diff`.
- The implementer report's "at least 48 dp ... by test" (deliverable 5) is refuted for the width of the sets choices.

### 4. BLOCKING -- no test fails when the selection is not reset on a new date inside the same week (code-review finding 2: CONFIRMED)

- Where: `ui/plan/PlanViewModel.kt:208` (`selection.value = null`).
- Mutation: that line deleted, `mise run gradle -- :app:testDebugUnitTest` (every unit test). Expected if the rule were held: red. Observed: `BUILD SUCCESSFUL`, 399 tests, 0 failures (`build/qa6/c2-line-deleted.log`).
- The missing test, written and run: `edge_a_new_date_in_the_same_week_resets_a_selected_day_to_today` in `PlanViewModelTest` (select Friday 2026-12-18, clock to 2026-12-17T00:00:00Z, `refreshToday()`, expect Thursday selected). Without the line: `the selection resets to today (F-02) expected:<2026-12-17> but was:<2026-12-18>`. With the line: green, 30 of 30, `ktlintCheck` green. Patch: `build/qa6/patches/c2-selection-reset-test.diff`.
- The behaviour itself is right on the device today: with Friday selected, a zone change from Monday to Tuesday while the app was in the background showed "Today's plan" on return (section "Also checked on the device").

### 5. ADVISORY -- after one read error the screen stops following the store, while taps still change it (security finding 4, code-review finding 3: CONFIRMED)

- Where: `data/ProgressStore.kt:110`, `data/SettingsStore.kt:62` (`catch` emits the default and the flow ends).
- Store level (`Qa6StoreProbeTest.sad_qa6_e7...`): a directory at the file's path, a collector started, the directory removed, one `updateCount`. Observed on HEAD: the write returns 1 and the file holds `{"goblet-squat":1}`, the collector has completed (`active=false completed=true seen=1`) and never sees it. View model level (temporary `PlanViewModelTest.sad_after_a_read_error_that_goes_away_the_screen_follows_the_store_again`): times out with the state still showing no progress (`build/qa6/e7-before.log`).
- A directory that stays (code-review "for QA" 3): Robolectric -- read gives `StoredProgress()`, `resets.pending` false, `updateCount` throws `IOException: Inoperable file`; through the view model -- `Ready`, no message, a tap changes nothing and throws nothing. Device -- directory made with `run-as mkdir` before launch: the plan shows, "0 of 4 done", a tap on "Mark done" leaves "0 of 4 done", no `am_crash`, no message. All as the spec bullet says.
- Fix tried: the `retryWhen` form in both stores (emit the default, wait `READ_RETRY_MS` = 1 s, read again). Both tests above go green; `ProgressStoreTest`, `SettingsStoreTest`, `PlanViewModelTest` (31 with the two new tests), `YawtaAppTest`, both `MainActivity` test classes, `DayRolloverTest`, `ktlintCheck`, and `detekt` are green (`build/qa6/e7-after2.log`). Patch: `build/qa6/patches/e7-stores-read-again-after-io-error.diff`. A trap the first try hit: the wait runs on the collector's dispatcher, which for the view model is the main looper, and Robolectric's clock stands still, so the view model test has to move the looper (`idleFor`) past the wait; without that it fails although the store is right (`build/qa6/e7-after.log`). With a failure that stays, this form reads the file once a second for as long as the screen lives.

### 6. ADVISORY -- one tap takes a file just under the limit past it, and the next start resets all progress (security finding 3: CONFIRMED on the device)

- Where: `data/ProgressStore.kt:177-186`, `data/StoreFiles.kt:84-90` (no size check on a write), `data/ProgressStore.kt:196` (`values` kept unvalidated).
- Device: `near-limit-values.json`, 8388602 bytes, valid, padded with one `values` object. After one tap on "Mark done" the file is 8388639 bytes; on the next start the screen shows "Saved data was unreadable and has been reset" and the file is `{"version":1,"plans":{}}` (24 bytes).
- Not tried: the lane's fix (refuse a write that would exceed the limit; validate `values` on read).

### 7. ADVISORY -- a valid file at the size limit holds the start for about 44 seconds here, not 15.3 (implementer claim and spec section 6, line 177: REFUTED as a start time on this run)

- `valid-limit.json` (55187 days; the implementer's file had 51149): launch to the plan's name 43.7 s and 46.1 s, against 3.4 s with no file, good to about 4 s. The implementer measured the store's read alone through a probe; this is what the user waits for. The heap reached 112 MB of the 192 MB limit, so "it never fails" in the spec holds on this emulator with 80 MB to spare and is not established for a device with a smaller limit. The implementer's own caveat ("one run of a debug build on the emulator") stands; the spec sentence should carry the start time and the heap figure, or say what it measured.

### 8. ADVISORY -- the `e2e` rule "every @Test ran" does not see a device test written in Java (code-review finding 5: all four plants run)

- Where: `scripts/check.sh:221` (`find ... -name '*.kt'`).
- Each plant was run with `mise run check -- e2e` on an emulator named in `E2E_DEVICE_SERIAL` and reverted (`build/qa6/e4-a.log` to `e4-d.log`):

| Plant | Expected | Observed |
|---|---|---|
| (a) `notClass=...ProcessDeathTest#edge_b...` in `gradle.properties` | red, naming the test | `BUILD SUCCESSFUL`, older rule green, then "these instrumented tests did not run and pass on every device: ...ProcessDeathTest#edge_b_a_second_run_after_the_process_was_killed_shows_the_set"; exit 1 |
| (b) `@org.junit.Ignore` on `TrackingTest`'s test | red | `BUILD SUCCESSFUL`, then "no instrumented test ran, or one was skipped"; exit 1 |
| (c) a failing assertion in `ProcessDeathTest.edge_a` | red, failure printed | `BUILD FAILED`; both halves printed with message and line (`qa6 plant` at `ProcessDeathTest.kt:63`, "the first half of E2E-03 did not run before this one" at `:80`); exit 1 |
| (d) a Java `@Test` class under `app/src/androidTest/java` that fails if it runs, removed with `notClass` | the hole: green | `BUILD SUCCESSFUL`, "every instrumented test in app/src/androidTest ran and passed (8 tests)"; the result file holds 8 test cases and none of the Java class; the only failure printed was the dirty tree |

- The order of the two E2E-03 halves: `edge_a` before `edge_b` in every run that ran both -- gate run 1, the named-emulator run of finding 9, and gate run 2 (three result files read). No flip seen.

### 9. ADVISORY -- the orchestrator's two APKs do not stay on a device named in `E2E_DEVICE_SERIAL`; the spec says they do (security finding 5, implementer open point, spec section 11 line 433: REFUTED)

- Run: an emulator with the app installed, named in `E2E_DEVICE_SERIAL`, `mise run check -- e2e` (exit 0, 8 tests, `build/qa6/d5-e2e.log`). `pm list packages androidx.test` before: nothing. After: nothing, and the app and its test package are gone too. The device's log shows the Android Gradle plugin asking for it: `cmd package uninstall` of `com.infiniteroomlabs.yawta`, `com.infiniteroomlabs.yawta.test`, `androidx.test.orchestrator`, and `androidx.test.services`, in that order, after the last test. `pm list packages` was empty of all four again after the last plant's run.
- While the run lasts, `androidx.test.services` holds, granted (`dumpsys package` taken during a run, `build/qa6/d5-test-services-dumpsys.txt`): `READ_EXTERNAL_STORAGE`, `WRITE_EXTERNAL_STORAGE`, the three `READ_MEDIA_*` permissions, `READ_MEDIA_VISUAL_USER_SELECTED`, `POST_NOTIFICATIONS`, `ACCESS_LOCAL_NETWORK`, `INTERNET`, `ACCESS_NETWORK_STATE`, `QUERY_ALL_PACKAGES`, `FOREGROUND_SERVICE`, `INTERACT_ACROSS_USERS`. `MANAGE_EXTERNAL_STORAGE` is requested and not shown as granted, and `appops get` lists no entry for it. The runtime ones are granted when the plugin installs the APK. So the exposure on a named phone is for the minutes of the run, not afterwards.
- The plugin also runs `settings put global verifier_verify_adb_installs 0` on the device before it installs, and nothing in the log sets it back. On this emulator the value was already 0 on a fresh boot of the snapshot, so whether it changes a phone's setting was not established; it belongs in the sentence the step prints before it uses a named device.
- Pinned versions' manifests, from the Gradle cache with the SDK's `aapt2 dump badging`: `orchestrator-1.6.1.apk` requests `READ_EXTERNAL_STORAGE`, `WRITE_EXTERNAL_STORAGE`, `INTERNET`, `ACCESS_CONTENT_PROVIDERS_EXTERNALLY`, `QUERY_ALL_PACKAGES`; `test-services-1.6.0.apk` requests `INTERACT_ACROSS_USERS`, `ACCESS_CONTENT_PROVIDERS_EXTERNALLY`, `READ_EXTERNAL_STORAGE`, `WRITE_EXTERNAL_STORAGE`, `MANAGE_EXTERNAL_STORAGE`, `FOREGROUND_SERVICE`, `INTERNET`, `ACCESS_NETWORK_STATE`, `QUERY_ALL_PACKAGES`; both target API 30.
- Neither APK reaches the app: the debug and the release APK of gate run 1 hold no entry and no dex string for `androidx/test` or the orchestrator, and no `libdatastore_shared_counter.so` (the only native library is `libandroidx.graphics.path.so`, four ABIs).
- Action: correct the callout at spec line 433 and the open point; the lane's proposed removal code in `scripts/check.sh` is not needed.

### 10. ADVISORY -- the lost-tap window is about 100 ms on the emulator for the first tap of a process (implementer claim: CONFIRMED and measured)

- Device, twelve rounds: start, `input tap` on "Mark done" (it returns when the app has handled the touch), wait, `kill -9` of the app's process, read the file. Killed 0 s (three rounds), 0.02 s (two), 0.05 s (two), and 0.1 s (one of two) after the tap returned: the file was unchanged, and in all but the very first round a `progress.json.tmp` was left. Killed 0.1 s (the other round), 0.2 s, 0.3 s, 0.5 s after: written. Each round is the first write of a new process, the slowest case.
- The file was whole JSON after every kill, also in five rounds of a kill or an `am force-stop` during twelve rapid taps (three and two), and a left-over `progress.json.tmp` did not stop the next start (`am_crash` count 0). This is the window spec section 6 documents; nothing to fix in this phase.

### 11. ADVISORY -- `ProgressStoreTest.corner_a_write_finishes_even_when_its_caller_is_cancelled` failed once and was not reproduced

- Seen once, in the run that had the finding 1 patch applied (`build/qa6/b-after.log`): `NoSuchElementException: Expected at least one element matching the predicate` at `ProgressStoreTest.kt:264`, which can only happen when the store's flow ends, and it ends only after an `IOException` on a read (finding 5's `catch`). The patch does not touch that path.
- Not reproduced: six runs of the three store test classes with `--rerun` on HEAD, and the test's body 200 times in one test on HEAD (`outcomes={ok=200}`). Three runs with the store-scope write removed failed differently (`TimeoutCancellationException`, finding 13), so this is not that.
- Cause not established. The spec records that on Windows a read right after a write can find the file missing or locked; if that is it, this test can fail the gate on this machine now and then, CI on Linux would not show it, and the `retryWhen` form of finding 5 would remove it. One failure, in the first of about a dozen runs of the class in this session, is all the evidence there is.

### 12. ADVISORY -- the gate's `test` step can pass without running a test

- Gate run 1, `== test ==`: `BUILD SUCCESSFUL in 5s`, `34 actionable tasks: 1 from cache, 33 up-to-date`, and the 32 result files were written at that second: restored from the Gradle build cache, which an earlier run on this machine filled for the same inputs. Gate run 2 printed `> Task :app:testDebugUnitTest FROM-CACHE` (6 s). The `e2e` step passes `--rerun` for this reason (`scripts/check.sh:337-339`); `run_test` (`:147-150`) does not. The tests still ran in that gate, in `cover`. It is the Phase 2 lesson in a milder form: the cache key covers the inputs Gradle knows, and the Lint gotcha in `CLAUDE.md` is one input it did not know. `--rerun` on `:app:testDebugUnitTest` would cost about a minute. Not tried.

### 13. ADVISORY -- which protections have a test that fails without them (the Phase 5 lesson, sampled)

Each row is one temporary edit, the named tests, and a revert.

| Protection removed | Expected | Observed |
|---|---|---|
| `resets.raise()` in the corruption handler (in the shared function of simplification finding 2) | red | 6 red: three random-bytes tests (`ProgressStoreTest`, `SettingsStoreTest`, `PlanViewModelTest`), the unreadable-shapes test, the over-the-limit test, the other-version test |
| `scope.async { ... }.await()` in `DataStoreProgressStore.updateCount` (code-review "for QA" 5) | `corner_a_write_finishes_even_when_its_caller_is_cancelled` red | red in 3 of 3 runs (`TimeoutCancellationException`) |
| `IgnoreObscuredTouches()` in the restore dialog (`ImportDialogs.kt:167`) | red | `ImportDialogsTest.raging_the_restore_question_does_not_take_a_tap_another_window_covers` red: a behaviour test, it sends the covered tap |
| `Tracking.clamp` on a count read from the file (`ProgressStore.kt:193`) | red | 2 red in `ProgressStoreTest` (the -5 and 2147483647 test, the odd-numbers test) |
| `JsonShapeScan` before the parser (`StoreFiles.kt:68`) | red | `raging_a_file_the_store_cannot_read_resets_it_and_the_store_still_works` red |
| `selection.value = null` (`PlanViewModel.kt:208`) | red | green: finding 4 |
| `if (intent.action in ACTIONS)` in the receiver (`DateChangeObserver.kt:35`) | red if the test meant the guard | green: `DateChangeObserverTest.sad_another_broadcast_reads_nothing` cannot fail on it (code-review finding 6); the intent filter is the protection, and on the device it holds (section "Also checked on the device") |

So "each protection's test fails without the protection" holds for five of seven sampled; the two that do not are finding 4 and a guard that can never be false.

## Also checked on the device, and found as claimed

- Day rollover (code-review "for QA" 6): with the app visible, `cmd alarm set-timezone Pacific/Pago_Pago` moved "Today is Tuesday" and "Tuesday, Walk, today" to Monday within the 1.5 s before the next look; with the app in the background, setting the zone back showed Tuesday on return, and a selected Friday was back at today. Zone restored to its value before (the host's).
- Spoofed broadcasts (security check 8): `am broadcast -a` for `TIME_TICK`, `TIME_SET`, `TIMEZONE_CHANGED`, and `DATE_CHANGED` with `-p` the app: each `SecurityException: Permission Denial: not allowed to send broadcast`. A custom action to the package: `Broadcast completed: result=0`, same process id, screen unchanged. `dumpsys activity broadcasts` lists one receiver of the app with exactly the four actions.
- A debug build with the finding 1 patch, and the 2 MiB build of finding 2, each installed over the other with `adb install -r` and started without trouble.

## Lane claims

| # | Claim (lane) | Result | Evidence |
|---|---|---|---|
| 1 | A `version` with a huge exponent crashes every start (security 1) | confirmed | finding 1 |
| 2 | The same number as a count resets all progress instead of one entry (security 1) | confirmed | finding 1 |
| 3 | The proposed fix (bound the exponent, `rootOf` inside `decoding`) works (security 1) | confirmed | finding 1, patch |
| 4 | A dense 8 MiB file may exhaust the heap (security 2, INFERRED) | confirmed; a valid-shape file does it too | finding 2 |
| 5 | A bound of 2 million values would turn it into a reset (security 2) | refuted for the valid-shape file (932061 values) | finding 2 |
| 6 | Dense unique members are slow rather than fatal (security 2) | confirmed with count 0 (50 s, 66 s); fatal with count 1 | finding 2 |
| 7 | A file just under the limit grows past it and all progress is reset (security 3, implementer open point) | confirmed | finding 6 |
| 8 | After one I/O error the screen stops following the store (security 4, code-review 3) | confirmed | finding 5 |
| 9 | The `retryWhen` form fixes it (code-review 3) | confirmed, with the looper-clock trap | finding 5, patch |
| 10 | The orchestrator's APKs stay on a named device (security 5, implementer, spec line 433; INFERRED) | refuted | finding 9 |
| 11 | Neither utility APK nor the DataStore native library is in an app APK (security, check 6) | confirmed | finding 9 |
| 12 | A kill during writes leaves whole JSON; a `.tmp` does not stop a start (security, check 7) | confirmed | finding 10 |
| 13 | Protected broadcasts are refused; a custom action does nothing (security, check 8) | confirmed | "Also checked on the device" |
| 14 | A plan with another plan's id reads its progress (security 6) | not run (by design, read only) | -- |
| 15 | Below API 33 the receiver path never ran (security 7, code-review "for QA" 7) | not run (no older system image installed) | -- |
| 16 | A sets choice is narrower than 48 dp, near 37 dp (code-review 1) | confirmed: 37.0 dp | finding 3 |
| 17 | The unit tests stay green without `selection.value = null` (code-review 2) | confirmed: 399 green | finding 4 |
| 18 | A directory at the store's file: no crash, no progress, no message, a tap changes nothing (code-review 3, "for QA" 3) | confirmed, Robolectric and device | finding 5 |
| 19 | The id pattern is written twice and agrees today (code-review 4) | not run | -- |
| 20 | The `e2e` rule fails closed, with the Java hole (code-review 5) | confirmed, four plants | finding 8 |
| 21 | The two E2E-03 halves run in order (code-review 5, implementer "distrust") | confirmed in every run seen | finding 8 |
| 22 | Without `scope.async` the cancelled-caller test fails (code-review "for QA" 5, implementer) | confirmed, 3 of 3 | finding 13 |
| 23 | A zone change moves the screen at once when visible, on return otherwise (code-review "for QA" 6, implementer) | confirmed | "Also checked on the device" |
| 24 | `sad_another_broadcast_reads_nothing` passes with or without the guard (code-review 6, simplification 18) | confirmed | finding 13 |
| 25 | Simplification 2: one function builds both DataStores, behaviour kept | confirmed: 50 tests, `ktlintCheck`, `detekt` green; 6 red without `resets.raise()` | patch `f2` |
| 26 | Simplification 3: one item lookup helper for tests | confirmed for `TrackingTest` and `PlanViewModelTest` (55 tests, `ktlintCheck`, `detekt` green); `DayProgressTest` left alone -- its lookups are in a day's item list, not the plan's | patch `f3` |
| 27 | Simplification 4: the week computed once in `stateOf` | confirmed: `PlanViewModelTest`, `DayRolloverTest`, `YawtaAppTest` (42 tests), `ktlintCheck`, `detekt` green | patch `f4` |
| 28 | Simplification 1 and 5 to 12 | not run (comments, or optional) | -- |
| 29 | The gate is green on a clean tree: 399 unit, 8 device tests (implementer) | confirmed twice | section "Gate" |
| 30 | Coverage `domain` 98.7 percent lines, app 99.0 percent lines (implementer) | confirmed for lines (98.7465, 98.9672); branch figures not re-read | section "Gate" |
| 31 | Touch targets of at least 48 dp "by test" (implementer, deliverable 5) | refuted for the sets choices' width | finding 3 |
| 32 | A valid 8 MiB file reads in 15.3 s and "never fails" (implementer, spec line 177) | refuted as a start time (44 s here); "never fails" holds here with 112 MB of 192 MB used | finding 7 |
| 33 | A tap can be lost when the process dies right after it (implementer) | confirmed, about 100 ms | finding 10 |
| 34 | The `e2e` rule bites on the `notClass` plant (implementer, deliverable 11) | confirmed | finding 8 |
| 35 | Each protection's test fails without the protection (lead's question) | 5 of 7 sampled | finding 13 |
| 36 | No post-2.0 Kotlin syntax (implementer, code-review) | not run | -- |
| 37 | "Nothing by color alone" (implementer "distrust") | not run (no color-vision simulation, no TalkBack) | -- |
| 38 | Dependency metadata, advisories, leaks (security, code-review) | not run (read-only work of those lanes) | -- |

## Deliverables of `GOAL.md` (Phase 6)

| Deliverable | Result | Evidence |
|---|---|---|
| `domain.progress` rules | met | gate; two throwaway tests with ten tap-rule rows, clamps, rests, and toggles derived by hand from F-07, F-08, and section 6 all matched (removed) |
| Progress and settings stores | NOT met: "never crash-loops the app" | findings 1 and 2; the rest (shape, clamp, reset and message, two instances) holds by the gate and by finding 13 |
| Interactive Plan screen, survives recreation and process death | met | E2E-02, E2E-03 in both gate runs; taps on the device in findings 5, 6, 10 |
| Day rollover | met; one rule without a test | "Also checked on the device"; finding 4 |
| Accessibility for what the phase adds | NOT met: a sets choice is 37 dp wide | finding 3; font scale 2.0 tests green, also with the fix |
| Carried from the Phase 5 gate | met by the gate's tests; the restore dialog's covered-tap test sampled and it bites | finding 13 |
| Tests, E2E-02 and E2E-03, the step fails when either half did not run | met | section "Gate", finding 8 |
| Post-2.0 Kotlin syntax check | not run by this lane | -- |
| Architecture | met as far as the gate goes (`arch` green twice) | section "Gate" |
| Version, changelog, docs | three spec sentences are wrong: line 104 (48 dp in both directions), line 177 (15.3 s, "never fails"), line 433 (the APKs stay installed) | findings 3, 7, 9 |
| Acceptance: gate green on this machine and in CI; a set survives a kill on the managed device | met locally twice; CI green on `1557c1f` (read with `gh pr view 8`); E2E-03 passed | section "Gate" |

## Fixes tried

Every patch is a `git diff` of temporary edits, saved under `build/qa6/patches/` (ignored by git) and reverted. `git apply build/qa6/patches/<file>` applies one to `031e31a`.

| Patch | What it changes | What was run with it | What it proved |
|---|---|---|---|
| `b-storefiles-exponent-and-decoding.diff` | `StoreFiles.wholeNumber` reads a number with the plan parser's `JsonNumbers.numberOf` (RFC 8259 only, an exponent of more than six digits never reaches `BigDecimal`); `StoreFiles.read` runs `rootOf` inside `decoding` | the four `raging_qa6_b*` probe tests, `ProgressStoreTest`, `SettingsStoreTest`, `PlanViewModelTest`; `ktlintCheck`, `detekt`, `:app:assembleDebug`; the APK on the emulator | red -> green for both files and both counts; device: start survives, file reset, message once. Stricter than HEAD in one way: a number that is not RFC 8259 (`+5`, `1_000`) is now dropped, where `toBigDecimalOrNull` took some. One store test failed once in the first run with it (finding 11) and not in the rerun of the same classes. It adds no test: the probe file `build/qa6/Qa6StoreProbeTest.kt` has them, to be moved into `ProgressStoreTest` and `SettingsStoreTest` under their own names. |
| `c1-sets-choice-min-width.diff` | `ItemControls.kt:80` to `defaultMinSize(minWidth, minHeight)`; the width and height assertion in `PlanScreenTest` | every `ui` test class, `ktlintCheck`, `detekt` | red (37.0 dp) -> green |
| `c2-selection-reset-test.diff` | one test in `PlanViewModelTest` | `PlanViewModelTest` without and with `PlanViewModel.kt:208`; `ktlintCheck` | red without the line, green with it |
| `e7-stores-read-again-after-io-error.diff` | `retryWhen` in both stores, `StoreFiles.READ_RETRY_MS`; two tests in `PlanViewModelTest` (a directory that stays; a failure that goes away) | the store, view model, and activity test classes named in finding 5; `ktlintCheck`, `detekt` | red -> green for "the screen follows the store again"; the test must move the main looper past the wait. Not run on the device. |
| `f2-one-datastore-function.diff` | `stateDataStore(file, scope, resets, serializer)` at the top level of `StoreFiles.kt`, used by both `create` functions | `ProgressStoreTest`, `SettingsStoreTest`, `PlanViewModelTest`, `ktlintCheck`, `detekt`; then with `resets.raise()` deleted | green; 6 red without the signal, the three random-bytes tests among them. Only the construction was shared, not the lane's two smaller repeats. |
| `f3-one-item-lookup-for-tests.diff` | `Plan.item(id)` beside `PlanFixtures`; used in `TrackingTest` (five lookups to one) and `PlanViewModelTest` | `domain.progress` tests, `PlanViewModelTest`, `ktlintCheck`, `detekt` | green |
| `f4-week-computed-once.diff` | `PlanViewModel.stateOf` builds the state, then checks the selection against its week | `PlanViewModelTest`, `DayRolloverTest`, `YawtaAppTest`, `ktlintCheck`, `detekt` | green |

The patches were made one at a time from a clean tree, so `b`, `e7`, and `f2` overlap in `StoreFiles.kt`, `ProgressStore.kt`, and `SettingsStore.kt`, and `c2` and `e7` both add tests at the same place in `PlanViewModelTest.kt`: apply them one by one and expect to merge by hand. No patch was run through the full gate.

Not a patch: the 2 MiB build of finding 2 (one constant), and the hostile files in `build/qa6/files/` with the lines that made them in this report's finding 2 table.

## Not run, and why

- Security check 4's fix, code-review findings 4, 6, 7, 8 and simplification findings 1 and 5 to 12: reading or optional work; the time went to the device.
- Anything below API 37: the repository's SDK holds one system image.
- A release build on the device: the gate builds it unsigned; every device run here used the debug build, so every time in this report is a debug-build time.
- The time-zone and broadcast checks through TalkBack, and a color-vision simulation.

## State of the machine

- `git status --porcelain`: only `docs/phases/6/reports/qa.md` (this file, not committed). HEAD is `031e31a`, branch `phase-6/tracking`. Nothing was pushed, and nothing on GitHub was changed (one read-only `gh pr view`).
- Tracked files: every temporary edit was reverted with `git checkout`; the temporary test files (`Qa6StoreProbeTest.kt`, `Qa6FidelityTest.kt`, `Qa6JavaHoleTest.java`) were removed by exact path.
- Emulators: two sessions of one emulator, started by this lane from `.android-sdk/emulator` on the managed device's own definition with `-read-only -no-snapshot-save`, so the definition and its boot snapshot are unchanged and everything installed or planted went away with each session. Both were stopped with `adb emu kill` and their processes checked gone by process id. The repository's `adb devices` lists nothing. One process remains from gate run 2's managed device: the emulator's own `emulator -kill <process id> -sleep 600` helper, which `CLAUDE.md` describes and which exits by itself ten minutes after that run (about 10:44Z); the helpers of this lane's own two sessions have already exited.
- Processes not started by this lane and left alone: the Gradle and Kotlin daemons and the adb server that were running before.
- Files created, all under `build/` (ignored): `build/qa6-gate-1.log`, `build/qa6-gate-2.log`, and the directory `build/qa6/` (logs, `patches/`, `files/` with the hostile store files, about 55 MB, the probe test `Qa6StoreProbeTest.kt`, the helper `dev.sh`, the two `dumpsys` captures). The three debug APK copies made for the device (HEAD, the finding 1 patch, the 2 MiB limit) were removed by exact path. `build/qa6/` holds no `.c4` file.
- The signing key, `fnox`, and every `YAWTA_*` value: never touched.
