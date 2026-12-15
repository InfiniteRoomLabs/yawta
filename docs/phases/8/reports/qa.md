# Phase 8 (timers) -- QA lane report

Verdict: **NEEDS WORK**

(Saved by the lead from the QA lane's returned text: the harness did not let the lane write a report file. Nothing below was changed.)

Branch `phase-8/timers` at `ad9e994`, 2026-12-15. There is one BLOCKING finding, reproduced on the device in three forms, with a tested fix. There are thirteen ADVISORY findings, most with a tested patch. Apart from those findings, what I ran of the phase works, and the end alert came in every timing run, at most 1.3 s late.

Main code paths are relative to `app/src/main/kotlin/com/infiniteroomlabs/yawta/`. "Device" is the managed device's definition (API 37, x86_64, debug build) booted read-only from the repository's SDK. "JVM" is the unit suite. No physical device was listed or used.

## The gate

| | Gate 1 (start) | Gate 2 (end, everything reverted) |
|---|---|---|
| Exit code, last line | 0, `check.sh: all OK` | 0, `check.sh: all OK` |
| Duration | 784 s | 793 s |
| `git status --porcelain` before and after | empty, empty | empty, empty |
| Unit tests, from the result files | 671, 0 failed, 0 errors, 0 skipped | 671, 0 failed, 0 errors, 0 skipped |
| Device tests, from the result file | 13, 0 failed, 0 skipped | 13, 0 failed, 0 skipped |

- All eight steps ran both times: `fmt`, `lint`, `banned` (clean), `test`, `cover`, `build`, `e2e`, `arch`.
- App coverage: 98.998 percent of lines (2470 of 2495) and 93.8 percent of branches (1537 of 1639).
- `domain` coverage: 99.24 percent of lines (910 of 917) and 96.9 percent of branches (787 of 812).
- I did not look at CI.

## BLOCKING

### 1. A countdown left by a killed process stays in the shade and counts below zero

- **Where:** `alerts/TimerEngine.kt:72` (the `None` branch) and `:159-164` (`forget`). Code-review 1 and the simplification lane's last note are both confirmed.
- **JVM, HEAD:** two new tests are red with `expected null, but was:<Running(...)>`, and green with the fix. One shows a countdown before `resume()` with an ended timer. The other shows one before `onEndAlarm` and `resume()` over an empty store.
- **Device, HEAD:** each case is a 60-second timer, Home, then `am kill`.

| What the next process finds | How it was arranged | Observed |
|---|---|---|
| The timer ended, its alarm not delivered yet | `timer.json` edited so the end had just passed, then the app opened | no bar, no alarm left; after the original end the shade still reads "QA minute, -00:07, Timer running" |
| Nothing stored; the end alarm starts the process | `timer.json` replaced with `{"version":1}` | no alert, and the countdown stayed past the end |
| Nothing stored; the app is opened before the end | the same | the countdown stayed, also past the end |

- **What was planted:** the process was really killed, and the notification and alarm were the app's own. Only the stored state was planted. It stands for a late inexact alarm (first row) or a failed write (the other two). I did not reproduce the first row without editing the file, because the alarm is exact on API 37.
- **Fix, tested:** cancel the notification in `forget` and on every `None`, not only for the end alarm. The narrower form the reviewers proposed (only when `forEndAlarm`) would miss the third row: by the time the alarm arrives the process is loaded, and `endAlarm` does nothing. On the device with the fix, all three rows end with no notification.
- **`setTimeoutAfter(remaining + 5 s)` as a second guard:** it works on API 37.
  - It removed the countdown with no help from the app, and the finished alert that replaced it was still there 15 seconds later.
  - It does not replace the fix, because the stale countdown shows until the timeout.
  - I ran no older API. From memory, older platforms may keep the first timeout when a notification is updated, which would remove the alert that shares its id. I recommend leaving it out, or checking API 26 to 34 first.

## ADVISORY

### 2. E2E-05 passes when no countdown is ever posted

- **Where:** `app/src/androidTest/kotlin/com/infiniteroomlabs/yawta/ui/TimerTest.kt:104`. Code-review 4 is confirmed.
- With `showRunning` returning at once, today's test passed (1 test, 19.1 s). With the stronger assertion it failed: "the countdown comes before the alert, not: E2E away finished".
- The countdown itself is real; I saw it in the shade. But spec section 17, X-8 cites this test as its proof, so fix it in this phase.

### 3. The finished step decides and cancels in the wrong order, and the hide can be late

- **Where:** `alerts/TimerEngine.kt:134-156`. Code-review 2 and 3.
- **JVM, HEAD:** three new tests are red:
  - With the sound setting's read held open and the app opened meanwhile, the app does not vibrate and posts the alert instead.
  - The end alarm is cancelled while the countdown still shows.
  - The finished state still shows after 60 slept seconds.
- **Device:** the late hide did not reproduce. No bar showed 64 and 66 seconds after the end (screen on and off), nor about 22 seconds after it with the process frozen for 20 of them. The emulator never suspends, so a sleeping phone remains untested. MT-003 step 5 would meet it.
- The fix is green. `TimerEngine` is at detekt's limit: one more function there fails `lint` (`TooManyFunctions`), so the patch is inline.

### 4. The timer file may be as large as the other stores' files

- **Where:** `data/TimerStore.kt:133`. Security finding 1 **stays ADVISORY: no start crashed or ANRed.**
- **Files:** progress holds 620 days of 200 values (1.88 MB). Settings and timer each hold 232900 unique members (2.10 MB).

| Planted | Starts | `OutOfMemoryError` / `am_crash` / `am_anr` | Plan shown after | Highest Dalvik heap sampled |
|---|---|---|---|---|
| progress, settings, timer | 5 | 0 / 0 / 0 | 105 to 139 s | 109 MB allocated, 133 MB size, limit 192 MB |
| progress, settings | 5 | 0 / 0 / 0 | 77 to 107 s | 80 MB allocated, 104 MB size |
| timer only | 5 | 0 / 0 / 0 | 9.5 to 12.2 s | not sampled |
| nothing | 1 | 0 / 0 / 0 | 9.0 s | 5 MB allocated, 9 MB size |

- **Start tap as soon as the plan shows:** the timer began 6.3 to 7.6 s later with the dense timer file, 0.15 s later without it, and 0.14 s later with the fix (two starts).
- **Accuracy:** the heap was polled with `dumpsys meminfo`, so a short peak can be missed, and the polling slows the start. Tap figures are good to about 300 ms.
- **Fix, tested:** the timer store passes its own 4096-byte limit.
  - A 5000-byte file resets with the message. An 80-character label with every character escaped is still read.
  - The hostile row with a 1000000-character label now resets instead of being dropped, so the patch shortens it to 1000.
  - With the fix, three dense files took 95 and 101 s (two starts).
- **Not from this phase:** two valid dense files alone hold the loading screen for over a minute. Worth a row in `docs/progress.md`.

### 5. The manifest check accepts a permission no supported phone gets

- **Where:** `app/build.gradle.kts`, `requestProblem`. Security finding 4.
- `android:maxSdkVersion="22"` on `VIBRATE` passes the check on HEAD and fails it with the fix.
- The second gap is closed elsewhere: `uses-permission-sdk-m` passes the check, but `aapt2` stops the build ("unexpected element"). The patch covers it too.
- With the fix, three other plants are still red: `RECEIVE_BOOT_COMPLETED` requested, `VIBRATE` missing, and a `uses-permission-sdk-23` request.

### 6. The finished alert stays after the app is opened from the launcher

- **Where:** `alerts/TimerEngine.kt:126-131`. Security finding 6 is confirmed on the device. With the fix the alert goes.

### 7. A hidden lock screen says only "yawta"

- **Where:** `alerts/TimerNotices.kt:63-90`. Security finding 3. With a PIN and private content off, the alert shows "yawta" and no text. With private content on, it shows the label.
- With the fix, the hidden form reads "Timer finished". MT-003 step 4 then needs new wording.

### 8. MT-003 step 8 may not be possible as written

- **Where:** `app/src/test/manual/MT-003-timer-alert-on-a-locked-phone.md`, step 8.
- On the API 37 lock screen the running countdown appeared in neither privacy setting, so its Stop action was not reachable there. A phone maker's lock screen may differ. Either allow opening the shade, or drop the lock screen from the step.
- In the open shade the countdown is collapsed, so Stop needs one tap to expand it first.

### 9. The bar keeps ticking while the activity is stopped

- **Where:** `ui/timer/TimerBar.kt:99-104`. Code-review 6 is confirmed: 100 clock reads in 10 s of virtual time with the activity stopped. With `repeatOnLifecycle(STARTED)` there are none, and the time is right on return.

### 10. Two visible activities can both show the permission question

- **Where:** `alerts/NotificationAccess.kt:77-81`. Code-review 11, by reading only; I did not run two activities side by side. The patch lets only the first caller claim the question, with a unit test.

### 11. The system's own buttons are allowed on the notifications

- **Where:** `alerts/TimerNotices.kt:98-102`. Security finding 2. On the device, the label "https://example.com call 555-0100" got no button beyond Stop, in the countdown or the alert.
- The flag is true on HEAD (the new test is red) and false with the fix. It is worth the one line, since another phone's assistant may differ.

### 12. Documentation that is wrong or too strong

- `CHANGELOG.md` and `domain/timer/Timer.kt:131-137` say a timer from an earlier boot is discarded "also when the boot count cannot be read". `TimerTest.corner_a_reboot_the_boot_count_cannot_tell_...` itself shows such a timer resuming. Code-review 9 is confirmed by reading. Fix it before the tag.
- `docs/architecture/model.c4:63` (`yawta.ui -> android`) omits the permission question and the notification settings. Code-review 8 is confirmed by reading.
- Also confirmed: the blank line that splits the changelog's "Added" list, and the two comments that cite the wrong section 17 rows.
- The implementer's `domain` coverage (660 of 669 lines, 97.1 percent of branches) differs from this commit's gate (910 of 917, 96.9 percent).

### 13. Two small test gaps

- `alerts/TimerEngine.kt:150`: replacing `clear(only = timer)` with `clear()` leaves the alerts, timer store, and domain timer tests green. The store's own test covers `only`; nothing covers that the engine passes it.
- `NotificationsDeniedTest.kt:109` sleeps 12 real seconds, against the "no real sleep" line of the QA work order. Waiting until the stored timer is cleared would do.

### 14. A rest can replace a timer started just after it

- **Where:** `ui/plan/PlanViewModel.kt:274-286`, by reading only. The rest starts when the tap's write finishes. If the user taps a set and then an item's Start before that write is done, the rest replaces the later timer. The window is one file write, so it matters mainly with a very large progress file.

## Timing on the device

Lateness is the system's `notification_enqueue` event against the end stored in `timer.json`, both on the time since boot. It does not depend on screen polling. It is good to about 50 ms; small negative values are within that error. Gradle builds ran on the same machine during some runs.

| Case | Alert after the stored end |
|---|---|
| 60 s, in the background | +299 ms |
| 60 s, process killed by `am kill` (a new process id) | +1331 ms |
| Clock set back 1 hour, mid-timer | +20 ms; the countdown then showed 48.5 s against 48.2 s true |
| Clock set forward 1 hour, mid-timer | -1 ms; the countdown then showed 47.7 s against 46.8 s true |
| Forced deep idle, screen off | +27 ms |
| Forced deep idle, process killed | +1293 ms |
| 15 s replaced by 60 s | nothing at the first end; one alarm; +285 ms |
| Two in a row, 10 s then 15 s | -35 ms, -36 ms; two separate alerts |
| `adb install -r` during a timer | +1308 ms; the countdown was gone, the alarm was kept |
| Home with a rotation at once, 5 runs, and Home alone, 5 runs | all 10 alerts, -10 to +11 ms |
| Rotate and screen off at once, 3 runs | all 3 alerts, -7 to +19 ms |

- **Replace:** the second timer was started from the app between two trips to the background, since nothing outside the app can start one.
- **Rotate and Home:** my loop changed the rotation only on every second run, so five of the ten really rotated. Five more traced runs rotated with gaps of 0 to 1.5 s before Home, and each posted its countdown and its alert.
- **Stop from the shade:** the alarm, notification, and stored timer were gone at my first check, about 2 seconds later. After a kill it took 4.6 to 4.9 s (three runs), which includes starting the debug app.
- **Doze:** `dumpsys deviceidle force-idle` with the battery unplugged, state `IDLE`. An earlier attempt was not a Doze (deep idle is off on this image) and is not counted.

## Every lane claim

| Claim | Result |
|---|---|
| Code-review 1, simplification's stale countdown | confirmed, JVM and device |
| Code-review 2 (foreground read early; alarm cancelled early) | confirmed, JVM; not tried on the device |
| Code-review 3 (late hide) | confirmed, JVM; not reproduced on the device |
| Code-review 4 (E2E-05) | confirmed |
| Code-review 5 (one class, fixed order) | confirmed: passes in order; misordered, it fails with its own message |
| Code-review 6 (ticking) | confirmed |
| Code-review 7 (`AppForeground` stays true) | not reproduced for rotate with Home or with screen off: the new activity always started, and the countdown came within about 60 ms of its stop. Split screen not run |
| Code-review 8, 9 | confirmed by reading |
| Code-review 10 (gated first read) | both new cases pass on HEAD: no bug, only missing tests |
| Code-review 11 (two questions) | by reading only |
| Security 1 (memory) | no crash in five starts; the wait for a Start tap is confirmed |
| Security 2 (system buttons) | flag confirmed; no button on this device |
| Security 3 (lock screen) | confirmed |
| Security 4 (`maxSdkVersion`; `sdk-m` tag) | first confirmed; second stopped by `aapt2` |
| Security 5 (transferred timer) | confirmed: a matching one resumes, alerts once, and is cleared. A wrong or missing boot count and an end of 9223372036854775807 show no bar, alarm, or message over two starts each |
| Security 6 (alert stays) | confirmed |
| Security check 4 (shell broadcasts) | safe, but not refused as expected: `am broadcast` reports "completed", yet the timer kept running. `TIME_SET` gives a `SecurityException` |
| Security check 5 (what stays) | force-stop, `pm clear`, and uninstall leave no alarm or notification. "An update keeps them" holds for the alarm, not the countdown |
| Security check 9 (missed alert) | no alert missed |
| Simplification 1, 2, 3, 4, 6, 7, 8, 9, 11, 12, 13 | confirmed green; the plants for 3, 4, and 6 are red |
| Simplification 5, 10 | comments only; applied in the patches |
| Simplification 14 | confirmed: 7 device tests passed with the shared helpers |
| Simplification 15 | confirmed green; with a dispatched start, the three order tests are red |
| Simplification 16 to 23, 24 to 32 | not run (optional, and do not apply) |
| Implementer: receiver check, isolate, start-after-now bite | confirmed, each red when removed. Making the pending intents mutable is red too |
| Implementer: a tick does not recompose the Plan list | confirmed: with a ticking state passed to the list, the count went from 25 to 233 and the test failed |
| Implementer: 666 unit tests | 671 at this commit |
| Device tests twice in a row | confirmed: all 13 passed in both gates, `NotificationsDeniedTest` before `TimerTest` each time |

**By hand:** four taps on one set circle (three of them quick) left the count at 0 and one rest running. "31" typed key by key into a weight field while the bar ticked was stored as 31.0. This used the hardware keyboard; I did not check the soft keyboard with the bar.

## Deliverables

| Deliverable (GOAL.md stage 2) | State |
|---|---|
| `domain.timer`, timer store, item and rest timers, the bar | met |
| `yawta.alerts` | **not met** until finding 1 is fixed |
| Permission flow and Settings | met; the system's question was exercised only by E2E-07 |
| Manifest and its check | met; finding 5 tightens it |
| Tests | met, except that E2E-05 does not prove the countdown (finding 2) |
| MT-003 | written; see finding 8 |
| Architecture, changelog, docs | met, except finding 12 |
| A backgrounded timer posts its alert on the managed device | met |

## Fixes tried

Patches are in `build/qa8/patches/`. Each applies alone to `ad9e994`. "Red" means the patch's own new tests failed without the fix. Each also ran with `ktlintCheck` and `detekt`, except `g4-` and `s6-` (`ktlintCheck` only).

| Patch | What was run | Result |
|---|---|---|
| `all-fixes-combined` | the whole unit suite (685, 0 failed), Lint debug, the manifest check, then findings 1, 4, 6, and 7 on the device | green; holds every `b-` to `h11-` patch below except `e-` |
| `b-stale-countdown` | controller and receiver tests | 2 red, then green |
| `c-timer-file-limit` | store tests | 1 red, then green |
| `d-finish-order-and-hide` | controller and receiver tests | 3 red, then green |
| `e-notification-tests-in-one-class` | 7 device tests | green; the no-countdown and misorder plants fail. Includes simplification 14 |
| `g2-no-system-buttons` | notices tests | 1 red, then green |
| `g3-lock-screen-words` | notices tests, Lint, and the device (in the combined build) | green; no separate red run |
| `g4-manifest-check` | five manifest plants | all five caught |
| `g6-alert-goes-on-foreground` | controller, receiver, and activity tests | 1 red, then green |
| `h6-bar-stops-in-background` | shell, bar, and activity tests | 1 red, then green |
| `h10-gated-store-tests` | controller tests | tests only, green |
| `h11-question-claimed-once` | access and activity tests | green; no separate red run |
| `s1-2-3-9-main-code`, `s4-5-one-read-path`, `s6-one-permission-list`, `s7-8-one-target-one-card`, `s10-13-test-code`, `s15-one-write-path` | the tests the simplification table names | green, with the plants above |

Start from `all-fixes-combined`. On top of it, `e-`, `s4-5`, `s6`, and `s7-8` apply cleanly in that order. These need a hand merge:

- **`s1-2-3-9`:** conflicts in `TimerFakes.kt`. Keep the fake alarm's `onCancel` and drop `schedules`.
- **`s10-13`:** conflicts in `TimerSetup.kt` (with `e-`, which rewrites the same comment) and in `SystemTimerNoticesTest.kt`.
- **`s15`:** conflicts with `s4-5` in `StoreFiles.kt` and the three stores.
- **`b-` and `d-` on their own:** conflict in `TimerEngine.kt`. The combined patch resolves it.

Still open for the fix round:

- The `s` patches were not compiled or tested on top of the combined one; I only checked that they apply.
- `e-` leaves two long comment lines in `TimerSetup.kt`. It tags both tests `edge_a` and `edge_b` to fix their order.
- `e-` does not update `TESTING.md`, `CLAUDE.md`, the changelog, or the spec, which still name `NotificationsDeniedTest`.
- The fix round needs its own full gate.

## Not run

Deep sleep on real hardware, MT-003, any API below 37 (so also the inexact alarm on API 31 and 32), split screen, the soft keyboard with the bar, simplification 16 to 23, and CI.

## State of the machine

- Branch and HEAD are unchanged, and `git status --porcelain` is empty. Every plant and patch was reverted. Nothing was committed or pushed.
- I stopped my emulator with `adb emu kill`, and `adb devices` lists nothing. It ran read-only with no snapshot save, so every setting I changed went with it: the clock, `auto_time`, rotation, a PIN (cleared), lock screen privacy, deep idle, the battery state, and the app with its permission.
- I stopped one background task of my own, a dense-file run whose 20-second window was too short. Its figures are not used.
- Left behind, all mine and ignored by git: `build/qa8/`, `build/qa8-gate-1.log`, `build/qa8-gate-2.log`.
