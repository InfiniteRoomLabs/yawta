# yawta

Native Android companion for a weekly workout plan: today's session, set tracking, timers, and session reminders.

MIT licensed. Built by [Infinite Room Labs](https://github.com/InfiniteRoomLabs). The bundled fonts, Bricolage Grotesque and Atkinson Hyperlegible, are under the SIL Open Font License 1.1; their license texts, upstream sources, and checksums are in [app/src/main/assets/licenses/fonts/](app/src/main/assets/licenses/fonts/).

The app shows a weekly plan: today, the week, each day's blocks and items, and the plan's notes. It starts on the synthetic sample plan bundled with it ([docs/reference/sample.plan.json](docs/reference/sample.plan.json)) and imports your own plan from a file.

The [user guide](docs/user-guide.md) covers installing and updating the app, writing a plan file, and what the app stores and backs up. Settings has an About group with the version, the repository's address, and the licences.

## Track a session

Tap a set's circle when you finish the set (tap the last filled circle again to take it back), and tap Mark done on an item without sets. The day shows how many items are done, the today card names the next item, and a day with every item done gets a check in the week strip. Pick how many sets an exercise has with the plan's sets option. You can mark any day of the current week; progress is kept on the device, per plan and per day, and is still there after the app or the phone restarts. At midnight, or when the time zone or the clock changes, the screen moves to the new day.

## Track weights and other numbers

An item whose plan defines tracked fields (weight on an exercise, speed and incline on a walk) shows each as a labelled number input with its unit, and minus and plus buttons when the plan gives a step. An input shows the value you entered for that day; if you entered none, the last value from an earlier day (unless the plan says the field does not carry over), then the plan's starting value, and otherwise it is empty. Marking a set done or an item done writes the shown values into the day, except for a field that does not carry over, which only what you type writes; clearing an input removes the day's value. Under the inputs, "Last time" says what you entered last and when. A value is a number from 0 to 100000 with at most two decimals; anything else you type is refused, says so under the input, and leaves the day's value as it was before you started typing. When the app cannot keep a value (a day or a saved file that is full), the input says "Could not be saved." The Log tab lists every day with progress or values for the active plan, newest first, one line for each item with its values and its sets done; it is read-only, so to change a day, select it on the Plan screen.

## Timers

An item whose plan gives it timers shows a Start button for each ("Start 20 seconds"), and tapping a set's circle starts a rest timer of the item's rest, else the plan's, else one minute (a rest of 0 starts none). One timer runs at a time; starting another replaces it. While it runs, a bar above the bottom navigation shows the time left, the timer's label, a Stop button, and a progress line, on every screen. When it ends the bar says "<label> finished", the phone vibrates once, and the bar goes away a few seconds later. The timer keeps running when you rotate the phone, switch screens, leave the app, or the system closes the app, but not across a restart of the phone.

When you leave the app during a timer, a silent notification counts down with a Stop button, and when the timer ends an alert replaces it: it vibrates, and it makes a sound only when Alert sound is on in Settings, Timers. Both need the notification permission. The app asks for it the first time you start a timer, asks at most once each time the app runs, and does not ask again after you said no; Settings, Notifications says whether they are allowed and has a button to ask again or to open the system's notification settings for the app. Without the permission the timer still works in the app, and nothing is shown outside it.

Known limit: after a force stop from the system's settings (App info, then Force stop), Android cancels the app's alarms, so a running timer does not alert until you open the app again; opening it sets the alarm again when the timer has not ended yet.

## Session reminders

When a plan gives its days a session time, the app can remind you before each session: one notification, "<day> at <time>" with the day's summary, at the session's start minus the time you choose before it (0, 15, 30, 45, or 60 minutes; the plan's own suggestion until you choose, else 30). Tapping it opens the app on today's plan. Reminders are off until you turn them on: the first time you import a plan with session times the app asks you once (not when they are on already), and Settings, Reminders has the switch and the time before the session, and Settings, Notifications says whether notifications are allowed. Reminders need the notification permission, like the timer's alerts; turning them on asks for it under the same rules, and without it no reminder is set or shown. When you turn them on in answer to that question and notifications are not allowed, the app says so. Switching off only the "Session reminders" notifications in the system's settings counts as not allowed. While reminders are on, importing a plan says that they will follow the new plan.

Only the next reminder is set at a time, and the app sets it again whenever something changes: the plan, the settings, the clock, the time zone, an update of the app, and a restart of the phone (Android clears every alarm when the phone shuts down; the app sets the reminder again once the phone is unlocked after the restart). A reminder follows the session's local time, also across a daylight saving change. A reminder is shown until 15 minutes after its session started, never later: one that could not come on time, for example because the phone was off, is shown when the app next runs (after the restart, or when you open the app) if that is still in time. The app remembers the last session it reminded you of, so a reminder you dismissed does not come back for the same session, unless the clock is set back past it by more than an hour or the phone's storage is full; a session whose label or start time the plan changes counts as a new one. A reminder left in the shade goes once its session is more than 15 minutes under way, the next time the app runs.

Known limits: after a force stop from the system's settings, Android cancels the app's alarms, and no reminder comes until you open the app again. On Android 12 with "Alarms and reminders" turned off for the app, Android may deliver a reminder up to about an hour late, so it may come late or, with a short time before the session, not at all; turning that setting off also cancels the reminder until you open the app again. Phone makers' battery savers can delay a reminder; the manual test MT-002 checks it on a real phone.

## Import your own plan

A plan is one JSON file of at most 256 KB. The file format is described in [docs/reference/](docs/reference/): `plan.schema.json` is the schema, `sample.plan.json` a complete example, and the design spec (section 5) lists the rules the schema cannot say. Real plans stay on your device: nothing is uploaded, and the app has no network permission.

- From the app: Settings, then Import plan, then choose the file in the system document picker.
- From another app: share the file to yawta (the file manager's Share action; the file must be shared with read permission, which is what file managers do, and a share that grants none is refused). The app reads the file's content and ignores its declared type, so a file that arrives as plain text or as a generic binary file is fine.

The app checks the file and, when it is valid, shows the plan's name, its number of training days, and its number of items, and replaces the current plan only when you confirm. A file with a mistake is not imported: the app shows how many problems it found, the first one, and where it is, and keeps the current plan. Settings, then Restore sample plan, goes back to the bundled sample (it asks first). Importing a plan or restoring the sample keeps the progress of every plan.

## Install / run

```sh
git clone https://github.com/InfiniteRoomLabs/yawta.git
cd yawta
mise install
mise run sdk -- --accept-licenses   # the pinned Android SDK; the flag accepts the Android SDK license terms
mise run check
```

## Releases

Signed APKs are published on the [Releases page](https://github.com/InfiniteRoomLabs/yawta/releases), each with a `.sha256` file: check it with `sha256sum --check --strict yawta-X.Y.Z.apk.sha256`. A release is built and published by `.github/workflows/release.yml` when a `vX.Y.Z` tag is pushed; [docs/release.md](docs/release.md) describes the signing key, how a release is cut, how to check a downloaded APK, and what happens when a release fails.

## Architecture

The architecture is modelled as code with [LikeC4](https://likec4.dev) in `docs/architecture/`. The landscape view is rendered in [docs/architecture/README.md](docs/architecture/README.md); `mise run arch:dev` opens the interactive version.

## Contributing

- Toolchain via [mise](https://mise.jdx.dev/): `mise install`. Kotlin and Jetpack Compose on a mise-pinned JDK; Gradle through the committed wrapper, invoked only from mise tasks and `scripts/check.sh` (`mise run gradle -- <tasks>` for anything outside the gate); Android SDK through `mise run sdk`.
- The gate: `mise run check`, eight steps in this order: `fmt`, `lint`, `banned`, `test`, `cover`, `build`, `e2e`, `arch` (`mise run check -- <step>` runs one); `lint` also runs shellcheck over `scripts/`, and `test` the tests of the release scripts. See `TESTING.md` for the testing rules. Which run belongs where: while working, quick checks (`mise run check -- fmt`, `-- lint`, `-- banned`, the script tests, one test class); the full gate on a second machine with one command (`mise run check:remote`, which sends exactly the committed `HEAD` and runs the gate there at low priority; the machine is set in the gitignored `mise.local.toml`) or in CI, which runs it on every pull request; and a full gate before every merge in any case. `mise run check -- --no-e2e` leaves the emulator tests out for a local look and is not a gate: its last line says so and its exit status is 3, never 0.
- `e2e` runs the instrumented tests on an API 37 emulator that Gradle creates, boots, and shuts down (a Gradle managed device). A device that `adb` (from the repository's SDK) lists is used instead only when it is an emulator without the app installed, or when the environment variable `E2E_DEVICE_SERIAL` names its serial: the run installs the debug build and removes the app, data included, when it ends, so a plugged-in phone or an installed app is never used unasked; every other listed device is skipped with the reason. The managed emulator needs hardware virtualization: KVM on Linux, the Windows Hypervisor Platform on Windows. With neither a usable device nor virtualization the step fails; it does not skip, and it also fails when no test ran or when any test in `app/src/androidTest` did not run and pass. The tests run under the Android Test Orchestrator, each in a new process of the app, which also installs its two APKs on the device. The first emulator run takes a few minutes longer while Gradle creates the device and its boot snapshot under `.android-user/` (gitignored).
- `main` takes changes only through pull requests whose `check` run passed, merged with a merge commit.
- Commits: [Conventional Commits](https://www.conventionalcommits.org/), imperative mood, scoped.
- If you use Claude Code, install the [agent-ops marketplace](https://github.com/InfiniteRoomLabs/agent-ops) -- it provides the changelog guard that keeps `CHANGELOG.md` honest and the `/new-goal-loop` skill this repo is built with.
- `scripts/redaction-check.sh` (a hygiene check on what a commit or a push would add) is optional for outside contributors; it no-ops when `REDACTION_TERMS_RESOLVER` is not set. `mise run hooks` copies the hooks into your clone's git directory so that git runs it at every commit and push (nothing installs them for you; run it again after `scripts/hooks` changes, and `mise run hooks -- --check` says when). The copies are the reviewed `HEAD`'s, so a branch cannot add a hook, but a commit or push still starts the checked-out tree's `scripts/redaction-check.sh` and `mise.toml`: never check out an outside branch in a working clone, read an outside pull request in its diff. Where a term list is configured it also refuses a commit whose author or committer address is not a GitHub no-reply address. It does not read the names in a commit's author and committer lines (only their addresses), an annotated tag's tagger line, a pull request's title and text, a release's notes, issue comments, or text inside compressed, image, or encoded content.
