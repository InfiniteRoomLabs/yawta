# Issue text for the template repository: the README's placeholder check can never come back empty

For the lead to file on `InfiniteRoomLabs/template-repo` (yawta Phase 10, issue `yawta-e9d5aacd.9`, spec R-7 and Appendix A). Nothing here is filed by the implementer. Checked on 2026-12-18 against the template at its `main` (commit `1977a87`), by running the README's own command in a clean clone.

## Title

README step 1 says the placeholder check "must print nothing", but it cannot: five lines of the template match it for reasons that are not placeholders

## Body

**What the README says.** Step 1 of "Using this template" says to replace every placeholder and verify with:

```
grep -rEn '<(project|one-line-description|toolchain|gate-steps|repo|slug)>' --exclude-dir=.git .
```

"it must print nothing. (Angle-bracket notation like `<cmd>` in CLAUDE.md, and the per-phase slots in `docs/progress.md`, are not placeholders.)"

**What happens.** In a project that has replaced every real placeholder, the command still prints these lines, because the pattern includes `<slug>` and the template writes other notation with the same words:

- `CLAUDE.md`, the "Phases, not tasks" bullet: the branch name `phase-<n>/<slug>`.
- `docs/progress.md`, the ledger's row of slots: `| <n> <name> | not started | phase-<n>/<slug> | <notes> |`.
- `TESTING.md`, the manual tests paragraph: the file name `MT-<nnn>-<slug>.md`.
- `README.md` itself, step 1: the line that lists the placeholders and holds the pattern, which matches its own pattern.

The README's parenthesis names the first two kinds and says they are not placeholders, so the command and the sentence contradict each other; the third and fourth are not mentioned at all. The result is that nobody can tell "I missed one" from "that is the notation": the project cut from the template (yawta) had to record this as a known inconsistency in its own design notes and read the output by hand.

**Suggested fix, either one.**

1. Narrow what is checked. Name the files that hold placeholders and leave out the notation lines, for example `grep -rEn '<(project|one-line-description|toolchain|gate-steps|repo|slug|testdir)>' --exclude-dir=.git --exclude=README.md . | grep -vE 'phase-<n>/<slug>|MT-<nnn>-<slug>|^\./docs/progress\.md:[0-9]+:\| <n> '`, and say in the README that what remains is what to fix. (`<testdir>`, which `TESTING.md` also uses as a placeholder, is not in the current pattern; that is a second gap.)
2. Or reword the notation so that it cannot match: write the branch as `phase-N/NAME`, the manual test file as `MT-NNN-NAME.md`, and the ledger slots without angle brackets, and describe the pattern in the README without writing it out as a matching line (put it in a code block that the command skips, or build the pattern in the command from shorter strings).

Either way, add a line to the template's own gate (or a script test) that runs the README's command on the template with the notation in place and asserts the output is exactly the placeholders it expects, so the two cannot drift apart again.

**Not a bug of the project cut from it.** The project that found this changed nothing in the template and works around it by reading the output.
