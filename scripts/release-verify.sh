#!/usr/bin/env -S usage bash
# Verifies an APK's signature with apksigner from the pinned Build Tools
# (warnings are errors) and fails unless it has exactly one signer whose
# certificate SHA-256 is the expected one; both digests are normalised first,
# so keytool's form (upper-case pairs with colons) and apksigner's (lower-case
# hex) compare equal. The release build runs the same check; this task is for
# a downloaded release (docs/release.md).
#USAGE arg "<apk>" help="The APK to check"
#USAGE flag "--expected <digest>" help="The expected certificate SHA-256 (default: the YAWTA_CERT_SHA256 environment variable)"

# shellcheck disable=SC2154 # the usage shebang sets usage_apk from the #USAGE line above
set -euo pipefail

# `mise run` starts tasks in the repository root; a relative APK path is
# relative to the directory the task was started from.
apk="$usage_apk"
case "$apk" in
/* | [A-Za-z]:*) ;;
*)
  origin="${MISE_ORIGINAL_CWD:-$PWD}"
  if command -v cygpath >/dev/null 2>&1; then origin=$(cygpath -u "$origin"); fi
  apk="$origin/$apk"
  ;;
esac
repo_root="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$repo_root"
# shellcheck source=lib/release.sh
source scripts/lib/release.sh

expected="${usage_expected:-${YAWTA_CERT_SHA256:-}}"
if [ -z "$expected" ]; then
  echo "release-verify: no expected digest: pass --expected or set YAWTA_CERT_SHA256" >&2
  exit 1
fi
release_check_certificate "$apk" "$expected"
