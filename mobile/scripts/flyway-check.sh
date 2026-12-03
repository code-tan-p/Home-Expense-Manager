#!/usr/bin/env bash
# Opens a database file with the computer program's own Flyway (validate + migrate) and fails if it would be refused.
# Usage: scripts/flyway-check.sh <file.db>
set -euo pipefail
here="$(cd "$(dirname "$0")" && pwd)"
repo="$(dirname "$(dirname "$here")")"
cp_file="$(mktemp)"
trap 'rm -f "$cp_file"' EXIT
(cd "$repo" && ./mvnw -q -o dependency:build-classpath -Dmdep.outputFile="$cp_file" >/dev/null)
java -cp "$(cat "$cp_file")" "$here/CheckWithFlyway.java" "$repo/src/main/resources/db/migration" "$1" 2>&1 | grep -v " INFO \| WARN "
