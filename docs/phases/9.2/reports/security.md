# Phase 9.2 (emulator-manual-tests): security lane report

Saved by the lead from the returned text, since the harness refused the agent its report file. Unchanged except that non-ASCII characters were replaced.


**Verdict: BLOCK.** There is one BLOCKING finding and six ADVISORY ones. The BLOCKING one is that `mt-reboot.sh` lets text that comes back from the device run as commands on the host; a few lines fix it. Two separate guards protect the owner's phone, and the gaps in those guards are ADVISORY.

**Scope:** `git diff 748fdda..HEAD` (10 commits, 27 files). I only used git, grep and file reads; I ran nothing. I wrote no file, and the same report went to `team-lead` by SendMessage.

## Findings

### 1. BLOCKING: device output reaches bash arithmetic and a GNU sed program on the host (`mt-reboot.sh`)

**Where:**
- `scripts/lib/device.sh:100`: `dev_epoch` returns the device's `date +%s` unchecked. That value is used in `scripts/mt-reboot.sh:110-111` (`$(((now_s / 60 + 1 + usage_minutes) * 60))`) and at `:122`. The second clock read, `back_s`, goes into `$(( ))` in the dev_fail/dev_pass messages at `:150-151` and `:156`.
- `scripts/mt-reboot.sh:113-114`: `session_start` (the device's `date -d ... +%H:%M`) is spliced into `sed "s/@START@/$session_start/"`.
- `scripts/lib/device.sh:161`: `posted = w[2]` accepts any text without a blank, `=` or `/`. It reaches `scripts/mt-reboot.sh:180-182` as `$((notice_when / 1000 - due_s))`.
- `scripts/mt-reboot.sh:103`: `version` (the device's versionName) goes into the line appended to the tracked `.results` file at `:85`.

**Evidence:**
- Bash evaluates a variable named inside `$(( ))` as an arithmetic expression, and an array subscript inside it is expanded with command substitution. So a device that answers `date +%s` with a value of the form `a[$(<command>)]` runs `<command>` on the machine running the script.
- The single-bracket `[ x -lt y ]` tests do not evaluate the value; they just fail. But the `||` branch then builds its message with `$((back_s - due_s))` (`:151`), so the value is evaluated anyway.
- GNU sed's `s///e` flag runs the pattern space as a shell command. A `session_start` of the form `";<command>;"/e;#` turns line 21 of `reminders.plan.json` into a command (`"start": "";<command>;""`).

**Why BLOCKING:**
- Whoever controls the adb endpoint controls these strings. That could be a hostile or broken emulator image. It could also be any process on the second machine that kills its adb server (an unauthenticated `host:kill`) and binds 127.0.0.1:5037 itself.
- `CLAUDE.md:223` makes that endpoint reachable from the development machine through the ssh tunnel. The development machine holds the `gh` login with the admin role that pushes `v*` tags, and it runs `fnox exec` for the signing key.
- The project already treats the second machine as possibly hostile (`check:remote`: "a broken or hostile machine can print too"). Here it would get code execution on the development machine, not just a false verdict.
- The fix is a handful of lines and can be tested.

**Not affected:** `mt-update.sh`, which is the documented tunnel run. Its device values are only:
- compared as strings (`dev_version`, `dev_version_code`, `pid`, the sums),
- matched with `[[ == ]]`,
- validated before use (`uid`, `:205`), or
- written into a file that is pushed back to the device (`today`).

**Fix:**
- Check every value read from the device against a strict pattern, in the main shell right after it is read, and FAIL the step otherwise:
  - `[[ $now_s =~ ^[0-9]{9,11}$ ]]`, and the same for `back_s` before `:151`.
  - `[[ $session_start =~ ^([01][0-9]|2[0-3]):[0-5][0-9]$ ]]`.
  - Digits only for `posted` in the awk at `device.sh:161`, and for `notice_when` again before `:182`.
  - `[[ $version =~ ^[0-9A-Za-z.+-]{1,40}$ ]] || version=invalid` before it goes into the results line.
- Drop the sed program: `plan=$(<"$plan_template"); printf '%s\n' "${plan//@START@/$session_start}" >"$work/plan.json"`.
- Add one script test per value, where the fake adb answers a hostile string verbatim and the script FAILs without creating a marker file. The fake's own `date +%s` does arithmetic on its clock (`scripts/tests/fakes/adb:127-129`), so it needs an option to answer a literal.
- Add one Gotchas line: a value read from a device is data; check it against a pattern before it reaches `$(( ))`, `[[ -lt ]]`, sed, eval, or a tracked file.

### 2. ADVISORY: the "app not installed" guard fails open, and the clean-up removes whatever holds the package id at the end

**Where:**
- `scripts/lib/device.sh:94`: `[ -n "$(a shell pm path "$app_id" || true)" ]`. An error or empty output counts as "not installed".
- `:79-83`: anything that answers `ro.kernel.qemu` = 1 counts as an emulator.
- `scripts/mt-update.sh:186-190`: `installed=1` is set after the first install, whatever that install replaced. `:196` can then end the run BLOCKED after the install.
- `scripts/mt-update.sh:100-101` and `scripts/mt-reboot.sh:70-71`: `finish` uninstalls by package id from whatever `-s "$serial"` resolves to at that moment.
- `scripts/mt-reboot.sh:136-149`: after the reboot the script requires a new boot id, but never checks that it is the same emulator.
- `scripts/tests/fakes/adb:75-78`: the fake refuses an install over an installed app without `-r`.

**How it can go wrong:**
- (a) `pm path` without `--user` answers only for the system user (INFERRED). It also returns empty output while the package manager is not up yet.
- (b) On current Android, `pm install` replaces an installed app whether or not `-r` is given (INFERRED). The fake models the old refusal, so the tests suggest a protection the platform does not give.
- (c) Every adb call looks the serial up again at the server. After a tunnel drop (Finding 3), or if an emulator dies and another takes its port, `finish` uninstalls from a different emulator.

Worst case on a device that passes the emulator check:
1. The app is present but the guard does not see it.
2. `mt:update` installs an owner-signed release over it (same key, higher version code).
3. The seed step is BLOCKED or fails.
4. `finish` uninstalls the app together with its data.

For the owner's phone this also needs a rooted phone that reports `ro.kernel.qemu` = 1, so it stays ADVISORY. For "an emulator that holds data somebody wants", path (c) makes it reachable.

**Fix:**
1. Fail closed. Use a positive control: `pm list packages` must exit 0 and list `package:android`. Then use a check that covers every user and an app uninstalled with its data kept: `dumpsys package <id>` must have no `Package [<id>]` block. Anything else refuses with exit 2.
2. Pin the device.
   - At pick time, record `adb emu avd name` (only an emulator console answers it) and, for `mt-update`, the boot id.
   - Require the same values before each install, before the reboot, and before the uninstall.
   - Optionally require the serial to match `^emulator-[0-9]+$`.
3. Check that the first install was fresh.
   - Right after the script's own first install, record `firstInstallTime` from `dumpsys package`. It must be later than the run's start; otherwise the install replaced an existing app, so FAIL and never uninstall.
   - In `finish`, uninstall only if the device still shows that time. Otherwise print "remove it by hand after checking".
4. Make the fake replace without `-r`.

The same fail-open gap already exists at `scripts/check.sh:455`, where `e2e` then removes the app, data included. Apply the same fix there, or file a follow-up issue.

### 3. ADVISORY: nothing shows which adb server is being driven, and the tunnel recipe silently falls back to this machine

**Where:** `CLAUDE.md:223` and `TESTING.md:97` (the tunnel recipe). In `scripts/lib/device.sh:27-33`, the adb client honours `ANDROID_ADB_SERVER_PORT`, `ANDROID_ADB_SERVER_ADDRESS` and `ADB_SERVER_SOCKET`, and nothing prints which server is used.

**Evidence:**
- Suppose `ANDROID_ADB_SERVER_PORT=15037` is set but no tunnel is listening. That happens if ssh failed, if the tunnel dropped mid-run, or if the port was already taken (`ssh -L` only warns about that unless `ExitOnForwardFailure=yes` is set). The adb client then starts a LOCAL server on 15037 (INFERRED from adb's autostart; QA command 3 below checks it).
- That local server lists this machine's own devices, including a phone on USB. Only the device guards then stand between the script and that phone (Finding 2).
- While the tunnel is up, every process on the development machine can reach the second machine's adb server. That server is unauthenticated and gives root-equivalent control of every device it lists, including any phone plugged in there.

**Fix:** use this wording in both docs:

> `ssh -o ExitOnForwardFailure=yes -N -L 127.0.0.1:15037:127.0.0.1:5037 <second machine>` in the background; check that `ANDROID_ADB_SERVER_PORT=15037 .android-sdk/platform-tools/adb devices` lists only the second machine's emulator; run `ANDROID_ADB_SERVER_PORT=15037 mise run mt:update`; stop the tunnel by its process id at once. Never start an adb server with `-a` or forward its port to anything but loopback: whoever reaches it controls every device it lists. No phone is attached to the second machine while the tunnel is up. If the tunnel drops, adb starts a server of this machine on that port.

In the script, print in the `device` step which server is used: the local default, or the port or address the variables name.

Optional: change "`gh` is logged in only on the development machine (the second machine holds no GitHub login)" to "run it where `gh` is logged in". That says less publicly about where the admin login lives.

### 4. ADVISORY: the default release choice can pick a draft or a pre-release; minor download hygiene

**Where:** `scripts/mt-update.sh:130` (`gh release list --limit 2`), `:148` (`gh release download "$tag"`), `:143-144` (`mkdir -p "$dir"`), `:66` (`--repo InfiniteRoomLabs/yawta`).

**Evidence:**
- `docs/release.md:103` says `gh release create` makes a draft first, and that "the list of releases includes drafts". `gh release list` also lists pre-releases.
- A leftover draft from a cancelled publish would be taken as "the newest published release", and a draft's files are not immutable.
- The certificate check still requires the owner's key. So this produces a false claim that a release is "published"; it is not an integrity hole.
- `--repo OWNER/REPO` takes its host from `GH_HOST` when that is set (INFERRED).
- A directory that appears between the check at `:78` and `mkdir -p` at `:144` would be removed by `finish` at `:108`.

**Fix:**
- Add `--exclude-drafts --exclude-pre-releases` at `:130`.
- For every tag, default or named, require before the download that `gh api repos/InfiniteRoomLabs/yawta/releases/tags/<tag> --jq '[.draft,.prerelease,.immutable]'` prints `[false,false,true]`; otherwise FAIL with "not a published release".
- Use `--repo github.com/InfiniteRoomLabs/yawta`.
- Create the leaf directory with `mkdir` (not `-p`), after `mkdir -p "$(dirname "$dir")"`.

### 5. ADVISORY: device tests confirm an unchecked pick and can leave files in Downloads

**Where:**
- `app/src/androidTest/kotlin/com/infiniteroomlabs/yawta/ui/PlanPickerTest.kt:154-157`: the third pick is confirmed without checking that it is the test's file. The second pick does check it, at `:143-144`.
- `app/src/androidTest/kotlin/com/infiniteroomlabs/yawta/e2e/DownloadFiles.kt:31-42`: the row is inserted and then written. If the write fails, an empty row is left that the test never recorded.
- All cleanup is in `@After` (`PlanPickerTest.kt:69-77`, `FilesShareTest.kt:61-67`).

**Evidence:**
- A test process that dies before `@After` (the orchestrator, a timeout, a killed process) leaves `yawta-e2e-<label>-<time>.json` in the device's Downloads. Once the run uninstalls the app, nothing owns those files.
- Their content is synthetic: the sample plan, and the test APK's small and invalid plans.
- On the managed device the snapshot is loaded read-only, so nothing persists there. On a named device or a hand-booted emulator the files stay.
- The changelog (`CHANGELOG.md:15`) says the tests "remove them".

**Fix:**
- Before `compose.confirmImport()` at `:157`, assert that the question shows the sample's own counts, as at `:143-144`.
- Insert with `MediaStore.MediaColumns.IS_PENDING` = 1, write, then clear it; delete the row if the write fails.
- In `TESTING.md` (the new paragraph) and `CHANGELOG.md:15`, say "remove them when each test ends; a run killed mid-test can leave `yawta-e2e-*.json` in Downloads, delete those by hand".

### 6. ADVISORY: a test fixture's phone serial looks like a real vendor's serial

**Where:**
- `scripts/tests/cases/mt-reboot.sh:78`, `:81-82`, `:204-209`, `:214`, `:218`
- `scripts/tests/cases/mt-update.sh:218-222`

**Evidence:** the made-up "phone" serial has the prefix and length one phone maker uses for real devices. Its tail looks synthetic. I have not quoted it here.

**Fix:** confirm with the owner that it is not a real device's serial, or replace it with an obviously synthetic value (letters and zeros) before the tag makes the history permanent.

### 7. ADVISORY: two claims in the permanent 0.7.2 notes promise more than the code does

**Where:** `CHANGELOG.md:16` ("It refuses a device that is not an emulator") and `CHANGELOG.md:15` ("make their own files in Downloads and remove them"). The same claims are in `TESTING.md:95` and `CLAUDE.md:222`.

**Fix:**
- "It refuses a device that does not report itself as an emulator (`ro.kernel.qemu`)".
- "and remove them when each test ends".

Nothing private is in the section.

## Answers to A to G

### A. The phone

**Pinning.**
- Every call that acts on a device goes through `ad` (`scripts/lib/device.sh:39-41`), with `-s "$serial"` and standard input closed. `a`, `a_to`, `dev_epoch`, `dev_root` and `dev_has_root` all use it, and neither script calls adb any other way.
- The only calls without `-s` are `adb version` (`:32`) and `adb devices` (`:70`), which act on no device. The emulator probe uses `-s "$this"` (`:79`).
- So `ANDROID_SERIAL` is never consulted, because `-s` wins. With several devices attached, one is chosen per run, and two emulators without `--serial` are refused (`:90-92`).
- adb is only ever `$ANDROID_HOME/platform-tools/adb` (`:27-33`), with `ANDROID_HOME` from `mise.toml:24`.

**The cases you listed:**
- **A server shared with another SDK:** the device list is the same either way. A version mismatch would make the client kill and restart that server, which affects availability only; both speak protocol 41 per CLAUDE.md.
- **A redirected server or a dropped tunnel:** Finding 3.
- **A device that lies about `ro.kernel.qemu`:** only a rooted device can set a `ro.*` property. The owner's phone holds the app, so the second guard refuses it, but that guard fails open (Finding 2).
- **A serial that changes across the reboot:** an emulator keeps `emulator-<port>` across `adb reboot`. The script checks that the boot id changed, but never that it is the same emulator (Finding 2).
- **Chosen once, resolved again later:** every adb call looks the serial up again at the server, so `finish` acts on whatever holds that serial at the end (Finding 2).

**What "seeds state as root" does** (`scripts/mt-update.sh:196-207`, `scripts/lib/device.sh:204`):
- `su 0 sh -c '<fixed commands>'` copies three synthetic files from `/data/local/tmp/mt001-*.json` into `/data/data/com.infiniteroomlabs.yawta/files/{plan,datastore}`.
- It chowns them to the app's uid (checked to be numeric at `:205`), runs `chmod go-rwx` and `restorecon`, and removes the temporary copies.
- Later it runs `sha256sum` and `cat` on the same files.
- Every path is fixed. No device text enters the command except the numeric uid.

**Could it run against a rooted phone?** Only after the phone passed the emulator check and the script had installed the release itself, and the phone's root manager would ask first. So root writes nothing outside the freshly installed app. On a phone, the danger is the install, the reboot and the uninstall (Finding 2). `mt-reboot` seeds with `run-as` on the debug build, not with `su`.

### B. What the scripts download

**Repository.** It is the constant `InfiniteRoomLabs/yawta` (`scripts/mt-update.sh:66`), passed as `--repo`, which overrides `GH_REPO`. No argument can name another repository. `GH_HOST` may change the host (Finding 4).

**Tags.**
- Named tags are checked by `release_version` (`scripts/lib/release.sh:22`: `^v` and three plain numbers) at `scripts/mt-update.sh:81-83`, before anything runs. Listed tags are checked at `:136-137`, before they reach a path.
- So `../x`, or a tag with shell characters, is refused (exit 2 or FAIL) and never reaches `gh` or the file system; it is only echoed inside quotes.
- Default tags can be a draft or a pre-release (Finding 4).

**Integrity.**
- Each release must hold exactly two files (`:150-152`).
- `sha256sum --check --strict` must print exactly one `OK` line, for `yawta-<version>.apk` (`:160-164`).
- apksigner must find one signer and one certificate, equal to the repository variable (`:169-179`, `release.sh:107-154`).
- All of this runs on the same paths that are then installed (`:184-186`, `:236`), before the first install, and every failure exits (status 1 or 2) before that install.
- The `.sha256` comes from the same release, so it only catches corruption; the certificate check is what actually anchors trust.

**Where downloads land, and what is left behind.**
- Downloads go to `build/mt-001/<tag>/` (gitignored, `.gitignore:53`) or to `--dir`. The run is refused if that directory already exists (`:78`), and `finish` removes it (`:108`) on every exit through the EXIT trap.
- Things are left behind only on SIGKILL, plus the synthetic `/data/local/tmp/mt00x-*.json` files on the emulator when a seed chain fails part-way (`:206`, `mt-reboot.sh:119-121`).

### C. The adb tunnel

The text at `CLAUDE.md:223` (also `TESTING.md:97`) does not tell anyone to expose an adb server beyond loopback:
- The far end is `127.0.0.1:5037` on the second machine.
- The near end binds according to ssh's GatewayPorts setting, which is loopback by default.

It names no host; `<second machine>` is a placeholder. The safe wording is in Finding 3.

### D. The device tests

**What they click, share or delete.**
- They click only the `android:id/title` view whose text is the unique name the test created (`DocumentsUi.kt:32`, `:50-58`, `:65-84`).
- They press Share by resource id on that one selection, and press Back and Home.
- Nothing looks for a delete control, and `DownloadFiles.remove` deletes only the test's own URIs (`DownloadFiles.kt:46-48`).
- So they cannot share or delete a file they did not create.

**Grants.** The picker's and the Files app's read grants are transient. The app never takes a persistable grant (`app/src/main/kotlin/com/infiniteroomlabs/yawta/ui/MainActivity.kt:69` uses `OpenDocument` only).

**On a named real device (`E2E_DEVICE_SERIAL`):**
- The tests create up to three rows `yawta-e2e-<sample|invalid|share>-<ms>.json` in MediaStore Downloads, owned by the debug app. No other row is queried or read.
- The phone's Recent and Downloads listings are shown on screen while the tests run.
- Most phones' file screens are not `com.android.documentsui`, so the picker tests fail at `awaitShowing` before any tap.
- Where there are several share targets, the sharesheet appears, nothing is pressed in it, and E2E-13 fails.
- Leftover files and the unchecked third pick are Finding 5.

**Permissions.** None are new. The test manifest is unchanged: it declares no `uses-permission`, only the existing provider at `app/src/androidTest/AndroidManifest.xml:13`. MediaStore inserts into Downloads need no permission on API 29 and later.

### E. app/src/main and the merged release manifest

Nothing changed in `app/src/main`, `app/build.gradle.kts`, the root build files, `gradle/`, the test manifest or `.github/`; `git diff --stat 748fdda..HEAD -- <those paths>` is empty. So the merged release manifest and the manifest check's expectations (`checkManifestPermissions`) are as they were.

### F. Secrets and private values

**Secrets.**
- No script reads a `YAWTA_*` environment input, a keystore, `fnox.toml` or `mise.local.toml` (I grepped the three scripts, the fake and both case files).
- `YAWTA_CERT_SHA256` is read as a repository variable with `gh` (`scripts/mt-update.sh:67`, `:169`), and `scripts/tests/cases/mt-update.sh:242` shows that an environment variable of that name is ignored.
- The value is printed only on a mismatch (`release.sh:150`, through `tail -n 3` at `mt-update.sh:176`). It is a public certificate digest, so that is acceptable.

**Private values.**
- I found none in the added lines or the ten commit messages. I scanned for home paths, user names, host names, tailnet names, IP addresses and e-mail addresses.
- All ten commits have no-reply author and committer addresses.
- The two `.results` lines hold only times, versions and results.
- The emulator serials are the generic `emulator-5554` and `emulator-5556`.
- One item still needs confirming: Finding 6.

### G. The 0.7.2 release notes

The 0.7.2 section (`CHANGELOG.md:9` on) holds nothing private. Two claims promise more than the code does (Finding 7). The Fixed lines carried over from 9.1.1 describe what the redaction check missed before. They name no leak, and the history is public already, so no action is needed.

## Not checked: needs running (commands for QA)

1. **Finding 1, the shell behaviour:**
   - `bash -c 'v='"'"'a[$(echo INJECTED >&2)]'"'"'; echo $(( (v / 60 + 1) * 60 ))'`: expect `INJECTED` on stderr.
   - `printf '%s\n' '"start": "@START@"' | sed "s/@START@/\";echo\${IFS}INJECTED;\"/e;#/"`: expect a line `INJECTED`.
2. **Drafts in the default list** (read-only):
   - `gh release list --help`: expect `--exclude-drafts` and `--exclude-pre-releases`.
   - `gh release list --repo InfiniteRoomLabs/yawta --limit 5 --json tagName,isDraft,isPrerelease`
3. **adb autostart behind a missing tunnel** (lists devices only, changes none): run `ANDROID_ADB_SERVER_PORT=15999 .android-sdk/platform-tools/adb devices`, then `.android-sdk/platform-tools/adb -P 15999 kill-server`. Expect "daemon not running; starting now at tcp:15999" followed by this machine's devices.
4. **Whether `pm install` replaces without `-r`** (the fake says it refuses), on a throwaway emulator without the app: run `MSYS_NO_PATHCONV=1 .android-sdk/platform-tools/adb -s <emulator> install app/build/outputs/apk/debug/app-debug.apk` twice, then `... uninstall com.infiniteroomlabs.yawta`.
5. **That the EXIT trap runs on SIGTERM:** `bash -c 'trap "echo cleaned" EXIT; kill -TERM $$; sleep 1'`, expect `cleaned`.
6. **`pm path` answering only for the system user, and gh taking the host from `GH_HOST` for `--repo OWNER/REPO`:** both INFERRED. Not worth a run if you take the fixes in Findings 2 and 4.
7. **The script tests themselves** (`mise exec -- bash scripts/tests/run.sh mt-`): not run by this lane.
