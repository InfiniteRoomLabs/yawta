# shellcheck shell=bash
# shellcheck disable=SC2154 # t, repo, template, run_dir, repo_root, out, err, status, and the made-up values come from scripts/tests/run.sh and lib.sh, which source this file
# scripts/hooks-install.sh (task hooks) and the git hooks under scripts/hooks. The hooks are
# run by a real git in a throwaway repository, with a made-up term list and a fake `mise`
# that starts the check the way the task `redact` does (lib.sh: hooks_setup), so each test
# sees what git itself does when the check passes or does not: whether the commit exists,
# and what the remote holds.

# --- the installer --------------------------------------------------------------------------

test_happy_hooks_install_points_git_at_the_hooks_and_check_says_so() {
  own_repo
  run_script hooks-install --check
  expect_status 1
  expect_err "hooks: not installed (core.hooksPath is not set)"
  expect_eq "$(git -C "$repo" config --local --get core.hooksPath)" "" "core.hooksPath after --check"
  run_script hooks-install
  expect_status 0
  expect_out "hooks: installed; git runs scripts/hooks at every commit and push in this clone"
  expect_out "never commit or push from somebody else's branch you have not read"
  expect_out "no term list is configured here"
  expect_out "this clone has no user.email of its own"
  expect_eq "$(git -C "$repo" config --local --get core.hooksPath)" "scripts/hooks" "core.hooksPath"
  run_script hooks-install --check
  expect_status 0
  expect_out "hooks: installed (core.hooksPath is scripts/hooks)"
}

test_edge_hooks_install_says_what_it_replaces_and_that_a_term_list_is_there() {
  redact_setup "$crlf_terms"
  git -C "$repo" config core.hooksPath made-up/dir
  git -C "$repo" config user.email made-up@example.invalid
  mkdir -p "$repo/.git/hooks"
  printf '#!/bin/sh\n' >"$repo/.git/hooks/pre-commit"
  printf '#!/bin/sh\n' >"$repo/.git/hooks/pre-push.sample"
  REDACTION_TERMS_RESOLVER="$t/tools/resolver.sh" run_script hooks-install
  expect_status 0
  expect_out "hooks: core.hooksPath was made-up/dir"
  expect_out "hooks: a term list is configured, so the hooks check against it"
  expect_no_out "user.email"
  expect_out "hooks: note: pre-commit in the repository's own hooks directory no longer runs"
  expect_no_out "pre-push.sample"
  # Where the term list is stays out of the output.
  expect_no_output "resolver.sh"
  expect_eq "$(git -C "$repo" config --local --get core.hooksPath)" "scripts/hooks" "core.hooksPath"
}

test_sad_hooks_install_stops_when_a_hook_is_missing_or_not_executable() {
  own_repo
  git -C "$repo" update-index --chmod=-x scripts/hooks/commit-msg
  run_script hooks-install
  expect_status 1
  expect_err "scripts/hooks/commit-msg is not marked executable in git"
  expect_eq "$(git -C "$repo" config --local --get core.hooksPath)" "" "core.hooksPath after a refusal"
  git -C "$repo" update-index --chmod=+x scripts/hooks/commit-msg
  rm "$repo/scripts/hooks/pre-push"
  run_script hooks-install
  expect_status 1
  expect_err "scripts/hooks/pre-push is missing"
  expect_eq "$(git -C "$repo" config --local --get core.hooksPath)" "" "core.hooksPath after a refusal"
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
