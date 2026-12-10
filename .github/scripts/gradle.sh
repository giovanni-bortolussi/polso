#!/usr/bin/env bash
# Runs ./gradlew with the given arguments. When the first try fails only because a plugin or library could not be
# downloaded (a network hiccup on the runner, seen now and then for the Kotlin plugin), it tries once more with fresh
# dependency metadata. Any other failure (a compile error, a failing test, a lint finding) fails at once.
set -uo pipefail
LOG="$(mktemp)"
./gradlew "$@" 2>&1 | tee "$LOG"
STATUS=${PIPESTATUS[0]}
if [ "$STATUS" -ne 0 ] && grep -qE "UnknownPluginException|was not found in any of the following sources|Could not resolve|Could not GET|Read timed out|Connection reset" "$LOG"; then
  echo "::warning::Download failed, trying once more with --refresh-dependencies"
  ./gradlew "$@" --refresh-dependencies
  STATUS=$?
fi
rm -f "$LOG"
exit "$STATUS"
