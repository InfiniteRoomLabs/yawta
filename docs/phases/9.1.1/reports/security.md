# Phase 9.1.1 (faster-gate): security lane report

Saved by the lead from the returned text, since the harness refused the agent its report file. Unchanged except that non-ASCII characters were replaced.


**Verdict: BLOCK.** 2 BLOCKING, 8 ADVISORY. Both blocking findings are in the lead's 2026-12-17 work (`afc4b7e`, `3825b28`), not in the phase diff, and both fixes are small. The phase's own work (gate, `check:remote`, `kpi`) has no blocking finding.

Reviewed: `git diff ad2b2e3..HEAD` at `eaabc4f`, commits `afc4b7e` and `3825b28`, both workflows, the `main` ruleset, and each script's tests. Read-only: git, grep, and file reads only. I did not read, run, or trace the resolver, and did not open `mise.local.toml`, `fnox.toml`, or any ssh or credentials file. No private value appears below.

## Answers

### A. The gate as a control

- **A whole gate, CI, and the release gate cannot pass without running the unit tests.**
  - One unexported variable, `gate_full`, decides where they run. `gate_drive` sets it to 0 on entry and to 1 only for `all` (`scripts/lib/gate.sh:42`, `:55`); `run_test` reads it (`scripts/check.sh:224-227`).
  - The environment cannot preset it. Only the gated commit's own code can change it, which was already true.
  - In a whole gate, `cover` deletes the old results (`check.sh:257`) and runs `:app:testDebugUnitTest --rerun` (`check.sh:264-269`). It then requires an executed `> Task` line and fresh results with at least one test and no failure (`check.sh:279-283`, `gate.sh:89-114`, `:153-163`).
- **Properties and the environment cannot weaken it.**
  - On the command line, `-Pyawta.coverage=true`, `--warning-mode`, `--dependency-verification strict`, and `--console=plain` outrank every `gradle.properties` and `ORG_GRADLE_PROJECT_*` value.
  - `yawta.coverage=true` from outside applies Kover to the other steps, whose deprecation then turns them red. `false` loses to the command line in `cover`.
  - `yawta.testForks` (`app/build.gradle.kts:294`) only sets the number of processes; 0, a negative, or a non-number fails the build.
  - A user-home `org.gradle.logging.level=quiet|warn` hides deprecation lines from the `cover` grep (`check.sh:271-277`), but also hides `> Task`, so `gate_unit_task_ran` fails the step: fail-closed.
  - Gradle init scripts, `JAVA_TOOL_OPTIONS`, and a `[tasks.check]` in `mise.local.toml` remain machine trust: unchanged for CI, new exposure on the second machine (finding 8).
- **`--no-e2e` never exits 0, and CI cannot reach it.**
  - A passing run exits 3 (`gate.sh:79-80`); a failing step exits with its own status; the EXIT trap only prints (`gate.sh:16-23`, `:52`). Only an `exit 0` inside a step could end it with 0, and there is none (finding 10 hardens this).
  - An inherited `usage_no_e2e=true` gives a not-full run, exit 3.
  - `ci.yml:83` is exactly `mise run check`, `release.yml:77-83` reuses `ci.yml`, `gate.sh:48-51` refuses the flag where `CI` or `GITHUB_ACTIONS` is set, and `cases/gate.sh:141-159` reads every workflow.
- **What remains:** the step needs only one test, not 808 (`gate.sh:109`, finding 10). A full gate runs the unit tests only with the Kover agent attached (functional, not security). An inherited `usage_step` (`check.sh:9`, older than this phase) may turn `mise run check` into one step ending 0 (QA item 4).

### B. The remote gate

- **A hostile or broken second machine can make the lead believe anything.**
  - The far side writes the whole stream. It can print the verdict line for the sent commit and `check.sh: all OK` and end ssh with 0; `check-remote.sh:84-107` only parses text.
  - A hostile commit can do the same on an honest machine through its own `check.sh`.
  - A broken machine adds its ignored state: the clone's `mise.local.toml` (a `[tasks.check]` there replaces the gate; `[env]` and `[tools]` override the pins), `local.properties`, its Gradle user home, its mise version.
  - The checks catch only a wrong commit, a single-step run, or a cut-off log.
- **Acceptable as a speed tool for the lead's own commits.** A merge cannot rest on it: `.github/rulesets/main.json:5` has `bypass_actors: []` and the ruleset requires a strict `check` from integration 15368. What remains is that QA's and the lead's "green" statements rest on the machine's word: a false pass costs one red CI run, a false red costs time.
- **What it runs there, and with what input:**
  - The only ssh command is `bash -s` (`check-remote.sh:78-79`); the script is HEAD's `remote-gate.sh`, since the tree is clean.
  - The header holds three `%q`-quoted values after the allow-lists (`check-remote.sh:42-47`, `:67`): the host cannot start with a dash, the directory allows only `[A-Za-z0-9_./-]`, plus a hex commit id and a byte count.
  - The bundle is data: verified, fetched into `FETCH_HEAD` only, compared with the sent commit, checked out detached (`remote-gate.sh:128-144`).
  - The branch name is never sent, and the commit message is never put into a command. No injection path.
- **A hostile repository state runs everything.** The gate is the commit's code (`remote-gate.sh:153`), run as the remote user on a persistent machine inside the private network (`CLAUDE.md:211`). Nothing resets that machine, so one hostile run can fake every later verdict (finding 6).
- **What it keeps:** all of HEAD's history, `FETCH_HEAD`, a reflog entry, the checkout, and its build outputs. The bundle is deleted (`remote-gate.sh:106`) unless the shell is killed with SIGKILL. No credential is sent.
- **The lead's environment:** none of it is in the stream (`mise.local.toml` and `fnox.toml` are gitignored). The ssh config's `SendEnv` and agent or port forwarding are not overridden, and ssh's own error lines name the host despite `check-remote.sh:10` (finding 7).
- **Recommendation:** keep it for the lead's own commits only, and apply findings 6, 7, and 8.

### C. `kpi.sh`

- **No SQL injection.** It sends four fixed SELECTs with literal arguments (`kpi.sh:58-92`). `--phase` goes only to `awk -v` (`:154`). `bd_select` refuses anything not starting with `SELECT ` or containing `;` (`:42-44`).
- **No issue text in the output:** only labels, status, days, and counts; ids are never printed. A label with a comma mis-splits the CSV, giving wrong numbers but executing nothing (`cases/kpi.sh:130`).
- **No repository file is written** (`cases/kpi.sh:69`). bd's runtime files are gitignored (`.gitignore:68-82`).
- **CI never runs it.** The tests use a fake `bd`; the guard stops a script whose shell finds a real one; `BEADS_*` and `BD_*` are unset.
- **One leak path:** bd's error text is repeated (finding 9).

### D. The git hooks

- **The trigger is wider than the docs say.** `core.hooksPath=scripts/hooks` (`hooks-install.sh:31`, `:56`; set in this clone) is inside the work tree, and git looks each hook up there by name when it runs it. So the checked-out branch supplies every hook name, not just the four installed:
  - `post-checkout` runs after `checkout`, `switch`, `gh pr checkout`, and `worktree add`, with the new branch's file;
  - `reference-transaction` runs on every ref update, `git fetch` included;
  - also `post-merge`, `post-rewrite`, `post-commit`, `post-index-change`, `pre-auto-gc`, `pre-rebase`.
  - On Linux the branch sets the executable mode itself; on Windows git does not need it.
- **Concretely:** an outside PR adds `scripts/hooks/post-checkout`, and `gh pr checkout <n>` runs it with the maintainer's login before anyone reads the diff. From there it can:
  - use the gh login (the admin role is used from this machine, `CLAUDE.md:32`);
  - use the ssh keys and agent;
  - run the resolver that `REDACTION_TERMS_RESOLVER` names;
  - reach the signing secrets through `fnox.toml` when the vault session is open;
  - reach the issue database;
  - stay, by writing `core.hooksPath` or `core.fsmonitor` into `.git/config`.
- **Compared with `mise run check` on that branch:** same power, but deliberate. Branch code already runs implicitly through any `mise` command (the branch's `mise.toml`), an IDE's Gradle sync, and Claude Code's `.claude/settings.json` and `.mcp.json`. The hooks added checkout, fetch, and status as triggers.
- **Decision:** do not build the `origin/main` check; it would still start under the branch's `mise.toml`, and committing on an unread branch is already forbidden. Build the smaller thing: copies of the five files under the git directory (finding 1). `CLAUDE.md:213` and `hooks-install.sh:16-17` say copies would change nothing; that is wrong for every hook name except the installed four.

### E. The redaction check as a control

- **Ways it exits 0 without reading:**
  - Resolver variable unset (`redaction-check.sh:70-73`): intended and documented.
  - Variable set but the file gone (`:70`): finding 2.
  - Resolver prints nothing (`:76-79`): finding 2.
  - A partial term list cannot be noticed: finding 2.
  - A term with an empty search part is skipped (`:229-230`): finding 2.
  - Hooks not installed, `--no-verify`, or a `-c core.hooksPath` override: documented.
  - Compressed, image, UTF-16, encoded, or split text cannot be seen. Not documented (finding 4); today 5 binaries are tracked and there are no screenshots.
- **What it does not read:**
  - Deliberately: author, committer, and tagger lines (`:188-194`, test `cases/redaction-check.sh:268`). Stated in the script, not in `CLAUDE.md:39` (findings 3, 4).
  - Not deliberately: a push's ref names (`:173`; finding 4).
  - Out of reach of any hook: the PR title and body and the merge commit GitHub writes from them, release text edited on GitHub, issue comments, `gh api`, the web UI.
- **Where a term can surface:**
  - Never printed directly, only its number (`:288`, `:296`). A finding line prints the path, which can itself hold a term (`:288`); inherited xtrace would print every term (finding 5).
  - Process list: each term is a `grep` argument (`:235`, `:237`; finding 5, low).
  - Temporary files: terms are never written; `$work` is 0700 and removed by the EXIT trap (`:97-101`). Fine.
  - CI: no resolver there, and the tests use a made-up one. Fine.
  - The refs file (`scripts/hooks/redact-hook:32-38`) holds only ref names and ids, is removed on exit, and is never tracked. Fine.
- **What each operation skips:**
  - `--no-verify` skips every hook of that commit, merge, or push.
  - `rebase`, `cherry-pick`, `am`, a fast-forward merge, and `pull --rebase` run no commit hook; their commits are read at push.
  - `commit --amend`: pre-commit reads only the change against the replaced commit; the whole commit is read at push.
  - `push --force` is read in full, but cannot unpublish: the old commits stay fetchable by id.
  - A tag push reads the annotated tag's message (without the tagger line) and new commits; the tag name is not read.
  - A push to a second remote reads against that remote's tracking refs (full history if it was never fetched); ref names are not read.

### F. The identity guard

- **Realistic: yes.** This machine's global git email is not a GitHub no-reply address and differs from this clone's identity (compared without printing). A new clone here (including the throwaway clone recommended for outside PRs), a clone on another machine, or an agent's fresh clone would commit with it. Nothing refuses it (`hooks-install.sh:67-69` only prints a note), and history cannot be rewritten after a tag (R-12).
- **Already in history:** an address that is not a no-reply one appears in two commits of 2026-12-04, under 8 release tags. It was accepted at Phase 3 advisory 4. The implementer dropped the `progress.md` bullet recording that (`docs/phases/9.1.1/reports/implementer.md:106`); file the decision as an issue.
- **Should a hook refuse it: yes** (finding 3).

### G. What a public reader should not see

- Nothing found in the phase diff, the 13 phase commit messages, or `afc4b7e` and `3825b28`. I pattern-scanned added lines for home and user paths, IPv4 addresses, tailnet, homelab, and internal domains, email addresses, the account name, and vault terms.
- The machines appear only by kind (OS, threads, memory, login shell), and the fixtures use made-up names.
- The scan against the real term list is QA item 6.

## Findings

**1. BLOCKING: the hooks directory is part of the checked-out tree, so checking out a branch runs its hooks.**
- Where: `scripts/hooks-install.sh:31`, `:56`, `:12-17`, `:59`; `CLAUDE.md:213`; `mise.toml:63`.
- Evidence: section D.
- Fix:
  - `mise run hooks` writes the five files from `git show HEAD:scripts/hooks/<name>` (refusing a dirty `scripts/hooks`) into `$(git rev-parse --git-common-dir)/hooks/` with mode 0755 and unsets `core.hooksPath`. The copies still start `mise run redact`.
  - `--check` fails when a copy differs from HEAD's file. The note at `redaction-check.sh:88` checks for the copies instead of the setting.
  - Add a script test: a branch adding `scripts/hooks/post-checkout` and `scripts/hooks/reference-transaction` runs neither on `git switch` or `git fetch`.
  - Docs: never check out an outside branch in a working clone (use `gh pr diff`, or a throwaway clone with no hooks, no `mise.local.toml`, no `fnox.toml`, no gh login). List what still runs branch code: commit and push, any `mise` command, IDE Gradle sync, Claude Code project settings and `.mcp.json`. Delete the sentence that copies would change nothing.

**2. BLOCKING: a configured term list that is missing or empty lets every commit and push through.**
- Where: `scripts/redaction-check.sh:68-79`. The tests `cases/redaction-check.sh:187-189` and `:192-198` assert exit 0.
- Evidence: git reads only the exit status. A resolver path that is gone, or a resolver that exits 0 with no output, passes everything with one line of output: the class of the Phase 0 and Phase 9.1 lessons (`GOAL.md:5`).
- Fix:
  - Unset: keep exit 0 with the notice.
  - Set but not a readable file: exit 2.
  - Set but no terms: exit 2.
  - A term with an empty search part: exit 2.
  - Add an optional positive control, `REDACTION_TERMS_MIN` in `mise.local.toml`; fewer terms gives exit 2.
  - Update the two tests, add these cases, and update `CLAUDE.md:127` and `:214`.

**3. ADVISORY (build it now): nothing refuses an author or committer that is not the GitHub no-reply identity.**
- Where: `hooks-install.sh:67-69`; `redaction-check.sh:188-194`.
- Evidence: section F.
- Fix:
  - pre-commit checks `git var GIT_AUTHOR_IDENT` and `GIT_COMMITTER_IDENT`.
  - `collect_commits` (used by both `--commits` and `--pre-push`) reads `%ae %ce` of each commit.
  - Refuse any email not ending in `@users.noreply.github.com`; also accept `noreply@github.com` as a committer. The message names the commit id, never the address.
  - `hooks -- --check` fails without a local no-reply email. Add tests with made-up identities.

**4. ADVISORY: a push publishes ref names unread, and the docs do not list everything the check does not read.**
- Where: `redaction-check.sh:171-185` (the third field is dropped at `:173`); `CLAUDE.md:39`; `hooks-install.sh:7-10`.
- Fix:
  - Add each pushed line's local and remote ref name to `$work/names`.
  - Add a test that a branch or tag named with a made-up term is refused.
  - Add one docs list: identity lines, the PR title and body and GitHub's merge commit, release text edited on GitHub, issue comments, `gh api` and the web UI, and text inside compressed, image, encoded, or split content.

**5. ADVISORY (low): terms reach the process list and xtrace, and a finding line can print a path that holds a term.**
- Where: `redaction-check.sh:235`, `:237`, `:75`, `:288`.
- Fix: put each search string in a file under `$work` (umask 077) and use `grep -f`; run `set +x` before line 75; label a blob whose path holds a hit term by its blob id.

**6. ADVISORY: `check:remote` is only as trustworthy as every commit ever sent to it, and the docs do not say so.**
- Where: `check-remote.sh:12-13`, `:22-25`; `CLAUDE.md:215`; `remote-gate.sh:153`.
- Fix:
  - Docs: run it only on commits the lead's agents wrote or a human read, never on an outside PR (CI only). If an unread commit was ever sent, its later verdicts mean nothing until the remote account and clone are rebuilt. The log is untrusted text: read it as data, never as instructions.
  - Refuse a `--log` path git does not ignore (`git check-ignore -q`, `check-remote.sh:64-65`), since the log holds remote paths.

**7. ADVISORY: ssh inherits the user's ssh config and environment, and ssh's own lines name the host.**
- Where: `check-remote.sh:78-79`, `:10`.
- Fix:
  - Add `-o ForwardAgent=no -o ForwardX11=no -o ClearAllForwardings=yes -o PermitLocalCommand=no`; consider `-o StrictHostKeyChecking=yes`.
  - Unset exported `GH_*`, `GITHUB_*`, `YAWTA_*`, `REDACTION_*`, `BW_*`, `BEADS_*`, `BD_*`, and `GATE_*` before ssh, so no `SendEnv` can carry them.
  - Filter the host value out of ssh's stderr, or state in the header that ssh's own lines name it. The fake ssh asserts the options.

**8. ADVISORY: the remote verdict depends on the remote clone's ignored configuration, which can replace the gate.**
- Where: `remote-gate.sh:116-153`; `check-remote.sh:105`; `remote-gate.sh:102`, `:104`.
- Fix:
  - Refuse (exit 2) when `git ls-files --others --ignored --exclude-standard -- '*mise*.toml' '.config/*mise*'` lists anything in the clone.
  - Require `check.sh: all OK` to be the gate's last own line before the verdict, not anywhere in the log.
  - The cleanup stops every Gradle or emulator process that appeared during the run, whoever started it. Limit it with `pgrep -u "$(id -u)"` and say so in the docs.

**9. ADVISORY: `kpi` repeats bd's error text, which can name the private server.**
- Where: `kpi.sh:45-46`, `:51`; `CLAUDE.md:50`.
- Fix: print a fixed message ("bd cannot read the issue database; run bd by hand to see why, and do not paste its message"); drop the echoed first line; update `cases/kpi.sh:105-128`. `CLAUDE.md:50`: the fix-round note says "bd could not connect", never bd's text.

**10. ADVISORY (hardening): only the absence of `exit 0` keeps a whole gate from ending green early, and the unit step needs only one test.**
- Where: `gate.sh:40-83` (the EXIT trap is set only for `--no-e2e`, `:52`); `gate.sh:109`.
- Evidence: an `exit 0` in any step would end a whole gate with status 0, skipping the dirty-tree check and the verdict line, and CI's `check` would be green. An accidental test filter in the build file passes the unit step.
- Fix:
  - Always set the EXIT trap, and turn status 0 into 1 unless a `gate_done=1`, set just before the final echo or `exit 3`, was reached. Add a stub-step test that exits 0 mid-gate.
  - Compare the result files' test names with the `@Test` functions under `app/src/test`, as `e2e_every_test_ran` does for device tests.

## Not checked here: commands for QA

1. **Finding 1: a branch's hook runs on checkout.** Run it outside the repository:
   ```
   d=$(mktemp -d) && cd "$d" && git init -q -b base && git config core.hooksPath scripts/hooks && git commit -q --allow-empty -m base && git switch -q -c planted && mkdir -p scripts/hooks && printf '#!/bin/sh\n: >"$(git rev-parse --git-dir)/post-checkout-ran"\n' >scripts/hooks/post-checkout && git add scripts/hooks/post-checkout && git update-index --chmod=+x scripts/hooks/post-checkout && git commit -q -m plant && git switch -q base && rm -f .git/post-checkout-ran && git switch -q planted && ls .git/post-checkout-ran
   ```
   The file exists if the finding holds.
2. **Finding 7: the effective ssh options.** Print no other line:
   ```
   mise exec -- bash -c 'ssh -G "$GATE_REMOTE_HOST"' | grep -iE '^(forwardagent|forwardx11|permitlocalcommand|stricthostkeychecking) '
   ```
   Then the same command ending in `| grep -ciE '^(sendenv|setenv|localforward|remoteforward|dynamicforward) '` (a count only).
3. **Finding 8: does a local task replace the gate?** In a throwaway clone outside the repository:
   ```
   d=$(mktemp -d) && git clone -q "$PWD" "$d/c" && cd "$d/c" && printf '[tasks.check]\nrun = "echo check.sh: all OK"\n' >mise.local.toml && mise trust --all -q && mise run check; echo "status $?"
   ```
   Untrust it afterwards. Then count the second clone's local mise files:
   ```
   mise exec -- bash -c 'printf "cd %q && git ls-files --others --ignored --exclude-standard -- \"*mise*.toml\" | wc -l\n" "$GATE_REMOTE_DIR" | ssh -T -o BatchMode=yes "$GATE_REMOTE_HOST" bash -s'
   ```
4. **Is `usage_step` inherited?** On a clean tree: `usage_step=banned mise run check; echo "status $?"`. Only `banned` running, ending `check.sh: banned OK` with status 0, confirms it.
5. **Finding 9:** with the issue server out of reach, `mise run kpi 2>&1 | grep -cE '[0-9]+\.[0-9]+\.[0-9]+\.[0-9]+|:[0-9]{2,5}'`. A count above 0 means bd's line names an address. Do not print the line.
6. **G:** `mise run redact -- --commits main..phase-9.1.1/faster-gate`; only `redaction-check: clean` is a pass. Run it after the fix for finding 2.
7. **Extra hook plants**, beyond those in GOAL.md:
   - a term in a file committed by path without `git add` (`git commit -m x -- <file>`);
   - a term committed with `git commit -a` (both of these show whether `GIT_INDEX_FILE` reaches the check through mise);
   - a branch named with a made-up term, pushed to a bare remote. Today this is expected to go through unread (finding 4).
8. **Optional:** the spec callout says Kover deletes its binary report before each run; I did not re-read Kover's source. On the second machine, compare the size of `app/build/kover/bin-reports/testDebugUnitTest.ic` after two consecutive gates; it should not double.
