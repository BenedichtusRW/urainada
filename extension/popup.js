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
        bass: 3,
        mid: 0,
        treble: -1,
        reverbWet: 0.48,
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
        bass: 9,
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
        bass: 4,
        mid: 2,
        treble: -8,
        reverbWet: 0.34,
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
        bass: 4,
        mid: 1,
        treble: 2,
        reverbWet: 0.62,
        limiterEnabled: true,
      },
    },
  ];

  const el = {
    statusDot: document.getElementById("statusDot"),
    statusText: document.getElementById("statusText"),
    noticeBanner: document.getElementById("noticeBanner"),
    powerBtn: document.getElementById("powerBtn"),
    resetBtn: document.getElementById("resetBtn"),
    rateBadge: document.getElementById("rateBadge"),
    presetGrid: document.getElementById("presetGrid"),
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
  let tabReady = false;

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

    renderPresets();
  }

  function applyPalette(palette) {
    const clean = palette === "indigo" || palette === "teal" ? palette : "gold";
    document.documentElement.setAttribute("data-palette", clean);
    for (const btn of el.paletteBtns) {
      btn.classList.toggle("active", btn.dataset.paletteBtn === clean);
    }
    chrome.storage.local.set({ [PALETTE_KEY]: clean });
  }

  function updateStatusFromTabPayload(payload) {
    if (!payload || !payload.ok) return;
    const site = formatHostLabel(payload.host);
    if (payload.corsLimited) {
      setStatus("warn", `${site} · Tempo saja`);
      showNotice(
        "Audio di situs ini dibatasi CORS oleh penyedianya. Kontrol Tempo & Pitch tetap jalan; EQ/Reverb penuh jalan optimal di YouTube, YouTube Music, & SoundCloud."
      );
      return;
    }
    showNotice("");
    if (payload.playingCount > 0) {
      setStatus("live", `${site} · ${payload.playingCount} audio aktif`);
    } else if (payload.mediaCount > 0) {
      setStatus("live", `${site} · Siap (tekan Play)`);
    } else {
      setStatus("warn", `${site} · Belum ada pemutar`);
    }
  }

  async function sendStateToActiveTab() {
    if (!tabReady || activeTabId == null) return;
    try {
      const resp = await chrome.tabs.sendMessage(activeTabId, {
        type: "URAINADA_SET_STATE",
        state,
      });
      updateStatusFromTabPayload(resp);
    } catch {
      // Tab may have navigated; try injecting on-demand cleanly
      await connectActiveTab(true);
    }
  }

  function updateState(patch) {
    state = { ...state, ...patch };
    chrome.storage.local.set({ [STORAGE_KEY]: state });
    renderUI();
    void sendStateToActiveTab();
  }

  async function connectActiveTab(pushStateAfter = false) {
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
        tabReady = false;
        setStatus("", "Buka tab YouTube / audio");
        showNotice("Buka tab YouTube, YouTube Music, SoundCloud, atau situs audio lain lalu klik ikon UraiNada FX.");
        return;
      }

      let payload = null;
      let freshlyInjected = false;
      try {
        payload = await chrome.tabs.sendMessage(activeTabId, { type: "URAINADA_PING" });
      } catch {
        // Not yet injected (e.g. non-YouTube site using activeTab): inject on demand
        try {
          await chrome.scripting.executeScript({
            target: { tabId: activeTabId },
            files: ["content.js"],
          });
          freshlyInjected = true;
          payload = await chrome.tabs.sendMessage(activeTabId, { type: "URAINADA_PING" });
        } catch {
          tabReady = false;
          setStatus("warn", "Halaman tidak mendukung");
          showNotice("Browser membatasi skrip pada halaman ini. Coba buka YouTube, YouTube Music, atau SoundCloud.");
          return;
        }
      }

      tabReady = true;
      if (pushStateAfter || (freshlyInjected && state.enabled)) {
        const resp = await chrome.tabs.sendMessage(activeTabId, {
          type: "URAINADA_SET_STATE",
          state,
        });
        updateStatusFromTabPayload(resp);
      } else {
        if (!freshlyInjected && payload?.state && typeof payload.state === "object") {
          state = { ...DEFAULT_STATE, ...payload.state };
          renderUI();
        }
        updateStatusFromTabPayload(payload);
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

  // Boot: restore saved preferences & connect to active tab
  chrome.storage.local.get([STORAGE_KEY, PALETTE_KEY], (res) => {
    if (res?.[PALETTE_KEY]) applyPalette(res[PALETTE_KEY]);
    if (res?.[STORAGE_KEY] && typeof res[STORAGE_KEY] === "object") {
      state = { ...DEFAULT_STATE, ...res[STORAGE_KEY] };
    }
    renderUI();
    void connectActiveTab(false);
  });
})();
