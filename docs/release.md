# Releases

How yawta is signed, released, and checked. The design is spec section 12 (`docs/superpowers/specs/2026-12-04-yawta-design.md`); this page is the runbook. Every command runs from the repository root in Git Bash or a Linux shell. Nothing on this page names a password manager entry or holds a secret value; where a value is meant, the page says "the real <thing>".

## What a release is

Pushing a tag `vX.Y.Z` starts `.github/workflows/release.yml`:

1. `guard` checks the tag and takes the release notes from `CHANGELOG.md` (`mise run release:guard`, `mise run changelog:section`).
2. `gate` runs the whole CI workflow on the tagged commit.
3. `build` runs in the `release` environment, the only place the signing secrets exist. It builds the signed APK with no cache restored (`mise run release:build`), checks its version and signature, compares the signing certificate with the repository variable `YAWTA_CERT_SHA256`, and removes the keystore whatever happens.
4. `publish` creates the GitHub Release with `yawta-X.Y.Z.apk`, `yawta-X.Y.Z.apk.sha256`, and the notes.

Each of these jobs installs only the tools it runs (since Phase 10): `guard` installs `usage`, `build` installs `usage` and `java`, `publish` installs no tool, and the two that install set `MISE_TASK_RUN_AUTO_INSTALL` to `false`, since `mise run` otherwise installs every other tool of `mise.toml [tools]` (node, pnpm, shellcheck) by itself. `mise.toml` is not changed by it: the gate job is `ci.yml`, which installs all of it. A tool that a release script starts to need therefore goes into that job's `install_args`, or the job fails at the step that runs it.

The tag rules:

- `vX.Y.Z` with no leading zeros; minor and patch below 1000. The version code is `X * 1000000 + Y * 1000 + Z`.
- The tagged commit is on `main`.
- The version is greater than every existing release.
- `CHANGELOG.md` at that commit has exactly one section `## [X.Y.Z] - YYYY-MM-DD` with at least one entry.
- `CHANGELOG.md` at that commit has no entry under `## [Unreleased]` (at most one such heading, with nothing under it). An entry there would be missing from this release's notes for good, since the tag never moves; a line written after the rename in "Cutting a release" step 1 goes under `[X.Y.Z]`.
- Only the repository admin role may create a `v*` tag (`.github/rulesets/tag-creation.json`); a push by anyone else is refused. A `v*` tag cannot be moved or deleted once pushed (`.github/rulesets/tags.json`). A failed release is fixed by the next patch version, never by moving a tag (spec R-12).
- Every existing release must be tagged `vX.Y.Z` too: a release made by hand under any other tag makes the guard refuse every later tag, because it cannot order them. Remove such a release (not a `v*` tag) before the next release.

## The signing key (owner only)

An agent never runs these steps, never reads the keystore or a secret, and never creates or changes a secret. This is what exists (spec section 12.5 and its callout of 2026-12-10):

- The key is the organization's one Android release key, shared by every Infinite Room Labs Android app. A leak affects every app signed with it.
- It is a PKCS12 keystore holding an RSA 4096 key valid for 10000 days. PKCS12 has one password, so `YAWTA_KEYSTORE_PASSWORD` and `YAWTA_KEY_PASSWORD` hold the same value. The key alias is not `yawta`; everything reads it from `YAWTA_KEY_ALIAS`.
- The keystore file and its password are in the owner's password manager, and no copy is kept on disk.
- The `release` environment of this repository holds four secrets: `YAWTA_KEYSTORE_B64` (the keystore as base64 on one line), `YAWTA_KEYSTORE_PASSWORD`, `YAWTA_KEY_ALIAS`, and `YAWTA_KEY_PASSWORD`.
- The repository variable `YAWTA_CERT_SHA256` holds the certificate's SHA-256 as `keytool -list -v` prints it (upper-case hex pairs separated by colons). The scripts lower-case both sides and drop the colons before they compare.

Losing the key means every user must uninstall and reinstall, which deletes the app's data. There is no recovery: keep the password manager entry backed up.

### Redoing a step (key rotation, a lost secret)

These are the commands behind the list above, for the owner to run by hand. `keytool` asks for the password at its prompt, and `gh secret set` reads the value from standard input, so no value appears in a command line or the shell history.

1. Generate a keystore (only when replacing the key, which forces every user to reinstall): `mise exec -- keytool -genkeypair -storetype PKCS12 -keystore <file>.p12 -keyalg RSA -keysize 4096 -validity 10000 -alias <alias> -dname "<distinguished name>"`
2. Read the certificate digest: `mise exec -- keytool -list -v -storetype PKCS12 -keystore <file>.p12`; the line that starts `SHA256:` holds it.
3. Set the secrets in the `release` environment, one value at a time from standard input:
   - `base64 -w0 <file>.p12 | gh secret set YAWTA_KEYSTORE_B64 --env release --repo InfiniteRoomLabs/yawta`
   - `gh secret set YAWTA_KEYSTORE_PASSWORD --env release --repo InfiniteRoomLabs/yawta`, then paste the real keystore password at the prompt.
   - The same for `YAWTA_KEY_PASSWORD` (the same value) and `YAWTA_KEY_ALIAS` (the real alias).
4. Set the variable: `gh variable set YAWTA_CERT_SHA256 --repo InfiniteRoomLabs/yawta`, then paste the `SHA256:` value from step 2. It is not a secret: anyone can read it from a signed APK.
5. Delete the keystore file and anything that held a value.
6. Check names only: `gh secret list --env release --repo InfiniteRoomLabs/yawta` lists the four names.

### The `release` environment and the rulesets

Both are kept as code and applied with an admin `gh` login. Each script prints what it would change with `--dry-run`, and a second run changes nothing. Both stop when a read from GitHub fails, rather than act on a state they could not see.

- `mise run release:environment -- --dry-run`, then `mise run release:environment`: only tags matching `v*` may deploy to the `release` environment. Check: `gh api repos/InfiniteRoomLabs/yawta/environments/release/deployment-branch-policies --jq '.branch_policies[] | "\(.type) \(.name)"'` prints `tag v*` and nothing else.
- `mise run rulesets -- --dry-run`, then `mise run rulesets`: `main` takes changes only through a pull request whose `check` run passed on an up-to-date branch, merged with a merge commit; only the repository admin role may create a `v*` tag; `v*` tags cannot be moved or deleted; merged branches are deleted. The script prints the commit whose files it applies and refuses a working tree that differs from it (a dry run still runs, and says so). The dry run compares each ruleset with its file regardless of the order of the rules.
- Check the tag-creation bypass once after applying, before the first tag push: `gh api repos/InfiniteRoomLabs/yawta/rulesets --jq '.[] | select(.name == "tag-creation") | .id'` gives the id, and `gh api repos/InfiniteRoomLabs/yawta/rulesets/<id> --jq .current_user_can_bypass` must print `always`. The file names the admin role by its id, 5, which is INFERRED from a third-party page until this check passes. If it prints anything else, the tag push would be refused with nothing changed: replace the actor in `tag-creation.json` with `{"actor_id": 1, "actor_type": "OrganizationAdmin", "bypass_mode": "always"}`, commit it (on the phase branch before its merge, otherwise through a pull request), and apply again.

The environment setting "Allow administrators to bypass configured protection rules" is off since 2026-12-17 (`gh api repos/InfiniteRoomLabs/yawta/environments/release --jq .can_admins_bypass` prints `false`); it is the owner's call (spec section 12.2). Only the environment's settings page changes it: the PUT that `mise run release:environment` sends does not name it, and whether a PUT without it turns the setting back on is not known, so read the value back after every run of that script.

### Local signed builds

Not set up yet (spec 12.5, step 4). When it is: a gitignored `fnox.toml` maps `YAWTA_KEYSTORE_B64`, `YAWTA_KEYSTORE_PASSWORD`, `YAWTA_KEY_ALIAS`, and `YAWTA_KEY_PASSWORD` to the owner's password manager, `YAWTA_CERT_SHA256` is set from the repository variable, and `fnox exec -- mise run release:build -- vX.Y.Z` builds the signed APK into `build/release/` from a clean tree. The script refuses when any of the five is empty, and when a local tag `vX.Y.Z` names another commit than `HEAD`.

- The signing variables are set for `mise run release:build` and for nothing else: never exported into a shell that then runs the gate, `mise run gradle`, or any other Gradle call. With all four inputs in its environment every Gradle call signs, and outside `release:build` Gradle runs with a daemon that keeps its environment for hours and with the configuration cache, which records the inputs it reads (no plain-text password was found there in a test, but that was one test). `release:build` turns both off and hands the inputs to Gradle alone.
- Even through `release:build`, a local signed build leaves the key alias (a secret, though not a password) on the machine: after every signed build Gradle holds it as a task input in the execution history under `.gradle/` (gitignored), and after a failed build the single-use daemon's log in the Gradle user home (`daemon/<version>/*.out.log`) keeps the Android Gradle plugin's error, which names the alias. Neither held a password in a test. Both stay until deleted (`.gradle/` may be removed at any time; Gradle rebuilds it); never copy them or that output anywhere public. On a hosted runner both go away with the runner.

## Changing the release scripts

The release scripts (`scripts/release-guard.sh`, `release-build.sh`, `release-verify.sh`, `release-environment.sh`, `rulesets.sh`, `changelog-section.sh`, and `scripts/lib/release.sh`) have tests in the gate: the `test` step runs `scripts/tests/run.sh` and the `lint` step runs shellcheck over every script (`TESTING.md`). A failure case that used to be rehearsed by hand with a throwaway keystore and a fake `gh` on `PATH` is a test now, so a change to a check comes with the test that fails without it, in the same commit. `mise exec -- bash scripts/tests/run.sh release-guard` runs the cases of one script in about ten seconds. Nothing there signs anything: the full signed build is still shown by hand (spec section 12.5, step 4), and a change to what a release does needs a rehearsal as before. A Build Tools bump changes three files (the `CLAUDE.md` gotcha names them), and the tests fail when they differ. There is no `release:version` task; `release:guard` prints the version name and code, and `scripts/lib/release.sh` is where they are worked out.

## Cutting a release

From Phase 3 on the lead does this once the gate and CI are green (spec K-21).

1. On the phase branch, rename `## [Unreleased]` in `CHANGELOG.md` to `## [X.Y.Z] - YYYY-MM-DD` and add an empty `## [Unreleased]` above it. `mise run changelog:section -- X.Y.Z` prints the notes the release will carry. Every changelog line written after this step (a fix round, the ship commit) goes under `[X.Y.Z]`: before the tag, `mise run changelog:section -- Unreleased` must fail with `is empty`, and the guard refuses the tag otherwise.
2. Push the branch and wait for the pull request's `check` run on that commit: `gh pr checks <number> --watch`.
3. Merge: `gh pr merge <number> --merge`.
4. Wait for the CI run on `main`: `gh run list --branch main --workflow CI --limit 1` shows `success`.
5. Tag the merge commit and push the tag:
   - `git fetch origin`
   - `git tag vX.Y.Z origin/main`
   - `mise run release:guard -- vX.Y.Z` (the same check the workflow runs first; it prints `version_name=`, `version_code=`, and `commit=`). If it refuses, delete the local tag (`git tag -d vX.Y.Z`), fix the cause, and start again: the tag has not been pushed, and the rule that a `v*` tag is never deleted is about a pushed tag.
   - `git push origin vX.Y.Z` (with the admin login the push passes the `tag-creation` rule through its bypass; a notice that a rule was bypassed is expected)
6. Watch the release run: `gh run list --workflow Release --limit 1`, then `gh run watch <run id> --exit-status`.
7. Check the published release as in the next section.

## Checking a downloaded APK

1. Download both files: `gh release download vX.Y.Z --repo InfiniteRoomLabs/yawta --pattern 'yawta-*' --dir build/check`
2. Check the file: `(cd build/check && sha256sum --check --strict yawta-X.Y.Z.apk.sha256)` prints `yawta-X.Y.Z.apk: OK`. The checksum file names the APK without a directory, so `sha256sum` runs inside `build/check`; the parentheses keep the shell in the repository root for step 3.
3. Check the signature and the certificate (in a clone where `mise run sdk` has run): `mise run release:verify -- build/check/yawta-X.Y.Z.apk --expected "$(gh variable get YAWTA_CERT_SHA256 --repo InfiniteRoomLabs/yawta)"` ends with `release: the signing certificate matches the expected SHA-256`. `mise run` echoes its command line, so the expected digest is printed too; it is public, but keep it out of reports and commits.

Without a clone: `apksigner verify --print-certs -v yawta-X.Y.Z.apk` from the Android Build Tools prints `Verifies` and one `certificate SHA-256 digest`; compare it with the repository variable after lower-casing both and removing the colons. Reading the variable through the API needs access to the repository, but its value is not hidden: it is a variable, not a secret, so the `build` job's log of every Release run that reaches that job lists it unmasked in the environment of the step that builds the APK, and anyone signed in to GitHub can read that log for as long as GitHub keeps it (90 days, the repository's log retention). Once no such log is kept, a reader without access cannot check who signed the APK: the `.sha256` file from the same release page proves an intact download, not the signer. Publishing the certificate digest somewhere lasting would close that gap; it is the owner's decision. On the phone, Android itself refuses an update signed with another key (manual test MT-001).

## When a release fails

Read the failed job first: `gh run view <run id> --log-failed`. Then:

- **`guard` or `gate` failed** (a malformed tag, a commit not on `main`, a version that is not newer, a missing changelog section, a red gate): nothing was built and no secret was read. Fix the cause through a pull request and release the next patch version. The failed tag stays where it is; it has no release. In the fix's pull request, rename the failed version's changelog section to the new version and add the fix, since the failed version was never published.
- **`build` failed on a refusal** (`release-build: empty or not set: ...`): a secret or the variable is missing in the environment. The owner sets it, then re-runs the failed jobs: `gh run rerun <run id> --failed`. Nothing in the repository changes, so the tag still names the right commit.
- **`build` failed on the certificate** (`release: the signing certificate is not the expected one`): the keystore secret and the variable disagree. Stop and hand it to the owner. Never change the variable to match the APK: that would accept a different key, and no installed copy could update to it.
- **A transient failure** (a download timed out, a runner was lost): re-run the failed jobs once with `gh run rerun <run id> --failed`.
- **`publish` failed while it created the release.** `gh release create` makes the release as a draft, uploads both files, and only then publishes it; when an upload or the publish call fails it deletes the draft itself, and a re-run of the failed jobs (`gh run rerun <run id> --failed`) is all that is needed. A draft is left only when the job was cancelled, timed out, or lost its runner in between, or when that deletion failed (the log ends with `cleaning up draft failed`); a re-run then refuses, because the list of releases includes drafts. Check that it is a draft (`gh release view vX.Y.Z --repo InfiniteRoomLabs/yawta --json isDraft --jq .isDraft` prints `true`); the owner deletes it (`gh release delete vX.Y.Z --repo InfiniteRoomLabs/yawta`, without `--cleanup-tag`) and re-runs the failed jobs. A draft is not yet immutable (GitHub has the files attached to a draft "before the release becomes immutable"), so the tag can carry the release afterwards.
- **A published release is never deleted.** Releases are immutable since 2026-12-17: once a release is published, its tag and its files are locked, and "if you delete the immutable release, you can delete the tag, but you cannot reuse the same tag name" (GitHub, "Immutable releases"). A published release that is wrong is fixed by the next patch version. If a re-run is refused for a tag that has no release, the tag is burned the same way: release the next patch version. Immutability covers releases published after it was turned on: v0.1.0 to v0.7.0 are not locked; v0.7.1 is the first that is.
- **Re-running `publish` works for seven days only**: it downloads the `release-apk` and `release-notes` artifacts of the same run, which are kept for seven days (`retention-days: 7` in `release.yml`). After that, release the next patch version.
- **The pipeline itself is broken** and the fix cannot pass the `check` run: the fix still goes through a pull request; the last resort is the owner turning the ruleset off by hand, merging, and applying it again with `mise run rulesets` (spec R-5).

Never move or delete a pushed `v*` tag, never delete a published release, and never upload a release asset by hand (GitHub refuses it on an immutable release).
