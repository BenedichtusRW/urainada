export type StemKey =
  | "vocals"
  | "instrumental"
  | "drums"
  | "bass"
  | "guitar"
  | "piano"
  | "other"
  | "original";

export interface StemMetadata {
  key: StemKey;
  label: string;
  subtitle: string;
  color: string;
  downloadName: string;
  downloadUrl?: string;
}

export interface TrackCutRegion {
  id: string;
  start: number;
  end: number;
}

export interface StemTrack extends StemMetadata {
  buffer: AudioBuffer;
  peaks: number[];
  volume: number;
  pan: number;
  muted: boolean;
  solo: boolean;
  clipStart?: number;
  clipEnd?: number;
  cutRegions?: TrackCutRegion[];
}

export function hasTrackCustomEdits(track: StemTrack, totalDuration: number): boolean {
  if (totalDuration <= 0) return false;
  const start = track.clipStart ?? 0;
  const end = track.clipEnd ?? totalDuration;
  return (
    start > 0.05 ||
    end < totalDuration - 0.05 ||
    (track.cutRegions !== undefined && track.cutRegions.length > 0)
  );
}

/**
 * Menghitung daftar rentang aktif (berbunyi) untuk 1 track dari [clipStart, clipEnd]
 * dikurangi semua cutRegions (bagian tengah yang diheningkan).
 */
export function computeTrackActiveSegments(
  track: StemTrack,
  totalDuration: number
): Array<{ start: number; end: number }> {
  const dur = Math.max(0, totalDuration);
  if (dur <= 0) return [];
  const winStart = Math.max(0, Math.min(dur, track.clipStart ?? 0));
  const winEnd = Math.max(winStart, Math.min(dur, track.clipEnd ?? dur));
  if (winEnd - winStart < 0.02) return [];

  const rawCuts = (track.cutRegions ?? [])
    .map((c) => ({
      start: Math.max(winStart, Math.min(winEnd, c.start)),
      end: Math.max(winStart, Math.min(winEnd, c.end)),
    }))
    .filter((c) => c.end - c.start >= 0.05)
    .sort((a, b) => a.start - b.start);

  if (rawCuts.length === 0) {
    return [{ start: winStart, end: winEnd }];
  }

  // Merge overlapping cuts
  const mergedCuts: Array<{ start: number; end: number }> = [];
  for (const c of rawCuts) {
    const last = mergedCuts[mergedCuts.length - 1];
    if (last && c.start <= last.end + 0.01) {
      last.end = Math.max(last.end, c.end);
    } else {
      mergedCuts.push({ ...c });
    }
  }

  const active: Array<{ start: number; end: number }> = [];
  let cursor = winStart;
  for (const cut of mergedCuts) {
    if (cut.start > cursor + 0.01) {
      active.push({ start: cursor, end: cut.start });
    }
    cursor = Math.max(cursor, cut.end);
  }
  if (winEnd > cursor + 0.01) {
    active.push({ start: cursor, end: winEnd });
  }
  return active;
}

function scheduleTrackGateEnvelope(
  gateParam: AudioParam,
  track: StemTrack,
  totalDuration: number,
  playbackOffset: number,
  startCtxTime: number,
  rate: number,
  endSongTime?: number
): void {
  const safeRate = Math.max(0.25, rate);
  const fadeSec = 0.015;
  gateParam.cancelScheduledValues(startCtxTime);

  if (!hasTrackCustomEdits(track, totalDuration)) {
    gateParam.setValueAtTime(1, startCtxTime);
    return;
  }

  const segments = computeTrackActiveSegments(track, totalDuration);
  if (segments.length === 0) {
    gateParam.setValueAtTime(0, startCtxTime);
    return;
  }

  const isInsideNow = segments.some(
    (seg) => playbackOffset >= seg.start && playbackOffset < seg.end
  );
  gateParam.setValueAtTime(isInsideNow ? 1 : 0, startCtxTime);

  for (const seg of segments) {
    if (seg.end <= playbackOffset) continue;
    if (endSongTime !== undefined && seg.start >= endSongTime) break;

    if (seg.start > playbackOffset) {
      const tIn = startCtxTime + (seg.start - playbackOffset) / safeRate;
      const pre = Math.max(startCtxTime, tIn - 0.001);
      gateParam.setValueAtTime(0, pre);
      gateParam.linearRampToValueAtTime(1, tIn + fadeSec);
    }

    const boundedEnd =
      endSongTime !== undefined ? Math.min(seg.end, endSongTime) : seg.end;
    if (boundedEnd > playbackOffset && boundedEnd < totalDuration - 0.005) {
      const tOut = startCtxTime + (boundedEnd - playbackOffset) / safeRate;
      const rampStart = Math.max(startCtxTime, tOut - fadeSec);
      gateParam.setValueAtTime(1, rampStart);
      gateParam.linearRampToValueAtTime(0, tOut);
    }
  }
}

export interface EqSettings {
  bass: number;   // dB (-12..12) @ 120Hz
  mid: number;    // dB (-12..12) @ 1000Hz
  treble: number; // dB (-12..12) @ 8000Hz
}

export interface StudioFxSettings {
  reverbWet: number;      // 0..0.75
  limiterEnabled: boolean;
  karaokeCenterCut: boolean; // Instant client-side Mid-Side vocal reduction
}

export interface AudioMetrics {
  bpm: number;
  musicalKey: string;
  peakDb: number;
  rmsDb: number;
  sampleRate: number;
}

export const STEM_PRESETS: Record<
  StemKey,
  { label: string; subtitle: string; color: string; downloadName: string }
> = {
  vocals: {
    label: "Suara Penyanyi",
    subtitle: "Vokal utama & latar",
    color: "#4f46e5",
    downloadName: "vocals.wav",
  },
  instrumental: {
    label: "Musik / Instrumen",
    subtitle: "Musik latar tanpa suara penyanyi",
    color: "#0d9488",
    downloadName: "no_vocals.wav",
  },
  drums: {
    label: "Drum & Perkusi",
    subtitle: "Ketukan drum, snare & ritme",
    color: "#d97706",
    downloadName: "drums.wav",
  },
  bass: {
    label: "Bass",
    subtitle: "Suara nada rendah & bassline",
    color: "#059669",
    downloadName: "bass.wav",
  },
  guitar: {
    label: "Gitar",
    subtitle: "Gitar akustik & elektrik",
    color: "#8b5cf6",
    downloadName: "guitar.wav",
  },
  piano: {
    label: "Piano & Keyboard",
    subtitle: "Alunan piano & tuts",
    color: "#2563eb",
    downloadName: "piano.wav",
  },
  other: {
    label: "Instrumen Lainnya",
    subtitle: "Synth, string & harmoni",
    color: "#6366f1",
    downloadName: "other.wav",
  },
  original: {
    label: "Lagu Asli",
    subtitle: "File audio dari perangkatmu",
    color: "#4f46e5",
    downloadName: "original_master.wav",
  },
};

const NOTE_NAMES = ["C", "C#", "D", "D#", "E", "F", "F#", "G", "G#", "A", "A#", "B"];
const MAJOR_PROFILE = [6.35, 2.23, 3.48, 2.33, 4.38, 4.09, 2.52, 5.19, 2.39, 3.66, 2.29, 2.88];
const MINOR_PROFILE = [6.33, 2.68, 3.52, 5.38, 2.6, 3.53, 2.54, 4.75, 3.98, 2.69, 3.34, 3.17];

/**
 * Validasi client-side magic bytes + ukuran maksimum sebelum mengirim ke backend (hemat bandwidth & anti-spoofing)
 */
export async function validateAudioFileClient(
  file: File,
  maxMb = 50
): Promise<{ ok: boolean; error?: string }> {
  const allowed = [".mp3", ".wav", ".flac", ".ogg", ".m4a"];
  const lower = file.name.toLowerCase();
  const ext = allowed.find((e) => lower.endsWith(e));
  if (!ext) {
    return { ok: false, error: "Format tidak didukung. Gunakan MP3, WAV, FLAC, OGG, atau M4A." };
  }
  if (file.size > maxMb * 1024 * 1024) {
    return { ok: false, error: `Ukuran file melebihi batas maksimum ${maxMb} MB.` };
  }
  if (file.size < 128) {
    return { ok: false, error: "File terlalu kecil atau rusak." };
  }

  const slice = new Uint8Array(await file.slice(0, 16).arrayBuffer());
  const str = (start: number, end: number) =>
    String.fromCharCode(...Array.from(slice.slice(start, end)));

  let validMagic = false;
  if (ext === ".wav") validMagic = str(0, 4) === "RIFF" && str(8, 12) === "WAVE";
  else if (ext === ".flac") validMagic = str(0, 4) === "fLaC";
  else if (ext === ".ogg") validMagic = str(0, 4) === "OggS";
  else if (ext === ".m4a") validMagic = str(4, 8) === "ftyp";
  else if (ext === ".mp3") {
    validMagic = str(0, 3) === "ID3" || (slice[0] === 0xff && (slice[1] & 0xe0) === 0xe0);
  }

  if (!validMagic) {
    return {
      ok: false,
      error: "Tanda tangan binary file tidak cocok dengan format audio (file ditolak demi keamanan).",
    };
  }
  return { ok: true };
}

/**
 * Analisis BPM, Musical Key (Krumhansl-Schmuckler), Peak dBFS, dan RMS dBFS langsung di browser.
 */
export function analyzeAudioMetrics(buffer: AudioBuffer): AudioMetrics {
  const sr = buffer.sampleRate;
  const ch0 = buffer.getChannelData(0);
  const ch1 = buffer.numberOfChannels > 1 ? buffer.getChannelData(1) : ch0;

  // 1. Peak & RMS Loudness (sample up to first 30 seconds for instant responsiveness)
  const maxSamples = Math.min(ch0.length, sr * 30);
  let peak = 0.00001;
  let sumSq = 0;
  for (let i = 0; i < maxSamples; i += 2) {
    const m = (ch0[i] + ch1[i]) * 0.5;
    const abs = Math.abs(m);
    if (abs > peak) peak = abs;
    sumSq += m * m;
  }
  const rms = Math.sqrt(sumSq / Math.max(1, maxSamples / 2));
  const peakDb = Math.max(-60, 20 * Math.log10(peak));
  const rmsDb = Math.max(-60, 20 * Math.log10(Math.max(0.00001, rms)));

  // 2. BPM via Onset Energy Envelope Autocorrelation
  const hop = Math.floor(sr / 100); // 100 Hz envelope (10ms frames)
  const envLen = Math.min(2000, Math.floor(maxSamples / hop));
  const env = new Float32Array(envLen);
  let prevEnergy = 0;
  for (let f = 0; f < envLen; f++) {
    let e = 0;
    const base = f * hop;
    for (let j = 0; j < hop; j += 4) {
      const s = (ch0[base + j] + ch1[base + j]) * 0.5;
      e += s * s;
    }
    const diff = Math.max(0, e - prevEnergy);
    env[f] = diff;
    prevEnergy = e;
  }

  let bestLag = 50; // 120 BPM @ 100Hz
  let bestCorr = -1;
  // Search lag between 35 (171 BPM) and 86 (70 BPM)
  for (let lag = 35; lag <= 86; lag++) {
    let corr = 0;
    const limit = envLen - lag;
    for (let i = 0; i < limit; i++) {
      corr += env[i] * env[i + lag];
    }
    if (corr > bestCorr) {
      bestCorr = corr;
      bestLag = lag;
    }
  }
  let bpm = Math.round(6000 / bestLag);
  if (bpm < 72) bpm *= 2;
  if (bpm > 168) bpm = Math.round(bpm / 2);

  // 3. Chromagram Key Detection (Goertzel energy across MIDI notes 48..83 = C3..B5)
  const chroma = new Float32Array(12);
  const analysisWin = Math.min(sr * 6, ch0.length);
  const step = 4; // Downsample 4x for ultra-fast pitch analysis
  const effSr = sr / step;
  const nFrames = Math.floor(analysisWin / step);

  for (let midi = 48; midi <= 83; midi++) {
    const freq = 440 * Math.pow(2, (midi - 69) / 12);
    const omega = (2 * Math.PI * freq) / effSr;
    const coeff = 2 * Math.cos(omega);
    let q0 = 0;
    let q1 = 0;
    let q2 = 0;
    for (let i = 0; i < nFrames; i += 2) {
      const sample = (ch0[i * step] + ch1[i * step]) * 0.5;
      q0 = coeff * q1 - q2 + sample;
      q2 = q1;
      q1 = q0;
    }
    const power = q1 * q1 + q2 * q2 - q1 * q2 * coeff;
    chroma[midi % 12] += Math.sqrt(Math.max(0, power));
  }

  let bestKey = "A Minor";
  let bestScore = -Infinity;
  for (let shift = 0; shift < 12; shift++) {
    let majScore = 0;
    let minScore = 0;
    for (let i = 0; i < 12; i++) {
      const val = chroma[(i + shift) % 12];
      majScore += val * MAJOR_PROFILE[i];
      minScore += val * MINOR_PROFILE[i];
    }
    if (majScore > bestScore) {
      bestScore = majScore;
      bestKey = `${NOTE_NAMES[shift]} Major`;
    }
    if (minScore > bestScore) {
      bestScore = minScore;
      bestKey = `${NOTE_NAMES[shift]} Minor`;
    }
  }

  return {
    bpm: Number.isFinite(bpm) ? bpm : 120,
    musicalKey: bestKey,
    peakDb: Math.round(peakDb * 10) / 10,
    rmsDb: Math.round(rmsDb * 10) / 10,
    sampleRate: sr,
  };
}

export function extractPeaks(buffer: AudioBuffer, bars = 320): number[] {
  const ch0 = buffer.getChannelData(0);
  const ch1 = buffer.numberOfChannels > 1 ? buffer.getChannelData(1) : ch0;
  const totalSamples = ch0.length;
  const blockSize = Math.max(1, Math.floor(totalSamples / bars));
  const peaks: number[] = [];
  let maxPeak = 0.001;

  for (let i = 0; i < bars; i++) {
    const start = i * blockSize;
    const end = Math.min(totalSamples, start + blockSize);
    const step = Math.max(1, Math.floor((end - start) / 64));
    let sumSq = 0;
    let count = 0;
    let localPeak = 0;

    for (let j = start; j < end; j += step) {
      const val = (Math.abs(ch0[j]) + Math.abs(ch1[j])) * 0.5;
      if (val > localPeak) localPeak = val;
      sumSq += val * val;
      count++;
    }
    const rms = count > 0 ? Math.sqrt(sumSq / count) : 0;
    const combined = localPeak * 0.65 + rms * 0.35;
    peaks.push(combined);
    if (combined > maxPeak) maxPeak = combined;
  }

  return peaks.map((p) => Math.max(0.04, Math.min(1, p / maxPeak)));
}

function createReverbImpulse(ctx: BaseAudioContext, seconds = 1.9, decay = 2.6): AudioBuffer {
  const len = Math.floor(ctx.sampleRate * seconds);
  const impulse = ctx.createBuffer(2, len, ctx.sampleRate);
  for (let ch = 0; ch < 2; ch++) {
    const data = impulse.getChannelData(ch);
    for (let i = 0; i < len; i++) {
      const env = Math.pow(1 - i / len, decay);
      data[i] = (Math.random() * 2 - 1) * env;
    }
  }
  return impulse;
}

/**
 * Membuat audio buffer hasil Mid-Side Vocal Reduction (Phase-Cancel Center Cut)
 * sambil menjaga bass mono di bawah 180Hz tetap utuh.
 */
function buildCenterCancelledBuffer(ctx: BaseAudioContext, src: AudioBuffer): AudioBuffer {
  if (src.numberOfChannels < 2) return src;
  const out = ctx.createBuffer(2, src.length, src.sampleRate);
  const L = src.getChannelData(0);
  const R = src.getChannelData(1);
  const outL = out.getChannelData(0);
  const outR = out.getChannelData(1);

  // Simple 1-pole lowpass @ ~180Hz to preserve mono kick/bass while cancelling center vocals
  const alpha = (2 * Math.PI * 180) / (src.sampleRate + 2 * Math.PI * 180);
  let lpMono = 0;

  for (let i = 0; i < src.length; i++) {
    const mono = (L[i] + R[i]) * 0.5;
    lpMono += alpha * (mono - lpMono);
    const side = (L[i] - R[i]) * 0.85;
    outL[i] = Math.max(-1, Math.min(1, side + lpMono * 0.85));
    outR[i] = Math.max(-1, Math.min(1, -side + lpMono * 0.85));
  }
  return out;
}

export function audioBufferToWavBlob(buffer: AudioBuffer): Blob {
  const numChannels = Math.min(2, buffer.numberOfChannels);
  const sampleRate = buffer.sampleRate;
  const length = buffer.length;
  const bytesPerSample = 2;
  const blockAlign = numChannels * bytesPerSample;
  const dataSize = length * blockAlign;
  const arrayBuffer = new ArrayBuffer(44 + dataSize);
  const view = new DataView(arrayBuffer);

  const writeStr = (offset: number, str: string) => {
    for (let i = 0; i < str.length; i++) {
      view.setUint8(offset + i, str.charCodeAt(i));
    }
  };

  writeStr(0, "RIFF");
  view.setUint32(4, 36 + dataSize, true);
  writeStr(8, "WAVE");
  writeStr(12, "fmt ");
  view.setUint32(16, 16, true);
  view.setUint16(20, 1, true);
  view.setUint16(22, numChannels, true);
  view.setUint32(24, sampleRate, true);
  view.setUint32(28, sampleRate * blockAlign, true);
  view.setUint16(32, blockAlign, true);
  view.setUint16(34, 16, true);
  writeStr(36, "data");
  view.setUint32(40, dataSize, true);

  const channels: Float32Array[] = [];
  for (let c = 0; c < numChannels; c++) {
    channels.push(buffer.getChannelData(c));
  }

  let offset = 44;
  for (let i = 0; i < length; i++) {
    for (let c = 0; c < numChannels; c++) {
      const sample = Math.max(-1, Math.min(1, channels[c][i]));
      view.setInt16(offset, sample < 0 ? sample * 0x8000 : sample * 0x7fff, true);
      offset += 2;
    }
  }

  return new Blob([arrayBuffer], { type: "audio/wav" });
}

export type ExportFormat = "mp3" | "wav";

function float32ToInt16Chunk(src: Float32Array, start: number, end: number): Int16Array {
  const len = end - start;
  const out = new Int16Array(len);
  for (let i = 0; i < len; i++) {
    const s = Math.max(-1, Math.min(1, src[start + i]));
    out[i] = s < 0 ? Math.round(s * 0x8000) : Math.round(s * 0x7fff);
  }
  return out;
}

/**
 * Offloads MP3 encoding (@breezystack/lamejs) to a dedicated Web Worker with zero-copy Transferable
 * buffers so mobile/desktop UI & live audio playback NEVER freeze or stutter.
 * Falls back safely to a gently yielded main-thread loop if Web Workers are unavailable.
 */
export async function pcmChannelsToMp3Blob(
  left: Float32Array,
  right: Float32Array | null,
  sampleRate: number,
  kbps = 192,
  onProgress?: (percent: number) => void
): Promise<Blob> {
  if (typeof Worker !== "undefined") {
    try {
      const mp3Buffer = await new Promise<ArrayBuffer>((resolve, reject) => {
        const worker = new Worker(new URL("./mp3Encode.worker.ts", import.meta.url), {
          type: "module",
        });
        const cleanup = () => {
          worker.onmessage = null;
          worker.onerror = null;
          try {
            worker.terminate();
          } catch {
            // ignore
          }
        };

        worker.onmessage = (ev: MessageEvent) => {
          const data = ev.data as
            | { type: "progress"; percent: number }
            | { type: "done"; buffer: ArrayBuffer }
            | { type: "error"; message: string };
          if (!data) return;
          if (data.type === "progress") {
            onProgress?.(data.percent);
          } else if (data.type === "done") {
            onProgress?.(100);
            cleanup();
            resolve(data.buffer);
          } else if (data.type === "error") {
            cleanup();
            reject(new Error(data.message || "Worker MP3 gagal meng-encode audio."));
          }
        };

        worker.onerror = (err) => {
          cleanup();
          reject(new Error(err.message || "Worker MP3 mengalami error."));
        };

        const transfer: Transferable[] = [left.buffer];
        if (right && right.buffer !== left.buffer) {
          transfer.push(right.buffer);
        }
        worker.postMessage({ left, right, sampleRate, kbps }, transfer);
      });
      return new Blob([mp3Buffer], { type: "audio/mpeg" });
    } catch {
      // Fall through cleanly if worker instantiation fails in restricted environments
    }
  }

  // Fallback main-thread encoder (yields every 25 chunks instead of 250 so mobile UI stays fluid)
  const { Mp3Encoder } = await import("@breezystack/lamejs");
  const numChannels = right ? 2 : 1;
  const encoder = new Mp3Encoder(numChannels, sampleRate, kbps);
  const totalSamples = left.length;
  const blockSize = 1152;
  const mp3Parts: BlobPart[] = [];

  let chunkIdx = 0;
  for (let i = 0; i < totalSamples; i += blockSize) {
    const end = Math.min(totalSamples, i + blockSize);
    const leftChunk = float32ToInt16Chunk(left, i, end);
    const rightChunk = right ? float32ToInt16Chunk(right, i, end) : undefined;
    const encoded = rightChunk
      ? encoder.encodeBuffer(leftChunk, rightChunk)
      : encoder.encodeBuffer(leftChunk);
    if (encoded.length > 0) {
      mp3Parts.push(new Uint8Array(encoded));
    }
    chunkIdx++;
    if (chunkIdx % 25 === 0) {
      onProgress?.(Math.min(99, Math.floor((end / Math.max(1, totalSamples)) * 100)));
      await new Promise((r) => setTimeout(r, 0));
    }
  }

  const tail = encoder.flush();
  if (tail.length > 0) {
    mp3Parts.push(new Uint8Array(tail));
  }
  onProgress?.(100);
  return new Blob(mp3Parts, { type: "audio/mpeg" });
}

export async function audioBufferToMp3Blob(
  buffer: AudioBuffer,
  kbps = 192,
  onProgress?: (percent: number) => void
): Promise<Blob> {
  // Clone channel views so the caller's AudioBuffer remains usable for playback after worker transfer
  const leftCopy = new Float32Array(buffer.getChannelData(0));
  const rightCopy =
    buffer.numberOfChannels > 1 ? new Float32Array(buffer.getChannelData(1)) : null;
  return pcmChannelsToMp3Blob(leftCopy, rightCopy, buffer.sampleRate, kbps, onProgress);
}

export async function renderMixdownToAudio(
  tracks: StemTrack[],
  eq: EqSettings,
  fx: StudioFxSettings,
  speed: number,
  pitchSemitones: number,
  trimStart: number,
  trimEnd: number,
  format: ExportFormat = "wav"
): Promise<Blob> {
  if (tracks.length === 0) {
    throw new Error("Tidak ada track audio untuk di-export.");
  }

  const sampleRate = tracks[0].buffer.sampleRate;
  const rate = Math.max(0.25, speed * Math.pow(2, pitchSemitones / 12));
  const rawDuration = Math.max(0.2, trimEnd - trimStart);
  const renderedDuration = rawDuration / rate;
  const frameCount = Math.max(1, Math.ceil(renderedDuration * sampleRate));

  const offline = new OfflineAudioContext(2, frameCount, sampleRate);

  const bassFilter = offline.createBiquadFilter();
  bassFilter.type = "lowshelf";
  bassFilter.frequency.value = 120;
  bassFilter.gain.value = eq.bass;

  const midFilter = offline.createBiquadFilter();
  midFilter.type = "peaking";
  midFilter.frequency.value = 1000;
  midFilter.Q.value = 1.0;
  midFilter.gain.value = eq.mid;

  const trebleFilter = offline.createBiquadFilter();
  trebleFilter.type = "highshelf";
  trebleFilter.frequency.value = 8000;
  trebleFilter.gain.value = eq.treble;

  const dryGain = offline.createGain();
  dryGain.gain.value = 1 - fx.reverbWet * 0.4;

  const wetGain = offline.createGain();
  wetGain.gain.value = fx.reverbWet;

  const convolver = offline.createConvolver();
  convolver.buffer = createReverbImpulse(offline, 1.8, 2.5);

  const compressor = offline.createDynamicsCompressor();
  compressor.threshold.value = fx.limiterEnabled ? -14 : 0;
  compressor.knee.value = fx.limiterEnabled ? 12 : 0;
  compressor.ratio.value = fx.limiterEnabled ? 6 : 1;
  compressor.attack.value = 0.005;
  compressor.release.value = 0.12;

  const masterGain = offline.createGain();
  masterGain.gain.value = 0.94;

  bassFilter.connect(midFilter);
  midFilter.connect(trebleFilter);

  trebleFilter.connect(dryGain);
  trebleFilter.connect(convolver);
  convolver.connect(wetGain);

  dryGain.connect(compressor);
  wetGain.connect(compressor);
  compressor.connect(masterGain);
  masterGain.connect(offline.destination);

  const anySolo = tracks.some((t) => t.solo);
  const maxTrackDur = tracks.reduce((m, t) => Math.max(m, t.buffer.duration), 0);

  for (const track of tracks) {
    const isAudible = anySolo ? track.solo : !track.muted;
    if (!isAudible || track.volume <= 0) continue;

    const src = offline.createBufferSource();
    src.buffer =
      fx.karaokeCenterCut && track.key === "original"
        ? buildCenterCancelledBuffer(offline, track.buffer)
        : track.buffer;
    src.playbackRate.value = rate;

    const gain = offline.createGain();
    gain.gain.value = track.volume;

    const clipGate = offline.createGain();
    scheduleTrackGateEnvelope(
      clipGate.gain,
      track,
      maxTrackDur,
      trimStart,
      0,
      rate,
      trimEnd
    );

    const panner = offline.createStereoPanner();
    panner.pan.value = track.pan;

    src.connect(gain);
    gain.connect(clipGate);
    clipGate.connect(panner);
    panner.connect(bassFilter);

    src.start(0, trimStart, rawDuration);
  }

  const rendered = await offline.startRendering();
  return format === "mp3" ? audioBufferToMp3Blob(rendered, 192) : audioBufferToWavBlob(rendered);
}

export async function renderMixdownToWav(
  tracks: StemTrack[],
  eq: EqSettings,
  fx: StudioFxSettings,
  speed: number,
  pitchSemitones: number,
  trimStart: number,
  trimEnd: number
): Promise<Blob> {
  return renderMixdownToAudio(tracks, eq, fx, speed, pitchSemitones, trimStart, trimEnd, "wav");
}

/**
 * Menghasilkan 4 stem studio interaktif (Vokal Synth, Drum, Bass, Chords) 118 BPM A Minor.
 */
export async function generateStudioDemoStems(): Promise<StemTrack[]> {
  const sampleRate = 44100;
  const bpm = 118;
  const beatDur = 60 / bpm;
  const totalBeats = 32;
  const duration = totalBeats * beatDur;
  const frames = Math.ceil(duration * sampleRate);

  const chordRoots = [220, 174.61, 261.63, 196.0, 220, 174.61, 261.63, 196.0];
  const chordTriads = [
    [220, 261.63, 329.63],
    [174.61, 220, 261.63],
    [261.63, 329.63, 392.0],
    [196.0, 246.94, 293.66],
  ];

  const renderDrums = async (): Promise<AudioBuffer> => {
    const ctx = new OfflineAudioContext(2, frames, sampleRate);
    const noiseBuf = ctx.createBuffer(1, sampleRate * 0.5, sampleRate);
    const nd = noiseBuf.getChannelData(0);
    for (let i = 0; i < nd.length; i++) nd[i] = Math.random() * 2 - 1;

    for (let step = 0; step < totalBeats * 4; step++) {
      const t = step * (beatDur / 4);
      const stepInBar = step % 16;

      if (stepInBar === 0 || stepInBar === 6 || stepInBar === 8 || stepInBar === 14) {
        const osc = ctx.createOscillator();
        const g = ctx.createGain();
        osc.type = "sine";
        osc.frequency.setValueAtTime(148, t);
        osc.frequency.exponentialRampToValueAtTime(42, t + 0.14);
        g.gain.setValueAtTime(0.85, t);
        g.gain.exponentialRampToValueAtTime(0.001, t + 0.24);
        osc.connect(g);
        g.connect(ctx.destination);
        osc.start(t);
        osc.stop(t + 0.25);
      }

      if (stepInBar === 4 || stepInBar === 12) {
        const noise = ctx.createBufferSource();
        noise.buffer = noiseBuf;
        const hp = ctx.createBiquadFilter();
        hp.type = "bandpass";
        hp.frequency.value = 1850;
        const g = ctx.createGain();
        g.gain.setValueAtTime(0.45, t);
        g.gain.exponentialRampToValueAtTime(0.001, t + 0.18);
        noise.connect(hp);
        hp.connect(g);
        g.connect(ctx.destination);
        noise.start(t);
        noise.stop(t + 0.19);

        const body = ctx.createOscillator();
        const bg = ctx.createGain();
        body.type = "triangle";
        body.frequency.setValueAtTime(215, t);
        body.frequency.exponentialRampToValueAtTime(110, t + 0.08);
        bg.gain.setValueAtTime(0.35, t);
        bg.gain.exponentialRampToValueAtTime(0.001, t + 0.1);
        body.connect(bg);
        bg.connect(ctx.destination);
        body.start(t);
        body.stop(t + 0.11);
      }

      const hatGainVal = step % 2 === 0 ? 0.16 : 0.07;
      const hat = ctx.createBufferSource();
      hat.buffer = noiseBuf;
      const hp = ctx.createBiquadFilter();
      hp.type = "highpass";
      hp.frequency.value = 7600;
      const hg = ctx.createGain();
      hg.gain.setValueAtTime(hatGainVal, t);
      hg.gain.exponentialRampToValueAtTime(0.001, t + (stepInBar === 10 ? 0.14 : 0.05));
      hat.connect(hp);
      hp.connect(hg);
      hg.connect(ctx.destination);
      hat.start(t);
      hat.stop(t + 0.15);
    }

    return ctx.startRendering();
  };

  const renderBass = async (): Promise<AudioBuffer> => {
    const ctx = new OfflineAudioContext(2, frames, sampleRate);
    for (let bar = 0; bar < 8; bar++) {
      const root = chordRoots[bar] / 2;
      const notes = [0, 0, 0, 1.5, 2, 2.5, 3, 3.5];
      for (const offset of notes) {
        const t = (bar * 4 + offset) * beatDur;
        const osc = ctx.createOscillator();
        const lp = ctx.createBiquadFilter();
        const g = ctx.createGain();
        osc.type = "sawtooth";
        osc.frequency.setValueAtTime(offset === 3.5 ? root * 1.122 : root, t);
        lp.type = "lowpass";
        lp.frequency.setValueAtTime(520, t);
        lp.frequency.exponentialRampToValueAtTime(180, t + beatDur * 0.45);
        g.gain.setValueAtTime(0.36, t);
        g.gain.exponentialRampToValueAtTime(0.001, t + beatDur * 0.48);
        osc.connect(lp);
        lp.connect(g);
        g.connect(ctx.destination);
        osc.start(t);
        osc.stop(t + beatDur * 0.5);
      }
    }
    return ctx.startRendering();
  };

  const renderOther = async (): Promise<AudioBuffer> => {
    const ctx = new OfflineAudioContext(2, frames, sampleRate);
    for (let bar = 0; bar < 8; bar++) {
      const triad = chordTriads[bar % 4];
      const barStart = bar * 4 * beatDur;
      const barLen = 4 * beatDur;

      triad.forEach((freq, idx) => {
        const osc = ctx.createOscillator();
        const lp = ctx.createBiquadFilter();
        const g = ctx.createGain();
        const pan = ctx.createStereoPanner();
        osc.type = "triangle";
        osc.frequency.setValueAtTime(freq, barStart);
        lp.type = "lowpass";
        lp.frequency.value = 1600;
        pan.pan.value = idx === 0 ? -0.45 : idx === 2 ? 0.45 : 0;

        g.gain.setValueAtTime(0.001, barStart);
        g.gain.linearRampToValueAtTime(0.14, barStart + 0.35);
        g.gain.setValueAtTime(0.12, barStart + barLen - 0.3);
        g.gain.linearRampToValueAtTime(0.001, barStart + barLen);

        osc.connect(lp);
        lp.connect(g);
        g.connect(pan);
        pan.connect(ctx.destination);
        osc.start(barStart);
        osc.stop(barStart + barLen + 0.05);
      });

      for (let step = 0; step < 8; step++) {
        const t = barStart + step * (beatDur / 2);
        const freq = triad[step % 3] * 2;
        const osc = ctx.createOscillator();
        const g = ctx.createGain();
        const pan = ctx.createStereoPanner();
        osc.type = "sine";
        osc.frequency.setValueAtTime(freq, t);
        pan.pan.value = step % 2 === 0 ? -0.35 : 0.35;
        g.gain.setValueAtTime(0.13, t);
        g.gain.exponentialRampToValueAtTime(0.001, t + 0.22);
        osc.connect(g);
        g.connect(pan);
        pan.connect(ctx.destination);
        osc.start(t);
        osc.stop(t + 0.24);
      }
    }
    return ctx.startRendering();
  };

  const renderVocals = async (): Promise<AudioBuffer> => {
    const ctx = new OfflineAudioContext(2, frames, sampleRate);
    const phrase: Array<[number, number, number]> = [
      [0.5, 1.0, 523.25],
      [1.5, 0.75, 587.33],
      [2.25, 1.5, 659.25],
      [4.5, 1.0, 659.25],
      [5.5, 0.75, 587.33],
      [6.25, 1.5, 523.25],
      [8.5, 1.0, 587.33],
      [9.5, 1.0, 659.25],
      [10.5, 1.5, 783.99],
      [12.5, 1.0, 659.25],
      [13.5, 1.75, 587.33],
    ];
    const allNotes = [
      ...phrase,
      ...phrase.map(([b, d, f]): [number, number, number] => [b + 16, d, f]),
    ];

    for (const [bStart, bDur, freq] of allNotes) {
      const t = bStart * beatDur;
      const dur = bDur * beatDur;

      const osc = ctx.createOscillator();
      const lfo = ctx.createOscillator();
      const lfoGain = ctx.createGain();
      const formant = ctx.createBiquadFilter();
      const g = ctx.createGain();

      osc.type = "sawtooth";
      osc.frequency.setValueAtTime(freq, t);

      lfo.frequency.value = 5.4;
      lfoGain.gain.value = 5.5;
      lfo.connect(lfoGain);
      lfoGain.connect(osc.frequency);

      formant.type = "bandpass";
      formant.frequency.setValueAtTime(1150, t);
      formant.Q.value = 2.4;

      g.gain.setValueAtTime(0.001, t);
      g.gain.linearRampToValueAtTime(0.32, t + 0.06);
      g.gain.setValueAtTime(0.28, t + Math.max(0.08, dur - 0.1));
      g.gain.exponentialRampToValueAtTime(0.001, t + dur);

      osc.connect(formant);
      formant.connect(g);
      g.connect(ctx.destination);

      osc.start(t);
      lfo.start(t);
      osc.stop(t + dur + 0.02);
      lfo.stop(t + dur + 0.02);
    }

    return ctx.startRendering();
  };

  const [vocalsBuf, drumsBuf, bassBuf, otherBuf] = await Promise.all([
    renderVocals(),
    renderDrums(),
    renderBass(),
    renderOther(),
  ]);

  const makeTrack = (key: StemKey, buffer: AudioBuffer): StemTrack => {
    const preset = STEM_PRESETS[key];
    return {
      key,
      label: preset.label,
      subtitle: preset.subtitle,
      color: preset.color,
      downloadName: preset.downloadName,
      buffer,
      peaks: extractPeaks(buffer, 640),
      volume: 0.92,
      pan: 0,
      muted: false,
      solo: false,
    };
  };

  return [
    makeTrack("vocals", vocalsBuf),
    makeTrack("drums", drumsBuf),
    makeTrack("bass", bassBuf),
    makeTrack("other", otherBuf),
  ];
}

export class StudioAudioEngine {
  private ctx: AudioContext | null = null;
  private bassFilter: BiquadFilterNode | null = null;
  private midFilter: BiquadFilterNode | null = null;
  private trebleFilter: BiquadFilterNode | null = null;
  private dryGain: GainNode | null = null;
  private wetGain: GainNode | null = null;
  private convolver: ConvolverNode | null = null;
  private compressor: DynamicsCompressorNode | null = null;
  private masterGain: GainNode | null = null;
  private analyser: AnalyserNode | null = null;
  private splitter: ChannelSplitterNode | null = null;
  private analyserL: AnalyserNode | null = null;
  private analyserR: AnalyserNode | null = null;

  private activeNodes: Map<
    StemKey,
    {
      source: AudioBufferSourceNode;
      gain: GainNode;
      clipGate: GainNode;
      panner: StereoPannerNode;
      analyser: AnalyserNode;
    }
  > = new Map();

  private centerCancelledCache: WeakMap<AudioBuffer, AudioBuffer> = new WeakMap();

  private isPlaying = false;
  private startCtxTime = 0;
  private startOffset = 0;
  private duration = 0;
  private speed = 1;
  private pitchSemitones = 0;
  private loopEnabled = false;
  private loopStart = 0;
  private loopEnd = 0;

  private metronomeEnabled = false;
  private metronomeBpm = 118;
  private lastBeatIndex = -1;

  private tracks: StemTrack[] = [];
  private eq: EqSettings = { bass: 0, mid: 0, treble: 0 };
  private fx: StudioFxSettings = {
    reverbWet: 0,
    limiterEnabled: true,
    karaokeCenterCut: false,
  };
  private fxBypass = false;

  public ensureContext(): AudioContext {
    if (!this.ctx) {
      const AudioCtx =
        window.AudioContext ||
        (window as unknown as { webkitAudioContext: typeof AudioContext }).webkitAudioContext;
      this.ctx = new AudioCtx();

      this.bassFilter = this.ctx.createBiquadFilter();
      this.bassFilter.type = "lowshelf";
      this.bassFilter.frequency.value = 120;
      this.bassFilter.gain.value = this.eq.bass;

      this.midFilter = this.ctx.createBiquadFilter();
      this.midFilter.type = "peaking";
      this.midFilter.frequency.value = 1000;
      this.midFilter.Q.value = 1.0;
      this.midFilter.gain.value = this.eq.mid;

      this.trebleFilter = this.ctx.createBiquadFilter();
      this.trebleFilter.type = "highshelf";
      this.trebleFilter.frequency.value = 8000;
      this.trebleFilter.gain.value = this.eq.treble;

      this.dryGain = this.ctx.createGain();
      this.dryGain.gain.value = 1 - this.fx.reverbWet * 0.4;

      this.wetGain = this.ctx.createGain();
      this.wetGain.gain.value = this.fx.reverbWet;

      this.convolver = this.ctx.createConvolver();
      this.convolver.buffer = createReverbImpulse(this.ctx, 1.9, 2.5);

      this.compressor = this.ctx.createDynamicsCompressor();
      this.applyLimiterParams();

      this.masterGain = this.ctx.createGain();
      this.masterGain.gain.value = 0.95;

      this.analyser = this.ctx.createAnalyser();
      this.analyser.fftSize = 256;
      this.analyser.smoothingTimeConstant = 0.78;

      this.splitter = this.ctx.createChannelSplitter(2);
      this.analyserL = this.ctx.createAnalyser();
      this.analyserR = this.ctx.createAnalyser();
      this.analyserL.fftSize = 256;
      this.analyserR.fftSize = 256;

      this.bassFilter.connect(this.midFilter);
      this.midFilter.connect(this.trebleFilter);

      this.trebleFilter.connect(this.dryGain);
      this.trebleFilter.connect(this.convolver);
      this.convolver.connect(this.wetGain);

      this.dryGain.connect(this.compressor);
      this.wetGain.connect(this.compressor);
      this.compressor.connect(this.masterGain);

      this.masterGain.connect(this.analyser);
      this.analyser.connect(this.ctx.destination);

      this.masterGain.connect(this.splitter);
      this.splitter.connect(this.analyserL, 0);
      this.splitter.connect(this.analyserR, 1);
    }
    return this.ctx;
  }

  private applyLimiterParams() {
    if (!this.ctx || !this.compressor) return;
    const now = this.ctx.currentTime;
    const active = !this.fxBypass && this.fx.limiterEnabled;
    this.compressor.threshold.setTargetAtTime(active ? -14 : 0, now, 0.02);
    this.compressor.knee.setTargetAtTime(active ? 12 : 0, now, 0.02);
    this.compressor.ratio.setTargetAtTime(active ? 6 : 1, now, 0.02);
    this.compressor.attack.setTargetAtTime(0.005, now, 0.02);
    this.compressor.release.setTargetAtTime(0.12, now, 0.02);
  }

  public async decodeArrayBuffer(data: ArrayBuffer): Promise<AudioBuffer> {
    const ctx = this.ensureContext();
    return ctx.decodeAudioData(data.slice(0));
  }

  public setTracks(tracks: StemTrack[]) {
    this.stopSources();
    this.isPlaying = false;
    this.tracks = tracks;
    this.startOffset = 0;
    this.lastBeatIndex = -1;
    this.duration = tracks.reduce((max, t) => Math.max(max, t.buffer.duration), 0);
    this.loopStart = 0;
    this.loopEnd = this.duration;
  }

  public updateTrackMixer(tracks: StemTrack[]) {
    this.tracks = tracks;
    const anySolo = tracks.some((t) => t.solo);
    const ctx = this.ctx;
    if (!ctx) return;

    const nowSongPos = this.isPlaying ? this.getCurrentTime() : this.startOffset;
    const rate = this.getEffectiveRate();

    for (const track of tracks) {
      const node = this.activeNodes.get(track.key);
      if (!node) continue;
      const audible = anySolo ? track.solo : !track.muted;
      node.gain.gain.setTargetAtTime(audible ? track.volume : 0, ctx.currentTime, 0.015);
      node.panner.pan.setTargetAtTime(track.pan, ctx.currentTime, 0.015);
      if (this.isPlaying) {
        scheduleTrackGateEnvelope(
          node.clipGate.gain,
          track,
          this.duration,
          nowSongPos,
          ctx.currentTime,
          rate
        );
      }
    }
  }

  public setEq(eq: EqSettings) {
    this.eq = eq;
    if (!this.ctx || !this.bassFilter || !this.midFilter || !this.trebleFilter) return;
    const now = this.ctx.currentTime;
    this.bassFilter.gain.setTargetAtTime(this.fxBypass ? 0 : eq.bass, now, 0.02);
    this.midFilter.gain.setTargetAtTime(this.fxBypass ? 0 : eq.mid, now, 0.02);
    this.trebleFilter.gain.setTargetAtTime(this.fxBypass ? 0 : eq.treble, now, 0.02);
  }

  public setFx(fx: StudioFxSettings) {
    const centerCutChanged = fx.karaokeCenterCut !== this.fx.karaokeCenterCut;
    this.fx = fx;
    if (this.ctx && this.dryGain && this.wetGain) {
      const now = this.ctx.currentTime;
      const wet = this.fxBypass ? 0 : fx.reverbWet;
      this.dryGain.gain.setTargetAtTime(1 - wet * 0.4, now, 0.02);
      this.wetGain.gain.setTargetAtTime(wet, now, 0.02);
      this.applyLimiterParams();
    }
    if (centerCutChanged && !this.fxBypass && this.isPlaying) {
      this.play(this.getCurrentTime());
    }
  }

  public setFxBypass(bypass: boolean) {
    if (this.fxBypass === bypass) return;
    const currentPos = this.getCurrentTime();
    this.fxBypass = bypass;
    if (this.ctx && this.bassFilter && this.midFilter && this.trebleFilter) {
      const now = this.ctx.currentTime;
      this.bassFilter.gain.setTargetAtTime(bypass ? 0 : this.eq.bass, now, 0.02);
      this.midFilter.gain.setTargetAtTime(bypass ? 0 : this.eq.mid, now, 0.02);
      this.trebleFilter.gain.setTargetAtTime(bypass ? 0 : this.eq.treble, now, 0.02);
    }
    if (this.ctx && this.dryGain && this.wetGain) {
      const now = this.ctx.currentTime;
      const wet = bypass ? 0 : this.fx.reverbWet;
      this.dryGain.gain.setTargetAtTime(1 - wet * 0.4, now, 0.02);
      this.wetGain.gain.setTargetAtTime(wet, now, 0.02);
      this.applyLimiterParams();
    }
    const needsRateOrCutRestart =
      Math.abs(this.speed - 1) > 0.005 ||
      Math.abs(this.pitchSemitones) > 0.05 ||
      this.fx.karaokeCenterCut;
    if (this.isPlaying && needsRateOrCutRestart) {
      this.play(currentPos);
    }
  }

  public setMetronome(enabled: boolean, bpm: number) {
    this.metronomeEnabled = enabled;
    this.metronomeBpm = Math.max(40, Math.min(220, bpm));
  }

  public setSpeedAndPitch(speed: number, pitchSemitones: number) {
    const currentPos = this.getCurrentTime();
    this.speed = speed;
    this.pitchSemitones = pitchSemitones;
    if (this.isPlaying) {
      this.play(currentPos);
    }
  }

  public setLoop(enabled: boolean, start: number, end: number) {
    this.loopEnabled = enabled;
    this.loopStart = Math.max(0, start);
    this.loopEnd = Math.min(this.duration, Math.max(start + 0.2, end));
  }

  public getEffectiveRate(): number {
    if (this.fxBypass) return 1;
    return Math.max(0.25, this.speed * Math.pow(2, this.pitchSemitones / 12));
  }

  private playClick(accent: boolean) {
    if (!this.ctx) return;
    const now = this.ctx.currentTime;
    const osc = this.ctx.createOscillator();
    const g = this.ctx.createGain();
    osc.type = "triangle";
    osc.frequency.setValueAtTime(accent ? 1320 : 880, now);
    g.gain.setValueAtTime(accent ? 0.28 : 0.16, now);
    g.gain.exponentialRampToValueAtTime(0.001, now + 0.045);
    osc.connect(g);
    g.connect(this.ctx.destination);
    osc.start(now);
    osc.stop(now + 0.05);
  }

  public unlock() {
    const ctx = this.ensureContext();
    if (ctx.state !== "running") {
      ctx.resume().catch(() => {});
    }
  }

  public async play(offsetSeconds?: number) {
    if (this.tracks.length === 0) return;
    const ctx = this.ensureContext();
    if (ctx.state !== "running") {
      await ctx.resume();
    }

    const pos =
      offsetSeconds !== undefined
        ? Math.max(0, Math.min(this.duration - 0.01, offsetSeconds))
        : this.startOffset >= this.duration - 0.05
        ? 0
        : this.startOffset;

    this.stopSources();

    const rate = this.getEffectiveRate();
    const anySolo = this.tracks.some((t) => t.solo);
    const startAt = ctx.currentTime + 0.02;

    for (const track of this.tracks) {
      const source = ctx.createBufferSource();
      let buf = track.buffer;
      if (!this.fxBypass && this.fx.karaokeCenterCut && track.key === "original") {
        let cached = this.centerCancelledCache.get(track.buffer);
        if (!cached) {
          cached = buildCenterCancelledBuffer(ctx, track.buffer);
          this.centerCancelledCache.set(track.buffer, cached);
        }
        buf = cached;
      }
      source.buffer = buf;
      source.playbackRate.value = rate;

      const gain = ctx.createGain();
      const audible = anySolo ? track.solo : !track.muted;
      gain.gain.value = audible ? track.volume : 0;

      const clipGate = ctx.createGain();
      scheduleTrackGateEnvelope(
        clipGate.gain,
        track,
        this.duration,
        pos,
        startAt,
        rate
      );

      const panner = ctx.createStereoPanner();
      panner.pan.value = track.pan;

      const stemAnalyser = ctx.createAnalyser();
      stemAnalyser.fftSize = 64;

      source.connect(gain);
      gain.connect(clipGate);
      clipGate.connect(stemAnalyser);
      stemAnalyser.connect(panner);
      if (this.bassFilter) {
        panner.connect(this.bassFilter);
      }

      if (pos < buf.duration) {
        source.start(startAt, pos);
      }

      this.activeNodes.set(track.key, {
        source,
        gain,
        clipGate,
        panner,
        analyser: stemAnalyser,
      });
    }

    this.startCtxTime = startAt;
    this.startOffset = pos;
    this.lastBeatIndex = Math.floor(pos / (60 / this.metronomeBpm)) - 1;
    this.isPlaying = true;
  }

  public pause() {
    if (!this.isPlaying) return;
    this.startOffset = this.getCurrentTime();
    this.stopSources();
    this.isPlaying = false;
  }

  public seek(time: number) {
    const clamped = Math.max(0, Math.min(this.duration, time));
    this.startOffset = clamped;
    this.lastBeatIndex = Math.floor(clamped / (60 / this.metronomeBpm)) - 1;
    if (this.isPlaying) {
      this.play(clamped);
    }
  }

  public getCurrentTime(): number {
    if (!this.isPlaying || !this.ctx) {
      return this.startOffset;
    }
    const elapsed = Math.max(0, this.ctx.currentTime - this.startCtxTime) * this.getEffectiveRate();
    const pos = this.startOffset + elapsed;

    // Trigger Smart Synced Metronome on beat crossings
    if (this.metronomeEnabled && this.metronomeBpm >= 40) {
      const beatDur = 60 / this.metronomeBpm;
      const beatIdx = Math.floor(pos / beatDur);
      if (beatIdx > this.lastBeatIndex && pos >= 0) {
        this.lastBeatIndex = beatIdx;
        this.playClick(beatIdx % 4 === 0);
      }
    }

    if (this.loopEnabled && this.loopEnd > this.loopStart + 0.2 && pos >= this.loopEnd) {
      this.play(this.loopStart);
      return this.loopStart;
    }

    if (pos >= this.duration) {
      this.stopSources();
      this.isPlaying = false;
      this.startOffset = 0;
      return 0;
    }
    return pos;
  }

  public getIsPlaying(): boolean {
    return this.isPlaying;
  }

  public getFrequencyData(): Uint8Array {
    if (!this.analyser) return new Uint8Array(64);
    const data = new Uint8Array(this.analyser.frequencyBinCount);
    this.analyser.getByteFrequencyData(data);
    return data;
  }

  public getTimeDomainData(): Uint8Array {
    if (!this.analyser) return new Uint8Array(128).fill(128);
    const data = new Uint8Array(this.analyser.fftSize);
    this.analyser.getByteTimeDomainData(data);
    return data;
  }

  public getStemLevels(): Partial<Record<StemKey, number>> {
    const out: Partial<Record<StemKey, number>> = {};
    if (!this.isPlaying) return out;
    const tmp = new Uint8Array(64);
    for (const [key, node] of this.activeNodes.entries()) {
      node.analyser.getByteTimeDomainData(tmp);
      let sum = 0;
      for (let i = 0; i < tmp.length; i++) {
        const v = (tmp[i] - 128) / 128;
        sum += v * v;
      }
      out[key] = Math.min(1, Math.sqrt(sum / tmp.length) * 3.1);
    }
    return out;
  }

  public getStereoLevels(): { left: number; right: number } {
    if (!this.analyserL || !this.analyserR || !this.isPlaying) {
      return { left: 0, right: 0 };
    }
    const bufL = new Uint8Array(this.analyserL.fftSize);
    const bufR = new Uint8Array(this.analyserR.fftSize);
    this.analyserL.getByteTimeDomainData(bufL);
    this.analyserR.getByteTimeDomainData(bufR);

    let sumL = 0;
    let sumR = 0;
    for (let i = 0; i < bufL.length; i++) {
      const vl = (bufL[i] - 128) / 128;
      const vr = (bufR[i] - 128) / 128;
      sumL += vl * vl;
      sumR += vr * vr;
    }
    return {
      left: Math.min(1, Math.sqrt(sumL / bufL.length) * 2.4),
      right: Math.min(1, Math.sqrt(sumR / bufR.length) * 2.4),
    };
  }

  private stopSources() {
    for (const { source } of this.activeNodes.values()) {
      try {
        source.stop();
        source.disconnect();
      } catch {
        // Already stopped
      }
    }
    this.activeNodes.clear();
  }

  public destroy() {
    this.stopSources();
    if (this.ctx) {
      this.ctx.close().catch(() => {});
      this.ctx = null;
    }
  }
}
