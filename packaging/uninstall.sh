#!/usr/bin/env bash
set -uo pipefail
LABEL=com.urlsense.service
launchctl bootout "gui/$(id -u)/$LABEL" 2>/dev/null
rm -f "$HOME/Library/LaunchAgents/$LABEL.plist"
rm -rf "$HOME/Applications/URLSense.app"
echo "The URLSense app is removed."
printf "Also delete your saved API keys (~/.urlsense)? [y/N] "
read -r answer
if [ "$answer" = "y" ] || [ "$answer" = "Y" ]; then rm -rf "$HOME/.urlsense"; echo "Keys deleted."; fi
echo "To finish, remove the extension on chrome://extensions."
