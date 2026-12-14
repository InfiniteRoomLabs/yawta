#!/usr/bin/env -S usage bash
# Adds the SHA-256 of every artifact the gate's Gradle calls resolve to
# gradle/verification-metadata.xml, Gradle's dependency verification file
# (spec section 10). Run it after a version bump in gradle/libs.versions.toml,
# a Gradle or plugin upgrade, or a new dependency, then review the diff:
# Gradle records whatever the repositories serve, so a new entry is trusted
# from the moment it is committed.
#
# Writing is incremental: entries are added, none is removed, and the
# configuration block and the header comment are kept. Some artifacts exist
# per operating system (aapt2 has a -windows and a -linux jar), so the file
# needs a run on Windows and one on Linux; the "Dependency metadata" workflow
# runs this task on Linux for every pull request that touches the Gradle
# build and uploads the result. Entries of versions no longer used stay in the
# file until someone removes them.
#
# Every call runs without the configuration cache, which would skip the
# dependency resolution that writes the entries.
#USAGE flag "--with-device" help="Also run the instrumented tests on the managed device (needs hardware virtualization); the gate's e2e step resolved nothing more in Phase 3"

set -euo pipefail

repo_root="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$repo_root"

write() {
  ./gradlew --write-verification-metadata sha256 --no-configuration-cache --console=plain "$@"
}

# fmt, lint, test, build: every Gradle task of the gate outside `cover` and
# `e2e`; the release build resolves the same artifacts as assembleRelease.
write --warning-mode=fail ktlintCheck detekt :app:lintDebug :app:lintRelease :app:testDebugUnitTest \
  :app:assembleDebug :app:assembleRelease :app:checkManifestPermissions
# cover: Kover is applied only with -Pyawta.coverage=true, and its two known
# deprecations print with --warning-mode=all (scripts/check.sh).
write --warning-mode=all -Pyawta.coverage=true --continue \
  :app:koverVerifyDebug :app:koverVerifyDomain :app:koverLogDebug :app:koverLogDomain \
  :app:koverXmlReportDebug :app:koverHtmlReportDebug :app:koverHtmlReportDomain
if [ "${usage_with_device:-false}" = "true" ]; then
  write --warning-mode=fail :app:api37DebugAndroidTest --rerun
fi
# Gradle writes the platform's line endings; the repository keeps LF.
metadata=gradle/verification-metadata.xml
tr -d '\r' <"$metadata" >"$metadata.tmp"
mv "$metadata.tmp" "$metadata"
echo "dependency-metadata: gradle/verification-metadata.xml is up to date for this machine's operating system; review 'git diff' before committing it"
