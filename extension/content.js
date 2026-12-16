(() => {
  // Idempotent guard so on-demand activeTab injection never duplicates listeners
  if (window.__URAINADA_FX_TEMPO_INSTALLED__) return;
  window.__URAINADA_FX_TEMPO_INSTALLED__ = true;

  const STORAGE_KEY = "urainada_ext_fx_v1";

  const DEFAULT_STATE = {
    enabled: false,
    speed: 1.0,
    pitch: 0,
    preservesPitch: true,
    bass: 0,
    mid: 0,
    treble: 0,
    reverbWet: 0,
    limiterEnabled: true,
    volume: 1.0,
  };

  let state = { ...DEFAULT_STATE };
  const hookedElements = new WeakSet();
  const mediaElements = new Set();
  let applyingRate = false;

  function computeEffectiveRate(fx) {
    const raw = fx.preservesPitch
      ? fx.speed
      : fx.speed * Math.pow(2, fx.pitch / 12);
    return Math.max(0.45, Math.min(1.9, raw));
  }

  function applyPlaybackRateToElement(el) {
    if (!el) return;
    applyingRate = true;
    try {
      if (!state.enabled) {
        el.preservesPitch = true;
        if ("mozPreservesPitch" in el) el.mozPreservesPitch = true;
        if ("webkitPreservesPitch" in el) el.webkitPreservesPitch = true;
        if (Math.abs(el.playbackRate - 1.0) > 0.002) {
          el.playbackRate = 1.0;
        }
        return;
      }

      const preserve = Boolean(state.preservesPitch);
      el.preservesPitch = preserve;
      if ("mozPreservesPitch" in el) el.mozPreservesPitch = preserve;
      if ("webkitPreservesPitch" in el) el.webkitPreservesPitch = preserve;

      const targetRate = computeEffectiveRate(state);
      if (Math.abs(el.playbackRate - targetRate) > 0.002) {
        el.playbackRate = targetRate;
      }
    } finally {
      window.setTimeout(() => {
        applyingRate = false;
      }, 0);
    }
  }

  function hookMediaElement(el) {
    if (!el || hookedElements.has(el)) return;
    hookedElements.add(el);
    mediaElements.add(el);

    const onTrackEvent = () => {
      if (!state.enabled) return;
      applyPlaybackRateToElement(el);
    };

    el.addEventListener("play", onTrackEvent);
    el.addEventListener("loadedmetadata", onTrackEvent);
    el.addEventListener("durationchange", onTrackEvent);
    el.addEventListener("ratechange", () => {
      if (applyingRate || !state.enabled) return;
      const desired = computeEffectiveRate(state);
      if (Math.abs(el.playbackRate - desired) > 0.01) {
        applyPlaybackRateToElement(el);
      }
    });
  }

  function scanMediaElements() {
    for (const el of Array.from(mediaElements)) {
      if (!el.isConnected) mediaElements.delete(el);
    }
    const found = document.querySelectorAll("video, audio");
    for (const el of found) {
      hookMediaElement(el);
    }
  }

  function applyTempoEverywhere() {
    scanMediaElements();
    for (const el of mediaElements) {
      applyPlaybackRateToElement(el);
    }
  }

  function getStatusPayload() {
    scanMediaElements();
    let playingCount = 0;
    for (const el of mediaElements) {
      if (!el.paused && !el.ended && el.readyState >= 2) playingCount++;
    }
    return {
      ok: true,
      host: window.location.hostname,
      mediaCount: mediaElements.size,
      playingCount,
      state,
    };
  }

  const observer = new MutationObserver(() => {
    const prevSize = mediaElements.size;
    scanMediaElements();
    if (mediaElements.size !== prevSize && state.enabled) {
      applyTempoEverywhere();
    }
  });
  observer.observe(document.documentElement, { childList: true, subtree: true });

  window.addEventListener("yt-navigate-finish", () => {
    window.setTimeout(() => {
      scanMediaElements();
      if (state.enabled) applyTempoEverywhere();
    }, 250);
  });

  if (typeof chrome !== "undefined" && chrome.storage?.local) {
    chrome.storage.local.get([STORAGE_KEY], (res) => {
      const saved = res?.[STORAGE_KEY];
      if (saved && typeof saved === "object") {
        state = { ...DEFAULT_STATE, ...saved };
        if (state.enabled) applyTempoEverywhere();
      }
    });
  }

  chrome.runtime.onMessage.addListener((msg, _sender, sendResponse) => {
    if (!msg || typeof msg !== "object") return;

    if (msg.type === "URAINADA_PING") {
      sendResponse(getStatusPayload());
      return;
    }

    if (msg.type === "URAINADA_SET_STATE" && msg.state) {
      state = { ...DEFAULT_STATE, ...msg.state };
      applyTempoEverywhere();
      sendResponse(getStatusPayload());
    }
  });
})();
