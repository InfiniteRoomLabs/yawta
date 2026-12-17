#!/usr/bin/env -S usage bash
# Builds the signed release APK for a release tag (spec section 12.3, job
# `build` of .github/workflows/release.yml; spec 12.5 step 4 for a local signed
# build through `fnox exec`). In order:
#   1. refuses unless every input below is set and not blank (it names the
#      empty ones, never a value), the tag is a release tag, the working tree
#      is clean, and the tag, if it exists here, names HEAD;
#   2. writes the keystore from YAWTA_KEYSTORE_B64 into a new directory (on
#      Linux, readable by this user only), and removes that directory as soon
#      as Gradle returns, or when the script ends early, whether it fails or is
#      interrupted;
#   3. builds the release APK with Gradle, signed (-Pyawta.signed=true makes
#      the build fail instead of producing an unsigned APK), with the version
#      name and code from the tag and the commit from HEAD, without a Gradle
#      daemon, a Kotlin daemon, the configuration cache, or the build cache,
#      and with strict dependency verification; the signing inputs are
#      exported to Gradle only, never to the programs of steps 4 and 5;
#   4. checks the version in the APK, verifies its signature with apksigner
#      from the pinned Build Tools, and compares the signing certificate's
#      SHA-256 with YAWTA_CERT_SHA256 after normalising both;
#   5. writes yawta-<version>.apk and yawta-<version>.apk.sha256 to --out.
# Inputs (environment): YAWTA_KEYSTORE_B64 (the PKCS12 keystore as base64),
# YAWTA_KEYSTORE_PASSWORD, YAWTA_KEY_ALIAS, YAWTA_KEY_PASSWORD, and
# YAWTA_CERT_SHA256 (the expected certificate digest, in keytool's or
# apksigner's form).
#USAGE arg "<tag>" help="The release tag, e.g. v0.1.0; gives the version name and code"
#USAGE flag "--out <dir>" default="build/release" help="Where the APK and its checksum file go, relative to the repository root"
#USAGE flag "--keystore-dir <dir>" help="A directory that must not exist yet, for the keystore while Gradle runs (default: a new temporary directory); it is removed as soon as Gradle returns"

# shellcheck disable=SC2154 # the usage shebang sets usage_tag from the #USAGE line above
set -euo pipefail
# An inherited SHELLOPTS=xtrace (or verbose) would print every command with its expanded
# arguments, the signing inputs included, as soon as step 1 reads them. Switch both off
# before anything reads an input.
set +xv

repo_root="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$repo_root"
# shellcheck source=lib/release.sh
source scripts/lib/release.sh

fail() {
  echo "release-build: $*" >&2
  exit 1
}

# 1. Inputs. Only names are ever printed.
missing=""
for name in YAWTA_KEYSTORE_B64 YAWTA_KEYSTORE_PASSWORD YAWTA_KEY_ALIAS YAWTA_KEY_PASSWORD YAWTA_CERT_SHA256; do
  value="${!name:-}"
  [ -n "${value//[[:space:]]/}" ] || missing="${missing:+$missing, }$name"
done
unset value
[ -z "$missing" ] || fail "empty or not set: $missing; a release build needs all of YAWTA_KEYSTORE_B64, YAWTA_KEYSTORE_PASSWORD, YAWTA_KEY_ALIAS, YAWTA_KEY_PASSWORD, and YAWTA_CERT_SHA256"
# From here on the four secrets are shell variables, no longer in the
# environment of the programs this script starts; step 3 exports the three
# Gradle reads to Gradle alone. (YAWTA_CERT_SHA256 is public.)
export -n YAWTA_KEYSTORE_B64 YAWTA_KEYSTORE_PASSWORD YAWTA_KEY_ALIAS YAWTA_KEY_PASSWORD
release_version "$usage_tag" || fail "not a release tag"
dirty=$(git status --porcelain) || fail "cannot read the state of the working tree"
[ -z "$dirty" ] || fail "the working tree is not clean; a release is built from a committed tree only"
commit=$(git rev-parse HEAD)
if tagged=$(git rev-parse --verify --quiet "refs/tags/$usage_tag^{commit}"); then
  [ "$tagged" = "$commit" ] || fail "$usage_tag names $tagged, but HEAD is $commit"
fi
echo "release-build: version $release_version_name, version code $release_version_code, commit $commit"

# 2. The keystore, in a directory of its own. Step 3 removes it as soon as
# Gradle returns; the EXIT trap removes it on every earlier exit. The trap is
# set before the directory exists and does nothing while keystore_dir is
# empty or names nothing, so it never removes a directory this script did not
# make, and it is quiet once step 3 has removed it.
keystore_dir=""
# On Windows the Gradle process that just failed can still hold the keystore
# open for a moment, and the removal fails; it is retried for ten seconds.
remove_keystore() {
  local try
  if [ -z "$keystore_dir" ] || [ ! -e "$keystore_dir" ]; then return 0; fi
  for try in 1 2 3 4 5 6 7 8 9 10; do
    rm -rf "$keystore_dir" 2>/dev/null || true
    if [ ! -e "$keystore_dir" ]; then
      echo "release-build: removed the keystore directory" >&2
      return 0
    fi
    [ "$try" -eq 10 ] || sleep 1
  done
  echo "release-build: could not remove the keystore directory $keystore_dir; remove it by hand" >&2
  trap - EXIT
  exit 1
}
trap remove_keystore EXIT
trap 'exit 130' INT
trap 'exit 143' TERM
# umask 077: on Linux the directory and the file are the user's alone (0700
# and 0600); on Windows they inherit the access rules of the parent directory.
umask 077
if [ -n "${usage_keystore_dir:-}" ]; then
  [ ! -e "$usage_keystore_dir" ] || fail "$usage_keystore_dir exists already; the keystore goes into a new directory"
  mkdir -p "$(dirname "$usage_keystore_dir")"
  mkdir "$usage_keystore_dir" || fail "cannot create $usage_keystore_dir"
  keystore_dir="$usage_keystore_dir"
  # Absolute, because Gradle resolves a relative keystore path from app/.
  keystore_abs=$(cd "$keystore_dir" && pwd) || fail "cannot enter $keystore_dir"
  keystore_dir="$keystore_abs"
else
  keystore_dir=$(mktemp -d) || fail "cannot create a temporary directory"
fi
keystore="$keystore_dir/release.p12"
printf '%s' "$YAWTA_KEYSTORE_B64" | tr -d ' \t\r\n' | base64 -d >"$keystore" 2>/dev/null ||
  fail "YAWTA_KEYSTORE_B64 is not valid base64"
umask 022
[ -s "$keystore" ] || fail "YAWTA_KEYSTORE_B64 decodes to nothing"
keystore_for_gradle="$keystore"
if command -v cygpath >/dev/null 2>&1; then keystore_for_gradle=$(cygpath -w "$keystore"); fi

# 3. The signed build. Gradle gets the keystore as a file and the passwords and
# the alias in its environment; the base64 copy and the expected digest are not
# passed on. No daemon outlives the build, so the passwords never stay in a
# background process's environment. --dependency-verification strict on the
# command line outranks any gradle.properties, so no machine can relax it.
apk_dir=app/build/outputs/apk/release
rm -rf "$apk_dir"
(
  unset YAWTA_CERT_SHA256
  export YAWTA_KEYSTORE_FILE="$keystore_for_gradle" YAWTA_KEYSTORE_PASSWORD YAWTA_KEY_ALIAS YAWTA_KEY_PASSWORD
  ./gradlew --no-daemon --no-configuration-cache --no-build-cache --console=plain --warning-mode=fail \
    --dependency-verification strict \
    -Pkotlin.compiler.execution.strategy=in-process \
    -Pyawta.signed=true \
    "-Pyawta.versionName=$release_version_name" \
    "-Pyawta.versionCode=$release_version_code" \
    "-Pyawta.commit=$commit" \
    :app:assembleRelease :app:checkReleaseManifestPermissions
) || fail "the Gradle build failed"
# The keystore is not needed any more: aapt2 and apksigner below never see it.
remove_keystore
apk="$apk_dir/app-release.apk"
[ -f "$apk" ] || fail "Gradle wrote no signed APK at $apk"

# 4. What was built: version, signature, certificate.
if command -v cygpath >/dev/null 2>&1; then sdk=$(cygpath -u "$ANDROID_HOME"); else sdk=$ANDROID_HOME; fi
badging=$("$sdk/build-tools/$release_build_tools_version/aapt2" dump badging "$apk") || fail "aapt2 cannot read $apk"
badging=$(printf '%s\n' "$badging" | tr -d '\r' | grep '^package: ' || true)
badging=${badging%%$'\n'*}
echo "release-build: $badging"
[[ "$badging" == *" versionCode='$release_version_code' "* && "$badging" == *" versionName='$release_version_name' "* ]] ||
  fail "the APK does not carry version $release_version_name ($release_version_code)"
release_check_certificate "$apk" "$YAWTA_CERT_SHA256" || fail "the APK failed the signature check"

# 5. The release files. The checksum file is in the form `sha256sum -c` reads.
out="${usage_out:-build/release}"
name="yawta-$release_version_name.apk"
mkdir -p "$out"
rm -f "$out/$name" "$out/$name.sha256"
cp "$apk" "$out/$name"
digest=$(sha256sum "$out/$name" | cut -d ' ' -f 1)
printf '%s  %s\n' "$digest" "$name" >"$out/$name.sha256"
echo "release-build: wrote $out/$name and $out/$name.sha256 (SHA-256 $digest)"
