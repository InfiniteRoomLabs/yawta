# yawta

Native Android companion for a weekly workout plan: today's session, set tracking, timers, and session reminders.

MIT licensed. Built by [Infinite Room Labs](https://github.com/InfiniteRoomLabs). The bundled fonts, Bricolage Grotesque and Atkinson Hyperlegible, are under the SIL Open Font License 1.1; their license texts, upstream sources, and checksums are in [app/src/main/assets/licenses/fonts/](app/src/main/assets/licenses/fonts/).

The app shows a weekly plan read-only: today, the week, each day's blocks and items, and the plan's notes, from the synthetic sample plan bundled with it ([docs/reference/sample.plan.json](docs/reference/sample.plan.json)). Importing your own plan, tracking, timers, and reminders arrive in later versions ([GOAL.md](GOAL.md) has the roadmap).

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
- The gate: `mise run check`, eight steps in this order: `fmt`, `lint`, `banned`, `test`, `cover`, `build`, `e2e`, `arch` (`mise run check -- <step>` runs one). See `TESTING.md` for the testing rules.
- `e2e` runs the instrumented tests on an API 37 emulator that Gradle creates, boots, and shuts down (a Gradle managed device). A device that `adb` (from the repository's SDK) lists is used instead only when it is an emulator without the app installed, or when the environment variable `E2E_DEVICE_SERIAL` names its serial: the run installs the debug build and removes the app, data included, when it ends, so a plugged-in phone or an installed app is never used unasked; every other listed device is skipped with the reason. The managed emulator needs hardware virtualization: KVM on Linux, the Windows Hypervisor Platform on Windows. With neither a usable device nor virtualization the step fails; it does not skip, and it also fails when no test ran. The first emulator run takes a few minutes longer while Gradle creates the device and its boot snapshot under `.android-user/` (gitignored).
- `main` takes changes only through pull requests whose `check` run passed, merged with a merge commit.
- Commits: [Conventional Commits](https://www.conventionalcommits.org/), imperative mood, scoped.
- If you use Claude Code, install the [agent-ops marketplace](https://github.com/InfiniteRoomLabs/agent-ops) -- it provides the changelog guard that keeps `CHANGELOG.md` honest and the `/new-goal-loop` skill this repo is built with.
- `scripts/redaction-check.sh` (a pre-commit hygiene check) is optional for outside contributors; it no-ops when `REDACTION_TERMS_RESOLVER` is not set.
