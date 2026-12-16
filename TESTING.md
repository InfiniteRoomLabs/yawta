# TESTING.md -- how yawta tests

Referenced from `CLAUDE.md` and `README.md`. This is the single source of truth for **how we test**; the concrete steps are the ones `scripts/check.sh` runs (`fmt`, `lint`, `banned`, `test`, `cover`, `build`, `e2e`, `arch`).

## The green rule -- always run green, never ignore, never silence

Non-negotiable, enforced by tooling, not honor system:

- **Never skip or focus:** no `.skip`, `.only`, `.todo`, `xit`, `t.Skip`, `@pytest.mark.skip` or their equivalents in committed tests without an inline link to a tracked issue. Ban them in the linter **and** in a `check.sh` grep step, not in a review checklist.
- **Never silence:** no blanket ignore pragmas (`@ts-ignore`, `eslint-disable`, `# noqa`, `//nolint`, muted output) without an inline justification linked to an issue.
- **Never ignore:** a failing test blocks the merge. There is no "known-failing" allowance -- intentionally divergent behavior is fixed or locked in by a *passing* test that documents it.
- **Warnings are errors.** Lint and compiler warnings fail the gate.

`mise run check` must be green on a clean tree (`git status --porcelain` empty) before any phase merges. A green gate on a dirty tree describes disk, not HEAD. Both test steps run their tests on every gate run (`--rerun`): a result the build cache restored from an earlier run is not a test that ran.

## The pyramid

Bias toward the cheapest layer that can catch the bug: unit and functional tests at the base, integration above, end-to-end at the tip. A bug found by an e2e test that a unit test could have caught is a missing unit test.

## Path taxonomy

Tag test names so triage can grep them. A feature is not done until every applicable tag is covered.

| Tag | Covers |
|---|---|
| `happy` | the intended path with valid input |
| `sad` | invalid input, expected failures, error responses |
| `raging` | hostile or malformed input, abuse, limits exceeded |
| `edge` | boundaries: empty, one, maximum, unicode, time zones |
| `corner` | two or more edges at once |

## Device preconditions

An end-to-end test sometimes has to put the device right before it can test the app, such as closing a "System UI isn't responding" dialog that a slow first boot left in the managed device's snapshot. Such a precondition lives in one shared JUnit rule under `app/src/androidTest` (`SystemDialogRule`), never inline in a test. It finds what it clicks only by a system resource name (`android:id/aerr_wait`), never by text, which differs by language and version; it never takes a destructive choice (it presses Wait, never Close app); and when what it finds is not the exact case it handles (a dialog about the app itself, a title it cannot read), it fails the test instead of clicking.

In an end-to-end test that uses a Compose test rule, wait for app state through the rule (`compose.waitUntil`, `waitForIdle`), not only through UiAutomator: the rule drives recomposition only while the test waits through it, so a screen that changes after start (the plan is read on a background thread) never updates while the test polls with UiAutomator alone.

The instrumented tests run under the Android Test Orchestrator: each test is an `am instrument` invocation of its own in a new process of the app, and the app's data is kept between tests. So every end-to-end test sets up the files it relies on before the app reads them (the active plan, the state stores under `files/datastore/`) and removes what it wrote afterwards, and a test that needs the bundled sample and no progress removes them first (`TrackingFiles.clear()`). E2E-03 is the one case that uses what the test before it left: its two halves run in name order (`@FixMethodOrder`), and the second fails with a message when the first did not run. The `e2e` step fails unless every test in `app/src/androidTest` ran and passed on every device, so removing one half by a filter does not pass for a run. It reads the tests from the Kotlin sources, so device tests are Kotlin: a `@Test` in a `.java` file under `app/src/androidTest` fails the step.

The Plan screen is a lazy list, which composes only what is near the screen: an end-to-end test looks for a node by scrolling the list to it (`performScrollToNode`) inside its wait, not by searching the composed tree, or it waits for a node that is not there. The app shows a stored value before DataStore has renamed the file into place, so a test that needs the value on disk waits for the file.

The timer cases (E2E-04 in `TimerTest`, E2E-07 and E2E-05 in `NotificationPermissionTest`) share the test APK's `e2e/timers.plan.json` to the app and confirm it, and each stops the app's timer, removes its notifications, and clears the permission flags it set (`TimerSetup`). Taking the notification permission back kills the app's process and so the test in it, whether by `pm revoke`, `UiAutomation.revokeRuntimePermission`, or the app's switch in the system settings; flags (`user-fixed`, `user-set`) kill nothing. So no test takes the permission back, and **only `NotificationPermissionTest` may grant it**: its two cases run in a fixed order (`@FixMethodOrder`, names `edge_a_...` and `edge_b_...`), E2E-07 with the permission never granted in the run, then E2E-05, which grants it; E2E-07 fails with that reason if it finds the permission granted. No other class, in any order, grants it, so the order of the classes does not matter. A new device test that starts a timer marks the permission denied for good (`TimerSetup.fixNotificationsDenied()`, no system question) and clears the flag; a new case that needs the permission granted goes into `NotificationPermissionTest` after E2E-07. A test of a notification checks the one it means and not only a text both share: the finished alert's title holds the label too, so E2E-05 requires the first title it finds to be the countdown's, not the alert's. A test waits for what the app wrote (the stored timer, `TimerSetup.awaitStoredTimer`), not for a fixed time, and a test that asserts that nothing happened first proves that the thing it watches ran: E2E-07's second timer did not start while its test passed, because a snackbar drawn over the bottom of the content took the tap that `performScrollToNode` had left under it. A test that waits for something the app starts from its composition, such as the in-context question, waits through the Compose rule (`compose.waitUntil { device.hasObject(...) }`), never with UiAutomator alone. A system screen is driven by its resource id, never by its text.

An end-to-end test that shares a file to the app (E2E-08, E2E-09) cannot hand over bytes, since a share carries a content URI: the test APK serves its synthetic plan files from its own provider (`app/src/androidTest/assets/e2e/`, `TestPlanProvider`, authority `e2e.yawta.testplans`, which must not begin with the app's package name because the app refuses its own authorities). That provider is written in Java: it runs in the test APK's own process, which has no Kotlin runtime (the instrumented tests use the app's, since they run inside the app's process), so a Kotlin class there fails to load. A test that changes the app's private files (an imported plan is `files/plan/active.json`) removes them before and after, since the instrumentation runs in the app's process and shares its files with the next test.

A test of tracked values on the Plan screen or in the Log types or reads numbers, so it uses the device's decimal separator on purpose: `@Config(qualifiers = "de-rDE")` shows 27,5 and accepts "12,5" and "12.5". An input's text is tested across a store emission, a scroll away and back, and a rotation (`StateRestorationTester`, with the focus cleared before the state is saved, as the device does), since each of the three replaced the text in one design or another. A test of what typing does types key by key, never the whole text in one change (`TrackedFieldsTest.typeKeyByKey`): a keyboard sends "1" before "1e9" is refused. A protection of the numbers (the typed text, the view model, the store's read, the limit of 200 items a day) is shown to bite by removing it, once, and watching its test go red; the report says which ones were. The same holds for the timer's protections (the receiver's action check, the exact alarm check, the notification permission check, the isolate of a label, the start rules, the timer store's plain integers and its size limit, the rest after a stored write and never over a timer started after its tap, the countdown removed with every timer that is forgotten).

A test of the timer bar or the shell drives the bar's clock with the Compose rule's: the elapsed time is `mainClock.currentTime` plus an offset, `autoAdvance` is switched off after the first composition, and each step advances the clock and then one more frame, which composes what the last tick read. That a tick composes nothing but the bar is shown by a count of the Plan list's compositions (`TimerShellTest`, a week list that counts its walks), with a control that a new state does compose it. Robolectric refuses to set its clock back and `System.currentTimeMillis` does not follow it forward, so a clock set during a timer is tested with the wall clock given as a function and on the device.

## Coverage

Set a floor and enforce it in the gate (`scripts/check.sh`), not in promises. Excluding files from the measurement is a design decision: flag it in the same commit and keep the excluded set tiny (an entrypoint with one statement, not "everything hard to test").

## Manual tests

Live checks the suite must never run are manual tests in `app/src/test/manual/` (the directory the automated tests use), one `MT-<nnn>-<slug>.md` beside its `.results` log, in the agent-ops `manual-test` format: one tool call per step, a `jq -e` or exact-shape expected result, a declared read budget, placeholders resolved from the gitignored `mise.local.toml`. They run at release (release-prep Step 4a), and a FAIL of a manual test that can run before publication refuses the tag. Each names what blocks its automation; the count of active files is tracked debt. Active: MT-001 (`MT-001-update-keeps-data.md`: a release installs over the previous one on a real phone and the app's data is intact), MT-003 (`MT-003-timer-alert-on-a-locked-phone.md`: a timer's finished alert arrives on a locked phone, with and without the alert sound, and Stop works from the lock screen; the same alert with the app in the background on the managed device is E2E-05, which runs in the gate), and MT-005 (`MT-005-import-through-the-picker.md`: a plan file chosen in the system document picker is imported, a cancelled pick changes nothing; the share-sheet half of the flow is E2E-08 and E2E-09, which run in the gate).

MT-001 cannot run before publication: it needs two published releases and the owner's phone, so it is first runnable once v0.2.0 is published, and it tests a release that already has its tag. So, settled here for every release before Phase 10:

- The owner runs it on the phone, at will after any release, and at the latest in Phase 10 (spec section 13.1), which parks for the manual tests.
- Until Phase 10, an empty `.results` file, or a last line about an older version, does not stop a tag. The `.results` file stays empty until the first run.
- A last line with `result=FAIL` is fixed by the next patch release, never by refusing or moving a tag; a `result=PASS` line for that patch must follow before any further minor release is tagged, so the lead parks under `## Blocked on user` in `GOAL.md` for that run instead of tagging.

MT-003 needs the owner's phone (the battery manager and a real Doze, spec R-2) and runs in Phase 10; like MT-001 until then, an empty `.results` file does not stop a tag.

MT-005 is a person's look at the system picker, which differs by device and Android version; it can run on an emulator or a phone, with a debug or a release build, and it does not need two releases. The rule above covers it too: until Phase 10 (or until Phase 9.2 automates the part of it an emulator can do), an empty `.results` file does not stop a tag, and a `result=FAIL` line is fixed by the next patch release.
