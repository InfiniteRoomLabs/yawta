# AGENTS.md -- yawta (for Codex)

Read `~/.codex/AGENTS.md` (global) and `./CLAUDE.md` (this repo) first. `CLAUDE.md` is the authoritative brief and applies to you too.

## What this repo is

Native Android companion for a weekly workout plan: today's session, set tracking, timers, and session reminders.

## Read-first

- `docs/progress.md` -- living status. Read before doing anything.
- `GOAL.md` -- the current autonomous phase goal + roadmap (exists once `/new-goal-loop` has run).
- `docs/architecture/*.c4` -- the LikeC4 architecture model.
- `TESTING.md` -- the green rule. Non-negotiable.

## Harness differences that affect you

- The GOAL treadmill is driven by Claude Code's `/goal` Stop hook and the agent-ops `agency` plugin's hooks (changelog guard, version guard). Those are Claude-Code-only. You do not get them, so enforce the same rules by hand: conventional scoped commits, `CHANGELOG.md` updated on every `main` commit, never `--no-verify`.
- The `likec4` MCP server in `.mcp.json` is Claude-Code-only. Read `docs/architecture/*.c4` directly and use the CLI for everything else: `mise run arch:validate`, `mise run arch:gen`, `mise run arch:dev`. The rule is the same as for Claude: a structural change to the code updates the model in the same commit, and `mise run check` fails if the committed diagrams in `docs/architecture/generated/` are stale.
- Secrets come from `fnox exec -- <cmd>`; never read, echo, or log a value.
- Releases: the signing key and the `release` environment's secrets are the owner's. Never run a signed build with the real key, read a keystore, or print a variable whose name starts with `YAWTA_`; `docs/release.md` is the runbook, and a `v*` tag is never moved or deleted.
- `main` takes changes only through pull requests (rulesets in `.github/rulesets/`); a new script under `scripts/` needs the executable bit (`git update-index --chmod=+x`) or Linux CI stops with exit code 126.
- Git hooks (`scripts/hooks`, copied into the clone's git directory by `mise run hooks`, once per clone and again after `scripts/hooks` changes) run the redaction check at every commit, merge commit, and push. They work in any harness; never pass `--no-verify`. No hook sees a pull request's title and text, a release's notes, or an issue comment: read those yourself. A commit or push still starts the checked-out tree's `scripts/redaction-check.sh` and `mise.toml`, so never check out an outside branch in a working clone; read an outside pull request in its diff.

## The gate

`mise run check` runs eight steps in this order: `fmt`, `lint`, `banned`, `test`, `cover`, `build`, `e2e`, `arch`; `mise run check -- <step>` runs one. `e2e` boots a Gradle managed device, which needs hardware virtualization (KVM on Linux, the Windows Hypervisor Platform on Windows); it uses a device that the repository's `adb` lists instead only when that device is an emulator without the app installed or `E2E_DEVICE_SERIAL` names its serial, because the run removes the app and its data afterwards. With no usable device and no virtualization it fails, it never skips, and it fails when no test ran. Which run belongs where: while working, quick checks only (`mise run check -- fmt`, `-- lint`, `-- banned`, the script tests with `mise exec -- bash scripts/tests/run.sh [filter]`, one test class through `mise run gradle -- :app:testDebugUnitTest --tests <class>`); the full gate on the second machine with `mise run check:remote` (exactly the committed `HEAD`, run there at low priority, log in `build/gate/remote.log`; the machine is set in the gitignored `mise.local.toml`) or in CI; a full gate before every merge in any case. The unit tests run once per full gate, in `cover`, with coverage. `mise run check -- --no-e2e` is not a gate (its last line says so, its exit status is 3, never 0). See `CLAUDE.md` (Commands, Gotchas) for the rest.

Keep this AGENTS.md and `CLAUDE.md` in sync.

<!-- irl-beads:begin (managed; edit outside this block) -->
## Task tracking: beads (`bd`)

Work items live in beads, in database `yawta` on the IRL homelab Dolt service (tailnet only). Issue ids look like `yawta-a1b2`.

- Find work `bd ready`; read `bd show <id>`; start `bd update <id> --claim`; finish `bd close <id> --reason "..."`; new `bd create --title "..." --description "..." --type task|bug|feature -p 0-4`. Full reference: `bd prime --export`.
- **The issue database is private and this repository may be public.** Never add a Dolt remote or `sync.remote`, never run `bd dolt push`, never enable or commit a JSONL export.
- `bd` says access denied or cannot connect: the machine needs the tailnet and the password. Run `/initialize-project-in-irl-beads` (it repairs both) or see the `irl-beads` skill.
- Never `bd edit` (it opens an editor and hangs an agent); use `bd update <id> --title/--description/--notes`.
<!-- irl-beads:end -->
