# Phase 3 (release-and-enforcement) -- security lane report

Verdict: **PASS** (0 blocking findings, 13 advisory). Advisories 1, 2, and 3 are cheap and belong in this phase's fix commit; advisory 4 has a deadline (before the `v0.1.0` tag is pushed).

Branch `phase-3/release-and-enforcement` at `57fd538`, commits `main..phase-3/release-and-enforcement` (21 commits, 33 files), draft pull request 4, reviewed read-only on 2026-12-11. No tracked file was changed, nothing was committed, and no Gradle task, test, build, script of this phase, or `mise run check` was run. Nothing in the repository's settings, rulesets, environments, tags, or the pull request was changed. Read with `gh` (read-only calls): the repository's settings, the `release` environment, secret and variable NAMES, rulesets, collaborator role counts, caches, check runs, the logs of rehearsal run 48715071940, pull request 4, and the tags, releases, and advisories of the actions and of mise. Read from the public web: GitHub's workflow syntax, dependency caching, and rulesets REST pages, and the source of `jdx/mise-action` at the pinned commit. No secret value and no value of `YAWTA_CERT_SHA256` was read. Nothing about this project was sent anywhere.

Summary for the lead: the workflow is built the way the carried rules asked. The signing job restores no cache, is its own job, gets its secrets in one step only, and nothing from a tag or a changelog reaches a shell line. What is left is (a) the tag path, which no privilege boundary crosses today because one account holds every right, and which one small ruleset file narrows for the day that stops being true; (b) one unverified program that runs with the signing secrets in its environment; (c) settings that are not yet as code.

## Findings

### BLOCKING

None.

### ADVISORY

**1. ADVISORY (recommended in this phase's fix commit; hard deadline: before any second account, bot, app, or deploy key gets write access) -- the tag path: write access is enough to reach the signing secrets.**

- Where: `.github/rulesets/tags.json:12-22` (rules `update`, `deletion`, `non_fast_forward`; no `creation`), `scripts/release-environment.sh:21-22,69-75` (the environment admits every tag matching `v*`), `.github/workflows/release.yml:93-98` (the guard is a job of the workflow file, and a tag run uses the file at the tagged commit), spec section 12.2 (`docs/superpowers/specs/2026-12-04-yawta-design.md:387` "Creation stays allowed", `:396` the residual risk).
- The attack, concretely: push a branch holding one commit whose `release.yml` (or any workflow file) has a job with `environment: release`, a trigger on tags, and no `needs: guard`; push a tag `v9.9.9` (or `vx`, the policy is a pattern) on that commit. The environment's tag policy admits it, the job receives the four secrets, and the job's own steps send them wherever they like. The guard in `scripts/release-guard.sh` is sound (a commit not on `origin/main` fails it, shown on Linux in the rehearsal) but it only protects a workflow that chooses to run it. The tag then cannot be deleted (the ruleset), which leaves evidence and does not undo the leak.
- Who can do it today: exactly one account. `gh api repos/InfiniteRoomLabs/yawta/collaborators` lists one collaborator, role `admin`, direct; the organization has one member, an owner; no team, no deploy key, no outside collaborator; the default workflow token is read-only and a tag pushed by a workflow token starts no workflow; a pull request from a fork cannot push a tag. That account can already change the environment and the rulesets, so no boundary is crossed today. The same holds for everything that can use that account's `gh` login on the development machine: an agent (K-21), and any third-party program a local gate run starts (Gradle plugins, the LikeC4 package, the emulator). No ruleset can separate those from the owner; see "what does not close it" below.
- What closes it for everyone below admin: a `creation` rule on `refs/tags/v*` whose only bypass actor is the repository admin role. It must be a ruleset of its own: bypass actors belong to a ruleset, so adding the bypass to `tags.json` would also let an admin move and delete release tags (R-12). `scripts/rulesets.sh` applies every `.github/rulesets/*.json` and requires the name to equal the file name, so a new file is applied with no script change.
- ONE recommendation: add `.github/rulesets/tag-creation.json` with exactly this content, and leave `tags.json` as it is.

```json
{
  "name": "tag-creation",
  "target": "tag",
  "enforcement": "active",
  "bypass_actors": [
    {
      "actor_id": 5,
      "actor_type": "RepositoryRole",
      "bypass_mode": "always"
    }
  ],
  "conditions": {
    "ref_name": {
      "include": ["refs/tags/v*"],
      "exclude": []
    }
  },
  "rules": [
    {
      "type": "creation"
    }
  ]
}
```

- Does it change a locked decision: no. Section 3 is untouched: K-21 says an agent pushes release tags, and it still does, unattended, because the lead pushes with the owner's admin `gh` login and `bypass_mode: always` applies to a plain `git push` (the push prints a "bypassed rule violations" notice). K-11 is untouched. It changes section 12.2 only: "Creation stays allowed" becomes "creating a `v*` tag is limited to the repository admin role", with a `STATE AS OF` callout; `docs/release.md` ("The tag rules", "The `release` environment and the rulesets"), the `CLAUDE.md` Shipping line, the changelog entry, and the ship list (step 4 prints a third `created:` line, `1 rules`) follow.
- Cost: one 20-line file and no attended step. A non-admin maintainer added later cannot cut a release; that is the point. R-5 is unaffected (the last resort is still the owner turning a ruleset off).
- Not established, and how the lead settles it before the tag: (a) that role id 5 is `admin` comes from GitHub's documented role ids, not from a call made in this review (the rulesets REST page confirms the field names, the `RepositoryRole` actor type, the `always` mode, and the `creation` rule: "Only allow users with bypass permission to create matching refs"); (b) that the owner's account matches the role. After `mise run rulesets`, run `gh api repos/InfiniteRoomLabs/yawta/rulesets/<id of tag-creation> --jq .current_user_can_bypass`: it must print `always`. If it does not, the tag push is refused with nothing changed; replace the actor with `{"actor_id": 1, "actor_type": "OrganizationAdmin", "bypass_mode": "always"}` and apply again.
- QA: cannot test the effect without a second account. It can cheaply run `mise run rulesets -- --dry-run` with the file present (prints `ruleset tag-creation: create from ...`) and the implementer's fake `gh` to see the POST.
- What does not close it, and why it is not recommended: required reviewers on the `release` environment make every release attended (contradicts K-21), and with one account they separate nothing: the same login can approve the deployment through the API, and `prevent_self_review` with a single reviewer blocks every release. Turning off "Allow administrators to bypass configured protection rules" (`can_admins_bypass` is `true`; spec `:399`) is free and harmless but bypasses nothing today, because the environment has no protection rule; it cannot be set through REST. The honest residual after the recommendation: whoever may push a release tag unattended can reach the signing secrets, by design of K-21. Only a second identity for the owner's approval (not available with one account) or signing outside GitHub would change that.
- Also note: with zero required approvals on `main`, a future write collaborator could still merge their own pull request that edits `release.yml` and wait for the next release. The `creation` rule is necessary, not sufficient, the day a second person has write access; that day also needs one required approval.

**2. ADVISORY (fix commit; QA can run it cheaply with a throwaway keystore) -- every program `scripts/release-build.sh` starts gets the signing secrets in its environment, including one Build Tools binary that is verified by nothing.**

- Where: `scripts/release-build.sh:100-110` (only the Gradle subshell unsets `YAWTA_KEYSTORE_B64`; the four secrets stay exported in the script itself), `:116` (`build-tools/37.0.0/aapt2 dump badging`), `:122` and `scripts/lib/release.sh:140` (`java -jar apksigner.jar`), `:84` (the keystore file is still on disk until the EXIT trap).
- Evidence: the workflow puts the secrets in the step's `env:` (`release.yml:117-123`), so they are exported variables of the script. After Gradle ends, step 4 runs `aapt2` from Build Tools, then `java` with `apksigner.jar`, then `cp` and `sha256sum`, each with the base64 keystore, both passwords, and the alias in its environment, while `release.p12` is still in the keystore directory. `apksigner.jar` is pinned by SHA-256 (`scripts/android-sdk.sh:78-81,175-181`) exactly because it runs here; `aapt2` is not: Build Tools are downloaded and unpacked by the Android CLI and trusted by version string (spec section 10 callout). So Phase 2 advisory 3 is closed for `apksigner.jar` and still open for the one other Build Tools file the signing step executes.
- Fix (two small edits, no behaviour change): right after the input check, take the export attribute off the four secrets (`export -n YAWTA_KEYSTORE_B64 YAWTA_KEYSTORE_PASSWORD YAWTA_KEY_ALIAS YAWTA_KEY_PASSWORD`; they stay shell variables, and `printf` is a builtin), and export the three Gradle needs only inside the Gradle subshell next to `YAWTA_KEYSTORE_FILE`. Then remove the keystore directory as soon as Gradle returns, before step 4, and keep the trap for the failure paths. Optionally pin `aapt2` by SHA-256 per operating system as well, or read the version with the Maven `aapt2` the Android Gradle plugin already verified.
- QA: run the implementer's throwaway-keystore `release:build` once after the edit (about 3 minutes); to see the effect, put `env | grep -c '^YAWTA_KEY'` in front of the `aapt2` line during the test and expect 0.

**3. ADVISORY (fix commit or the ship step; settings, not code review) -- repository settings that protect the release are off, and one of them the ship list applies later than it could.**

- The `release` environment has no deployment policy today and has held the real secrets since 2026-12-10 (`gh api .../environments/release`: `deployment_branch_policy: null`, `protection_rules: []`). Until `mise run release:environment` runs, a workflow on ANY branch or same-repository pull request that names `environment: release` gets the secrets. Only the one admin account can push such a branch, and a pull request from a fork gets no secret, so this is not exploitable by a third party; but the policy does not depend on the merge. Apply it now rather than at ship step 2, and read it back (`tag v*` and nothing else).
- Immutable releases are off (`gh api .../immutable-releases`: `enabled: false`). Without them any token with `contents: write` can replace or delete a published APK and its checksum file with `gh release upload --clobber`; `--verify-tag` and the exists-check in `publish` only guard creation. Turning the setting on (owner or lead, one API call) closes finding 8's open half. Not established: how the "publish failed after the release was created" path of `docs/release.md` behaves with it on; read GitHub's page first.
- Secret scanning and push protection are disabled (`security_and_analysis` all `disabled`); both are free for a public repository. Push protection stops a provider token before it is in history, which R-12 says cannot be rewritten after the tag.
- Actions settings: `allowed_actions: all`, `sha_pinning_required: false`. Requiring SHA pinning makes the rule in the work order a setting instead of a review habit.
- The organization does not require two-factor authentication (`two_factor_requirement_enabled: false`), and the whole design rests on one account. Whether that account has it could not be read; owner's call.
- None of these is in `scripts/rulesets.sh`. The first four can be (`PATCH repos/<repo>` with `security_and_analysis`, `PUT .../immutable-releases`, `PUT .../actions/permissions`); QA can only dry-run them.

**4. ADVISORY (deadline: before the `v0.1.0` tag is pushed; carried from Phase 2 advisory 7, still open) -- commit identity.**

- All 21 commits of the branch use one identity with a GitHub no-reply address (42 of 42 author and committer fields end in `@users.noreply.github.com`). The fields carry the real personal name and the no-reply address is built from the personal account name, which K-16 keeps out of tracked files. Nothing new, but after the first release tag the history cannot be rewritten (R-12). `docs/progress.md` does not record that the owner was asked. Ask once before step 9 of the ship list, or record that this identity stays.

**5. ADVISORY -- the required check proves that a job named `check` passed, not that the gate ran.**

- Where: `.github/rulesets/main.json:31-41`.
- `integration_id` 15368 is the GitHub Actions app (`gh api apps/github-actions`; the check run on `f67e001` carries it), so a commit status or another app cannot satisfy the rule. Any workflow of the pull request's own head can: a `pull_request` run uses the workflow files of the merge commit, so a pull request that edits `ci.yml`, or adds a workflow with a job named `check` that does nothing, turns the required check green. With zero approvals the rule therefore binds an honest author only. This is inherent to a required check on GitHub-hosted workflows; the control is that whoever merges reads the diff of `.github/` and `scripts/check.sh` first. Say so in `CLAUDE.md` next to the Shipping line, and never merge an outside pull request on a green `check` alone.
- Otherwise the file is as spec 12.2 asks: `bypass_actors` empty, `strict_required_status_checks_policy: true`, merge as the only method, no force push, no deletion. The job reports as `gate / check` inside the release workflow, and `dependency-metadata.yml` names its job `linux`, so nothing else collides with the name today.

**6. ADVISORY -- `dependency-metadata.yml` is safe to run on any pull request, and its artifact is only as trustworthy as the pull request's author.**

- Where: `.github/workflows/dependency-metadata.yml:10-16,49-54`, `CLAUDE.md:94` (step 3: download the artifact, copy it over the file).
- What it does: on a pull request that touches the Gradle build, or by hand, it checks out the pull request's merge commit with a read-only token (`permissions: {}` then `contents: read`), `cache-mode: none`, no secret, no environment; runs the SDK script and `mise run deps:metadata`; uploads `gradle/verification-metadata.xml`; fails when the file changed. It writes nothing to the repository. A fork's run gets the same and no more.
- The abuse: the uploaded file is whatever the pull request's build wrote, and the build is the author's code. A hostile pull request can make it contain a changed checksum for an artifact already listed, an `also-trust` line, a `trusted-keys` or group-wide `trust` entry, or `verify-metadata` set to `false`, inside 3380 lines. The procedure does say "review the diff (Linux additions only)", which is the right control.
- Fix (docs only): add to `CLAUDE.md:94` that the artifact is taken only from a run on a branch the maintainer pushed (the workflow has `workflow_dispatch` for that), never from a fork's or another author's pull request, and that the review is mechanical: `git diff --numstat` shows 0 deleted lines, and no added line is anything but `component`, `artifact`, or `sha256 ... origin="Generated by Gradle"` (that check, run on this branch's diff of the file, left only the header, the `configuration` block, and the `components` tags).
- Not established: whether Gradle 9.9.3 in write mode adds an `also-trust` line instead of failing when a repository serves a different file for a listed artifact. If it does, the Linux run on an empty cache would record a swapped file as trusted; the "0 deleted, only new components" review catches that as well.

**7. ADVISORY -- `gradle/verification-metadata.xml` is what the spec intends; what first-use trust leaves open.**

- Where: `gradle/verification-metadata.xml:4-11`.
- As intended: SHA-256 only (804 `sha256` entries of 64 hex digits for 804 artifacts in 477 components, every one `origin="Generated by Gradle"`; no `md5`, `sha1`, `sha512`, `pgp`, `also-trust`, `trusted-keys`, `ignored-keys`, or key server); `verify-metadata` is `true`, so POM and module files are checked too; `verify-signatures` is `false` (no PGP, as spec section 10 says); the only wholesale trust is two file-name patterns, `.*-javadoc[.]jar` and `.*-sources[.]jar`, and no group or key is trusted. No snapshot or dynamic version. The repositories are still only Google, Maven Central, and the plugin portal for plugins (`settings.gradle.kts`), and the wrapper keeps `distributionSha256Sum`; the wrapper jar did not change in this branch.
- Left open: (a) the checksums are what three repositories served on two days in December 2026; nothing ties them to a publisher. An artifact that was already malicious then is pinned as trusted, and so is every future bump at the moment its entry is committed. (b) The two name patterns exempt any artifact whose file name ends that way, wherever it sits on a classpath; only someone who can edit the build can use that, and that person can edit the file. (c) Verification is strict by default but can be relaxed from outside the tree: `org.gradle.dependency.verification=lenient` or `off` in a Gradle user home's `gradle.properties`. A fresh runner has none; the development machine might. Pass `--dependency-verification strict` on the Gradle command lines of `scripts/release-build.sh` and `scripts/check.sh`, for the reason `--warning-mode=fail` is already there (QA can run it cheaply: one flag, gate still green). (d) Entries of versions no longer used are never removed; an old entry trusts a file nobody resolves, which is harmless, but prune at version bumps so review stays possible.
- `mise.lock`: pins the download URL and SHA-256 of the JDK, node, pnpm, and usage for linux-x64 and windows-x64 (8 checksums); pnpm also records `provenance = "github-attestations"`. It does not pin mise itself (the action input does), LikeC4 (`pnpm dlx`, version only; never run in the signing job), or anything for another platform. The rehearsal log shows "Detected a mise lock file, running `mise install --locked`" in every job, the signing job included.

**8. ADVISORY -- `publish`: creation is guarded; replacement afterwards is not.**

- Where: `.github/workflows/release.yml:142-175`.
- Holds: `contents: write` is on this job only; the job has no checkout and runs no code from the repository, no mise, no Gradle: two pinned `download-artifact` steps, `sha256sum --check --strict`, and `gh`. A release for the tag makes it stop (`:169-173`), and `gh release create` refuses an existing release by itself, so a release is not overwritten by this workflow; `--verify-tag` is used (`:174`), so it never creates a tag; the tag cannot move once the ruleset is applied, so the release and the built commit stay the same commit. Re-running an old release run rebuilds with the secrets and then stops at the exists-check.
- Open: what `contents: write` allows beyond that is everything on contents: any later workflow job with that permission, and the admin login, can replace or delete the assets of a published release. See finding 3 (immutable releases). The job also trusts the `build` job for the certificate: it checks the APK against the checksum file from the same artifact, which proves transport, not origin. That is acceptable because artifact names are unique per run and an upload under an existing name fails; a hostile `gate` job could at worst make the release fail.
- A release with a tag that is not `vX.Y.Z`, made by hand, makes every later guard fail (`scripts/release-guard.sh:58-59`). That is fail-closed and worth one line in `docs/release.md`.

**9. ADVISORY -- `jdx/mise-action` is not the newest stable, and the newer releases are security-relevant; the mise pin is two days old.**

- Where: `release.yml:52,108`, `dependency-metadata.yml:41`, `ci.yml:36`.
- Pinned: v4.3.0 (2026-08-25), commit `c2a87611a18de5b3828c5652fe268e992400cb5c`, which is that tag. Newest: v5.6.0 (2026-12-07, commit `138657d3802327733c2c415677eb495ff96a46ca`); v5.5.0 (2026-12-01, commit `7e2b3c3d1450331892809a84e22e30e3f52c1e92`) is the newest one older than seven days. The action has no published advisory. Its v5 release notes do list hardening that v4.3.0 lacks: the mise binary is checked against the release's signed provenance bundle and a missing bundle is an error (v5.2.0, v5.2.1); a mise restored from the cache is checked against the signed checksums (v5.2.4; this is the gap Phase 2 advisory 4 named); the action runs the verified binary by path instead of whatever `mise` is first on `PATH` (v5.4.0). Its security policy says only the latest release is supported.
- In the signing job none of the three is exploitable today: no cache is restored, so there is no second `mise` on `PATH` and no cached binary, and the minisign check ran ("Verified mise-v2026.12.6-linux-x64.tar.zst against signed checksums" in the rehearsal's build job). The `gate` job does restore the mise cache and uses it unchecked ("mise already installed"), which matters only to a job without secrets.
- Recommendation: bump the action in all three workflows in the fix commit or first thing in Phase 4, to the newest release at least seven days old, after reading its notes for input changes (`version`, `install`, `cache` are still inputs; v5 changes the default cache key). QA can check it only in CI: the pull request's `check` run.
- mise itself: 2026.12.6, published 2026-12-09, is the newest release and is outside every affected range of the 14 published advisories (all end at or before 2026.10.14). It was two days old when pinned and will sign v0.1.0 at about that age; the seven-day rule carried from Phase 2 advisory 4 applies "at its next bump" and is not yet met.

**10. ADVISORY -- the job token is exported to the signing step.**

- Where: `release.yml:108-112` (the action's `github_token` input defaults to the job token; the rehearsal log shows `MISE_GITHUB_TOKEN: ***` in the environment of every later step, the signed build included).
- Impact: low. The token is `contents: read` on a public repository. It is one more credential in a step whose environment should hold as little as possible, and Phase 2 advisory 5 asked the same for `ci.yml`. Pass `github_token: ""` in the `build` job if the locked install still works without it (the tools come from release downloads pinned in `mise.lock`; QA can see it only in a CI run).

**11. ADVISORY -- local signed builds: the configuration cache and the daemon are off only inside `release:build`.**

- Where: `app/build.gradle.kts:45-46` (the four inputs are read with `providers.environmentVariable` while the build is configured), `gradle.properties:4` (`org.gradle.configuration-cache=true`), `scripts/release-build.sh:103`.
- In CI and through `mise run release:build` this is right: `--no-daemon --no-configuration-cache --no-build-cache`, the Kotlin compiler in process, and a runner that is thrown away. Outside it (spec 12.5 step 4, not set up yet), any other Gradle call made while the variables are set, for example `fnox exec -- mise run check` or `mise run gradle -- assembleRelease`, would configure with the configuration cache on and a daemon: the passwords would be written into `.gradle/configuration-cache` as inputs of the entry and stay in a daemon's environment for hours. INFERRED from how the configuration cache records environment variables read at configuration time; not run.
- Fix (docs): one sentence in `docs/release.md` "Local signed builds" and in the `fnox` line of `CLAUDE.md`: the signing variables are set for `mise run release:build` and for nothing else.
- For QA, cheap, during its throwaway signed build: search `.gradle/`, `app/build/`, `build/`, and the Gradle user home's `daemon/9.9.3/*.out.log` for the throwaway password and alias afterwards. The implementer searched `app/build` text files only. On disk here, `app/build/intermediates/` holds `signing_config_versions` and no `signing_config_data` directory, which older plugin versions used for the passwords; that is a good sign and not a proof.

**12. ADVISORY -- `scripts/rulesets.sh` and `scripts/release-environment.sh`: what they do when something goes wrong.**

- Wrong repository by accident: no. Both default to the literal `InfiniteRoomLabs/yawta` (`rulesets.sh:20`, `release-environment.sh:18`), ignore `GH_REPO` and the git remote, and take another repository only through `--repo`, which is checked against `owner/name`. So a run inside a fork or another clone still targets this repository, which is the safe direction. The reverse risk is real: `rulesets.sh` applies the JSON of the CURRENT checkout, on any branch, clean or not. Run on a stale or hostile branch it would PUT that branch's rules (for example a `main.json` without the required check). It prints the difference first but does not stop. Suggest: refuse unless the tree is clean and print the commit it applies from; the lead runs it from the phase branch at ship by design.
- Partial failure, `rulesets.sh`: `set -euo pipefail`; files are applied in name order, then the settings PATCH. A failure after the first PUT leaves the earlier rulesets applied and the rest not, with a non-zero status; a second run converges (create-or-update by name, two rulesets of one name is an error). Because the file's `bypass_actors` is sent on every PUT, a bypass added by hand is removed by the next run, which is right.
- Partial failure, `release-environment.sh`: PUT (custom policies on), POST (`v*`, type `tag`), DELETE (every other policy). PUT then a failed POST leaves custom policies on with none defined, so nothing can deploy: fail closed. A failed DELETE leaves an extra policy and a non-zero status; the script does not print which remain, so read the policies back (ship step 3 does).
- Injection: the ruleset name reaches a `--jq` program (`rulesets.sh:69`) only after `^[a-z0-9-]+$` (`:68`); ids in API paths come from GitHub's own answers; `--input` sends files, not shell text.

**13. ADVISORY -- small items.**

- `scripts/check.sh` (the new `e2e` message) prints every serial `adb` lists. A phone's serial is a device identifier; keep that output out of reports and pull requests, as the ship list already says for the certificate digest.
- `docs/release.md:27` and spec 12.5 publish that the two password secrets are equal and that the alias is not the project name. The first follows from PKCS12; neither is a value. Recorded so nobody "fixes" it later.
- Proposal 3 of the implementer (publish the certificate SHA-256 in the README or the release notes): agreed, with the owner's consent. It is public in every signed APK and, from v0.1.0 on, in the public log of the `build` job; a user who is not a collaborator currently has no place to read the expected value.
- Add a `tag-creation` row, immutable releases, and the mise-action bump to "Carried into later phases" if the fix commit does not take them.

## The ten questions

**1. Which job reads which secret, and what ran before.**

| Job | Secrets and variables | Token | Code that runs |
|---|---|---|---|
| `guard` | none | `contents: read`, in `GH_TOKEN` for one step and as `MISE_GITHUB_TOKEN` for all | checkout, mise-action, mise, the locked tools, `scripts/release-guard.sh`, `scripts/changelog-section.sh`, upload-artifact; all from the tagged commit |
| `gate` | none (`workflow_call` with no `secrets:`; no `secrets: inherit` anywhere) | `contents: read` | all of `ci.yml`: restored caches (`cache-mode: read`), Gradle plugins, tests, the emulator, LikeC4 |
| `build` | the four `YAWTA_*` secrets and `vars.YAWTA_CERT_SHA256`, in the `env:` of ONE step (`release.yml:116-124`) | `contents: read` | see below |
| `publish` | none | `contents: write` | download-artifact twice, `sha256sum`, `gh` |

In `build`, before the secrets are in a step's environment: `actions/checkout` at the guard's commit (`persist-credentials: false`); `jdx/mise-action` v4.3.0, which downloads mise 2026.12.6 and checks it against the signed checksum list, then `mise install --locked` (JDK, node, pnpm, usage, each by the SHA-256 in `mise.lock`); `mise run sdk -- --accept-licenses --no-emulator` (command-line tools and the Android CLI by pinned SHA-256; platform, Build Tools, and platform tools downloaded by that CLI and trusted by version; `apksigner.jar` by pinned SHA-256). Note that the runner holds an environment job's secrets from the start of the job, so "before the step" is not a hard wall inside one virtual machine: every one of those programs runs as the same user as the runner. With the secrets in its environment: mise, `usage`, bash, git, coreutils; the Gradle wrapper and Gradle 9.9.3 (`distributionSha256Sum`); the build scripts of the tagged commit; every plugin and dependency (the Android Gradle plugin, Kotlin, the Compose compiler, R8, the Maven `aapt2`, apksig), each checked against `gradle/verification-metadata.xml`; then Build Tools `aapt2` and the pinned `apksigner.jar` (finding 2).

Caches in the signing job: none. No `actions/cache` step, no `setup-gradle`, `cache: false` on mise-action (its source at the pinned commit restores and saves only when that input is true), no pnpm use, Gradle with `--no-build-cache --no-configuration-cache`, and `cache-mode: none` at workflow and job level (`release.yml:21,101`), which GitHub documents as scoped cache tokens ("a job cannot restore or save caches beyond the mode it is granted"). The rehearsal's build job log has no cache line at all; its gate job shows four restores and "not saving cache". Phase 2 advisory 2 is closed.

**2. The tag path.** Finding 1.

**3. Pull requests.** A fork's pull request reaches: the `check` job and the `Dependency metadata` job, with a read-only token, no secret, and caches scoped to its own merge ref (`gh api .../actions/caches` shows entries only under `refs/heads/main` and `refs/pull/<n>/merge`; a release build restores none anyway, and the release's `gate` can restore `main` entries only). It cannot reach the `release` environment once the tag policy is applied (a pull request's ref is not a `v*` tag); until then see finding 3, where the protection for a fork is only that GitHub passes no secret to a fork's `pull_request` run (documented behaviour, not tested here). First-time contributors need approval before any run (`approval_policy: first_time_contributors`). There is no `pull_request_target` and no `workflow_run` in any workflow. `dependency-metadata.yml`: finding 6.

**4. Script injection.** None found. `release.yml`: `github.ref_name` and the guard's outputs reach `run:` lines only through `env:` (`:59-63,65-67,117-124,163-175`); `needs.guard.outputs.commit` is used in `with: ref:` (`:106`), not in a shell; `github.ref` appears only in `concurrency`. What the guard writes to `$GITHUB_OUTPUT` is three lines whose values passed a regular expression (`scripts/lib/release.sh:17`) or came from `git rev-parse` (`scripts/release-guard.sh:42`). The changelog text goes to a file and to `--notes-file`. The scripts quote every expansion; the tag is validated before first use; `gh api` paths are built from a checked `owner/name` and ids GitHub returned; the two `--jq` programs take only a checked name. The workflow trigger `v[0-9]+.[0-9]+.[0-9]+` is a filter pattern, not the validation; the guard is.

**5. Secret hygiene.**

- Log: the scripts print names only (`scripts/release-build.sh:41-46`); no `set -x`; GitHub masks all four values. The certificate digest IS printed (`scripts/lib/release.sh:157,159`), by design. On failure the apksigner output is printed without `certificate DN:` lines.
- What the Android Gradle plugin's errors can name (INFERRED from its messages, not run): the key alias (wrong password, or an alias not in the store), the keystore path, the store type, and the underlying Java exception text. No message carries a password. All are masked or harmless in CI; locally the alias would print unmasked.
- Artifacts: only `build/release/yawta-*.apk` and its `.sha256` (`release.yml:130-137`) and the notes. No build directory, no report.
- Build scan: no scan plugin is applied and `--scan` is not passed. Daemon log: `--no-daemon`; with `org.gradle.jvmargs` set, Gradle forks a single-use daemon that ends with the build and logs build output, not its environment. Kotlin daemon: in process.
- Argument lists: no secret is ever an argument. The passwords travel in the environment, the keystore through a builtin `printf` into a pipe, and only the keystore's path is passed on.
- Configuration cache and build cache: off for this build; finding 11 for other local builds.
- On disk: the keystore exists only in `$RUNNER_TEMP/yawta-keystore` (mode 0700, file 0600 on Linux), removed by the script's EXIT trap on success, failure, SIGINT, and SIGTERM (shown in the rehearsal: gone 1 second after an interrupt) and again by the `always()` step (`release.yml:127-129`), which also runs on cancellation. A runner that is killed outright is destroyed with its disk. `*.p12` is gitignored.
- Too wide: the secrets are visible to every process of the step (finding 2) and the read-only token to every step (finding 10).

**6. Dependency verification and `mise.lock`.** Finding 7.

**7. Rulesets and the two scripts.** Findings 1, 5, and 12. Both files have `bypass_actors: []`; the dry runs in the implementer's report match the state read here (no ruleset, three merge methods on, no deletion on merge).

**8. `publish`.** Finding 8.

**9. Actions.** Every `uses:` in the three workflows is a full commit SHA with a version comment; each was resolved with `gh api repos/<owner>/<repo>/git/ref/tags/<tag>`.

| Action | Pinned | Is the tag | Newest stable | Advisories |
|---|---|---|---|---|
| `actions/checkout` | v7.0.1 `3d3c42e5...` | yes | v7.0.1 | none published |
| `jdx/mise-action` | v4.3.0 `c2a87611...` | yes | v5.6.0 (finding 9) | none published |
| `actions/upload-artifact` | v7.0.2 `cf430e03...` | yes | v7.0.2 | none published |
| `actions/download-artifact` (new in this phase) | v8.0.2 `9000827c...` | yes | v8.0.2 | one, for 4.0.0 up to 4.1.3; v8.0.2 is outside |
| `gradle/actions/setup-gradle` (`ci.yml` only, unchanged) | v6.4.1 `8da46b53...` | yes (annotated tag) | v6.4.1 | one, for 6.4.0 and earlier; fixed in 6.4.1 |
| `actions/cache` (`ci.yml` only, unchanged) | v6.1.0 `55cc8345...` | yes | v6.1.0 | none published |

The only action this phase adds is `actions/download-artifact`. `cache-mode` is a real workflow and job key (GitHub's workflow syntax page), so the implementer's use and its validator note hold.

**10. Leaks.** None found in the diff (all 33 files), the 21 commit messages, or pull request 4 (title, body; no comment, no review). Searched for: the personal name and account names, home-directory paths of any operating system, internal hostnames and private addresses, password manager and vault item names, mail addresses, token shapes, private key headers, long base64 runs, and non-ASCII characters in added lines (0). Every 64-digit hex string added outside the verification file is a tool checksum (`mise.lock`, 8) or the apksigner pin (`scripts/android-sdk.sh`, 1). The temporary rehearsal workflow is in history (`8e79a95` to `0a8c233`): it used no environment and no secret, generated its keystore on the runner, and printed only that throwaway certificate's digest. Commit metadata: finding 4.

The certificate SHA-256: by shape (colon-separated pairs, or 64 hex digits outside the files above) it appears NOWHERE in the tree, the diff, the commit messages, the pull request, or the rehearsal logs. Where it exists or will exist: the repository variable `YAWTA_CERT_SHA256` (collaborators only); from v0.1.0 on, the public log of every `build` job (`certificate SHA-256: ...`) and both sides of a mismatch message; the output of `mise run release:verify` on any machine; and every signed APK. This review matched by shape and did not read the variable, so "nowhere" means "no digest-shaped value", not "compared with the real value".

## Phase 2 advisories carried into this phase

| Phase 2 finding | State |
|---|---|
| 2 (the signing job restores no cache and is separate from the `workflow_call`) | CLOSED: question 1 |
| 3 (the word "cannot"; Build Tools verified by the script or not) | The wording is corrected (`scripts/android-sdk.sh:19-24`, changelog, spec). The decision is recorded as declined, with `apksigner.jar` pinned. PARTLY OPEN: Build Tools `aapt2` runs in the signing step unverified and with the secrets (finding 2). The emulator and system image are still version-only, and are no longer installed in the signing job (`--no-emulator`) |
| 4 (`mise.lock`; release age; a cached mise is not checked) | `mise.lock` CLOSED. Release age OPEN by its own wording ("at the next bump"). The unchecked cached mise is CLOSED for the signing job and still true for the gate; a newer action fixes it (finding 9) |
| 8 (Gradle dependency verification; the test APK's manifest) | Dependency verification CLOSED as first-use trust (finding 7); it covers the androidx.test runner and UiAutomator. The manifest note is unchanged and nothing in this phase touches it |
| also: 5 (token exported to every step) | OPEN, now also in the signing job (finding 10) |
| also: 7 (commit identity before the first tag) | OPEN, deadline now (finding 4) |

## Work order checklist

1. Manifest surface: unchanged in this phase. The release build also runs `:app:checkReleaseManifestPermissions` on the signed variant (`scripts/release-build.sh:109`).
2. Untrusted input, 3. Stored data: nothing added or changed.
4. Signing and release: no keystore, password, or alias in the tree, the Gradle files, or the rehearsal logs; inputs come only from the `YAWTA_*` variables; keystore in the runner's temporary directory, removed in an always-run step; secrets scoped to the `release` environment (no repository secret exists); no `pull_request_target`; the guard cannot be satisfied from a commit off `main`, and can be left out by a tag on such a commit (finding 1).
5. Supply chain: wrapper checksum and repositories unchanged; the version catalog did not change in this branch; downloads the script makes are checksum-verified, the ones the Android CLI makes are not (finding 2); every action is SHA-pinned; permissions are per job and minimal.
6. Hygiene: question 10.

## Implementer claims

Checked and hold: no cache in the signing job; `--locked` installs; the rehearsal used no environment and no secret; `integration_id` 15368; both dry-run outputs; the environment's and the repository's current state; "today only the owner has write access"; the alias message caveat (plausible, masked; not run).

Corrected: "the job that holds the signing secrets ... reads the alias from its secret" and "`aapt2` only reads the version back" are true, and incomplete: that `aapt2` runs with all four secrets exported (finding 2). "The actions are the ones `ci.yml` pins" is true; one of them is 20 releases behind (finding 9).

Not checked, outside this lane or not runnable read-only: every failure case in the implementer's tables, timings, the fake-`gh` runs, and the Windows keystore retry.

## Could not establish

- That role id 5 is the admin role and that the owner's account is matched by it (finding 1 gives the one-line check).
- What `can_admins_bypass` lets an administrator do (INFERRED in the spec; nothing to bypass today).
- Whether a signed build leaves a password anywhere under `.gradle/`, `app/build/`, or the Gradle user home (finding 11 gives QA the search).
- Whether Gradle's write mode records a differing checksum as `also-trust` (finding 6).
- Whether the real release run's checkout brings `origin/main` and the tag the way the rehearsal's local stand-ins did; if not, the guard fails closed with "no tag" or "no ref".
- Anything about the real key, the secrets' values, or the variable's value: not read.
