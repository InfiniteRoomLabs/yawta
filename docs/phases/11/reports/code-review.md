# Phase 11 -- code-review lane

Saved by the lead from the returned text, since the harness refused the agent its report file. Unchanged except that non-ASCII characters were replaced.


**Verdict: APPROVE.** No changed sentence is untrue in a way that misleads a reader into harm. Seven advisories follow; 1 to 3 are worth the one fix commit, and the last section lists what the ship notes must still change.

Reviewed: commit `eec0411` on `main` at `9b91981`. Read-only: nothing was run through the gate, the redaction check, or its resolver.

## What was checked and holds

- **`SECURITY.md:5`** is true.
  - `.github/workflows/release.yml:110` puts the `build` job in `environment: release`, and lines 134-137 read the four signing values from `secrets.*`.
  - The environment's deployment policy on GitHub is `tag v*` and nothing else, with `can_admins_bypass` false.
  - No `fnox.toml` is tracked, none is in the working tree, and `.gitignore:28` ignores it.
  - `docs/release.md:62-64` says the local signed build is not set up yet.
- **`docs/release.md:95`** is true on all three points.
  - In the newest Release run (v0.8.0), the `build` job's step "Build, verify, and name the signed APK" lists the four secrets as `***` and the certificate variable unmasked in its environment.
  - The oldest Release run (v0.1.0) holds it too. All ten Release runs succeeded, so "every Release run" holds today.
  - The repository's artifact and log retention is 90 days (the API's answer: 90, maximum 90).
  - "Anyone signed in to GitHub can read that log" holds: GitHub's documentation asks for read access to the repository, which a public repository gives every account, and a signed-out visitor is asked to sign in. I did not re-fetch the documentation page in this run.
- **`CLAUDE.md:216`** dates are right.
  - Reproducing the guard's rule over all of `origin/main` with `git log` refuses exactly two commits: `d7a4759` (2026-12-04) and `f948fae` (2026-12-07), both `docs(spec)` draft commits.
  - The planning commit `e425794` is of 2026-12-09, as `CLAUDE.md:9` and `GOAL.md:5` say.
  - Every later commit passes the identity rule. The term half of "clean for every later range" was not run.
- **`README.md:70`** is true.
  - `scripts/redaction-check.sh:212` collects only `%H|%ae|%ce`, and lines 229-232 cut the `git var` identities down to the address.
  - `emit` (lines 263-270) scans `%B` only and says in its comment that author, committer, and tagger lines are left out.
- **`audit.md` counts agree with git.**
  - `git rev-list --count 1f4c9e2..9b91981` is 31, and `rev-list --objects` gives 31 commits and 128 blobs.
  - The range has 62 address lines (61 no-reply, 1 GitHub's merge committer), and pull request 19's ref adds 3 commits, so 68 lines.
  - Pull request 18's head `f5286d3` is an ancestor of `main`.
  - v0.8.0 is a lightweight tag on `9b91981`; the release is immutable with two assets.
  - The repository is public with 0 forks.
- **`MT-001-update-keeps-data.results:3`** follows the format and the release rules.
  - It has the same keys in the same order as lines 1-2, and one trailing line feed.
  - `runner=script` is correct under the MT-001 release rules in `TESTING.md` (a script line is a rehearsal and never stands in for the phone run).
  - Its timestamp is 80 seconds after the release's publication time and before the commit, and `from=0.7.2 to=0.8.0` follows line 2.

## Findings

1. **ADVISORY -- `docs/phases/11/reports/audit.md:25` and `:73`: "printed once" is an undercount.**
   - The newest Release log holds the certificate digest on two lines of the same step: the environment listing (colon-separated) and the verify script's own `certificate SHA-256:` line (plain hex).
   - The audit says "printed once" in both places.
   - Nothing leaks, since the value is public by design. Suggested wording: "printed twice in one step, in two spellings".
   - `docs/release.md:95` could name the second line too; it is the easier one to compare with `apksigner`'s output.

2. **ADVISORY -- `docs/phases/11/reports/audit.md:89`: the heading "Doc corrections made (uncommitted)" is untrue once committed.**
   - The four corrections are in the same commit as the report.
   - Drop "(uncommitted)", or say "committed with this report".

3. **ADVISORY -- `CLAUDE.md:216` against `docs/progress.md:12`: the two files disagree after the correction.**
   - `docs/progress.md:12` still calls them "the two commits of the first planning day", the wording this phase corrected in `CLAUDE.md`.
   - The same line describes their address as "a no-reply address of the tool's maker", while `CLAUDE.md:216` keeps "neither GitHub's nor a placeholder".
   - All four address lines are one tool vendor's no-reply address, which a reader may well call a placeholder.
   - Suggested for `CLAUDE.md`: "whose author and committer address is a tool vendor's no-reply address, not a GitHub one". Fix the date wording in `docs/progress.md:12`.

4. **ADVISORY -- `docs/phases/11/reports/audit.md:17`, `:27`, `:62`: the counts are true only as of the audit.**
   - The audit gives 33 refs, 3 branches, and 19 pull requests and pull request heads.
   - `git ls-remote origin` now gives 36 refs: `HEAD`, 4 branches, 10 tags, 20 pull request heads, and 1 merge ref, because this phase pushed its branch and opened pull request 20.
   - One clause, "before this phase's own branch and pull request", keeps a later reader from seeing a mismatch.

5. **ADVISORY -- `docs/phases/11/reports/audit.md:71`: "4 of the 23 runs since the first audit" could not be confirmed.**
   - 42 runs were created between the commit time of `1f4c9e2` and this phase's push.
   - 23 fits only if the first audit ended at about 21:30 UTC, and the report gives no time for it.
   - Give the time the count starts from, or drop the number.

6. **ADVISORY -- `docs/release.md:95`: "every Release run" is slightly strong.**
   - A run whose `guard` or `gate` job fails never reaches `build`, so it logs no digest.
   - "Every Release run that reaches the `build` job" is exact.

7. **ADVISORY -- `README.md:70`: the list of what the check does not read still leaves out the tagger line.**
   - For an annotated tag, the check reads neither the tagger's name nor address (`scripts/redaction-check.sh:267` strips the header, and the identity guard reads commits only).
   - Relevance is low: the release tags are lightweight.

## What the ship notes must still change

**`GOAL.md`**
- Row 10 of the Retarget table (line 157) still says "the Phase 11 premise check records the merge commit": record `9b91981`.
- Strike row 11 as shipped with pull request 20.
- Add Phase 11 to "Shipped so far" (line 5).
- Replace the `## Goal` block with the park block, and mark `## Blocked on user` to match.
- The Self-advance bullet "Next approved phase after Phase 10: Phase 11" (line 41) is stale after this phase.

**`docs/progress.md`**
- Ledger row 11 (line 65) says "not started": it needs shipped, the date, pull request 20, and the report path.
- The current-state bullet "The Phase 11 audit ran on 2026-12-18 ahead of Phase 10's merge ... three items wait on the owner" describes only the first audit. It needs the second audit: no new finding, four sentences corrected, what still waits on the owner.
- Line 12 needs the fix in finding 3.
- Update the "Last updated" date, and the next action to "roadmap exhausted, parked".
- The MT-001 sentence "run for v0.7.0 to v0.7.1" can add 0.7.1 to 0.7.2 and 0.7.2 to 0.8.0.

**`CHANGELOG.md`**
- `[Unreleased]` is empty. The phase changes three reader-facing documents (`SECURITY.md`, `docs/release.md`, `README.md`) and adds the audit report.
- An entry under `[Unreleased]` (Changed or Fixed) is true and rides with the next release, as the goal block says. No tag is cut, so the release guard's empty-`[Unreleased]` rule is not in play.

CI's `check` on `eec0411` was still in progress when this report was written.
