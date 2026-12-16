(() => {
  const STORAGE_KEY = "urainada_ext_fx_v1";
  const PALETTE_KEY = "urainada_ext_palette_v1";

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

  const PRESETS = [
    {
      id: "normal",
      label: "Normal",
      fx: {
        speed: 1.0,
        pitch: 0,
        preservesPitch: true,
        bass: 0,
        mid: 0,
        treble: 0,
        reverbWet: 0,
        limiterEnabled: true,
      },
    },
    {
      id: "slowed_reverb",
      label: "Slowed Reverb",
      fx: {
        speed: 0.86,
        pitch: 0,
        preservesPitch: false,
        bass: 4,
        mid: 0,
        treble: -1,
        reverbWet: 0.52,
        limiterEnabled: true,
      },
    },
    {
      id: "nightcore",
      label: "Nightcore",
      fx: {
        speed: 1.2,
        pitch: 0,
        preservesPitch: false,
        bass: 1,
        mid: 1,
        treble: 3,
        reverbWet: 0.1,
        limiterEnabled: true,
      },
    },
    {
      id: "bass_boost",
      label: "Bass Boost",
      fx: {
        speed: 1.0,
        pitch: 0,
        preservesPitch: true,
        bass: 11,
        mid: -1,
        treble: 2,
        reverbWet: 0.08,
        limiterEnabled: true,
      },
    },
    {
      id: "lofi",
      label: "Lo-Fi",
      fx: {
        speed: 0.93,
        pitch: 0,
        preservesPitch: false,
        bass: 5,
        mid: 2,
        treble: -8,
        reverbWet: 0.36,
        limiterEnabled: true,
      },
    },
    {
      id: "concert",
      label: "Konser",
      fx: {
        speed: 1.0,
        pitch: 0,
        preservesPitch: true,
        bass: 5,
        mid: 1,
        treble: 2,
        reverbWet: 0.68,
        limiterEnabled: true,
      },
    },
  ];

  // Exact 1:1 EQ presets from UraiNada Web (playlistEngine.ts)
  const EQ_PRESETS = [
    { name: "Netral", bass: 0, mid: 0, treble: 0 },
    { name: "Bass Kuat", bass: 7, mid: -1, treble: 2 },
    { name: "Vokal Jernih", bass: -2, mid: 5, treble: 4 },
    { name: "Hangat", bass: 5, mid: 1, treble: 4 },
    { name: "Radio", bass: -6, mid: 4, treble: -7 },
  ];

  const el = {
    statusDot: document.getElementById("statusDot"),
    statusText: document.getElementById("statusText"),
    noticeBanner: document.getElementById("noticeBanner"),
    powerBtn: document.getElementById("powerBtn"),
    resetBtn: document.getElementById("resetBtn"),
    rateBadge: document.getElementById("rateBadge"),
    presetGrid: document.getElementById("presetGrid"),
    eqPresetRow: document.getElementById("eqPresetRow"),
    eqCurveArea: document.getElementById("eqCurveArea"),
    eqCurveLine: document.getElementById("eqCurveLine"),
    eqDotBass: document.getElementById("eqDotBass"),
    eqDotMid: document.getElementById("eqDotMid"),
    eqDotTreble: document.getElementById("eqDotTreble"),
    pitchLockBtn: document.getElementById("pitchLockBtn"),
    pitchLockTitle: document.getElementById("pitchLockTitle"),
    pitchLockDesc: document.getElementById("pitchLockDesc"),
    pitchLockBadge: document.getElementById("pitchLockBadge"),
    speedSlider: document.getElementById("speedSlider"),
    speedVal: document.getElementById("speedVal"),
    pitchSlider: document.getElementById("pitchSlider"),
    pitchVal: document.getElementById("pitchVal"),
    reverbSlider: document.getElementById("reverbSlider"),
    reverbVal: document.getElementById("reverbVal"),
    limiterBtn: document.getElementById("limiterBtn"),
    bassSlider: document.getElementById("bassSlider"),
    bassVal: document.getElementById("bassVal"),
    midSlider: document.getElementById("midSlider"),
    midVal: document.getElementById("midVal"),
    trebleSlider: document.getElementById("trebleSlider"),
    trebleVal: document.getElementById("trebleVal"),
    volumeSlider: document.getElementById("volumeSlider"),
    volumeVal: document.getElementById("volumeVal"),
    paletteBtns: Array.from(document.querySelectorAll("[data-palette-btn]")),
  };

  let state = { ...DEFAULT_STATE };
  let activeTabId = null;
  let activeTabHost = "";
  let isRestrictedPage = false;
  let contentReady = false;
  let tabCaptured = false;
  let mediaInfo = { mediaCount: 0, playingCount: 0 };
  let captureInFlight = null;

  function sleep(ms) {
    return new Promise((resolve) => setTimeout(resolve, ms));
  }

  async function sendRuntimeWithRetry(msg, retries = 4) {
    let lastErr = null;
    for (let i = 0; i < retries; i++) {
      try {
        return await chrome.runtime.sendMessage(msg);
      } catch (err) {
        lastErr = err;
        await sleep(70);
      }
    }
    throw lastErr || new Error("Service worker tidak merespons.");
  }

  function computeEffectiveRate(fx) {
    const raw = fx.preservesPitch
      ? fx.speed
      : fx.speed * Math.pow(2, fx.pitch / 12);
    return Math.max(0.45, Math.min(1.9, raw));
  }

  function computeEffectivePitchSt(fx) {
    if (fx.preservesPitch) return 0;
    const rate = computeEffectiveRate(fx);
    return Math.round(12 * Math.log2(rate) * 10) / 10;
  }

  function needsOffscreenDsp(fx) {
    if (!fx.enabled) return false;
    return (
      Math.abs(fx.bass) > 0.01 ||
      Math.abs(fx.mid) > 0.01 ||
      Math.abs(fx.treble) > 0.01 ||
      fx.reverbWet > 0.005 ||
      Math.abs(fx.volume - 1.0) > 0.01
    );
  }

  function matchesPreset(fx, target) {
    return (
      Math.abs(fx.speed - target.speed) < 0.005 &&
      Math.abs(fx.pitch - target.pitch) < 0.05 &&
      fx.preservesPitch === target.preservesPitch &&
      fx.bass === target.bass &&
      fx.mid === target.mid &&
      fx.treble === target.treble &&
      Math.abs(fx.reverbWet - target.reverbWet) < 0.01
    );
  }

  function formatHostLabel(host) {
    if (!host) return "Tab aktif";
    if (host.includes("music.youtube.com")) return "YouTube Music";
    if (host.includes("youtube.com")) return "YouTube";
    if (host.includes("soundcloud.com")) return "SoundCloud";
    if (host.includes("spotify.com")) return "Spotify Web";
    return host.replace(/^www\./, "");
  }

  function formatDb(v) {
    return v > 0 ? `+${v} dB` : `${v} dB`;
  }

  function setStatus(kind, text) {
    el.statusDot.className = "dot" + (kind ? ` ${kind}` : "");
    el.statusText.textContent = text;
  }

  function showNotice(text) {
    if (!text) {
      el.noticeBanner.classList.add("hidden");
      el.noticeBanner.textContent = "";
      return;
    }
    el.noticeBanner.textContent = text;
    el.noticeBanner.classList.remove("hidden");
  }

  function refreshStatusLine() {
    if (isRestrictedPage || activeTabId == null) return;
    const site = formatHostLabel(activeTabHost);
    if (tabCaptured && state.enabled) {
      setStatus("live", `${site} · DSP Aktif`);
    } else if (state.enabled) {
      setStatus("live", `${site} · Tempo Aktif`);
    } else if (mediaInfo.playingCount > 0) {
      setStatus("live", `${site} · Audio Terdeteksi`);
    } else if (mediaInfo.mediaCount > 0) {
      setStatus("live", `${site} · Siap (tekan Play)`);
    } else {
      setStatus("warn", `${site} · Siap`);
    }
  }

  function renderEqCurve() {
    const dbToY = (db) => 27 - (Math.max(-12, Math.min(12, db)) / 12) * 19;
    const yB = dbToY(state.bass);
    const yM = dbToY(state.mid);
    const yT = dbToY(state.treble);

    const linePath = `M 0 ${yB.toFixed(1)} L 42 ${yB.toFixed(1)} C 84 ${yB.toFixed(1)}, 108 ${yM.toFixed(1)}, 150 ${yM.toFixed(1)} C 192 ${yM.toFixed(1)}, 216 ${yT.toFixed(1)}, 258 ${yT.toFixed(1)} L 300 ${yT.toFixed(1)}`;
    const areaPath = `${linePath} L 300 54 L 0 54 Z`;

    el.eqCurveLine.setAttribute("d", linePath);
    el.eqCurveArea.setAttribute("d", areaPath);
    el.eqDotBass.setAttribute("cy", yB.toFixed(1));
    el.eqDotMid.setAttribute("cy", yM.toFixed(1));
    el.eqDotTreble.setAttribute("cy", yT.toFixed(1));
  }

  function renderPresets() {
    el.presetGrid.innerHTML = "";
    for (const preset of PRESETS) {
      const btn = document.createElement("button");
      btn.type = "button";
      btn.className = "preset-btn";
      if (state.enabled && matchesPreset(state, preset.fx)) {
        btn.classList.add("active");
      }
      if (!state.enabled && preset.id === "normal") {
        btn.classList.add("active");
      }
      btn.textContent = preset.label;
      btn.addEventListener("click", () => {
        if (preset.id === "normal") {
          updateState({ ...preset.fx, enabled: false, volume: 1.0 });
        } else {
          updateState({ ...preset.fx, enabled: true });
        }
      });
      el.presetGrid.appendChild(btn);
    }

    el.eqPresetRow.innerHTML = "";
    for (const eqp of EQ_PRESETS) {
      const chip = document.createElement("button");
      chip.type = "button";
      chip.className = "eq-chip";
      if (state.bass === eqp.bass && state.mid === eqp.mid && state.treble === eqp.treble) {
        chip.classList.add("active");
      }
      chip.textContent = eqp.name;
      chip.addEventListener("click", () => {
        const isNeutral = eqp.bass === 0 && eqp.mid === 0 && eqp.treble === 0;
        const nextEnabled = isNeutral ? state.enabled : true;
        updateState({
          enabled: nextEnabled,
          bass: eqp.bass,
          mid: eqp.mid,
          treble: eqp.treble,
        });
      });
      el.eqPresetRow.appendChild(chip);
    }
  }

  function renderUI() {
    el.powerBtn.classList.toggle("on", state.enabled);
    el.powerBtn.setAttribute("aria-pressed", String(state.enabled));
    el.powerBtn.textContent = state.enabled ? "Aktif" : "Mati";

    const effRate = computeEffectiveRate(state);
    const effSt = computeEffectivePitchSt(state);
    const stText = effSt > 0 ? `+${effSt}` : `${effSt}`;
    el.rateBadge.textContent = `${effRate.toFixed(2)}x · ${stText} st`;

    const unlocked = !state.preservesPitch;
    el.pitchLockBtn.classList.toggle("unlocked", unlocked);
    el.pitchLockTitle.textContent = unlocked
      ? "Nada Ikut Tempo (Slowed / Vinyl)"
      : "Nada Terkunci";
    el.pitchLockDesc.textContent = unlocked
      ? "Pelan jadi berat & cepat jadi cempreng (Nightcore)"
      : "Tempo berubah tanpa mengubah tinggi nada";
    el.pitchLockBadge.textContent = unlocked ? "BEBAS" : "KUNCI";

    el.speedSlider.value = String(state.speed);
    el.speedVal.textContent = `${state.speed.toFixed(2)}x`;

    el.pitchSlider.value = String(state.pitch);
    el.pitchVal.textContent = state.pitch > 0 ? `+${state.pitch} st` : `${state.pitch} st`;

    el.reverbSlider.value = String(state.reverbWet);
    el.reverbVal.textContent = `${Math.round(state.reverbWet * 100)}%`;

    el.limiterBtn.classList.toggle("active", state.limiterEnabled);
    el.limiterBtn.textContent = state.limiterEnabled ? "Limiter Aktif" : "Limiter Mati";

    el.bassSlider.value = String(state.bass);
    el.bassVal.textContent = formatDb(state.bass);

    el.midSlider.value = String(state.mid);
    el.midVal.textContent = formatDb(state.mid);

    el.trebleSlider.value = String(state.treble);
    el.trebleVal.textContent = formatDb(state.treble);

    el.volumeSlider.value = String(state.volume);
    el.volumeVal.textContent = `${Math.round(state.volume * 100)}%`;

    renderEqCurve();
    renderPresets();
    refreshStatusLine();
  }

  function applyPalette(palette) {
    const clean = palette === "indigo" || palette === "teal" ? palette : "gold";
    document.documentElement.setAttribute("data-palette", clean);
    for (const btn of el.paletteBtns) {
      btn.classList.toggle("active", btn.dataset.paletteBtn === clean);
    }
    chrome.storage.local.set({ [PALETTE_KEY]: clean });
  }

  async function ensureOffscreenCaptured() {
    if (tabCaptured) return true;
    if (captureInFlight) return await captureInFlight;

    captureInFlight = (async () => {
      try {
        const st = await sendRuntimeWithRetry({
          type: "URAINADA_BG_STATUS",
          tabId: activeTabId,
        });
        if (st?.captured) {
          tabCaptured = true;
          return true;
        }

        const streamId = await new Promise((resolve, reject) => {
          chrome.tabCapture.getMediaStreamId({ targetTabId: activeTabId }, (id) => {
            const err = chrome.runtime.lastError;
            if (err || !id) {
              reject(new Error(err?.message || "Gagal mengambil stream audio tab."));
              return;
            }
            resolve(id);
          });
        });

        const started = await sendRuntimeWithRetry({
          type: "URAINADA_BG_START",
          tabId: activeTabId,
          streamId,
          state,
        });

        if (started?.ok) {
          tabCaptured = true;
          showNotice("");
          return true;
        }
        showNotice(`DSP audio gagal aktif: ${started?.error || "coba klik Reload di halaman Ekstensi."}`);
        return false;
      } catch (err) {
        const msg = String(err?.message || err);
        if (msg.includes("active stream")) {
          tabCaptured = true;
          return true;
        }
        showNotice(`Gagal menangkap audio tab: ${msg}`);
        return false;
      } finally {
        captureInFlight = null;
      }
    })();

    return await captureInFlight;
  }

  async function syncOffscreenDsp() {
    if (isRestrictedPage || activeTabId == null) return;

    if (!state.enabled || !needsOffscreenDsp(state)) {
      if (tabCaptured) {
        await sendRuntimeWithRetry({ type: "URAINADA_BG_STOP", tabId: activeTabId }).catch(() => undefined);
        tabCaptured = false;
      }
      refreshStatusLine();
      return;
    }

    if (tabCaptured) {
      const upd = await sendRuntimeWithRetry({
        type: "URAINADA_BG_UPDATE",
        tabId: activeTabId,
        state,
      }).catch(() => null);
      if (upd?.ok) {
        showNotice("");
        refreshStatusLine();
        return;
      }
      tabCaptured = false;
    }

    const ok = await ensureOffscreenCaptured();
    if (ok) {
      await sendRuntimeWithRetry({
        type: "URAINADA_BG_UPDATE",
        tabId: activeTabId,
        state,
      }).catch(() => undefined);
    }
    refreshStatusLine();
  }

  async function syncContentTempo() {
    if (isRestrictedPage || activeTabId == null || !contentReady) return;
    try {
      const resp = await chrome.tabs.sendMessage(activeTabId, {
        type: "URAINADA_SET_STATE",
        state,
      });
      if (resp?.ok) {
        mediaInfo = {
          mediaCount: resp.mediaCount || 0,
          playingCount: resp.playingCount || 0,
        };
      }
    } catch {
      // Ignore if tab cannot run content script (offscreen EQ/Reverb still works)
    }
    refreshStatusLine();
  }

  function updateState(patch) {
    state = { ...state, ...patch };
    chrome.storage.local.set({ [STORAGE_KEY]: state });
    renderUI();
    void syncContentTempo();
    void syncOffscreenDsp();
  }

  async function connectActiveTab() {
    try {
      const [tab] = await chrome.tabs.query({ active: true, currentWindow: true });
      if (!tab || typeof tab.id !== "number") {
        setStatus("", "Tidak ada tab aktif");
        return;
      }
      activeTabId = tab.id;
      const url = tab.url || "";

      if (
        !url ||
        url.startsWith("chrome://") ||
        url.startsWith("brave://") ||
        url.startsWith("edge://") ||
        url.startsWith("about:") ||
        url.startsWith("chrome-extension://")
      ) {
        isRestrictedPage = true;
        setStatus("", "Buka tab YouTube / audio");
        showNotice("Buka tab YouTube, YouTube Music, SoundCloud, Spotify Web, atau situs audio lain lalu klik ikon UraiNada FX.");
        return;
      }

      try {
        activeTabHost = new URL(url).hostname;
      } catch {
        activeTabHost = "";
      }

      // 1) Check true live Offscreen DSP status for this tab
      const bgStatus = await sendRuntimeWithRetry({
        type: "URAINADA_BG_STATUS",
        tabId: activeTabId,
      }).catch(() => null);
      tabCaptured = Boolean(bgStatus?.captured);
      if (tabCaptured && bgStatus?.state) {
        state = { ...DEFAULT_STATE, ...bgStatus.state };
      }

      // 2) Connect (or inject on-demand) lightweight Tempo/Pitch content script
      let contentPayload = null;
      let freshlyInjected = false;
      try {
        contentPayload = await chrome.tabs.sendMessage(activeTabId, { type: "URAINADA_PING" });
        contentReady = true;
      } catch {
        try {
          await chrome.scripting.executeScript({
            target: { tabId: activeTabId },
            files: ["content.js"],
          });
          freshlyInjected = true;
          contentPayload = await chrome.tabs.sendMessage(activeTabId, { type: "URAINADA_PING" });
          contentReady = true;
        } catch {
          contentReady = false;
        }
      }

      if (contentPayload?.ok) {
        mediaInfo = {
          mediaCount: contentPayload.mediaCount || 0,
          playingCount: contentPayload.playingCount || 0,
        };
        if (!tabCaptured && !freshlyInjected && contentPayload.state) {
          state = { ...DEFAULT_STATE, ...contentPayload.state };
        }
      }

      showNotice("");
      renderUI();

      if (state.enabled) {
        if (freshlyInjected) void syncContentTempo();
        if (!tabCaptured && needsOffscreenDsp(state)) {
          void syncOffscreenDsp();
        }
      }
    } catch {
      setStatus("", "Gagal terhubung ke tab");
    }
  }

  // Event bindings
  el.powerBtn.addEventListener("click", () => {
    updateState({ enabled: !state.enabled });
  });

  el.resetBtn.addEventListener("click", () => {
    updateState({ ...DEFAULT_STATE, enabled: false });
  });

  el.pitchLockBtn.addEventListener("click", () => {
    updateState({ enabled: true, preservesPitch: !state.preservesPitch });
  });

  el.speedSlider.addEventListener("input", () => {
    updateState({ enabled: true, speed: Number.parseFloat(el.speedSlider.value) });
  });

  el.pitchSlider.addEventListener("input", () => {
    const pitch = Number.parseFloat(el.pitchSlider.value);
    updateState({
      enabled: true,
      pitch,
      preservesPitch: Math.abs(pitch) > 0.01 ? false : state.preservesPitch,
    });
  });

  el.reverbSlider.addEventListener("input", () => {
    updateState({ enabled: true, reverbWet: Number.parseFloat(el.reverbSlider.value) });
  });

  el.limiterBtn.addEventListener("click", () => {
    updateState({ enabled: true, limiterEnabled: !state.limiterEnabled });
  });

  el.bassSlider.addEventListener("input", () => {
    updateState({ enabled: true, bass: Number.parseInt(el.bassSlider.value, 10) });
  });

  el.midSlider.addEventListener("input", () => {
    updateState({ enabled: true, mid: Number.parseInt(el.midSlider.value, 10) });
  });

  el.trebleSlider.addEventListener("input", () => {
    updateState({ enabled: true, treble: Number.parseInt(el.trebleSlider.value, 10) });
  });

  el.volumeSlider.addEventListener("input", () => {
    updateState({ enabled: true, volume: Number.parseFloat(el.volumeSlider.value) });
  });

  for (const btn of el.paletteBtns) {
    btn.addEventListener("click", () => {
      applyPalette(btn.dataset.paletteBtn);
    });
  }

  chrome.storage.local.get([STORAGE_KEY, PALETTE_KEY], (res) => {
    if (res?.[PALETTE_KEY]) applyPalette(res[PALETTE_KEY]);
    if (res?.[STORAGE_KEY] && typeof res[STORAGE_KEY] === "object") {
      state = { ...DEFAULT_STATE, ...res[STORAGE_KEY] };
    }
    renderUI();
    void connectActiveTab();
  });
})();
