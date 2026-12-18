# shellcheck shell=bash
# shellcheck disable=SC2154 # t, repo, template, run_dir, repo_root, out, err, status, and the made-up values come from scripts/tests/run.sh and lib.sh, which source this file
# scripts/hooks-install.sh (task hooks) and the git hooks under scripts/hooks. The hooks are
# run by a real git in a throwaway repository, with a made-up term list and a fake `mise`
# that starts the check the way the task `redact` does (lib.sh: hooks_setup), so each test
# sees what git itself does when the check passes or does not: whether the commit exists,
# and what the remote holds.

# --- the installer --------------------------------------------------------------------------

test_happy_hooks_install_copies_heads_hooks_and_check_says_so() {
  own_repo
  local name
  run_script hooks-install --check
  expect_status 1
  expect_err "hooks: not installed"
  expect_no_path "$repo/.git/hooks/redact-hook"
  run_script hooks-install
  expect_status 0
  expect_out "hooks: installed; git runs HEAD's scripts/hooks (copied into the git directory) at every commit and push in this clone"
  expect_out "never commit or push from somebody else's branch you have not read"
  expect_out "no term list is configured here"
  expect_out "this clone has no user.email of its own that ends in @users.noreply.github.com"
  expect_eq "$(git -C "$repo" config --local --get core.hooksPath)" "$(git -C "$repo" rev-parse --path-format=absolute --git-common-dir)/hooks" "core.hooksPath"
  for name in pre-commit pre-merge-commit commit-msg pre-push redact-hook; do
    expect_eq "$(git -C "$repo" show "HEAD:scripts/hooks/$name" | cmp -s - "$repo/.git/hooks/$name" && echo same)" same "the copy of $name"
  done
  run_script hooks-install --check
  expect_status 0
  expect_out "hooks: installed (HEAD's scripts/hooks, copied into the git directory)"
  # A copy that is not HEAD's any more (scripts/hooks changed, or somebody edited it).
  printf '#!/bin/sh\nexit 0\n' >"$repo/.git/hooks/pre-push"
  run_script hooks-install --check
  expect_status 1
  expect_err "missing or not HEAD's: pre-push"
}

test_edge_hooks_install_says_what_it_replaces_and_that_a_term_list_is_there() {
  redact_setup "$crlf_terms"
  git -C "$repo" config core.hooksPath scripts/hooks
  git -C "$repo" config user.email made-up@users.noreply.github.com
  mkdir -p "$repo/.git/hooks"
  printf '#!/bin/sh\n' >"$repo/.git/hooks/pre-commit"
  printf '#!/bin/sh\n' >"$repo/.git/hooks/pre-push.sample"
  REDACTION_TERMS_RESOLVER="$t/tools/resolver.sh" run_script hooks-install
  expect_status 0
  expect_out "hooks: core.hooksPath was scripts/hooks; it now names the git directory's hooks, so git runs the copies"
  expect_out "hooks: a term list is configured, so the hooks check against it"
  expect_no_out "user.email"
  expect_out "hooks: note: the old pre-commit of the git directory is kept as pre-commit.before-hooks-install"
  expect_file "$repo/.git/hooks/pre-commit.before-hooks-install"
  expect_no_out "pre-push.sample"
  # Where the term list is stays out of the output.
  expect_no_output "resolver.sh"
  expect_eq "$(git -C "$repo" config --local --get core.hooksPath)" "$(git -C "$repo" rev-parse --path-format=absolute --git-common-dir)/hooks" "core.hooksPath"
}

test_sad_hooks_install_stops_when_a_hook_is_missing_or_not_executable() {
  own_repo
  git -C "$repo" update-index --chmod=-x scripts/hooks/commit-msg
  run_script hooks-install
  expect_status 1
  expect_err "scripts/hooks has changes that are not committed"
  git -C "$repo" -c core.hooksPath="$run_dir/no-hooks" commit -q -m "a made-up mode change"
  # The file's own bit follows the committed mode, or git on Linux (core.filemode) sees a change.
  chmod -x "$repo/scripts/hooks/commit-msg"
  run_script hooks-install
  expect_status 1
  expect_err "scripts/hooks/commit-msg is not marked executable in git"
  expect_no_path "$repo/.git/hooks/redact-hook"
  git -C "$repo" update-index --chmod=+x scripts/hooks/commit-msg
  chmod +x "$repo/scripts/hooks/commit-msg"
  git -C "$repo" rm -q scripts/hooks/pre-push
  git -C "$repo" -c core.hooksPath="$run_dir/no-hooks" commit -q -m "a made-up removal"
  run_script hooks-install
  expect_status 1
  expect_err "scripts/hooks/pre-push is missing in HEAD"
  expect_no_path "$repo/.git/hooks/redact-hook"
}

test_raging_hooks_of_a_checked_out_branch_do_not_run() {
  # A branch that adds hooks of other names to scripts/hooks: with the copies installed, git
  # never looks there, so switching to it, fetching, and committing on it run none of them.
  hooks_setup
  run_script hooks-install
  expect_status 0
  redact_remote
  git -C "$repo" switch -q -c made-up-outside-branch
  local name
  for name in post-checkout reference-transaction post-commit; do
    # shellcheck disable=SC2016 # the hook's line is expanded by the hook's shell
    printf '#!/bin/sh\n: >"$(git rev-parse --git-dir)/%s-ran"\n' "$name" >"$repo/scripts/hooks/$name"
    git -C "$repo" add "scripts/hooks/$name"
    git -C "$repo" update-index --chmod=+x "scripts/hooks/$name"
  done
  git -C "$repo" -c core.hooksPath="$run_dir/no-hooks" commit -q -m "made-up hooks of other names"
  git -C "$repo" switch -q main
  hooks_git switch -q made-up-outside-branch
  expect_status 0
  hooks_git fetch -q origin
  redact_stage "nothing to see here"
  hooks_git commit -q -m "a made-up commit on the branch"
  expect_status 0
  expect_in "$out$err" "redaction-check: clean (staged files: 1)" "the installed pre-commit hook still runs"
  for name in post-checkout reference-transaction post-commit; do
    expect_no_path "$repo/.git/$name-ran"
  done
}

test_edge_hooks_are_executable_in_this_repository() {
  # git on Linux passes by a hook that may not be executed, with one line of advice, and a
  # file added on Windows has no executable bit unless `git update-index --chmod=+x` set
  # it: the mode git holds for each hook is read in the real repository.
  local name
  for name in pre-commit pre-merge-commit commit-msg pre-push redact-hook; do
    expect_in "$(git -C "$repo_root" ls-files -s -- "scripts/hooks/$name")" "100755 " "git's entry for scripts/hooks/$name"
  done
}

# --- the hooks, started by git --------------------------------------------------------------

test_sad_hooks_refuse_a_commit_whose_staged_file_holds_a_term() {
  hooks_setup
  local before
  before=$(git -C "$repo" rev-parse HEAD)
  redact_stage "text with qamadeupfirst91 in it"
  hooks_git commit -q -m "a made-up commit"
  expect_status 1
  expect_err "possible leak in leak.txt (term #0)"
  expect_eq "$(git -C "$repo" rev-parse HEAD)" "$before" "HEAD after the refused commit"
}

test_sad_hooks_refuse_a_commit_whose_message_holds_a_term() {
  hooks_setup
  local before
  before=$(git -C "$repo" rev-parse HEAD)
  redact_stage "nothing to see here"
  hooks_git commit -q -m "a message with qamadeupmiddle91 in it"
  expect_status 1
  expect_err "possible leak in the commit message (term #1)"
  expect_eq "$(git -C "$repo" rev-parse HEAD)" "$before" "HEAD after the refused commit"
}

test_happy_hooks_let_a_clean_commit_and_a_clean_push_through() {
  hooks_setup
  redact_remote
  redact_stage "nothing to see here"
  hooks_git commit -q -m "a made-up commit"
  expect_status 0
  expect_in "$out$err" "redaction-check: clean (staged files: 1)" "the pre-commit hook's output"
  expect_in "$out$err" "redaction-check: clean (the commit message)" "the commit-msg hook's output"
  expect_eq "$(git -C "$repo" log -1 --format=%s)" "a made-up commit" "the new commit's subject"
  hooks_git push -q origin main
  expect_status 0
  expect_in "$out$err" "redaction-check: clean (commits to publish: 1, file versions: 1)" "the pre-push hook's output"
  expect_eq "$(git -C "$t/remote.git" rev-parse main)" "$(git -C "$repo" rev-parse HEAD)" "the remote's main after the push"
  local left=("$repo"/.git/redact-pushed-refs.*)
  expect_no_path "${left[0]}"
}

test_sad_hooks_refuse_a_push_that_would_publish_a_term_of_an_earlier_commit() {
  hooks_setup
  redact_remote
  local base
  base=$(git -C "$repo" rev-parse HEAD)
  # Made with no hook (as with --no-verify, or before the hooks were installed), then
  # tidied by a commit the hooks let through: the tip is clean and the history is not.
  redact_commit "text with qamadeupfirst91 in it" "add the notes"
  redact_stage "nothing to see here"
  hooks_git commit -q -m "tidy the notes"
  expect_status 0
  hooks_git push -q origin main
  expect_status 1
  expect_err "possible leak in leak.txt (term #0)"
  expect_eq "$(git -C "$t/remote.git" rev-parse main)" "$base" "the remote's main after the refused push"
  local left=("$repo"/.git/redact-pushed-refs.*)
  expect_no_path "${left[0]}"
}

test_sad_hooks_refuse_a_merge_that_brings_a_term() {
  hooks_setup
  local before
  # (The throwaway repository has a branch `side` of its own.)
  git -C "$repo" checkout -q -b made-up-topic
  redact_commit "text with qamadeupafter91 in it" "a made-up commit on a topic branch"
  git -C "$repo" checkout -q main
  redact_commit "nothing to see here" "a made-up commit on main" other.txt
  before=$(git -C "$repo" rev-parse HEAD)
  expect_eq "$(git -C "$repo" rev-parse --abbrev-ref HEAD)" "main" "the branch the merge starts on"
  hooks_git merge -q --no-ff -m "a made-up merge" made-up-topic
  expect_eq "$((status != 0))" 1 "git merge fails (its status was $status)"
  expect_err "possible leak in leak.txt (term #3)"
  expect_eq "$(git -C "$repo" rev-parse HEAD)" "$before" "HEAD after the refused merge"
}

test_sad_hooks_refuse_when_mise_is_not_on_path() {
  own_repo
  # A PATH with the fakes and a bash, and nothing else: no mise.
  mkdir "$t/only"
  # shellcheck disable=SC2016 # the wrapper's "$@" is expanded by the wrapper's shell
  printf '#!/bin/sh\nexec "%s" "$@"\n' "$BASH" >"$t/only/bash"
  chmod +x "$t/only/bash"
  PATH="$run_dir/bin:$t/only" call "$BASH" "$repo/scripts/hooks/pre-commit"
  expect_status 1
  expect_err "pre-commit hook: mise is not on PATH"
  PATH="$run_dir/bin:$t/only" call "$BASH" "$repo/scripts/hooks/pre-push" origin made-up-address
  expect_status 1
  expect_err "pre-push hook: mise is not on PATH"
}

test_sad_hooks_body_refuses_a_name_it_does_not_know() {
  hooks_setup
  PATH="$t/tools/bin:$PATH" call "$BASH" "$repo/scripts/hooks/redact-hook" post-commit
  expect_status 1
  expect_err "started as 'post-commit', which is not a hook it knows"
}
