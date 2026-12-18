# shellcheck shell=bash
# shellcheck disable=SC2016 # the hostile labels of the raging test are literal text: their $( and backquotes are not meant to expand
# shellcheck disable=SC2154 # t, repo, template, run_dir, repo_root, out, err, status, and the made-up values come from scripts/tests/run.sh and lib.sh, which source this file
# scripts/kpi.sh (task kpi): the table of the process, read from the issue database through
# `bd sql --csv`. The database is the fake bd's answers (lib.sh: bd_answer), made up; the fake
# fails the test on any call that is not one SELECT, so a script that wrote anything, or asked
# for anything but these four answers, goes red.

# kpi_fixture: three phases (one with its counts in its metadata, one with finding issues, one not
# started), six findings (one with no phase), four red runs (one with no phase), three waiting
# owner issues. The expected table is in test_happy_kpi_prints_one_row_per_phase.
kpi_fixture() {
  bd_answer phases 'id,phase,status,basis,days,has_meta,cr_b,cr_a,si_b,si_a,se_b,se_a,qa_b,qa_a' \
    'i1,1,closed,created,0.0,1,1,2,0,0,0,1,0,0' \
    'i2,9.1.1,closed,claimed,2.5,0,0,0,0,0,0,0,0,0' \
    'i3,10,open,created,<nil>,0,0,0,0,0,0,0,0,0' \
    'i4,2,closed,claimed,1.2,0,0,0,0,0,0,0,0,0'
  bd_answer findings 'id,phase,lane,sev,outcome' \
    'f1,9.1.1,code-review,blocking,fixed' \
    'f2,9.1.1,code-review,advisory,fixed' \
    'f3,9.1.1,code-review,advisory,declined' \
    'f4,9.1.1,security,blocking,open' \
    'f5,9.1.1,qa,advisory,fixed' \
    'f6,<nil>,qa,advisory,open'
  bd_answer reds 'id,phase,cause' \
    'r1,9.1.1,flaky-test' \
    'r2,9.1.1,ci-flake' \
    'r3,9.1.1,flaky-test' \
    'r4,<nil>,machine'
  bd_answer owner 'id,kind,age_days' \
    'o1,owner-action,3' \
    'o2,owner-decision,10' \
    'o3,owner-decision,5'
}

# kpi_row <phase>: that phase's row of the table with each run of spaces made one.
kpi_row() {
  awk -v ph="$1" '$1 == ph { gsub(/ +/, " "); print }' <<<"$out"
}

test_happy_kpi_prints_one_row_per_phase_in_phase_order() {
  kpi_fixture
  run_script kpi
  expect_status 0
  expect_eq "$(kpi_row 1)" "1 closed 0.0* 1+2 0+0 0+1 0+0 - - - 0 0 0 0" "the row of Phase 1 (counts from its metadata)"
  expect_eq "$(kpi_row 2)" "2 closed 1.2 0+0 0+0 0+0 0+0 0 0 0 0 0 0 0" "the row of Phase 2"
  expect_eq "$(kpi_row 9.1.1)" "9.1.1 closed 2.5 1+2 0+0 1+0 0+1 3 1 1 0 2 1 0" "the row of Phase 9.1.1 (counts from its issues)"
  expect_eq "$(kpi_row 10)" "10 open - 0+0 0+0 0+0 0+0 0 0 0 0 0 0 0" "the row of Phase 10, not started"
  expect_eq "$(kpi_row '(none)')" "(none) - - 0+0 0+0 0+0 0+1 0 0 1 1 0 0 0" "the row of what has no phase"
  # Numeric order of the dotted names, not the order of the text, and the unassigned row last.
  expect_eq "$(awk 'NR > 1 && NF == 14 && $2 ~ /^(closed|open|-)$/ { printf "%s ", $1 }' <<<"$out")" "1 2 9.1.1 10 (none) " "the order of the rows"
  expect_out "waiting on the owner: 3 open (owner-action 1, owner-decision 2); oldest 10 days, average 6 days"
}

test_happy_kpi_asks_the_database_four_questions_and_only_selects() {
  kpi_fixture
  run_script kpi
  expect_status 0
  fake_calls bd
  # A query spans lines; the call starts at "sql". The fake fails the test on any call that is not one SELECT.
  expect_eq "$(grep -c '^sql ' <<<"$calls")" 4 "the calls made"
  expect_eq "$(grep -c '^sql --csv SELECT ' <<<"$calls")" 4 "the SELECTs sent"
  # Ids, labels, and numbers: no issue text is read, so none can be printed.
  expect_no_call bd "title"
  expect_no_call bd "description"
  expect_no_call bd "notes"
}

test_happy_kpi_writes_nothing() {
  local before after
  kpi_fixture
  own_repo
  before=$(cd "$repo" && find . -path ./.git -prune -o -type f -print | sort && git status --porcelain)
  run_script kpi
  expect_status 0
  after=$(cd "$repo" && find . -path ./.git -prune -o -type f -print | sort && git status --porcelain)
  expect_eq "$after" "$before" "the files of the repository after the run"
}

test_happy_kpi_limits_the_table_to_one_phase_on_request() {
  kpi_fixture
  run_script kpi --phase 9.1.1
  expect_status 0
  expect_eq "$(kpi_row 9.1.1)" "9.1.1 closed 2.5 1+2 0+0 1+0 0+1 3 1 1 0 2 1 0" "the row of Phase 9.1.1"
  expect_eq "$(kpi_row 1)" "" "another phase's row"
  expect_out "waiting on the owner: 3 open"
}

test_sad_kpi_says_there_is_no_such_phase_and_fails() {
  kpi_fixture
  run_script kpi --phase 9.1.2
  expect_status 1
  expect_err "kpi: no such phase: 9.1.2"
  expect_eq "$out" "" "what was printed"
}

test_happy_kpi_says_what_the_days_of_the_early_phases_are() {
  kpi_fixture
  run_script kpi
  expect_status 0
  expect_out "days of Phases 0 to 9.1: those issues were filed after the phases ran"
}

test_edge_kpi_reads_answers_that_end_their_lines_with_crlf() {
  kpi_fixture
  : >"$t/bd/crlf"
  run_script kpi
  expect_status 0
  expect_eq "$(kpi_row 9.1.1)" "9.1.1 closed 2.5 1+2 0+0 1+0 0+1 3 1 1 0 2 1 0" "the row of Phase 9.1.1"
}

test_edge_kpi_says_when_nobody_waits_on_the_owner() {
  kpi_fixture
  bd_answer owner 'id,kind,age_days'
  run_script kpi
  expect_status 0
  expect_out "waiting on the owner: 0 open (owner-action 0, owner-decision 0); oldest 0 days, average 0 days"
}

test_sad_kpi_fails_and_says_so_when_bd_cannot_connect() {
  kpi_fixture
  : >"$t/bd/unreachable"
  run_script kpi
  expect_status 1
  expect_err "kpi: bd cannot read the issue database; run"
  # bd's own message can name the issue server: it is never repeated.
  expect_no_output "connection refused"
  expect_no_output "dial tcp"
  expect_eq "$out" "" "what was printed"
}

test_sad_kpi_fails_when_the_database_holds_no_phase() {
  bd_empty
  run_script kpi
  expect_status 1
  expect_err "holds no phase issue"
}

test_sad_kpi_fails_on_an_answer_that_is_not_the_one_asked_for() {
  kpi_fixture
  bd_answer phases 'id,title' 'x,something else'
  run_script kpi
  expect_status 1
  expect_err "something else than the rows asked for"
}

test_raging_kpi_prints_a_hostile_label_as_text_and_runs_nothing() {
  kpi_fixture
  bd_answer findings 'id,phase,lane,sev,outcome' \
    'f1,9.1.1,$(touch pwned),blocking,fixed' \
    'f2,`touch pwned2`,qa,advisory,open'
  own_repo
  run_script kpi
  expect_status 0
  expect_no_path "$repo/pwned"
  expect_no_path "$repo/pwned2"
  expect_no_path "$PWD/pwned"
  expect_eq "$(kpi_row 9.1.1)" "9.1.1 closed 2.5 0+0 0+0 0+0 0+0 1 0 0 0 2 1 0" "the row of Phase 9.1.1: the finding of an unknown lane is counted by what became of it, in no lane"
}
