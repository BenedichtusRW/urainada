const OFFSCREEN_PATH = "offscreen.html";
let creatingOffscreen = null;

async function hasOffscreenDocument() {
  if (chrome.runtime.getContexts) {
    const contexts = await chrome.runtime.getContexts({
      contextTypes: ["OFFSCREEN_DOCUMENT"],
      documentUrls: [chrome.runtime.getURL(OFFSCREEN_PATH)],
    });
    return contexts.length > 0;
  }
  return false;
}

async function ensureOffscreenDocument() {
  if (await hasOffscreenDocument()) return;
  if (creatingOffscreen) {
    await creatingOffscreen;
    return;
  }
  creatingOffscreen = chrome.offscreen
    .createDocument({
      url: OFFSCREEN_PATH,
      reasons: ["USER_MEDIA", "AUDIO_PLAYBACK"],
      justification:
        "Memproses efek audio real-time (EQ 3-Band, Hall Reverb, Bass Boost, Limiter) dari tab aktif secara lokal tanpa server.",
    })
    .finally(() => {
      creatingOffscreen = null;
    });
  await creatingOffscreen;
}

async function sendToOffscreen(msg) {
  await ensureOffscreenDocument();
  return await chrome.runtime.sendMessage({ ...msg, target: "offscreen" });
}

chrome.tabs.onRemoved.addListener((tabId) => {
  hasOffscreenDocument()
    .then((exists) => {
      if (!exists) return;
      return chrome.runtime.sendMessage({
        target: "offscreen",
        type: "URAINADA_OFFSCREEN_STOP",
        tabId,
      });
    })
    .catch(() => undefined);
});

chrome.runtime.onMessage.addListener((msg, _sender, sendResponse) => {
  if (!msg || typeof msg !== "object" || msg.target === "offscreen") return;

  if (msg.type === "URAINADA_BG_STATUS") {
    (async () => {
      try {
        const exists = await hasOffscreenDocument();
        if (!exists) {
          sendResponse({ ok: true, captured: false, state: null });
          return;
        }
        const resp = await chrome.runtime.sendMessage({
          target: "offscreen",
          type: "URAINADA_OFFSCREEN_STATUS",
          tabId: msg.tabId,
        });
        sendResponse(resp || { ok: true, captured: false, state: null });
      } catch {
        sendResponse({ ok: true, captured: false, state: null });
      }
    })();
    return true;
  }

  if (msg.type === "URAINADA_BG_START") {
    (async () => {
      try {
        const resp = await sendToOffscreen({
          type: "URAINADA_OFFSCREEN_START",
          tabId: msg.tabId,
          streamId: msg.streamId,
          state: msg.state,
        });
        sendResponse(resp || { ok: false, error: "Offscreen tidak merespons." });
      } catch (err) {
        sendResponse({ ok: false, error: String(err?.message || err) });
      }
    })();
    return true;
  }

  if (msg.type === "URAINADA_BG_UPDATE") {
    (async () => {
      try {
        const exists = await hasOffscreenDocument();
        if (!exists) {
          sendResponse({ ok: false, needCapture: true });
          return;
        }
        const resp = await chrome.runtime.sendMessage({
          target: "offscreen",
          type: "URAINADA_OFFSCREEN_UPDATE",
          tabId: msg.tabId,
          state: msg.state,
        });
        sendResponse(resp || { ok: false, needCapture: true });
      } catch {
        sendResponse({ ok: false, needCapture: true });
      }
    })();
    return true;
  }

  if (msg.type === "URAINADA_BG_STOP") {
    (async () => {
      try {
        const exists = await hasOffscreenDocument();
        if (!exists) {
          sendResponse({ ok: true, captured: false });
          return;
        }
        const resp = await chrome.runtime.sendMessage({
          target: "offscreen",
          type: "URAINADA_OFFSCREEN_STOP",
          tabId: msg.tabId,
        });
        sendResponse(resp || { ok: true, captured: false });
      } catch {
        sendResponse({ ok: true, captured: false });
      }
    })();
    return true;
  }
});
