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

pkgbuild --analyze --root "$STAGE" dist/component.plist >/dev/null
COUNT=$(grep -c "<key>RootRelativeBundlePath</key>" dist/component.plist || true)
for ((i = 0; i < COUNT; i++)); do
  /usr/libexec/PlistBuddy -c "Set :$i:BundleIsRelocatable false" dist/component.plist
done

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
