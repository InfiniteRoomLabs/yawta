# shellcheck shell=bash
# shellcheck disable=SC2154 # t, repo, template, run_dir, repo_root, out, err, status, and the made-up values come from scripts/tests/run.sh and lib.sh, which source this file
# scripts/redaction-check.sh (task redact): greps the staged files, the commits of a range,
# a commit message, or what a push would publish, for the terms a resolver prints. The
# resolver and its terms are made up (lib.sh: redact_setup and the helpers beside it), so
# the real term list is never read.

# --- the staged files ---------------------------------------------------------------------

test_happy_redaction_check_is_clean_when_no_term_is_in_the_staged_files() {
  redact_setup "$crlf_terms"
  redact_stage "nothing to see here"
  redact_run
  expect_status 0
  expect_out "redaction-check: clean (staged files: 1)"
}

test_sad_redaction_check_finds_the_first_term_of_a_crlf_list() {
  redact_setup "$crlf_terms"
  redact_stage "text with qamadeupfirst91 in it"
  redact_run
  expect_status 1
  expect_err "possible leak in leak.txt (term #0)"
  expect_no_out "redaction-check: clean"
}

test_sad_redaction_check_finds_a_middle_term_of_a_crlf_list() {
  redact_setup "$crlf_terms"
  redact_stage "text with qamadeupmiddle91 in it"
  redact_run
  expect_status 1
  expect_err "possible leak in leak.txt (term #1)"
}

test_sad_redaction_check_finds_the_last_term_of_a_crlf_list() {
  redact_setup "$crlf_terms"
  redact_stage "text with qamadeuplast91 in it"
  redact_run
  expect_status 1
  expect_err "possible leak in leak.txt (term #4)"
}

test_sad_redaction_check_finds_a_term_with_an_arrow_part_and_never_prints_its_label() {
  redact_setup "$crlf_terms"
  redact_stage "text with qamadeupother91 in it"
  redact_run
  expect_status 1
  expect_err "possible leak in leak.txt (term #2)"
  expect_no_output "a made-up label"
}

test_sad_redaction_check_reports_every_term_that_is_present() {
  redact_setup "$crlf_terms"
  redact_stage $'qamadeupfirst91\nqamadeupmiddle91\nqamadeupafter91\nqamadeuplast91'
  redact_run
  expect_status 1
  expect_err "(term #0)"
  expect_err "(term #1)"
  expect_err "(term #3)"
  expect_err "(term #4)"
}

test_sad_redaction_check_says_which_of_several_staged_files_holds_the_term() {
  redact_setup "$crlf_terms"
  redact_stage "nothing to see here" first.txt
  redact_stage "text with qamadeupafter91 in it" second.txt
  redact_stage "nothing here either" third.txt
  redact_run
  expect_status 1
  expect_err "possible leak in second.txt (term #3)"
  expect_no_err "first.txt"
  expect_no_err "third.txt"
}

test_edge_redaction_check_finds_a_long_term_inside_an_identifier_in_any_case() {
  redact_setup "$crlf_terms"
  redact_stage "const x_QAMADEUPFIRST91_y = 1"
  redact_run
  expect_status 1
  expect_err "(term #0)"
}

test_edge_redaction_check_matches_a_short_term_only_as_a_whole_word() {
  redact_setup $'zq91\r\n'
  redact_stage "inside azq91b only"
  redact_run
  expect_status 0
  expect_out "redaction-check: clean"
  redact_stage "a whole ZQ91 word"
  redact_run
  expect_status 1
  expect_err "(term #0)"
}

test_edge_redaction_check_reads_what_is_staged_and_not_the_file_on_disk() {
  redact_setup "$crlf_terms"
  redact_stage "text with qamadeupfirst91 in it"
  # The working file is cleaned after it was staged: the commit would still hold the term.
  printf 'nothing to see here\n' >"$repo/leak.txt"
  redact_run
  expect_status 1
  expect_err "possible leak in leak.txt (term #0)"
}

test_sad_redaction_check_finds_a_term_in_a_staged_file_name() {
  redact_setup "$crlf_terms"
  redact_stage "nothing to see here" notes-qamadeupmiddle91.txt
  redact_run
  expect_status 1
  expect_err "possible leak in a file or directory name (term #1)"
}

test_sad_redaction_check_reads_a_staged_file_whose_name_git_would_quote() {
  redact_setup "$crlf_terms"
  # A byte outside ASCII: in its line-separated lists git prints such a name in quotes with
  # escapes, and a check that asked for the file by that text found none and passed.
  redact_stage "text with qamadeuplast91 in it" $'caf\xc3\xa9.txt'
  redact_run
  expect_status 1
  expect_err "(term #4)"
  expect_no_out "redaction-check: clean"
}

test_edge_redaction_check_finds_a_term_in_a_file_with_bytes_that_are_not_text() {
  redact_setup "$crlf_terms"
  printf 'a\0b\377\376 qamadeupafter91 \0c\n' >"$repo/blob.bin"
  git -C "$repo" add -- blob.bin
  redact_run
  expect_status 1
  expect_err "possible leak in blob.bin (term #3)"
}

test_edge_redaction_check_passes_a_staged_deletion() {
  redact_setup "$crlf_terms"
  redact_commit "text with qamadeupfirst91 in it" "a made-up commit"
  git -C "$repo" rm -q -- leak.txt
  redact_run
  expect_status 0
  expect_out "redaction-check: clean (staged files: 0)"
}

test_sad_redaction_check_is_not_clean_when_grep_fails() {
  redact_setup "$crlf_terms"
  redact_stage "text with qamadeupfirst91 in it"
  printf '%s\n' '#!/bin/sh' 'exit 2' >"$t/tools/bin/grep"
  chmod +x "$t/tools/bin/grep"
  redact_run
  expect_status 2
  expect_err "grep failed (status 2) on the staged files; not clean"
  expect_no_out "redaction-check: clean"
}

test_sad_redaction_check_is_not_clean_when_it_cannot_make_a_temporary_file() {
  redact_setup "$crlf_terms"
  redact_stage "nothing to see here"
  printf '%s\n' '#!/bin/sh' 'exit 1' >"$t/tools/bin/mktemp"
  chmod +x "$t/tools/bin/mktemp"
  redact_run
  expect_status 2
  expect_err "cannot make a temporary file; not clean"
  expect_no_out "redaction-check: clean"
}

test_sad_redaction_check_is_not_clean_when_git_cannot_give_it_a_staged_file() {
  redact_setup "$crlf_terms"
  redact_stage "nothing to see here"
  # A git that fails only where the check reads the files' bytes.
  # shellcheck disable=SC2016 # the stub's lines are expanded by the stub's shell
  printf '%s\n' '#!/bin/sh' \
    'for arg in "$@"; do case "$arg" in --batch=*) cat >/dev/null; exit 128 ;; esac; done' \
    "exec \"$(command -v git)\" \"\$@\"" >"$t/tools/bin/git"
  chmod +x "$t/tools/bin/git"
  redact_run
  expect_status 2
  expect_err "cannot read the files; not clean"
  expect_no_out "redaction-check: clean"
}

# --- the term list ------------------------------------------------------------------------

test_edge_redaction_check_says_the_term_list_is_not_configured_without_a_resolver() {
  redact_setup "$crlf_terms"
  redact_stage "text with qamadeupfirst91 in it"
  REDACTION_TERMS_RESOLVER='' PATH="$t/tools/bin:$PATH" run_script redaction-check
  expect_status 0
  expect_out "redaction-check: term list not configured"
}

test_sad_redaction_check_is_not_clean_when_the_resolver_it_names_is_missing() {
  redact_setup "$crlf_terms"
  redact_stage "text with qamadeupfirst91 in it"
  REDACTION_TERMS_RESOLVER="$t/tools/no-such-resolver.sh" PATH="$t/tools/bin:$PATH" run_script redaction-check
  expect_status 2
  expect_err "REDACTION_TERMS_RESOLVER is set but names no readable file; not clean"
  expect_no_out "redaction-check: clean"
  expect_no_output "no-such-resolver"
}

test_sad_redaction_check_is_not_clean_when_the_resolver_prints_no_terms() {
  local list
  for list in "" $'\r\n' $'\n\n'; do
    redact_setup "$list"
    redact_stage "text with qamadeupfirst91 in it"
    redact_run
    expect_status 2
    expect_err "the term resolver printed no term; not clean"
    expect_no_out "redaction-check: clean"
  done
}

test_sad_redaction_check_is_not_clean_when_the_resolver_fails() {
  redact_setup "$crlf_terms"
  printf '%s\n' 'exit 3' >"$t/tools/resolver.sh"
  redact_stage "nothing to see here"
  redact_run
  expect_status 2
  expect_err "the term resolver failed"
  expect_no_out "redaction-check: clean"
}

test_raging_redaction_check_is_not_clean_when_a_term_has_an_empty_search_part() {
  redact_setup $'qamadeupfirst91\r\n==>a made-up label\r\n'
  redact_stage "nothing to see here"
  redact_run
  expect_status 2
  expect_err "the term list has a line with an empty search part; not clean"
}

test_edge_redaction_check_holds_the_list_to_its_expected_length() {
  redact_setup "$crlf_terms"
  redact_stage "nothing to see here"
  REDACTION_TERMS_MIN=5 redact_run
  expect_status 0
  expect_out "redaction-check: clean"
  REDACTION_TERMS_MIN=6 redact_run
  expect_status 2
  expect_err "the term resolver printed 5 terms, fewer than REDACTION_TERMS_MIN; not clean"
  REDACTION_TERMS_MIN=five redact_run
  expect_status 2
  expect_err "REDACTION_TERMS_MIN is not a number"
}

test_raging_redaction_check_prints_no_term_under_an_inherited_trace() {
  # SHELLOPTS cannot be assigned in this shell (bash keeps it read-only); env hands it to the
  # bash that usage starts, which then traces every line, as `bash -x` would.
  redact_setup "$crlf_terms"
  redact_stage "nothing to see here"
  call env -C "$repo" SHELLOPTS=xtrace REDACTION_TERMS_RESOLVER="$t/tools/resolver.sh" PATH="$t/tools/bin:$PATH" usage bash scripts/redaction-check.sh
  expect_status 0
  expect_out "redaction-check: clean"
  expect_no_output "qamadeup"
}

test_edge_redaction_check_says_when_git_does_not_run_the_hooks() {
  redact_setup "$crlf_terms"
  redact_stage "nothing to see here"
  redact_run
  expect_status 0
  expect_err "note: git does not run the hooks of scripts/hooks in this clone"
  # The old way, the tree's directory as core.hooksPath, is not an installation any more.
  git -C "$repo" config core.hooksPath scripts/hooks
  redact_run
  expect_status 0
  expect_err "note: git does not run the hooks of scripts/hooks in this clone"
  run_script hooks-install
  expect_status 0
  redact_run
  expect_status 0
  expect_no_err "git does not run the hooks"
}

# --- the commits of a range ---------------------------------------------------------------

test_edge_redaction_check_reads_the_files_of_a_range_and_an_empty_range_is_clean() {
  redact_setup "$crlf_terms"
  redact_commit "text with qamadeupfirst91 in it" "a made-up commit"
  redact_run --range HEAD~1..HEAD
  expect_status 1
  expect_err "possible leak in leak.txt (term #0)"
  redact_run --commits HEAD~1..HEAD
  expect_status 1
  expect_err "possible leak in leak.txt (term #0)"
  redact_run --commits HEAD..HEAD
  expect_status 0
  expect_out "redaction-check: clean (commits: 0, file versions: 0)"
}

test_sad_redaction_check_finds_in_a_range_what_a_later_commit_took_out_again() {
  redact_setup "$crlf_terms"
  redact_commit "text with qamadeupfirst91 in it" "add the notes"
  redact_commit "nothing to see here" "tidy the notes"
  # The range's two ends differ by a clean file: their diff holds no term.
  call git -C "$repo" diff HEAD~2..HEAD
  expect_in "$out" "nothing to see here" "the diff of the range's two ends"
  expect_not_in "$out" "qamadeupfirst91" "the diff of the range's two ends"
  redact_run --commits HEAD~2..HEAD
  expect_status 1
  expect_err "possible leak in leak.txt (term #0)"
  expect_no_out "redaction-check: clean"
}

test_sad_redaction_check_finds_a_term_in_a_commit_message() {
  redact_setup "$crlf_terms"
  redact_commit "nothing to see here" $'a made-up subject\n\nand a body with qamadeupmiddle91 in it'
  redact_run --commits HEAD~1..HEAD
  expect_status 1
  expect_err "possible leak in the message of commit $(git -C "$repo" rev-parse --short=10 HEAD) (term #1)"
}

test_sad_redaction_check_finds_a_term_in_a_directory_name_of_a_range() {
  redact_setup "$crlf_terms"
  mkdir "$repo/qamadeuplast91"
  redact_commit "nothing to see here" "a made-up commit" qamadeuplast91/notes.txt
  redact_run --commits HEAD~1..HEAD
  expect_status 1
  expect_err "possible leak in a file or directory name (term #4)"
}

test_happy_redaction_check_counts_what_it_read_in_a_clean_range() {
  redact_setup "$crlf_terms"
  redact_commit "nothing to see here" "a made-up commit"
  redact_commit "nothing here either" "another made-up commit" other.txt
  redact_run --commits HEAD~2..HEAD
  expect_status 0
  expect_out "redaction-check: clean (commits: 2, file versions: 2)"
}

test_edge_redaction_check_leaves_the_names_of_author_and_committer_alone() {
  # The committer and tagger of the throwaway repository is "Script Tests", with the address
  # below: a term that is in a commit's or a tag's own lines and nowhere else is not this
  # check's subject. (The control: the same term in a message is found.)
  redact_setup $'Script Tests\r\nmade-up-person@users.noreply.github.com\r\n'
  redact_remote
  redact_commit "nothing to see here" "a made-up commit"
  git -C "$repo" tag -a made-up-tag -m "a made-up tag"
  call git -C "$repo" cat-file tag made-up-tag
  expect_in "$out" "tagger Script Tests <made-up-person@users.noreply.github.com>" "the tag's own lines"
  printf 'refs/tags/made-up-tag %s refs/tags/made-up-tag %s\n' "$(git -C "$repo" rev-parse made-up-tag)" "$zero_id" >"$t/refs"
  redact_run --commits HEAD~1..HEAD
  expect_status 0
  expect_out "redaction-check: clean (commits: 1, file versions: 1)"
  redact_run --pre-push origin --pushed-refs "$t/refs"
  expect_status 0
  expect_out "redaction-check: clean (commits to publish: 1, file versions: 1)"
  redact_commit "nothing here either" "a message that names made-up-person@users.noreply.github.com"
  redact_run --commits HEAD~1..HEAD
  expect_status 1
  expect_err "(term #1)"
}

test_sad_redaction_check_stops_on_a_range_it_cannot_use() {
  redact_setup "$crlf_terms"
  redact_run --range no-such-ref..HEAD
  expect_status 2
  expect_err "unusable range: no-such-ref..HEAD"
  expect_no_out "redaction-check: clean"
  # An option is no range: nothing but a revision is passed on to git.
  redact_run --commits --all
  expect_status 2
  expect_no_out "redaction-check: clean"
}

# --- a commit message ---------------------------------------------------------------------

test_sad_redaction_check_reads_a_commit_message_file() {
  redact_setup "$crlf_terms"
  printf 'a made-up subject\n\nwith qamadeuplast91 in the body\n' >"$t/message"
  redact_run --message-file "$t/message"
  expect_status 1
  expect_err "possible leak in the commit message (term #4)"
  printf 'a made-up subject\n\nand a clean body\n' >"$t/message"
  redact_run --message-file "$t/message"
  expect_status 0
  expect_out "redaction-check: clean (the commit message)"
}

test_sad_redaction_check_stops_without_the_message_file() {
  redact_setup "$crlf_terms"
  redact_run --message-file "$t/no-such-file"
  expect_status 2
  expect_err "cannot read the message file"
  expect_no_out "redaction-check: clean"
}

# --- what a push would publish ------------------------------------------------------------

test_sad_redaction_check_refuses_a_push_whose_earlier_commit_held_a_term() {
  redact_setup "$crlf_terms"
  redact_remote
  local base
  base=$(git -C "$repo" rev-parse HEAD)
  redact_commit "text with qamadeupfirst91 in it" "add the notes"
  redact_commit "nothing to see here" "tidy the notes"
  printf 'refs/heads/main %s refs/heads/main %s\n' "$(git -C "$repo" rev-parse HEAD)" "$base" >"$t/refs"
  redact_run --pre-push origin --pushed-refs "$t/refs"
  expect_status 1
  expect_err "possible leak in leak.txt (term #0)"
  expect_no_out "redaction-check: clean"
}

test_happy_redaction_check_reads_only_what_the_remote_does_not_have() {
  redact_setup "$crlf_terms"
  # A term that is on the remote already is not this push's to answer for.
  redact_commit "text with qamadeupfirst91 in it" "published before" old.txt
  redact_remote
  local base
  base=$(git -C "$repo" rev-parse HEAD)
  redact_commit "nothing to see here" "a made-up commit"
  printf 'refs/heads/main %s refs/heads/main %s\n' "$(git -C "$repo" rev-parse HEAD)" "$base" >"$t/refs"
  redact_run --pre-push origin --pushed-refs "$t/refs"
  expect_status 0
  expect_out "redaction-check: clean (commits to publish: 1, file versions: 1)"
}

test_sad_redaction_check_reads_a_new_branch_from_where_it_left_the_remote() {
  redact_setup "$crlf_terms"
  redact_remote
  git -C "$repo" checkout -q -b topic
  redact_commit "nothing to see here" "a made-up commit"
  printf 'refs/heads/topic %s refs/heads/topic %s\n' "$(git -C "$repo" rev-parse HEAD)" "$zero_id" >"$t/refs"
  redact_run --pre-push origin --pushed-refs "$t/refs"
  expect_status 0
  expect_out "redaction-check: clean (commits to publish: 1, file versions: 1)"
  redact_commit "text with qamadeupmiddle91 in it" "another made-up commit"
  printf 'refs/heads/topic %s refs/heads/topic %s\n' "$(git -C "$repo" rev-parse HEAD)" "$zero_id" >"$t/refs"
  redact_run --pre-push origin --pushed-refs "$t/refs"
  expect_status 1
  expect_err "possible leak in leak.txt (term #1)"
}

test_sad_redaction_check_reads_everything_for_a_remote_it_knows_no_branch_of() {
  redact_setup "$crlf_terms"
  redact_commit "text with qamadeupfirst91 in it" "published before" old.txt
  redact_remote
  redact_commit "nothing to see here" "a made-up commit"
  printf 'refs/heads/main %s refs/heads/main %s\n' "$(git -C "$repo" rev-parse HEAD)" "$zero_id" >"$t/refs"
  # Not origin: for this remote nothing is known to be there, and the address is not printed
  # (an address may hold a password).
  redact_run --pre-push "https://made-up-user:made-up-password@example.invalid/made-up.git" --pushed-refs "$t/refs"
  expect_status 1
  expect_err "possible leak in old.txt (term #0)"
  expect_no_output "made-up-password"
}

test_edge_redaction_check_has_nothing_to_read_for_a_deleted_ref_or_no_ref() {
  redact_setup "$crlf_terms"
  redact_remote
  printf '(delete) %s refs/heads/gone %s\n' "$zero_id" "$(git -C "$repo" rev-parse HEAD)" >"$t/refs"
  redact_run --pre-push origin --pushed-refs "$t/refs"
  expect_status 0
  expect_out "redaction-check: clean (commits to publish: 0, file versions: 0)"
  : >"$t/refs"
  redact_run --pre-push origin --pushed-refs "$t/refs"
  expect_status 0
  expect_out "redaction-check: clean (commits to publish: 0, file versions: 0)"
}

test_edge_redaction_check_reads_a_last_line_without_a_line_end_and_a_carriage_return() {
  redact_setup "$crlf_terms"
  redact_remote
  local base
  base=$(git -C "$repo" rev-parse HEAD)
  redact_commit "text with qamadeupafter91 in it" "a made-up commit"
  printf 'refs/heads/main %s refs/heads/main %s\r' "$(git -C "$repo" rev-parse HEAD)" "$base" >"$t/refs"
  redact_run --pre-push origin --pushed-refs "$t/refs"
  expect_status 1
  expect_err "possible leak in leak.txt (term #3)"
}

test_sad_redaction_check_reads_the_message_of_a_pushed_annotated_tag() {
  redact_setup "$crlf_terms"
  redact_remote
  git -C "$repo" tag -a made-up-tag -m "a tag with qamadeupafter91 in its message"
  printf 'refs/tags/made-up-tag %s refs/tags/made-up-tag %s\n' "$(git -C "$repo" rev-parse made-up-tag)" "$zero_id" >"$t/refs"
  redact_run --pre-push origin --pushed-refs "$t/refs"
  expect_status 1
  expect_err "possible leak in the message of the tag refs/tags/made-up-tag (term #3)"
}

test_sad_redaction_check_stops_on_a_pushed_ref_it_cannot_read() {
  redact_setup "$crlf_terms"
  redact_remote
  printf 'refs/heads/main %s refs/heads/main %s\n' 1111111111111111111111111111111111111111 "$zero_id" >"$t/refs"
  redact_run --pre-push origin --pushed-refs "$t/refs"
  expect_status 2
  expect_err "cannot read what refs/heads/main points at; not clean"
  expect_no_out "redaction-check: clean"
}

test_sad_redaction_check_stops_without_the_pushed_refs_or_with_two_things_to_read() {
  redact_setup "$crlf_terms"
  redact_run --pre-push origin --pushed-refs "$t/no-such-file"
  expect_status 2
  expect_err "cannot read the pushed refs file"
  redact_run --pre-push origin
  expect_status 2
  expect_err "--pre-push needs --pushed-refs"
  : >"$t/refs"
  redact_run --pushed-refs "$t/refs"
  expect_status 2
  expect_err "--pushed-refs goes with --pre-push"
  redact_run --commits HEAD --message-file "$t/refs"
  expect_status 2
  expect_err "give one of --commits, --message-file, and --pre-push"
  redact_run --commits HEAD --range HEAD
  expect_status 2
  expect_err "--range is the older name of --commits"
  expect_no_out "redaction-check: clean"
}

# --- the identity guard (a term list is configured) ---------------------------------------------
# The throwaway repository's own user.email is a made-up no-reply address (redact_setup); a test of
# the guard changes it to one that is not. No address is ever in the output.

test_sad_redaction_check_refuses_the_next_commit_when_its_author_or_committer_is_not_a_noreply_address() {
  redact_setup "$crlf_terms"
  redact_stage "nothing to see here"
  git -C "$repo" config user.email made-up-real-person@example.invalid
  redact_run
  expect_status 1
  expect_err "identity: the author or committer address of the commit being made does not end in @users.noreply.github.com"
  expect_no_out "redaction-check: clean"
  expect_no_output "made-up-real-person"
  # Only the author is not a no-reply address (a made-up --author, as git commit gives it).
  git -C "$repo" config user.email made-up-person@users.noreply.github.com
  GIT_AUTHOR_EMAIL=made-up-author@example.invalid redact_run
  expect_status 1
  expect_err "the commit being made"
  expect_no_output "made-up-author"
  # And only the committer.
  GIT_COMMITTER_EMAIL=made-up-committer@example.invalid redact_run
  expect_status 1
  expect_no_output "made-up-committer"
  # The control: a no-reply address passes.
  redact_run
  expect_status 0
  expect_out "redaction-check: clean (staged files: 1)"
}

test_sad_redaction_check_refuses_a_commit_of_a_range_by_its_id_and_never_prints_the_address() {
  redact_setup "$crlf_terms"
  redact_commit "nothing to see here" "a made-up commit"
  git -C "$repo" config user.email made-up-real-person@example.invalid
  redact_commit "nothing here either" "another made-up commit" other.txt
  git -C "$repo" config user.email made-up-person@users.noreply.github.com
  redact_commit "and nothing here" "a third made-up commit" third.txt
  redact_run --commits HEAD~3..HEAD
  expect_status 1
  expect_err "the author or committer address of commit $(git -C "$repo" rev-parse --short=10 HEAD~1)"
  expect_no_err "commit $(git -C "$repo" rev-parse --short=10 HEAD) "
  expect_no_err "commit $(git -C "$repo" rev-parse --short=10 HEAD~2) "
  expect_no_out "redaction-check: clean"
  expect_no_output "made-up-real-person"
  redact_run --commits HEAD~1..HEAD
  expect_status 0
  expect_out "redaction-check: clean (commits: 1, file versions: 1)"
}

test_edge_redaction_check_takes_githubs_own_committer_in_a_commit_already_made_and_not_in_the_next_one() {
  redact_setup "$crlf_terms"
  GIT_COMMITTER_EMAIL=noreply@github.com redact_commit "nothing to see here" "a made-up merge by the web flow"
  redact_run --commits HEAD~1..HEAD
  expect_status 0
  expect_out "redaction-check: clean (commits: 1, file versions: 1)"
  # An author of that address is not a user's no-reply address.
  GIT_AUTHOR_EMAIL=noreply@github.com redact_commit "nothing here either" "a made-up commit" other.txt
  redact_run --commits HEAD~1..HEAD
  expect_status 1
  expect_err "the author or committer address of commit"
  # The commit being made takes only the users.noreply form.
  redact_stage "a third file"
  GIT_COMMITTER_EMAIL=noreply@github.com redact_run
  expect_status 1
}

test_sad_redaction_check_reads_only_the_commits_a_push_publishes_for_the_identity() {
  redact_setup "$crlf_terms"
  git -C "$repo" config user.email made-up-real-person@example.invalid
  redact_commit "nothing to see here" "a made-up commit the remote has"
  redact_remote
  git -C "$repo" config user.email made-up-person@users.noreply.github.com
  redact_commit "nothing here either" "a made-up commit to publish" other.txt
  printf 'refs/heads/main %s refs/heads/main %s\n' "$(git -C "$repo" rev-parse HEAD)" "$(git -C "$repo" rev-parse origin/main)" >"$t/refs"
  redact_run --pre-push origin --pushed-refs "$t/refs"
  expect_status 0
  expect_out "redaction-check: clean (commits to publish: 1, file versions: 1)"
  # The same commit, made by an address that is not a no-reply one, is refused before it is published.
  git -C "$repo" reset -q --hard HEAD~1
  git -C "$repo" config user.email made-up-real-person@example.invalid
  redact_commit "nothing here either" "a made-up commit to publish" other.txt
  printf 'refs/heads/main %s refs/heads/main %s\n' "$(git -C "$repo" rev-parse HEAD)" "$(git -C "$repo" rev-parse origin/main)" >"$t/refs"
  redact_run --pre-push origin --pushed-refs "$t/refs"
  expect_status 1
  expect_err "the author or committer address of commit $(git -C "$repo" rev-parse --short=10 HEAD)"
  expect_no_output "made-up-real-person"
}

test_edge_redaction_check_does_not_guard_the_identity_where_no_term_list_is_configured() {
  own_repo
  git -C "$repo" config user.email made-up-real-person@example.invalid
  redact_stage "nothing to see here"
  run_script redaction-check
  expect_status 0
  expect_out "term list not configured"
  expect_no_output "identity"
  redact_commit "nothing to see here" "a made-up commit" other.txt
  run_script redaction-check --commits HEAD~1..HEAD
  expect_status 0
  expect_no_output "identity"
}
