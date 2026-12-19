# Phase 10 report

Saved by the lead from the returned text, since the harness refused the agent its report file. Unchanged except that non-ASCII characters were replaced.


The branch carries 22 commits on top of `main`, 65 files changed. The `check:remote` run reported:

| Step | Time |
|---|---|
| fmt | 21 s |
| lint | 122 s |
| banned | 2 s |
| script tests | 399 tests in 29 s (359 before) |
| test | 29 s |
| cover | 167 s, 866 unit tests, no failures, none skipped (808 before), every `@Test` accounted for; line coverage 99.26% and 99.21% |
| build | 98 s |
| e2e | 295 s, 18 device tests passed (17 before) |
| arch | 6 s |

Total about 12 minutes. `mise run mt:reboot -- --no-record` also passed (8 steps) on the second machine's emulator.

## Per deliverable

**A. Backup rules.**
- The files are `res/xml/data_extraction_rules.xml` (Android 12 and later) and `backup_rules.xml` (below). Both are named in the manifest, and the `build` step's manifest check now fails if either attribute is missing or points elsewhere.
- I read both Android pages directly. A rule path takes no wildcard and no `..`, so `plan/active-*.json.tmp` and `datastore/*.tmp` cannot be written as exclusions. The rules are an include list: the plan, the progress, and the settings. That leaves out the timer, the reset notice, the set-aside plan, and every temporary file.
- Lint refuses an exclude that no include covers, so only `plan/active.json.bad` is also written as an exclude, as a guard.
- Tests: `BackupRulesTest` (9 tests); `mise run mt:backup` plus its 24 script tests; a new manual test MT-006. On the emulator, `bmgr backupnow`, an uninstall and an install brought back exactly the three kept files with identical SHA-256 and none of the six excluded kinds. With the rules changed to include `.`, it failed on `datastore/timer.json` coming back.
- The spec callouts for section 6, section 7 and fact X-9 record what I read and from which pages.
- `lastReminder` decision: no code change. The scheduler already ignores a `lastReminder` that is ahead of now. One from the past holds back only the reminder of that same session, which the other phone already handled. Three tests in `ReminderSchedulerTest` pin this. They would also pass without the Phase 10 work, since the rule already existed.

**B. Number inputs.**
- The refusal and "Could not be saved." now call `bringIntoView` when they appear.
- The Scaffold got `imePadding`, because the window does not resize for the keyboard edge to edge. On the managed device the last input's refusal did sit behind the keyboard before the change.
- A `FocusMemory` kept on the Plan screen gives the input back its focus after a rotation.
- The input now carries `error` semantics and the refusal line is a polite live region.
- Tests: `NumberInputAccessTest` (Robolectric, 12 tests) and the device test `NumberInputTest`. It sets `show_ime_with_hard_keyboard`, waits for a real keyboard height, and asserts that the input and the refusal both end above the keyboard. It failed before `imePadding` and passes after. It is not a numbered E2E case, because the spec caps that list at 13.
- Breaking `bringIntoView` or the focus restore once made the matching tests fail.

**C. Accessibility pass.**
- Navigation labels have their own style: one line, auto-sized from 12 sp down to 6 sp. `NavigationLabelsTest` first failed on exactly "Notes" breaking at 320 dp and font scale 2.0.
- Week-strip day buttons were 40 to 43 dp wide on narrow screens. They are at least 48 dp now and the row scrolls sideways.
- Text contrast was already at least 4.5 to 1 in both themes. What fell short was control outlines: the divider colour `line` is about 1.3 to 1. Outlines now use `muted`.
- `AccessibilityAuditTest` and `ContrastTest` cover the four screens, both themes, font scale 1.0 and 2.0, at 320 dp and 411 dp.

**D. About and user docs.**
- About is the last group in Settings. It shows the name and version, the offline/collects-nothing statement, the repository address as plain text that opens nothing, and a button that shows the full licence texts.
- I read the licence of every one of the 105 runtime modules from its POM: all Apache 2.0 except one empty Guava module that names none. The texts ship as assets.
- `docs/user-guide.md` covers installing, updating, writing a plan, and what is stored and backed up. `UserGuideTest` parses its example plan and checks its links, permissions and file names against the code.

**E. Release-build timing** on a non-debuggable build with a throwaway key. I deleted the key and its signed APKs on the second machine afterwards. The key was never read from the owner's secrets.
- Bar: a start above 5 s or a write above 1 s with realistic data, a year of daily use.
- A year of daily use (124 KB): start 1.9 to 3.1 s, keystroke write 0.32 to 0.50 s. Nothing is slow by the bar, so no fix.
- At 2 MB of progress (decades of use): start 5.8 to 8.0 s, write 1.8 to 2.3 s. Extrapolating linearly from two sizes (inferred, not measured), the write passes 1 s near 0.9 MB and the start passes 5 s near 1.3 MB. That is seven to ten years at this plan's density of six tracked values a day. I stopped there, as the goal says: no streaming read.
- The debug build on the same machine is 2 to 3 times slower everywhere (e.g. 17.8 s median at 2 MB). Spec section 6 has the full table beside the earlier debug figures.
- Method: my first approach polled `uiautomator dump`, which takes 2.1 s per dump, so I discarded those figures. The final starts are timed with a throwaway log line, never committed, in builds of the same commit.
- A dense file made right at the 2 MiB limit was refused on the first keystroke ("Could not be saved") because the app writes `45` as `45.0`. The reported dense file was shrunk to stay writable.

**F. Same-id import notice.** Implemented in `ImportFlow` and `ImportDialogs`, with `ImportSameIdTest`. Breaking the check once made two tests fail. `MainActivityShareTest` now legitimately expects the new line, because its two fixtures share an id.

**G. Notification state once.**
- A single Notifications group replaces the state lines in the Reminders and Timers groups.
- The app's own permission decides which text and button show. When it is allowed but the reminders' channel is switched off, the group says so, with the reminders' button.
- Tests: `SettingsNotificationsTest` (new), plus updated Reminders and Timers tests and MT-002, MT-003 and MT-004 steps.

**H. Release jobs.**
- `.github/workflows/release.yml` changed by 15 added lines and no deleted lines. I validated it with jactionlint (prints nothing).
- Added `install_args: usage` and `MISE_TASK_RUN_AUTO_INSTALL: "false"` in the guard job.
- Added `install_args: usage java` and the same env in the build job.
- Added a header comment. `publish` installs no tools and is unchanged.
- Why the env var: `mise run` installs every missing tool in `mise.toml [tools]`. On the second machine, `install_args` alone still pulled in node, pnpm and shellcheck. With the env var set, only `usage` (guard) or `usage` and `java` (build) were present, and the release script entry points and `mise run gradle` ran.
- `ci.yml`, secrets, caches and `cache-mode` are untouched. I could not rehearse a full tag run; the real test is the v0.8.0 release.
- `docs/release.md` has a paragraph on this.

**I. `e2e` device guard.** The device choice moved into `scripts/lib/e2e-device.sh` with 16 script tests. An emulator is taken only when it has finished booting, its `pm list packages` lists `package:android`, and neither that list nor `dumpsys package` holds the app. When that cannot be shown the step fails with the reason and never picks the device.

**J.** `docs/phases/10/template-issue.md`. Running the README's own grep in a clean clone of the template finds five non-placeholder hits: the `phase-<n>/<slug>` branch notation in `CLAUDE.md`, the ledger row in `docs/progress.md`, `MT-<nnn>-<slug>.md` in `TESTING.md`, and the README's own line. `<testdir>` is also missing from the pattern. Nothing was filed.

**K.** `CHANGELOG.md` now has `## [0.8.0] - 2026-12-18` with a lead-in and a new empty `[Unreleased]` above it; `mise run changelog:section -- 0.8.0` prints it. I reread each sentence against the code.

## Decisions the lead and owner may reverse
- The cloud-backup section sets `disableIfNoEncryptionCapabilities="true"`. A phone without a screen lock then makes no cloud copy; phone-to-phone transfer is unaffected.
- The backup is an include list, so a future store file is left out until a rule names it. K-20's "all four stores" now means the three that are the user's own.
- `lastReminder` is not cut out of the backup, because a rule file cannot do it and the existing scheduler rule is already correct.
- Navigation labels are smaller (12 sp, was 15 sp) and shrink further to fit.
- Control outlines use `muted` instead of the divider colour.
- The week strip scrolls sideways on screens under about 392 dp wide.
- The notifications group has its own place in Settings. When the app's permission is allowed but the reminders' channel is off, it says only the channel is off.
- About lists libraries by family: AndroidX, Kotlin/kotlinx, JSpecify, Guava's ListenableFuture.

## Open points
- I did not run TalkBack. The semantics are set and tested, but the input keeps its `contentDescription` as before. TalkBack may say the description in place of the typed value. The QA lane should check this with TalkBack on.
- The cloud transport of Google Play services and a phone-to-phone transfer are not on the emulator image. `device-transfer` and the Android 11 file are held equal to the cloud section by `BackupRulesTest`, not shown by a transfer. MT-006's human half is a person's.
- I did not try Obtainium; the guide says so.
- Two earlier Dependency-metadata runs failed: one on the known "plugin not found" flake, one on my own detekt error in `UserGuideTest`, fixed in a later commit. The latest run on `cada088` is green.
- A leftover `adb` server from the gate run was killed by its process id, and no emulator or daemon of mine remains.

I did not edit `GOAL.md`, `docs/progress.md`, or any ruleset, hook or release script. `bd` was read only.
