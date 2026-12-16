(() => {
  const pipelines = new Map();

  function createHallImpulse(audioCtx, seconds = 2.65, decay = 2.3) {
    const length = Math.floor(audioCtx.sampleRate * seconds);
    const impulse = audioCtx.createBuffer(2, length, audioCtx.sampleRate);
    for (let ch = 0; ch < 2; ch++) {
      const data = impulse.getChannelData(ch);
      let lp = 0;
      for (let i = 0; i < length; i++) {
        const env = Math.pow(1 - i / length, decay);
        const white = Math.random() * 2 - 1;
        // Warm studio hall damping (avoids harsh high-frequency hiss)
        lp = lp * 0.42 + white * 0.58;
        data[i] = lp * env;
      }
    }
    return impulse;
  }

  function applyNodes(pipeline, fx) {
    if (!pipeline || !pipeline.ctx) return;
    pipeline.state = { ...fx };
    const ctx = pipeline.ctx;
    const now = ctx.currentTime;

    if (ctx.state === "suspended") {
      ctx.resume().catch(() => undefined);
    }

    if (!fx.enabled) {
      pipeline.eqBass.gain.setTargetAtTime(0, now, 0.02);
      pipeline.eqMid.gain.setTargetAtTime(0, now, 0.02);
      pipeline.eqTreble.gain.setTargetAtTime(0, now, 0.02);
      pipeline.dryGain.gain.setTargetAtTime(1.0, now, 0.02);
      pipeline.wetGain.gain.setTargetAtTime(0, now, 0.02);
      pipeline.limiter.threshold.setTargetAtTime(0, now, 0.02);
      pipeline.limiter.knee.setTargetAtTime(0, now, 0.02);
      pipeline.limiter.ratio.setTargetAtTime(1, now, 0.02);
      pipeline.masterGain.gain.setTargetAtTime(1.0, now, 0.02);
      return;
    }

    pipeline.eqBass.gain.setTargetAtTime(Number(fx.bass) || 0, now, 0.02);
    pipeline.eqMid.gain.setTargetAtTime(Number(fx.mid) || 0, now, 0.02);
    pipeline.eqTreble.gain.setTargetAtTime(Number(fx.treble) || 0, now, 0.02);

    const wet = Math.max(0, Math.min(0.85, Number(fx.reverbWet) || 0));
    // Pronounced, spacious Concert / Slowed+Reverb wet/dry balance
    pipeline.dryGain.gain.setTargetAtTime(1 - wet * 0.42, now, 0.025);
    pipeline.wetGain.gain.setTargetAtTime(wet * 1.18, now, 0.025);

    if (fx.limiterEnabled) {
      pipeline.limiter.threshold.setTargetAtTime(-5.0, now, 0.02);
      pipeline.limiter.knee.setTargetAtTime(10, now, 0.02);
      pipeline.limiter.ratio.setTargetAtTime(6, now, 0.02);
    } else {
      pipeline.limiter.threshold.setTargetAtTime(0, now, 0.02);
      pipeline.limiter.knee.setTargetAtTime(0, now, 0.02);
      pipeline.limiter.ratio.setTargetAtTime(1, now, 0.02);
    }

    const vol = Math.max(0, Math.min(1.5, Number(fx.volume ?? 1.0)));
    pipeline.masterGain.gain.setTargetAtTime(vol, now, 0.02);
  }

  function stopPipeline(tabId) {
    const p = pipelines.get(tabId);
    if (!p) return;
    pipelines.delete(tabId);
    try {
      for (const track of p.stream.getTracks()) {
        track.stop();
      }
    } catch {
      // ignore
    }
    try {
      p.ctx.close().catch(() => undefined);
    } catch {
      // ignore
    }
  }

  async function startPipeline(tabId, streamId, fx) {
    if (pipelines.has(tabId)) {
      applyNodes(pipelines.get(tabId), fx);
      return { ok: true, captured: true };
    }

    const stream = await navigator.mediaDevices.getUserMedia({
      audio: {
        mandatory: {
          chromeMediaSource: "tab",
          chromeMediaSourceId: streamId,
        },
      },
      video: false,
    });

    const AudioCtx = window.AudioContext || window.webkitAudioContext;
    const ctx = new AudioCtx();

    const source = ctx.createMediaStreamSource(stream);

    // 3-Band EQ (115Hz lowshelf for deep punchy Bass Boost, 1kHz Mid, 8kHz Treble)
    const eqBass = ctx.createBiquadFilter();
    eqBass.type = "lowshelf";
    eqBass.frequency.value = 115;

    const eqMid = ctx.createBiquadFilter();
    eqMid.type = "peaking";
    eqMid.frequency.value = 1000;
    eqMid.Q.value = 1.0;

    const eqTreble = ctx.createBiquadFilter();
    eqTreble.type = "highshelf";
    eqTreble.frequency.value = 8000;

    source.connect(eqBass);
    eqBass.connect(eqMid);
    eqMid.connect(eqTreble);

    // Parallel Dry + Lush Hall Reverb
    const dryGain = ctx.createGain();
    const wetGain = ctx.createGain();
    const reverbHighpass = ctx.createBiquadFilter();
    reverbHighpass.type = "highpass";
    reverbHighpass.frequency.value = 175;

    const convolver = ctx.createConvolver();
    convolver.buffer = createHallImpulse(ctx);

    // Dynamics Limiter (anti-clipping on heavy Bass Boost + Concert Reverb)
    const limiter = ctx.createDynamicsCompressor();
    limiter.threshold.value = -5.0;
    limiter.knee.value = 10;
    limiter.ratio.value = 6;
    limiter.attack.value = 0.004;
    limiter.release.value = 0.14;

    const masterGain = ctx.createGain();
    masterGain.gain.value = 1.0;

    eqTreble.connect(dryGain);
    dryGain.connect(limiter);

    eqTreble.connect(reverbHighpass);
    reverbHighpass.connect(convolver);
    convolver.connect(wetGain);
    wetGain.connect(limiter);

    limiter.connect(masterGain);
    masterGain.connect(ctx.destination);

    const pipeline = {
      stream,
      ctx,
      source,
      eqBass,
      eqMid,
      eqTreble,
      dryGain,
      wetGain,
      convolver,
      limiter,
      masterGain,
      state: { ...fx },
    };

    pipelines.set(tabId, pipeline);
    applyNodes(pipeline, fx);

    for (const track of stream.getTracks()) {
      track.addEventListener("ended", () => {
        stopPipeline(tabId);
      });
    }

    return { ok: true, captured: true };
  }

  chrome.runtime.onMessage.addListener((msg, _sender, sendResponse) => {
    if (!msg || typeof msg !== "object" || msg.target !== "offscreen") return;

    if (msg.type === "URAINADA_OFFSCREEN_STATUS") {
      const p = pipelines.get(msg.tabId);
      sendResponse({
        ok: true,
        captured: Boolean(p),
        state: p ? p.state : null,
      });
      return;
    }

    if (msg.type === "URAINADA_OFFSCREEN_START") {
      startPipeline(msg.tabId, msg.streamId, msg.state)
        .then((res) => sendResponse(res))
        .catch((err) => sendResponse({ ok: false, error: String(err?.message || err) }));
      return true;
    }

    if (msg.type === "URAINADA_OFFSCREEN_UPDATE") {
      const p = pipelines.get(msg.tabId);
      if (!p) {
        sendResponse({ ok: false, needCapture: true });
        return;
      }
      applyNodes(p, msg.state);
      sendResponse({ ok: true, captured: true });
      return;
    }

    if (msg.type === "URAINADA_OFFSCREEN_STOP") {
      stopPipeline(msg.tabId);
      sendResponse({ ok: true, captured: false });
    }
  });
})();
