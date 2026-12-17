#!/usr/bin/env -S usage bash
# Prints the body of one version's section of CHANGELOG.md (Keep a Changelog):
# the lines under "## [<version>] - YYYY-MM-DD" up to the next "## " heading,
# without the blank lines around them. Fails when the section is missing,
# appears twice, has a heading without a date, or is empty (nothing but blank
# lines and "###" headings). The release workflow takes the release notes from
# it, and the release guard uses it to check that the changelog has a section
# for exactly the tagged version (spec section 12.3).
#USAGE arg "<version>" help="The version without the leading v (e.g. 0.1.0), or Unreleased"
#USAGE flag "--file <file>" default="CHANGELOG.md" help="The changelog to read, relative to the repository root or absolute"

# shellcheck disable=SC2154 # the usage shebang sets usage_version from the #USAGE line above
set -euo pipefail

repo_root="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$repo_root"
# shellcheck source=lib/release.sh
source scripts/lib/release.sh

changelog_section "$usage_version" "${usage_file:-CHANGELOG.md}"
