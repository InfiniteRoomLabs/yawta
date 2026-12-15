# Phase 8 (timers) -- security lane report

Verdict: **PASS** (no finding is established as blocking; finding 1 becomes BLOCKING if QA check 1 ends any start in `OutOfMemoryError` or an ANR)

Branch `phase-8/timers` at `4f28609`, draft pull request 10, `git diff main...phase-8/timers`. Read-only lane: nothing was built, run, or changed. Evidence is the tree, `git`, read-only `gh`, the merged manifests an earlier gate run left under `app/build/`, and three public Android documentation pages. CI's `check` and `Dependency metadata` runs are green on `4f28609`. What I could not establish by reading is marked INFERRED or NOT RUN and has a check at the end.

Paths below are relative to `app/src/main/kotlin/com/infiniteroomlabs/yawta/` unless they start with another directory.

## Findings

### 1. ADVISORY (BLOCKING if QA check 1 crashes or ANRs) -- the timer file may be 2 MiB and 250000 values, a third such tree at the same start

- Where: `data/TimerStore.kt:133` (`StoreFiles.read(input)`), `data/StoreFiles.kt:54` and `:63` (the limits), `ui/MainActivity.kt` `onCreate` (`timers.resume()`), `ui/plan/PlanViewModel.kt` (`state` collects the progress and settings stores eagerly).
- Attack: a restored backup or device transfer (D-6) delivers `progress.json`, `settings.json`, and `timer.json`, each valid and each dense up to the limits. Members the timer store does not know are still parsed.
- Evidence: the three reads run in parallel on `Dispatchers.IO` at every start. Spec section 6 puts a tree at the value bound at about 46 MB and records 101 MB of a 192 MB heap with the densest values file alone. Two more trees of about 46 MB give an estimated peak near the limit. `OutOfMemoryError` is neither a `RuntimeException` (`StoreFiles.decoding`) nor an `IOException` (the stores' retry), so it would end every start: the Phase 6 failure again. INFERRED from those figures, not measured; the peaks may not coincide. Before this phase the same attack had two files, not three.
- Second effect, established by reading: every timer operation waits behind the first read (`alerts/TimerEngine.kt:59` and `:62`), so with a slow file a Start tap, the Stop action, and the end alarm's broadcast all do nothing until it is read. The Plan screen itself does not wait for the timer store.
- Fix: give the timer file its own limits. The app writes one label of at most 80 characters and three integers, well under 1 KiB even with every character escaped. Pass `StoreFiles.read` a byte limit (for example 4096) from `TimerSerializer`; a larger file resets like any corrupt one. That removes the third tree and the wait, whatever QA measures.

### 2. ADVISORY -- the system may add its own buttons to a notification, made from a plan's label

- Where: `alerts/TimerNotices.kt:98-102` (the shared builder).
- Attack: an imported plan has a timer labelled with a link, a phone number, or an address, for example "Update needed: https://example.com". The button on the Plan screen reads only "Start 20 seconds" (`ui/plan/ItemControls.kt`, `TimerStart`), so the user does not see the label before starting. The finished alert, high importance, then shows it under yawta's name.
- Evidence: the `Notification.Builder` reference says of `setAllowSystemGeneratedContextualActions`: "Determines whether the platform can generate contextual actions for a notification. By default this is `true`." The app does not set it. Whether a given phone offers "Open link" or "Call" for this kind of notification depends on its notification assistant: NOT RUN.
- Consequence: at worst, a button in the app's notification that opens an attacker-chosen link. The user must import the plan, start the timer, and tap the button.
- Fix: `.setAllowSystemGeneratedContextualActions(false)` in `builder`, with one assertion in `SystemTimerNoticesTest`.

### 3. ADVISORY -- the lock screen text is left to defaults

- Where: `alerts/TimerNotices.kt:63-77` and `:85-90`: no `setVisibility`, no `setPublicVersion`.
- Attack: someone who can see the locked phone reads the label. A label is plan content and can be health-adjacent.
- Evidence: the platform default is private visibility, so with "hide sensitive content" the system shows its own redacted form; MT-003 expects exactly that. With "show all content" the full label shows, which is the user's choice. No public version exists, so a hidden alert cannot say that a timer finished.
- Fix: set `VISIBILITY_PRIVATE` explicitly and give both notifications a public version with the app's own words only ("Timer running", "Timer finished"). Adjust step 4 of MT-003. The Stop action from the lock screen is intended (MT-003 step 8) and harmless.

### 4. ADVISORY -- the manifest check's "missing" rule can be satisfied by a permission that is never requested

- Where: `app/build.gradle.kts:462` (names only) and `:499` (only `SCHEDULE_EXACT_ALARM` has its `maxSdkVersion` checked).
- How: a library that declares `VIBRATE`, `USE_EXACT_ALARM`, or `POST_NOTIFICATIONS` with `android:maxSdkVersion="22"`. The manifest merger documentation gives the result for an attribute that only the lower-priority manifest has: the library's value is used. The merged element still has the right name, so both the "extra" and the "missing" rule pass, while no supported phone gets the permission. Without `USE_EXACT_ALARM` the alarm silently becomes inexact; without `POST_NOTIFICATIONS` there are no alerts.
- Today's merged manifests are correct: debug and release hold the four permissions, with `maxSdkVersion` only on `SCHEDULE_EXACT_ALARM`.
- A related older gap (Phase 1): the check reads only the tags `uses-permission` and `uses-permission-sdk-23` (`:455`). From memory, the platform's parser also accepts `uses-permission-sdk-m`; whether the build tools let that tag through is NOT RUN.
- Fix: in `requestProblem`, fail when any permission other than `SCHEDULE_EXACT_ALARM` carries a `maxSdkVersion`, and treat every tag whose name starts with `uses-permission` as a request.

### 5. ADVISORY -- a timer restored on another phone can, rarely, run there

- Where: `domain/timer/Timer.kt:145` (`TimerRules.onStart`), `app/src/main/AndroidManifest.xml:34` (`allowBackup="true"`, no rules yet).
- Attack or accident: a transferred `timer.json` resumes only when the boot count is equal and the new phone's elapsed time lies between the timer's start and end, a window of at most one hour. Then the user sees a timer they did not start on that phone, an attacker-chosen label if the backup was crafted, and one finished alert.
- Bound: the end is at most 3600 seconds away, because the start may not lie after now. There is one alarm and one alert, and then the file is cleared. It cannot run forever, be far ahead, or repeat.
- Fix: exclude `datastore/timer.json` from cloud backup and device transfer in Phase 10's backup rules (the implementer's open point 6). Put it on the Phase 10 row in `docs/progress.md`, so it does not live only in a report.

### 6. ADVISORY -- the finished alert stays in the shade after the app is opened another way

- Where: `alerts/TimerEngine.kt:126-131`: coming to the foreground cancels the notification only while a timer is running.
- Effect: after an alert, opening yawta from the launcher leaves "<label> finished" in the shade and on the lock screen until it is tapped, swiped away, or replaced by the next timer. No attacker is needed; it keeps plan content visible longer than the user would expect.
- Fix: when `inForeground` is true, cancel the notification whatever the state. It is the only notification with that id.

## Checked and found sound

- **`TimerReceiver`.** `exported="false"` and no intent filter in the merged manifests of debug and release; the only exported component of either is `MainActivity`. By the platform's rules another app cannot send to it; the shell is refused too (INFERRED, check 4), while root and the system can. Only the two exact actions do anything, and no extra is read (`alerts/TimerReceiver.kt:24`). A replayed end alarm before the end sets the same alarm again; after the end, or with no timer, it does nothing (`TimerEngine.kt:116-123`). A replayed Stop only stops. No input makes it start a timer or show text from an intent. `done` runs in a `finally`, so the broadcast is always finished.
- **Pending intents.** All three are `FLAG_IMMUTABLE` with fixed request codes 801 to 803. The two broadcasts name the receiver's class, and the tap is the app's launcher intent with an explicit component. A holder, such as a notification listener, can send them as they are and can fill in or redirect nothing. The tap brings the app up as its icon does, possibly on an import question that was already open, which still needs its own confirmation.
- **Notification text.** Labels are 1 to 80 characters with no control characters, line breaks, or lone surrogates, always inside the isolate; `isolate` is unchanged by its move. The label cannot reorder the app's words. It can still say anything, beside the system's own "yawta" header: the choice accepted for other plan text (Phase 7 security finding 5). A label of spaces or invisible characters is allowed and gives a blank title; harmless.
- **The permission question.** It is raised only from `TimerEngine.begin`, which only a Start tap or a stored set tap reaches. A plan, a share, a resumed timer, and the receiver cannot raise it. It is asked at most once per process and not after a denial.
- **Permissions.** Each is used, and the list matches spec section 7 for the features present. `USE_EXACT_ALARM` cannot be revoked by the user; it lets the app wake the phone at exact times, and the code sets one alarm at most an hour ahead. On API 31 and 32 a permission withdrawn between the check and the call could throw once; the next start asks again and uses the inexact alarm, so it is no loop.
- **Hostile timer values.** Durations outside 1 to 3600, negative or exponent-form numbers, more than 19 digits, an end before the duration, and bad boot counts are dropped. An end near the largest Long is discarded, because its start lies after now, and nothing overflows on that path. Decoding runs inside the corruption guard. A dropped or discarded timer shows nothing, and each start sets at most one alarm, so there is no alarm storm.
- **What stays behind.** Stop and a replacement cancel or replace the alarm, the notification, and the stored timer; an alarm already on its way finds no timer, or an unfinished one, and does no harm. An import leaves the running timer with its old label, by design (Appendix B). Clearing data, uninstalling, and a force stop remove alarms and notifications, and an update keeps them, by platform rules (INFERRED, check 5). Opening the app after a force stop resumes or clears the timer.
- **Accepted residue.** If storing a new timer fails (a full disk) and the process is then killed, the new timer's alarm can announce the older stored timer's label. It needs two failures together and shows only the user's own data.
- **Clock-set receiver.** Registered at run time, not exported, and it checks for `ACTION_TIME_CHANGED`, a broadcast only the system may send. Each one reposts a silent notification at most. The alarm is on elapsed time and does not move.
- **Settings.** The sound is on only for the JSON literal `true`. It picks between two fixed channels, and no sound URI comes from data. The vibration is a fixed 200 ms. The Settings button's intents carry only the app's package name.
- **Logging.** No logging call in `app/src/main`. No label or timer state reaches an exception message; the only value in one is the number of seconds.
- **Supply chain.** No change to `gradle/`, `gradle/verification-metadata.xml`, `scripts/`, `.github/`, `mise.toml`, or `mise.lock`. `app/build.gradle.kts` changed only in the manifest check, and no dependency was added.
- **Leaks.** The added lines, the twelve commit messages, and the pull request's title and body (no comments or reviews) hold no home path, address, internal host, device serial, key material, or personal name. The fixtures are synthetic, and MT-003 uses the sample plan only. I did not run `mise run redact`; the lead's run before the push is still needed.

## Checks for QA

Use the managed device only. Plant files with `adb push` and `run-as com.infiniteroomlabs.yawta cp`, with the app stopped.

1. **Finding 1 (decides its tag).** Device: plant the Phase 7 dense values file as `progress.json` (620 days of 200 items), and as both `settings.json` and `timer.json` a 2 MiB file `{"version":1,"x":{...}}` with about 249000 short unique members. Start five times. Look for `OutOfMemoryError`, `am_crash`, and `am_anr`, and note the peak heap. Repeat without `timer.json` to see what this phase adds. With `timer.json` alone, tap Start as soon as the plan shows and time the bar. JVM: with the fix, a 5000-byte timer file resets and a timer with an 80-character escaped label survives a round trip.
2. **Finding 2.** Device: start a timer labelled `https://example.com call 555-0100`, go home, and read `dumpsys notification --noredact` and the shade for actions other than Stop. JVM: assert the built notification's `allowSystemGeneratedContextualActions` is false after the fix, and true today.
3. **Finding 3.** Device: set a PIN and hide sensitive content, end a timer while locked, and take a screenshot; then repeat with all content shown. Remove the PIN afterwards.
4. **Receiver.** Device, as the shell user and not root: `am broadcast -n com.infiniteroomlabs.yawta/.alerts.TimerReceiver -a com.infiniteroomlabs.yawta.action.TIMER_STOP` during a timer. Expect a refusal in logcat and the timer still running. Also send `android.intent.action.TIME_SET` from the shell and expect a `SecurityException`.
5. **What stays behind.** Device: with a 60-second timer in the background, check `dumpsys alarm` and `dumpsys notification` for the package after each of: Stop, `am force-stop`, `pm clear`, `adb install -r` of the same APK (the alert should still come), and an uninstall.
6. **Finding 4.** JVM: temporarily put `android:maxSdkVersion="22"` on `VIBRATE` and run `checkManifestPermissions`; expect green today and red with the fix. Then plant `<uses-permission-sdk-m android:name="android.permission.INTERNET" />` and see whether the build accepts it and whether the check sees it.
7. **Finding 5.** Device: read `settings get global boot_count` and the first number of `/proc/uptime`, and plant a timer with that boot count, 600 seconds, and an end 300 seconds from now. Expect it to resume, alert once, and be cleared. Then plant a wrong boot count, and an end of 9223372036854775807. Expect no bar, no alarm, and no message for both, over two starts each.
8. **Finding 6.** Device: let a timer end in the background, open the app from the launcher, and look at the shade.
9. **A missed alert.** `alerts/AppForeground.kt:33` keeps "foreground" when the last activity stops for a configuration change. Device: during a 15-second timer, rotate and press Home at once, ten times over; the finished notification must come every time.
