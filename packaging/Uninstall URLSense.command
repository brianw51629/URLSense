#!/bin/bash
LABEL=com.urlsense.service
launchctl bootout "gui/$(id -u)/$LABEL" 2>/dev/null
rm -f "$HOME/Library/LaunchAgents/$LABEL.plist"
echo "Removing the app (your Mac password may be asked, because the installer put it in Applications)..."
sudo rm -rf /Applications/URLSense
pkgutil --pkgs 2>/dev/null | grep -q '^com.urlsense.pkg$' && sudo pkgutil --forget com.urlsense.pkg >/dev/null 2>&1
echo "The URLSense app is removed."
printf "Also delete your saved API keys (~/.urlsense)? [y/N] "
read -r answer
if [ "$answer" = "y" ] || [ "$answer" = "Y" ]; then rm -rf "$HOME/.urlsense"; echo "Keys deleted."; fi
echo "To finish, remove the extension on chrome://extensions. You can close this window."
