#!/usr/bin/env bash
# Build Computercraft-Legacy against a locally published Cobalt-Legacy snapshot.
#
# Publish Cobalt-Legacy to Maven Local first (from the Cobalt checkout):
#   ./gradlew publishToMavenLocal -x test -x check -PcobaltVersion=0.9.10-local --no-daemon
#
# Usage:
#   scripts/consumer-integration.sh <consumer-repo> <cobalt-version> [gradle-task ...]
#
# Examples:
#   scripts/consumer-integration.sh ../Computercraft-Legacy 0.9.10-local
#   scripts/consumer-integration.sh ../Computercraft-Legacy 0.9.10-local assemble
#
# Default tasks are `compileJava compileTestJava`, which compile both the mod and its
# tests against the local Cobalt snapshot without running the full game build.
#
# The consumer checkout's dependencies.gradle and repositories.gradle are patched
# temporarily and restored on exit, so this works against an existing checkout. In CI
# the checkout is disposable anyway. The Gradle build itself still writes normal build
# outputs and caches inside the consumer checkout.
#
# Java requirement: Computercraft-Legacy compiles with a Java 25 toolchain (JvmDowngrader
# targets Java 8 bytecode). Cobalt publishing uses Java 17.
set -euo pipefail

if [[ $# -lt 2 ]]; then
  echo "Usage: $0 <consumer-repo> <cobalt-version> [gradle-task ...]" >&2
  exit 2
fi

consumer_dir=$1
version=$2
shift 2

if [[ $# -eq 0 ]]; then
  tasks=(compileJava compileTestJava)
else
  tasks=("$@")
fi

if [[ ! "$version" =~ ^[0-9A-Za-z][0-9A-Za-z._+-]*$ ]]; then
  echo "Invalid Cobalt version: $version" >&2
  exit 2
fi

deps="$consumer_dir/dependencies.gradle"
repos="$consumer_dir/repositories.gradle"
gradlew="$consumer_dir/gradlew"

for file in "$deps" "$repos" "$gradlew"; do
  if [[ ! -f "$file" ]]; then
    echo "Missing expected Computercraft-Legacy file: $file" >&2
    exit 2
  fi
done

tmpdir=$(mktemp -d)
deps_backup="$tmpdir/dependencies.gradle"
repos_backup="$tmpdir/repositories.gradle"
cp "$deps" "$deps_backup"
cp "$repos" "$repos_backup"

restore() {
  cp "$deps_backup" "$deps"
  cp "$repos_backup" "$repos"
  rm -rf "$tmpdir"
}
trap restore EXIT

# Point the Cobalt shadow dependency at the locally published version.
patched="$tmpdir/dependencies.gradle.patched"
matches=0
while IFS= read -r line || [[ -n "$line" ]]; do
  if [[ "$line" =~ (shadowImplementation\([[:space:]]*[\"\']cc\.tweaked:cobalt:)([^\"\']+)([\"\']\)) ]]; then
    line="${BASH_REMATCH[1]}${version}${BASH_REMATCH[3]}"
    matches=$((matches + 1))
  fi
  printf '%s\n' "$line"
done < "$deps_backup" > "$patched"

if [[ $matches -ne 1 ]]; then
  echo "Expected exactly one shadowImplementation(\"cc.tweaked:cobalt:...\") entry, found $matches" >&2
  exit 1
fi
cp "$patched" "$deps"

# settings.gradle.kts only has mavenLocal() under pluginManagement, which resolves
# plugins, not project dependencies. Add it to project repositories for this run.
if ! grep -q 'mavenLocal()' "$repos"; then
  printf '\nrepositories {\n    mavenLocal()\n}\n' >> "$repos"
fi

echo "Building $(basename "$consumer_dir") with Cobalt $version: ${tasks[*]}"
cd "$consumer_dir"
bash "$gradlew" "${tasks[@]}" --no-daemon --stacktrace
