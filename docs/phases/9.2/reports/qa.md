# Phase 9.2 (emulator-manual-tests) -- QA lane report

Saved by the lead from the returned text, since the harness refused the agent its report file. Unchanged except that non-ASCII characters were replaced.


**Verdict: NEEDS WORK.** HEAD `68b2171` is green: one whole remote gate, CI's `check`, every new device test five times in a row, and the reboot and update scripts PASS on the second machine's emulator. The tree was clean before and after every run. Three blocking findings stand:
- **Security finding 1 (CONFIRMED):** `mt-reboot.sh` runs device text as code on the host. Four of the four values that reach `$(( ))` or `sed` executed a planted payload.
- **Code-review finding 1 (CONFIRMED):** `TESTING.md` contradicts `MT-005.md` on whether an empty `.results` file stops a tag.
- **QA finding 3 (raised from ADVISORY):** "refuses an emulator that already has the app" is false on the device. HEAD's guard missed a copy installed for another user and an emulator still booting, and its clean-up then removed the other user's copy. That sentence goes into the permanent 0.7.2 notes.

Every lane fix I tried is a patch under `build/qa-9.2/patches/` that applies to HEAD. With all of them combined, the whole gate is green on the second machine (8 steps, 352 script tests, 808 unit tests, 17 device tests).

## What I ran

### 1. Baseline: one whole remote gate on HEAD
- `mise run check:remote --log build/qa-9.2/gate-baseline.log` on `68b2171`, with `git status --porcelain` empty before and after: exit 0, "check.sh: all OK", 536 s.
- Step times: fmt 15, lint 21, banned 1, test 19, cover 157, build 3, e2e 309, arch 6 seconds.
- Counts: "script tests: 327 ran, 327 passed, 0 failed"; "unit tests: 808 ran in 66 result files, 0 failed, 0 skipped, every test of app/src/test"; "e2e: every instrumented test in app/src/androidTest ran and passed (17 tests)".
- Line coverage: whole app 99.1887%, `domain` 99.2647%.
- CI on `68b2171` (run 50295493350): success; e2e 297 s, cover 93 s.
- `:app:compileDebugAndroidTestKotlin` succeeds in my clone on the second machine. The IDE's "No value passed for parameter 'plan'" marker is stale, as the code-review lane said (its command 1).

### 2. The new device tests, five times in a row each, then each feature broken once
I ran these on my own read-only emulator on the second machine, booted from the managed device's definition, using the code-review lane's command 2 (`connectedDebugAndroidTest` filtered to one class).

| Class (tests) | Runs | Per-test times (s) |
|---|---|---|
| `PlanPickerTest` (E2E-11, E2E-12) | 5 of 5 green | E2E-11 21.3 to 23.6; E2E-12 7.5 to 8.4 |
| `FilesShareTest` (E2E-13) | 5 of 5 green | 10.9 to 12.7 |
| `NotificationPermissionTest` (E2E-07, E2E-05, E2E-06) | 5 of 5 green | E2E-06 67.1, 67.2, 68.4, 69.4, 85.6; E2E-07 about 23.5; E2E-05 about 15 |

E2E-06 in CI on this branch: 46.3, 82.3, 55.8 and 101.6 s with the new 40 to 100 s window (HEAD's run is the 101.6). It was 131.8 s on `765ca34`, before the change. Every run passed, so the steps before the alarm stayed inside the window each time. Those steps were not timed separately.

Each feature broken once in my clone (each change reverted after its run):

| Break | Result |
|---|---|
| Picker result dropped (`MainActivity.kt:70`) | E2E-11 red at `PlanPickerTest.kt:142` (waiting for "Import this plan?"); E2E-12 red at `:191` |
| Import reads the bundled sample, not the picked file | **E2E-11 stays green** (code-review finding 3 CONFIRMED); E2E-12 red at `:191`. With patch 05, E2E-11 goes red: "contains 'Picked Week' ... is not displayed". Patch 05 is green 3 of 3 on unbroken code. |
| A refusal that falls back to the sample (`ImportFlow.kt` Refused branch) | E2E-12 red at `:200` (waiting for "E2E Small Plan"); E2E-11 green |
| The share's grant path refused (system providers refused in `sharedPlanOf` only) | E2E-13 red at `FilesShareTest.kt:85` (waiting for "Import this plan?"); `PlanPickerTest` green as the control |
| Reminder not posted by the alarm (`ReminderReceiver` ignores its action) | E2E-06 red after 251 s: "java.lang.AssertionError: the reminder appears before its session"; E2E-05 and E2E-07 green |
| Boot receiver removed (`BOOT_COMPLETED` deleted from the manifest), `mt:reboot` | exit 1 after 262 s: "FAIL  rearmed   after the restart the alarm manager holds no reminder alarm, and the app was not started" |

Every timed-out device test printed only "ComposeTimeoutException: Condition still not satisfied after 60000 ms". Only the stack line says what it was waiting for (finding 7).

### 3. Security finding 1: reproduced harmlessly
- The lane's two shell commands, as written: both print INJECTED (bash 5.3.15, GNU sed 4.9).
- I then ran HEAD's real `scripts/mt-reboot.sh` (`usage bash`, from a throwaway clone) against a fake `adb`, extended to answer a literal string. Four values were tried, each a payload that creates its own marker file in my scratch directory if it is ever run.

| Value | HEAD | With patch 01 |
|---|---|---|
| clock (`now_s`) | MARKER CREATED; FAIL armed ("the alarm is for ... not for the due time 420000 ms") | no marker; "FAIL  seed      the device's clock did not answer a number of seconds" |
| clock after the restart (`back_s`, `:151`) | MARKER CREATED ("[: ...: integer expected", then the FAIL message evaluates it) | no marker; FAIL restart "...after the restart" |
| session start (`sed` with `/e`, `:114`) | MARKER CREATED; the seed step even PASSes, printing the payload as the start | no marker; "FAIL  seed      the device did not answer the session's start as HH:MM" |
| notification `when` (`:182`) | MARKER CREATED; FAIL posted "posted 1797589380 seconds BEFORE its time" | no marker; FAIL posted "...is not a number of milliseconds" |
| version name (`:103`, `:85`) | not executed; the run PASSes and writes the raw text into the results line | no marker; "FAIL  install   the device reports a version name that is not one", line says `version=invalid` |

- The lane's literal shape `a[$(...)]` does not fire under the script's `set -u` ("a: unbound variable"). Any array that is set does: `BASH_VERSINFO[$(...)]` ran and evaluated to a valid number. The finding stands.
- Patch 01 also adds five `raging` script tests. On HEAD, four fail with "expected nothing at .../ran" (the payload ran) and the version test fails on its FAIL and `version=invalid` checks. With the patch, all 30 `mt-reboot` tests pass. Shellcheck: 0 findings.

### 4. Security findings 2, 3, 4 and code-review finding 6
On my own emulator (the lanes' commands, with the app as the only thing installed):
- `adb install`, twice, no `-r`: "Success" twice; `firstInstallTime` unchanged, `lastUpdateTime` moved. A plain install replaces. The fake's `INSTALL_FAILED_ALREADY_EXISTS` (`fakes/adb:75-79`) is not what the platform does.
- `adb install -R` over it: "INSTALL_FAILED_ALREADY_EXISTS". adb passes `-R` through.
- A copy installed for user 10 only:
  - `pm path` (HEAD's check, `device.sh:94`) prints nothing, status 1, which HEAD reads as "not installed".
  - `pm list packages` lists it and `dumpsys package` has its block.
  - HEAD's own sequence (`adb install`, then `adb uninstall`) left user 10 with no copy.
- `pm path` while the emulator boots (code-review command 6), with the app installed: for about 16 s `adb` says `device` and `sys.boot_completed` is empty. In that window `pm path` printed nothing with **status 0**, and `pm list packages` did not list `package:android`.
- Patch 02, on the device:
  - It refuses an emulator that has the app (exit 2, app kept) and a copy of another user only (exit 2, user 10's copy kept).
  - A full `mt:reboot` run PASSes (C1 below).
  - Its six script tests all run to PASS (exit 0) against HEAD's scripts with a fake that replaces like the platform. That means HEAD installs over the other copy, seeds it, and uninstalls it.

Security command 3, on the second machine: `ANDROID_ADB_SERVER_PORT=15999 adb devices` printed "daemon not running; starting now at tcp:15999" and listed that machine's emulator. Then `adb -P 15999 kill-server`. CONFIRMED: behind a missing tunnel, adb starts a server of the machine it runs on and lists that machine's devices.

Security finding 4, read-only `gh` only:
- `gh release list --help` offers `--exclude-drafts` and `--exclude-pre-releases`, so drafts are listed by default; the script's call (`mt-update.sh:130`) passes neither.
- No draft or pre-release exists today (v0.1.0 to v0.7.1 are all published).
- `gh api .../releases/tags/<tag> --jq '[.draft,.prerelease,.immutable]'` gives `[false,false,false]` for v0.1.0 to v0.7.0 and `[false,false,true]` only for v0.7.1. **The security lane's check requires `true` for immutable, so it would refuse v0.7.0 and the default run would FAIL** (finding 8). Patch 03 uses the code-review lane's `isDraft or isPrerelease` form: `false` for both real tags, and U4 below PASSes with it.

### 5. `mt:reboot` and `mt:update` end to end on the second machine's emulator
- **R1, HEAD, `mise run mt:reboot -- --no-record`:** exit 0, 370 s.
  - All 8 steps PASS: restart finished 309 s before the reminder's time; reminder posted 0 s after its time.
  - The boot's broadcast history (`dumpsys activity broadcasts history`) holds one `BOOT_COMPLETED`, one `LOCKED_BOOT_COMPLETED`, no `TIME_SET`, no `TIMEZONE_CHANGED`. The only record naming `.alerts.SystemEventReceiver` is the `BOOT_COMPLETED` one.
- **R2, boot receiver removed, `--results` to a scratch file:** exit 1, 262 s, "FAIL  rearmed ...". The app was removed again and nothing was left on the host.
  - Its results line: `result=FAIL ... live=6 failed=1 reminders=on lead=15 restarted=<time> unlocked=not-needed reminder=none opened=not-run restored=not-needed note="emulator; ..."`. It does not say which step failed or why (code-review finding 8 CONFIRMED).
  - With patch 10 the line ends `step=rearmed detail="after the restart the alarm manager holds no reminder alarm, and the app was not started"`.
- **C1, the combined patch's `mt-reboot.sh` (patch 12 included):** exit 0, 417 s, all 8 steps PASS. `rearmed` now reads "the boot completed broadcast reached the app's receiver, which set the alarm again, with the app not started", taken from the real history. Its line has `reminder=0s`.
- **`mt:update`** runs from this machine through `ssh -o ExitOnForwardFailure=yes -N -L 127.0.0.1:15037:127.0.0.1:5037` to the second machine; the tunnel was stopped by process id at the end. U5 is not in the table: `--debug-apk` was not run, because I have no local debug build with a higher version code.

| Run | Result |
|---|---|
| U1: HEAD, `--no-record` | exit 0, 50 s, 10 steps PASS (v0.7.0 -> v0.7.1) |
| U2: wrong checksum, from a `gh` wrapper that changed one digit of the downloaded `.sha256` locally (the release untouched) | exit 1, 5 s: "yawta-0.7.0.apk: FAILED", "FAIL  checksum  yawta-0.7.0.apk does not match its .sha256 file". Nothing was installed and the download directory was removed. The line says `checksum=none ... install=none data=none` and not which step failed. |
| U3: code-review command 9, two fake crash lines planted with `log -p e -t AndroidRuntime`, then HEAD | exit 1: "FAIL  launch    the new version crashed" although nothing crashed (CONFIRMED). The app was removed afterwards. |
| U4: the combined patch's `mt-update.sh`, the planted crash still in the log | exit 0, 57 s, 10 steps PASS; the device step names "the one at localhost:15037" |

Refusals:
- Two emulators, no `--serial`, real: exit 2, "adb lists more than one emulator (...): name one with --serial (nothing was changed)".
- An emulator that has the app, real, HEAD: exit 2, app kept.
- A phone: the fake `adb`'s script tests `test_sad_a_phone_is_refused_even_when_named` and `..._alone_is_refused_without_a_name` pass on Windows and Linux (exit 2, the phone only asked `getprop`).
- No refusal recorded a line in `.results`.

### 6. Code-review finding 1: `TESTING.md` against `MT-005.md` and the `.results` files
- `TESTING.md:89`: "until Phase 10 (or until Phase 9.2 automates the part of it an emulator can do), an empty `.results` file does not stop a tag". Phase 9.2 has automated that part, so read literally the exemption has ended, and the empty `MT-005-import-through-the-picker.results` would stop v0.7.2.
- `MT-005.md:8` says the opposite: "Until then an empty `.results` file does not stop a tag", where "then" means a release that changes how the app opens the picker or reads a shared file. That is the contradiction.
- `TESTING.md:84-85` judge "a last line" and "a `result=PASS` line". `MT-001.results` and `MT-004.results` now each end in a `runner=script` line (an emulator PASS of 0.7.0 -> 0.7.1, and a debug `0.0.0-dev` PASS). Nothing says whether such a line is the phone run these rules mean, so a script PASS could be read as settling a phone FAIL.
- `TESTING.md:79`'s Active list is stale: it names neither `mt:update` for MT-001 nor E2E-11 to E2E-13 for MT-005.
- Patch 06 has the corrected sentences:
  - Rule 89 now says what `MT-005.md:8` says.
  - A new bullet after rule 85: these rules read only `runner=human` lines, and a script line never stands in for the phone run. A script's FAIL refuses the tag when the script can run before publication (`mt:reboot`); otherwise (`mt:update`) the next patch release fixes it. That last part is a policy choice for the owner.
  - The Active list is updated.

### 7. The 0.7.2 notes and the release guard
- `mise run changelog:section -- 0.7.2`: exit 0, prints the section.
- Claims checked against what I ran:
  - "makes their own files in Downloads and remove them": true for every run here. I found 0 `yawta-e2e-*` files after about 30 runs, 8 of them failing. A killed test process was not tried; patch 09 says "when each test ends".
  - "It refuses a device that is not an emulator": it refuses a device that does not report `ro.kernel.qemu` as 1 (patch 09).
  - "and an emulator that already has the app": **false on the device** (section 4, finding 3).
  - "set again by the boot broadcast": true in both boots I read. The script does not check it (code-review finding 5); patch 12 makes it check.
  - "untouched and still read by the new version": the data step compares after `MY_PACKAGE_REPLACED` may have run, and "still read" rests on file contents (code-review finding 9; patch 09 rewords both).
  - "a plan file chosen in the document picker ... becomes the plan": true of the code, which patch 05 shows by picking a renamed copy; HEAD's test cannot tell (finding 4).
- `release:guard`: in a throwaway clone, a local tag `v0.7.2` on `68b2171` with `--main 68b2171 --releases <the real list>` passed conditions 1, 3, 4 and 5 (version 0.7.2, code 7002, greater than the 8 releases, a `[0.7.2]` section, empty `[Unreleased]`). Against the real `origin/main` only condition 2 fails today ("is not on origin/main"), which it must until the merge.

### 8. Script tests

| Where | Tree | Result | Time |
|---|---|---|---|
| Windows (this machine) | HEAD | 327 ran, 327 passed | 192 s |
| Linux (second machine) | HEAD | 327 ran, 327 passed | 20 s |
| Windows | combined patch | 352 ran, 352 passed | 205 s |
| Linux | combined patch | 352 ran, 352 passed | 21 s |

On Windows the slowest are the `mt-` cases, about 17 s each.

### 9. Tired-person cases
- **Wrong arguments** (real scripts, fake `adb`):
  - An unknown flag (`--minute 5`) and a stray word give "Error: unexpected word", exit 1. The headers promise exit 2 for a bad flag (finding 9).
  - A typo in `--serial`, `--minutes 31`, `--settle soon`, and an existing `--dir` give exit 2 with a clear message and no device change.
  - `--from v0.7.1 --to v0.7.1` FAILs at download (exit 1).
  - `--to` alone on HEAD FAILs (exit 1) after the device step instead of refusing (code-review finding 12; patch 08 refuses it before anything runs).
- **A run while a gate runs there:** the gate side refuses. `check:remote` while my emulator and Gradle ran there: exit 2, "a gate, a Gradle daemon, or an emulator is already running there". The script side has no guard (finding 6, from the code; not run, since it would put two heavy runs on one machine).
- **No emulator at all:** exit 2, "adb lists no usable emulator: boot one ... (nothing was changed)".
- **The emulator killed in the middle** (whole process group, during the settle wait after `armed`):
  - HEAD's run ended 18 s later, exit 1. It printed "adb: device '<emulator>' not found", four "a command failed near line 40 / 51 / 136 / 136" lines, "the app could not be removed ...; remove it by hand", and "FAIL (4 steps, 0 failed)", with no FAIL step line.
  - Its results line: `result=FAIL ... failed=0 reminders=on lead=15`.
  - On the host the scratch directory was removed; on the device, the app stays until removed by hand (finding 10).
- **Leaked scratch directories:** HEAD's three refusals in the same batch (an emulator with the app, two emulators, no emulator) each left an empty `/tmp/tmp.*` directory on the second machine (code-review finding 12). The combined patch's two refusals left none. I removed the three.

## Findings

1. **BLOCKING -- the scripts run device output as code on the host** (security finding 1).
   - Where: `scripts/lib/device.sh:100`, `:161`; `scripts/mt-reboot.sh:110-114`, `:150-151`, `:180-182`; and the version name at `:103` and `:85`.
   - Evidence: section 3. Four of four evaluated values ran their payload; the version name is written raw into a tracked file.
   - Fix: patch 01, tested.
2. **BLOCKING -- the release rules for manual tests contradict each other** (code-review finding 1).
   - Where: `TESTING.md:89` against `app/src/test/manual/MT-005-import-through-the-picker.md:8`; `TESTING.md:84-85` say nothing about `runner=script` lines.
   - Evidence: section 6. The lead meets these rules at the ship.
   - Fix: patch 06.
3. **BLOCKING (raised from the lanes' ADVISORY) -- the "app already installed" guard fails open on the device, and the permanent 0.7.2 notes promise it** (security finding 2, code-review finding 6).
   - Where: `scripts/lib/device.sh:94` (`pm path`), the installs without `-R` at `scripts/mt-reboot.sh:98` and `scripts/mt-update.sh:186`, `finish` at `scripts/mt-reboot.sh:70-71` and `scripts/mt-update.sh:100-101`, `CHANGELOG.md:16`, `TESTING.md:95`.
   - Evidence (section 4):
     - Another user's copy is invisible to `pm path`.
     - While booting, `pm path` answers empty with status 0 for about 16 s.
     - A plain `adb install` replaces the app, and HEAD's install-then-uninstall sequence removed user 10's copy.
     - The fake models a refusal the platform does not make.
   - Why BLOCKING: the sentence becomes permanent at the tag (the Phase 3 lesson). I raise it for that sentence: on a phone the emulator check still holds.
   - Fix: take patch 02 (tested on the device: C2 and C3 refuse, C1 and U4 PASS), or remove the claim from the notes and `TESTING.md:95` before the tag.
4. **ADVISORY -- E2E-11 cannot tell the picked file from the bundled sample** (code-review finding 3).
   - Where: `PlanPickerTest.kt:122`, `:158`, `:164`.
   - Evidence: E2E-11 stayed green with the import reading the bundled sample.
   - Fix: patch 05 goes red there and is green 3 of 3 on unbroken code. It also asserts the plan's name in the question before the third pick is confirmed (security finding 5) and replaces the empty banner check at `:202` (code-review finding 2: the banner is drawn only at `PlanScreen.kt:99`).
5. **ADVISORY -- `rearmed` cannot tell what set the alarm** (code-review finding 5).
   - Where: `scripts/mt-reboot.sh:158-169`.
   - Evidence: confirmed as a gap in the script, but not seen in practice. Two boots' histories hold no `TIME_SET` or `TIMEZONE_CHANGED`, and the receiver got `BOOT_COMPLETED`.
   - Fix: patch 12 requires `BOOT_COMPLETED DELIVERED` to `.alerts.SystemEventReceiver` and fails on a delivered clock or zone change. It PASSes on the device (C1), and its 2 tests are red on HEAD.
6. **ADVISORY -- nothing stops an emulator script from taking a gate's emulator**.
   - Where: `scripts/lib/device.sh:68-97` (no busy check), against `scripts/lib/remote-gate.sh:50-60`, which refuses only the other way (shown).
   - Risk: during a `check:remote` the managed device is listed without the app until Gradle installs it. In that window `mt:reboot` would take it, install, seed, and restart it under the gate.
   - Not run (it would put two heavy runs on one machine). Fix: refuse when a gate or Gradle daemon runs on the machine where the script runs, and say so in `TESTING.md`.
7. **ADVISORY -- the new device tests' timeouts do not say what they waited for**.
   - Where: `PlanPickerTest.kt:88`, `FilesShareTest.kt:73`.
   - Evidence: every red run in section 2 printed only "Condition still not satisfied after 60000 ms".
   - Fix: pass a description to `waitUntil` naming the text. INFERRED that the pinned Compose test API has the overload; check it before relying on it.
8. **ADVISORY -- the security lane's published-release check would refuse v0.7.0**.
   - Where: `docs/phases/9.2/reports/security.md:113`.
   - Evidence: `immutable` is `false` for every release before v0.7.1.
   - Fix: patch 03 uses the code-review lane's `isDraft or isPrerelease` check plus the list flags (code-review finding 7, security finding 4). Its two checks are each red when removed, and it ran green against the real releases.
9. **ADVISORY -- `usage`'s own argument errors exit 1, while both headers promise 2 for a bad flag**.
   - Where: `scripts/mt-reboot.sh:28-29`, `scripts/mt-update.sh:44`.
   - Fix: reword the headers, or map the status.
10. **ADVISORY -- a killed emulator gives a FAIL that says less than any PASS**.
    - Where: the ERR trap at `scripts/mt-reboot.sh:93` fires once per function level, and names lines of `device.sh` (40, 51); no FAIL step line is printed; the results line says `failed=0`.
    - Fix: patch 10 makes the line say `step=error`, `failed=1` and why, and fixes code-review finding 8 (step and reason on FAIL; `reminders` and `lead` only once seeded; `reminder=<n>s`; a failed clean-up counts). It does not add a FAIL line to the terminal output; one line in `dev_outcome` would.
11. **ADVISORY -- `mt:update` blames the new version for an old crash; the scripts leak a scratch directory on every refusal; `--to` alone does not refuse** (code-review findings 9 and 12).
    - Where: `scripts/mt-update.sh:251`; the trap at `scripts/mt-reboot.sh:94` and `scripts/mt-update.sh:125`; `scripts/mt-update.sh:129-135`.
    - Evidence: U3, and the three leaked directories.
    - Fix: patch 08 (`logcat -c` before the update, the EXIT trap before the device is looked at, `--to` needs `--from`), tested on the device (U4, C2, C3) and by 4 tests red on HEAD. Its seed checks (code-review finding 9) are not moved.
12. **ADVISORY -- the release notes and docs claim more than the code**: `CHANGELOG.md:15-17`, `TESTING.md:95`, `TESTING.md:97`, `CLAUDE.md:222`, `MT-001.md:8`, `scripts/mt-update.sh:35-36` (security finding 7, code-review finding 9). Patch 09 rewords them.
13. **ADVISORY -- the tunnel recipe falls back to this machine silently** (security finding 3). Command 3 confirmed it. Patch 04 rewrites the recipe in `CLAUDE.md:223` and `TESTING.md:97`, and the device step now names the adb server it drives (U4 printed it).
14. **ADVISORY -- `test_raging_a_reminder_later_than_the_grace_is_no_pass` never reaches the branch it is named for** (simplify item 6).
    - Where: `scripts/tests/cases/mt-reboot.sh:167-174`.
    - Evidence: at HEAD it reaches `:179`. Simplify's version passes; with `mt-reboot.sh:184` removed, the script **PASSes a reminder posted 121 s late** (exit 0) and the test goes red.
    - Fix: patch 07.
15. **ADVISORY, pre-existing -- the `e2e` step's own guard has the same fail-open check**: `scripts/check.sh:455`, so the device facts of finding 3 apply. Not patched (outside this phase); file a follow-up issue.
16. **ADVISORY -- a fixture phone serial carries a real maker's prefix** (security finding 6). Patch 11 replaces it with a synthetic one; the owner may confirm instead.

## The other lanes' blocking findings
- **Code-review 1: CONFIRMED** (section 6; patch 06).
- **Security 1: CONFIRMED** (section 3, the real script against the fake `adb`, markers created; patch 01 tested).

## The other lanes' advisory findings
- **Code-review:**
  - 2, 3, 6, 7, 8, 9, 12 CONFIRMED by runs or code (above).
  - 5 CONFIRMED as a gap; not observed.
  - 4 not run: no device with more than one share target.
  - 10 and 11 are doc and spec wording I did not change. Patch 05 brings E2E-11 closer to MT-005's step 4 (the name in the question).
- **Security:**
  - 2, 3, 4, 7 CONFIRMED; 4's proposed immutability check REFUTED as a fix (finding 8).
  - 5: the unchecked third pick is fixed by patch 05; leftovers were not seen in about 30 runs; `IS_PENDING` not done.
  - 6: patch 11.
- **Simplify:** item 6 CONFIRMED (patch 07). Items 1 to 5 and 7 to 18 are refactors I did not apply.

## GOAL stage 2 deliverables

| Deliverable | Status |
|---|---|
| MT-005 as a device test | Met: E2E-11 and E2E-12, 5 of 5. Gap: finding 4. |
| Files app share | Met: E2E-13 (the real grant), 5 of 5, red with the grant refused. |
| `mt:reboot` | Met: PASS on the second machine's emulator; script tests; `TESTING.md` says when to run it. Defects: findings 1, 3, 5. |
| `mt:update` | Met: two published releases, `.sha256` and certificate checked, no signing input read, PASS. Defects: findings 3, 8, 11. |
| E2E-06 shortened | Met: the real alarm posts the reminder (red with the receiver broken). `e2e` times: 309 s on my HEAD gate, 259 s on the combined gate, 297 s in CI. The implementer's 284 -> 269 s is within the run-to-run spread I saw. |
| Five in a row; listed in `TESTING.md` and spec section 11; manual tests say what is automated | Met, apart from finding 2's contradiction. |
| Version and changelog | Met: `[0.7.2] - 2026-12-18` with a lead-in; the version name comes from the tag. Wording: finding 12. |
| Acceptance (CI, gate, reboot script, clean tree) | Met on HEAD. |

## Patches under `build/qa-9.2/patches/`
Each applies to HEAD with `git apply --check`.

| Patch | Lane findings | What it proved |
|---|---|---|
| `01-sec1-device-values-are-data.patch` | security 1 | No payload runs, each step FAILs, the version is recorded as `invalid`. On HEAD, 4 of 5 values ran their payload; its 5 tests are red on HEAD; 30/30 with it. |
| `02-sec2-cr6-guard-fails-closed-and-removes-only-its-copy.patch` | security 2, code-review 6 | The guard checks the boot, a positive control and every user; installs with `-R`; the clean-up removes only its own copy; the fake now replaces without `-r` like the platform. Device: refuses an installed app and another user's copy. Its 6 tests reach PASS on HEAD (HEAD replaces and removes the other copy); 51/51 with it. |
| `03-sec4-cr7-published-releases-only.patch` | security 4, code-review 7 | Drafts and pre-releases are refused. Each check is red when removed; real `gh` answers `false` for both tags; U4 PASS. |
| `04-sec3-adb-server-named-and-tunnel-recipe.patch` | security 3 | Safe tunnel recipe; the device step names the adb server. Its test is red without the change; U4 printed the tunnel's server. |
| `05-cr2-cr3-sec5-picker-test-tells-the-picked-file.patch` | code-review 2 and 3, security 5 | E2E-11 goes red when the import reads the bundled sample (green on HEAD's test); green 3/3 on unbroken code and in the combined gate. |
| `06-cr1-testing-release-rules.patch` | code-review 1 | The corrected `TESTING.md` sentences (docs). |
| `07-simplify6-grace-test-reaches-its-branch.patch` | simplify 6 | The test reaches `:184`; red with `:184` removed, when the script PASSes a reminder 121 s late. |
| `08-cr9-cr12-update-log-trap-to-alone.patch` | code-review 9 and 12 | Stale crash: HEAD FAIL (U3) -> PASS (U4). No leaked scratch directories (3 from HEAD, 0 patched). `--to` alone is refused. 4 tests red on HEAD. |
| `09-sec7-cr9-claims-no-stronger-than-the-code.patch` | security 7, code-review 9 | Claims in the notes and docs no stronger than the code (docs). |
| `10-cr8-results-line-names-the-failed-step.patch` | code-review 8 | FAIL and BLOCKED lines name the step and why; the error exit counts as a failed step. 4 tests red on HEAD; C1's line reads `reminder=0s`. |
| `11-sec6-synthetic-phone-serial.patch` | security 6 | A synthetic serial; tests green. |
| `12-cr5-rearmed-proves-the-boot-broadcast.patch` | code-review 5 | `rearmed` requires the boot broadcast delivered to the receiver. Matches the real history format; C1 PASS on the device; 2 tests red on HEAD. |
| `combined.patch` | all of 01 to 12, merged (11 files, +576 -71) | Whole gate green on the second machine: throwaway local branch `qa/9.2-combined` (commit `96b5690`, never pushed, deleted), `check:remote`, exit 0, 525 s. Steps: fmt 17, lint 42, banned 1, test 22 (352 script tests), cover 166 (808 unit tests, coverage 99.1887% / 99.2647%), build 3, e2e 259 (17 device tests), arch 6. Also 352/352 on Windows and Linux; shellcheck 0 findings in 53 files; C1, C2, C3 and U4 on the device. |

Logs of every run are beside the patches in `build/qa-9.2/` (gitignored; the remote logs hold the second machine's paths, so keep them out of tracked files).

## Left behind
- **The real repository:** nothing. Its tree is clean on `phase-9.2/emulator-manual-tests` at `68b2171`; no stash, no `qa/*` branch; nothing pushed. The only commit made was the throwaway combined one, now deleted (its object stays dangling until git collects it).
- **This machine:** nothing of mine is running; the ssh tunnel was stopped by process id. My scratch clone and worktrees are removed; I left other sessions' files in the scratch directory alone. The adb server on port 5037 predates my session.
- **The second machine:** my clone under `/var/tmp`, its mise trust entry, my Gradle and Kotlin daemons, both emulators of mine, the test port-15999 adb server, and the three empty temp directories HEAD's refusals left are all gone. The shared clone is back on `68b2171` and clean; it was left on `96b5690` by the combined gate and I put it back. The adb server running there since before my session is untouched.
