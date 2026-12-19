# Phase 11 -- public-readiness audit

Saved by the lead from the returned text, since the harness refused the agent its report file. Reworded in the fix round where the review lanes asked (their reports are beside this one); the counts are as of the audit, before this phase's own branch and pull request existed.

A second public-readiness audit, run on 2026-12-18. The first audit (same day) covered `main` at `1f4c9e2`, every pull request ref, and the public text on GitHub. This one covers what came after: Phase 10 (pull request 18, merged as `9b91981`, released as v0.8.0), pull request 19 (a throwaway release rehearsal, closed without merging, branch deleted), the v0.8.0 release, the newest run of each workflow, and one issue filed on the template repository. It also re-checks the one item the first audit found in the current tree. The template repository's issue is in scope because it was filed from this work in the same window. History was not rewritten, no ref was deleted on GitHub, and nobody was contacted.

## Verdict

- **New leaks:** none.
- **Private values found:** none in the 31 new commits, their 128 file versions, file names, messages, and author and committer lines, in the 3 commits only pull request 19's ref holds, in the text of pull requests 18 and 19, in the v0.8.0 release, in the 4 newest workflow logs, or in the template issue.
- **The item the first audit found:** fixed at `HEAD`, still in history under a release tag.

## What was scanned

| # | Scope | How | Count | Result |
|---|---|---|---|---|
| 1 | Every commit `1f4c9e2..9b91981`: messages, every file version the range brings, file names, identities | `mise run redact -- --commits 1f4c9e2..9b91981` | 31 commits, 128 file versions | `redaction-check: clean (commits: 31, file versions: 128)`. The counts match `git rev-list --objects 1f4c9e2..9b91981` piped to `git cat-file --batch-check` (31 commits, 128 blobs). |
| 2 | The same range, by shape | every file version written out with `git cat-file blob`; messages with `git log --format=%B`; the file names of all 31 trees with `git ls-tree -r --name-only`; then ripgrep with the patterns under "Shape scan" | 128 file versions, 31 messages, 31 trees | No private value. Hits were documented placeholders and public values only (see "Not a leak"). All 128 file versions are text; the range adds no binary. |
| 3 | Refs on GitHub | `git ls-remote origin` | 33 refs: `HEAD`, 3 branches, 10 tags, 19 pull request heads | No new branch. The Phase 10 branch and the rehearsal branch are deleted. v0.8.0 is a lightweight tag on `9b91981`. |
| 4 | Pull request 18's ref | `git fetch --no-tags origin '+refs/pull/18/head:refs/remotes/pull/18'`, then `git merge-base --is-ancestor` | 1 ref | Its head (`f5286d3`) is an ancestor of `main`, so rows 1-2 cover it. |
| 5 | Pull request 19's ref | the same fetch for 19, then `mise run redact -- --commits origin/main..pull/19`, plus the shape scan | 3 commits, 3 file versions (one throwaway workflow, three versions) | `redaction-check: clean (commits: 3, file versions: 3)`. Shapes clean. The workflow makes a key for the run on the runner and uses no secret. |
| 6 | Author and committer addresses | `git log --format='%ae%n%ce'`, domain count | 68 lines (range 62, pull request 19 6) | 67 are the owner's GitHub no-reply address; 1 is `noreply@github.com`, GitHub as committer of its merge. No other address. |
| 7 | Author and committer names | `git log --format='%an%n%cn'` to a file, then `mise run redact -- --message-file` | 68 lines | Not on the term list, and public by design: the same names as on every earlier commit. This row proves nothing more than that (`--message-file` is the check's mode for one text file). |
| 8 | Text of pull requests 18 and 19: title, body, conversation comments, reviews, review comments | `gh api repos/InfiniteRoomLabs/yawta/pulls/<n>`, `.../issues/<n>/comments`, `.../pulls/<n>/comments`, `.../pulls/<n>/reviews`, each to a file, then `--message-file` and the shape scan | 2 titles and bodies, 1 comment, 0 reviews, 0 review comments | clean |
| 9 | Force pushes on pull request branches | `gh api .../issues/<n>/timeline` | 30 and 32 commit events | No force push on either branch, so neither left an orphaned commit behind. Every commit of pull request 18 is on `main`; pull request 19 adds the 3 commits of row 5. |
| 10 | The v0.8.0 release | `gh api .../releases/tags/v0.8.0` to a file, then `--message-file` and the shape scan; `gh release download v0.8.0 -p '*.sha256'` | 1 set of notes, 2 asset names | Clean. It is published, immutable, and the latest. The checksum file's digest equals GitHub's own digest of the APK. |
| 11 | Newest run of each workflow (Release, CI, Dependency metadata, Release rehearsal) | `gh run view <id> --log` to a file, then `--message-file` and the shape scan | 4 logs, 4657 lines | Terms clean. The only home paths are the runner's own (472 lines). No address, no IP (one version string has the shape of one), no token or key. The four signing secrets show as `***`. The certificate digest is printed twice in one step, in two spellings (see "Not a leak"). |
| 12 | Template repository issue 2 | `gh api repos/InfiniteRoomLabs/template-repo/issues/2` (and its comments), then `--message-file` and the shape scan | 1 title and body, 0 comments | clean |
| 13 | Other GitHub surfaces | `gh api` on commit comments, issues, the repository, and secret-scanning alerts | -- | 0 commit comments, 0 issues that are not pull requests, 19 pull requests, 0 forks, 0 secret-scanning alerts (open or resolved). Description unchanged, no topics, no homepage. |
| 14 | The known item at `HEAD` | `git grep -I -o -i -E '<home-path shapes>' HEAD`, and a read of the report's current text | whole `HEAD` tree | The report no longer holds an absolute path. The whole tree has 2 home-path shapes, both the documented placeholder `C:/Users/...`. |

In all, `--message-file` ran on 18 files (the GitHub text, the 4 logs, the range's and pull request 19's messages, and the fixed report). Each printed `redaction-check: clean`.

## Shape scan

These are ripgrep patterns. Each was first shown to match a made-up value in a control file; the number of control lines it matched is in brackets.

- **Absolute home paths:** Windows drive paths, escaped JSON paths, the MSYS `/c/Users/` form, `/home/`, `/root/`, and macOS `/Users/` [7 of 7].
- **E-mail addresses** [1].
- **Private and carrier-grade IPv4 ranges** [4 of 4], and IPv6 unique-local addresses [1].
- **Private domain suffixes:** `.local`, `.lan`, `.internal`, `.ts.net`, `.home.arpa` [4 of 4]. Also the owner's private domain and the words for private infrastructure [3 of 3].
- **Tokens and keys:** GitHub token and fine-grained token, AWS, Google, Slack, Anthropic-style and GitLab tokens, JWTs, PEM private-key headers, Tailscale keys, and colon-separated certificate fingerprints [11 of 11].
- **Values assigned to `password`, `secret`, `token` or `api_key`** [1].
- **Long hex and base64 runs** [2].
- **Windows default host names** [1].
- **Sensitive file names:** keystores, `.env`, `fnox.toml`, `mise.local.toml`, `local.properties`, ssh keys, and the issue tracker's private configuration files [10 of 10].
- **Needles, counted and never displayed:** this machine's account name, the owner's surname, the owner's personal e-mail address, and the owner's GitHub account. Each was shown to fire on a real copy of that value. Those control files were deleted afterwards.

## How sure each "clean" is

- **Term-list check, `--commits`:** shown to work with the live list on this machine. A range already known from the first audit to hold a term ended `not clean` with term findings and identity refusals (exit 1). The commit and file-version counts in rows 1 and 5 match git's own.
- **Term-list check, `--message-file`:** a file holding a value known to be on the list ended `not clean`, naming the term's number (exit 1). The term list was also shown not to hold some values of the kinds found earlier; for those, only the shape scan and the needles stand.
- **Identity:** the check's guard passed the range, and the domain count in row 6 accounts for every one of the 68 address lines.
- **Shape scan:** every pattern matched its made-up control in the same run that searched the corpus. Every hit in the corpus was read, and each was a documented placeholder, a public value, or an identifier.
- **GitHub text:** rests on `gh api --paginate`. The counts agree with the repository (19 pull requests, 19 pull request refs).

## What a scan of this kind cannot see

- **Values that are on no list and have no shape.** A "clean" line from the repository's check means "none of the configured terms". The term list is configuration outside the repository, and its completeness cannot be checked here (reading it is not allowed). A private value with no recognizable shape (a name, a place, a number) is visible only if it is on that list.
- **Commits GitHub keeps outside the branches in this window.** Commits that no ref reaches could not be enumerated for this window. The pull request timelines (no force push) and `git ls-remote` stand in for it. A branch pushed and deleted without a pull request would not be seen.
- **Copies outside the API:** cached commit and compare pages, the Activity view, search indexes, and third-party archives. The repository has 0 forks.
- **Host names.** None was a needle, and the shape scan knows only default names; a chosen host name has no shape.
- **Only part of the workflow output.** Of the runs since the first audit, 4 were read: the newest of each workflow. Check-run annotations were not read. No artifact was downloaded. The v0.8.0 APK was not unpacked. It was built on a GitHub runner from the scanned commit `9b91981`, its checksum file matches GitHub's own digest, and the first audit's scans of the earlier APKs were clean.
- **Machines and clones outside GitHub:** local-only branches and the second machine's clone were not inspected.

## Findings, by kind

**New since the first audit:** none.

**Re-checked:** one absolute path of a development machine in a committed report. It is fixed at `HEAD`. The earlier version is still in history under a release tag and cannot be rewritten (spec R-12).

**Not a leak (public by design):**
- The owner's display name in author and committer lines, as on every commit.
- The owner's GitHub account inside the no-reply addresses that the identity guard requires.
- The signing certificate's digest, printed in the Release log. It is a repository variable, not a secret, and it is in every APK anyway. `docs/release.md` now says so.
- Generic words in `CLAUDE.md` for where the private issue tracker runs. There is no host name or address.
- Placeholder values in tests and docs: `example.invalid`, `<id>+<login>`, `C:/Users/...`, loopback addresses, and a test token named "not a token".

## What is the owner's to accept or take to GitHub Support

These are the same kinds as the first audit; this run found nothing new.

- **Copies of earlier commits that GitHub keeps outside the branches.** The first audit found private details of two kinds in some of them. Only GitHub Support can remove such copies.
- **The earlier version of the report under a release tag.** It is the owner's to accept, since history is not rewritten once a release tag exists.
- **Adding the private values the shape scan only partly covers to the owner's term list.** This is configuration outside the repository.
- **Publishing the certificate digest somewhere lasting**, as the verification anchor.
- **Community files and settings:** CONTRIBUTING, a code of conduct, issue and pull request templates, and the unused wiki and Projects. These need a decision or a GitHub setting, so they were left alone.

## Doc corrections made (committed with this report)

These come from the first audit's list. Each sentence was checked against the code and the repository before it was changed.

1. **`SECURITY.md`** said secrets are injected with `fnox exec` from a gitignored `fnox.toml`. In fact the release workflow reads the signing secrets from the repository's `release` environment, which only a `v*` tag can deploy to. The local signed build that would use `fnox` is not set up yet (`docs/release.md`, "Local signed builds"), and the repository holds no `fnox.toml`. The sentence now says both.
2. **`docs/release.md`, "Without a clone"** said a reader without repository access cannot check who signed the APK. But the certificate digest is a variable, so every Release run's `build` job lists it unmasked in the environment of the step that builds the APK. The repository keeps run logs for 90 days. The paragraph now says the digest is readable there while a log is kept, and that the gap opens once none is.
3. **`CLAUDE.md`, the identity-guard gotcha** called the two commits the guard refuses "of the first planning day". They are the two draft-spec commits of 2026-12-04 and 2026-12-07, made before the planning session of 2026-12-09, and the sentence now says so.
4. **`README.md`, the list of what the redaction check does not read** left out the names in author and committer lines. The check reads only their addresses (`scripts/redaction-check.sh` collects `%ae|%ce` and keeps only the address from `git var`). The names are now on the list.

Each edited file is ASCII and ran `redaction-check: clean` through `--message-file`.

**Checked and not changed:** `docs/progress.md`'s sentence that the 2026-12-10 rewrite changed no tree, message, or date is true.