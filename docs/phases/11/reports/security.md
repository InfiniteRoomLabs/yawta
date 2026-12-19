# Phase 11 -- security lane

Saved by the lead from the returned text, since the harness refused the agent its report file. Unchanged except that non-ASCII characters were replaced.


**Verdict: PASS.** No blocking finding; six advisories, three of them rewordings worth one fix commit before the report reaches `main`.

Scope read: commit `eec0411` (six files), `docs/phases/11/reports/audit.md`, the four changed doc sentences, the commit message, pull request 20's title and text, and both private audit texts. Nothing was changed, fetched into the clone, or created on GitHub. The term list, its resolver, and the redaction check were not touched.

## 1. Does the public text give away where a private detail sits?

The commit message, pull request 20's title and text, the new `MT-001` results line, and the four changed doc sentences give away nothing. The report holds no id, ref, file name, or address of a private detail. Three groups of sentences narrow a search, and each mostly repeats what `main` already says.

**1. ADVISORY -- `docs/phases/11/reports/audit.md:6`, `:12`, `:31`, `:70`, `:84`: the known item is bracketed more tightly than it needs to be.**
- Quotes:
  - `:70` "one absolute path of a development machine in a committed report. It is fixed at `HEAD`. The earlier version is still in history under a release tag".
  - `:6` says the first audit found it at `HEAD` of the commit it covered.
  - `:31` says "the account-name check on the report's current text".
- What a reader can do: the kind of file, the tag, and the window between the two audits together reduce the search to one short diff. Row 14 also says the path holds an account name.
- Redundancy: mostly redundant. A lesson in `GOAL.md`, already on `main`, says an agent's report held an absolute path of the development machine, that the name was not a term, and that a release tag made it permanent. The report adds only the window and the words "account-name check".
- Severity is low: the value is found by any home-path scan of public history, with or without this report.
- Suggested fix:
  - Drop "the account-name check on" from `:31`.
  - In `:6`, write "the one item the first audit found" without "at `HEAD`".

**2. ADVISORY -- `audit.md:48`: the needle sentence confirms that four values can be fetched from public history.**
- Quote: "Each was shown to fire on a real copy of that value taken from public history."
- What a reader can do: learn that the machine's account name and the owner's personal e-mail address are retrievable from public git data, not only that they were searched for.
- Redundancy: redundant in kind. An earlier committed security report and the status doc on `main` already say that early commits carried a consumer-mail address and that old copies of them still resolve on GitHub.
- Suggested fix: end the sentence at "a real copy of that value".

**3. ADVISORY -- `audit.md:61`, `:83`, `:100`: the mechanics of commits kept outside the branches.**
- Quotes:
  - `:61` "commits that GitHub serves by id but no ref reaches could not be listed for this window the way the first audit listed them", after naming the events feed as the source.
  - `:83` "The first audit found private details of two kinds in some of them."
  - `:100` "All 23 commits that rewrite replaced have the same tree and message as their rewritten copies."
- What a reader can do: learn that the events feed yields ids of unreachable commits, that some hold private details, and that the pre-rewrite copies can still be fetched for comparison.
- Redundancy: the status doc and the spec on `main` already say the old commits stay on GitHub through pull request records, and why the rewrite was made. New here is the class "served by id, reached by no ref" and the feed as the way to list it.
- No new value is exposed: per the private notes, that class carries the same kind of detail as the copies already pointed at.
- Suggested fix: in `:61`, write "commits that no ref reaches could not be enumerated for this window" and leave out the feed and "the way the first audit listed them".

`eec0411` is already pushed, and pull request 20's head ref keeps it. A rewording therefore changes what `main` shows, not what can be fetched.

## 2. Controls and the list of what the scan cannot see

Spot-checks, all in agreement with the report:

| Claim | My check | Result |
|---|---|---|
| Row 1: 31 commits, 128 file versions | `git rev-list` over `1f4c9e2..9b91981`, object types counted | 31 commits, 128 blobs |
| Row 6: 62 address lines in the range | domain count only | 61 GitHub no-reply, 1 `noreply@github.com`, 2 distinct addresses |
| Row 6: pull request 19's commits | commits read through the API, domains only | all GitHub no-reply |
| Row 3: refs and deleted branches | `git ls-remote origin`, branch list | 10 tags; no Phase 10 or rehearsal branch; pull request 19 closed unmerged; v0.8.0 lightweight on `9b91981` |
| Row 11: digest printed once | match count in the newest Release log, value not printed | 1 line, `build` job, the APK build step |
| Row 14: home-path shapes at `HEAD` | `git grep` by shape, values masked | only the `C:/Users/...` placeholder outside the report |

The ref count is 36 now instead of 33; the extra three are this phase's branch and pull request 20's two refs. The report's own text adds three more shape hits at `:31`, `:39`, and `:77`, all placeholders or pattern names.

**4. ADVISORY -- `audit.md:24`, `:53`, `:60`: one "clean" has no control that could fire, and one known gap is not stated.**
- Row 7 calls the author and committer names "clean" through `--message-file`. The first audit's control showed the display names pass that check as clean, so this result proves nothing either way. The line is harmless (the names are public by design, `:73`), but it should read "not on the term list; public by design".
- `:53` gives the positive control for `--message-file`. It leaves out that this run's controls passed two real private values of the kinds found before as clean (private notes). `:60` and `:85` only hint at it.
- Suggested fix, by kind only: "the term list was shown not to hold some values of the kinds found earlier; for those, only the shape scan and the needles stand."

**5. ADVISORY -- `audit.md:58-64`: three things missing from the "cannot see" list.**
- Host names: none was a needle, and the shape scan knows only Windows default names. A chosen host name has no shape.
- Check-run annotations and outputs: the first audit read them; this one does not say.
- `:89` and `:98` still say the doc corrections are "uncommitted"; they are in `eec0411`.

Otherwise the list is honest: 4 of 23 runs, no artifact, the APK not unpacked, the events feed behind, a branch pushed and deleted without a pull request, other clones.

## 3. `docs/release.md:95`, the digest in the Release log

Not a risk to advertise, and true as far as I could check.
- **Risk:** the digest is in every published APK, so the sentence reveals nothing new. The four signing secrets are environment secrets and show masked.
- **A variable, listed in the build step:** `.github/workflows/release.yml:138` passes `vars.YAWTA_CERT_SHA256` into the step at `:131`.
- **90 days:** the repository's retention setting answers 90, which is also the maximum.
- **"Anyone signed in":** without credentials, the log download and the variable endpoint are both refused. Access from a second signed-in account was not tested; that half rests on GitHub's rules for public repositories.

**6. ADVISORY -- `docs/release.md:95`: two small overstatements.**
- "every Release run" should be "every Release run that reaches the build step"; a run stopped by the guard or the gate has no such line.
- A log is not an independent anchor: it lives in the same repository as the release, and an admin can delete it before 90 days. The paragraph's last sentences already say a lasting publication is the real fix, so this is wording only.

## 4. `SECURITY.md:5`

True as checked, and it does not promise too much.
- The `release` environment has one deployment policy, a tag pattern `v*`.
- It holds 4 secrets; the repository level holds 0 Actions secrets.
- `release.yml:110` binds the `build` job to that environment.
- Dependabot and Codespaces secrets were not checked.

One wording note, no finding number: "Secrets never live in this repository" is followed by "the repository's `release` environment". "Never live in this repository's files" would remove the apparent contradiction.

The `CLAUDE.md:216` sentence adds two dates for commits whose addresses are a vendor's generic no-reply ones, which is not private. The `README.md:70` sentence states a limit of the check about names that are public by design.

