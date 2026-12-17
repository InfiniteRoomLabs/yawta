# shellcheck shell=bash
# shellcheck disable=SC2154 # t, repo, template, run_dir, repo_root, out, err, status, and the made-up values come from scripts/tests/run.sh and lib.sh, which source this file
# scripts/redaction-check.sh (task redact): greps the staged files, or a range's added lines,
# for the terms a resolver prints. The resolver here is made up: a file of this test's own
# (REDACTION_TERMS_RESOLVER) and a fake `uv` that runs it with bash, so the real term list is
# never read, and no term below is a real one. Terms are printed with CR LF line ends, as
# a Python resolver prints them on Windows (CLAUDE.md, Gotchas).

# The made-up list: terms 0, 1, 3, and 4 have no "==>" part; term 2 has one.
crlf_terms=$'qamadeupfirst91\r\nqamadeupmiddle91\r\nqamadeupother91==>a made-up label\r\nqamadeupafter91\r\nqamadeuplast91\r\n'

# redact_setup <terms text>: a copy of the repository, a resolver that prints the text as it
# is, and a fake uv first on PATH for the next run_script.
redact_setup() {
  own_repo
  mkdir -p "$t/tools/bin"
  printf '%s' "$1" >"$t/tools/terms.txt"
  # shellcheck disable=SC2016 # the resolver's line is expanded by the resolver's shell
  printf '%s\n' 'cat terms.txt' >"$t/tools/resolver.sh"
  # shellcheck disable=SC2016 # the fake's lines are expanded by the fake's shell
  printf '%s\n' '#!/bin/sh' 'shift' 'exec bash "$@"' >"$t/tools/bin/uv"
  chmod +x "$t/tools/bin/uv"
}

# redact_stage <content>: a file with this content, staged.
redact_stage() {
  printf '%s\n' "$1" >"$repo/leak.txt"
  git -C "$repo" add leak.txt
}

# redact_run <redaction-check arguments...>
redact_run() {
  REDACTION_TERMS_RESOLVER="$t/tools/resolver.sh" PATH="$t/tools/bin:$PATH" run_script redaction-check "$@"
}

test_happy_redaction_check_is_clean_when_no_term_is_in_the_staged_files() {
  redact_setup "$crlf_terms"
  redact_stage "nothing to see here"
  redact_run
  expect_status 0
  expect_out "redaction-check: clean"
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

test_sad_redaction_check_is_not_clean_when_grep_fails() {
  redact_setup "$crlf_terms"
  redact_stage "text with qamadeupfirst91 in it"
  printf '%s\n' '#!/bin/sh' 'exit 2' >"$t/tools/bin/grep"
  chmod +x "$t/tools/bin/grep"
  redact_run
  expect_status 2
  expect_err "grep failed (status 2) on leak.txt; not clean"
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

test_edge_redaction_check_reads_the_added_lines_of_a_range_and_an_empty_range_is_clean() {
  redact_setup "$crlf_terms"
  redact_stage "text with qamadeupfirst91 in it"
  git -C "$repo" commit -q -m "a made-up commit"
  redact_run --range HEAD~1..HEAD
  expect_status 1
  expect_err "possible leak in leak.txt (term #0)"
  redact_run --range HEAD..HEAD
  expect_status 0
  expect_out "redaction-check: clean"
}

test_sad_redaction_check_stops_on_a_range_it_cannot_use() {
  redact_setup "$crlf_terms"
  redact_run --range no-such-ref..HEAD
  expect_status 2
  expect_err "unusable range: no-such-ref..HEAD"
  expect_no_out "redaction-check: clean"
}

test_edge_redaction_check_says_the_term_list_is_not_configured_without_a_resolver() {
  redact_setup "$crlf_terms"
  redact_stage "text with qamadeupfirst91 in it"
  REDACTION_TERMS_RESOLVER='' PATH="$t/tools/bin:$PATH" run_script redaction-check
  expect_status 0
  expect_out "redaction-check: term list not configured"
  REDACTION_TERMS_RESOLVER="$t/tools/no-such-resolver.sh" PATH="$t/tools/bin:$PATH" run_script redaction-check
  expect_status 0
  expect_out "redaction-check: term list not configured"
}

test_edge_redaction_check_says_so_when_the_resolver_prints_no_terms() {
  redact_setup ""
  redact_stage "text with qamadeupfirst91 in it"
  redact_run
  expect_status 0
  expect_out "redaction-check: no redaction terms configured"
}
