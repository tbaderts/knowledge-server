#!/usr/bin/env bash
set -euo pipefail

# Wrapper script to build and launch kb-server. It builds the jar (skipping tests for a faster
# start) and runs it; extra arguments are forwarded to the application.
#
# The Spring profile chooses the MCP transport. Without SPRING_PROFILES_ACTIVE the server speaks
# MCP over stdio (what an MCP client starts as a subprocess). With SPRING_PROFILES_ACTIVE=local or
# dev it serves MCP over HTTP at /mcp instead.

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
PROJECT_DIR="$SCRIPT_DIR"

cd "$PROJECT_DIR"

# Build output goes to stderr: over stdio, stdout belongs to the MCP protocol.
./gradlew -q bootJar -x test >&2

# Prefer the Spring Boot executable jar (exclude the "-plain" classifier jar)
JAR_FILE=$(ls -1 build/libs/*-SNAPSHOT.jar 2>/dev/null | grep -v -- '-plain' | head -n1 || true)

# Fallback: if not found (e.g. naming changed), try any snapshot jar as last resort
if [[ -z "${JAR_FILE}" ]]; then
  JAR_FILE=$(ls -1 build/libs/*-SNAPSHOT.jar 2>/dev/null | head -n1 || true)
fi

if [[ -z "${JAR_FILE}" || ! -f "${JAR_FILE}" ]]; then
  echo "Failed to locate built jar in build/libs" >&2
  exit 1
fi

exec java ${JAVA_OPTS:-} -jar "$JAR_FILE" \
  ${SPRING_PROFILES_ACTIVE:+--spring.profiles.active=${SPRING_PROFILES_ACTIVE}} \
  --spring.main.banner-mode=off \
  "$@"
