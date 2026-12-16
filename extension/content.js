(() => {
  // Idempotent guard so on-demand activeTab injection never duplicates listeners
  if (window.__URAINADA_FX_INSTALLED__) return;
  window.__URAINADA_FX_INSTALLED__ = true;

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
  let ctx = null;
  let eqBass = null;
  let eqMid = null;
  let eqTreble = null;
  let dryGain = null;
  let wetGain = null;
  let convolver = null;
  let limiter = null;
  let masterGain = null;

  const attachedSources = new WeakMap();
  const hookedElements = new WeakSet();
  const mediaElements = new Set();
  let applyingRate = false;
  let corsLimited = false;

  function computeEffectiveRate(fx) {
    const raw = fx.preservesPitch
      ? fx.speed
      : fx.speed * Math.pow(2, fx.pitch / 12);
    return Math.max(0.45, Math.min(1.9, raw));
  }

  function needsAudioGraph(fx) {
    if (!fx.enabled) return false;
    return (
      Math.abs(fx.bass) > 0.01 ||
      Math.abs(fx.mid) > 0.01 ||
      Math.abs(fx.treble) > 0.01 ||
      fx.reverbWet > 0.005 ||
      Math.abs(fx.volume - 1.0) > 0.01 ||
      fx.limiterEnabled
    );
  }

  function hasAnyActiveEffect(fx) {
    if (!fx.enabled) return false;
    return (
      Math.abs(fx.speed - 1.0) > 0.005 ||
      Math.abs(fx.pitch) > 0.05 ||
      !fx.preservesPitch ||
      Math.abs(fx.bass) > 0.01 ||
      Math.abs(fx.mid) > 0.01 ||
      Math.abs(fx.treble) > 0.01 ||
      fx.reverbWet > 0.005 ||
      Math.abs(fx.volume - 1.0) > 0.01
    );
  }

  function createHallImpulse(audioCtx, seconds = 2.25, decay = 2.5) {
    const length = Math.floor(audioCtx.sampleRate * seconds);
    const impulse = audioCtx.createBuffer(2, length, audioCtx.sampleRate);
    for (let ch = 0; ch < 2; ch++) {
      const data = impulse.getChannelData(ch);
      let lp = 0;
      for (let i = 0; i < length; i++) {
        const env = Math.pow(1 - i / length, decay);
        const white = Math.random() * 2 - 1;
        lp = lp * 0.38 + white * 0.62;
        data[i] = lp * env;
      }
    }
    return impulse;
  }

  function ensureAudioGraph() {
    if (ctx) return ctx;
    const AudioCtx = window.AudioContext || window.webkitAudioContext;
    if (!AudioCtx) return null;

    ctx = new AudioCtx();

    eqBass = ctx.createBiquadFilter();
    eqBass.type = "lowshelf";
    eqBass.frequency.value = 120;

    eqMid = ctx.createBiquadFilter();
    eqMid.type = "peaking";
    eqMid.frequency.value = 1000;
    eqMid.Q.value = 1.0;

    eqTreble = ctx.createBiquadFilter();
    eqTreble.type = "highshelf";
    eqTreble.frequency.value = 8000;

    eqBass.connect(eqMid);
    eqMid.connect(eqTreble);

    dryGain = ctx.createGain();
    wetGain = ctx.createGain();

    const reverbHighpass = ctx.createBiquadFilter();
    reverbHighpass.type = "highpass";
    reverbHighpass.frequency.value = 190;

    convolver = ctx.createConvolver();
    convolver.buffer = createHallImpulse(ctx);

    limiter = ctx.createDynamicsCompressor();
    limiter.threshold.value = -5.5;
    limiter.knee.value = 10;
    limiter.ratio.value = 6;
    limiter.attack.value = 0.004;
    limiter.release.value = 0.14;

    masterGain = ctx.createGain();
    masterGain.gain.value = 1.0;

    eqTreble.connect(dryGain);
    dryGain.connect(limiter);

    eqTreble.connect(reverbHighpass);
    reverbHighpass.connect(convolver);
    convolver.connect(wetGain);
    wetGain.connect(limiter);

    limiter.connect(masterGain);
    masterGain.connect(ctx.destination);

    return ctx;
  }

  function canAttachWebAudio(el) {
    const src = el.currentSrc || el.src || "";
    if (!src) return true;
    if (src.startsWith("blob:") || src.startsWith("data:")) return true;
    try {
      const parsed = new URL(src, window.location.href);
      if (parsed.origin === window.location.origin) return true;
      return Boolean(el.crossOrigin);
    } catch {
      return false;
    }
  }

  function attachElementToGraph(el) {
    if (!el || attachedSources.has(el)) return true;
    if (!canAttachWebAudio(el)) {
      corsLimited = true;
      return false;
    }
    const audioCtx = ensureAudioGraph();
    if (!audioCtx || !eqBass) return false;
    try {
      const source = audioCtx.createMediaElementSource(el);
      source.connect(eqBass);
      attachedSources.set(el, source);
      return true;
    } catch {
      return false;
    }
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

  function applyAudioNodes() {
    if (!ctx) return;
    const now = ctx.currentTime;

    if (!state.enabled) {
      eqBass?.gain.setTargetAtTime(0, now, 0.02);
      eqMid?.gain.setTargetAtTime(0, now, 0.02);
      eqTreble?.gain.setTargetAtTime(0, now, 0.02);
      dryGain?.gain.setTargetAtTime(1.0, now, 0.02);
      wetGain?.gain.setTargetAtTime(0, now, 0.02);
      limiter?.threshold.setTargetAtTime(0, now, 0.02);
      limiter?.knee.setTargetAtTime(0, now, 0.02);
      limiter?.ratio.setTargetAtTime(1, now, 0.02);
      masterGain?.gain.setTargetAtTime(1.0, now, 0.02);
      return;
    }

    eqBass?.gain.setTargetAtTime(state.bass, now, 0.02);
    eqMid?.gain.setTargetAtTime(state.mid, now, 0.02);
    eqTreble?.gain.setTargetAtTime(state.treble, now, 0.02);

    const wet = Math.max(0, Math.min(0.85, state.reverbWet));
    dryGain?.gain.setTargetAtTime(1 - wet * 0.3, now, 0.025);
    wetGain?.gain.setTargetAtTime(wet * 0.95, now, 0.025);

    if (limiter) {
      if (state.limiterEnabled) {
        limiter.threshold.setTargetAtTime(-5.5, now, 0.02);
        limiter.knee.setTargetAtTime(10, now, 0.02);
        limiter.ratio.setTargetAtTime(6, now, 0.02);
      } else {
        limiter.threshold.setTargetAtTime(0, now, 0.02);
        limiter.knee.setTargetAtTime(0, now, 0.02);
        limiter.ratio.setTargetAtTime(1, now, 0.02);
      }
    }

    const vol = Math.max(0, Math.min(1.5, state.volume));
    masterGain?.gain.setTargetAtTime(vol, now, 0.02);
  }

  function hookMediaElement(el) {
    if (!el || hookedElements.has(el)) return;
    hookedElements.add(el);
    mediaElements.add(el);

    const onActivate = () => {
      if (!state.enabled) return;
      if (hasAnyActiveEffect(state) && needsAudioGraph(state)) {
        attachElementToGraph(el);
        if (ctx && ctx.state === "suspended") {
          ctx.resume().catch(() => undefined);
        }
        applyAudioNodes();
      }
      applyPlaybackRateToElement(el);
    };

    el.addEventListener("play", onActivate);
    el.addEventListener("loadedmetadata", onActivate);
    el.addEventListener("durationchange", onActivate);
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

  function applyStateEverywhere(allowAttach) {
    scanMediaElements();
    corsLimited = false;

    const shouldGraph = allowAttach && hasAnyActiveEffect(state) && needsAudioGraph(state);

    for (const el of mediaElements) {
      if (shouldGraph) {
        attachElementToGraph(el);
      }
      applyPlaybackRateToElement(el);
    }

    if (ctx) {
      if (ctx.state === "suspended" && state.enabled) {
        ctx.resume().catch(() => undefined);
      }
      applyAudioNodes();
    }
  }

  function getStatusPayload() {
    scanMediaElements();
    let playingCount = 0;
    let attachedCount = 0;
    for (const el of mediaElements) {
      if (!el.paused && !el.ended && el.readyState >= 2) playingCount++;
      if (attachedSources.has(el)) attachedCount++;
    }
    return {
      ok: true,
      host: window.location.hostname,
      mediaCount: mediaElements.size,
      playingCount,
      dspAttached: attachedCount > 0,
      corsLimited,
      state,
    };
  }

  // Observe dynamic YouTube / YT Music / SoundCloud SPA media elements
  const observer = new MutationObserver(() => {
    const prevSize = mediaElements.size;
    scanMediaElements();
    if (mediaElements.size !== prevSize && state.enabled) {
      applyStateEverywhere(true);
    }
  });
  observer.observe(document.documentElement, { childList: true, subtree: true });

  window.addEventListener("yt-navigate-finish", () => {
    window.setTimeout(() => {
      scanMediaElements();
      if (state.enabled) applyStateEverywhere(true);
    }, 250);
  });

  // Restore saved state cleanly (attach lazily only once audio plays or popup activates)
  if (typeof chrome !== "undefined" && chrome.storage?.local) {
    chrome.storage.local.get([STORAGE_KEY], (res) => {
      const saved = res?.[STORAGE_KEY];
      if (saved && typeof saved === "object") {
        state = { ...DEFAULT_STATE, ...saved };
        scanMediaElements();
        if (state.enabled && hasAnyActiveEffect(state)) {
          let anyPlaying = false;
          for (const el of mediaElements) {
            if (!el.paused && !el.ended) anyPlaying = true;
          }
          applyStateEverywhere(anyPlaying);
        }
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
      applyStateEverywhere(true);
      sendResponse(getStatusPayload());
    }
  });
})();
