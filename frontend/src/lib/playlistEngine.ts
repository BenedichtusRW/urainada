export interface PlaylistFxState {
  speed: number;            // 0.5 .. 1.5
  pitch: number;            // -6 .. +6 semitones (effective when preservesPitch=false)
  preservesPitch: boolean;  // true = lock pitch while changing tempo; false = natural vinyl/tape pitch+tempo
  bass: number;             // -12 .. +12 dB @ 120Hz
  mid: number;              // -12 .. +12 dB @ 1000Hz
  treble: number;           // -12 .. +12 dB @ 8000Hz
  reverbWet: number;        // 0 .. 0.85
  karaokeCenterCut: boolean;
}

export interface PlaylistPreset {
  id: string;
  label: string;
  hint: string;
  fx: PlaylistFxState;
}

export const DEFAULT_PLAYLIST_FX: PlaylistFxState = {
  speed: 1.0,
  pitch: 0,
  preservesPitch: true,
  bass: 0,
  mid: 0,
  treble: 0,
  reverbWet: 0,
  karaokeCenterCut: false,
};

export const PLAYLIST_FX_PRESETS: PlaylistPreset[] = [
  {
    id: "normal",
    label: "Normal",
    hint: "Suara asli tanpa efek",
    fx: { ...DEFAULT_PLAYLIST_FX },
  },
  {
    id: "slowed_reverb",
    label: "Slowed + Reverb",
    hint: "Pelan, berat & bergema lembut",
    fx: {
      speed: 0.86,
      pitch: 0,
      preservesPitch: false,
      bass: 3,
      mid: 0,
      treble: -1,
      reverbWet: 0.48,
      karaokeCenterCut: false,
    },
  },
  {
    id: "nightcore",
    label: "Nightcore",
    hint: "Cepat, cerah & nada naik",
    fx: {
      speed: 1.2,
      pitch: 0,
      preservesPitch: false,
      bass: 1,
      mid: 1,
      treble: 3,
      reverbWet: 0.1,
      karaokeCenterCut: false,
    },
  },
  {
    id: "bass_boost",
    label: "Bass Boost",
    hint: "Tendangan bass tebal & aman anti-pecah",
    fx: {
      speed: 1.0,
      pitch: 0,
      preservesPitch: true,
      bass: 9,
      mid: -1,
      treble: 2,
      reverbWet: 0.08,
      karaokeCenterCut: false,
    },
  },
  {
    id: "lofi",
    label: "Lo-Fi",
    hint: "Hangat, santai ala kaset",
    fx: {
      speed: 0.93,
      pitch: 0,
      preservesPitch: false,
      bass: 4,
      mid: 2,
      treble: -8,
      reverbWet: 0.34,
      karaokeCenterCut: false,
    },
  },
  {
    id: "concert",
    label: "Konser",
    hint: "Gema ruangan aula luas",
    fx: {
      speed: 1.0,
      pitch: 0,
      preservesPitch: true,
      bass: 4,
      mid: 1,
      treble: 2,
      reverbWet: 0.62,
      karaokeCenterCut: false,
    },
  },
  {
    id: "karaoke",
    label: "Karaoke Cepat",
    hint: "Redam vokal tengah real-time tanpa AI",
    fx: {
      speed: 1.0,
      pitch: 0,
      preservesPitch: true,
      bass: 2,
      mid: 0,
      treble: 1,
      reverbWet: 0.18,
      karaokeCenterCut: true,
    },
  },
];

export function computeEffectiveRate(fx: PlaylistFxState): number {
  const raw = fx.preservesPitch
    ? fx.speed
    : fx.speed * Math.pow(2, fx.pitch / 12);
  return Math.max(0.45, Math.min(1.9, raw));
}

export function computeEffectivePitchSemitones(fx: PlaylistFxState): number {
  if (fx.preservesPitch) return 0;
  const rate = computeEffectiveRate(fx);
  return Math.round(12 * Math.log2(rate) * 10) / 10;
}

function createHallImpulse(ctx: AudioContext, seconds = 2.25, decay = 2.5): AudioBuffer {
  const length = Math.floor(ctx.sampleRate * seconds);
  const impulse = ctx.createBuffer(2, length, ctx.sampleRate);
  for (let ch = 0; ch < 2; ch++) {
    const data = impulse.getChannelData(ch);
    let lp = 0;
    for (let i = 0; i < length; i++) {
      const env = Math.pow(1 - i / length, decay);
      const white = Math.random() * 2 - 1;
      // Gentle damping filter so reverb tail sounds warm instead of harsh noise
      lp = lp * 0.38 + white * 0.62;
      data[i] = lp * env;
    }
  }
  return impulse;
}

interface MediaElementPitchCompat extends HTMLAudioElement {
  preservesPitch: boolean;
  mozPreservesPitch?: boolean;
  webkitPreservesPitch?: boolean;
}

export interface PlaylistPlaybackSnapshot {
  currentTime: number;
  duration: number;
  isPlaying: boolean;
}

/**
 * Streaming WebAudio DSP engine backed by a single HTMLAudioElement.
 * Streams audio directly from ObjectURLs without decodeAudioData (~5 MB RAM even for 100 tracks).
 */
export class PlaylistEffectsEngine {
  private audio: MediaElementPitchCompat | null = null;
  private ctx: AudioContext | null = null;
  private mediaSource: MediaElementAudioSourceNode | null = null;

  private normalPathGain: GainNode | null = null;
  private karaokeOutGain: GainNode | null = null;

  private eqBass: BiquadFilterNode | null = null;
  private eqMid: BiquadFilterNode | null = null;
  private eqTreble: BiquadFilterNode | null = null;

  private dryGain: GainNode | null = null;
  private wetGain: GainNode | null = null;
  private convolver: ConvolverNode | null = null;
  private limiter: DynamicsCompressorNode | null = null;
  private masterGain: GainNode | null = null;
  private analyser: AnalyserNode | null = null;
  private freqBins: Uint8Array<ArrayBuffer> | null = null;

  private fx: PlaylistFxState = { ...DEFAULT_PLAYLIST_FX };
  private volume = 0.9;
  private currentUrl: string | null = null;
  private onEndedCb: (() => void) | null = null;
  private onStateChangeCb: ((snap: PlaylistPlaybackSnapshot) => void) | null = null;
  private onErrorCb: ((msg: string) => void) | null = null;

  private ensureAudioElement(): MediaElementPitchCompat {
    if (this.audio) return this.audio;
    const el = document.createElement("audio") as MediaElementPitchCompat;
    el.preload = "metadata";

    el.addEventListener("ended", () => {
      this.emitSnapshot();
      this.onEndedCb?.();
    });
    el.addEventListener("play", () => this.emitSnapshot());
    el.addEventListener("pause", () => this.emitSnapshot());
    el.addEventListener("loadedmetadata", () => {
      this.applyPlaybackRate();
      this.emitSnapshot();
    });
    el.addEventListener("timeupdate", () => this.emitSnapshot());
    el.addEventListener("error", () => {
      if (!this.currentUrl) return;
      this.onErrorCb?.("File audio ini gagal diputar oleh browser. Coba format MP3, M4A, WAV, atau OGG.");
    });

    this.audio = el;
    return el;
  }

  private ensureAudioGraph(): AudioContext {
    const audio = this.ensureAudioElement();
    if (this.ctx) return this.ctx;

    const AudioCtx =
      window.AudioContext ||
      (window as unknown as { webkitAudioContext: typeof AudioContext }).webkitAudioContext;
    const ctx = new AudioCtx();
    this.ctx = ctx;

    const source = ctx.createMediaElementSource(audio);
    this.mediaSource = source;

    // Branch A: Normal full stereo
    const normalPathGain = ctx.createGain();
    this.normalPathGain = normalPathGain;

    // Branch B: Real-time Mid-Side Center Vocal Reduction + <180Hz Mono Bass Keep
    const splitter = ctx.createChannelSplitter(2);
    const invertRight = ctx.createGain();
    invertRight.gain.value = -1;

    const sideSum = ctx.createGain();
    sideSum.gain.value = 0.85;

    const sideHighpass = ctx.createBiquadFilter();
    sideHighpass.type = "highpass";
    sideHighpass.frequency.value = 165;
    sideHighpass.Q.value = 0.707;

    const bassKeep = ctx.createBiquadFilter();
    bassKeep.type = "lowpass";
    bassKeep.frequency.value = 180;
    bassKeep.Q.value = 0.707;

    const bassKeepGain = ctx.createGain();
    bassKeepGain.gain.value = 0.78;

    const karaokeOutGain = ctx.createGain();
    this.karaokeOutGain = karaokeOutGain;

    source.connect(normalPathGain);

    source.connect(splitter);
    splitter.connect(sideSum, 0);
    splitter.connect(invertRight, 1);
    invertRight.connect(sideSum);
    sideSum.connect(sideHighpass);
    sideHighpass.connect(karaokeOutGain);

    source.connect(bassKeep);
    bassKeep.connect(bassKeepGain);
    bassKeepGain.connect(karaokeOutGain);

    // 3-Band EQ
    const eqBass = ctx.createBiquadFilter();
    eqBass.type = "lowshelf";
    eqBass.frequency.value = 120;
    this.eqBass = eqBass;

    const eqMid = ctx.createBiquadFilter();
    eqMid.type = "peaking";
    eqMid.frequency.value = 1000;
    eqMid.Q.value = 1.0;
    this.eqMid = eqMid;

    const eqTreble = ctx.createBiquadFilter();
    eqTreble.type = "highshelf";
    eqTreble.frequency.value = 8000;
    this.eqTreble = eqTreble;

    normalPathGain.connect(eqBass);
    karaokeOutGain.connect(eqBass);
    eqBass.connect(eqMid);
    eqMid.connect(eqTreble);

    // Parallel Dry + Warm Hall Reverb
    const dryGain = ctx.createGain();
    const wetGain = ctx.createGain();
    const reverbHighpass = ctx.createBiquadFilter();
    reverbHighpass.type = "highpass";
    reverbHighpass.frequency.value = 190;
    const convolver = ctx.createConvolver();
    convolver.buffer = createHallImpulse(ctx);

    this.dryGain = dryGain;
    this.wetGain = wetGain;
    this.convolver = convolver;

    // Dynamics Limiter (prevents clipping on heavy Bass Boost + Reverb)
    const limiter = ctx.createDynamicsCompressor();
    limiter.threshold.value = -5.5;
    limiter.knee.value = 10;
    limiter.ratio.value = 6;
    limiter.attack.value = 0.004;
    limiter.release.value = 0.14;
    this.limiter = limiter;

    const masterGain = ctx.createGain();
    masterGain.gain.value = this.volume;
    this.masterGain = masterGain;

    const analyser = ctx.createAnalyser();
    analyser.fftSize = 128;
    analyser.smoothingTimeConstant = 0.78;
    this.analyser = analyser;
    this.freqBins = new Uint8Array(new ArrayBuffer(analyser.frequencyBinCount));

    eqTreble.connect(dryGain);
    dryGain.connect(limiter);

    eqTreble.connect(reverbHighpass);
    reverbHighpass.connect(convolver);
    convolver.connect(wetGain);
    wetGain.connect(limiter);

    limiter.connect(masterGain);
    masterGain.connect(analyser);
    analyser.connect(ctx.destination);

    this.applyAllNodes();
    return ctx;
  }

  private emitSnapshot() {
    if (!this.onStateChangeCb) return;
    const a = this.audio;
    this.onStateChangeCb({
      currentTime: a && Number.isFinite(a.currentTime) ? a.currentTime : 0,
      duration: a && Number.isFinite(a.duration) ? a.duration : 0,
      isPlaying: Boolean(a && !a.paused && !a.ended),
    });
  }

  private applyPlaybackRate() {
    const a = this.audio;
    if (!a) return;
    const preserve = this.fx.preservesPitch;
    a.preservesPitch = preserve;
    if ("mozPreservesPitch" in a) a.mozPreservesPitch = preserve;
    if ("webkitPreservesPitch" in a) a.webkitPreservesPitch = preserve;
    a.playbackRate = computeEffectiveRate(this.fx);
  }

  private applyAllNodes() {
    this.applyPlaybackRate();
    const ctx = this.ctx;
    if (!ctx) return;
    const now = ctx.currentTime;

    this.normalPathGain?.gain.setTargetAtTime(this.fx.karaokeCenterCut ? 0 : 1, now, 0.025);
    this.karaokeOutGain?.gain.setTargetAtTime(this.fx.karaokeCenterCut ? 1 : 0, now, 0.025);

    this.eqBass?.gain.setTargetAtTime(this.fx.bass, now, 0.02);
    this.eqMid?.gain.setTargetAtTime(this.fx.mid, now, 0.02);
    this.eqTreble?.gain.setTargetAtTime(this.fx.treble, now, 0.02);

    const wet = Math.max(0, Math.min(0.85, this.fx.reverbWet));
    this.dryGain?.gain.setTargetAtTime(1 - wet * 0.3, now, 0.025);
    this.wetGain?.gain.setTargetAtTime(wet * 0.95, now, 0.025);
    this.masterGain?.gain.setTargetAtTime(this.volume, now, 0.02);
  }

  setCallbacks(cbs: {
    onEnded?: () => void;
    onStateChange?: (snap: PlaylistPlaybackSnapshot) => void;
    onError?: (msg: string) => void;
  }) {
    this.onEndedCb = cbs.onEnded ?? null;
    this.onStateChangeCb = cbs.onStateChange ?? null;
    this.onErrorCb = cbs.onError ?? null;
  }

  unlock() {
    const ctx = this.ensureAudioGraph();
    if (ctx.state === "suspended") {
      ctx.resume().catch(() => {});
    }
  }

  setFx(next: PlaylistFxState) {
    this.fx = { ...next };
    this.applyAllNodes();
  }

  setVolume(vol: number) {
    this.volume = Math.max(0, Math.min(1, vol));
    if (this.ctx && this.masterGain) {
      this.masterGain.gain.setTargetAtTime(this.volume, this.ctx.currentTime, 0.02);
    }
  }

  async loadSource(objectUrl: string, autoPlay: boolean): Promise<boolean> {
    const audio = this.ensureAudioElement();
    if (this.currentUrl !== objectUrl) {
      audio.pause();
      this.currentUrl = objectUrl;
      audio.src = objectUrl;
      audio.currentTime = 0;
      this.applyPlaybackRate();
    }
    if (!autoPlay) {
      this.emitSnapshot();
      return false;
    }
    return this.play();
  }

  async play(): Promise<boolean> {
    if (!this.currentUrl) return false;
    const ctx = this.ensureAudioGraph();
    if (ctx.state !== "running") {
      await ctx.resume();
    }
    const audio = this.ensureAudioElement();
    this.applyAllNodes();
    try {
      await audio.play();
      this.emitSnapshot();
      return true;
    } catch {
      this.emitSnapshot();
      return false;
    }
  }

  pause() {
    if (this.audio && !this.audio.paused) {
      this.audio.pause();
    }
    this.emitSnapshot();
  }

  stopAndClear() {
    if (this.audio) {
      this.audio.pause();
      this.currentUrl = null;
      this.audio.removeAttribute("src");
      this.audio.load();
    }
    this.emitSnapshot();
  }

  seek(seconds: number) {
    const a = this.audio;
    if (!a || !Number.isFinite(a.duration) || a.duration <= 0) return;
    a.currentTime = Math.max(0, Math.min(a.duration, seconds));
    this.emitSnapshot();
  }

  getIsPlaying(): boolean {
    return Boolean(this.audio && !this.audio.paused && !this.audio.ended);
  }

  getFrequencyData(): Uint8Array | null {
    if (!this.analyser || !this.freqBins) return null;
    this.analyser.getByteFrequencyData(this.freqBins);
    return this.freqBins;
  }

  destroy() {
    if (this.audio) {
      this.audio.pause();
      this.audio.removeAttribute("src");
      this.audio.load();
      this.audio = null;
    }
    this.mediaSource?.disconnect();
    this.convolver?.disconnect();
    this.limiter?.disconnect();
    this.masterGain?.disconnect();
    this.analyser?.disconnect();
    if (this.ctx && this.ctx.state !== "closed") {
      this.ctx.close().catch(() => {});
    }
    this.ctx = null;
    this.currentUrl = null;
  }
}
