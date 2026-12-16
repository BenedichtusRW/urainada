const OFFSCREEN_PATH = "offscreen.html";
let creatingOffscreen = null;

function sleep(ms) {
  return new Promise((resolve) => setTimeout(resolve, ms));
}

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
  creatingOffscreen = (async () => {
    try {
      await chrome.offscreen.createDocument({
        url: OFFSCREEN_PATH,
        reasons: ["USER_MEDIA", "AUDIO_PLAYBACK"],
        justification:
          "Memproses efek audio real-time (EQ 3-Band, Hall Reverb, Bass Boost, Limiter) dari tab aktif secara lokal tanpa server.",
      });
    } catch (err) {
      const msg = String(err?.message || err);
      if (!msg.includes("single offscreen document")) {
        throw err;
      }
    }
  })().finally(() => {
    creatingOffscreen = null;
  });
  await creatingOffscreen;
}

/**
 * Waits cleanly until offscreen.js finishes registering its onMessage listener
 * so Brave/Chrome never throw "Could not establish connection. Receiving end does not exist."
 */
async function sendToOffscreen(msg, createIfMissing = true) {
  if (createIfMissing) {
    await ensureOffscreenDocument();
  } else if (!(await hasOffscreenDocument())) {
    return null;
  }

  let lastErr = null;
  for (let attempt = 0; attempt < 12; attempt++) {
    try {
      const resp = await chrome.runtime.sendMessage({ ...msg, target: "offscreen" });
      if (resp !== undefined) return resp;
    } catch (err) {
      lastErr = err;
      const text = String(err?.message || err);
      if (!text.includes("Receiving end does not exist") && !text.includes("message port closed")) {
        throw err;
      }
    }
    await sleep(60);
  }
  throw lastErr || new Error("Offscreen DSP tidak merespons.");
}

chrome.tabs.onRemoved.addListener((tabId) => {
  sendToOffscreen({ type: "URAINADA_OFFSCREEN_STOP", tabId }, false).catch(() => undefined);
});

chrome.runtime.onMessage.addListener((msg, _sender, sendResponse) => {
  if (!msg || typeof msg !== "object" || msg.target === "offscreen") return;

  if (msg.type === "URAINADA_BG_STATUS") {
    (async () => {
      try {
        const resp = await sendToOffscreen(
          { type: "URAINADA_OFFSCREEN_STATUS", tabId: msg.tabId },
          false
        );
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
        const resp = await sendToOffscreen(
          {
            type: "URAINADA_OFFSCREEN_START",
            tabId: msg.tabId,
            streamId: msg.streamId,
            state: msg.state,
          },
          true
        );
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
        const resp = await sendToOffscreen(
          {
            type: "URAINADA_OFFSCREEN_UPDATE",
            tabId: msg.tabId,
            state: msg.state,
          },
          false
        );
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
        const resp = await sendToOffscreen(
          { type: "URAINADA_OFFSCREEN_STOP", tabId: msg.tabId },
          false
        );
        sendResponse(resp || { ok: true, captured: false });
      } catch {
        sendResponse({ ok: true, captured: false });
      }
    })();
    return true;
  }
});
