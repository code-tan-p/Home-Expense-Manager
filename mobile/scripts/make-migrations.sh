#!/usr/bin/env bash
# Regenerates src/generated/migrations.js from the computer program's migration files.
#
# It runs the computer program's own Flyway on an empty database, then copies each migration's SQL and Flyway's
# checksum into a file the phone app is built with. Run it after adding a migration to src/main/resources/db/migration.
# Needs Java 21 and the Maven dependencies (downloaded once by ./mvnw).
set -euo pipefail

here="$(cd "$(dirname "$0")" && pwd)"
mobile="$(dirname "$here")"
repo="$(dirname "$mobile")"
migrations="$repo/src/main/resources/db/migration"
work="$(mktemp -d)"
trap 'rm -rf "$work"' EXIT

(cd "$repo" && ./mvnw -q -o dependency:build-classpath -Dmdep.outputFile="$work/cp.txt" >/dev/null)
java -cp "$(cat "$work/cp.txt")" "$here/MakeSchema.java" "$migrations" "$work/schema.db"
node "$here/export-migrations.mjs" "$work/schema.db" "$migrations" "$mobile/src/generated/migrations.js"
