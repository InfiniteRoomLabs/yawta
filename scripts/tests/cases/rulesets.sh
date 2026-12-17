# shellcheck shell=bash
# shellcheck disable=SC2154 # t, repo, template, run_dir, repo_root, out, err, status, and the made-up values come from scripts/tests/run.sh and lib.sh, which source this file
# scripts/rulesets.sh (task rulesets): applies .github/rulesets/*.json and the merge settings
# through `gh api`. gh is the fake of scripts/tests/fakes: it answers from the rules a test
# gives it, and any write it is asked for is recorded, never made. The throwaway repository
# holds two ruleset files, main.json and tag-creation.json (see run.sh).

# Every run names a made-up repository (--repo), so a gh other than the fake that ever
# answered could not change the real one; one dry run reads the default.
api_repo=example-owner/example-repo
default_repo=InfiniteRoomLabs/yawta

# What the API returns for each file: the file's own fields, in another key order, plus
# fields the API adds by itself (id, source, timestamps).
api_main='{"updated_at":"2026-01-01T00:00:00Z","id":101,"source_type":"Repository","name":"main","target":"branch","enforcement":"active","bypass_actors":[],"conditions":{"ref_name":{"exclude":[],"include":["~DEFAULT_BRANCH"]}},"rules":[{"type":"deletion"},{"type":"non_fast_forward"},{"type":"required_linear_history"}]}'
api_tag='{"id":102,"source_type":"Repository","name":"tag-creation","target":"tag","enforcement":"active","bypass_actors":[],"conditions":{"ref_name":{"exclude":[],"include":["refs/tags/v*"]}},"rules":[{"type":"creation"}]}'

# gh_knows_rulesets <main ids> <tag ids> <main json> <tag json> [repo]: the answers of a
# repository whose rulesets have these ids ("" for none) and JSON.
gh_knows_rulesets() {
  local repo_name=${5:-$api_repo}
  gh_rule "api --paginate repos/$repo_name/rulesets* *name == \"main\"*" 0 "$1"
  gh_rule "api --paginate repos/$repo_name/rulesets* *name == \"tag-creation\"*" 0 "$2"
  gh_rule "api repos/$repo_name/rulesets/101" 0 "$3"
  gh_rule "api repos/$repo_name/rulesets/102" 0 "$4"
  gh_rule "api --method PUT repos/$repo_name/rulesets/*" 0 '    updated: id 101, enforcement active, 3 rules\n'
  gh_rule "api --method POST repos/$repo_name/rulesets --input *" 0 '    created: id 103, enforcement active, 1 rules\n'
  gh_rule "api repos/$repo_name --jq *" 0 '{"allow_merge_commit":true,"allow_squash_merge":true,"allow_rebase_merge":true,"delete_branch_on_merge":false}\n'
  gh_rule "api --method PATCH repos/$repo_name *" 0 '{"allow_merge_commit":true,"allow_squash_merge":false,"allow_rebase_merge":false,"delete_branch_on_merge":true}\n'
  gh_rule "api --paginate repos/$repo_name/rulesets* *" 0 '  main (id 101): branch, active\n'
}

# gh_knows_both: both rulesets exist and equal the files.
gh_knows_both() { gh_knows_rulesets $'101\n' $'102\n' "$api_main" "$api_tag"; }

test_happy_dry_run_reads_and_reports_rulesets_that_equal_their_files() {
  gh_knows_both
  run_script rulesets --dry-run --repo "$api_repo"
  expect_status 0
  expect_out "rulesets: repository $api_repo, dry run: nothing is changed"
  expect_out "ruleset main (id 101): update from .github/rulesets/main.json"
  expect_out "ruleset tag-creation (id 102): update from .github/rulesets/tag-creation.json"
  expect_eq "$(grep -c 'the same as the file' <<<"$out")" 2 "both rulesets read as the same"
  expect_no_out "differs from the file"
  expect_out 'settings want: {"allow_merge_commit":true,"allow_squash_merge":false,"allow_rebase_merge":false,"delete_branch_on_merge":true}'
  expect_no_writes
}

test_edge_dry_run_calls_rules_in_another_order_the_same() {
  # The API need not return the rules in the order of the file (Phase 3 QA finding 7).
  local reordered=${api_main/'"rules":[{"type":"deletion"},{"type":"non_fast_forward"},{"type":"required_linear_history"}]'/'"rules":[{"type":"required_linear_history"},{"type":"deletion"},{"type":"non_fast_forward"}]'}
  expect_not_in "$reordered" '"rules":[{"type":"deletion"}' "the fixture really is reordered"
  gh_knows_rulesets $'101\n' $'102\n' "$reordered" "$api_tag"
  run_script rulesets --dry-run --repo "$api_repo"
  expect_status 0
  expect_eq "$(grep -c 'the same as the file' <<<"$out")" 2 "both rulesets read as the same"
  expect_no_out "rules now:"
}

test_sad_dry_run_shows_a_changed_enforcement() {
  gh_knows_rulesets $'101\n' $'102\n' "${api_main/'"enforcement":"active"'/'"enforcement":"evaluate"'}" "$api_tag"
  run_script rulesets --dry-run --repo "$api_repo"
  expect_status 0
  expect_out '    enforcement now:  "evaluate"'
  expect_out '    enforcement file: "active"'
  expect_out "differs from the file as shown"
  expect_eq "$(grep -c 'the same as the file' <<<"$out")" 1 "the other ruleset still reads as the same"
}

test_sad_dry_run_shows_a_changed_parameter_of_a_rule() {
  own_repo
  printf '%s' '{"name":"main","target":"branch","enforcement":"active","bypass_actors":[],"conditions":{"ref_name":{"include":["~DEFAULT_BRANCH"],"exclude":[]}},"rules":[{"type":"pull_request","parameters":{"required_approving_review_count":1}},{"type":"deletion"}]}' >"$repo/.github/rulesets/main.json"
  gh_knows_rulesets $'101\n' $'102\n' '{"id":101,"name":"main","target":"branch","enforcement":"active","bypass_actors":[],"conditions":{"ref_name":{"include":["~DEFAULT_BRANCH"],"exclude":[]}},"rules":[{"type":"deletion"},{"type":"pull_request","parameters":{"required_approving_review_count":2,"dismiss_stale_reviews_on_push":false}}]}' "$api_tag"
  run_script rulesets --dry-run --repo "$api_repo"
  expect_status 0
  expect_out "    rules now:  "
  expect_out '"required_approving_review_count":2'
  expect_out '"required_approving_review_count":1'
  expect_no_out "dismiss_stale_reviews_on_push"
}

test_edge_dry_run_on_a_changed_tree_reads_the_files_and_says_so() {
  own_repo
  printf '\n' >>"$repo/.github/rulesets/tag-creation.json"
  gh_knows_both
  run_script rulesets --dry-run --repo "$api_repo"
  expect_status 0
  expect_out "rulesets: the files in the working tree, which differs from commit "
  expect_no_writes
}

test_happy_apply_updates_creates_and_sets_the_merge_settings() {
  gh_knows_rulesets $'101\n' "" "$api_main" "$api_tag"
  run_script rulesets --repo "$api_repo"
  expect_status 0
  expect_out "rulesets: the files of commit $(git -C "$repo" rev-parse HEAD) (main)"
  expect_out "ruleset main (id 101): update from .github/rulesets/main.json"
  expect_out "ruleset tag-creation: create from .github/rulesets/tag-creation.json (no ruleset has that name)"
  expect_out "    updated: id 101, enforcement active, 3 rules"
  expect_out "    created: id 103, enforcement active, 1 rules"
  expect_out "settings set:  "
  expect_call gh "api --method PUT repos/$api_repo/rulesets/101 --input .github/rulesets/main.json"
  expect_call gh "api --method POST repos/$api_repo/rulesets --input .github/rulesets/tag-creation.json"
  expect_call gh "api --method PATCH repos/$api_repo -F allow_merge_commit=true -F allow_squash_merge=false -F allow_rebase_merge=false -F delete_branch_on_merge=true"
  expect_out "rulesets now:"
}

test_happy_dry_run_would_create_a_missing_ruleset_and_creates_nothing() {
  gh_knows_rulesets $'101\n' "" "$api_main" "$api_tag"
  run_script rulesets --dry-run --repo "$api_repo"
  expect_status 0
  expect_out "ruleset tag-creation: create from .github/rulesets/tag-creation.json (no ruleset has that name)"
  expect_no_writes
  expect_no_out "created:"
}

test_sad_apply_refuses_a_tree_that_differs_from_its_commit() {
  own_repo
  printf '\n' >>"$repo/.github/rulesets/main.json"
  gh_knows_both
  run_script rulesets --repo "$api_repo"
  expect_status 1
  expect_err "rulesets: the working tree differs from commit "
  expect_err "so the rulesets applied are the ones in a commit"
  expect_no_calls gh
}

test_sad_apply_refuses_two_rulesets_of_one_name() {
  gh_knows_rulesets $'101\n103\n' $'102\n' "$api_main" "$api_tag"
  run_script rulesets --repo "$api_repo"
  expect_status 1
  expect_err "rulesets: 2 rulesets are named 'main'; remove the extra ones by hand first"
  expect_no_writes
}

test_raging_a_failed_read_of_the_rulesets_stops_the_script_before_any_write() {
  gh_rule "api --paginate repos/$api_repo/rulesets* *" 1 -
  run_script rulesets --repo "$api_repo"
  expect_status 1
  expect_err "fake gh: failing on purpose"
  expect_call gh "api --paginate repos/$api_repo/rulesets"
  expect_no_writes
  expect_no_out "settings"
  expect_no_out "created:"
}

test_raging_a_failed_read_of_one_ruleset_stops_the_script_before_any_write() {
  gh_rule "api --paginate repos/$api_repo/rulesets* *name == \"main\"*" 0 $'101\n'
  gh_rule "api repos/$api_repo/rulesets/101" 1 -
  run_script rulesets --repo "$api_repo"
  expect_status 1
  expect_err "fake gh: failing on purpose"
  expect_call gh "api repos/$api_repo/rulesets/101"
  expect_no_writes
  expect_no_out "updated:"
}

test_edge_carriage_returns_in_the_ids_of_gh_are_dropped() {
  # Windows jq ends each line with CR; an id kept with it names no ruleset.
  gh_knows_rulesets $'101\r\n' $'102\r\n' "$api_main" "$api_tag"
  run_script rulesets --dry-run --repo "$api_repo"
  expect_status 0
  expect_out "ruleset main (id 101): update from"
  expect_eq "$(grep -c 'the same as the file' <<<"$out")" 2 "both rulesets read as the same"
}

test_sad_a_file_that_is_not_json_is_refused_before_gh_is_asked() {
  own_repo
  printf '{ not json' >"$repo/.github/rulesets/aaa-broken.json"
  run_script rulesets --dry-run --repo "$api_repo"
  expect_status 1
  expect_err "rulesets: .github/rulesets/aaa-broken.json is not valid JSON"
  expect_no_calls gh
}

test_sad_a_ruleset_must_be_named_after_its_file() {
  own_repo
  printf '{"name":"main"}' >"$repo/.github/rulesets/aaa-other.json"
  run_script rulesets --dry-run --repo "$api_repo"
  expect_status 1
  expect_err "names the ruleset 'main'; it must be named after the file, 'aaa-other'"
  expect_no_calls gh
}

test_raging_a_ruleset_name_with_odd_characters_is_refused() {
  own_repo
  printf '{"name":"Bad_Name"}' >"$repo/.github/rulesets/Bad_Name.json"
  run_script rulesets --dry-run --repo "$api_repo"
  expect_status 1
  expect_err "ruleset name 'Bad_Name' must be lower-case letters, digits, and dashes"
  expect_no_calls gh
}

test_sad_no_ruleset_files_is_refused() {
  own_repo
  rm "$repo/.github/rulesets/main.json" "$repo/.github/rulesets/tag-creation.json"
  run_script rulesets --dry-run --repo "$api_repo"
  expect_status 1
  expect_err "rulesets: no ruleset files in .github/rulesets"
  expect_no_calls gh
}

test_raging_a_repository_that_is_not_owner_slash_name_is_refused() {
  local value
  # shellcheck disable=SC2016 # 'a/b$(id)' is hostile text that must reach the script as it is
  for value in "not-a-repo" "a/b;c" 'a/b$(id)'; do
    run_script rulesets --dry-run --repo "$value"
    expect_status 1
    expect_err "is not owner/name"
  done
  expect_no_calls gh
}

test_happy_without_repo_a_dry_run_reads_the_default_repository() {
  gh_knows_rulesets $'101\n' $'102\n' "$api_main" "$api_tag" "$default_repo"
  run_script rulesets --dry-run
  expect_status 0
  expect_out "rulesets: repository $default_repo, dry run: nothing is changed"
  expect_call gh "api repos/$default_repo/rulesets/101"
  expect_no_writes
}

test_raging_a_failed_read_of_the_merge_settings_stops_a_dry_run() {
  gh_rule "api repos/$api_repo --jq *" 1 -
  gh_knows_both
  run_script rulesets --dry-run --repo "$api_repo"
  expect_status 1
  expect_err "rulesets: cannot read the merge settings of $api_repo"
  expect_call gh "api repos/$api_repo --jq {allow_merge_commit"
  expect_no_out "settings now:"
  expect_no_writes
}

test_raging_a_failed_write_of_the_merge_settings_stops_the_apply() {
  gh_rule "api --method PATCH repos/$api_repo *" 1 -
  gh_knows_both
  run_script rulesets --repo "$api_repo"
  expect_status 1
  expect_err "rulesets: cannot set the merge settings of $api_repo"
  expect_call gh "api --method PATCH repos/$api_repo"
  expect_no_out "settings set:"
  expect_no_out "rulesets now:"
}

test_raging_a_tree_git_cannot_read_is_not_a_clean_tree() {
  own_repo
  printf '\n' >>"$repo/.github/rulesets/main.json"
  printf 'not an index' >"$repo/.git/index"
  gh_knows_both
  run_script rulesets --repo "$api_repo"
  expect_status 1
  expect_err "rulesets: cannot read the state of the working tree"
  expect_no_calls gh
}

test_raging_a_failed_update_of_a_ruleset_stops_the_apply_before_the_settings() {
  gh_rule "api --method PUT repos/$api_repo/rulesets/*" 1 -
  gh_knows_both
  run_script rulesets --repo "$api_repo"
  expect_status 1
  expect_err "fake gh: failing on purpose"
  expect_call gh "api --method PUT repos/$api_repo/rulesets/101"
  expect_no_call gh "--method PATCH"
  expect_no_call gh "--method POST"
  expect_no_out "updated:"
}

test_raging_a_failed_create_of_a_ruleset_stops_the_apply_before_the_settings() {
  gh_rule "api --method POST repos/$api_repo/rulesets --input *" 1 -
  gh_knows_rulesets $'101\n' "" "$api_main" "$api_tag"
  run_script rulesets --repo "$api_repo"
  expect_status 1
  expect_err "fake gh: failing on purpose"
  expect_call gh "api --method POST repos/$api_repo/rulesets"
  expect_no_call gh "--method PATCH"
  expect_no_out "created:"
}
