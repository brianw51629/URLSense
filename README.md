# URLSense
Senior Project

URLSense holds every page you open in Chrome until the link has been checked. Safe links open on their own; unsafe or unsure ones stay blocked with a **Go back** / **Open anyway** choice.

This is the **extension + background app** release. The Chrome extension asks a small app running quietly on your computer to do the checking, and every question is shown in the browser. There is also an extension-only release (branch `extension-only`) that does everything inside Chrome, with a weaker redirect check. Pick whichever fits.

## Install (for users)

You need Google Chrome and a free [Groq API key](https://console.groq.com/keys).

### Windows

1. Download `URLSense-Setup.exe` and open it. Windows may show "Windows protected your PC" because the installer isn't signed: click **More info**, then **Run anyway**.
2. Click through the installer. It puts the URLSense app in your user folder, starts it, and makes it start again every time you log in. The app has no window. It doesn't need admin rights.
3. When it finishes, Chrome's extensions page and a folder window open. In Chrome, turn on **Developer mode**, click **Load unpacked**, and choose the **Chrome Extension** folder.
4. A settings page opens. Follow the steps there to get a free Groq key, paste it, and click **Save**. The key is checked with Groq before it is saved.

To remove it: Settings > Apps > Installed apps > URLSense > Uninstall, then remove the extension on `chrome://extensions`.

### Mac

1. Download `URLSense-Installer.pkg` and open it. The first time, macOS may say it can't check the installer for malware (it isn't signed). Right-click the file, choose **Open**, then **Open** again. If there is no Open button, go to System Settings > Privacy & Security and click **Open Anyway**.
2. Click through the installer (it asks for your Mac password). It puts the URLSense app in Applications, starts it, and makes it start again every time you log in. The app has no window and no Dock icon.
3. When it finishes, Chrome's extensions page and a Finder window open. In Chrome, turn on **Developer mode**, click **Load unpacked**, and choose the **Chrome Extension** folder.
4. A settings page opens. Follow the steps there to get a free Groq key, paste it, and click **Save**.

To remove it: double-click `Uninstall URLSense.command` in Applications > URLSense, and remove the extension on `chrome://extensions`.

(Prefer a zip on Mac? `package.sh` also writes `URLSense-app-mac.zip`, with `install.sh` and `INSTALL.txt` inside.)

### API keys

- **Groq** (required): the AI that judges each link. Free tier, so it has a daily limit; if it runs out, the check page says so.
- **urlscan.io** (optional): only used for the last step, when a link is still unsure after everything else. You are asked before anything is sent, and scans are private.

Keys are typed into the extension's settings page (click the URLSense icon in Chrome's toolbar), handed to the app, and stored only on your computer in `~/.urlsense/config.properties` (readable only by your account). They are sent only to Groq and urlscan.io. Because the file is plain text, anyone who can open your user account can read the keys; treat them like a password.

There is no extension ID to copy: the extension has a fixed ID built into `browser-extension/manifest.json`, and the app already knows it.

## How a link is checked

1. **Tier 1:** domain age plus the AI reading the link itself. Never contacts the site.
2. If unsure, you are asked where the link came from. An email or text is treated as unsafe straight away, because links sent to you can be made just for you.
3. **Tier 2:** the app follows the link's redirects hop by hop from your computer, refusing any hop that points at a private address, so the site's owner can see your IP address. Only after you agree.
4. **Tier 3:** if still unsure, it can send the link to urlscan.io to be opened on their servers. Only after you agree.

A link that was "unsure" can become "unsafe" but never "safe". You can always choose **Open anyway**.

Logging in: form submissions (like sending your password) are never intercepted, and the big sign-in services in `SIGN_IN_DOMAINS` are skipped. For a sign-in address on any other site, only the site itself (`https://host/`) is checked.

Trusted sites: once a page passes (verdict Safe), its host is trusted until Chrome closes, so moving around that site isn't checked again. "Open anyway" doesn't trust the site; it only opens that one page.

## How it fits together

- `browser-extension/`: holds each page load, shows the questions and results, and has the settings page. `pipeline.js` is the only file that talks to the app.
- `src/main/java/UrlSenseService.java`: the background app. It listens on `127.0.0.1:47615` and only answers requests that come from this extension. Endpoints: `/status`, `/check` (Tier 1), `/classify`, `/redirect` (Tier 2), `/scan` (Tier 3), `/settings`.
- `src/main/java/UrlChecker.java`: the checking code the service uses. It also still has the original window version (run its `main` instead if you want the windowed app).

## Build it yourself (developers)

You need JDK 21 or newer and Maven.

- Run from source: open the project in IntelliJ and run `UrlSenseService`, or `mvn package` then `java -jar target/URLSense.jar`.
- Make the Windows installer: in **PowerShell** (not WSL), run `.\package-windows.ps1`. It builds the jar, bundles Java with it, and writes `dist\URLSense-Setup.exe`. You need a JDK 21+, Maven (or `$env:SKIP_MAVEN = "1"` with a jar built in IntelliJ) and Inno Setup 6 (`winget install JRSoftware.InnoSetup`). The installer script is `packaging/windows/installer.iss`.
- Make the Mac download: `./package.sh` builds the jar, bundles Java with it, and writes `dist/URLSense-Installer.pkg` (the Mac installer) and `dist/URLSense-app-mac.zip` (the same thing as a zip with `install.sh`). Already built the jar another way? Run `SKIP_MAVEN=1 ./package.sh`. The installer's pieces are in `packaging/installer/` and `packaging/make-installer.sh`.

Settings live in `~/.urlsense/config.properties`. A `src/main/resources/config.properties` is **not** read and is left out of the jar on purpose, so real keys can't end up in a download. See `src/main/resources/config.properties.example` for the optional settings. If you change `LISTENER_PORT`, change `PORT` in `browser-extension/config.js` to match.

The extension's public key in `manifest.json` only pins its ID. Its private half was thrown away, so nothing can be signed with it, and it protects nothing.

## Known limitations

- Chrome only, and the app must be running for links to be checked (the installers make it start at login).
- The installers and app aren't signed (that needs a paid Apple developer account on Mac, or a code-signing certificate on Windows), so macOS and Windows each ask you to approve the installer once.
- Chrome won't let an installer add an extension, so the extension is added by hand with Developer mode (Load unpacked) unless it is published on the Chrome Web Store.
- Free Groq and urlscan.io accounts have daily limits, and every user needs their own Groq key.
