#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"

APP_NAME=URLSense
APP_VERSION=1.0.0
JAR=target/URLSense.jar
MAIN_CLASS=UrlSenseService

fail() { echo "package.sh: $*" >&2; exit 1; }
need() { command -v "$1" >/dev/null 2>&1 || fail "'$1' not found. $2"; }

if [ "$(uname -s)" = "Darwin" ] && JH=$(/usr/libexec/java_home -v 21+ 2>/dev/null); then
  export JAVA_HOME="$JH"
  export PATH="$JH/bin:$PATH"
fi

need java     "Install JDK 21 or newer, for example: brew install openjdk@21"
need jpackage "Install a full JDK 21 or newer (a plain Java runtime doesn't include jpackage)."
need jdeps    "Install a full JDK 21 or newer."

JAVA_MAJOR=$(java -version 2>&1 | grep -m1 'version "' | sed -E 's/.*version "([0-9]+).*/\1/')
[ "${JAVA_MAJOR:-0}" -ge 21 ] 2>/dev/null || fail "Java 21 or newer is required (found ${JAVA_MAJOR:-none})."

if [ "${SKIP_MAVEN:-}" != "1" ]; then
  need mvn "Install it with: brew install maven. Or build in IntelliJ (Maven tool window > Lifecycle > package) and run: SKIP_MAVEN=1 ./package.sh"
  mvn -q -DskipTests clean package
fi
[ -f "$JAR" ] || fail "$JAR not found. Run 'mvn package' first."

JAR_LIST=$(unzip -l "$JAR")
if grep -qE '[[:space:]]config\.properties$' <<<"$JAR_LIST"; then
  fail "$JAR contains a config.properties (it could hold real API keys). Remove it and rebuild."
fi
grep -q "$MAIN_CLASS.class" <<<"$JAR_LIST" || fail "$JAR doesn't contain $MAIN_CLASS. Pull the latest code and rebuild."

EXTRA="java.desktop,java.net.http,java.logging,java.naming,jdk.httpserver,jdk.unsupported"
for m in jdk.crypto.ec jdk.crypto.cryptoki; do
  if java --list-modules | grep -q "^$m@"; then EXTRA="$EXTRA,$m"; fi
done
DEPS=$(jdeps --multi-release 21 --ignore-missing-deps --print-module-deps "$JAR" 2>/dev/null | tail -1 || true)
MODULES="$EXTRA${DEPS:+,$DEPS}"
echo "Bundling Java modules: $MODULES"

rm -rf dist
mkdir -p dist/input dist/bundle
cp "$JAR" dist/input/
jpackage \
  --type app-image \
  --name "$APP_NAME" \
  --app-version "$APP_VERSION" \
  --input dist/input \
  --main-jar URLSense.jar \
  --main-class "$MAIN_CLASS" \
  --java-options "-Djava.awt.headless=true" \
  --add-modules "$MODULES" \
  --dest dist/bundle

if [ -d "dist/bundle/$APP_NAME.app" ]; then
  APP_PATH="dist/bundle/$APP_NAME.app"; PLATFORM=mac
  plutil -replace LSUIElement -bool true "$APP_PATH/Contents/Info.plist" 2>/dev/null \
    || plutil -insert LSUIElement -bool true "$APP_PATH/Contents/Info.plist"
  if command -v codesign >/dev/null 2>&1; then codesign --force --deep --sign - "$APP_PATH"; fi
else
  APP_PATH="dist/bundle/$APP_NAME"; PLATFORM=$(uname -s | tr '[:upper:]' '[:lower:]')
fi

OUT="dist/URLSense-app-$PLATFORM"
mkdir -p "$OUT"
cp -R "$APP_PATH" "$OUT/"
cp -R browser-extension "$OUT/browser-extension"
cp packaging/install.sh packaging/uninstall.sh packaging/INSTALL.txt "$OUT/"
chmod +x "$OUT/install.sh" "$OUT/uninstall.sh"

if command -v ditto >/dev/null 2>&1; then
  ditto -c -k --keepParent "$OUT" "$OUT.zip"
else
  (cd dist && zip -qry "URLSense-app-$PLATFORM.zip" "URLSense-app-$PLATFORM")
fi

if command -v pkgbuild >/dev/null 2>&1; then
  bash packaging/make-installer.sh "$APP_PATH"
fi

echo
echo "Done."
[ -f dist/URLSense-Installer.pkg ] && echo "  Installer for users:  dist/URLSense-Installer.pkg"
echo "  Zip with install.sh:  $OUT.zip"
echo "Test the installer: double-click it (right-click > Open the first time), then follow the last screen."
