#!/usr/bin/env bash
# Runs ./gradlew with the given arguments and, ONLY when the failure is a dependency or plugin that could not be
# resolved, waits and runs it again with --refresh-dependencies (up to 2 more times).
#
# Why (02/12/2026): right after the Kotlin 2.2.21 -> 2.4.21 bump (#1095) the "Telas" job failed several times in ~8 s with
# "Plugin [id: 'org.jetbrains.kotlin.android', version: '2.4.21'] was not found in any of the following sources", while
# other runs of the same commit, with the same restored caches, resolved it. A 404 from a repository mirror that has not
# caught up yet looks exactly like that ("not found", no network error), and Gradle remembers a missing module for a while,
# so a plain retry in the same run would not ask the network again: --refresh-dependencies does.
#
# Except on HTTP 429 (21/12/2026, Maven Central rate limit): --refresh-dependencies asks again for EVERY dependency, which
# is exactly what a rate limit cannot take. Then the retry is a plain one, after a longer wait.
#
# A failing test, a compile error or anything else is NOT retried: the exit code of the first run is returned as is.
# Usage: scripts/gradle-retry.sh :app:testReleaseUnitTest --no-daemon ...
set -u
cd "$(dirname "$0")/.." || exit 1

log=$(mktemp)
trap 'rm -f "$log"' EXIT

# The pattern of a resolution failure. "There were failing tests" and compile errors never match.
resolucao='was not found in any of the following sources|Could not resolve all (files|dependencies|artifacts)|Could not resolve plugin artifact|Could not (GET|HEAD) .https?://'

tentativa=1
extra=()
while :; do
  ./gradlew "$@" "${extra[@]}" 2>&1 | tee "$log"
  rc=${PIPESTATUS[0]}
  [ "$rc" -eq 0 ] && exit 0
  if [ "$tentativa" -ge 3 ] || ! grep -Eq "$resolucao" "$log"; then exit "$rc"; fi
  espera=$((tentativa * 30))
  extra=(--refresh-dependencies --stacktrace)
  if grep -q 'status code 429' "$log"; then
    extra=(--stacktrace)
    espera=$((espera * 2))   # 60 e 120 s: cabe no prazo dos jobs de telas
  fi
  echo "::warning::gradle-retry: dependency resolution failed (attempt $tentativa of 3); trying again in ${espera}s (${extra[*]})"
  sleep "$espera"
  tentativa=$((tentativa + 1))
done
