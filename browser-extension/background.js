importScripts("config.js");

const CHECK_PAGE = chrome.runtime.getURL("check.html");
const GUARD_RULE_ID = 1;
const PASS_SECONDS = 10;

async function installGuardRule() {
  await chrome.declarativeNetRequest.updateDynamicRules({
    removeRuleIds: [GUARD_RULE_ID],
    addRules: [{
      id: GUARD_RULE_ID,
      priority: 1,
      action: { type: "redirect", redirect: { regexSubstitution: CHECK_PAGE + "#\\0" } },
      condition: {
        regexFilter: "^https?://.*",
        resourceTypes: ["main_frame"],
        requestMethods: ["get"],
        excludedRequestDomains: [...URLSENSE.TRUSTED_DOMAINS, ...URLSENSE.SIGN_IN_DOMAINS]
      }
    }]
  });
}
chrome.runtime.onInstalled.addListener(details => {
  installGuardRule();
  if (details.reason === "install") chrome.runtime.openOptionsPage();
});
chrome.action.onClicked.addListener(() => chrome.runtime.openOptionsPage());
chrome.runtime.onStartup.addListener(installGuardRule);

async function getPasses() {
  return (await chrome.storage.session.get("passes")).passes || {};
}

async function revokePass(tabId, onlyRuleId) {
  const passes = await getPasses();
  const pass = passes[tabId];
  if (!pass || (onlyRuleId && pass.ruleId !== onlyRuleId)) return;
  delete passes[tabId];
  await chrome.storage.session.set({ passes });
  await chrome.declarativeNetRequest.updateSessionRules({ removeRuleIds: [pass.ruleId] });
}

function escapeRegex(s) {
  return s.replace(/[\\^$.*+?()[\]{}|]/g, "\\$&");
}

function exactUrlCondition(url, tabId) {
  const base = { tabIds: [tabId], resourceTypes: ["main_frame"], isUrlFilterCaseSensitive: true };
  return /[*^|]/.test(url)
    ? { ...base, regexFilter: "^" + escapeRegex(url) + "$" }
    : { ...base, urlFilter: "|" + url + "|" };
}

async function grantPass(tabId, url) {
  const prev = (await getPasses())[tabId];
  if (prev && prev.url === url && Date.now() - prev.created < PASS_SECONDS * 1000) {
    await revokePass(tabId);
    return { ok: false, error: "Chrome changed this address while opening it, so it can't be let through safely." };
  }
  await revokePass(tabId);

  const ruleId = 100 + Math.floor(Math.random() * 1e9);
  await chrome.declarativeNetRequest.updateSessionRules({
    addRules: [{ id: ruleId, priority: 2, action: { type: "allow" }, condition: exactUrlCondition(url, tabId) }]
  });
  const passes = await getPasses();
  passes[tabId] = { ruleId, url, created: Date.now() };
  await chrome.storage.session.set({ passes });
  setTimeout(() => revokePass(tabId, ruleId), PASS_SECONDS * 1000);
  return { ok: true, url };
}

async function getTrusted() {
  return (await chrome.storage.session.get("trusted")).trusted || {};
}

async function trustSite(host) {
  const trusted = await getTrusted();
  if (trusted[host]) return;
  const ruleId = 100 + Math.floor(Math.random() * 1e9);
  await chrome.declarativeNetRequest.updateSessionRules({
    addRules: [{
      id: ruleId,
      priority: 2,
      action: { type: "allow" },
      condition: { requestDomains: [host], resourceTypes: ["main_frame"] }
    }]
  });
  const latest = await getTrusted();
  latest[host] = ruleId;
  await chrome.storage.session.set({ trusted: latest });
}


async function revokeExpiredPasses() {
  const passes = await getPasses();
  const live = new Set(Object.values(await getTrusted()));
  for (const [tabId, pass] of Object.entries(passes)) {
    if (Date.now() - pass.created >= PASS_SECONDS * 1000) await revokePass(Number(tabId));
    else live.add(pass.ruleId);
  }
  const orphans = (await chrome.declarativeNetRequest.getSessionRules())
    .map(r => r.id).filter(id => !live.has(id));
  if (orphans.length) await chrome.declarativeNetRequest.updateSessionRules({ removeRuleIds: orphans });
}
revokeExpiredPasses();

chrome.runtime.onMessage.addListener((msg, sender, sendResponse) => {
  
  if (sender.id !== chrome.runtime.id || !sender.tab || sender.frameId !== 0
      || !sender.url?.startsWith(CHECK_PAGE)) return;
  if (msg?.type !== "allowOnce" && msg?.type !== "trustSite") return;
  let url;
  try {
    url = new URL(msg.url);
  } catch {
    return;
  }
  if (url.protocol !== "http:" && url.protocol !== "https:") return;
  url.hash = "";
  const work = msg.type === "trustSite"
    ? trustSite(url.hostname).then(() => ({ ok: true }))
    : grantPass(sender.tab.id, url.href);
  work.then(
    sendResponse,
    err => sendResponse({ ok: false, error: String(err) })
  );
  return true;
});

chrome.webNavigation.onCommitted.addListener(({ tabId, frameId, url }) => {
  if (frameId === 0 && !url.startsWith(CHECK_PAGE)) revokePass(tabId);
});
chrome.webNavigation.onErrorOccurred.addListener(({ tabId, frameId }) => {
  if (frameId === 0) revokePass(tabId);
});
chrome.tabs.onRemoved.addListener(tabId => revokePass(tabId));
