# yawta design spec

- Status: LOCKED on 2026-12-09 by the planning session (`/new-goal-loop`). Section 3 (decisions) is locked and is not re-litigated. Sections 4 to 12 are the build oracle. Section 13 is the approved roadmap and the process. Section 14 records how each open decision was settled. Section 17 lists the external facts and how far each was verified.
- Date: drafted 2026-12-04, locked 2026-12-09.
- Changing a locked section: reality wins over this document. When a phase finds the spec wrong, it fixes the affected section in the same run with a `> **STATE AS OF YYYY-MM-DD**` callout and notes it in `docs/progress.md`. Reversing a decision in section 3 needs the owner.
- Provenance: written before `/new-goal-loop` ran, in a session that had no Android toolchain, no emulator, and no access to the agent-ops plugin. Nothing in this document has been compiled or run. Checked so far: the plan file schema and the sample plan validate against each other, and the reference page's script passes a syntax check.
- Versions: tool and library versions are deliberately not pinned here. Pin the latest stable releases when Phase 1 starts and record them in `mise.toml` and `gradle/libs.versions.toml`.
- Companion files: `docs/reference/plan.schema.json` (plan file format), `docs/reference/sample.plan.json` (synthetic sample plan), `docs/reference/plan-viewer.html` (behaviour and visual reference, rendered from the sample plan).

## 0. How to use this document

1. Phase 0 (template cut and planning session) is done. `GOAL.md` holds the live phase; `docs/progress.md` holds the ledger.
2. Read only the sections the current phase names. Section 3 is locked. D-2 (application id) is permanent once the first release is installed.
3. Where this document and `docs/reference/plan-viewer.html` disagree, this document wins. Where this document and `CLAUDE.md` or `TESTING.md` disagree, those files win and this document gets fixed.

## 1. Goal

yawta is a native Android companion for one fixed weekly workout plan. It replaces a single-page web reference (the page in `docs/reference/plan-viewer.html` shows the same behaviour with a sample plan). The reasons for going native: the app is easy to find on the phone, its data does not depend on a browser cache, and it can use notifications and alarms.

v1.0.0 is done when all of these hold:

1. A signed APK is published on this repo's GitHub Releases by the pipeline, and it installs over the previous release without losing data.
2. The app shows an imported plan: today's session, the week, every block and item, and the notes.
3. Set and check tracking, and the tracked values of each session (weight, speed, incline, heart rate, or whatever the plan defines), persist across restarts, updates, and reboots and can be read back in a log.
4. Rest and hold timers alert the user when the phone is locked or the app is in the background.
5. A reminder notification arrives before each scheduled session.
6. The gate (`mise run check`) is green with unit, integration, and end-to-end layers, and a pull request cannot merge into `main` unless the CI copy of the gate passes.

Why build instead of adopt (checked 2026-12-09, owner decision: build). Three open-source Android apps were compared from their repositories and F-Droid listings: LiftLog (AGPL-3.0, offline, imports its own plan file format), GymMane (GPL-3.0, offline, weekly plans and a rest timer, no plan file import), and GymLog (MIT, offline, rest timer and history, no weekly plan model). None combines an externally defined weekly plan file, rest and hold timers that alert on a locked phone, a reminder before each session, and per-session tracked values such as speed, incline, and heart rate. LiftLog is the closest; its timers and reminders were not confirmed from its documentation.

Not in v1: accounts, network access, sync, a plan editor, multiple active plans, charts and trend screens, a home screen widget, Health Connect, Wear OS, Play Store distribution, other platforms. Section 16 lists what is planned for later.

## 2. Constraints

- C-1 Public repository. No personal plan content, schedules, places, or health details in tracked files, fixtures, screenshots, pull request text, or commit messages. The bundled plan and every fixture are synthetic. The owner's real plan is a private JSON file that the owner imports on the device. Agents never need to read it and must not ask for it.
- C-2 Offline. The app declares no `INTERNET` permission in v1. A gate step fails if the merged manifest gains one.
- C-3 Template rules. `CLAUDE.md` and `TESTING.md` apply in full: everything through `mise`, warnings are errors, no skipped or silenced tests, a coverage floor enforced by the gate, ASCII-only docs, SHA-pinned actions, conventional commits, changelog discipline, architecture model updated with the code.
- C-4 Distribution is sideloading from GitHub Releases. In-place updates need one stable signing key for the life of the app.
- C-5 Platform: Kotlin only, minSdk 26, compileSdk and targetSdk at the latest stable API level when Phase 1 starts.
- C-6 Development machines may lack hardware virtualization. CI is the authority for end-to-end tests (see D-4).
- C-7 Secrets never pass through an agent transcript. The signing key is created, stored, and uploaded by the owner (section 12.5).

## 3. Decisions locked (do not re-litigate)

Locked 2026-12-09. K-14 to K-22 are the open decisions of section 14 as the owner settled them.

| ID | Topic | Choice | Why | Rejected |
|---|---|---|---|---|
| K-14 | Launcher label (D-1) | `yawta` | Same as the repository name | `Yawta` |
| K-15 | Application id (D-2) | `com.infiniteroomlabs.yawta` | Matches the publisher; a sideloaded app does not need to own the domain. Permanent after the first installed release | An id under another domain |
| K-16 | Repository home | `InfiniteRoomLabs/yawta` (transferred 2026-12-09) | Matches the license holder and keeps personal account names out of tracked files | Staying under a personal account |
| K-17 | Shipping before the ruleset (D-3) | Phases 1 and 2 merge into `main` locally with `--no-ff` and push. From Phase 3 on, everything goes through pull requests | The ruleset arrives in Phase 3 | Pull requests from day one |
| K-18 | End-to-end tests locally (D-4) | `e2e` stays inside `mise run check` on the development machine | The machine has hardware acceleration and an emulator image (checked 2026-12-09); an agent may start the emulator | A CI-only `e2e` step |
| K-19 | SDK licenses (D-5) | The owner accepted the terms on 2026-12-09; an agent may pass the accept flag to the SDK script | Phase 1 runs without stopping. The flag stays explicit in the script | Implicit acceptance inside the script |
| K-20 | Backup (D-6) | On: cloud backup and device-to-device transfer include all four stores | A new phone keeps the history | Off |
| K-21 | Who ships (D-7) | An agent merges phase pull requests and pushes release tags once the gate and CI are green. The signing key stays owner-only (section 12.5) | The loop runs unattended between the attended steps listed in section 13 | Owner merges and tags every phase |
| K-22 | Reminder default and update bot (D-8, D-9) | Reminders are off until the user accepts the one-time prompt after the first import. No dependency update bot in v1 | Least surprise; versions are bumped by hand inside a phase | Reminders on by default; Renovate |
| K-01 | UI stack | Kotlin, Jetpack Compose, Material 3, single activity | Native, and testable both on the JVM and on a device | XML views; Compose Multiplatform (no second platform planned); cross-platform frameworks (not native) |
| K-02 | Modules | One Gradle module `app` with layered packages; `domain` has no Android imports, enforced by a test | Smallest build that still keeps the rules unit-testable | Multi-module split (revisit if build time or boundaries demand it) |
| K-03 | Plan content | Data, not code: a versioned JSON plan file imported at runtime; a synthetic sample is bundled | C-1, and plans change without a release | Hardcoded plan; build-time private overlay (the release APK is public) |
| K-04 | Persistence | Jetpack DataStore with kotlinx.serialization JSON serializers; the active plan as an app-private file | Tiny data, atomic writes, corruption handler | Room (revisit with the weight log); SharedPreferences |
| K-05 | Time | `java.time` with an injected clock, zone provider, and monotonic time source | Deterministic tests for week, DST, and timer logic | Direct calls to system time |
| K-06 | Alerts | `AlarmManager` exact alarms; no foreground service; no WorkManager | A 60-second timer and a wall-clock reminder are alarm-shaped | WorkManager (minutes of slack); foreground service (heavier, typed declarations) |
| K-07 | Dependency injection | Manual `AppContainer` owned by the `Application`, constructor injection | No code generation, trivial test doubles | Hilt, Koin |
| K-08 | Test stack | JUnit 4 on JVM and device, Robolectric for JVM integration, Compose UI test, UiAutomator for system UI | One runner family across all layers | Mixed JUnit 4 and 5 |
| K-09 | Static analysis | ktlint, detekt, Android Lint, Kotlin and Gradle warnings as errors | TESTING.md green rule | Baselines or suppress files |
| K-10 | Coverage | Kover verify rules inside the gate | TESTING.md coverage rule | Coverage as a report only |
| K-11 | Releases | Signed APK built only by CI from a `vX.Y.Z` tag whose commit is on `main` | One reproducible path to an installable build | Local release builds as the normal path |
| K-12 | Versioning | SemVer tags; `versionName` is the tag without `v`; `versionCode = major * 1000000 + minor * 1000 + patch` | Deterministic and monotonic; minor and patch must stay below 1000 | Run-number version codes |
| K-13 | Minimum Android | minSdk 26 | `java.time` and notification channels without desugaring or branches | Lower API levels |

## 4. Behaviour

Terms: a plan has day types; the week maps each weekday to one day type; a day type lists blocks; a block lists items. An item is either `sets` (N circles) or `check` (one toggle). Section 5 defines the file format.

- F-01 App shell. Bottom navigation with four destinations: Plan (start), Log, Notes, Settings. While a timer is active, a timer bar sits above the navigation bar on every destination.
- F-02 Week model. The current week is Monday to Sunday containing today's local date. `selectedDay` is today on cold start and resets to today whenever the local date changes. The user can select any day of the current week. The selection is not persisted.
- F-03 Header and today card. The header shows the plan name, tagline, and summary. The today card shows "Today is <weekday>", the day type's summary, and one more line: when today has items, "Next up: <name of the first item of today that is not done, in plan order>." or "Everything is done for today."; when today has no items, "Next session: <weekday> at <start time>, <day type label>." for the first of the next seven days whose day type has a session, or nothing when no day type has a session.
- F-04 Week strip. Seven buttons, Monday to Sunday, each with the short weekday name and the day type label. States: today (accent outline), selected (inverted colors), complete (check glyph) when the day has at least one item and all are done. Tapping selects the day.
- F-05 Day plan. Title "Today's plan" when the selected day is today, else "<Weekday>'s plan". Progress text "<done> of <total> done" and a progress bar; both hidden when the day has no items. Blocks render in the day type's order with title, optional meta text, the sets option control when `showSetsOption` is true, and items numbered from 1 within each block. A day type with no blocks renders one card with "<label> day" and the summary.
- F-06 Item. Name, dose (accent color), cue (muted), then an actions row. A done item shows its name struck through and is announced as done.
- F-07 Sets item. Shows circles 1..N where N is the current sets option value. The stored value `count` is an integer from 0 to the largest choice. Tapping circle n sets `count` to n - 1 when `count == n`, else to n. Circle i is filled when i <= `count`. The item is done when `count >= N`. When a tap increases `count`, the rest timer starts with the item's `restSeconds` (else the plan's `defaultRestSeconds`, else 60) and the label "Rest"; a rest of 0 starts no timer. Changing N never rewrites stored counts.
- F-08 Check item. One toggle between 0 and 1. Label "Mark done" when 0 and "Done" with a check glyph when 1.
- F-09 Item timers. Each timer on an item renders a button "Start <duration>" (for example "Start 20 seconds", "Start 1 minute 30 seconds") that starts a countdown with that timer's label.
- F-10 Timer. One active timer for the whole app; starting another replaces it. The bar shows the remaining time as m:ss (ceiling of the remaining seconds, 0:00 at the end), the label, a Stop button, and linear progress. At the end the label reads "<label> finished", the device vibrates once for 200 ms, and the bar hides after 4 seconds unless a new timer started. The timer survives rotation, navigation, backgrounding, and process death. While the app is not in the foreground, an ongoing silent notification shows the system countdown with a Stop action, and at the end an alert notification "<label> finished" replaces it (vibration, no sound unless enabled in Settings). Without the notification permission the timer still works in the app and nothing is posted. A timer does not survive a reboot.
- F-11 Sets option. A plan-level control showing the plan's choices with the plan's labels. The chosen value is stored per plan id and defaults to the plan's default.
- F-12 Notes. Renders the plan's note sections in order: a heading, then blocks of type subheading, paragraph, numbered list, bulleted list, definition list, and footnote. Paragraphs and list entries may start with a bold lead.
- F-13 Settings. Plan: name, id, item count, Import plan, Restore sample plan. Reminders: on/off, lead time before the session start (0, 15, 30, 45, or 60 minutes; default from the plan, else 30), notification permission state with a button that requests it or opens system settings. Timers: alert sound on/off (default off). About: version name, version code, commit, open source licenses.
- F-14 Plan import. Two entry points with one flow: the system document picker from Settings, and the system share sheet ("share to yawta") for JSON files. The flow reads at most 262144 bytes, parses, validates (section 5), and on failure shows the first error and the error count and keeps the current plan. On success it shows a confirmation with the plan name, the number of training days, and the item count, then replaces the active plan atomically. Progress stored for other plan ids or item ids is kept. While the bundled sample is active the Plan screen shows a banner "Sample plan. Import your own in Settings."
- F-15 Reminders. For each day whose day type has `session.start`, one notification at the start time minus the lead, in local time: title "<day type label> at <start time>", text = the day type summary; tapping it opens the app on today. Reminders are scheduled only when they are enabled and the notification permission is granted. Only the next upcoming reminder is ever scheduled. It is recomputed on app start, after a reminder fires, on any settings change, on plan import, on boot completed, on time set, on time zone change, and on package replaced.
- F-16 Day rollover. When the local date changes (midnight, time zone change, manual clock change) the screen updates immediately if visible and otherwise on resume.
- F-17 Persistence. Progress is keyed by plan id, ISO local date, and item id, and is never pruned in v1. It survives restarts, updates, and reboots.
- F-18 Accessibility. Touch targets are at least 48dp. Set circles announce "Set 2 of 3, done". Week buttons announce "Monday, Legs, today, complete". Text scales to font scale 2.0 without clipping or overlap. No meaning is carried by color alone. Start and end paddings are used so right-to-left layouts work.
- F-19 Theme. Light and dark themes from the tokens in section 8, following the system setting.
- F-20 Tracked values. An item may define up to four tracked fields in the plan (`track`): for example weight on a sets item, or speed, incline, and heart rate on a walk. Each field renders under the item as a labelled number input with its unit; a field with a `step` also gets minus and plus buttons. The value shown for a date is, in order: the value stored for that date; else, unless the field says `carry: false`, the most recent value stored on an earlier date; else the field's `start`; else empty. A shown value is written to the day (so it enters the log) when the user edits it, or when the item gains a set or is marked done on that day; fields with `carry: false` are only ever written by an edit. Clearing an input removes the stored value. Under the inputs one line reads "Last time: <value> <unit> on <date>." for the first field, or says that no earlier session is logged. Values are non-negative numbers below 100000, shown with at most two decimals.
- F-21 Log. A screen listing every date that has any progress or tracked value, newest first, for the active plan. Each entry shows the date and one line per item: name, tracked values with units, and sets done or "not marked done". The list loads lazily and is read-only in v1; values are corrected by selecting the day on the Plan screen when it is in the current week.

> **STATE AS OF 2026-12-14** (Phase 4 implementation; the Plan and Notes screens are read-only until Phase 6). F-02: the selection resets to today when the activity resumes on another local date than the one the screen shows; a date change while the screen stays visible is F-16 (Phase 6). F-03: "Next up" names the first item of today, since nothing can be done yet; "Everything is done for today." arrives with tracking. F-04: no complete state yet; the seven buttons share the width and the row scrolls sideways when large text needs more room, so at most widths below about 400 dp a button is narrower than F-18's 48 dp (its height is at least 54 dp); the accessibility pass of Phase 10 decides. F-05: the progress reads "0 of N done" with an empty bar. F-06: the actions row is a muted "N sets" line on sets items (N is the plan's default sets choice) and nothing on check items; set circles, the check toggle, timer buttons, and the sets option control arrive with Phases 6 and 8, and a block with `showSetsOption` shows the option as a line of text ("Sets per exercise: 3"). F-14's sample banner arrives with import (Phase 5). Log and Settings are placeholders that say they arrive in a later version.

## 5. Plan file format v1

The structural rules are in `docs/reference/plan.schema.json` (JSON Schema 2020-12). `docs/reference/sample.plan.json` is a valid instance and is the content of the bundled sample; a test keeps the bundled asset byte-identical to it.

An item may carry `track`, a list of tracked fields: `key`, `label`, optional `unit`, optional `start` value, optional `step`, optional `carry` (default true). Top level: `schemaVersion` (always 1), `id`, `name`, optional `tagline` and `summary`, optional `setsOption`, optional `defaultRestSeconds`, optional `reminderLeadMinutes`, `week`, `dayTypes`, `blocks`, optional `notes`. Unknown properties are rejected at every level. Times are 24-hour `HH:mm` local times and are displayed in the device's 12 or 24 hour format.

Semantic rules on top of the schema:

- V-01 `week` maps each of the seven weekday keys to a key of `dayTypes`.
- V-02 Every block id listed in a day type exists in `blocks`.
- V-03 Item ids are unique across the whole plan.
- V-04 `setsOption` is present when any item has kind `sets`; its choice values are unique and ascending; `default` is one of them.
- V-05 A day type's `session.end`, when present, is later than `session.start`.
- V-06 A block is not listed twice in one day type (also in the schema as `uniqueItems`).
- V-07 At most 200 items in the plan.
- V-08 The file is at most 262144 bytes of UTF-8. A leading byte order mark is tolerated and stripped.
- V-09 Tracked field keys are unique within an item.

The validator collects up to 20 errors, each with a JSON pointer path and a rule id, and never throws on hostile input (depth, size, and type errors are reported as validation errors). A file with any other `schemaVersion` is rejected with a message that names the supported version. A future version 2 adds a migration, not a second parser path in the UI.

> **STATE AS OF 2026-12-14** (Phase 4 premise). The newest stable kotlinx.serialization is 1.13.0 (published 2026-11-11; no published security advisory for the project or for `kotlinx-serialization-json`). Its release notes say it is based on Kotlin 2.4.10, while this project pins Kotlin 2.5.0 with the serialization compiler plugin of that version; that the pair works is INFERRED until the Phase 4 build compiles and its tests pass. The JSON parser recurses on nested input, so "never throws on hostile input" needs its own depth limit and a test with deeply nested input, not trust in the library.

> **STATE AS OF 2026-12-14** (Phase 4 implementation; `domain.plan`). kotlinx.serialization JSON 1.13.0 works with Kotlin 2.5.0: the build compiles and every test passes (CONFIRMED). Only the JSON runtime is used (`Json.parseToJsonElement` and the tree), so the serialization compiler plugin is not applied; DataStore (Phase 6) will need it. What the validator does beyond the schema and V-01 to V-09, each reported as an error with its own rule id:
>
> - `depth`: before the JSON parser, which recurses once per level, a pass over the text refuses nesting deeper than 16 levels (a valid plan nests seven), and stops there.
> - `duplicateKey`: the same pass refuses a property named twice in one object, names compared after their escapes are decoded; the parser would keep the last one without a word.
> - `characters`: a string that holds a control character (Unicode category Cc, line breaks included) or a lone surrogate is refused; the schema allows both. Other text, right-to-left marks and overrides included, is plan content and shown as written; where the app places it inside one of its own sentences it is wrapped in a first-strong isolate (section 8).
> - `number`: a number written with more than 40 characters is refused before it is read. No value the schema allows needs more, and reading a long digit string costs quadratic time: a valid plan whose `defaultRestSeconds` was `1.` and about 255000 zeros kept the app at "Loading the plan" for 154 seconds on every start on the managed device (Phase 4 review gate). The schema itself sets no such limit.
> - `encoding` (not UTF-8) and `json` (empty, or not JSON, comments and trailing commas included); V-08 counts the bytes of the file as stored, a byte order mark included.
> - Numbers are compared as decimal numbers, so a number of any size is checked against its range without overflowing; `60.0` and `3e1` are whole numbers, as JSON Schema counts them. A number whose exponent has more than six digits, leading zeros not counted (`5e-0000000001` is 0.5), is taken as far outside every range (or, with a negative exponent, as next to zero, which is 0.0 for the app), unless its digits are all zeros, which keeps it zero. A decimal value is checked once more after it becomes a double: a `step` above zero that is 0.0 as a double (`1e-400`) is refused as `exclusiveMinimum`.
> - A `schemaVersion` other than 1, of any type, is the only error reported; nothing else in such a file is checked. It is read like every other number, so text the JSON library keeps as written although it is not a JSON number (`01`, `+1`, `1.`) is not version 1, while `1.0` and `10e-1` are.
> - An error's message quotes text from the file as an excerpt of at most 40 characters, so it never carries much of the file; the user interface never shows it.
> - The JSON Schema keywords are the rule ids of the structural errors (`type`, `required`, `additionalProperties`, `pattern`, `minLength`, `maxLength`, `minimum`, `maximum`, `exclusiveMinimum`, `enum`, `minItems`, `maxItems`, `minProperties`, `maxProperties`, `propertyNames`, and `oneOf` for an unknown note block type); a block listed twice in one day type is V-06 rather than `uniqueItems`. A missing property is reported on its parent's pointer. A sets choice that was refused is not also compared with `default` (V-04), since it may be the default. Structural errors come in the order of the file, then the V rules that span several places; the user interface maps rule ids to its own text (Phase 5).

> **STATE AS OF 2026-12-14** (Phase 4 review gate; for the Phase 5 implementer). The `characters` rule refuses a line feed and a tab in every string, the `text` fields (note paragraphs and list entries, cues, summaries) included, although `docs/reference/plan.schema.json` allows both. Neither the schema nor this spec says that a text field may hold more than one line, so the rule stays and the schema is unchanged: a plan whose author wrote `\n` in a paragraph is refused with `characters`. Before import ships, Phase 5 settles with the owner either that `text` fields allow U+000A and U+0009 (Compose shows a line feed as a line break), or that the rule is written into the schema (a `pattern` or a `description` on its string definitions), so that the schema and the validator agree. The same decision covers whether `characters` also refuses explicit direction controls (U+202A to U+202E, U+2066 to U+2069) and a string with no visible character; right-to-left text itself stays allowed.

## 6. State and persistence

All state lives in app-private storage.

| Store | Form | Content |
|---|---|---|
| Plan store | File `files/plan/active.json`, written by rename | The imported plan text exactly as validated. Absent means the bundled sample is active. |
| Progress store | DataStore, JSON | `{ "version": 1, "plans": { "<planId>": { "<yyyy-MM-dd>": { "items": { "<itemId>": <count> }, "values": { "<itemId>": { "<fieldKey>": <number> } } } } } }` |
| Settings store | DataStore, JSON | Reminders enabled, lead minutes, timer sound enabled, sets choice per plan id, whether the reminder prompt was shown |
| Timer store | DataStore, JSON | The active timer or none: label, duration, end as monotonic elapsed time, the boot count when it started |

- Counts read from the progress store are clamped to 0..10; a corrupt negative or huge value never reaches the UI.
- Each DataStore has a corruption handler that resets that store to defaults and raises a one-shot message "Saved data was unreadable and has been reset". A corrupt store never crash-loops the app.
- A corrupt or invalid `active.json` falls back to the sample plan with the same message; the bad file is kept as `active.json.bad` for inspection and overwritten by the next import.
- Tracked values read from the progress store are dropped unless they are finite numbers from 0 up to 100000.
- Size: about twenty numbers per day. No pruning in v1.
- Backup (D-6): the four stores take part in Android device-to-device transfer and cloud backup.

> **STATE AS OF 2026-12-14** (Phase 4 implementation; the plan store's read path, `data.PlanStore`). It reads at most 262145 bytes of `active.json`, one more than a plan may have, so a larger file is refused by V-08 without being read whole (`InputStream.readNBytes` needs API 33, so the bounded read is the store's own). An unreadable or invalid file is moved to `active.json.bad` with one atomic move that replaces an earlier `.bad`. If that move fails (a directory named `active.json` that cannot replace a `.bad` directory), the sample is still shown, and so is the message, on every start until the file is gone; the app never fails on it. The bundled sample is parsed like any file, and an invalid sample is a programming error (a unit test keeps it valid and byte-identical to `docs/reference/sample.plan.json`). The read runs on a background thread; on the managed device it took about five seconds for the sample plan in a debug build (Phase 4, `e2e`), so the screen shows "Loading the plan" until it is done.

> **STATE AS OF 2026-12-14** (Phase 4 review gate). Any failure while the store reads or parses `active.json` sets the file aside and shows the sample with the message: an I/O error, a refusal, and also an unchecked exception or a stack overflow that the parser was never seen to raise (150000 mutated files raised none), so that no stored file can make every start fail; an error the process cannot recover from (out of memory) is not caught. So `active.json.bad` does not always hold an invalid plan: an I/O error sets aside a file that may be valid, and Phase 5 must not assume otherwise. The one-shot message lives only in the view model: if the process dies between the read and the snackbar, the file is already set aside and the message is never shown, and if the activity is recreated while the snackbar shows, it can show a second time. Both are accepted for this version.

## 7. Android integration

Permissions, and nothing else (a gate step compares the merged manifest against this list):

| Permission | Why |
|---|---|
| `POST_NOTIFICATIONS` | Reminders and background timer alerts on API 33 and later (runtime permission) |
| `USE_EXACT_ALARM` | Exact alarms on API 33 and later, granted at install |
| `SCHEDULE_EXACT_ALARM` with `maxSdkVersion="32"` | Exact alarms on API 31 and 32 |
| `RECEIVE_BOOT_COMPLETED` | Reschedule the reminder after a reboot |
| `VIBRATE` | Timer finished feedback |
| `<applicationId>.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION`, declared at `signature` level and requested | Added by androidx.core; lets `ContextCompat.registerReceiver(..., RECEIVER_NOT_EXPORTED)` work below API 33 |

> **STATE AS OF 2026-12-09** (Phase 1 review gate; replaces the Phase 1 implementation callout): androidx.core declares and requests the signature permission in the last row. The app declares and holds it itself; it is signature-level, grants nothing, and is not shown to the user. Phase 1 first removed it with `tools:node="remove"`; that would make `ContextCompat.registerReceiver(..., RECEIVER_NOT_EXPORTED)` in any library crash on API 26 to 32, which no gate step can see (Robolectric runs API 37 only), so the merged manifest now keeps it. The manifest check allows exactly this one `<permission>` declaration, which must be `signature` level, and its request, both computed from the application id, on top of the platform permissions above; any other declaration fails the `build` step.

Components: one activity (`MainActivity`, launcher, also handles `ACTION_SEND` for `application/json`), and three receivers, none exported unless a test proves a system broadcast is not delivered otherwise: `ReminderReceiver` (reminder alarm), `TimerReceiver` (timer end alarm and the notification Stop action), `SystemEventReceiver` (boot completed, time set, time zone changed, my package replaced).

> **STATE AS OF 2026-12-09** (Phase 1 review gate): the manifest check in the `build` step also fails on any component with `android:exported="true"` other than the launcher `MainActivity`. androidx.profileinstaller (through Compose) adds an exported receiver, `ProfileInstallReceiver`, guarded by `DUMP`; the build removes it from each variant's merged manifest (`RemoveManifestComponents` in `app/build.gradle.kts`, which fails if the receiver is ever no longer there). First-launch profile installation still runs through the not-exported `androidx.startup` provider; only adb-driven profile and benchmark commands stop working. It is a build step, not a `tools:node="remove"` entry, because the unit-test manifest merge never sees library manifests and would warn that there is nothing to remove. When the receivers above arrive, an exported one fails this check until the test that proves it must be exported is in place and the allowed set names it.

> **STATE AS OF 2026-12-10** (Phase 2 implementation): the instrumented tests build a second APK, the test APK (package `com.infiniteroomlabs.yawta.test`). The `e2e` step builds it and installs it next to the debug APK; it never ships. The `build` step and the release build do not build it, and no CI artifact or release asset contains it (the uploaded debug APK is `app/build/outputs/apk/debug/*.apk` only). Its merged manifest comes from androidx.test and UiAutomator, and it may add, to the test package only: the `instrumentation` element that targets the app; the permissions `INTERNET` (androidx.test's shell client talks to a local socket) and `REORDER_TASKS`; `<queries>` for the androidx.test orchestrator and services packages; the optional `com.android.extensions.xr` library; and three exported androidx.test activities (`InstrumentationActivityInvoker$BootstrapActivity`, `$EmptyActivity`, `$EmptyFloatingActivity`) under a launcher category without the `MAIN` action, so no launcher lists them. None of it reaches the app: the instrumentation runs in the app's process with the app's identity and holds only the app's permissions (which is why the end-to-end test starts the app with its launcher intent; UiAutomator's `startApp` needs a socket and fails there). The manifest check still covers every variant of the app (debug and release) and does not look at the test APK.

> **STATE AS OF 2026-12-09** (planning session, section 17 fact X-12): file managers do not agree on the MIME type of a shared `.json` file. The `ACTION_SEND` filter accepts `application/json`, `text/json`, `application/octet-stream`, and `text/plain` with a `content` URI, and the import flow decides by parsing, never by the declared type. This widens F-14's share entry point; everything else in F-14 is unchanged. Confirm on the emulator's Files app in Phase 5.

Notification channels: `session_reminders` (default importance), `timer_running` (low importance, silent, ongoing countdown), `timer_finished` (high importance, vibration, sound only when enabled in Settings).

Alarms:

- Reminder: wall-clock exact alarm (`RTC_WAKEUP`, allow while idle) for the next reminder instant computed by the domain. When `canScheduleExactAlarms()` is false, fall back to an inexact allow-while-idle alarm.
- Timer end: elapsed-time exact alarm (`ELAPSED_REALTIME_WAKEUP`, allow while idle), so clock changes during a timer do not move it. The same fallback applies.
- Every `PendingIntent` is immutable and uses a fixed request code per purpose, so rescheduling replaces instead of stacking.

Lifecycle rules:

- The process is in the foreground when `ProcessLifecycleOwner` is at least STARTED. `TimerReceiver` posts the finished notification only when it is not; otherwise the in-app bar handles it.
- On start, the app reads the timer store: a timer from an earlier boot is discarded; a timer whose end has passed is cleared; a running timer resumes its countdown.
- The notification permission is requested in context: the first time the user turns reminders on, and the first time a timer is started. A denial is respected; Settings shows the state and how to change it. The app never asks twice in one session.
- After the first successful import of a plan that has at least one session, the app asks once whether to turn reminders on (D-8).
- Known platform limit, to document for the user: after a force stop from system settings, no alarm fires until the app is opened again.

## 8. UI

Design tokens (the reference page uses the same values):

| Token | Light | Dark | Use |
|---|---|---|---|
| bg | `#f3f1f6` | `#16131c` | Screen background |
| surface | `#ffffff` | `#201c29` | Cards |
| ink | `#1e1929` | `#eee9f4` | Text, selected day, timer bar |
| muted | `#5f5870` | `#a69fb6` | Cues, meta text |
| line | `#dcd6e4` | `#37313f` | Dividers, outlines |
| accent | `#a12d66` | `#f08bb8` | Today card, dose text, today outline |
| accentSoft | `#f5e1ec` | `#3b2231` | Timer start buttons |
| onAccent | `#ffffff` | `#24101a` | Text on accent |
| done | `#1c7557` | `#70d1ac` | Filled circles, done buttons, progress, and nothing else |

- Type: display face Bricolage Grotesque for headings and numbers, body face Atkinson Hyperlegible, both bundled as font resources with their license files (verify the licenses allow bundling before adding them; fall back to the system sans-serif otherwise). No dynamic color in v1.
- Plan screen: header, today card (accent background), week strip, optional sample banner, day title with progress, block cards, then bottom navigation. Item rows follow the reference page: number, name and dose on one wrapping row, cue, actions.
- Notes screen: one scrolling column of sections separated by a strong rule.
- Settings screen: grouped rows as in F-13.
- Edge-to-edge with correct insets. Launcher icon: adaptive with a monochrome layer.
- All user interface strings are resources. Plan content is user data and is shown as written.

> **STATE AS OF 2026-12-14** (Phase 4 implementation). Fonts: static TTF files (no variable font, whose axes need `Typeface.Builder` settings), taken unchanged from the upstream repositories at a recorded commit and identical to them by git blob id: Bricolage Grotesque Bold and ExtraBold (`ateliertriay/bricolage` at `84745e5`), and the original Atkinson Hyperlegible Regular and Bold (`googlefonts/atkinson-hyperlegible` at `1cb3116`; the Next family was not needed). The reference page loads weights 600 to 800 of Bricolage; the screens use 700 and 800 only, so SemiBold is not bundled. Each family's `OFL.txt` ships in the APK under `assets/licenses/fonts/`, beside `SOURCES.txt`, which records each file's upstream path, commit, and SHA-256; a unit test checks every font file against it. The window background takes the bg token of the system's light or dark setting (`values-night`) so the first frame does not flash. The theme maps the tokens onto Material's color scheme as well, so Material components (the navigation bar, the snackbar) take the same colors.

> **STATE AS OF 2026-12-14** (Phase 4 review gate). The snackbar takes ink for its container and bg for its text (Material's `inverseSurface` and `inverseOnSurface`); before, those two roles were left at Material's defaults. Plan text that the app places inside one of its own sentences ("Next up: <name>.", the next session's day type label, "<label> day", "<label>: <choice>", and the week strip's spoken "<weekday>, <label>") is wrapped in a first-strong isolate (U+2068 ... U+2069, `ui.plan.isolate`), so a direction control in the plan, such as a right-to-left override, cannot reorder the app's words and punctuation around it; the plan text itself is still shown as written. Item and list numbers take at least 28 dp and grow with the text, so a two-digit number at font scale 2.0 stays on one line (the text of such a row then starts a few pixels further right). The session time falls back to `HH:mm` or `h:mm a` when `java.time` refuses the platform's pattern for the locale (locale `tok` writes `#HH:mm`). At font scale 2.0 on a 320 dp wide screen the navigation bar's labels "Notes" and "Settings" break inside the word; nothing is clipped, and Phase 10's accessibility pass takes it up.

## 9. Architecture

Packages inside `app`:

| Package | Holds | May depend on |
|---|---|---|
| `domain.plan` | Plan model, parser, validator | Kotlin, kotlinx.serialization |
| `domain.schedule` | Week calendar, day resolution, next session, next reminder instant | `domain.plan`, `java.time` |
| `domain.progress` | Count reducers, done rules, day progress, next up, week completion | `domain.plan` |
| `domain.timer` | Timer state, remaining time, display formatting | Kotlin |
| `data` | Plan store, progress store, settings store, timer store | `domain`, DataStore |
| `alerts` | Alarm scheduler, notifier, receivers | `domain`, `data`, Android |
| `ui` | Activity, navigation, screens, view models, theme | everything above |

`domain` must not import `android.*` or `androidx.*`; a unit test scans the compiled classes or sources and fails on a violation. View models expose immutable state as `StateFlow` and take events as function calls. Time enters only through injected providers.

> **STATE AS OF 2026-12-09** (Phase 1 implementation): the rule reads the constant pool of every compiled class under `domain`, so a fully qualified reference without an import fails it too. The Compose compiler plugin runs on the whole `app` module and stamps every class, `domain` included, with the class-file-only annotation `androidx.compose.runtime.internal.StabilityInferred`; the source never names it and nothing loads it at run time, so the rule ignores exactly that name and nothing else.
>
> **STATE AS OF 2026-12-09** (Phase 1 review gate): the rule has two halves, compiled classes and sources. The class half cannot see an Android compile-time constant such as `AlarmManager.RTC_WAKEUP`, which the compiler inlines, so a second test fails on any `android.` or `androidx.` name (imports and comments included) in the Kotlin or Java sources under `domain`; the main sources are an input of the test task, so an edit that leaves the class files unchanged still re-runs it. A control runs both halves over `ui`, which must report `androidx.activity.ComponentActivity`, so a scan that finds nothing cannot pass for the wrong reason. From Phase 4, when `domain` has classes, also assert that the domain scan reads at least one class.
>
> **STATE AS OF 2026-12-14** (Phase 4 implementation): a third test asserts that the class scan reads `domain/plan/PlanParser.class` and a class under `domain/schedule`, and that the source scan reads `domain/plan/PlanParser.kt`. `domain.plan` uses only Kotlin and kotlinx.serialization, as the table says: times are its own `ClockTime` and weekdays its own `Weekday`, and `domain.schedule` turns them into `java.time` values. The plan store is `data.PlanStore`, which depends on `domain.plan`. `ui` holds one view model for the Plan and Notes screens (`ui.plan.PlanViewModel`), which reads the store on an injected dispatcher and the date from an injected clock; the activity creates it through `AppContainer`.

```mermaid
graph LR
  user([User]) --> ui[yawta.ui]
  ui --> domain[yawta.domain]
  ui --> planStore[(yawta.planStore)]
  planStore --> domain
  ui --> stateStore[(yawta.stateStore)]
  ui --> alerts[yawta.alerts]
  alerts --> domain
  alerts --> planStore
  alerts --> stateStore
  alerts --> android[Android OS]
  android -.-> alerts
  user --> releases[GitHub Releases]
```

LikeC4 elements by FQN. Section 13 says which phase adds each one; the model starts with only `user` and `yawta`.

| FQN | Kind | Description | Technology |
|---|---|---|---|
| `user` | actor | The person who follows the plan | |
| `yawta` | system | The Android app | |
| `yawta.ui` | component | Screens, navigation, view models | Kotlin, Jetpack Compose |
| `yawta.domain` | component | Plan, schedule, progress, timer, and reminder rules | Kotlin, no Android imports |
| `yawta.planStore` | datastore | Active plan file and the bundled sample | App-private file, kotlinx.serialization |
| `yawta.stateStore` | datastore | Progress, settings, timer | Jetpack DataStore |
| `yawta.alerts` | component | Alarm scheduling, receivers, notifications | AlarmManager, NotificationManager |
| `android` | system, `#external` | Alarms, notifications, document picker, share sheet | Android OS |
| `releases` | system, `#external` | Signed APK distribution | GitHub Releases |

Relationships: `user -> yawta.ui` uses; `yawta.ui -> yawta.domain`; `yawta.ui -> yawta.planStore` reads and writes; `yawta.planStore -> yawta.domain` parses and validates the plan file (added at the Phase 4 review gate, see below); `yawta.ui -> yawta.stateStore` reads and writes; `yawta.ui -> yawta.alerts` starts and stops timers, reschedules reminders; `yawta.alerts -> yawta.domain`; `yawta.alerts -> yawta.planStore` reads; `yawta.alerts -> yawta.stateStore` reads and writes; `yawta.alerts -> android` schedules alarms and posts notifications; `android -> yawta.alerts` (async) delivers alarms and system broadcasts; `user -> releases` downloads the APK.

> **STATE AS OF 2026-12-14** (Phase 4 review gate). The plan store parses and validates the plan file itself: `data.PlanStore` is the only caller of `domain.plan.PlanParser`, and `ui` uses the domain's plan model and `domain.schedule`, never the parser. The model therefore has `yawta.planStore -> yawta.domain` 'parses and validates the plan file' (allowed by the table above: `data` may depend on `domain`), and the label of `yawta.ui -> yawta.domain` is 'reads the plan model, resolves the week' instead of 'validates the plan, resolves the week'; the graph and the relationship list above carry the new edge.

## 10. Toolchain and gate

- `mise.toml [tools]`: add a pinned JDK (current LTS). Keep `usage`, `node`, `pnpm`. No Gradle tool entry: Gradle comes from the committed wrapper with `distributionSha256Sum` set, and the wrapper is invoked only from mise tasks and `scripts/check.sh`.
- Android SDK: `scripts/android-sdk.sh` (a `#USAGE` script, task `mise run sdk`) installs pinned command-line tools after verifying their SHA-256, then the platform, build tools, platform tools, and for end-to-end runs the emulator and one system image. `ANDROID_HOME` is set in `mise.toml [env]` to a gitignored directory. License acceptance is an explicit flag on the script, never implicit (D-5).
- Gradle: Kotlin DSL, version catalog, configuration cache on, `org.gradle.warning.mode=fail`, repositories limited to `google()` and `mavenCentral()` plus the plugin portal for plugins.
- Warnings as errors: Kotlin `allWarningsAsErrors`, Android Lint `warningsAsErrors` and `abortOnError` with no baseline file, detekt with `maxIssues: 0`.
- Version inputs: Gradle properties `yawta.versionName`, `yawta.versionCode`, `yawta.commit`; defaults `0.0.0-dev`, `1`, `dev`.
- Signing inputs: environment variables `YAWTA_KEYSTORE_FILE`, `YAWTA_KEYSTORE_PASSWORD`, `YAWTA_KEY_ALIAS`, `YAWTA_KEY_PASSWORD`. When they are absent the release build is produced unsigned, so the gate can still exercise the minified build.

> **STATE AS OF 2026-12-09** (Phase 1 premise check). Latest stable versions read from the Maven metadata, the Gradle version service, and the SDK repository index: Android Gradle plugin 9.5.3, Gradle 9.9.3, Kotlin 2.5.0, Compose BOM 2026.12.00, Robolectric 4.18.1, Kover 0.9.11, ktlint 1.8.0, Build Tools 37.0.0, platform API 37; `mise` offers Temurin 25 and 21 as LTS builds. Phase 1 pins these in `mise.toml` and `gradle/libs.versions.toml`, which are the source of truth from then on. Two rules follow. JDK: pin the newest LTS on which every gate tool runs; try 25 first and fall back to 21 only with the failing tool named in the build file. detekt (K-09): its last stable release, 1.23.8, is built against Kotlin 2.0.21 and Gradle 8.12, while 2.0.0-alpha.7 is the first release built against Gradle 9.9.3 and AGP 9.5.3. Try 1.23.8 first; if it cannot run on the pinned toolchain, use the 2.0 pre-release as the one exception to "latest stable", recorded in the version catalog with this reason, and replace it with the stable 2.0 when that exists. detekt never ships in the APK. If neither detekt release can analyse Kotlin 2.5.0 sources, pin Kotlin to the latest 2.4 patch instead of dropping detekt.

> **STATE AS OF 2026-12-09** (Phase 1 implementation). What the pinned toolchain actually allowed, and where the build departs from the list above:
>
> - JDK: Temurin 25 LTS. Every gate tool runs on it. ktlint and detekt print `sun.misc.Unsafe` deprecation warnings from the Kotlin compiler they embed; those come from the tools' internals, fail nothing, and stay visible. The Robolectric test JVM gets `--enable-native-access=ALL-UNNAMED`, the grant JDK 25 asks for before Robolectric's native runtime loads.
> - Gradle: 9.9.3 (corrected by the Phase 1 review gate; the implementation pinned 9.7.1, which is inside ten published Gradle security advisories fixed by 9.9.2: https://github.com/gradle/gradle/security/advisories). Kover 0.9.11, the latest release, calls `Configuration.setVisible` when the plugin is applied (deprecated in Gradle 9.8) and `Task.getAnt` when its report and verify tasks run (deprecated in Gradle 9.9); Kover issues 836 and 842, fixed on Kover's main branch, not released. So `app/build.gradle.kts` applies Kover only with `-Pyawta.coverage=true`, which only the `cover` step passes, and that step alone runs with `--warning-mode=all` and fails on any deprecation line except the exact Kover messages listed in `scripts/check.sh` (a third one, or one from any other plugin or build script, fails it). Every other Gradle call in the gate passes `--warning-mode=fail` on its command line, so a `gradle.properties` in the Gradle user home cannot relax it, and `org.gradle.warning.mode=fail` stays in the project's `gradle.properties` for everything else. The cost: the unit tests run twice in a full gate, once in `test` and once with the coverage agent in `cover`. When a Kover release carries the fixes, apply it unconditionally again and drop the property, the message list, and the `all` mode.
> - Configuration cache and deprecations (Phase 1 review gate): Gradle stores a configuration cache entry even when a deprecation raised during configuration fails the build, and a rerun reuses the entry without configuring, so it passes. `scripts/check.sh` deletes `.gradle/configuration-cache` after every failed Gradle step, so a red gate stays red until the cause is fixed. CI never reuses an entry.
> - detekt: 1.23.8 as a plain program (the CLI, resolved from the version catalog and run by a Gradle `JavaExec` task over all of `app/src`), not as its Gradle plugin. The 1.23.8 plugin calls `ReportingExtension.file`, deprecated in Gradle 9, so it fails under `warning.mode=fail`. The CLI runs on JDK 25 and analyses this phase's Kotlin 2.5.0 sources. It parses with Kotlin 2.0.21, and (corrected by the Phase 1 review gate) syntax newer than Kotlin 2.0 does not make it fail: it passes silently, and on the two constructs tried (a `when` guard, multi-dollar interpolation) its rules still ran inside them. The trigger for detekt 2 is therefore a check that can fail: the phase that first uses post-2.0 syntax plants an ordinary detekt violation inside the newest construct in its premise check and confirms detekt reports it.
> - Android Lint: `warningsAsErrors` and `abortOnError` with no baseline, with one exception: the "newer version available" checks (`AndroidGradlePluginVersion`, `GradleDependency`, `NewerVersionAvailable`) are informational. They still appear in the report, but their result changes when an upstream project publishes, not when this code changes, and versions move by hand inside a phase (K-22). (Phase 1 review gate: naming `NewerVersionAvailable` is what keeps it informational; the check runs whether or not it is named. The version catalog is declared as an input of every Lint analysis task, because the build cache restored an analysis made with other versions.)
> - Packaging (Phase 1 review gate): one more exception to "warnings are errors". `keepDebugSymbols` names the one prebuilt native library from androidx.graphics (through Compose), which the Android Gradle plugin cannot strip without the NDK; it would warn and package it as shipped, and the setting packages it as shipped without the warning.
> - Android SDK: command-line tools 24.0 ship `sdkmanager` as a deprecated wrapper around the Android CLI that downloads the newest CLI unpinned and ignores `--licenses`. `scripts/android-sdk.sh` verifies the command-line tools archive and a pinned Android CLI against their SHA-256 and installs the packages with that CLI. Both the CLI and the Android Gradle plugin keep state in `ANDROID_USER_HOME`, which `mise.toml` points at a second gitignored directory inside the repository (`.android-user/`), so the debug signing key and the CLI stay out of the user profile. `buildToolsVersion` names the installed Build Tools 37.0.0 (the plugin's default, 36.0.0, is not installed) and `android.builder.sdkDownload=false` stops the plugin from fetching packages itself.
> - Robolectric 4.18.1 runs API 37 against `org.robolectric:android-all-instrumented:17-robolectric-16653203-i7`, resolved by Gradle from the version catalog and read in Robolectric's offline mode, so tests never download into the user's Maven repository.
> - Android CLI, residual trust (Phase 1 review gate): its publisher (Google, served from dl.google.com) and both pinned digests match the vendor's published `.sha256` files, and the Windows binary carries a valid Google signature. The Linux binary is unsigned, so its pin is trust on first use; `--no-metrics` was read statically, not observed on the network; and the CLI checks for updates on its own at install time (it writes `last_update_check`). Later phases keep calling the pinned binary by path, never the `android` launcher or `sdkmanager` under `.android-sdk/cmdline-tools/`.
> - `banned` (Phase 1 review gate): the suppression rule sees every form of the annotations in the table below, with any use-site target (`@file:`, `@get:`), the bracket form (`@[...]`), or a qualified name (`@kotlin.Suppress`, `@org.junit.Ignore`, `@android.annotation.SuppressLint`), and every `assume*(...)` call. The issue link must be an issue of this repository (`https://github.com/InfiniteRoomLabs/yawta/issues/<n>`). A test is any function under an annotation named `Test`, qualified or not, in any test source set. Suppress files fail too: a `lint.xml` (Lint is configured in the build script) and a ktlint rule set to `disabled` in an `.editorconfig`.

> **STATE AS OF 2026-12-10** (Phase 2 implementation). What the `e2e` step and the SDK script do, as built and run:
>
> - Android SDK: `scripts/android-sdk.sh` also installs `emulator@37.3.10` (the stable channel) and `system-images/android-37.0/default/x86_64@6` with the pinned Android CLI, behind the same license flag; a second run changes nothing. No digest is checked for these two, nor for the platform, build tools, and platform tools: not because none could be (the SDK repository index gives each archive's URL and a SHA-1, though no SHA-256, so the script could fetch and hash the file itself), but because the script lets the pinned Android CLI download and unpack the package (reworded by the Phase 2 review gate; this bullet first said a digest "cannot" be checked). What is trusted for these packages: TLS to dl.google.com; whatever checking the Android CLI does on the archive, which nobody here has inspected; the version string each package reports once installed, which an altered archive would carry as well; and, in CI, the restored SDK cache (section 12.1). They are pinned by exact version and checked by that version string. The system image needs emulator 37.2.11 or later (index dependency). Together they take about 3.6 GB on disk.
> - Managed device: `testOptions.managedDevices.localDevices` declares `api37` (`device = "Pixel 2"`, `sdkVersion = 37`, `systemImageSource = "aosp"`, `require64Bit = true`, `pageAlignment = FORCE_4KB_PAGES`, `testedAbi = "x86_64"`). The plugin (9.5.3) turns that into `system-images;android-37.0;default;x86_64`: `aosp` is its name for the `default` image, and from API 37 on it always adds the minor version (`android-37.0`). `sdkVersion` replaces the deprecated `apiLevel`. Without `pageAlignment` the plugin warns that it cannot tell the page size for API 37 and picks the 4 KB image anyway; without `testedAbi` it warns that the default moves to `arm64-v8a` in AGP 10, which this image cannot run. That warning still prints from `api37Setup` on every run: the setup task's own `testedAbi` property is never set from the DSL in AGP 9.5.3 (its creation action does not wire it; read from the plugin's bytecode), so no build setting can silence it. It is a plugin log line, not a Gradle deprecation, and fails nothing; the value the DSL sets is the one the test run uses. `android.builder.sdkDownload=false` stays: the plugin uses the image `mise run sdk` installed and never fetches one. It writes the AVD to `.android-user/avd/gradle-managed/` (inside the gitignored `ANDROID_USER_HOME`), boots it once in `api37Setup` to save a boot snapshot, and every test run loads that snapshot read-only and shuts the emulator down at the end.
> - The step: it first runs the SDK script without its flag (so a missing package fails with the command that installs it), then asks the repository's own `adb` (never one on `PATH`) for devices; if that `adb` cannot list them, the step fails and says so. Which listed device it uses (Phase 2 review gate): one whose serial `E2E_DEVICE_SERIAL` names (a comma-separated list), or an emulator (`getprop ro.kernel.qemu` prints `1`) on which the app is not installed (`pm path com.infiniteroomlabs.yawta` prints nothing); every other listed device, including one `adb` reports as `unauthorized` or `offline`, is skipped with a one-line reason. The connected test task installs the debug build, which has the release build's application id, and when it ends it removes the app and the test APK, data included, also when the app was on the device before the run (seen on a hand-started emulator), so a gate run must never pick a phone or an installed app unasked. The chosen serials reach Gradle in `ANDROID_SERIAL`: the Android Gradle plugin 9.5.3 splits that variable on commas (`ConnectedDeviceProvider`, read from the plugin's bytecode) and fails with "Connected device with serial '...' not found!" on one it does not see (with `emulator-5584,emulator-9999` and only the first running, it named only the second). With a device chosen the step runs `:app:connectedDebugAndroidTest`. With none it runs `emulator -accel-check`; if that fails it prints the check's output and "this machine offers it no hardware virtualization (KVM on Linux, the Windows Hypervisor Platform on Windows)" and fails, and otherwise it runs `:app:api37DebugAndroidTest`. Both test tasks run with `--rerun`: without it a second gate run on an unchanged tree reported `e2e` green in 6 seconds with the test task up-to-date, so no test had run, while a device test's result also depends on the device. The step deletes `app/build/outputs/androidTest-results/` before the test task and afterwards requires that every result file there reports at least one test and `skipped="0"` (Phase 2 review gate): a runner filter (`testInstrumentationRunnerArguments` in a build script, or `android.testInstrumentationRunnerArguments.<name>` in a `gradle.properties`, which can also sit in the Gradle user home, outside the tree and outside `banned`) or an empty instrumented source set had ended the step green with no test run. When the test task fails, which by itself prints only "There were failing tests", the step prints each failed test's name, its failure message, and the stack frames in the app's own code from the result files. A warm `e2e` step (device already set up) takes about a minute on the development machine. Every Gradle call keeps `--warning-mode=fail`. Instrumented tests are never retried (R-3); nothing in the build sets a retry or an orchestrator.
> - GPU mode: the gate passes no `android.testoptions.manageddevices.emulator.gpu` option, so the plugin's default `-gpu auto-no-window` applies. On the development machine (Windows Hypervisor Platform) runs pass without `swiftshader_indirect`, and a run with it failed exactly as one without it (below), so the flag fixes nothing here; setting it would also print the plugin's "experimental option" warning on every run. CI: section 12.1.
> - The System UI dialog: the plugin takes the boot snapshot 5 seconds after `sys.boot_completed`, and that wait is not configurable (`AvdSnapshotHandler`, `extraWaitAfterBootCompleteMs = 5000`). The managed device has 2 virtual CPUs, 2 GB of RAM, and no GPU, and on its first boot System UI took longer than the 20-second service timeout to start (`am_anr ... executing service com.android.systemui/.SystemUIService, waited 21645ms`, boot finished at 65 seconds of uptime). The snapshot then held the "System UI isn't responding" dialog, and every run that loaded it began with the dialog over every window, so the accessibility tree held no app window and the first runs failed with "the app did not come to the foreground" although the activity was resumed and drawn. It happened on two of three snapshots made on the development machine, with and without `swiftshader_indirect`. The test now presses Wait on such a dialog before it starts the app (the dialog then closes and does not come back), and fails if the dialog names the app itself.
> - `banned`: also stops `@SdkSuppress`, `@RequiresDevice`, and `@FlakyTest` (any annotation form) without a link to an issue of this repository on the same line, and a detekt rule or rule set switched off in `config/detekt/` (`active: false`, `no`, or `off`, quoted or not) without one. The taxonomy-tag rule already covered `androidTest`; a plant there fails it. Added by the Phase 2 review gate: `@CustomFilter` (androidx.test runner 1.7.0 has no `RequiresDisplay`), `AssumptionViolatedException`, and an import alias or a `typealias` of any listed annotation, which hides its name from the `@` form (an aliased `@SdkSuppress` on the device test had passed `banned` and ended `e2e` with no test run); and `active: false` in flow style (`Rule: {active: false}`), with a quoted key, or with a space before the colon.

> **STATE AS OF 2026-12-10** (Phase 3 implementation). What the release path added to the toolchain, as built:
>
> - Signing inputs: the release APK is signed only when all four variables are set and not blank; some but not all of them fails the build, and a keystore path that names no file fails it too. The release build (`mise run release:build`, `scripts/release-build.sh`) passes `-Pyawta.signed=true`, with which any missing or blank input fails the build instead of producing an unsigned APK. The keystore is read as PKCS12 (section 12.5). `dependenciesInfo` leaves out the dependency metadata block, which is encrypted for Google Play (C-4). With none of the four set, the gate still builds the minified release APK unsigned.
> - Build Tools (the decision this phase owed): the SDK script still does not fetch and check the Build Tools archive itself; the pinned Android CLI downloads and unpacks it, as for the other packages. Fetching the archive a second time in the script would check the bytes the script downloaded, not the bytes the CLI installed. What the script checks instead, on every run and after any install, is the one Build Tools file the release workflow runs on a signed APK: `build-tools/37.0.0/lib/apksigner.jar`, pinned by SHA-256. The release scripts start it with the pinned JDK (`java -jar`), never through the `apksigner` wrapper script. The pin was read from both build-tools 37.0.0 archives (Linux and Windows, each first checked against the SHA-1 the repository index lists); the jar is the same file in both. A jar that differs by one byte fails `mise run sdk` and the `e2e` step, which runs the script. The rest of Build Tools stays trusted by version as described above; the release build uses one more file from it, `aapt2`, only to read the version back out of the signed APK. The Android Gradle plugin signs with apksig from Maven (`com.android.tools.build:apksig`), not with Build Tools.
> - `mise run sdk -- --no-emulator` leaves out the emulator and the system image, which only the `e2e` step needs; the release workflow's signing job installs with it.
> - Gradle dependency verification: `gradle/verification-metadata.xml` holds the SHA-256 of every artifact the gate's Gradle calls and the release build resolve, plugins included, written by Gradle 9.9.3 (`--write-verification-metadata sha256`, through `mise run deps:metadata`, `scripts/dependency-metadata.sh`) on Windows and on Linux; verification is strict, so a missing or different checksum fails the build. Javadoc and sources jars are exempt (`trusted-artifacts`), as Gradle's documentation suggests for IDE imports; no build step runs them. The checksums are what Maven Central, Google's Maven repository, and the plugin portal served when the file was written: a first-use trust, as Gradle's documentation says of bootstrapping, cross-checked only in that the Windows and Linux runs downloaded the same files independently. PGP signature verification is not used. Some artifacts exist per operating system (the Android Gradle plugin's `aapt2` has a `-windows` and a `-linux` jar), so the file needs a run on each; the `Dependency metadata` workflow runs the task on Linux for every pull request that touches the Gradle build and fails when Linux adds entries. The managed-device test run resolved nothing beyond the other gate steps, on Windows or on Linux. The first Linux run, on an empty Gradle cache, added nine entries the Windows run had not written: the `aapt2` Linux jar and eight POM and module files (BOMs and parent POMs of Guava, Groovy, Bouncy Castle, the Kotlin Gradle plugins, and JUnit). Their SHA-256 were cross-checked against the same files in the development machine's Gradle cache (three) and fetched again from Maven Central and Google's Maven repository (the other six); all nine matched.
> - `mise.lock` (lockfile version 3, written by `mise lock --platform linux-x64,windows-x64`) pins the download URL and SHA-256 of every `[tools]` entry on both platforms; `jdx/mise-action` installs with `--locked` when it exists, so CI installs exactly those files. `mise install` here leaves it unchanged.

> **STATE AS OF 2026-12-11** (Phase 3 review gate). Two changes to the callout above:
>
> - Every Gradle command line of the gate (`scripts/check.sh`) and of the release build (`scripts/release-build.sh`) passes `--dependency-verification strict`. Strict is Gradle's default, but a Gradle property set outside the repository (`org.gradle.dependency.verification=lenient`, in `GRADLE_OPTS` or in a Gradle user home's `gradle.properties`) relaxed it: with the gate as first committed, QA changed one checksum, set that property, and saw the verification message printed and the build pass; with the flag the build failed. The command line outranks the property, as with `--warning-mode=fail`.
> - The release build now gives the signing inputs to the Gradle process alone and removes the keystore as soon as Gradle returns, so `aapt2` (trusted by version only, as above) and apksigner run with neither the secrets in their environment nor the keystore on disk (section 12.3 callout of 2026-12-11).

> **STATE AS OF 2026-12-14** (Phase 4 implementation). What the toolchain needed for the first product code:
>
> - `arch`: every LikeC4 command of the gate, of `scripts/arch-gen.sh`, and of the `arch:*` tasks passes `docs/architecture` as its workspace instead of the repository root. With the root as the workspace, LikeC4 also read ignored directories, so a second copy of the model (a clone under `build/`, a worktree under `.worktrees/`) loaded as a second project and failed validation with "Specify exact project" (Phase 3 QA finding 11); with a copy under `build/` the step now passes. `likec4 gen mermaid` has no project option, so the workspace path is the fix for all three commands. The `likec4` MCP server still reads from the root.
> - ktlint's `max_line_length` is 120 in `.editorconfig`, the same as detekt's `MaxLineLength`: `ktlint_official` allows 140 and joins wrapped lines up to that, which detekt then refuses. The build scripts were reformatted to it once.
> - No Kotlin syntax newer than 2.0 is used (no `when` guards, multi-dollar interpolation, context parameters, or non-local `break` and `continue`), so detekt 1.23.8 needed no planted-violation check this phase.
> - Robolectric's legacy graphics mode measures every character as one pixel, so a test cannot tell clipped text from fitting text; the Compose tests that check clipping run in native graphics mode (`@GraphicsMode(NATIVE)`), which lays text out with the bundled fonts. `TextLayoutResult.hasVisualOverflow` reports every short single line as overflowing (the paragraph is as wide as the constraint, the reported size is the text's own), so the check compares each line's extent with the laid-out size instead, and a test plants clipped text to show it fails.
> - `createComposeRule()` starts `androidx.activity.ComponentActivity`, which the app's manifest does not declare. The library that declares it for tests (`ui-test-manifest`) would add an exported activity to the debug APK, which the manifest check refuses; the tests register the activity with Robolectric's package manager instead (`ComponentActivityRegistration`).

Gate steps in `scripts/check.sh`, in this order, each also runnable alone as `mise run check -- <step>`:

| Step | Runs | Fails when |
|---|---|---|
| `fmt` | ktlint check, no writes | Any formatting difference |
| `lint` | detekt, Android Lint for debug and release | Any finding or warning |
| `banned` | grep rules | `@Ignore`, `@Disabled`, `assumeTrue`, `assumeFalse`, `@Suppress`, `@SuppressLint`, `noinspection`, or `tools:ignore` without an issue link on the same line; a test method whose name does not start with a taxonomy tag; a lint baseline file |
| `test` | JVM unit and Robolectric tests | Any failure |
| `cover` | Kover verify and report | Coverage below the floors in section 11 |
| `build` | Debug APK and minified release APK; manifest check | Build failure; a permission outside section 7; an `INTERNET` permission |
| `e2e` | Instrumented tests on a connected device, else on a Gradle managed device | Any failure; no device and no virtualization (it fails, it does not skip) |
| `arch` | Existing LikeC4 step | Invalid, unformatted, or stale model |

Flip the dirty-tree banner in `check.sh` to a hard failure once review lanes run, as its comment already says.

## 11. Test strategy

Rules from `TESTING.md` apply as written. This section says how they map to Android.

Layers:

- Unit (JVM, no Android): everything in `domain`. Table-driven tests over reducers, the validator, the week calendar, next session, next reminder instant, and timer formatting. Fake clock, fixed zones.
- Integration (JVM, Robolectric): stores against real DataStore files in a temp directory, including corruption recovery and two instances over the same files as a stand-in for process death; the alarm scheduler against the shadow alarm manager; the notifier against the shadow notification manager; receivers driven by broadcast intents; view models over real stores with a fake clock; Compose UI tests for every screen; the import flow over a real content stream.
- End-to-end (device or emulator): Compose UI test plus UiAutomator, with animations disabled and no retries.
- Manual: only what automation cannot reach, in `app/src/test/manual/` in the agent-ops manual-test format.

Test names start with a taxonomy tag and an underscore so one grep finds them on both JVM and device: `happy_`, `sad_`, `raging_`, `edge_`, `corner_`. Appendix B seeds the cases. A feature is not done until every applicable tag is covered.

Coverage floors, enforced by `cover`: `domain` at least 95 percent of lines and 90 percent of branches; the whole app excluding `ui` composables and generated code at least 85 percent of lines. Exclusions are listed in the build file with a one-line reason each and stay tiny: generated code, Compose previews, and the activity entry point.

> **STATE AS OF 2026-12-10** (Phase 2 implementation): instrumented tests do not count toward the coverage floors. Kover measures the JVM tests only (`cover` runs `testDebugUnitTest` under its agent); the `e2e` step runs on a device with no coverage agent and produces no coverage data, so code is covered only by a JVM or Robolectric test. Phase 2 left the Kover exclusion list unchanged.

End-to-end cases (keep this list at ten or fewer; every other behaviour belongs in a lower layer):

| ID | Tag | Case |
|---|---|---|
| E2E-01 | happy | Cold start shows the sample plan, the sample banner, and today |
| E2E-02 | happy | Tapping sets and checks updates progress, next up, and the week strip; state survives activity recreation |
| E2E-03 | edge | State written by one instrumentation run is present in a second run after the process was killed (two invocations inside the `e2e` step) |
| E2E-04 | happy | A short timer counts down in the bar, shows the finished state, and hides |
| E2E-05 | happy | With the app in the background, the finished notification appears in the shade when a timer ends |
| E2E-06 | happy | A reminder for a session a few minutes ahead appears, and tapping it opens the app on today |
| E2E-07 | sad | Notification permission denied: timers still work in the app, Settings shows the state, nothing is posted |
| E2E-08 | happy | A plan shared to the app as a JSON file is validated, confirmed, and becomes the active plan |
| E2E-09 | sad | An invalid plan shared to the app shows the first error and leaves the active plan unchanged |

E2E-04 to E2E-06 use test plans with timers and sessions seconds or minutes away; they are pushed through the share intent, never bundled in the release.

> **STATE AS OF 2026-12-14** (Phase 4 implementation): E2E-01 is `ColdStartTest` without the sample banner, which arrives with import (Phase 5): the sample plan's name, "Today is <weekday>", and today selected in the week strip. The System UI dialog precondition is one shared rule (`SystemDialogRule`). The Compose test rules of the `v2` package drive recomposition only while the test waits through the rule; a test that waited with UiAutomator alone saw "Loading the plan" for good, although the plan had been read after about five seconds, so the test waits through the rule first and then reads the screen with UiAutomator. Two `e2e` runs started back to back both passed: by the time the second run listed devices, the first run's emulator had left `adb devices`, so the selection rule is unchanged (the Gotcha in `CLAUDE.md` stands). The Robolectric tests of the Plan and Notes screens run in both themes and at font scale 2.0 on a 320 dp wide screen; the view model is tested over the real plan store (the asset read through the Android asset manager, files in a temporary directory) with a fake clock.

Manual tests (each file names what blocks its automation):

| ID | Check | Blocked by |
|---|---|---|
| MT-001 | Install the new release over the previous one on a real phone; data is intact | Needs two signed releases and a physical device |
| MT-002 | A reminder arrives on time while the phone has been idle and unplugged | Doze and vendor battery behaviour are not reproducible on an emulator |
| MT-003 | A timer finished alert arrives with the screen locked | Same |
| MT-004 | The reminder still fires after a reboot | Reboot inside instrumentation is not possible |
| MT-005 | Import through the system document picker | System picker UI differs by device and API level |

## 12. CI/CD

```mermaid
graph TD
  pr[Pull request] --> check[CI job: check]
  check -->|required by the main ruleset| merge[Merge commit on main]
  merge --> tag[Tag vX.Y.Z on a main commit]
  tag --> guard[release: guard]
  guard --> gate[release: full gate]
  gate --> build[release: signed build]
  build --> publish[release: GitHub Release]
```

### 12.1 CI workflow (`.github/workflows/ci.yml`, extended)

- Triggers stay `pull_request`, `push` to `main`, and `workflow_call`. Permissions stay `contents: read`. Add a concurrency group per ref that cancels superseded pull request runs. Add `timeout-minutes`.
- Keep one job named `check`. Its name is the required status check, so the gate locally and the gate in CI are the same command.
- Steps: checkout; mise install; Gradle setup with caching and wrapper validation; the existing pnpm dlx cache; enable KVM for the runner user; restore the AVD cache; start an emulator with an emulator runner action and run `mise run check` as its script; upload test reports, the coverage report, and the debug APK even on failure.
- Every action is pinned to a full commit SHA with a version comment, like the existing steps.
- No secrets are available to this job. Never use `pull_request_target`.

> **STATE AS OF 2026-12-10** (Phase 2 premise check, read from the primary sources). CI does not use an emulator runner action; the `e2e` step starts a Gradle managed device itself, in CI exactly as on a machine with no connected device. Reasons and facts:
>
> - The emulator runner action (`ReactiveCircus/android-emulator-runner`, latest v2.38.0) downloads its own command-line tools, pipes `yes` into `sdkmanager --licenses`, and installs packages into `ANDROID_HOME` with that unpinned tool. That contradicts section 10 (a pinned Android CLI, checked by SHA-256) and D-5 (license acceptance is an explicit flag). With a managed device the job is: checkout, mise, Gradle setup, the KVM rule, `mise run sdk -- --accept-licenses`, `mise run check`. The gate in CI stays the same command as the local gate.
> - SDK repository index, stable channel: emulator 37.3.10; API 37 system images `system-images;android-37.0;default;x86_64` (revision 6, about 900 MB), `google_atd` (revision 7), and `google_apis` (revision 8, about 2.1 GB). An `aosp_atd` image exists too, in its own index (`sys-img/aosp_atd/sys-img2-3.xml`): `system-images;android-37.0;aosp_atd;x86_64`, revision 1, stable channel (corrected during the Phase 2 implementation; the premise check had read only the `default` index). The gate uses the `default` image: it carries no Google services, which this app never uses, and it keeps SystemUI and Launcher3QuickStep, which the managed devices page lists among what ATD images remove and which E2E-05 and E2E-06 need for the notification shade. The index publishes SHA-1 checksums for these archives, not SHA-256.
> - Gradle managed devices: documented for API 27 and later; a device is declared under `android.testOptions.managedDevices.localDevices` and run with `<device><Variant>AndroidTest`. The documentation still suggests `-Pandroid.testoptions.manageddevices.emulator.gpu=swiftshader_indirect` for machines without hardware rendering, while R-15 records that mode as deprecated in current emulators. Phase 2 settles it by observation: use the flag only if the run fails without it, and record which.
> - KVM: the GitHub changelog entry of 2024-04-02 says hardware acceleration for Android testing is available on GitHub-hosted Linux runners, after the udev rule that gives the runner user access to `/dev/kvm`. That this holds for this repository's runners is shown by the Phase 2 pull request's `check` run (section 17, X-7).
> - The development machine: the Windows Hypervisor Platform is installed and usable (emulator acceleration check, 2026-12-10).

> **STATE AS OF 2026-12-10** (Phase 2 implementation, from the runs of pull request 3). What the job does and what its runs showed:
>
> - Steps as built: checkout; `jdx/mise-action` with `version: 2026.12.6` (the newest stable mise; the action checks the download against mise's signed checksum list; none of the repository's published security advisories lists 2026.12.6 in an affected range); Gradle setup; the pnpm `dlx` cache; the SDK cache (`.android-sdk` and `.android-user/bin`, key `android-sdk-<os>-<hash of scripts/android-sdk.sh>`, about 1.5 GB compressed); the managed device cache (`.android-user/avd/gradle-managed`, key `managed-device-<os>-<hash of scripts/android-sdk.sh, app/build.gradle.kts, gradle/libs.versions.toml>`, no restore key, about 1.0 GB compressed); `mise run sdk -- --accept-licenses`; the udev rule from the changelog entry; `mise run check`; the uploads, which now include `app/build/reports/androidTests/` and `app/build/outputs/androidTest-results/`. The managed device cache is safe to share because only `api37Setup` writes to it (test runs start the emulator with `-read-only`), `actions/cache` saves only when the job succeeds, and a pull request's cache entries are not visible to `main`.
> - Without the udev rule the runner user cannot open `/dev/kvm`. The first run of the pull request ran the `e2e` step once before the rule, as a temporary step: `emulator -accel-check` printed "ProbeKVM: This user doesn't have permissions to use KVM (/dev/kvm)." with status 11, and the step failed with its "no hardware virtualization" message. That step was removed afterwards.
> - With the rule: "KVM (version 12) is installed and usable." With both caches empty the SDK install took 33 seconds, `api37Setup` 71 seconds, the test 3.3 seconds, the whole `e2e` step 1 minute 23 seconds, and the job 7 minutes 8 seconds. No `-gpu` option is needed: the plugin's default `auto-no-window` ran on the runner (no GPU). The System UI dialog (section 10) was not in the runner's snapshot. `timeout-minutes` is 30: about four times the slowest observed run, with the caches empty.

### 12.2 Merge enforcement

- Rulesets as code: `.github/rulesets/main.json` and `.github/rulesets/tags.json`, applied by `scripts/rulesets.sh` through `gh api` (create or update by name, idempotent). Applying needs repository admin rights; the owner approved an agent running the script (K-21).
- `main` ruleset: pull request required (zero approvals, since there is one maintainer), required status check `check` with the branch up to date, merge commits as the only merge method, no force pushes, no deletion, no bypass actors.
- Tag ruleset for `v*`: no update, no deletion, no force push. Creation stays allowed.
- Repository settings to match: merge commits only, delete branch on merge.
- Consequence for the phase loop: after the ruleset is applied, nothing is pushed to `main` directly. A phase branch is pushed, a pull request is opened, CI must pass, and the pull request's merge commit is the phase's `--no-ff` merge. The lead merges it with `gh pr merge --merge` (K-21). Changelog entries, the `docs/progress.md` update, and the `GOAL.md` retarget are committed on the phase branch before the merge, because nothing can be pushed to `main` afterwards.

> **STATE AS OF 2026-12-10** (Phase 3 premise check, read with `gh` on the repository). Before Phase 3: no ruleset exists (the rulesets API answers with an empty list, so it is available to this repository; X-10); merge commits, squash, and rebase are all allowed and branches are not deleted on merge; the `release` environment has no protection rule and no deployment policy; it holds the four `YAWTA_*` secret names and the repository has the variable `YAWTA_CERT_SHA256` (names read, never a value); there is no tag and no release. Order for this phase: the environment's tag policy is applied before any workflow that reads a secret reaches `main`, and the rulesets are applied before the phase's pull request is merged, so that pull request is the first one the ruleset governs.

> **STATE AS OF 2026-12-10** (Phase 3 implementation; the files and scripts as built, applied by the lead at ship time).
>
> - `main.json`: rules `deletion`, `non_fast_forward`, `pull_request` (zero approvals; stale-review dismissal, code-owner review, last-push approval, and thread resolution off; `allowed_merge_methods: ["merge"]`), and `required_status_checks` with `strict_required_status_checks_policy: true` and the check `check` bound to `integration_id` 15368, the GitHub Actions app that posts it (read from the check run on this phase's pull request), so a status from any other source cannot satisfy it. `bypass_actors` is empty. In the release workflow the same job reports as `gate / check`, which the ruleset does not look at.
> - `tags.json`: `update`, `deletion`, and `non_fast_forward` on `refs/tags/v*`. Creation stays allowed, as above. Residual risk: anyone with write access can push a `v*` tag on any commit, including one whose workflow file differs from `main`; such a workflow need not run the guard, and the `release` environment's tag policy admits it, so it could read the signing secrets. Today only the owner has write access. Closing it means a `creation` rule with an admin bypass, which this section does not ask for; it is left as a proposal.
> - `scripts/rulesets.sh` (`mise run rulesets`) finds each ruleset by name (`gh api --paginate repos/<repo>/rulesets?includes_parents=false`), PUTs the file when one exists and POSTs it when none does, fails when two share the name, and then sets `allow_merge_commit` on, `allow_squash_merge` and `allow_rebase_merge` off, and `delete_branch_on_merge` on. `--dry-run` reads the state, compares the fields each file sets with what the API returns (keys the API adds as defaults are ignored), and changes nothing.
> - `scripts/release-environment.sh` (`mise run release:environment`) turns on custom deployment policies with a PUT on the environment that sends back the wait timer and required reviewers it already has, adds the tag policy `v*` (type `tag`), and deletes every other policy. A policy name is a pattern, so `v*` admits any tag that starts with `v`; the workflow trigger and the guard narrow it to `vX.Y.Z`.
> - The environment reports `can_admins_bypass: true`. The REST description of the environment PUT has no such field (it allows only `wait_timer`, `prevent_self_review`, `reviewers`, and `deployment_branch_policy`), so the script cannot change it; whether to turn it off in the environment's settings page is the owner's decision. What an administrator can bypass with it is INFERRED from the setting's name, not tested.

> **STATE AS OF 2026-12-11** (Phase 3 review gate; the files as built, applied by the lead at ship time). "Creation stays allowed" no longer holds: creating a `v*` tag is limited to the repository admin role.
>
> - `.github/rulesets/tag-creation.json` is a ruleset of its own: the rule `creation` on `refs/tags/v*`, with one bypass actor, `RepositoryRole` id 5 (admin), `bypass_mode: always`. It is not part of `tags.json` because bypass actors belong to a whole ruleset: an admin bypass there would also let an admin move and delete release tags (R-12). `scripts/rulesets.sh` applies every file in `.github/rulesets/`, so it needs no change. This closes the residual risk named in the callout above for every account below admin: write access alone could push a `v*` tag on a commit whose workflow skips the guard, and the environment's tag policy would admit it. K-11 and K-21 are unchanged: the lead pushes release tags with the owner's admin login, and the bypass covers a plain `git push`. What remains is by design of K-21: whoever may push a release tag unattended can reach the signing secrets.
> - That role id 5 is the admin role was INFERRED until the ruleset was applied, and is CONFIRMED since 2026-12-14 (the three rulesets and the environment's `v*` tag policy were applied that day from commit `d6d7ac5`; the `tag-creation` ruleset then read `current_user_can_bypass: always` for the owner's admin login, `main` and `tags` read `never`, and a second dry run reported all three "the same as the file"): GitHub's rulesets REST page documents the `RepositoryRole` actor type, `bypass_mode: always`, and the `creation` rule, but no role ids; the id comes from the Terraform GitHub provider's documentation. After `mise run rulesets`, `gh api repos/InfiniteRoomLabs/yawta/rulesets/<id of tag-creation> --jq .current_user_can_bypass` must print `always` before the first tag push. If it prints anything else, the tag push is refused with nothing changed; the actor is then replaced with `{"actor_id": 1, "actor_type": "OrganizationAdmin", "bypass_mode": "always"}` and the rulesets are applied again (`docs/release.md`).
> - `scripts/rulesets.sh` now prints the commit whose files it applies and refuses a working tree that differs from it (a dry run still runs, and says so), and its dry run compares a ruleset's rules regardless of their order. `scripts/release-environment.sh` stops when a read from GitHub fails, instead of taking the failure for "no policy".
> - The day a second account gets write access, the `creation` rule is necessary, not sufficient: with zero required approvals on `main`, that account could merge its own pull request that edits `release.yml` and wait for the next release. That day also needs one required approval.

### 12.3 Release workflow (`.github/workflows/release.yml`, new)

Trigger: push of a tag matching `v[0-9]+.[0-9]+.[0-9]+`.

1. `guard`: full-history checkout. Fails unless the tagged commit is an ancestor of `origin/main`, the tag is strict SemVer, the version is greater than every existing release, minor and patch are below 1000, and `CHANGELOG.md` has a section for exactly this version.
2. `gate`: calls `ci.yml` through `workflow_call` on the tagged commit.
3. `build` (needs both, runs in the `release` environment): writes the keystore from the secret to the runner temp directory, builds the release APK with the version properties, verifies the signature with `apksigner`, compares the signing certificate SHA-256 with the repository variable `YAWTA_CERT_SHA256`, names the file `yawta-<version>.apk`, writes `yawta-<version>.apk.sha256`, and removes the keystore in an always-run step.
4. `publish` (`contents: write`): fails if a release for the tag already exists; otherwise creates the GitHub Release with `--verify-tag`, the APK, the checksum, and notes taken from the changelog section by `scripts/changelog-section.sh`. Optional: a build provenance attestation.

A failed release is fixed by a new patch version, never by moving a tag.

> **STATE AS OF 2026-12-10** (Phase 3 implementation). The workflow as built:
>
> - Trigger as above. `permissions: {}` at the top, and each job names its own: `contents: read` for `guard`, `gate`, and `build`, `contents: write` for `publish` only. The top-level `cache-mode: none` (a workflow key GitHub documents for its hosted service: scoped cache tokens with the modes `read`, `write`, `write-only`, and `none`) keeps every job from restoring or saving a cache; the `gate` job sets `cache-mode: read`, which caps the called `ci.yml` at restoring the caches `main` saved, never writing one. Every action is pinned to a full commit SHA with its version in a comment; the actions are the ones `ci.yml` pins, plus `actions/download-artifact` v8.0.2, which fails on a digest mismatch by default.
> - `guard` runs `mise run release:guard` (`scripts/release-guard.sh`): the tag is `v<major>.<minor>.<patch>` without leading zeros, minor and patch below 1000, and a version code from 1 to 2100000000; the tagged commit is an ancestor of `origin/main`; the version is greater than every existing release (`gh release list`; an existing release whose tag is not of that form fails the guard, since it cannot be ordered); `CHANGELOG.md` at the tagged commit has exactly one dated, non-empty `[x.y.z]` section. The guard also takes the release notes from that section (`mise run changelog:section`, `scripts/changelog-section.sh`) and hands them to `publish` as an artifact, so `publish` needs no checkout.
> - `build` checks out exactly the commit the guard checked, installs the SDK with `--no-emulator`, runs `mise run release:build` (`scripts/release-build.sh`) with the four secrets and `vars.YAWTA_CERT_SHA256` in that step's environment only, and uploads the APK and its checksum file. It restores nothing: no cache action, `jdx/mise-action` with `cache: false`, no Gradle setup action, and Gradle with `--no-configuration-cache --no-build-cache --no-daemon` and the Kotlin compiler in process, so no daemon keeps the passwords in its environment. The script refuses when any input is empty or blank (an unset secret reads as empty) and names it; writes the keystore to `$RUNNER_TEMP/yawta-keystore` under umask 077; passes `-Pyawta.signed=true` and the version properties; reads the version back out of the APK with `aapt2`; verifies the signature with apksigner from the pinned Build Tools with warnings as errors; requires one signer and one certificate; compares that certificate's SHA-256 with the variable after both are lower-cased and stripped of colons and white space; and removes the keystore when it exits, whatever the outcome. An always-run step removes the directory again. The key alias comes from `YAWTA_KEY_ALIAS`. The APK carries an APK Signature Scheme v2 signature only (apksigner reports v1, v3, and v4 as not used): with minSdk 26 the Android Gradle plugin adds no v1 (JAR) signature.
> - `publish` downloads both artifacts, checks the APK with `sha256sum --check --strict`, fails when `gh release list` already holds the tag, and runs `gh release create "$TAG" --verify-tag --title "$TAG" --notes-file <notes> <apk> <apk>.sha256`. No build provenance attestation: it was optional above and is left out.
> - The tag name, the notes, and the changelog reach shell lines only through `env:`. No secret value reaches a log: the scripts print names, never values, and GitHub masks the secrets in any output. One message does carry a secret: when the keystore password is wrong, the Android Gradle plugin's error names the key alias, which GitHub masks because it is a secret.
> - Rehearsed on this phase's pull request by a temporary workflow (removed before the merge; runs 48713580956 and 48715071940), with no `release` environment, no secret, and nothing published. The guard passed on a release commit tagged `v0.0.1` on a local branch standing in for `main` and failed on a tag whose commit is not on `origin/main`; the gate ran `ci.yml` through `workflow_call` under `cache-mode: read`; with a throwaway keystore generated on the runner, the SDK installed from the pins with `--no-emulator` in 9 to 13 seconds, an empty `YAWTA_KEY_PASSWORD` was refused before anything was written, the signed build took 127 to 160 seconds with an empty Gradle cache, the APK had one v2 signer whose certificate matched the keystore's `keytool -list -v` digest, the `.sha256` file checked, and the keystore directory was gone afterwards; the publish checks passed and printed the `gh release create` command. SIGINT to the whole process group while the keystore was on disk (as Ctrl-C does) ended the build with status 130 and no APK. `mise run` exits on the signal at once, before the script's trap has run; the script removed the keystore 1 second later, once Gradle had stopped. On a cancelled job the always-run step removes the directory in any case.

> **STATE AS OF 2026-12-11** (Phase 3 review gate). Changes to the guard and the build in the callout above:
>
> - The guard has a fifth condition: `CHANGELOG.md` at the tagged commit has no entry under `[Unreleased]` (at most one such heading, with nothing under it). The rename of `[Unreleased]` (section 12.4) is committed on the phase branch before the merge, in Phase 3 even before the review gate, so a line that a later commit (a fix round, the ship commit) writes under `[Unreleased]` would be left out of the release notes for good (R-12); the guard now refuses such a tag. It orders versions by their version code, which orders exactly as the version does (K-12); the separate version comparison function is gone.
> - `scripts/release-build.sh` takes the export attribute off the four secrets right after its input check and exports the three Gradle reads, with the keystore path, to the Gradle process only, so `aapt2`, apksigner, and the file tools after it run without them. It removes the keystore directory as soon as Gradle returns; the EXIT trap still removes it on every earlier exit, is set before the directory exists, and is quiet once the directory is gone. Gradle runs with `--dependency-verification strict` (section 10).
> - Where a signed build leaves the key alias (QA, with a throwaway key): Gradle records it as a task input in the execution history under `.gradle/`, also with the daemon, the configuration cache, and the build cache off, and after a failed build the single-use daemon's log in the Gradle user home keeps the Android Gradle plugin's wrong-password message, alias included. No password was found in either, nor in the configuration cache after a plain Gradle call with the inputs set. On a hosted runner both go away with the runner; `docs/release.md` says what this means for a local signed build.

### 12.4 Changelog and version flow

Keep a Changelog stays the source of release notes. The release pull request renames `[Unreleased]` to `[x.y.z] - <date>` and opens a new empty `[Unreleased]`. Tagging follows the agent-ops release-prep flow; this document only defines what CI does once a tag reaches GitHub.

### 12.5 Signing key (owner only)

1. The owner generates one keystore with `keytool` (RSA 4096, validity 10000 days), and stores the file and its passwords in the password manager.
2. The owner creates the `release` environment and sets its secrets from files or standard input, never as command arguments: `YAWTA_KEYSTORE_B64`, `YAWTA_KEYSTORE_PASSWORD`, `YAWTA_KEY_ALIAS`, `YAWTA_KEY_PASSWORD`.
3. The owner sets the repository variable `YAWTA_CERT_SHA256` to the certificate digest printed by `keytool -list -v`.
4. For local signed builds, a gitignored `fnox.toml` maps the same names; run `fnox exec -- mise run release:build`.

An agent prepares `docs/release.md` with these commands and never runs them. Losing the key means users must uninstall and reinstall, which deletes app data.

> **STATE AS OF 2026-12-10** (owner, ahead of Phase 3). Steps 1 to 3 are done; Phase 3 does not park for them. What exists, and where it departs from the list above:
>
> - The key is the organization's one Android release key, shared by every Infinite Room Labs Android app, not a key of this project alone (owner's decision). A leak therefore affects every app signed with it, and those apps could hold each other's signature-level permissions.
> - It is a PKCS12 keystore with an RSA 4096 key valid for 10000 days. PKCS12 has one password, so `YAWTA_KEYSTORE_PASSWORD` and `YAWTA_KEY_PASSWORD` hold the same value. The key alias is not `yawta`; workflows must read it from `YAWTA_KEY_ALIAS`.
> - The keystore and its password are in the owner's password manager. The owner ran one script, kept outside every repository, that created the key, stored it, read it back, and uploaded it; an agent wrote the script and never ran it or saw a value.
> - The `release` environment of this repository holds `YAWTA_KEYSTORE_B64` (the keystore as base64 on one line), `YAWTA_KEYSTORE_PASSWORD`, `YAWTA_KEY_ALIAS`, and `YAWTA_KEY_PASSWORD`. The repository variable `YAWTA_CERT_SHA256` holds the certificate's SHA-256 exactly as `keytool -list -v` prints it: upper-case hex pairs separated by colons. A check that compares it with another tool's output must normalise both sides.
> - The `release` environment has no protection rule and no branch or tag policy yet. Phase 3 restricts it to `v*` tags before the release workflow reads a secret.
> - Step 4 (local signed builds) is still open: `fnox` is installed on the development machine, but no `fnox.toml` exists and no keystore file is kept on disk.

## 13. Phase roadmap and process

Approved by the owner on 2026-12-09. This table is the ceiling: the loop runs these phases and stops. The draft's two largest phases were split (skeleton and end-to-end; tracking and tracked values) so each fits one autonomous run. Every phase from 3 on ends with a tagged release that the owner can install, so progress is visible on the phone early.

### 13.1 Approved roadmap

| Phase | Branch | Implementer -> reviewers | Effort | Attended | Delivers | Exit | Release | Architecture adds |
|---|---|---|---|---|---|---|---|---|
| 0 | `phase-0/template-cut` | lead, inline | low | yes (planning session) | README steps 1, 4, 5, 7 with Appendix A values; decisions of section 14; this spec locked; `GOAL.md`, work orders, `docs/progress.md` | Gate green; `GOAL.md` exists | none | `yawta` renamed from `project` |
| 1 | `phase-1/skeleton-and-gate` | opus -> fable | high | no | JDK pin, `.gitattributes` (R-13), SDK script without the emulator, Gradle wrapper and catalog, an app that shows its name, `AppContainer`, one real JVM unit test and one Robolectric test, gate steps `fmt`, `lint`, `banned`, `test`, `cover`, `build`, `arch` wired, the dirty-tree banner flipped to a hard failure, CI job running the gate, `<toolchain>` filled | `mise run check` green locally and in CI | none | `yawta.ui` |
| 2 | `phase-2/e2e-and-ci` | opus -> fable | med | no | One instrumented test, the `e2e` gate step (connected device, else a Gradle managed device), emulator and system image in the SDK script, CI emulator with KVM and an AVD cache, report and APK upload, `<gate-steps>` filled | Gate green locally and in CI including `e2e`; with no device and no virtualization the step fails, it does not skip | none | none |
| 3 | `phase-3/release-and-enforcement` | opus -> fable | med | yes: the owner creates the signing key and sets the secrets (section 12.5) | Signing config, `release.yml`, changelog script, rulesets and apply script, `docs/release.md`, MT-001 written. First phase shipped through a pull request | v0.1.0 published by the pipeline; a pull request with a failing test is shown to be unmergeable | v0.1.0 | `releases` |
| 4 | `phase-4/plan-view` | opus -> fable | high | no | Plan model, parser, validator, week calendar, bundled sample, read-only Plan and Notes screens, theme and fonts | F-02 to F-06 (no interaction), F-12, F-19 | v0.2.0 | `yawta.domain`, `yawta.planStore` |
| 5 | `phase-5/plan-import` | sonnet -> opus | med | no (the owner importing a private plan is welcome but does not gate the phase) | Settings plan section, picker and share import, error and confirm flows, sample banner, MT-005 written | F-13 plan part, F-14 | v0.3.0 | `android` |
| 6 | `phase-6/tracking` | opus -> fable | high | no | Reducers, progress and settings stores, sets and check interaction, progress, next up, week completion, sets option, rollover | F-03, F-07, F-08, F-11, F-16, F-17 | v0.4.0 | `yawta.stateStore` |
| 7 | `phase-7/tracked-values-log` | sonnet -> opus | med | no | Tracked fields with carry-forward on top of the Phase 6 stores, the Log screen | F-20, F-21 | v0.5.0 | none |
| 8 | `phase-8/timers` | opus -> fable | high | no | Timer state and bar, timer store, end alarm, running and finished notifications, permission flow, sound setting, MT-003 written | F-09, F-10 | v0.6.0 | `yawta.alerts` and its two relationships with `android` |
| 9 | `phase-9/reminders` | opus -> fable | med | no | Next reminder computation, scheduling, system event receiver, reminder settings and prompt, MT-002 and MT-004 written | F-15, F-13 reminder part | v0.7.0 | none (new behaviour inside `yawta.alerts`) |
| 10 | `phase-10/hardening` | sonnet -> opus | med | yes: the manual tests need the owner's phone | Accessibility pass, backup rules, About screen, user docs (install, update, write a plan file), all manual tests run | Section 1 success criteria all hold | v1.0.0 | none |
| 11 | `phase-11/history-scrub` | opus -> fable | low | yes | `public-readiness` audit over the tree, the full history, and the commit messages. Because release tags cannot move (R-12), this phase rewrites nothing unless the audit finds a leak; then the owner decides how to proceed | Audit report clean, or the owner's decision recorded | none | none |

> **STATE AS OF 2026-12-14** (owner's approval of the rows proposed through Phase 3). Two rows are added between 9 and 10, and row 10 gains three items; `GOAL.md` has the full text.
>
> | Phase | Branch | Implementer -> reviewers | Effort | Attended | Delivers | Release |
> |---|---|---|---|---|---|---|
> | 9.1 | `phase-9.1/release-script-tests` | sonnet -> opus | low | no | Automated tests and a shell linter for the release scripts as part of the gate; the `release:version` task removed; one Build Tools version variable in the SDK script | patch |
> | 9.2 | `phase-9.2/emulator-manual-tests` | sonnet -> opus | low | no | MT-004 and MT-005 automated and MT-001 rehearsed on the emulator, so Phase 10 needs the phone only for MT-002 and MT-003 | patch |
>
> Row 10 also carries, at its park: the repository security settings that only the settings pages offer, publishing the certificate SHA-256 outside the repository, and the upstream report of the template's placeholder-grep inconsistency.
>
> **STATE AS OF 2026-12-11.** Row 3's "Attended" column is out of date. The attended part of Phase 3 was the owner creating the signing key and setting its secrets, and that was done before the phase started (section 12.5 callout of 2026-12-10), so Phase 3 does not park for it. Phases 10 and 11 remain the attended ones.

### 13.2 Process

- The loop. One `GOAL.md` block is one phase, one branch, one gate, one `--no-ff` merge: verify the premise, implement, three read-only review lanes in parallel (code review, simplification, security), then the QA lane (the only one that runs `mise run check`), triage, one fix commit, re-gate, merge, ship, retarget `GOAL.md`. Work orders are in `docs/phases/_templates/`; reports go to `docs/phases/<n>/reports/`.
- Models. `model:` is passed on every dispatch. Reviewers run one tier above the implementer. Opus implements the phases that set patterns or carry state machines and time logic (1, 2, 3, 4, 6, 8, 9); sonnet implements the phases that follow a pattern an earlier phase set (5, 7, 10).
- Shipping. Phases 1 and 2 merge locally and push `main` (K-17). From Phase 3 on a phase ships as a pull request merged by the lead once CI is green, followed by the release tag pushed by the lead (K-21).
- Attended steps park. Phase 3 parks once for the signing key; Phase 10 parks for the manual tests on the phone; Phase 11 is attended throughout. The lead writes the exact action under `## Blocked on user` in `GOAL.md`, commits, says so once, and stops.
- Roadmap cap. Work the review lanes discover goes under "Proposed (needs user approval)" in `GOAL.md` and runs only after the owner promotes it. When the approved roadmap is exhausted the loop parks.
- History. The personal account name that the repository first lived under was in two early commits and one merge message. With the owner's approval the history was rewritten once on 2026-12-09, during Phase 0, before any tag or ruleset existed; Phase 11 only audits. The rewrite covers the branches of this repository. It cannot remove the host's own records of the first pull request or the link between a commit and its author's account; both are accepted.

> **STATE AS OF 2026-12-11.** "Phase 3 parks once for the signing key" no longer applies: the key and its secrets existed before Phase 3 started (section 12.5 callout of 2026-12-10), so Phase 3 does not park. Phase 10 parks for the manual tests, and Phase 11 is attended throughout, as above.

## 14. Decisions settled on 2026-12-09

None are open. Each row is locked in section 3 under the ID in the last column.

| ID | Question | Settled as | Locked as |
|---|---|---|---|
| D-1 | Launcher label | `yawta` | K-14 |
| D-2 | Application id (permanent after the first installed release) | `com.infiniteroomlabs.yawta` | K-15 |
| D-3 | May commits go straight to `main` before the ruleset exists | Yes, through Phase 2; the ruleset is applied in Phase 3 | K-17 |
| D-4 | Can the development machine run an emulator or reach a phone over adb | Yes: hardware acceleration and an emulator image are present, and an agent may use the emulator. `e2e` stays inside `mise run check` | K-18 |
| D-5 | Who accepts the Android SDK licenses | The owner accepted; an agent may pass the accept flag | K-19 |
| D-6 | Android backup of app data | On | K-20 |
| D-7 | Who merges pull requests and pushes release tags | An agent, once the gate and CI are green | K-21 |
| D-8 | Reminder default | Off until the user says yes to the one-time prompt after the first import | K-22 |
| D-9 | Dependency update bot | None in v1; revisit with a seven-day minimum release age | K-22 |
| D-10 | Where the repository lives | `InfiniteRoomLabs/yawta` | K-16 |
| D-11 | Build or adopt an existing app | Build (section 1) | section 1 |
| D-12 | Split the two largest draft phases | Yes (section 13.1) | section 13 |

## 15. Risks and gotchas

- R-1 Exact alarm rules differ by API level and change between Android releases. Re-read the behaviour changes for the target API at Phase 6 and adjust section 7 before coding.
- R-2 Vendor battery managers can delay alarms. Only MT-002 and MT-003 on the real device prove delivery.
- R-3 Emulator tests in CI are slow and can flake. Keep the end-to-end list short, cache the AVD, never add retries; a flaky test is a bug in the test or the app.
- R-4 Signing key loss or leak (section 12.5). Decide the storage before Phase 2.
- R-5 A ruleset with no bypass also blocks the fix for a broken pipeline. Fixes go through pull requests; the last resort is the owner disabling the ruleset by hand, then re-applying it with the script.
- R-6 The required check is the job name `check`. Renaming or splitting the job needs the ruleset file changed and re-applied after the new name exists on `main`.
- R-7 The template's placeholder grep cannot come back empty (Appendix A).
- R-8 Screenshots and recordings in pull requests and docs use the sample plan only (C-1).
- R-9 The reference page keeps one static copy of each block, prunes progress to the current week, and predates tracked values (F-20, F-21); the app renders per-day lists, keeps history, and implements both.
- R-10 Minor and patch numbers are capped at 999 by the version code formula.
- R-11 Phases 1 to 3 build pipeline before product. That is deliberate: every later phase ships through the same path.
- R-12 Release tags and a history rewrite exclude each other: the tag ruleset forbids moving a tag, and the release guard needs the tagged commit on `main`. Any history rewrite therefore happens before v0.1.0, and after that a leak is prevented, not scrubbed: `mise run redact` before every commit, the security lane on every phase.
- R-13 The development machine is Windows with `core.autocrlf=true` and the repository has no `.gitattributes`. `gradlew` and every script under `scripts/` must stay LF or they break on Linux CI and in Git Bash. Phase 1 adds `.gitattributes` (`* text=auto eol=lf`, `*.bat text eol=crlf`, binary rules for fonts and images) before adding the wrapper.
- R-14 On Windows, `scripts/*.sh` cannot be started directly (the `usage` shebang is not on the Git Bash path and `mise exec -- <script>` fails). Every script gets a mise task and is run as `mise run <task>`.
- R-15 The Gradle managed device flag the Android docs suggest for CI (`swiftshader_indirect`) is deprecated in current emulators, and the Android Emulator hypervisor driver for Windows is retired at the end of 2026; use the Windows Hypervisor Platform locally. See section 17, X-7.
  > **STATE AS OF 2026-12-10** (Phase 2, observed): emulator 37.3.10 accepted `-gpu swiftshader_indirect` without printing a deprecation (on Windows, run by hand on the managed device's AVD), so "deprecated" is not confirmed for this release. The gate does not pass the flag: runs pass without it on the development machine (Windows Hypervisor Platform) and in CI (KVM), and the one failure it was tried against (the System UI dialog in the boot snapshot, section 10) failed the same way with it. Setting it through the plugin also prints an "experimental option" warning on every run.

## 16. Later

1. Trends over the log (charts per tracked field), a hint when every set reached the top of the rep range, and log export.
2. Home screen widget with today's session and next up.
3. Health Connect: write a session when a day is completed.
4. External signals in the reminder, such as how busy the venue is right now. This is the first feature that needs network access and revisits C-2.
5. In-app plan editor and more than one stored plan.

## 17. External facts and how far each was verified

Checked on 2026-12-09 against the primary sources named. CONFIRMED means the source says it. INFERRED means the source implies it or the evidence is secondary. TODO means nothing was found; the phase in the last column must settle it in its "verify the premise" stage before building on it.

| ID | Fact | Status | Source | Re-check in |
|---|---|---|---|---|
| X-1 | `USE_EXACT_ALARM` (API 33 and later) is granted at install and cannot be revoked; only Google Play policy restricts it | CONFIRMED | developer.android.com, "Schedule alarms" and the Android 14 exact-alarm change page | Phase 8 |
| X-2 | Declaring `SCHEDULE_EXACT_ALARM` with `maxSdkVersion="32"` next to `USE_EXACT_ALARM` | INFERRED: each permission is documented, the pairing is not shown | same | Phase 8 |
| X-3 | `SCHEDULE_EXACT_ALARM` is pre-granted on API 31 and 32; "denied by default" starts with Android 14 for apps targeting 33 or later | INFERRED from "no longer being pre-granted" | Android 14 behaviour changes | Phase 8 |
| X-4 | `canScheduleExactAlarms()` returns true for an app that holds only `USE_EXACT_ALARM` | TODO: the method's documentation names only `SCHEDULE_EXACT_ALARM` | `AlarmManager` reference | Phase 8, with a test |
| X-5 | A manifest receiver with `exported="false"` still receives system broadcasts; `BOOT_COMPLETED`, `TIME_SET`, and `TIMEZONE_CHANGED` are exempt from the implicit broadcast limits | CONFIRMED | receiver element reference; implicit broadcast exceptions page | Phase 9 |
| X-6 | `MY_PACKAGE_REPLACED` reaches a manifest receiver because it is sent only to the updated package | INFERRED | implicit broadcast exceptions page | Phase 9, with a test |
| X-7 | Gradle managed devices are documented for API 27 and later; GitHub-hosted Linux runners offer KVM after a udev rule step | CONFIRMED 2026-12-10 by observation: this repository's `ubuntu-latest` runner has `/dev/kvm`, the runner user cannot open it until the udev rule runs ("This user doesn't have permissions to use KVM"), and after the rule the emulator reports KVM usable and the Gradle managed device (API 37) boots and runs the instrumented tests (pull request 3, section 12.1). The documentation part stays CONFIRMED | Gradle managed devices page; GitHub changelog 2024-04-02; CI run 48684783663 | done in Phase 2 |
| X-8 | A countdown notification (`setUsesChronometer` with `setChronometerCountDown`) exists from API 24 | CONFIRMED. That an ongoing one needs no foreground service is INFERRED | `NotificationCompat.Builder` reference | Phase 8 |
| X-9 | Auto Backup and device transfer include files under `getFilesDir()`; `dataExtractionRules` controls cloud and device transfer separately from API 31 | CONFIRMED. DataStore keeping its files there is INFERRED | Auto Backup guide | Phase 10 |
| X-10 | Rulesets (required checks, required pull request, merge method, tag rules) and environment secrets work for a public repository | CONFIRMED for the rule content and for environment secrets on public repositories; availability on the organization's plan is CONFIRMED since 2026-12-14 (three rulesets and the environment tag policy applied to this repository and read back) | GitHub Docs, available rules for rulesets; deployments and environments | Phase 3 |
| X-11 | Bricolage Grotesque and Atkinson Hyperlegible (also the Next family) are under the SIL Open Font License 1.1, which allows bundling with the license file | CONFIRMED 2026-12-14 (Phase 4 premise) for all three: the `OFL.txt` of each repository was read directly and is the SIL Open Font License, Version 1.1. Phase 4 bundled Bricolage Grotesque (`ateliertriay/bricolage` at `84745e5b96261ae5f8c6c856e262fe78d1d6efdd`) and Atkinson Hyperlegible (`googlefonts/atkinson-hyperlegible` at `1cb311624b2ddf88e9e37873999d165a8cd28b46`) with those license texts; neither names a Reserved Font Name, and the files are unmodified | the fonts' repositories | done in Phase 4 |
| X-12 | Apps share a `.json` file under different MIME types (`application/json`, `application/octet-stream`, `text/plain`, `text/json`) | INFERRED from developer reports; no primary source | Android "receive shared content" guide lists `text/json` only | Phase 5, on the emulator |
| X-13 | Latest stable platform is Android 17, API level 37; a Robolectric release supporting SDK 37 exists (minimum SDK 24) | CONFIRMED 2026-12-09 from the sources directly: the SDK repository index lists platform 37 (packages `android-37.0` to `android-37.2`) as stable and 38 as beta; the Android Gradle plugin 9.5 release notes give API level 37 as its maximum, Gradle 9.6.0 and JDK 17 as minimums, and Build Tools 36.0.0 as default; the Robolectric 4.17 release notes say "supports SDK 37" and 4.18 sets the minimum SDK to 24 | Google SDK repository index; AGP release notes; Robolectric release notes | done in Phase 1 |

The prior-art comparison in section 1 was made the same day from repository pages and F-Droid listings and is INFERRED in the same sense: nothing was installed.

## Appendix A. Template cut values (Phase 0)

| Placeholder | Value |
|---|---|
| `<project>` | `yawta` |
| `<one-line-description>` | Native Android companion for a weekly workout plan: today's session, set tracking, timers, and session reminders. |
| `<repo>` | `yawta`. The repository was moved to the organization named in the template text on 2026-12-09 (K-16), so the clone URL needs no other change. |
| `<slug>` | `yawta` in `docs/architecture/likec4.config.json`. Rename the LikeC4 element id `project` to `yawta` in `model.c4` and `views.c4`; the generated file `project.mmd` is then replaced by a file named after the new view id, so delete the old one in the same commit. |
| `<toolchain>` | Fill in Phase 1, once true: Kotlin and Jetpack Compose on a mise-pinned JDK; Gradle through the committed wrapper, invoked only from mise tasks and `scripts/check.sh`; Android SDK through `mise run sdk`. |
| `<gate-steps>` | Fill in Phase 2, once true: `fmt`, `lint`, `banned`, `test`, `cover`, `build`, `e2e`, `arch`. |
| `<testdir>` in `TESTING.md` | `app/src/test` (not covered by the README's grep). |

- Model at the cut: actor `user` and system `yawta` with its description only. Remove the seeded `api` and `store` placeholders; components are added by the phase that builds them.
- Changelog: truncate the template history to an empty `[Unreleased]`, keeping any yawta entries.
- `docs/progress.md`: set the date, replace the ledger row with the roadmap rows, and point "Next action" at the first phase.
- Known template inconsistency: the README says the placeholder grep must print nothing, but its pattern also matches the notation `phase-<n>/<slug>` in `CLAUDE.md` and in the `docs/progress.md` ledger header, which the README says are not placeholders. Either narrow the grep or reword those two lines; report it upstream to the template.
- README steps 2 and 3 (pin the toolchain, fill in `check.sh`) cannot be completed at the cut because they need product code. They are Phase 1.

## Appendix B. Test seeds by tag

- happy: a tracked field shows its start value on the first day, the stored value on that day, and the last earlier value on a later day; completing a set writes the shown weight into the day; the log lists days newest first; tapping circle 1 from 0 gives 1 and requests the rest timer; the last circle makes the item done; day progress counts done items; next up skips done items; a day with all items done is complete in the week strip; the sample plan parses and validates; the next reminder is today when now is before start minus lead; an import replaces the plan and keeps old progress.
- sad: a week key is missing; a day type or block reference is unknown; item ids repeat; `setsOption` is missing while sets items exist; `schemaVersion` is 2; the file is empty or not JSON; the import is cancelled; notifications are denied so nothing is scheduled; exact alarms are not permitted so the inexact fallback is used.
- raging: a 5 MB file; nesting 100000 levels deep; 10000 items; strings with control characters, direction overrides, or lone surrogates (written as escapes in fixtures); negative or overflowing numbers; a progress store holding counts of -5 and 2147483647; a store file replaced with random bytes; 1000 timer starts in a row leave exactly one alarm and one notification; the clock is set back an hour while a timer runs; a share intent with a URI the app cannot read.
- edge: Monday 00:00:00 and Sunday 23:59:59 fall in the right week; a week that spans the year end; 29 February; the first day of daylight saving time when the reminder time does not exist; the last day when it occurs twice; lead 0; a session at 00:00 with a 30 minute lead puts the reminder on the previous calendar day but it still describes the session's day; one day type on all seven days; a day with a session and no items; a single sets choice of 1; rest of 0 seconds; a 1 second timer; font scale 2.0 at 320dp width; a time zone change while a timer runs.
- edge and sad for tracked values: `carry: false` never pre-fills and is never written without an edit; clearing an input removes the value and the earlier value shows again; a field with no `start` and no history is empty; a typed negative number, text, or 1e9 is rejected and the stored value is unchanged; a plan import that renames a field key keeps the old values in the store without showing them.
- corner: daylight saving change together with a lead that crosses midnight; a plan import while a timer runs and a reminder is pending; date rollover with the app open and a timer active; the process dies between writing the new plan file and rescheduling the reminder; the sets option drops from 3 to 2 while items hold a count of 2, which makes them done without rewriting anything.
