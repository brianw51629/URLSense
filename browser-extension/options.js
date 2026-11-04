const $ = id => document.getElementById(id);

function say(text, kind = "") {
  $("status").textContent = text;
  $("status").className = kind;
}

async function load() {
  const s = await Pipeline.getSettings();
  const stored = await chrome.storage.local.get("groqModel");
  $("model").value = stored.groqModel || "";
  $("model").placeholder = URLSENSE.GROQ_MODEL;
  $("groqHint").textContent = s.groqKey ? "A key is saved. Leave empty to keep it." : "";
  if (s.urlscanKey) $("urlscanHint").textContent = "A key is saved. Leave empty to keep it.";
  if (s.groqKey) $("intro").textContent = "Paste a new key to replace a saved one. Leave a box empty to keep what is saved.";
  return s;
}

$("show").addEventListener("change", () => {
  const type = $("show").checked ? "text" : "password";
  $("groq").type = type;
  $("urlscan").type = type;
});

$("save").addEventListener("click", async () => {
  const saved = await Pipeline.getSettings();
  const groq = $("groq").value.trim();
  const urlscan = $("urlscan").value.trim();
  const model = $("model").value.trim();

  let problem = null;
  if (!groq && !saved.groqKey) problem = "Enter your Groq API key.";
  else if (groq) problem = Pipeline.keyFormatProblem(groq);
  if (!problem && urlscan) problem = Pipeline.keyFormatProblem(urlscan);
  if (problem) return say(problem, "bad");

  $("save").disabled = true;
  try {
    let note = "";
    const keyToTest = groq || saved.groqKey;
    say("Checking the key with Groq…");
    const test = await Pipeline.testGroqKey(keyToTest);
    if (test.status === "rejected") return say(test.message, "bad");
    if (test.status === "unreachable") {
      note = " (Couldn't check the key: " + test.message + " It was saved anyway.)";
    } else if (test.models.length && !test.models.includes(model || URLSENSE.GROQ_MODEL)) {
      note = " Heads up: Groq doesn't list the model \"" + (model || URLSENSE.GROQ_MODEL)
        + "\" for this key. Pick another one under Advanced if checks fail.";
    }
    const update = { groqModel: model };
    if (groq) update.groqKey = groq;
    if (urlscan) update.urlscanKey = urlscan;
    await chrome.storage.local.set(update);
    $("groq").value = "";
    $("urlscan").value = "";
    await load();
    say("Saved." + note, "ok");
  } finally {
    $("save").disabled = false;
  }
});

load();
