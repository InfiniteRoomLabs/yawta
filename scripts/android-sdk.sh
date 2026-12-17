#!/usr/bin/env -S usage bash
# Installs the pinned Android SDK into $ANDROID_HOME, a gitignored directory
# inside the repo (mise.toml [env]). Run it as `mise run sdk`; it is the only
# way an SDK component gets onto the machine (gradle.properties turns off the
# Android Gradle plugin's own SDK downloads).
#
# 1. Command-line tools: the archive is downloaded, checked against the
#    SHA-256 pinned below, and only then unpacked.
# 2. Android CLI: since command-line tools 24.0, `sdkmanager` is a wrapper
#    around the Android CLI, and the `android` launcher in the archive fetches
#    the *latest* CLI on first use. This script instead downloads one pinned
#    CLI build, checks its SHA-256, and puts it where the launcher looks
#    ($ANDROID_USER_HOME/bin), so nothing ever runs an unpinned CLI.
# 3. Licenses: installing anything needs --accept-licenses (spec K-19). The
#    owner accepted the SDK terms; the flag keeps that acceptance explicit.
# 4. Platform, build tools, platform tools, the emulator, and one system image:
#    `android sdk install` at exact versions. Every CLI call passes --sdk (the
#    CLI otherwise defaults to an SDK elsewhere on the machine) and
#    --no-metrics (no usage reporting). The pinned Android CLI downloads and
#    unpacks each package archive itself, so this script does not see the
#    archives; it pins each package by exact version and checks the version it
#    reports once installed. The repository index does list each archive's URL
#    and SHA-1 (no SHA-256), so this script could fetch and check the archives
#    itself; spec section 10 records why it does not.
# 5. apksigner: the one Build Tools file the release workflow runs on a signed
#    APK (lib/apksigner.jar, started with the pinned JDK, not through the
#    wrapper script) is checked against the SHA-256 pinned below on every run,
#    after any install. The jar is identical in the Linux and Windows archives.
#    --no-emulator leaves out the emulator and the system image, which only the
#    `e2e` gate step needs (the release build installs without them).
#
# Every step checks what is installed first, from local files only, so a
# second run changes nothing and needs no network.
#
# Bumping a pin:
# - command-line tools: read the archive's SHA-1 in
#   https://dl.google.com/android/repository/repository2-3.xml, download it,
#   compare `sha1sum`, then pin its `sha256sum` for each operating system;
# - Android CLI: https://dl.google.com/android/cli/<version>/<platform>/ holds
#   the binary, METADATA, and a .sha256; compare, then pin;
# - packages: `android sdk list --all --all-versions <pattern>`;
# - Build Tools: also re-pin apksigner_sha256. Read the build-tools archive
#   URLs and SHA-1s for Linux and Windows in repository2-3.xml, download both,
#   compare `sha1sum`, and pin the `sha256sum` of lib/apksigner.jar (under the
#   archive's top directory), which must be the same in both.
#USAGE flag "--accept-licenses" help="Accept the Android SDK license terms for this install (the owner accepted them, spec K-19)"
#USAGE flag "--no-emulator" help="Leave out the emulator and the system image, which only the e2e gate step needs"

set -euo pipefail

cmdline_tools_version=24.0
cmdline_tools_build=17093898
cmdline_tools_sha256_linux=c71a5ad028f8cd0ed744b0876beb0007f93d082a7ba3e215685bb2b6420da9d3
cmdline_tools_sha256_windows=38b020bc7228564ced7ca5657410569f2528e1a64d4987d9a3eb5ca19c2fdf4a

android_cli_version=1.1.17123800
android_cli_sha256_linux=1350e4f182015b833f5e9e80ca7cde8d14f9f6078d110d44fbef87b21556c93f
android_cli_sha256_windows=ab6e6a17a700c377561d0e34ddfd14703ce12edc9434224033bfd544326e005b

# <package path>@<version>. The platform matches compileSdk in
# app/build.gradle.kts (release 37, minor API level 2); its version is the
# package revision. The Build Tools version is written once in this script
# and again in buildToolsVersion (app/build.gradle.kts) and
# release_build_tools_version (scripts/lib/release.sh); the script tests
# (scripts/tests/cases/build-tools.sh) fail when the three differ.
build_tools_version=37.0.0
build_packages=(
  "platforms/android-37.2@2"
  "build-tools/$build_tools_version@$build_tools_version"
  "platform-tools@37.0.3"
)
# What the `e2e` gate step's Gradle managed device runs on
# (testOptions.managedDevices in app/build.gradle.kts, which must name the
# same image): the stable emulator, and the API 37 image without Google
# services, which needs emulator 37.2.11 or later.
device_packages=(
  "emulator@37.3.10"
  "system-images/android-37.0/default/x86_64@6"
)

# lib/apksigner.jar of the Build Tools above, as read from build-tools 37.0.0
# (build-tools_r37_linux.zip and build-tools_r37_windows.zip, each checked
# against the SHA-1 the index lists); a new Build Tools version needs a new
# apksigner_sha256.
apksigner_jar="build-tools/$build_tools_version/lib/apksigner.jar"
apksigner_sha256=2defad215d7ff52968a409cde528cdaef7918b115e276b8e3378ca7a178e4180

sdk_packages=("${build_packages[@]}")
if [ "${usage_no_emulator:-false}" != "true" ]; then
  sdk_packages+=("${device_packages[@]}")
fi

die() {
  echo "android-sdk: $*" >&2
  exit 1
}

case "$(uname -s)" in
Linux) os=linux ;;
MINGW* | MSYS* | CYGWIN*) os=windows ;;
*) die "unsupported OS $(uname -s): pin its checksums in this script first" ;;
esac
[ "$(uname -m)" = x86_64 ] || die "unsupported CPU $(uname -m): pin its checksums in this script first"

[ -n "${ANDROID_HOME:-}" ] || die "ANDROID_HOME is not set; run this as 'mise run sdk'"
[ -n "${ANDROID_USER_HOME:-}" ] || die "ANDROID_USER_HOME is not set; run this as 'mise run sdk'"
command -v curl >/dev/null || die "curl is required"
command -v unzip >/dev/null || die "unzip is required"
command -v sha256sum >/dev/null || die "sha256sum is required"

if [ "$os" = windows ]; then
  sdk_root="$(cygpath -u "$ANDROID_HOME")"
  user_home="$(cygpath -u "$ANDROID_USER_HOME")"
  cmdline_tools_archive="commandlinetools-win-${cmdline_tools_build}_latest.zip"
  cmdline_tools_sha256="$cmdline_tools_sha256_windows"
  android_cli_url="https://dl.google.com/android/cli/$android_cli_version/windows_x86_64/android-cli.exe"
  android_cli_sha256="$android_cli_sha256_windows"
  android_cli="$user_home/bin/android-cli.exe"
else
  sdk_root="$ANDROID_HOME"
  user_home="$ANDROID_USER_HOME"
  cmdline_tools_archive="commandlinetools-linux-${cmdline_tools_build}_latest.zip"
  cmdline_tools_sha256="$cmdline_tools_sha256_linux"
  android_cli_url="https://dl.google.com/android/cli/$android_cli_version/linux_x86_64/android-cli"
  android_cli_sha256="$android_cli_sha256_linux"
  android_cli="$user_home/bin/android-cli"
fi

# Downloads go to a temporary directory outside the SDK, removed on any exit.
tmp_root="$(mktemp -d)"
trap 'rm -rf "$tmp_root"' EXIT

sha256_of() {
  sha256sum "$1" | cut -d' ' -f1
}

# fetch_verified <url> <sha256>: downloads into a fresh empty directory, checks
# the checksum, and prints the file's path. Fails, unpacking and installing
# nothing, when the checksum does not match.
fetch_verified() {
  local url="$1" expected="$2" dir file actual
  dir="$(mktemp -d "$tmp_root/download.XXXXXX")"
  file="$dir/${url##*/}"
  echo "android-sdk: downloading $url" >&2
  # errexit is off inside the $(...) that calls this function: fail here, or
  # a failed download would read as a checksum mismatch.
  curl -fsSL --retry 3 -o "$file" "$url" || die "download failed: $url"
  actual="$(sha256_of "$file")"
  [ "$actual" = "$expected" ] || die "checksum mismatch for ${url##*/}: expected $expected, got $actual; nothing was unpacked or installed"
  echo "$file"
}

cmdline_tools_dir="$sdk_root/cmdline-tools/$cmdline_tools_version"

cmdline_tools_installed() {
  [ -f "$cmdline_tools_dir/source.properties" ] &&
    [ "$(sed -n 's/^Pkg\.Revision=//p' "$cmdline_tools_dir/source.properties" | tr -d '\r')" = "$cmdline_tools_version" ]
}

android_cli_installed() {
  [ -f "$android_cli" ] && [ "$(sha256_of "$android_cli")" = "$android_cli_sha256" ]
}

# The installed version of an SDK package, read from its package.xml: the
# revision's major, minor, and micro numbers joined with dots.
installed_version() {
  local xml="$sdk_root/$1/package.xml" revision
  [ -f "$xml" ] || return 0
  revision="$(tr -d '\r\n' <"$xml" | sed -n 's:.*<revision>\(.*\)</revision>.*:\1:p')"
  printf '%s' "$revision" | sed -e 's:<major>\([0-9]*\)</major>:\1:' \
    -e 's:<minor>\([0-9]*\)</minor>:.\1:' -e 's:<micro>\([0-9]*\)</micro>:.\1:' \
    -e 's:<preview>[^<]*</preview>::' -e 's:[[:space:]]::g'
}

package_installed() {
  [ "$(installed_version "${1%@*}")" = "${1#*@}" ]
}

# Fails unless the installed apksigner jar has the pinned SHA-256.
check_apksigner() {
  local jar="$sdk_root/$apksigner_jar" actual
  [ -f "$jar" ] || die "$apksigner_jar is missing although build-tools reports its pinned version; remove $ANDROID_HOME/build-tools and run 'mise run sdk -- --accept-licenses'"
  actual="$(sha256_of "$jar")"
  [ "$actual" = "$apksigner_sha256" ] ||
    die "$apksigner_jar does not have the pinned SHA-256: expected $apksigner_sha256, got $actual; remove $ANDROID_HOME/build-tools and install again"
}

install_cmdline_tools() {
  local archive staging
  archive="$(fetch_verified "https://dl.google.com/android/repository/$cmdline_tools_archive" "$cmdline_tools_sha256")"
  staging="$(mktemp -d "$tmp_root/unpack.XXXXXX")"
  unzip -q "$archive" -d "$staging"
  rm -rf "$cmdline_tools_dir"
  mkdir -p "$(dirname "$cmdline_tools_dir")"
  mv "$staging/cmdline-tools" "$cmdline_tools_dir"
}

install_android_cli() {
  local binary
  binary="$(fetch_verified "$android_cli_url" "$android_cli_sha256")"
  mkdir -p "$(dirname "$android_cli")"
  mv "$binary" "$android_cli"
  chmod +x "$android_cli"
}

# Work out what is missing from local files only, before any download.
todo=()
missing_packages=()
cmdline_tools_installed || todo+=("command-line tools $cmdline_tools_version")
android_cli_installed || todo+=("Android CLI $android_cli_version")
for spec in "${sdk_packages[@]}"; do
  package_installed "$spec" || missing_packages+=("$spec")
done
todo+=(${missing_packages[@]+"${missing_packages[@]}"})

if [ "${#todo[@]}" -eq 0 ]; then
  check_apksigner
  echo "android-sdk: everything is at the pinned versions in $ANDROID_HOME (apksigner checked by SHA-256)"
  exit 0
fi
if [ "${usage_accept_licenses:-false}" != "true" ]; then
  die "installing ${todo[*]} needs the Android SDK license terms accepted (https://developer.android.com/studio/terms); run 'mise run sdk -- --accept-licenses'"
fi

mkdir -p "$sdk_root" "$user_home"
cmdline_tools_installed || install_cmdline_tools
android_cli_installed || install_android_cli
if [ "${#missing_packages[@]}" -gt 0 ]; then
  echo "android-sdk: installing ${missing_packages[*]}"
  "$android_cli" --no-metrics --sdk="$ANDROID_HOME" sdk install --force "${missing_packages[@]}"
fi
for spec in "${sdk_packages[@]}"; do
  package_installed "$spec" || die "${spec%@*} is not at ${spec#*@} after the install (found '$(installed_version "${spec%@*}")')"
done
check_apksigner
echo "android-sdk: installed ${todo[*]} in $ANDROID_HOME (apksigner checked by SHA-256)"
