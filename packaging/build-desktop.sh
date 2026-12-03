#!/usr/bin/env bash
# Builds the installed (desktop) version of Home Expense Manager with the JDK's own jpackage:
# a program that carries its own Java, opens in the browser, needs no internet and no sign-in.
#
#   packaging/build-desktop.sh [type] [--skip-build]
#
#   type:  app-image  a plain folder with the program (default; any system, good for a first test)
#          exe | msi  Windows installer          (must be run on Windows, needs WiX 3 for exe/msi)
#          deb | rpm  Linux installer            (must be run on Linux)
#          dmg | pkg  Mac installer              (must be run on a Mac)
#
# A Windows installer can only be built on Windows, a Linux one on Linux. The workflow in
# .github/workflows/desktop-installers.yml does each on its own system for free.
# The result is in packaging/output/. Needs JDK 21 (jpackage, jlink, jdeps) on the PATH or in JAVA_HOME.
set -euo pipefail

TYPE="${1:-app-image}"
SKIP_BUILD="no"
for arg in "$@"; do [ "$arg" = "--skip-build" ] && SKIP_BUILD="yes"; done
[ "$TYPE" = "--skip-build" ] && TYPE="app-image"

HERE="$(cd "$(dirname "$0")" && pwd)"
ROOT="$(cd "$HERE/.." && pwd)"
WORK="$HERE/build"
OUT="$HERE/output"
NAME="Home Expense Manager"
# jpackage needs a plain number such as 0.1.0 (no -SNAPSHOT).
VERSION="${APP_VERSION:-$(sed -n 's:.*<version>\([0-9][0-9.]*\)\(-SNAPSHOT\)\{0,1\}</version>.*:\1:p' "$ROOT/pom.xml" | sed -n 2p)}"
VERSION="${VERSION:-0.1.0}"

if [ -n "${JAVA_HOME:-}" ] && [ -x "$JAVA_HOME/bin/jpackage" ]; then
  export PATH="$JAVA_HOME/bin:$PATH"
fi
for tool in jpackage jlink jdeps jar; do
  command -v "$tool" > /dev/null || { echo "Missing $tool: install a JDK 21 and try again." >&2; exit 1; }
done

echo "== Home Expense Manager $VERSION: building a '$TYPE' package"
if [ "$SKIP_BUILD" = "no" ]; then
  # -Pdesktop ships JavaFX (the program's own window) inside the jar; normal builds leave it out.
  (cd "$ROOT" && chmod +x mvnw && ./mvnw -q -B -Pdesktop -DskipTests package)
fi
JAR="$ROOT/target/home-expense-manager.jar"
[ -f "$JAR" ] || { echo "Missing $JAR: build the program first." >&2; exit 1; }

rm -rf "$WORK" "$OUT" && mkdir -p "$WORK/input" "$WORK/unpacked" "$OUT"
cp "$JAR" "$WORK/input/"

# 1. Which parts of Java the program really uses. jdeps cannot look inside the program's single jar,
#    so it is unpacked first. A few more are added for things only used while it runs.
echo "== Working out which parts of Java are needed"
# Relative paths here, so Git Bash on Windows does not rewrite them.
MODULES="$(cd "$WORK/unpacked" && jar xf "$JAR" && jdeps --multi-release 21 --ignore-missing-deps --print-module-deps \
  --class-path 'BOOT-INF/lib/*' BOOT-INF/classes)"
if ! ls "$WORK/unpacked/BOOT-INF/lib" | grep -q '^javafx-web'; then
  echo "This jar was built without the program window (JavaFX). Build it with: ./mvnw -Pdesktop -DskipTests package" >&2
  exit 1
fi
# Also needed by JavaFX's web view (jdk.jsobject, jdk.xml.dom) and for mail over TLS (jdk.crypto.ec).
MODULES="$MODULES,java.sql,java.naming,java.management,java.desktop,java.net.http,java.xml,java.logging,java.prefs,jdk.unsupported,jdk.crypto.ec,jdk.zipfs,jdk.jsobject,jdk.xml.dom"
echo "   $MODULES"

# 2. A small Java of its own, so the family does not need Java installed.
echo "== Building the bundled Java"
jlink --add-modules "$MODULES" --strip-debug --no-header-files --no-man-pages --compress zip-6 \
  --output "$WORK/runtime"

# 3. The package.
COMMON=(--name "$NAME" --app-version "$VERSION" --vendor "Home Expense Manager"
  --description "Household staff pay, attendance and advances. Works offline on this computer."
  --input "$WORK/input" --main-jar home-expense-manager.jar
  --main-class org.springframework.boot.loader.launch.JarLauncher
  --runtime-image "$WORK/runtime" --dest "$OUT"
  --java-options "-Dhome-expense.desktop=true" --java-options "-Xmx512m" --java-options "-XX:+UseSerialGC")

case "$TYPE" in
  exe|msi)
    # Per-user install: no administrator password is asked on a family computer. The fixed id lets a newer
    # installer replace an older one while the records, which live in the user's own folder, stay as they are.
    EXTRA=(--type "$TYPE" --icon "$HERE/icon.ico" --win-menu --win-shortcut --win-dir-chooser --win-per-user-install
      --win-upgrade-uuid "7c1f0a52-3d0e-4b6e-9a5d-2f8c6b1e4d97")
    ;;
  deb|rpm)
    EXTRA=(--type "$TYPE" --icon "$HERE/icon.png" --linux-shortcut --linux-menu-group "Office"
      --linux-package-name home-expense-manager --linux-app-category office
      --linux-package-deps "libgtk-3-0, libgl1, libxxf86vm1")
    [ "$TYPE" = "deb" ] && EXTRA+=(--linux-deb-maintainer "home-expense-manager@localhost")
    ;;
  dmg|pkg)
    EXTRA=(--type "$TYPE")
    ;;
  app-image)
    case "$(uname -s)" in
      MINGW*|MSYS*|CYGWIN*) EXTRA=(--type app-image --icon "$HERE/icon.ico") ;;
      Linux) EXTRA=(--type app-image --icon "$HERE/icon.png") ;;
      *) EXTRA=(--type app-image) ;;
    esac
    ;;
  *)
    echo "Unknown type '$TYPE'. Use app-image, exe, msi, deb, rpm, dmg or pkg." >&2
    exit 1
    ;;
esac

echo "== Packaging"
jpackage "${COMMON[@]}" "${EXTRA[@]}"
echo "== Done. Result in $OUT:"
ls -la "$OUT"
