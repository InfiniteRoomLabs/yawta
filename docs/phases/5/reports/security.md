# Phase 5 (plan-import) -- security lane report

Verdict: **PASS** at `0ddb2c9` (0 blocking; finding 1 closed by `0ddb2c9`; findings 2 to 11 advisory). At `18b191d`, the commit this lane was dispatched against, finding 1 was **BLOCKING**. The fix commit `0ddb2c9` ("fix(plan-import): decide a share's provider by resolving it, refuse user information in the authority") landed at 20:42 while this lane ran, and by reading it closes finding 1. QA must confirm it by a run: the gate, plus the device commands in finding 1. After `0ddb2c9` came `e79efd9`, which adds one line to the implementer report and changes no code. The implementer reports the gate at exit 0 after the fix. The branch is pushed at `e79efd9`, and pull request 7's `check` was still running when this was written.

Advisories 2 and 5 are cheap and worth the fix commit. A hostile sender can trigger both today, with no privilege beyond starting an activity.

Scope: branch `phase-5/plan-import`, `git diff main...HEAD` (63 files, 12 commits at `e79efd9`), reviewed read-only on 2026-12-14. I changed no tracked file, staged nothing, and committed nothing. I ran no Gradle task, test, build, emulator, or `mise run check`. This report is the only file written inside the repository. Read with `gh` (read-only): pull request 7 (title, body, checks; it has no comments and no reviews). Read on disk, not rebuilt: the packaged manifests the last gate run left under `app/build/intermediates/packaged_manifests/` (debug 19:15, release 20:19, test APK 19:34). The last commits touching a manifest are `fd0b239` (19:32, main manifest) and `87644c5` (20:12, test manifest), so the release and test APK copies postdate both, and the debug copy already shows this phase's filter. Read from the public web: Android developer documentation (package visibility, tapjacking, StrandHogg, `ComponentCaller`). Also four AOSP framework sources (`Intent.java`, `ContentProvider.java`, `ContentResolver.java`, `ContextImpl.java`, main branch of the public mirror), downloaded to a scratch directory outside the repository and removed afterwards. No secret and no `YAWTA_*` value was read, and nothing about this project was sent anywhere.

How to read the evidence: statements about platform internals are from the AOSP sources named. Statements about what the app does are from reading this branch's code. Anything that needs a device to be true is marked CLAIM and comes with a command or a test-provider behaviour for QA.

## Findings

### BLOCKING

None at `0ddb2c9`. Finding 1 was blocking at `18b191d`.

### ADVISORY

**1. CLOSED by `0ddb2c9` (BLOCKING at `18b191d`): a user-information prefix in the authority passed the own-provider check, and Android resolves the provider without it.**

- Where: at `18b191d`, `app/src/main/kotlin/com/infiniteroomlabs/yawta/ui/settings/SharedPlan.kt:72-82` compared `uri.authority` as text only. At `0ddb2c9`, `SharedPlan.kt:79-91` and `app/src/main/kotlin/com/infiniteroomlabs/yawta/ui/MainActivity.kt:77,92-97`.
- How the platform reads the prefix (AOSP source):
  - `ContextImpl.ApplicationContentResolver.acquireProvider` looks the provider up under `ContentProvider.getAuthorityWithoutUserId(auth)`, which is everything after the last `@`.
  - It takes the user from `getUserIdFromAuthority(auth)`, the integer before the `@`. A non-integer gives `USER_NULL`.
  - `ContentProvider.validateIncomingUri` accepts a numeric user equal to the provider's own.
  - So the working payload is `content://0@<own authority>/...`, where 0 is the device owner's user id. `content://x@...` fails on the user id: QA must use the numeric form.
- The app's own providers, from the packaged manifests on disk (debug and release identical apart from `debuggable`): exactly one.
  - `androidx.startup.InitializationProvider`, authority `com.infiniteroomlabs.yawta.androidx-startup`, `exported="false"`, with meta-data for EmojiCompat, ProcessLifecycle, and ProfileInstaller.
  - There is no FileProvider, no debug-only provider or activity, and no ui-tooling activity.
  - The test APK's provider (`e2e.yawta.testplans`, package `com.infiniteroomlabs.yawta.test`) belongs to another package. It is in neither app manifest (see finding 10).
- What a hostile sender could read through it at `18b191d`: nothing.
  - `InitializationProvider` does not override `openFile`. `ContentProvider`'s default throws `FileNotFoundException("No files supported by provider at ...")`, and `openInputStream(..., "r")` reaches it through `openTypedAssetFile("*/*")` -> `openAssetFile` -> `openFile`.
  - The import then ends as "The file could not be read".
  - Impact today was nil. It was blocking because the KDoc and the spec section 7 callout promised a guarantee ("a content URI whose authority is the app's own is refused") that did not hold. The first FileProvider any later phase adds (an export of progress, a shared log) would have made it a read of the app's private files by the app itself.
- What `0ddb2c9` does, by reading:
  - An `@` anywhere in the decoded authority -> `Unusable`.
  - Otherwise `packageManager.resolveContentProvider(authority, 0)` must resolve, and its `packageName` must not be the app's. The lowercase text check stays as a second line.
  - `Uri.getAuthority()` returns the decoded form, so `%40` and `%2E` encodings are caught.
  - The check and the read use the same `Uri` object and the same `getAuthority()` string, so they cannot disagree.
  - `SharedPlanTest` covers six user-information forms, an alias authority of the own package, an authority that resolves to nothing, mixed case, and `com.infiniteroomlabs.yawtaother`. The resolver in those tests is a lambda; nothing on a device exercises the real `resolveContentProvider`.
- Residual (a), package visibility:
  - `resolveContentProvider` is filtered by package visibility (target 37, no `<queries>`).
  - Android's documented automatic visibility includes "any app that has a content provider that your app has been granted URI permissions to access" (developer.android.com/training/package-visibility/automatic).
  - A sender's own `startActivity` adds `FLAG_GRANT_READ_URI_PERMISSION` for `ACTION_SEND` with an `EXTRA_STREAM` when it sets no ClipData (AOSP `Intent.migrateExtraStreamToClipData`). So an ordinary share is granted and its provider visible.
  - Refused: an ungranted share of another package's exported provider, unless that package is visible for another reason.
  - The implementer reports the Files app and the test APK's provider still work after the fix.
  - INFERRED for third-party file managers. The picker path (finding 3) remains a fallback for the user.
  - If QA or the owner sees a legitimate share refused, compare the authority with the app's own declared authorities instead (`getPackageInfo(packageName, GET_PROVIDERS).providers`, always visible), and drop the "must resolve" condition.
- Residual (b), cross-profile shares:
  - A cross-profile share carries `<userId>@` in front of the authority (AOSP `Intent.fixUris` -> `maybeAddUserId` on `EXTRA_STREAM`). It is now refused.
  - That is a safe default. Record it in the spec section 7 callout.
  - If it is ever wanted, take the part after the last `@` as the platform does and run the own-provider check on that part.
- For QA (managed device, the repository's adb, `MSYS_NO_PATHCONV=1`; on screen every one of these must end at "The file could not be read" or at nothing, never in a crash):
  - `.android-sdk/platform-tools/adb shell am start -n com.infiniteroomlabs.yawta/.ui.MainActivity -a android.intent.action.SEND -t application/json --eu android.intent.extra.STREAM content://0@com.infiniteroomlabs.yawta.androidx-startup/x`
  - The same with `content://com.infiniteroomlabs%2Eyawta.androidx-startup/x`, then `content://com.infiniteroomlabs.yawta.androidx-startup:1/x`, then `CONTENT://e2e.yawta.testplans/sample.plan.json`, then `file:///data/data/com.infiniteroomlabs.yawta/files/plan/active.json`, then `android.resource://com.infiniteroomlabs.yawta/raw/x`.
  - A string instead of a Uri: replace `--eu` with `--es`.
  - The recents redelivery: add `-f 0x00100000`. Expected: nothing at all.
  - The first command looks the same at `18b191d` and at `0ddb2c9`, because the startup provider serves no file. On the device it proves "no crash"; the unit test is the proof of the check.
  - Positive control, with the test APK installed: `--eu android.intent.extra.STREAM content://e2e.yawta.testplans/sample.plan.json`. The confirmation means the provider's package is visible to the app outside instrumentation. "Could not be read" reproduces residual (a). Either result is worth recording.
  - Finally, the gate on `0ddb2c9` (E2E-08 and E2E-09 now go through the real resolver), and a share from the Files app by hand.

**2. ADVISORY (fix commit): a provider that never answers parks a thread for the life of the process. Enough of them starve everything on `Dispatchers.IO`, including the plan read and the plan write.**

- Where:
  - `ui/settings/ImportFlow.kt:132`: `withContext(io)` around a blocking call. `cancel()` at `:163-168` and `supersede()` cancel only the coroutine.
  - `data/PlanImporter.kt:113-131`, and `data/BoundedRead.kt:16-19`, which reads with no deadline.
  - `MainActivity.kt:88`: `openInputStream`, which passes no `CancellationSignal` (AOSP `ContentResolver.openInputStream` -> `openAssetFileDescriptor(uri, "r", null)`).
  - The import flow (`ImportFlow.kt:110`, built by `AppContainer.kt:29`) and the plan view model (`ui/plan/PlanViewModel.kt:91`) both use `Dispatchers.IO`.
- What holds:
  - The size bound holds whatever the provider reports. The size is never queried (no `OpenableColumns` query), and `readAtMost` counts bytes actually read, so a wrong or missing size changes nothing.
  - A provider that returns different bytes on each open gains nothing. The URI is opened once per share, the bytes read are copied into `PlanCandidate`, and exactly those bytes are shown, confirmed, and written. Recreation does not reopen (`MainActivityShareTest.corner_a_configuration_change_...`).
  - A provider that throws `SecurityException`, `FileNotFoundException`, or `IllegalArgumentException`, any `RuntimeException` mapped across the binder, or a dead provider (`FileNotFoundException`), or that returns a null stream, ends as `NO_ACCESS` or `READ_FAILED`. I found no path to a crash.
  - A provider that streams zeros forever is cut at 262145 bytes and refused as V-08.
- What does not hold: there is no time bound.
  - A provider whose `openFile` never returns blocks the binder call, and with it the thread.
  - So does a provider that returns a pipe it never writes, or one that trickles a byte a second (262145 seconds for the whole file).
  - Each such share keeps one `Dispatchers.IO` thread forever. "Cancel" hides the dialog; the thread stays parked.
- Escalation (CLAIM): `Dispatchers.IO` has 64 threads by default.
  - About 64 such shares exhaust it. Each `am start` to the `singleTop` activity is one `onNewIntent`; `startActivities` with many intents is one call.
  - After that every `withContext(Dispatchers.IO)` queues: a new activity stays on "Loading the plan".
  - A confirmed legitimate import shows "Saving the plan" with no Cancel (`ImportDialogs.kt:44-46`; `dismiss()` is ignored while saving, `ImportFlow.kt:171-177`) until the process dies.
  - It does not survive a restart.
  - The sender must be able to start activities: in the foreground, or holding an exemption from the background-start rules.
- Proposed fix:
  1. Run the import's read on its own view, `Dispatchers.IO.limitedParallelism(2)`. Per the kotlinx.coroutines documentation, views of `Dispatchers.IO` are elastic and do not take from its 64-thread limit, so stuck reads can never starve the store.
  2. Wrap the read in `ImportFlow.import` in `withTimeoutOrNull` (30 s), and report `Unreadable(READ_FAILED)` on timeout.
  3. Optionally, open with `openAssetFileDescriptor(uri, "r", signal)`, and cancel the signal on supersede or timeout, for providers that honour it.
  4. Optionally, `android.system.Os.poll` the descriptor with the remaining deadline before each read, so the reading thread itself returns.
  - Tests: a planted source that blocks on a latch ends `Unreadable` after the timeout (virtual time); `PlanStore.read` still completes while three such imports are stuck.
- For QA: add a `stall` name to `TestPlanProvider` (test APK only). It returns the read end of `ParcelFileDescriptor.createPipe()` and keeps the write end in a static field, never written or closed. Then:
  - Share it once and check that Cancel works.
  - Repeat `am start ... --eu android.intent.extra.STREAM content://e2e.yawta.testplans/stall` 70 times.
  - Start a second activity with the launcher intent and `-f 0x18000000`, and see whether it leaves "Loading the plan".
  - Share `sample.plan.json`, confirm, and see whether "Saving the plan" ends.
  - Add a `trickle` variant (one byte a second) and a `flip` variant (the small plan, then the invalid one, on alternate opens). For `flip`, assert that one open happened and that `active.json` equals the small plan's bytes.

**3. ADVISORY: the document picker's result is read with no scheme or provider check.**

- Where: `MainActivity.kt:35-38` -> `importFrom`. The share path's acceptance (`SharedPlan.kt:79-91`) is not applied to the picker path.
- `ContentResolver.openInputStream` reads a `file:` URI by path (AOSP, the `SCHEME_FILE` branch) and an `android.resource:` URI from resources.
- The result normally comes from the system picker. I could not establish whether another app can answer `ACTION_OPEN_DOCUMENT` on current Android.
- If one can, it can return `file:///data/data/com.infiniteroomlabs.yawta/...` and the app reads its own private file as a plan. Only a valid plan can be imported, and only the screen sees anything, so the impact is low.
- Fix: one acceptance function for both entry points (`content` scheme, no `@`, provider not the app's), with a Robolectric test that hands the picker callback a `file:` URI and expects "could not be read".

**4. ADVISORY: the app reads what it can read, not what the sender could read (confused deputy).**

- Where: `SharedPlan.kt:71-77` reads `EXTRA_STREAM` only.
- The platform grants on ClipData and the data URI. A sender that puts a URI it may grant into ClipData and another URI into `EXTRA_STREAM` makes the app read the second with the app's own access.
- That second URI is either an exported, unprotected provider (no gain: the sender can read it itself), or a document the app still holds a temporary grant for (a file the user picked or shared earlier in the same task).
- The output goes only to the screen: the plan's name and counts, or a rule text and a cut pointer. Nothing leaves the app: there is no `INTERNET` permission, no exported provider, and no outgoing intent carrying data.
- Fix:
  - On API 35 and later, get the caller with `getCurrentCaller()` (in `onCreate`) or `onNewIntent(Intent, ComponentCaller)`, and require `caller.checkContentUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) == PERMISSION_GRANTED` before reading.
  - The reference says it covers URIs passed in `EXTRA_STREAM`, ClipData, and data, throws `IllegalArgumentException` for others and `SecurityException` when the app itself has no access. Treat both exceptions as `Unusable`.
  - Below API 35, when ClipData is present, require its first item's URI to equal `EXTRA_STREAM`. The Files app puts the same URI in all three places (spec X-12).
  - The managed device is API 37, so QA can test this with an instrumented sender.
- Note: `SharedPlanTest.corner_grant_flags_extras_and_clip_data_do_not_change_what_is_read` sets no ClipData, despite its name.

**5. ADVISORY (fix commit): the confirmation can be swapped under the finger or covered by an overlay, and it does not say the file came from another app.**

- Where: `ui/settings/ImportDialogs.kt:92-116`; `ImportFlow.kt:127-135` (latest wins), `:138-150`.
- What holds: no import happens without a tap on Import. Only that button calls `confirm()`; no intent path does, and a second intent can only replace the question, never answer it.
- What is open:
  - Swap: a share that arrives while the dialog is open replaces it, with the same layout and the Import button in the same place. A tap in flight lands on the new plan.
  - Overlay: no `filterTouchesWhenObscured` anywhere in `app/src` (searched). Android 12 and later block untrusted overlay touches by default, except system-alert windows with opacity below 0.8 (developer.android.com, tapjacking). With `minSdk 26`, Android 8 to 11 have no default protection.
  - Unsolicited: a share opens the dialog over whatever is on screen. A plan named like the user's own reads as a re-import of it.
  - Both the swap and the overlay need a sender that can act while the app is in front (a system-alert-window holder, or an activity sandwich).
- Fix:
  - (a) In `ConfirmDialog`, `LocalView.current` is the dialog window's view. Set `filterTouchesWhenObscured = true` on it in a `DisposableEffect`. The activity's decor view does not cover a Compose dialog's window.
  - (b) Enable Import only about 700 ms after the Confirm state appears, keyed to that state, so a swap restarts the delay. The platform's own install dialogs use the same pattern.
  - (c) Add one line that says whether the file was shared from another app or picked, so `ImportUiState.Confirm` needs the entry point.
- QA:
  - Robolectric: after a second share replaces the question, Import is disabled for the delay.
  - Device: two `am start` shares of different files about 200 ms apart.

**6. ADVISORY: names "stay single-line", but U+2028 and U+2029 pass.**

- Where: `domain/plan/JsonValues.kt:186` refuses `isISOControl()` (category Cc) only.
- LINE SEPARATOR (Zl) and PARAGRAPH SEPARATOR (Zp) are not Cc.
- The pointer escapes them (`ProblemText.kt:108-109`, `ImportTextTest.kt:57`). The plan's name is drawn as written in the confirmation (`ImportDialogs.kt:103`) and in Settings (`SettingsScreen.kt:119`).
- CLAIM, for the device: the text layout breaks the line there. An 80-code-point name could then put a second bold line under the plan name that reads like the app's own sentence, for example a "your current plan is kept" style line.
- Fix: refuse Zl and Zp under `characters` (`Character.getType` is `LINE_SEPARATOR` or `PARAGRAPH_SEPARATOR`) in single-line fields, and decide the same for free text, where line feed is the allowed break.
- Test: a `name` with U+2028 is refused as `characters` at `/name`.

**7. ADVISORY (Phase 4 carry, now reachable from any app): the isolate can be escaped by plan text that contains U+2069.**

- Where: `ui/plan/PlanText.kt:56` wraps plan text in U+2068 ... U+2069.
- A U+2069 inside the text closes the isolate early. A U+202E after it then runs to the end of the paragraph and reorders the app's own words that follow.
- Under UAX #9 rule X6a, a PDI with no open isolate does nothing, so the closing PDI does not end the override (CLAIM: the reading of the rule; QA renders it).
- Affected: the Phase 4 call sites where app text follows plan text (`day_type_day`, `next_up`, `next_session`, `sets_option`).
- Not affected: this phase's snackbar `Imported %1$s` (nothing after the name), and the "Where" pointer (escaped).
- Hostile input: a day type `label` of `A`, U+2069, U+202E, `B`.
- Fix: inside `isolate`, remove U+202A to U+202E and U+2066 to U+2069 from the text before wrapping. One line; a Robolectric test asserts the wrapped string.

**8. ADVISORY: the device test bounds the Notes screen, not the start, with the most crowded plan stored.**

- Where: `app/src/androidTest/kotlin/com/infiniteroomlabs/yawta/ui/NotesLoadTest.kt:69-71`. It waits up to 120 s for the plan's name after launch and asserts nothing about that wait.
- The Phase 4 failure was the start (154 s on every start). An accepted import is paid on every start, and while the plan loads Settings, and with it "Restore sample plan", cannot be reached (`ui/YawtaApp.kt:92-93`).
- Fix: measure launch -> plan name in `NotesLoadTest` and assert a bound (5 s). Add a 200-item plan (V-07's cap, `PlanError.kt:52`) with maximal strings as a second shape.
- The long-number plan is refused at the import boundary by reading: import and start share `PlanParser`, and `JsonNumbers.kt:65` refuses a literal over 40 characters before `BigDecimal` sees it (on `main` since `f1e5ea4`).
- The implementer ran the goal's three hostile inputs (the 200000-character `schemaVersion`, the 100000-character property name used twice, the long-number plan) on the desktop JVM only. QA runs them through the share on the managed device.

**9. ADVISORY (informational): the manifest and task surface.**

- What changed: the merged manifest differs from Phase 4 by the `ACTION_SEND` filter and `launchMode="singleTop"` only. There is no permission, and `MainActivity` is the only exported component. No `taskAffinity` and no `allowTaskReparenting` are set.
- Explicit intents: an exported activity takes any explicit intent whatever its filter says. The code acts only on `ACTION_SEND` with a `Uri` in `EXTRA_STREAM` (`SharedPlan.kt:56-68`) and never reads the type, so the four types widen nothing.
- Redelivery: guarded twice, by `savedInstanceState` (`MainActivity.kt:45`) and by `FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY`. `onNewIntent` does not call `setIntent`, so a recreation never re-handles a share delivered there.
- StrandHogg: per the Android documentation (privacy-and-security/risks/strandhogg), the platform fixes it from Android 11 (API 30), and the recommended mitigation is `minSdkVersion` 30. With `minSdk 26`, devices on Android 8 to 10 remain exposed. This predates Phase 5 (the launcher activity); recorded, no change asked.
- Extras: below API 33, the first extra access unparcels the whole bundle, including any Serializable the sender adds, under the app's class loader. A failure is caught and the share is `Unusable` (`SharedPlan.kt:71-77`). I found no deserialization gadget in the app's classpath by reading the dependency list.
- `EXTRA_STREAM` as a String, a Bundle, or an unloadable Parcelable is tested. As an `ArrayList<Uri>`, the typed and untyped `getParcelableExtra` both return null by reading -> `Unusable` (no test).

**10. ADVISORY (informational): what is written and kept, and the test APK's provider.**

- What is written:
  - Only the bytes of a `PlanCandidate`: validated, at most 262144, copied. They are written only after Import is tapped.
  - The temporary file comes from `File.createTempFile("active-", ".json.tmp", files/plan)`. It is synced, then moved with `ATOMIC_MOVE` (`data/PlanStore.kt:114-135`).
  - No sender-controlled string reaches a path: the display name is never queried, and the URI's path is only passed to the resolver.
  - A refused or abandoned import leaves nothing on disk; the candidate lives only in memory.
  - Nothing is written outside app-private storage, and `app/src/main` has no log or print call (searched).
- Leftovers and backup:
  - A temporary file left by a crash is swept only after a later successful write, and only when older than 10 minutes. `restoreSample` does not sweep.
  - `active.json` is in cloud backup and device transfer by design (K-20).
  - `active.json.bad` and leftover temporary files ride along. That exclusion is already carried to Phase 10 (Phase 4 advisory 7); add `plan/active-*.json.tmp` to it.
- The test APK's provider (`app/src/androidTest/AndroidManifest.xml:13-16`, `TestPlanProvider.java`):
  - It is exported with no permission. It serves three named synthetic assets in mode `r` and refuses every other name and mode.
  - It writes copies to the test APK's own cache directory.
  - It exists only in the test APK: it is absent from the release and debug app manifests on disk, and nothing under `app/src/main` refers to it.
  - While the test APK is installed, any app can read those three synthetic files, which is harmless.
  - The test APK also requests `INTERNET` and `REORDER_TASKS` (from androidx.test). That is the test APK only; the app's manifest check is unaffected.

**11. ADVISORY (informational): workflows, scripts, supply chain, and public-repository hygiene.**

- `.github/`, `scripts/`, `gradle/` (including `verification-metadata.xml`), `mise.toml`, `mise.lock`, every Gradle build file, `.claude/`, and `.mcp.json` are not in the diff (0 files). No dependency was added; `IntentCompat` comes from androidx.core, already present.
- The 5225 added lines contain:
  - no non-ASCII character, home-directory path, hostname, private address, or mail address, and no token, key, or long encoded run;
  - three "secret" matches, all test strings: a placeholder that proves file text never reaches the screen, a user-information URI form, and a sentence of the implementer report.
- Fixtures:
  - the end-to-end sample is the same git blob as `docs/reference/sample.plan.json` and the bundled asset;
  - `small.plan.json` and `invalid.plan.json` are synthetic ("E2E Small Plan", "First thing");
  - the crowded Notes plan is generated ("Section 1", entries "x").
- The 12 commit messages are clean. Author and committer are the no-reply identity decided in Phase 3. Pull request 7's body (177 characters) is clean, with no comments and no reviews.

## The ten questions, answered briefly

1. Own providers and URI tricks: finding 1. Scheme case (`CONTENT`) fails the exact `content` comparison, and the resolver would not take it either. Encoded characters are decoded before every check. A port makes the authority resolve to nothing. `file:` and `android.resource:` are refused on the share path, but not on the picker path (finding 3). A non-Uri or list extra -> `Unusable`. ClipData against `EXTRA_STREAM`: finding 4.
2. Reading the stream: finding 2. The size bound holds, the same bytes are parsed and written, and every failure is an outcome. There is no time bound, and a stuck read is not interruptible.
3. What is written: finding 10.
4. What is shown: the confirmation shows the plan's name in its own `Text`, so a direction control cannot reorder the app's words there. The rest is findings 5, 6, and 7. The refusal shows the rule's own text and a pointer that is cut to 60 characters with invisible characters escaped. `PlanError.message` never reaches the screen (`ImportDialogs.kt:118-149`).
5. Intent handling: finding 9. Grant lifetime: the read happens at once, on the application context's resolver. The app never takes a persistable permission, and write or prefix grants are unused.
6. The picker path: finding 3. Finding 2 also applies, though a stalled document provider there is the user's own choice.
7. Persistent denial of service: finding 8. The Notes keys are unique (`section-i`, `section-i-block-j`), so no duplicate-key crash. The lazy-list change has a device measurement (676 to 687 ms to open).
8. Phase 4 carries: `ATOMIC_MOVE` on both moves (`PlanStore.kt:193,216`). Import writes are bounded (finding 10). The hostile inputs still need a device run (finding 8).
9. Manifests: findings 1, 9, and 10.
10. Hygiene: finding 11.

## Implementer claims

Checked and hold:
- the share path reads only `EXTRA_STREAM` and never the type or the display name;
- the candidate's bytes are the bytes written;
- the test provider is absent from the release manifest;
- no `.github/`, script, or build-file change;
- the line feed and tab rule is limited to the listed free-text fields, and carriage return is still refused;
- the release manifest holds one provider, not exported.

Narrowed:
- "only a `content` URI whose authority is not the app's own is read" was false at `18b191d` (finding 1) and holds at `0ddb2c9`;
- "nothing ... reaches the screen apart from the plan's name" holds for `message`, but names can carry U+2028 and U+2029 (finding 6);
- "the user can cancel" holds for the dialog, not for the thread (finding 2).

## Could not establish

- Whether the Compose text stack breaks a line at U+2028 or U+2029 (finding 6), and how the escaped isolate renders (finding 7). Both need a device.
- Whether a third-party app can answer `ACTION_OPEN_DOCUMENT` on API 37 (finding 3).
- Whether the test APK's provider is visible to the app outside instrumentation (finding 1, positive control), and whether any common file manager shares without a grant (finding 1, residual (a)).
- How long the three hostile inputs, and a maximal valid plan at start, take on the managed device (finding 8).
- That `0ddb2c9` passes the gate and CI. The implementer reports exit 0; the pull request's `check` on `e79efd9` was still running.
