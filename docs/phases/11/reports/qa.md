# Phase 11 -- QA lane

Saved by the lead from the returned text, since the harness refused the agent its report file. Unchanged except that non-ASCII characters were replaced.


**Verdict: PASS**

All six steps passed on commit `1935b63274687f0a916e2bea786847de93c11aef`. Nothing was edited, committed, switched, or pushed.

## 1. Tree and HEAD

- `git status --porcelain` was empty before the runs and again after them.
- `HEAD` is `1935b63` on `phase-11/history-scrub`.
- `git log --oneline main..HEAD` shows two commits, `eec0411` and `1935b63`.

## 2. Redaction check

- Command: `mise run redact -- --commits main..HEAD`, exit status 0.
- Output line: `redaction-check: clean (commits: 2, file versions: 9)`.
- The "term list not configured" line did not appear.

## 3. Full gate on the second machine

- Command: `mise run check:remote > build/gate/qa-11.out 2>&1`, exit status 0. It ran once, was not piped, and took between 10 and 20 minutes.
- **Commit:** the log names `1935b63274687f0a916e2bea786847de93c11aef` when sending, on checkout, and in the final status line.
- **Script tests:** `script tests: 404 ran, 404 passed, 0 failed (30 s)`.
- **Unit tests:** `unit tests: 876 ran in 76 result files, 0 failed, 0 skipped, every test of app/src/test`.
- **Device tests:** `e2e: every instrumented test in app/src/androidTest ran and passed (20 tests)`.
- **Closing lines:**
  - `check.sh: all OK`
  - `remote-gate: commit 1935b63... status 0`
  - `check:remote: the full gate passed on the second machine for commit 1935b63...`
- No full gate was run on the development machine.

## 4. CI on pull request 20

- `gh pr checks 20`: `check  pass  8m57s`. The first call failed on a network timeout to the GitHub API; the retry answered. The run had already finished, so no watch was needed.
- The run is workflow `CI`, event `pull_request`, status `completed`, conclusion `success`, on `headSha` `1935b63274687f0a916e2bea786847de93c11aef`.
- `gh pr view 20 --json headRefOid` gives the same commit. The pull request is open and still a draft.

## 5. The four reports, read for content that must not be public

I read `audit.md` (100 lines), `security.md` (94), `code-review.md` (96), and `simplify.md` (33) in full, and ran a shape search over the directory.

- **Absolute path of a machine:** none. The path-shaped hits are the documented placeholder and pattern names: `audit.md:31`, `audit.md:39`, `audit.md:77`, `security.md:55`.
- **Host or user name:** none. The owner's account, the machine's account name, and the second machine are referred to by kind only.
- **E-mail address:** only GitHub's generic no-reply address, at `audit.md:23` and `security.md:51`.
- **Certificate digest:** none. The digest is described but never written. `security.md:75` names the repository variable that holds it; that is the name only, and it is already public in the release workflow.
- **Long hex or base64 runs, IP addresses, private domain suffixes:** none beyond abbreviated commit ids and the suffix names listed as patterns at `audit.md:42`.

One accuracy point for the fix round, not a privacy finding: several `audit.md` line numbers cited in `code-review.md` are off.

| Finding in `code-review.md` | Cites | Text is at |
|---|---|---|
| 1 | `:25`, `:73` | `:28`, `:75` |
| 4 | `:17`, `:27`, `:62` | `:20`, `:30`, `:56` |
| 5 | `:71` | `:63` |

The `audit.md` line numbers in `security.md` are correct.

## 6. ASCII check

- Grep tool, pattern `[^\x00-\x7F]`, over `docs/phases/11`: 0 matches.
- The same pattern over `SECURITY.md`, `README.md`, `docs/release.md`, and `CLAUDE.md`: 0 matches.
- A control search with the same file filter (pattern `^# `) matched all four files, so the filter did reach them.

## Not done, by instruction

- The redaction term list and its resolver were not read or run, and `scripts/redaction-check.sh` was not traced.
- No `YAWTA_*` value was printed.
- No process was stopped; the gate ended on its own.
- `build/gate/qa-11.out` and `build/gate/remote.log` stay in the ignored build directory and are not quoted here beyond the gate's own summary lines.
