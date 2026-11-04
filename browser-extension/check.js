const $ = id => document.getElementById(id);

// The URL to check, normalized the same way Chrome normalizes it, without any #fragment.
const target = (() => {
  try {
    const u = new URL(location.hash.slice(1));
    u.hash = "";
    return u.protocol === "http:" || u.protocol === "https:" ? u.href : "";
  } catch {
    return "";
  }
})();
const CACHE_KEY = "safe:" + target;
const host = target ? new URL(target).hostname : "";

/**
 * True for addresses that are part of logging in: sign-in pages, and the hops back from a
 * sign-in service, which carry one-time codes (?code=…&state=…, SAML responses, tokens).
 */
function isSignInUrl(href) {
  const u = new URL(href);
  const signInSegment = /^(log-?in|log-?on|sign-?in|sign-?on|sso|saml2?|oauth2?|openid|oidc|auth|authorize|authorization|callback|session|sessions)$/i;
  if (u.pathname.split("/").some(seg => signInSegment.test(seg))) return true;
  const q = u.searchParams;
  return (q.has("code") && q.has("state")) || q.has("SAMLResponse") || q.has("SAMLRequest")
      || q.has("id_token") || q.has("access_token");
}

function show(verdict, heading, details, confidence = "") {
  $("card").className = verdict;
  $("verdict").textContent = heading;
  $("confidence").textContent = confidence;
  $("details").textContent = details;
  $("choices").replaceChildren();
  const busy = verdict === "checking";
  $("back").hidden = busy && !lastCanLeave;
  $("proceed").hidden = busy || verdict === "blocked" || verdict === "asking";
  $("retry").hidden = verdict !== "error";
}
let lastCanLeave = false;
let running = false;

/** Shows a question with buttons and resolves with the index of the one clicked. */
function ask(heading, details, labels) {
  show("asking", heading, details);
  return new Promise(resolve => {
    labels.forEach((label, i) => {
      const b = document.createElement("button");
      b.textContent = label;
      if (i === 0) b.className = "primary";
      b.addEventListener("click", () => resolve(i));
      $("choices").append(b);
    });
  });
}

async function proceed() {
  const reply = await chrome.runtime.sendMessage({ type: "allowOnce", url: target });
  if (!reply?.ok) {
    show("blocked", "Couldn't open the page", reply?.error || "The extension couldn't let this page through.");
    return;
  }
  location.replace(reply.url);
}

async function goBack() {
  if (history.length > 1) { history.back(); return; }
  const tab = await chrome.tabs.getCurrent();   // nothing to go back to: close the tab instead
  if (tab) chrome.tabs.remove(tab.id);
}

function present(r, prefix = "") {
  const details = prefix + r.reasoning + (r.redFlags ? "\n\n" + r.redFlags : "");
  const heading = r.verdict === "unsafe" ? "Unsafe" : r.verdict === "safe" ? "Safe" : "Unsure";
  show(r.verdict, heading, details, r.confidence);
}

function fail(e, fallback) {
  const msg = e instanceof Pipeline.UserError ? e.message : "Something went wrong while checking this link.";
  show("error", "Not checked", (fallback ? fallback + "\n\n" : "") + msg);
  const needsSettings = e instanceof Pipeline.UserError
    && ["no-key", "bad-key", "bad-model"].includes(e.kind);
  $("settings").hidden = !needsSettings;
  $("retry").hidden = false;
}

async function check() {
  if (running) return;
  running = true;
  $("settings").hidden = true;
  try {
    await run();
  } finally {
    running = false;
  }
}

async function run() {
  lastCanLeave = true;
  show("checking", "Checking…", "Reading the link and looking up how old its domain is. The site itself is not contacted.");

  const cached = (await chrome.storage.session.get(CACHE_KEY))[CACHE_KEY];
  if (cached && Date.now() - cached < URLSENSE.SAFE_CACHE_MINUTES * 60_000) return proceed();

  // Logging in: check only the site itself (https://host/), never the sign-in address with its
  // codes. (Sites that already passed are trusted and never reach this page at all.)
  const signIn = isSignInUrl(target);
  const urlToCheck = signIn ? new URL(target).origin + "/" : target;
  const prefix = signIn ? "This is a sign-in address, so only the site " + host + " was checked.\n\n" : "";

  const settings = await Pipeline.getSettings();
  if (!settings.groqKey) return fail(new Pipeline.UserError("No Groq API key is set yet. Add one in the settings.", "no-key"));

  let r;
  try {
    r = await Pipeline.checkUrl(urlToCheck, settings);
  } catch (e) {
    return fail(e);
  }

  if (r.verdict === "safe") {
    await chrome.storage.session.set({ [CACHE_KEY]: Date.now() });
    await chrome.runtime.sendMessage({ type: "trustSite", url: target });   // stop checking this site
    return proceed();
  }
  present(r, prefix);
  if (r.verdict === "unsure") return askSource(r, urlToCheck, settings, prefix);
}

/** Unsure: ask where the link came from. Email/text means unsafe. Anywhere else, check redirects. */
async function askSource(r, url, settings, prefix) {
  const pick = await ask("Unsure",
    prefix + "The AI couldn't decide on this link.\n\nWhere did you get it?\n\n"
    + "If you choose \"Somewhere else\", URLSense will connect to the link from this computer to read "
    + "its redirects, so the site's owner can see your IP address.",
    ["Email or text message", "Somewhere else"]);
  if (pick === 0) {
    r.verdict = "unsafe";
    r.confidence = "";
    r.reasoning = "Marked unsafe because the link came from an email or text. "
      + "Links sent straight to you can be made just for you, and clicking one can "
      + "tell the sender that your address or number is real and active.\n\n"
      + "Original AI assessment: " + r.reasoning;
    return present(r);
  }

  lastCanLeave = true;
  show("checking", "Checking redirects…", "Connecting to the link from this computer.");
  let second;
  try {
    const signals = [...r.signals, "Redirect chain: " + await Pipeline.safeHeaderCheck(url)];
    second = await Pipeline.classify(url, signals, settings);
  } catch (e) {
    r.reasoning = "Redirect check unavailable: " + (e.message || "failed") + "\n\n" + r.reasoning;
    return present(r);
  }
  if (second.verdict === "safe") {
    second.verdict = "unsure";
    second.confidence = "";
    second.reasoning = "The redirect check found nothing alarming, but that isn't enough "
      + "to call the link safe. " + second.reasoning;
  }
  present(second);
  if (second.verdict === "unsure") return askScan(second, url, settings);
}

/** Still unsure after the redirect check: ask before sending the link to urlscan.io. */
async function askScan(before, url, settings) {
  const pick = await ask("Unsure",
    "The redirect check wasn't enough to decide.\n\nScan this link with urlscan.io? The link is sent to "
    + "urlscan.io, which visits it from its own servers (not your computer) and keeps the scan non-public. "
    + "The scan can take a minute or two.",
    ["Scan with urlscan.io", "No thanks"]);
  if (pick !== 0) return present(before);

  show("checking", "Scanning with urlscan.io…", "This can take a minute or two.");
  try {
    const s = await Pipeline.urlscanCheck(url, settings);
    s.reasoning += "\n\nAssessment before the scan: " + before.reasoning;
    present(s);
  } catch (e) {
    before.reasoning = "Scan unavailable: " + (e.message || "failed") + "\n\n" + before.reasoning;
    present(before);
  }
}

if (window.top !== window) {
  // Another site has put this page inside a frame, likely to trick a click on "Open anyway".
  // Show nothing and contact nothing.
  document.body.replaceChildren();
} else {
  $("url").textContent = target;
  $("back").addEventListener("click", goBack);
  $("retry").addEventListener("click", check);
  $("proceed").addEventListener("click", proceed);
  $("settings").addEventListener("click", () => chrome.runtime.openOptionsPage());

  if (!target) {
    show("blocked", "Nothing to check", "This page was opened without a link to check.");
  } else if (document.prerendering) {
    // Chrome sometimes preloads the top search result. Don't start a check (and pop up the app)
    // until the user actually opens it.
    document.addEventListener("prerenderingchange", check, { once: true });
  } else {
    check();
  }
}
