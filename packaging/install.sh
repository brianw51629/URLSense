set -euo pipefail
cd "$(dirname "$0")"

LABEL=com.urlsense.service
APP_SRC="URLSense.app"
APP_DEST="$HOME/Applications/URLSense.app"
PLIST="$HOME/Library/LaunchAgents/$LABEL.plist"
HOME_DIR="$HOME/.urlsense"
EXT_ID="nfggnflooijimfheglpaenpchklgkcpe"
PORT=47615

[ "$(uname -s)" = "Darwin" ] || { echo "This installer is for macOS."; exit 1; }
[ -d "$APP_SRC" ] || { echo "Can't find $APP_SRC next to this script. Run it from the unzipped folder."; exit 1; }

echo "Installing the URLSense app..."
mkdir -p "$HOME/Applications" "$HOME/Library/LaunchAgents" "$HOME_DIR"
chmod 700 "$HOME_DIR"

launchctl bootout "gui/$(id -u)/$LABEL" 2>/dev/null || true
rm -rf "$APP_DEST"
cp -R "$APP_SRC" "$APP_DEST"
xattr -dr com.apple.quarantine "$APP_DEST" 2>/dev/null || true

cat > "$PLIST" <<PLISTEOF
<?xml version="1.0" encoding="UTF-8"?>
<!DOCTYPE plist PUBLIC "-//Apple//DTD PLIST 1.0//EN" "http://www.apple.com/DTDs/PropertyList-1.0.dtd">
<plist version="1.0">
<dict>
  <key>Label</key><string>$LABEL</string>
  <key>ProgramArguments</key>
  <array><string>$APP_DEST/Contents/MacOS/URLSense</string></array>
  <key>RunAtLoad</key><true/>
  <key>KeepAlive</key><dict><key>SuccessfulExit</key><false/></dict>
  <key>ThrottleInterval</key><integer>10</integer>
  <key>StandardOutPath</key><string>$HOME_DIR/service.log</string>
  <key>StandardErrorPath</key><string>$HOME_DIR/service.log</string>
</dict>
</plist>
PLISTEOF

launchctl bootstrap "gui/$(id -u)" "$PLIST"

echo "Checking that it started..."
for _ in 1 2 3 4 5 6 7 8 9 10; do
  if curl -s -m 2 -X POST -H "Origin: chrome-extension://$EXT_ID" -H "Content-Type: application/json" \
       -d '{}' "http://127.0.0.1:$PORT/status" | grep -q '"ok":true'; then
    echo "The URLSense app is running. It will start by itself each time you log in."
    echo
    echo "Next: load the extension in Chrome (steps 3 and 4 in INSTALL.txt)."
    exit 0
  fi
  sleep 1
done
echo "The app didn't answer. Look at $HOME_DIR/service.log for details,"
echo "and see 'If something goes wrong' in INSTALL.txt."
exit 1
