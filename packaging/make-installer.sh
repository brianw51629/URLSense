#!/usr/bin/env bash
# Turns the built app and the extension into one double-click installer: dist/URLSense-Installer.pkg
# Called by package.sh on a Mac. Usage: packaging/make-installer.sh path/to/URLSense.app
set -euo pipefail
cd "$(dirname "$0")/.."

APP_PATH="${1:?path to URLSense.app}"
VERSION=1.0.0
ARCH=$(uname -m); [ "$ARCH" = "x86_64" ] || ARCH=arm64
[ -d "$APP_PATH" ] || { echo "make-installer.sh: $APP_PATH not found" >&2; exit 1; }
command -v pkgbuild >/dev/null && command -v productbuild >/dev/null \
  || { echo "make-installer.sh: pkgbuild/productbuild only exist on macOS" >&2; exit 1; }

STAGE=dist/pkgroot
rm -rf "$STAGE" dist/URLSense-component.pkg dist/URLSense-Installer.pkg dist/component.plist
mkdir -p "$STAGE/Applications/URLSense"
cp -R "$APP_PATH" "$STAGE/Applications/URLSense/URLSense.app"
cp -R browser-extension "$STAGE/Applications/URLSense/Chrome Extension"
cp "packaging/Uninstall URLSense.command" "$STAGE/Applications/URLSense/"
chmod +x "$STAGE/Applications/URLSense/Uninstall URLSense.command"

# By default the installer "updates" a copy of the app it finds anywhere on the Mac (such as the one in
# dist/) instead of installing to Applications. This list says: always install to the place we chose.
cat > dist/component.plist <<'PLIST'
<?xml version="1.0" encoding="UTF-8"?>
<!DOCTYPE plist PUBLIC "-//Apple//DTD PLIST 1.0//EN" "http://www.apple.com/DTDs/PropertyList-1.0.dtd">
<plist version="1.0">
<array>
  <dict>
    <key>RootRelativeBundlePath</key>
    <string>Applications/URLSense/URLSense.app</string>
    <key>BundleIsRelocatable</key>
    <false/>
    <key>BundleHasStrictIdentifier</key>
    <false/>
    <key>BundleIsVersionChecked</key>
    <false/>
    <key>BundleOverwriteAction</key>
    <string>upgrade</string>
  </dict>
</array>
</plist>
PLIST

chmod +x packaging/installer/scripts/postinstall
pkgbuild --root "$STAGE" \
  --component-plist dist/component.plist \
  --identifier com.urlsense.pkg \
  --version "$VERSION" \
  --install-location / \
  --scripts packaging/installer/scripts \
  dist/URLSense-component.pkg

sed -e "s/@ARCH@/$ARCH/" -e "s/@VERSION@/$VERSION/" packaging/installer/distribution.xml > dist/distribution.xml
productbuild --distribution dist/distribution.xml \
  --resources packaging/installer/resources \
  --package-path dist \
  dist/URLSense-Installer.pkg

rm -rf "$STAGE" dist/component.plist dist/URLSense-component.pkg dist/distribution.xml
echo "Installer: dist/URLSense-Installer.pkg"
