const Pipeline = (() => {
  const APP = "http://127.0.0.1:" + URLSENSE.PORT;

  class UserError extends Error {
    constructor(message, kind) {
      super(message);
      this.name = "UserError";
      this.kind = kind;
    }
  }

  const NO_APP = "The URLSense app isn't running, so this link hasn't been checked. "
    + "Open the URLSense app (it normally starts when you log in) and try again.";

  async function call(path, body, ms) {
    const ctrl = new AbortController();
    const timer = setTimeout(() => ctrl.abort(), ms || 40000);
    let resp;
    try {
      resp = await fetch(APP + path, {
        method: body === undefined ? "GET" : "POST",
        headers: body === undefined ? {} : { "Content-Type": "application/json" },
        body: body === undefined ? undefined : JSON.stringify(body),
        credentials: "omit", cache: "no-store", referrerPolicy: "no-referrer", signal: ctrl.signal
      });
    } catch (e) {
      if (e && e.name === "AbortError") throw new UserError("The URLSense app took too long to answer.", "timeout");
      throw new UserError(NO_APP, "no-app");
    } finally {
      clearTimeout(timer);
    }
    if (resp.status === 403) {
      throw new UserError("The URLSense app refused the request. Make sure the extension and the app are from the same release.", "refused");
    }
    let data = null;
    try { data = await resp.json(); } catch {}
    if (data && data.error) throw new UserError(String(data.error.message || "Something went wrong."), String(data.error.kind || "app"));
    if (!resp.ok || !data) throw new UserError("The URLSense app answered with HTTP " + resp.status + ".", "app");
    return data;
  }

  async function appStatus() {
    return call("/status", {}, 5000);
  }

  async function getSettings() {
    const s = await appStatus();
    return { groqKey: s.groqKey ? "stored in the app" : "", urlscanKey: s.urlscanKey ? "stored in the app" : "", groqModel: s.model || "" };
  }

  function keyFormatProblem(key) {
    if (/[^\x21-\x7e]/.test(key)) {
      return "A key has no spaces, line breaks or special characters. Copy it again and paste only the key.";
    }
    return key.length < 8 ? "That is too short to be an API key." : null;
  }

  async function saveSettings(update) {
    return call("/settings", update, 20000);
  }

  function toResult(d) {
    return {
      verdict: d.verdict, confidence: d.confidence || "", reasoning: d.reasoning || "",
      redFlags: d.redFlags || "", signals: Array.isArray(d.signals) ? d.signals : []
    };
  }

  async function checkUrl(url) {
    return toResult(await call("/check", { url }, 45000));
  }

  async function classify(url, signals) {
    return toResult(await call("/classify", { url, signals }, 45000));
  }

  async function safeHeaderCheck(url) {
    return String((await call("/redirect", { url }, 30000)).chain || "");
  }

  async function urlscanCheck(url) {
    return toResult(await call("/scan", { url }, 150000));
  }

  return { UserError, appStatus, getSettings, keyFormatProblem, saveSettings, checkUrl, classify, safeHeaderCheck, urlscanCheck };
})();
