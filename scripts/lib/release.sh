# shellcheck shell=bash
# (the line above names the shell for the linter: a sourced file has no shebang)
# shellcheck disable=SC2034 # release_version_name and release_version_code are the results release_version hands to the script that sourced this file
# Shared by the release scripts (scripts/release-*.sh, scripts/changelog-section.sh).
# Sourced, never run on its own, so it has no #USAGE line and no mise task.
# Every function prints its reason to stderr and returns non-zero on failure.

# The Build Tools whose apksigner verifies a signed APK. scripts/android-sdk.sh
# installs them and checks lib/apksigner.jar against its pinned SHA-256 on every
# run; app/build.gradle.kts names the same version. No gate step reads this
# line, so a Build Tools bump that misses it fails only the release build
# (CLAUDE.md, Gotchas).
release_build_tools_version=37.0.0

# release_version <tag>: checks that <tag> is a release tag and sets
# release_version_name (the tag without "v") and release_version_code
# (major * 1000000 + minor * 1000 + patch, spec K-12). A release tag is
# v<major>.<minor>.<patch> with no leading zeros, minor and patch below 1000,
# and a version code from 1 to 2100000000, the largest Android accepts.
release_version() {
  local tag="$1" major minor patch code
  if [[ ! "$tag" =~ ^v(0|[1-9][0-9]{0,3})\.(0|[1-9][0-9]{0,2})\.(0|[1-9][0-9]{0,2})$ ]]; then
    echo "release: '$tag' is not a release tag: v<major>.<minor>.<patch>, numbers without leading zeros, minor and patch below 1000 (spec K-12)" >&2
    return 1
  fi
  major=${BASH_REMATCH[1]}
  minor=${BASH_REMATCH[2]}
  patch=${BASH_REMATCH[3]}
  code=$((major * 1000000 + minor * 1000 + patch))
  if [ "$code" -lt 1 ] || [ "$code" -gt 2100000000 ]; then
    echo "release: '$tag' gives the version code $code; Android accepts 1 to 2100000000" >&2
    return 1
  fi
  release_version_name="$major.$minor.$patch"
  release_version_code="$code"
}

# changelog_section <version> <file> [<name>]: prints the body of the section
# "## [<version>] - YYYY-MM-DD" (or "## [Unreleased]") of a Keep a Changelog
# file: every line up to the next "## " heading, without the blank lines
# around it. Fails when the section is missing, appears more than once, has a
# heading without a date, or holds nothing but blank lines and "###" headings.
# Messages call the file <name> (default: its path).
changelog_section() {
  local version="$1" file="$2" name="${3:-$2}"
  if [[ ! "$version" =~ ^([0-9]+\.[0-9]+\.[0-9]+|Unreleased)$ ]]; then
    echo "changelog: '$version' is neither a version (major.minor.patch) nor 'Unreleased'" >&2
    return 1
  fi
  if [ ! -f "$file" ]; then
    echo "changelog: no file $file" >&2
    return 1
  fi
  awk -v version="$version" -v file="$name" '
    { sub(/\r$/, "") }
    /^## / {
      inside = 0
      if (version == "Unreleased" && $0 == "## [Unreleased]") { found++; inside = 1; next }
      prefix = "## [" version "] - "
      if (version != "Unreleased" && index($0, prefix) == 1 &&
          substr($0, length(prefix) + 1) ~ /^[0-9][0-9][0-9][0-9]-[0-9][0-9]-[0-9][0-9]$/) {
        found++; inside = 1; next
      }
      if (index($0, "## [" version "]") == 1) malformed = $0
      next
    }
    inside { body[++n] = $0 }
    END {
      if (found == 0) {
        if (malformed != "") {
          printf "changelog: %s has \"%s\"; a release section is headed \"## [%s] - YYYY-MM-DD\"\n", file, malformed, version > "/dev/stderr"
        } else {
          printf "changelog: %s has no section for [%s]\n", file, version > "/dev/stderr"
        }
        exit 1
      }
      if (found > 1) {
        printf "changelog: %s has %d sections for [%s]; it must have one\n", file, found, version > "/dev/stderr"
        exit 1
      }
      first = 1; last = n
      while (first <= n && body[first] ~ /^[[:space:]]*$/) first++
      while (last >= first && body[last] ~ /^[[:space:]]*$/) last--
      content = 0
      for (i = first; i <= last; i++) if (body[i] !~ /^[[:space:]]*$/ && body[i] !~ /^### /) content = 1
      if (!content) {
        printf "changelog: the [%s] section of %s is empty\n", version, file > "/dev/stderr"
        exit 1
      }
      for (i = first; i <= last; i++) print body[i]
    }
  ' "$file"
}

# release_normalise_digest <digest>: lower-case hex without colons or white
# space. keytool prints a certificate digest as upper-case pairs joined by
# colons, apksigner as lower-case hex.
release_normalise_digest() {
  printf '%s' "$1" | tr -d ': \t\r\n' | tr 'A-F' 'a-f'
}

# release_check_certificate <apk> <expected SHA-256>: verifies the APK's
# signature with apksigner from the pinned Build Tools (warnings are errors)
# and fails unless it has exactly one signer whose certificate SHA-256 equals
# the expected digest, both sides normalised. Prints the scheme lines and the
# digest; never the certificate's names.
release_check_certificate() {
  local apk="$1" expected actual sdk jar output signers digests
  expected=$(release_normalise_digest "$2")
  if [[ ! "$expected" =~ ^[0-9a-f]{64}$ ]]; then
    echo "release: the expected certificate digest is not a SHA-256 (64 hex digits, with or without colons)" >&2
    return 1
  fi
  if [ ! -f "$apk" ]; then
    echo "release: no APK at $apk" >&2
    return 1
  fi
  if [ -z "${ANDROID_HOME:-}" ]; then
    echo "release: ANDROID_HOME is not set; run this through 'mise run'" >&2
    return 1
  fi
  if command -v cygpath >/dev/null 2>&1; then sdk=$(cygpath -u "$ANDROID_HOME"); else sdk=$ANDROID_HOME; fi
  jar="$sdk/build-tools/$release_build_tools_version/lib/apksigner.jar"
  if [ ! -f "$jar" ]; then
    echo "release: no apksigner at $jar; run 'mise run sdk' first" >&2
    return 1
  fi
  if command -v cygpath >/dev/null 2>&1; then jar=$(cygpath -w "$jar"); fi
  # --enable-native-access: apksigner's TLS library loads native code, and
  # JDK 25 warns about that on every run without the grant.
  if ! output=$(java --enable-native-access=ALL-UNNAMED -jar "$jar" verify --print-certs -v -Werr "$apk" 2>&1); then
    printf '%s\n' "$output" | grep -v 'certificate DN:' >&2 || true
    echo "release: apksigner does not verify $apk" >&2
    return 1
  fi
  output=$(printf '%s\n' "$output" | tr -d '\r')
  printf '%s\n' "$output" | grep -E '^(Verifies|Verified using|Number of signers)' || true
  # With -v apksigner prints the certificate once per signature scheme
  # ("V2 Signer: certificate SHA-256 digest: ..."); a release has one signer,
  # so exactly one distinct certificate.
  signers=$(printf '%s\n' "$output" | sed -n 's/^Number of signers: //p')
  digests=$(printf '%s\n' "$output" | sed -n 's/^.*Signer.*certificate SHA-256 digest: //p' | sort -u)
  if [ "$signers" != 1 ] || [ "$(printf '%s' "$digests" | grep -c '^')" -ne 1 ]; then
    echo "release: $apk has ${signers:-no} signers and $(printf '%s' "$digests" | grep -c '^') distinct signing certificates; a release has exactly one of each" >&2
    return 1
  fi
  actual=$(release_normalise_digest "$digests")
  echo "certificate SHA-256: $actual"
  if [ "$actual" != "$expected" ]; then
    echo "release: the signing certificate is not the expected one: expected $expected, got $actual" >&2
    return 1
  fi
  echo "release: the signing certificate matches the expected SHA-256"
}
