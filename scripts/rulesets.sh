#!/usr/bin/env -S usage bash
# Applies the repository rulesets in .github/rulesets/*.json and the merge
# settings of the repository (spec section 12.2) through `gh api`. Each file is
# one ruleset whose "name" is the file's base name; the ruleset with that name
# is updated in place (PUT) when it exists and created (POST) when it does
# not, so a second run changes nothing. The settings: merge commits are the
# only merge method, and a pull request's branch is deleted when it is merged.
#
# Needs a gh login with admin rights on the repository. It applies the files
# of the commit it prints, and refuses a working tree that differs from that
# commit, so what is applied is what a reviewer can read. --dry-run reads the
# current state (needs read access only), prints what would change, and
# changes nothing; it also runs on a dirty tree, and says so.
#USAGE flag "--dry-run" help="Print the current state and what would change; change nothing"
#USAGE flag "--repo <repo>" default="InfiniteRoomLabs/yawta" help="The repository, owner/name"

set -euo pipefail

repo_root="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$repo_root"

repo="${usage_repo:-InfiniteRoomLabs/yawta}"
dry_run="${usage_dry_run:-false}"

fail() {
  echo "rulesets: $*" >&2
  exit 1
}

[[ "$repo" =~ ^[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+$ ]] || fail "'$repo' is not owner/name"

# node (a mise tool) reads the JSON: the ruleset's name, and a comparison of
# the fields the file sets with what the API returns. Keys the file does not
# set (defaults the API adds, such as an empty required_reviewers) are left out
# of the comparison, and both lists of rules are sorted by type first (the API
# need not return them in the file's order), so an unchanged ruleset reads as
# the same.
ruleset_name() {
  node -e 'console.log(JSON.parse(require("fs").readFileSync(process.argv[1], "utf8")).name)' "$1"
}
compare_ruleset() {
  # shellcheck disable=SC2016 # the JavaScript contains template literals with ${...}; node evaluates it, not the shell
  node -e '
    const fs = require("fs");
    const want = JSON.parse(fs.readFileSync(process.argv[1], "utf8"));
    const have = JSON.parse(fs.readFileSync(0, "utf8"));
    const isObject = (v) => v !== null && typeof v === "object" && !Array.isArray(v);
    const project = (h, w) => Array.isArray(w) ? (Array.isArray(h) ? h.map((x, i) => project(x, w[i])) : h)
      : isObject(w) && isObject(h) ? Object.fromEntries(Object.keys(w).filter((k) => k in h).map((k) => [k, project(h[k], w[k])])) : h;
    const canon = (v) => Array.isArray(v) ? v.map(canon)
      : isObject(v) ? Object.fromEntries(Object.keys(v).sort().map((k) => [k, canon(v[k])])) : v;
    const typeOf = (x) => String(x && x.type);
    const byType = (v) => Array.isArray(v) ? [...v].sort((a, b) => typeOf(a).localeCompare(typeOf(b))) : v;
    let same = true;
    for (const k of ["name", "target", "enforcement", "bypass_actors", "conditions", "rules"]) {
      const h = k === "rules" ? byType(have[k]) : have[k], w = k === "rules" ? byType(want[k]) : want[k];
      const now = JSON.stringify(canon(project(h, w))), file = JSON.stringify(canon(w));
      if (now !== file) {
        same = false;
        console.log(`    ${k} now:  ${now}`);
        console.log(`    ${k} file: ${file}`);
      }
    }
    console.log(same ? "    the same as the file" : "    differs from the file as shown");
  ' "$1"
}

files=(.github/rulesets/*.json)
[ -e "${files[0]}" ] || fail "no ruleset files in .github/rulesets"

echo "rulesets: repository $repo$([ "$dry_run" = true ] && echo ', dry run: nothing is changed')"
commit=$(git rev-parse HEAD)
branch=$(git rev-parse --abbrev-ref HEAD)
dirty=$(git status --porcelain) || fail "cannot read the state of the working tree"
if [ -n "$dirty" ]; then
  [ "$dry_run" = true ] ||
    fail "the working tree differs from commit $commit ($branch); commit or remove the changes, so the rulesets applied are the ones in a commit"
  echo "rulesets: the files in the working tree, which differs from commit $commit ($branch); an apply refuses that"
else
  echo "rulesets: the files of commit $commit ($branch)"
fi
for file in "${files[@]}"; do
  base=$(basename "$file" .json)
  name=$(ruleset_name "$file") || fail "$file is not valid JSON"
  [ "$name" = "$base" ] || fail "$file names the ruleset '$name'; it must be named after the file, '$base'"
  [[ "$name" =~ ^[a-z0-9-]+$ ]] || fail "ruleset name '$name' must be lower-case letters, digits, and dashes"
  ids=$(gh api --paginate "repos/$repo/rulesets?includes_parents=false" --jq ".[] | select(.name == \"$name\") | .id" | tr -d '\r')
  count=$(printf '%s' "$ids" | grep -c '^' || true)
  if [ "$count" -gt 1 ]; then
    fail "$count rulesets are named '$name'; remove the extra ones by hand first"
  elif [ "$count" -eq 1 ]; then
    echo "ruleset $name (id $ids): update from $file"
    gh api "repos/$repo/rulesets/$ids" | compare_ruleset "$file"
    if [ "$dry_run" != true ]; then
      gh api --method PUT "repos/$repo/rulesets/$ids" --input "$file" \
        --jq '"    updated: id \(.id), enforcement \(.enforcement), \(.rules | length) rules"'
    fi
  else
    echo "ruleset $name: create from $file (no ruleset has that name)"
    if [ "$dry_run" != true ]; then
      gh api --method POST "repos/$repo/rulesets" --input "$file" \
        --jq '"    created: id \(.id), enforcement \(.enforcement), \(.rules | length) rules"'
    fi
  fi
done

settings='{allow_merge_commit, allow_squash_merge, allow_rebase_merge, delete_branch_on_merge}'
# A command substitution inside echo's arguments hides its status (echo's own is what
# set -e sees), so each call is assigned first and checked.
settings_now=$(gh api "repos/$repo" --jq "$settings") || fail "cannot read the merge settings of $repo"
echo "settings now:  $settings_now"
echo 'settings want: {"allow_merge_commit":true,"allow_squash_merge":false,"allow_rebase_merge":false,"delete_branch_on_merge":true}'
if [ "$dry_run" != true ]; then
  settings_set=$(gh api --method PATCH "repos/$repo" \
    -F allow_merge_commit=true -F allow_squash_merge=false -F allow_rebase_merge=false -F delete_branch_on_merge=true \
    --jq "$settings") || fail "cannot set the merge settings of $repo"
  echo "settings set:  $settings_set"
  echo "rulesets now:"
  gh api --paginate "repos/$repo/rulesets?includes_parents=false" --jq '.[] | "  \(.name) (id \(.id)): \(.target), \(.enforcement)"'
fi
