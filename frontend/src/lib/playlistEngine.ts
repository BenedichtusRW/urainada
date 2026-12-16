import {
  audioBufferToWavBlob,
  pcmChannelsToMp3Blob,
  type ExportFormat,
} from "@/lib/audioEngine";

export type { ExportFormat };

export interface PlaylistFxState {
  speed: number;            // 0.5 .. 1.5
  pitch: number;            // -6 .. +6 semitones (effective when preservesPitch=false)
  preservesPitch: boolean;  // true = lock pitch while changing tempo; false = natural vinyl/tape pitch+tempo
  bass: number;             // -12 .. +12 dB @ 120Hz
  mid: number;              // -12 .. +12 dB @ 1000Hz
  treble: number;           // -12 .. +12 dB @ 8000Hz
  reverbWet: number;        // 0 .. 0.85
  limiterEnabled: boolean;  // true = DynamicsCompressor anti-clip guard
}

export interface PlaylistEqPreset {
  name: string;
  bass: number;
  mid: number;
  treble: number;
}

export const PLAYLIST_EQ_PRESETS: PlaylistEqPreset[] = [
  { name: "Netral", bass: 0, mid: 0, treble: 0 },
  { name: "Bass Kuat", bass: 7, mid: -1, treble: 2 },
  { name: "Vokal Jernih", bass: -2, mid: 5, treble: 4 },
  { name: "Hangat", bass: 5, mid: 1, treble: 4 },
  { name: "Radio", bass: -6, mid: 4, treble: -7 },
];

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
  limiterEnabled: true,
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
      limiterEnabled: true,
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
      limiterEnabled: true,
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
      limiterEnabled: true,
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
      limiterEnabled: true,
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
      limiterEnabled: true,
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

function createHallImpulse(ctx: BaseAudioContext, seconds = 2.25, decay = 2.5): AudioBuffer {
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
  private bypassed = false;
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

    source.connect(eqBass);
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
    if (this.bypassed) {
      a.preservesPitch = true;
      if ("mozPreservesPitch" in a) a.mozPreservesPitch = true;
      if ("webkitPreservesPitch" in a) a.webkitPreservesPitch = true;
      a.playbackRate = 1.0;
      return;
    }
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

    if (this.bypassed) {
      this.eqBass?.gain.setTargetAtTime(0, now, 0.02);
      this.eqMid?.gain.setTargetAtTime(0, now, 0.02);
      this.eqTreble?.gain.setTargetAtTime(0, now, 0.02);
      this.dryGain?.gain.setTargetAtTime(1.0, now, 0.02);
      this.wetGain?.gain.setTargetAtTime(0, now, 0.02);
      if (this.limiter) {
        this.limiter.threshold.setTargetAtTime(0, now, 0.02);
        this.limiter.knee.setTargetAtTime(0, now, 0.02);
        this.limiter.ratio.setTargetAtTime(1, now, 0.02);
      }
      this.masterGain?.gain.setTargetAtTime(this.volume, now, 0.02);
      return;
    }

    this.eqBass?.gain.setTargetAtTime(this.fx.bass, now, 0.02);
    this.eqMid?.gain.setTargetAtTime(this.fx.mid, now, 0.02);
    this.eqTreble?.gain.setTargetAtTime(this.fx.treble, now, 0.02);

    const wet = Math.max(0, Math.min(0.85, this.fx.reverbWet));
    this.dryGain?.gain.setTargetAtTime(1 - wet * 0.3, now, 0.025);
    this.wetGain?.gain.setTargetAtTime(wet * 0.95, now, 0.025);

    if (this.limiter) {
      if (this.fx.limiterEnabled) {
        this.limiter.threshold.setTargetAtTime(-5.5, now, 0.02);
        this.limiter.knee.setTargetAtTime(10, now, 0.02);
        this.limiter.ratio.setTargetAtTime(6, now, 0.02);
      } else {
        this.limiter.threshold.setTargetAtTime(0, now, 0.02);
        this.limiter.knee.setTargetAtTime(0, now, 0.02);
        this.limiter.ratio.setTargetAtTime(1, now, 0.02);
      }
    }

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

  setBypass(bypass: boolean) {
    this.bypassed = bypass;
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

export function sanitizeExportFilename(raw: string): string {
  const cleaned = raw
    .replace(/[\\/:*?"<>|]+/g, "_")
    .replace(/\s+/g, " ")
    .trim();
  return cleaned || "urainada_track";
}

export interface PlaylistRenderProgress {
  stage: "decode" | "render" | "encode" | "done";
  percent: number;
  label: string;
}

async function decodeFileWithoutAudioHardware(file: File): Promise<AudioBuffer> {
  const rawBuf = await file.arrayBuffer();
  // Prefer OfflineAudioContext so mobile audio focus / active phone calls are NEVER interrupted
  if (typeof OfflineAudioContext !== "undefined") {
    try {
      const silentDecoder = new OfflineAudioContext(1, 1, 44100);
      return await silentDecoder.decodeAudioData(rawBuf);
    } catch {
      // Fallback below if browser requires live AudioContext
    }
  }
  const AudioCtx =
    window.AudioContext ||
    (window as unknown as { webkitAudioContext: typeof AudioContext }).webkitAudioContext;
  const decodeCtx = new AudioCtx();
  try {
    const retryBuf = await file.arrayBuffer();
    return await decodeCtx.decodeAudioData(retryBuf);
  } finally {
    await decodeCtx.close().catch(() => {});
  }
}

/**
 * Renders a local audio File through the exact Playlist DSP chain offline (Speed/Pitch, 3-Band EQ,
 * Hall Reverb, Dynamics Limiter) and encodes to MP3 (192 kbps in a Web Worker) or WAV 100% locally ($0).
 */
export async function renderPlaylistFileWithFx(
  file: File,
  fx: PlaylistFxState,
  format: ExportFormat,
  kbps = 192,
  onProgress?: (p: PlaylistRenderProgress) => void
): Promise<Blob> {
  const isMobile =
    typeof navigator !== "undefined" &&
    /Android|iPhone|iPad|iPod|Mobile/i.test(navigator.userAgent || "");

  onProgress?.({ stage: "decode", percent: 8, label: "Membaca file audio..." });
  let decoded: AudioBuffer | null = await decodeFileWithoutAudioHardware(file);

  const rate = computeEffectiveRate(fx);
  const sampleRate = 44100;
  const tailSec = fx.reverbWet > 0.01 ? (isMobile ? 1.85 : 2.35) : 0.12;
  const outDuration = decoded.duration / rate + tailSec;
  const totalFrames = Math.max(1, Math.ceil(outDuration * sampleRate));

  onProgress?.({ stage: "render", percent: 24, label: "Memasang efek audio..." });
  await new Promise((r) => setTimeout(r, 15));

  const offline = new OfflineAudioContext(2, totalFrames, sampleRate);
  const source = offline.createBufferSource();
  source.buffer = decoded;
  source.playbackRate.value = rate;

  const eqBass = offline.createBiquadFilter();
  eqBass.type = "lowshelf";
  eqBass.frequency.value = 120;
  eqBass.gain.value = fx.bass;

  const eqMid = offline.createBiquadFilter();
  eqMid.type = "peaking";
  eqMid.frequency.value = 1000;
  eqMid.Q.value = 1.0;
  eqMid.gain.value = fx.mid;

  const eqTreble = offline.createBiquadFilter();
  eqTreble.type = "highshelf";
  eqTreble.frequency.value = 8000;
  eqTreble.gain.value = fx.treble;

  const wet = Math.max(0, Math.min(0.85, fx.reverbWet));
  const dryGain = offline.createGain();
  dryGain.gain.value = 1 - wet * 0.3;

  const wetGain = offline.createGain();
  wetGain.gain.value = wet * 0.95;

  const reverbHighpass = offline.createBiquadFilter();
  reverbHighpass.type = "highpass";
  reverbHighpass.frequency.value = 190;

  const convolver = offline.createConvolver();
  convolver.buffer = createHallImpulse(offline, isMobile ? 1.8 : 2.25, 2.5);

  const limiter = offline.createDynamicsCompressor();
  if (fx.limiterEnabled) {
    limiter.threshold.value = -5.5;
    limiter.knee.value = 10;
    limiter.ratio.value = 6;
  } else {
    limiter.threshold.value = 0;
    limiter.knee.value = 0;
    limiter.ratio.value = 1;
  }
  limiter.attack.value = 0.004;
  limiter.release.value = 0.14;

  source.connect(eqBass);
  eqBass.connect(eqMid);
  eqMid.connect(eqTreble);

  eqTreble.connect(dryGain);
  dryGain.connect(limiter);

  if (wet > 0.001) {
    eqTreble.connect(reverbHighpass);
    reverbHighpass.connect(convolver);
    convolver.connect(wetGain);
    wetGain.connect(limiter);
  }

  limiter.connect(offline.destination);
  source.start(0);

  let rendered: AudioBuffer | null = await offline.startRendering();
  // Release decoded input immediately to slash peak mobile RAM before encoding
  decoded = null;

  if (format === "wav") {
    onProgress?.({ stage: "encode", percent: 85, label: "Menyusun file WAV..." });
    const wavBlob = audioBufferToWavBlob(rendered);
    rendered = null;
    onProgress?.({ stage: "done", percent: 100, label: "Selesai!" });
    return wavBlob;
  }

  onProgress?.({ stage: "encode", percent: 45, label: "Mengonversi MP3 (0%)..." });
  // Extract owned Float32Arrays, free AudioBuffer immediately, then zero-copy transfer to Worker
  const leftPcm = new Float32Array(rendered.getChannelData(0));
  const rightPcm =
    rendered.numberOfChannels > 1 ? new Float32Array(rendered.getChannelData(1)) : null;
  const renderedSr = rendered.sampleRate;
  rendered = null;

  const mp3Blob = await pcmChannelsToMp3Blob(leftPcm, rightPcm, renderedSr, kbps, (encPct) => {
    const uiPct = Math.min(99, Math.round(45 + encPct * 0.54));
    onProgress?.({
      stage: "encode",
      percent: uiPct,
      label: `Mengonversi MP3 (${encPct}%)...`,
    });
  });

  onProgress?.({ stage: "done", percent: 100, label: "Selesai!" });
  return mp3Blob;
}

const CRC32_TABLE = (() => {
  const tbl = new Uint32Array(256);
  for (let i = 0; i < 256; i++) {
    let c = i;
    for (let k = 0; k < 8; k++) {
      c = (c & 1) !== 0 ? 0xedb88320 ^ (c >>> 1) : c >>> 1;
    }
    tbl[i] = c >>> 0;
  }
  return tbl;
})();

function computeCrc32(bytes: Uint8Array): number {
  let crc = 0xffffffff;
  for (let i = 0; i < bytes.length; i++) {
    crc = CRC32_TABLE[(crc ^ bytes[i]) & 0xff] ^ (crc >>> 8);
  }
  return (crc ^ 0xffffffff) >>> 0;
}

export interface ZipEntryInput {
  name: string;
  data: Uint8Array<ArrayBuffer>;
}

/**
 * Zero-dependency standard PKZIP builder using method 0 (STORE) + UTF-8 flag (0x0800).
 * Fast & low-memory because MP3 files are already compressed and chunks are passed directly to Blob.
 */
export function buildZipBlob(entries: ZipEntryInput[]): Blob {
  const encoder = new TextEncoder();
  const now = new Date();
  const dosTime =
    ((now.getHours() & 0x1f) << 11) |
    ((now.getMinutes() & 0x3f) << 5) |
    ((now.getSeconds() >> 1) & 0x1f);
  const dosDate =
    (((Math.max(1980, now.getFullYear()) - 1980) & 0x7f) << 9) |
    (((now.getMonth() + 1) & 0x0f) << 5) |
    (now.getDate() & 0x1f);

  const usedNames = new Set<string>();
  const parts: BlobPart[] = [];
  const centralParts: Uint8Array<ArrayBuffer>[] = [];
  let localOffset = 0;
  let centralSize = 0;

  for (const entry of entries) {
    let uniqueName = entry.name;
    if (usedNames.has(uniqueName.toLowerCase())) {
      const dot = entry.name.lastIndexOf(".");
      const stem = dot > 0 ? entry.name.slice(0, dot) : entry.name;
      const ext = dot > 0 ? entry.name.slice(dot) : "";
      let n = 2;
      while (usedNames.has(`${stem} (${n})${ext}`.toLowerCase())) n++;
      uniqueName = `${stem} (${n})${ext}`;
    }
    usedNames.add(uniqueName.toLowerCase());

    const encodedName = encoder.encode(uniqueName);
    const nameBytes = new Uint8Array(new ArrayBuffer(encodedName.length));
    nameBytes.set(encodedName);

    const crc = computeCrc32(entry.data);
    const size = entry.data.byteLength;

    // Local File Header (30 bytes + filename)
    const lfhBuf = new ArrayBuffer(30 + nameBytes.length);
    const lfh = new DataView(lfhBuf);
    lfh.setUint32(0, 0x04034b50, true);
    lfh.setUint16(4, 20, true);
    lfh.setUint16(6, 0x0800, true); // UTF-8 filename
    lfh.setUint16(8, 0, true);      // STORE (no compression)
    lfh.setUint16(10, dosTime, true);
    lfh.setUint16(12, dosDate, true);
    lfh.setUint32(14, crc, true);
    lfh.setUint32(18, size, true);
    lfh.setUint32(22, size, true);
    lfh.setUint16(26, nameBytes.length, true);
    lfh.setUint16(28, 0, true);
    const lfhBytes = new Uint8Array(lfhBuf);
    lfhBytes.set(nameBytes, 30);

    parts.push(lfhBytes, entry.data);

    // Central Directory Header (46 bytes + filename)
    const cdhBuf = new ArrayBuffer(46 + nameBytes.length);
    const cdh = new DataView(cdhBuf);
    cdh.setUint32(0, 0x02014b50, true);
    cdh.setUint16(4, 20, true);
    cdh.setUint16(6, 20, true);
    cdh.setUint16(8, 0x0800, true);
    cdh.setUint16(10, 0, true);
    cdh.setUint16(12, dosTime, true);
    cdh.setUint16(14, dosDate, true);
    cdh.setUint32(16, crc, true);
    cdh.setUint32(20, size, true);
    cdh.setUint32(24, size, true);
    cdh.setUint16(28, nameBytes.length, true);
    cdh.setUint16(30, 0, true);
    cdh.setUint16(32, 0, true);
    cdh.setUint16(34, 0, true);
    cdh.setUint16(36, 0, true);
    cdh.setUint32(38, 0, true);
    cdh.setUint32(42, localOffset, true);
    const cdhBytes = new Uint8Array(cdhBuf);
    cdhBytes.set(nameBytes, 46);

    centralParts.push(cdhBytes);
    centralSize += cdhBytes.byteLength;
    localOffset += lfhBytes.byteLength + size;
  }

  for (const cp of centralParts) {
    parts.push(cp);
  }

  // End of Central Directory Record (22 bytes)
  const eocdBuf = new ArrayBuffer(22);
  const eocd = new DataView(eocdBuf);
  eocd.setUint32(0, 0x06054b50, true);
  eocd.setUint16(4, 0, true);
  eocd.setUint16(6, 0, true);
  eocd.setUint16(8, entries.length, true);
  eocd.setUint16(10, entries.length, true);
  eocd.setUint32(12, centralSize, true);
  eocd.setUint32(16, localOffset, true);
  eocd.setUint16(20, 0, true);
  parts.push(new Uint8Array(eocdBuf));

  return new Blob(parts, { type: "application/zip" });
}
