# shellcheck shell=bash
# shellcheck disable=SC2154 # t, repo, template, run_dir, repo_root, out, err, status, and the made-up values come from scripts/tests/run.sh and lib.sh, which source this file
# scripts/lib/release.sh: changelog_section, and scripts/changelog-section.sh (its task).
# The function runs in the test's own shell; the script through `usage bash`.

# A changelog in $t/c.md from stdin.
write_changelog() { cat >"$t/c.md"; }

good_section=$'### Added\n\n- something'

test_happy_changelog_section_prints_the_body_of_one_version() {
  write_changelog <<'EOF'
# Changelog

## [Unreleased]

## [0.2.0] - 2026-01-02

### Fixed

- two

## [0.1.0] - 2026-01-01

### Added

- one
EOF
  call changelog_section 0.2.0 "$t/c.md"
  expect_status 0
  expect_eq "$out" $'### Fixed\n\n- two' "the body stops at the next heading and loses the blank lines around it"
  expect_raw_out $'### Fixed\n\n- two\n'
  printf '## [0.2.0] - 2026-01-02\n\n\n- two\n\n\n## [0.1.0] - 2026-01-01\n\n- one\n' >"$t/d.md"
  call changelog_section 0.2.0 "$t/d.md"
  expect_raw_out $'- two\n'
  call changelog_section 0.1.0 "$t/c.md"
  expect_eq "$out" $'### Added\n\n- one' "the last section runs to the end of the file"
}

test_happy_changelog_section_prints_unreleased_when_it_has_an_entry() {
  write_changelog <<'EOF'
## [Unreleased]

- an entry

## [0.1.0] - 2026-01-01

- one
EOF
  call changelog_section Unreleased "$t/c.md"
  expect_status 0
  expect_eq "$out" "- an entry" "the Unreleased body"
}

test_sad_changelog_section_refuses_an_empty_unreleased() {
  write_changelog <<'EOF'
## [Unreleased]

## [0.1.0] - 2026-01-01

- one
EOF
  call changelog_section Unreleased "$t/c.md"
  expect_status 1
  expect_err "the [Unreleased] section of $t/c.md is empty"
}

test_sad_changelog_section_refuses_a_version_without_a_section() {
  write_changelog <<<"$(printf '## [0.1.0] - 2026-01-01\n\n- one')"
  call changelog_section 0.1.1 "$t/c.md"
  expect_status 1
  expect_err "has no section for [0.1.1]"
}

test_edge_changelog_section_does_not_take_a_longer_version_for_a_shorter_one() {
  write_changelog <<<"$(printf '## [0.1.10] - 2026-01-01\n\n- ten')"
  call changelog_section 0.1.1 "$t/c.md"
  expect_status 1
  expect_err "has no section for [0.1.1]"
  expect_no_out "ten"
}

test_sad_changelog_section_refuses_a_section_with_only_headings() {
  write_changelog <<'EOF'
## [0.1.0] - 2026-01-01

### Added

### Fixed

## [0.0.9] - 2026-01-01

- older
EOF
  call changelog_section 0.1.0 "$t/c.md"
  expect_status 1
  expect_err "the [0.1.0] section of $t/c.md is empty"
}

test_sad_changelog_section_refuses_a_section_of_only_blank_lines() {
  printf '## [0.1.0] - 2026-01-01\n\n   \n\t\n' >"$t/c.md"
  call changelog_section 0.1.0 "$t/c.md"
  expect_status 1
  expect_err "is empty"
}

test_sad_changelog_section_refuses_a_section_that_appears_twice() {
  write_changelog <<'EOF'
## [0.1.0] - 2026-01-01

- one

## [0.1.0] - 2026-01-02

- again
EOF
  call changelog_section 0.1.0 "$t/c.md"
  expect_status 1
  expect_err "has 2 sections for [0.1.0]; it must have one"
  expect_no_out "one"
}

test_sad_changelog_section_refuses_two_unreleased_headings() {
  write_changelog <<'EOF'
## [Unreleased]

- one

## [Unreleased]

- two
EOF
  call changelog_section Unreleased "$t/c.md"
  expect_status 1
  expect_err "has 2 sections for [Unreleased]"
}

test_sad_changelog_section_refuses_a_heading_without_a_date() {
  write_changelog <<'EOF'
## [0.1.0]

- one
EOF
  call changelog_section 0.1.0 "$t/c.md"
  expect_status 1
  expect_err "a release section is headed \"## [0.1.0] - YYYY-MM-DD\""
}

test_sad_changelog_section_refuses_a_date_that_is_not_a_date() {
  write_changelog <<'EOF'
## [0.1.0] - 2026-1-1

- one
EOF
  call changelog_section 0.1.0 "$t/c.md"
  expect_status 1
  expect_err "a release section is headed"
  write_changelog <<'EOF'
## [0.1.0] - yesterday

- one
EOF
  call changelog_section 0.1.0 "$t/c.md"
  expect_status 1
}

test_edge_changelog_section_reads_a_file_with_crlf_line_ends() {
  printf '## [Unreleased]\r\n\r\n## [0.1.0] - 2026-01-01\r\n\r\n### Added\r\n\r\n- one\r\n\r\n## [0.0.9] - 2026-01-01\r\n\r\n- older\r\n' >"$t/c.md"
  call changelog_section 0.1.0 "$t/c.md"
  expect_status 0
  expect_eq "$out" $'### Added\n\n- one' "the body, without carriage returns"
  note_assert
  [[ "$out" != *$'\r'* ]] || note_failure "a carriage return is left in the body"
  call changelog_section Unreleased "$t/c.md"
  expect_status 1
  expect_err "is empty"
}

test_corner_changelog_section_reads_a_heading_that_ends_in_a_carriage_return_at_the_end_of_the_file() {
  # A carriage return with no line feed after it is not a CRLF pair, so Git Bash's tools keep it
  # (they drop the CR of a CRLF): this is the form of the case that shows the strip on Windows too.
  printf '## [Unreleased]\r' >"$t/c.md"
  call changelog_section Unreleased "$t/c.md"
  expect_status 1
  expect_err "the [Unreleased] section of $t/c.md is empty"
  printf '## [0.1.0] - 2026-01-01\r' >"$t/c.md"
  call changelog_section 0.1.0 "$t/c.md"
  expect_status 1
  expect_err "the [0.1.0] section of $t/c.md is empty"
}

test_corner_changelog_section_reads_a_last_line_without_a_line_end() {
  printf '## [0.1.0] - 2026-01-01\n\n- one' >"$t/c.md"
  call changelog_section 0.1.0 "$t/c.md"
  expect_status 0
  expect_eq "$out" "- one" "the last line"
}

test_sad_changelog_section_refuses_a_missing_file() {
  call changelog_section 0.1.0 "$t/nothing.md"
  expect_status 1
  expect_err "changelog: no file $t/nothing.md"
}

test_raging_changelog_section_refuses_what_is_not_a_version() {
  write_changelog <<<"$(printf '## [0.1.0] - 2026-01-01\n\n- one')"
  local arg
  for arg in v0.1.0 0.1 0.1.0-rc.1 "" unreleased "0.1.0 " ".*"; do
    call changelog_section "$arg" "$t/c.md"
    expect_status 1
    expect_err "is neither a version (major.minor.patch) nor 'Unreleased'"
  done
}

test_edge_changelog_section_names_the_file_by_the_third_argument() {
  write_changelog <<<"$(printf '## [0.1.0] - 2026-01-01\n\n### Added')"
  call changelog_section 0.1.0 "$t/c.md" "CHANGELOG.md at v0.1.0"
  expect_status 1
  expect_err "the [0.1.0] section of CHANGELOG.md at v0.1.0 is empty"
  expect_no_err "$t"
}

# --- the script: scripts/changelog-section.sh (task changelog:section) -----------------

test_happy_changelog_section_script_reads_changelog_md_of_the_repository() {
  run_script changelog-section 0.1.0
  expect_status 0
  expect_eq "$out" "$good_section" "the section of the committed changelog"
}

test_happy_changelog_section_script_takes_a_file_relative_to_the_repository_root() {
  own_repo
  mkdir "$repo/notes"
  printf '## [0.7.0] - 2026-02-02\n\n- from a file\n' >"$repo/notes/c.md"
  run_in "$t" changelog-section 0.7.0 --file notes/c.md
  expect_status 0
  expect_eq "$out" "- from a file" "the section of notes/c.md"
}

test_happy_changelog_section_script_takes_an_absolute_file() {
  printf '## [0.7.0] - 2026-02-02\n\n- from an absolute path\n' >"$t/c.md"
  run_script changelog-section 0.7.0 --file "$t/c.md"
  expect_status 0
  expect_eq "$out" "- from an absolute path" "the section of the absolute file"
}

test_sad_changelog_section_script_fails_with_the_reason() {
  run_script changelog-section 9.9.9
  expect_status 1
  expect_err "has no section for [9.9.9]"
  run_script changelog-section v0.1.0
  expect_status 1
  expect_err "is neither a version"
}

test_sad_changelog_section_script_needs_a_version() {
  run_script changelog-section
  note_assert
  [ "$status" -ne 0 ] || note_failure "without a version the script must fail"
  expect_no_out "###"
}
