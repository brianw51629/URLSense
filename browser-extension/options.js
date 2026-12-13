const $ = id => document.getElementById(id);

function say(text, kind = "") {
  $("status").textContent = text;
  $("status").className = kind;
}

async function load() {
  try {
    const s = await Pipeline.appStatus();
    $("app").textContent = "URLSense app: running (version " + s.version + ").";
    $("groqHint").textContent = s.groqKey ? "A key is saved. Leave empty to keep it." : "";
    if (s.urlscanKey) $("urlscanHint").textContent = "A key is saved. Leave empty to keep it.";
    if (s.groqKey) $("intro").textContent = "Paste a new key to replace a saved one. Leave a box empty to keep what is saved.";
    $("model").placeholder = s.model || "";
    $("save").disabled = false;
    return s;
  } catch (e) {
    $("app").textContent = "URLSense app: not running. Open the URLSense app, then reload this page.";
    $("save").disabled = true;
    return null;
  }
}

$("show").addEventListener("change", () => {
  const type = $("show").checked ? "text" : "password";
  $("groq").type = type;
  $("urlscan").type = type;
});

$("save").addEventListener("click", async () => {
  const groq = $("groq").value.trim();
  const urlscan = $("urlscan").value.trim();
  const model = $("model").value.trim();
  const before = await load();
  if (!before) return say("The URLSense app isn't running, so nothing can be saved yet.", "bad");

  let problem = null;
  if (!groq && !before.groqKey) problem = "Enter your Groq API key.";
  else if (groq) problem = Pipeline.keyFormatProblem(groq);
  if (!problem && urlscan) problem = Pipeline.keyFormatProblem(urlscan);
  if (problem) return say(problem, "bad");

  $("save").disabled = true;
  try {
    say(groq ? "Checking the key with Groq…" : "Saving…");
    const r = await Pipeline.saveSettings({ groqKey: groq, urlscanKey: urlscan, groqModel: model });
    if (r.status === "rejected") return say(r.message, "bad");
    $("groq").value = "";
    $("urlscan").value = "";
    $("model").value = "";
    await load();
    const note = r.status === "unreachable" ? " (Couldn't check the key: " + r.message + " It was saved anyway.)" : "";
    say("Saved." + note, "ok");
  } catch (e) {
    say(e instanceof Pipeline.UserError ? e.message : "Couldn't save the settings.", "bad");
  } finally {
    $("save").disabled = false;
  }
});

load();
