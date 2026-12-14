#!/usr/bin/env -S usage bash
# Prints the version name and version code a release tag gives (spec K-12):
#   version_name=<major>.<minor>.<patch>
#   version_code=<major * 1000000 + minor * 1000 + patch>
# in the key=value form a GitHub Actions step appends to $GITHUB_OUTPUT. Fails
# on anything but v<major>.<minor>.<patch> without leading zeros, with minor
# and patch below 1000 and a version code from 1 to 2100000000.
#USAGE arg "<tag>" help="A release tag, e.g. v0.1.0"

set -euo pipefail

repo_root="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$repo_root"
# shellcheck source=lib/release.sh
source scripts/lib/release.sh

release_version "$usage_tag"
echo "version_name=$release_version_name"
echo "version_code=$release_version_code"
