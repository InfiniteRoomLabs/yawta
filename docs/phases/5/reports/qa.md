# Phase 5 (plan-import) -- QA lane report

Branch `phase-5/plan-import` at `5f2b700` (code head `0ddb2c9`; `e79efd9` and `5f2b700` add reports only). Run on 2026-12-14 on the Windows development machine, on the Gradle managed device `api37` and on the same AVD started by hand read-only (`-read-only -no-snapshot-save`). Nothing was committed or pushed; GitHub was read only (`gh pr checks 7`, `gh pr view 7`). Every temporary edit was reverted; the tree is clean apart from this file. Evidence (logs, result files, patches, scratch tests, screenshots) is under `build/qa5/`.

## Verdict: NEEDS WORK

3 BLOCKING, 11 ADVISORY. The gate is green twice on the clean tree, the deliverables mostly exist and work on the device (a share from the emulator's Files app imports the sample byte for byte; refusals, restore, a failed write, and process death behave as specified), and every hostile input of the goal block is refused on the device within seconds with the active plan unchanged. Three things stop a PASS: a finished message in a background task closes a newer import question in another task (reproduced on the device through two real Files-app shares; the proposed fix holds on the device), the "one form for all rule ids" deliverable is not met (the fix applies and stays green), and a plan can still escape the isolate around its text and reorder the app's own words (rendered on the device as "S3 :T" for "S T: 3"; a one-function fix is unit-tested). Separately, the security lane's proposed fix for a provider that never answers does not bound the read; a QA alternative that closes the stream does, on the device.

## Gate

| Run | Tree | Exit (`$?` right after) | Last line | Duration | Unit tests (result files) | Device tests (`TEST-api37.xml`) | `git status --porcelain` after |
|---|---|---|---|---|---|---|---|
| gate-1, start | clean, `5f2b700` | 0 | `check.sh: all OK` | 196 s | 292, 0 failed, 0 errors, 0 skipped (27 files) | 5, 0 failed, 0 skipped | empty |
| gate-2, end (after every revert) | clean, `5f2b700` | 0 | `check.sh: all OK` | 225 s | 292, 0 failed, 0 errors, 0 skipped | 5, 0 failed, 0 skipped | empty |

- Steps, both runs: `fmt`, `lint`, `banned`, `test`, `cover`, `build`, `e2e` (managed device `api37`, "adb lists no device"), `arch`, each `BUILD SUCCESSFUL`. In both runs the `test` step's `testDebugUnitTest` was `FROM-CACHE`; the `cover` step executed the unit tests (`> Task :app:testDebugUnitTest`), and the counts above are from the result files that execution wrote.
- Coverage: `app` 98.799 percent of lines (1234 of 1249; branches 754 of 788 = 95.69 percent, `app/build/reports/kover/reportDebug.xml`); `domain` 98.6547 percent of lines as printed (660 of 669; branches 569 of 586 = 97.10 percent, from a fresh `koverXmlReportDomain` I ran, since the gate does not regenerate `reportDomain.xml` and the file on disk was from 14:29).
- Device tests: `ColdStartTest` (E2E-01), `PlanImportTest` x3 (E2E-08 twice, E2E-09), `NotesLoadTest` (E2E-10: Notes open 959 ms in gate-1, 866 ms in gate-2, every later section 215 to 459 ms).
- Exit status (code review Q6, finding 13): no mismatch in either run: `exit=0` with `check.sh: all OK`. The managed device's watchdog (`emulator -kill <pid> -sleep 600`) outlived both runs and the exit was still 0, so in my runs it is not what sets a non-zero status. The implementer's single `all OK` plus exit 1 was not reproduced and its cause is not established.
- CI: pull request 7's `check` passed on `e79efd9` (the remote head; `5f2b700` is local and adds reports only).

## Findings

### 1. BLOCKING -- a message that ends in a task in the background closes a newer import question in another task (code review finding 1, Q1)

`app/src/main/kotlin/com/infiniteroomlabs/yawta/ui/YawtaApp.kt:72` and `:106-125` (`ImportMessage` calls `actions.onDismiss` after its snackbar), `app/src/main/kotlin/com/infiniteroomlabs/yawta/ui/settings/ImportFlow.kt:170-177` (`dismiss()` clears whatever is current), `MainActivity.kt:53`.

- Robolectric, scratch test (`build/qa5/QaTwoTasksTest.kt.txt`): share A to activity 1, Import, wait for "Imported A", `moveToState(CREATED)`, launch activity 2 with a share of B, `Confirm(Plan B)` shown, advance the test clock 40 s. Expected (spec): B's question stays. Observed: the flow is `Idle` ("Plan B's question must still be open, but the flow shows Idle").
- Device, the real path: share `small.plan.json` from the Files app (task 17), Import, the message "Imported E2E Small Plan" is on screen (message time raised to 20 s with `settings put secure accessibility_non_interactive_ui_timeout_ms 20000`), Home, share `sample.plan.json` from the Files app (new task 19, `flg=0xb080001`), "Import this plan? Sample Week, 5 training days" at +2 s; at +27 s the question is gone without any touch and E2E Small Plan is still the active plan (`build/qa5/shots/d2-31-q1-files-two-tasks.png`). With the default 4 s message the window is the same, only shorter. Three attempts with `am start` shares from the shell did not reproduce it: those starts did not leave A and B in separate tasks the way the Files app's chooser does (`d2-26` to `d2-30`).
- The proposed fix (`ImportFlow.messageShown(shown)` clears only when `mutableState.value === shown`; `ImportActions.onMessageShown`; `ImportMessage` keyed on the state) works: the same Robolectric test passes (`Confirm(Plan B)` after 40 s); on the device, with the fix installed, the same two Files-app shares leave B's question open at +27 s (`d2-32-q1-with-fix.png`). Tests added with it: `ImportFlowTest.corner_a_message_shown_after_a_newer_question_arrived_leaves_the_question_open`, `corner_an_older_message_of_the_same_name_does_not_clear_a_newer_one` (identity, not equality), `MainActivityShareTest.corner_a_message_that_ends_in_a_task_in_the_background_leaves_a_newer_question_open` (two scenarios); `YawtaAppTest.happy_a_finished_import_is_announced_once_and_cleared` now expects `onMessageShown`. `mise run check -- fmt`, `lint`, `test`: each BUILD SUCCESSFUL, 295 tests, 0 failures (last line FAILED (dirty tree)). Patch: `build/qa5/fix-b1-message-shown.patch`.

### 2. BLOCKING -- rule ids are still in three forms; the "one form" deliverable is not met (code review finding 2, simplification 1)

`app/src/main/kotlin/com/infiniteroomlabs/yawta/domain/plan/PlanError.kt:137-143` (`ErrorSink.report(at, rule: String, message)`), `PlanRule.kt:4-5` (claims the compiler checks each rule has a text), the readers.

- What the code does now (grep at `5f2b700`): the parser never uses `PlanRule`. 32 report sites pass string literals (`"V-04"` three times, `"pattern"`, `"required"`, `"exclusiveMinimum"`, `"maxProperties"` twice each, `stringIn`'s default `"enum"` and `"oneOf"`, `typed`'s `"type"`), 9 pass the seven `PlanRules` id constants, and `PlanImporter.kt:153` uses `PlanRules.JSON`. Every literal is one of the enum's ids, so no id string changes.
- Smallest change to one form: `ErrorSink.report(at, rule: PlanRule, message)` storing `rule.id`; `stringIn(rule: PlanRule = PlanRule.ENUM)`; each literal and constant becomes its entry; `PlanImporter` uses `PlanRule.JSON.id`; the `PlanRule` KDoc says what is true. Applied: 10 files, 81 insertions, 49 deletions. It is not one token per site: the longer names push 8 lines past 120 characters (ktlint `max-line-length`, detekt `MaxLineLength`), so 8 calls need a wrap or a local `message`, and `ktlintFormat` then braces every branch of the touched `when`s, which turns `array == null -> Unit` into `{ Unit }` and fails compilation under warnings-as-errors ("Expression is unused"); `{}` fixes it. After that `fmt`, `lint`, `test`: BUILD SUCCESSFUL, 292 tests, 0 failures, and `git grep -nE 'report\([^,]+, *"' app/src/main` prints nothing. Patch: `build/qa5/fix-b2-rule-ids.patch`. The exhaustive `when` in `problemText` was not tried (simplification 17 expects detekt `CyclomaticComplexMethod`).

### 3. BLOCKING -- plan text escapes the isolate and reorders the app's own words; reachable from any app through import (security finding 7)

`app/src/main/kotlin/com/infiniteroomlabs/yawta/ui/plan/PlanText.kt:56`. The goal block keeps "Direction controls stay allowed and isolated (Phase 4)", and spec section 8 promises that a direction control in plan text cannot reorder the app's words.

- Device (hand-started AVD): the sample plan with every day type label set to `A` U+2069 U+202E `B` and the sets option label to `S` U+2069 U+202E `T` (file written with JSON escapes, `build/qa5/qa-u2069b.plan.json`), stored as `active.json`. The sets line, which the app builds as isolate(label) + ": " + isolate("3"), is drawn as "S3 :T": the app's colon and the chosen value are reordered (`build/qa5/shots/d2-20-f7-sets-option.png`). The week strip shows "AB". A plan with such labels passes the validator and is offered for import (`qa-u2069.plan.json` was imported through a share).
- Fix tried: `isolate` drops a U+2069 that matches no isolate opened inside the text and closes any isolate the text leaves open (U+2066, U+2067, U+2068), so a lone U+202E stays inside the isolate and is ended by its closing U+2069; the existing test (an override kept inside the isolate) still holds. New unit test `PlanTextTest.raging_plan_text_cannot_close_or_leave_open_the_isolate_around_it`. `fmt`, `lint`, `test`: BUILD SUCCESSFUL, 293 tests, 0 failures; no non-ASCII character in `app/src` (`grep -rlP '[^\x00-\x7F]'` prints nothing). Not re-rendered on the device. Patch: `build/qa5/sec7-isolate-balance.patch`. The security lane's simpler variant (strip U+202A to U+202E and U+2066 to U+2069) also works but breaks the existing test that keeps an override inside the isolate.

### 4. ADVISORY -- a provider that never answers keeps a thread forever; about 64 starve the app until the process dies; the proposed fix does not bound the read (security finding 2)

`ImportFlow.kt:132` (`withContext(io)` around a blocking read), `data/BoundedRead.kt`, `MainActivity.kt:88`, `AppContainer.kt:29`. Measured on the managed device with a temporary `TestPlanProvider` that returns the read end of a pipe it never writes (`stall`), scratch test `QaDeviceTest.raging_qa9_providers_that_never_answer` (`build/qa5/harness/`).

| Code | One stalled share, 15 s later | Parked threads after Cancel | After 71 stalled shares | New activity (launcher, task cleared) | A valid share afterwards |
|---|---|---|---|---|---|
| `5f2b700` | "Reading the file" | 1 | 64 parked (66 IO workers), provider opened 69 times | "Loading the plan" for 30 s, no plan | "Reading the file" for 30 s |
| proposed: `Dispatchers.IO.limitedParallelism(2)` + `withTimeoutOrNull` (10 s here instead of 30 s) | "Reading the file" (the bound did not fire) | 1 | 2 parked, provider opened only 2 times | plan name after 1091 ms | "Reading the file" for 30 s |
| QA alternative: close the opened stream on supersede, cancel, or a deadline (10 s); `limitedParallelism(4)` only for opens that never return | "The file could not be read" | 0 | 1 parked, provider opened 71 times | plan name after 1015 ms | question after 334 ms |

- Why the proposal fails: `withTimeoutOrNull { withContext(view) { blocking read } }` cannot return before the blocking body does (structured concurrency; cancellation is cooperative), and reads queued behind two stuck ones in a view of 2 never start, so after two stalled shares no import can be read until the process dies. The view does protect the store's read.
- Why the alternative works: on Android, closing a `FileInputStream` from another thread wakes the thread blocked in `read`, which then fails with an IOException and `PlanImporter` returns `Unreadable(READ_FAILED)`. It does not help an `openFile` that never returns (a binder call); the bounded view caps those threads. Unit tests added: `ImportFlowTest.raging_a_source_that_never_answers_is_ended_by_the_time_bound`, `raging_a_newer_share_ends_the_read_of_a_source_that_never_answers` (a stream that blocks until closed; they use `Thread.sleep` and a polling loop, which the fix round should replace with a latch). `fmt`, `lint`, `test`, `banned`: BUILD SUCCESSFUL, 294 tests, 0 failures, `banned: clean`. Patches: `build/qa5/sec2-proposed-fix-limitedparallelism-timeout.patch` (does not bound the read), `build/qa5/sec2-qa-fix-close-on-end.patch` (works).
- A provider that returns different bytes on each open (`flip`): opened once; the confirmation named the first file's plan and the stored bytes equal it (`flips=1`). The `trickle` variant was not run (the same blocked-read path as `stall`).

### 5. ADVISORY -- start time with the largest valid plans: 10 to 14.5 s to the plan name on the first launch in a fresh process (security finding 8)

`app/src/androidTest/kotlin/com/infiniteroomlabs/yawta/ui/NotesLoadTest.kt:69-71` waits up to 120 s for the plan name and asserts nothing about that wait; while the plan loads, Settings and "Restore sample plan" cannot be reached (`YawtaApp.kt:92-93`). Managed device, debug build, `QaDeviceTest` (launcher intent, task cleared, plan name unique per run so an older activity cannot count):

| Stored plan | Size | Parse alone | Launch to plan name |
|---|---|---|---|
| crowded Notes (12 x 50 x 30, E2E-10's) | 254062 bytes | 4127 ms (second test in the process) | 4037, 1911, 1363 ms |
| 200 items, 80-character names, 500-character cues | 185397 bytes | 109 ms (warm) | 1516, 1348, 1232 ms |
| 500 line feeds in every free-text field (Q4) | 260740 bytes | 4926, 2835, 1124 ms (cold to warm) | font 2.0: 14492 ms as the first test of a process; later 1012, 1033, 980 ms. Font 1.0: 10641 ms (after three parses), then 1868, 1414 ms |
| the same, cues without line feeds | | | font 2.0: 816, 805, 770 ms |

A real cold start is the first-launch case every time. The figure is from a debuggable build on the emulator; a release build was not measured. Recommendation: assert launch -> plan name in `NotesLoadTest` as the first step of a fresh process, and measure a non-debuggable build before deciding whether the parse needs work.

### 6. ADVISORY -- E2E-09 passes even if a refusal removes the active plan (code review finding 5a, Q7)

`app/src/androidTest/kotlin/com/infiniteroomlabs/yawta/ui/PlanImportTest.kt:51-59, 120-135` (starts on the sample, then checks only that `active.json` still does not exist). Planted mutation: `store.restoreSample()` in the refusal branch of `ImportFlow.show` (`build/qa5/q7-mutation-restore-on-refusal.patch`). With a scratch strengthened E2E-09 (`build/qa5/QaE2e09Test.kt.txt`: `small.plan.json` written to `active.json`, share the invalid file, assert the bytes unchanged and "E2E Small Plan" shown), `mise run check -- e2e`: exit 1, `e2e: FAILED com.infiniteroomlabs.yawta.ui.QaE2e09Test.sad_a_refused_file_leaves_an_imported_plan_exactly_as_it_was`, while `PlanImportTest.sad_a_plan_the_app_does_not_read_...` passed with the mutation (6 tests, 1 failure). Without the mutation the strengthened test passes (hand-started AVD, `connectedDebugAndroidTest`, 1 test, 0 failures).

### 7. ADVISORY -- the picker path reads a `file:` URI of the app's own storage (security finding 3)

`MainActivity.kt:35-38` -> `importFrom`. Robolectric scratch test (`build/qa5/QaShareFormsTest.kt.txt`): the picker callback handed `Uri.fromFile(<filesDir>/qa-private.json)` holding a plan named "Private Plan" -> "Import this plan?" with "Private Plan". Whether another app can answer `ACTION_OPEN_DOCUMENT` on API 37 was not established. One acceptance function for both entry points closes it.

### 8. ADVISORY -- a second share swaps the confirmation under the finger; no obscured-touch filter (security finding 5)

Hand-started AVD: two shell shares 200 ms apart (small, then sample) -> the dialog shows "Sample Week, 5 training days"; the Import button has the same bounds in both dialogs (`[694,1135][812,1188]`). `grep` finds no `filterTouchesWhenObscured` in `app/src/main`. The overlay case was not run (needs a second app with an overlay).

### 9. ADVISORY -- U+2028 in a single-line name is accepted, but API 37 draws no line break (security finding 6, claim refuted on the device)

`domain/plan/JsonValues.kt:186` refuses Cc only. A name "E2E Line" U+2028 "Your current plan is kept" passes and is offered for import; the confirmation draws "E2E LineYour current plan is kept", wrapped by width only, the separator invisible (`d2-15-f6-line-separator-name.png`; on the managed device the name's text layout has 2 lines, the same width wrap). The residual is an invisible character in a name, which any ordinary words in an 80-character name can imitate anyway. Refusing Zl and Zp in single-line fields remains a cheap tidy-up.

### 10. ADVISORY -- the app reads `EXTRA_STREAM` whatever `ClipData` names (security finding 4)

Unit level (`QaShareFormsTest`): an intent with `ClipData` naming `content://com.example.files/granted` and `EXTRA_STREAM` naming `content://com.example.other/not-granted` -> `SharedPlan.File(content://com.example.other/not-granted)`. A device sender with a real grant split was not run: the shell cannot set `ClipData`, and it needs a second app.

### 11. ADVISORY -- E2E-08 and E2E-09 do not exercise a file manager's grant; the test provider is visible to the app outside instrumentation (code review finding 5b, security finding 1 positive control)

A shell share of `content://e2e.yawta.testplans/sample.plan.json`, no grant, the app not under instrumentation: the confirmation opens (`d2-01-positive-control.png`), so the test APK's provider resolves for the app (it is the app's instrumentation package). The grant path is covered only by hand; I ran it (deliverables table, Files app). The KDoc "the way a file manager shares one" overstates it.

### 12. ADVISORY -- simplification 5 as written does not compile

`PlanFixtures.renamed(id, name): JsonObject` fails ("Return type mismatch: expected 'JsonObject', actual 'JsonElement'"), since `edit` returns `JsonElement`; with `JsonElement` it applies and stays green (finding table below).

### 13. ADVISORY (pre-existing, Phase 4) -- the bottom navigation label breaks mid-word at font scale 2.0

`YawtaApp.kt:85`: "Settings" is drawn as "Setting" / "s" on the 1080 x 1920, 420 dpi AVD at font scale 2.0 in both themes (`d2-22`, `d2-24`). The Settings screen itself fits.

### 14. ADVISORY -- the gate's exit 1 after "all OK" did not recur (code review finding 13, Q6)

See Gate. Nothing to fix from what I saw.

## Deliverables (GOAL stage 2)

| Deliverable | Met | Evidence |
|---|---|---|
| Settings plan section (name, id, items, source, Import plan, Restore sample plan with confirmation) | yes | device: "Name E2E Small Plan, Id e2e-small, Items 2, Source Imported plan" (`d2-09`); restore question, "Restore", "The sample plan is active again", Source "Bundled sample plan", `active.json` removed (`d2-10`, `d2-11`); font scale 2.0 light and dark (`d2-22` to `d2-25`) |
| Import flow, one flow for picker and share; decides by parsing; bounded read; confirmation with name, training days, items; atomic replace | yes, except finding 1 and finding 4 | Files app share of `sample.plan.json` -> "Import this plan? Sample Week, 5 training days, 9 items" -> Import -> `active.json` MD5 equal to `docs/reference/sample.plan.json`, only `active.json` in `files/plan` (`d2-06`, `d2-07`); logcat: `act=SEND typ=application/json flg=0xb080001` from the Files app through the chooser, new task |
| Overlaps and consumed once | partly (finding 1) | second share replaces the question (finding 8); process death with the question open -> reopened from Recents in a new process: no dialog, no import, sample still active (`d2-12`, `d2-13`); recents redelivery flag (`-f 0x00100000`) -> nothing |
| Invalid file: first error and count, plan kept | yes | Files app share of `invalid.plan.json` over an imported plan: "1 problem found. First problem: This app reads one plan file version only: 1. Where: /schemaVersion. The current plan is unchanged." (`d2-08`); `active.json` MD5 unchanged |
| Failed write leaves the old plan | yes | `files/plan` made `dr-x------` with `run-as`: Import -> "The plan could not be saved / The current plan is unchanged."; `active.json` MD5 unchanged, no temporary file (`d2-21`) |
| Error texts from resources per rule id; one form for rule ids | texts yes; one form no (finding 2) | |
| Sample banner, E2E-01 | yes | gate; `d2-00` |
| Line feed and tab in free text | yes | managed device: every 500-line-feed text lays out as 501 lines; no crash at font scale 2.0 |
| Carried: `ATOMIC_MOVE`; bound what import writes; hostile inputs on the device; Notes measurement | yes | simplification 7 runs the store's real move: green; the three hostile inputs below; E2E-10 866 to 959 ms |
| Tests: E2E-08, E2E-09 on the managed device; MT-005 written | yes (E2E-09 weak, finding 6) | gate-1 and gate-2 |
| Manifest: the filter, nothing else new, no permission, test provider absent | yes (plus `singleTop`, reported by the implementer and code review 3) | `aapt2 dump xmltree` of `app-release-unsigned.apk` and `app-debug.apk` (`build/qa5/manifest-*.txt`): the only permission is the signature-level `DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION` (declared and used); `MainActivity` exported, `launchMode=1` (singleTop), MAIN/LAUNCHER plus SEND with the four types; the only provider is `androidx.startup.InitializationProvider`, not exported; `TestPlanProvider` only in the test APK (which also asks for INTERNET and REORDER_TASKS) |
| Acceptance: gate green locally and in CI; sharing the sample file imports it | yes | Gate section; Files app share above |

Hostile inputs of the goal block, through the share on the managed device (`QaDeviceTest.raging_qa1_...`, an imported small plan active each time):

| File | Share -> refusal shown | First problem | Plan after |
|---|---|---|---|
| `schemaVersion` of 200000 characters (200450 bytes) | 8246 ms (first test of the process) | This app reads one plan file version only: 1. Where: /schemaVersion | unchanged byte for byte |
| property name of 100000 characters, twice (200011 bytes) | 3126 ms | The same property is written twice in one place. Where: the pointer cut to 60 characters and "..." | unchanged |
| long number: `defaultRestSeconds` `1.` and zeros to 262144 bytes | 4190 ms | A number is too long (characters allowed: 40). Where: /defaultRestSeconds | unchanged |

## Claims run

### Code review

| Claim | Command or steps | Expected | Observed | Result |
|---|---|---|---|---|
| Finding 1 / Q1 | finding 1 above | question closes | closes (Robolectric and device); stays with the fix | confirmed; fix works |
| Finding 2 | grep; fix applied | three forms, no id changes | 32 literals, 9 constants, enum unused by the parser; ids unchanged | confirmed; fix works |
| Finding 3 / Q2 | app on Plan, `am start` share (adds `FLAG_ACTIVITY_NEW_TASK`), `dumpsys activity activities` | one `MainActivity` record | "intent has been delivered to currently running top-most instance"; one task, one record; the Files app's share starts a new task each time (tasks 17 and 19) | confirmed for NEW_TASK; the "no NEW_TASK" half not run |
| Finding 5a / Q7 | finding 6 | today's E2E-09 passes with the mutation | passes; the strengthened one fails, and passes without it | confirmed |
| Finding 6 / Q4 | 500 line feeds in cues, paragraphs, list entries, font 2.0, Plan and Notes to the end | no crash, seconds | no crash; warm launch about 1 s, Notes open 1387 ms, jump to the last item 965 ms; texts laid out as 501 lines | confirmed (first launch: finding 5) |
| Finding 8 (move in tests) | simplification 7 | flow tests may turn red | green with the real move | refuted (no hidden failure) |
| Finding 13 / Q6 | `$?` after each gate | mismatch | none in 2 runs | not reproduced |
| Q3 | hostile inputs table | refused in seconds, plan unchanged | yes | confirmed |
| Q5 | process death with the question open | no dialog, no import | yes | confirmed |
| Q8 | gate twice; Files app share by hand | pass; confirmation | pass; confirmation and import | confirmed |
| Findings 4, 7, 9, 10, 11, 12 | -- | -- | -- | not run (reading-level advisories) |

### Security

| Claim | Command or steps | Observed | Result |
|---|---|---|---|
| 1, after `0ddb2c9` | hand-started AVD, `am start ... --eu android.intent.extra.STREAM` with `content://0@com.infiniteroomlabs.yawta.androidx-startup/x`, `%2E` form, `:1` port, `CONTENT://`, `file:///data/data/...`, `android.resource://...`; `--es` string extra; `-f 0x00100000` | each "The file could not be read"; the redelivery shows nothing; same process throughout, no FATAL | confirmed |
| 1, before (`18b191d`) | checked out `SharedPlan.kt`, `MainActivity.kt`, and their two tests from `18b191d`; scratch unit test | `content://0@...androidx-startup/x` -> `SharedPlan.File` (accepted); at HEAD -> `Unusable`; on the device `content query --uri content://0@settings/system` returns the same row as `content://settings/system` (`x@settings`: "Could not find provider") | confirmed (the platform strips `0@`) |
| 1, positive control and Files app | finding 11; deliverables | test provider visible; Files app share imports after `0ddb2c9` | confirmed |
| 2 | finding 4 | thread parked; 64 starve the app | confirmed |
| 2, proposed fix | finding 4 | store protected; no time bound; imports dead after 2 stalls | refuted as a bound |
| 3 | finding 7 | app reads its own file through the picker callback | confirmed (Robolectric); reachability not established |
| 4 | finding 10 | `EXTRA_STREAM` read whatever `ClipData` says | confirmed at unit level; device not run |
| 5 | finding 8 | swap confirmed; no filter | confirmed; overlay not run |
| 6 | finding 9 | accepted; no line break drawn | validator half confirmed; device rendering claim refuted |
| 7 | finding 3 | "S3 :T" | confirmed |
| 8 | finding 5 | first launch 10 to 14.5 s, warm 1 to 2 s | measured |
| 9 to 11 | manifests (deliverables table) | as reported | confirmed |

### Simplification (APPLY-RECOMMENDED), each a temporary edit, then `mise run check -- fmt`, `-- lint`, `-- test`

| Finding | Result | Tests | Patch |
|---|---|---|---|
| 1 (rule ids) | applies with 8 line wraps and two `{}` branches (finding 2) | 292, 0 failed | `fix-b2-rule-ids.patch` |
| 2 (two comments) | applies, green | 292, 0 failed | `simp2-comments.patch` |
| 3 (move `cardFrame`, `CardShape` to `ui/theme/Cards.kt`, `isolate` to `ui/Isolate.kt`) | applies, green (`BidiSpoofing` and detekt quiet) | 292, 0 failed | `simp3-move-helpers.patch` |
| 4 (`orNullWhenItFails` in `data`) | applies, green (`TooGenericExceptionCaught` quiet with `ignored`) | 292, 0 failed | `simp4-parser-guard.patch` |
| 5 (shared `renamed`, `bytesOf`, `candidateOf`) | applies after `renamed` returns `JsonElement` (finding 12); `PlanRuleTest.json` kept as a one-line alias | 292, 0 failed | `simp5-shared-fixtures.patch` |
| 6 (`iso` in `ComposeTesting.kt`) | applies, green | 292, 0 failed | `simp6-iso-helper.patch` |
| 7 (tests run the store's move; `setAside` calls `moveAtomically`) | applies, green: `ImportFlowTest` and `PlanStoreWriteTest` pass with `ATOMIC_MOVE` on Windows | 292, 0 failed | `simp7-real-move.patch` |

Every row: `fmt`, `lint`, `test` each BUILD SUCCESSFUL, last line `check.sh: <step> FAILED (dirty tree)`.

### Implementer claims

Gate exit 0, 292 unit tests, 5 device tests, 98.80 and 98.65 percent of lines: confirmed. X-12 (Files app sends `application/json`, `flg=0xb080001`, new task per share): confirmed. A Files-app share still imports after `0ddb2c9`: confirmed. Notes open 676 to 687 ms: the gate measured 866 and 959 ms here (same order, under the 5 s bound). The hostile inputs on the device, which the implementer did not run: run (table above).

## The gate still bites

| Plant | Command | Observed |
|---|---|---|
| failing unit test (`QaPlantedFailTest`) | `mise run check -- test` | exit 1, "293 tests completed, 1 failed", `testDebugUnitTest FAILED` |
| `android.os.SystemClock` used in `domain` (`domain/plan/QaPlanted.kt`) | `mise run check -- test` | exit 1, `DomainImportRuleTest` both tests fail ("QaPlantedKt.class -> android/os/SystemClock"; "QaPlanted.kt:3: android.os.SystemClock") |
| failing device test (strengthened E2E-09 with the refusal mutation) | `mise run check -- e2e` | exit 1, `e2e: FAILED com.infiniteroomlabs.yawta.ui.QaE2e09Test...` |

Each plant was removed by exact path or reverted right after its run.

## Fixes tried

| Fix | Works | Patch (under `build/qa5/`) |
|---|---|---|
| `messageShown` (code review 1) | yes: Robolectric and the device | `fix-b1-message-shown.patch` (with tests; scratch repro `QaTwoTasksTest.kt.txt`) |
| `ErrorSink.report` takes `PlanRule` (code review 2, simplification 1) | yes, with wraps | `fix-b2-rule-ids.patch` |
| balanced isolate (security 7) | yes in unit tests; not rendered on the device | `sec7-isolate-balance.patch` |
| `limitedParallelism(2)` + `withTimeoutOrNull` (security 2 as proposed) | no: the bound never fires; imports blocked after two stalls | `sec2-proposed-fix-limitedparallelism-timeout.patch` |
| close the stream on supersede, cancel, deadline; `limitedParallelism(4)` (QA) | yes: the device and unit tests | `sec2-qa-fix-close-on-end.patch` |
| simplifications 2 to 7 | yes | `simp2` to `simp7` patches |
| device harness used for findings 3 to 6 and 8 to 9 (temporary `TestPlanProvider` names `stall`, `trickle`, `flip`, `qa-*`; generated assets; `QaDeviceTest`) | -- | `harness-test-provider.patch`, `harness/` |

The device harness (the provider edit and the generated assets) stayed in place while the security fixes were measured on top of it, one fix at a time, each reverted before the next.

## State left

- Working tree: `5f2b700`, nothing staged or committed, nothing pushed; `git status --porcelain` lists only `docs/phases/5/reports/qa.md`. Every temporary tracked edit was reverted (`git checkout --`, and `git checkout HEAD --` for the four files taken from `18b191d`); every temporary new file was deleted by exact path.
- Devices: the hand-started emulator was stopped with `adb emu kill` and the repository's `adb devices` lists nothing. Gradle's last managed-device run left its own watchdog (`emulator -kill <pid> -sleep 600`), which exits by itself. The managed device's AVD was loaded read-only by Gradle and by me (`-read-only -no-snapshot-save`), so the font scale, night mode, and accessibility timeout I changed (all restored anyway) and the files pushed to Downloads did not persist. No physical device was used.
- Processes: an idle Gradle daemon from before this run, and the watchdog above. Nothing else of mine runs.
- Files: evidence under `build/qa5/` (gitignored), kept for the fix round. Two generator scripts in the session scratch directory outside the repository. No secret, `fnox`, or `YAWTA_*` value was read.
