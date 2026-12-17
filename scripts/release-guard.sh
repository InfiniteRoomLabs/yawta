#!/usr/bin/env -S usage bash
# The release guard (spec section 12.3, job `guard` of
# .github/workflows/release.yml). Fails unless all of these hold:
#   1. the tag is a release tag: v<major>.<minor>.<patch>, no leading zeros,
#      minor and patch below 1000 (spec K-12);
#   2. the tag exists here and its commit is an ancestor of the main branch;
#   3. the version is greater than the version of every existing release;
#   4. CHANGELOG.md, as committed in the tagged commit, has exactly one
#      non-empty section for this version;
#   5. that CHANGELOG.md has no entry under [Unreleased] (at most one such
#      heading, with nothing under it): an entry there would be left out of
#      this release's notes for good, since a tag never moves (spec R-12).
# On success it prints, in the key=value form a GitHub Actions step appends
# to $GITHUB_OUTPUT:
#   version_name=<major>.<minor>.<patch>
#   version_code=<code>
#   commit=<the tagged commit>
# Everything else goes to stderr. It reads the repository and asks GitHub for
# the existing releases (`gh release list`, which needs GH_TOKEN in a
# workflow); --releases reads them from a file instead.
#USAGE arg "<tag>" help="The pushed tag, e.g. v0.1.0"
#USAGE flag "--main <ref>" default="origin/main" help="The ref the tagged commit must be on"
#USAGE flag "--releases <file>" help="A file listing the tags of the existing releases, one per line, instead of asking GitHub (relative to the repository root or absolute)"

# shellcheck disable=SC2154 # the usage shebang sets usage_tag from the #USAGE line above
set -euo pipefail

repo_root="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$repo_root"
# shellcheck source=lib/release.sh
source scripts/lib/release.sh

tag="$usage_tag"
main="${usage_main:-origin/main}"

fail() {
  echo "release-guard: $*" >&2
  exit 1
}

# 1. The tag.
release_version "$tag" || fail "not a release tag"
echo "release-guard: $tag is a release tag: version $release_version_name, version code $release_version_code" >&2

# 2. Its commit is on the main branch.
commit=$(git rev-parse --verify --quiet "refs/tags/$tag^{commit}") || fail "no tag $tag in this repository"
git rev-parse --verify --quiet "$main^{commit}" >/dev/null || fail "no ref $main to check the tagged commit against"
git merge-base --is-ancestor "$commit" "$main" || fail "the commit of $tag ($commit) is not on $main; a release is cut from main only (spec K-11)"
echo "release-guard: the commit of $tag ($commit) is on $main" >&2

# 3. Greater than every existing release.
if [ -n "${usage_releases:-}" ]; then
  releases=$(cat "$usage_releases") || fail "cannot read $usage_releases"
else
  releases=$(gh release list --limit 1000 --json tagName --jq '.[].tagName') || fail "cannot list the existing releases with gh"
fi
count=0
while IFS= read -r existing; do
  existing="${existing%$'\r'}"
  [ -n "$existing" ] || continue
  count=$((count + 1))
  # The version code orders exactly as the version does (spec K-12).
  existing_code=$(release_version "$existing" 2>/dev/null && echo "$release_version_code") ||
    fail "the existing release $existing is not tagged v<major>.<minor>.<patch>, so it cannot be ordered against $tag"
  [ "$release_version_code" -gt "$existing_code" ] || fail "$tag is not greater than the existing release $existing"
done <<<"$releases"
echo "release-guard: $tag is greater than every existing release ($count)" >&2

# 4. The changelog of the tagged commit has a section for this version.
changelog=$(mktemp)
trap 'rm -f "$changelog"' EXIT
git show "$commit:CHANGELOG.md" >"$changelog" || fail "the commit of $tag has no CHANGELOG.md"
changelog_section "$release_version_name" "$changelog" "CHANGELOG.md at $tag" >/dev/null ||
  fail "CHANGELOG.md in the commit of $tag has no usable [$release_version_name] section"
echo "release-guard: CHANGELOG.md has a section for $release_version_name" >&2

# 5. Nothing is left under [Unreleased]. With exactly one such heading,
# changelog_section fails only when the section is empty.
unreleased=$(tr -d '\r' <"$changelog" | grep -cx '## \[Unreleased\]' || true)
[ "$unreleased" -le 1 ] || fail "CHANGELOG.md at $tag has $unreleased [Unreleased] sections; it may have one"
if [ "$unreleased" -eq 1 ] && changelog_section Unreleased "$changelog" "CHANGELOG.md at $tag" >/dev/null 2>&1; then
  fail "the [Unreleased] section of CHANGELOG.md at $tag is not empty; its entries would be missing from the $release_version_name release notes, so move them under [$release_version_name] before tagging"
fi
echo "release-guard: CHANGELOG.md has no entry under [Unreleased]" >&2

echo "version_name=$release_version_name"
echo "version_code=$release_version_code"
echo "commit=$commit"
