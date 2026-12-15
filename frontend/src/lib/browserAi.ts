import {
  extractPeaks,
  STEM_PRESETS,
  type StemKey,
  type StemTrack,
} from "@/lib/audioEngine";

const DB_NAME = "urainada_ai_models_v1";
const STORE_NAME = "models";
const MODEL_FP16 = {
  key: "htdemucs_fp16_v1",
  url: "https://huggingface.co/kreiners/htdemucs-fp16-web-onnx/resolve/main/htdemucs_fp16.onnx",
  sizeBytes: 91_721_923,
  sizeLabel: "~88 MB",
} as const;
const MODEL_FP32 = {
  key: "htdemucs_embedded_v1",
  url: "https://huggingface.co/timcsy/demucs-web-onnx/resolve/main/htdemucs_embedded.onnx",
  sizeBytes: 180_534_758,
  sizeLabel: "~172 MB",
} as const;
const MODEL_6S = {
  key: "htdemucs_6s_fp16w_v1",
  url: "https://huggingface.co/StemSplitio/htdemucs-6s-onnx/resolve/main/htdemucs_6s_fp16weights.onnx",
  sizeBytes: 136_428_532,
  sizeLabel: "~130 MB",
} as const;
const ORT_WASM_CDN = "https://cdn.jsdelivr.net/npm/onnxruntime-web@1.31.1/dist/";

type ModelSpec = typeof MODEL_FP16 | typeof MODEL_FP32 | typeof MODEL_6S;

export interface BrowserAiProgress {
  phase: "cache" | "download" | "init" | "resample" | "separate" | "done";
  percent: number; // 0..100
  message: string;
}

// Keep loaded ONNX InferenceSession in memory across splits in the same tab session (desktop)
let cachedSession: import("onnxruntime-web").InferenceSession | null = null;
let cachedSessionKind: "4s" | "6s" | null = null;
let cachedOrt: typeof import("onnxruntime-web") | null = null;
let cachedProviderLabel: string = "WASM";

export function isLowMemoryDevice(): boolean {
  if (typeof navigator === "undefined") return false;
  const uaMobile = /Android|iPhone|iPad|iPod|Mobile|Opera Mini|IEMobile/i.test(navigator.userAgent);
  const devMem = (navigator as Navigator & { deviceMemory?: number }).deviceMemory;
  return uaMobile || (typeof devMem === "number" && devMem <= 4);
}

async function releaseCachedSession(): Promise<void> {
  if (!cachedSession) return;
  const sess = cachedSession;
  cachedSession = null;
  cachedSessionKind = null;
  try {
    await sess.release();
  } catch {
    // ignore release errors
  }
}

function openModelDb(): Promise<IDBDatabase> {
  return new Promise((resolve, reject) => {
    const req = indexedDB.open(DB_NAME, 1);
    req.onupgradeneeded = () => {
      const db = req.result;
      if (!db.objectStoreNames.contains(STORE_NAME)) {
        db.createObjectStore(STORE_NAME);
      }
    };
    req.onsuccess = () => resolve(req.result);
    req.onerror = () => reject(req.error);
  });
}

async function getCachedModelBuffer(modelKey: string): Promise<ArrayBuffer | null> {
  try {
    const db = await openModelDb();
    return await new Promise((resolve, reject) => {
      const tx = db.transaction(STORE_NAME, "readonly");
      const req = tx.objectStore(STORE_NAME).get(modelKey);
      req.onsuccess = () => {
        const res = req.result;
        resolve(res instanceof ArrayBuffer ? res : null);
      };
      req.onerror = () => reject(req.error);
    });
  } catch {
    return null;
  }
}

async function saveModelBufferToCache(modelKey: string, buffer: ArrayBuffer): Promise<void> {
  try {
    const db = await openModelDb();
    await new Promise<void>((resolve, reject) => {
      const tx = db.transaction(STORE_NAME, "readwrite");
      const store = tx.objectStore(STORE_NAME);
      // Remove alternate 4-stem variant when saving 4-stem, while keeping optional 6-stem cache independent
      if (modelKey === MODEL_FP16.key) {
        store.delete(MODEL_FP32.key);
      } else if (modelKey === MODEL_FP32.key) {
        store.delete(MODEL_FP16.key);
      }
      store.put(buffer, modelKey);
      tx.oncomplete = () => resolve();
      tx.onerror = () => reject(tx.error);
    });
  } catch {
    // Ignore storage quota errors cleanly
  }
}

export async function detectWebGpuCapabilities(): Promise<{
  hasWebGpu: boolean;
  hasShaderF16: boolean;
}> {
  if (typeof navigator === "undefined") {
    return { hasWebGpu: false, hasShaderF16: false };
  }
  const nav = navigator as Navigator & {
    gpu?: {
      requestAdapter: () => Promise<{ features?: { has: (f: string) => boolean } } | null>;
    };
  };
  if (!nav.gpu) return { hasWebGpu: false, hasShaderF16: false };
  try {
    const adapter = await nav.gpu.requestAdapter();
    if (!adapter) return { hasWebGpu: false, hasShaderF16: false };
    const hasShaderF16 = Boolean(adapter.features && adapter.features.has("shader-f16"));
    return { hasWebGpu: true, hasShaderF16 };
  } catch {
    return { hasWebGpu: false, hasShaderF16: false };
  }
}

export interface BrowserModelInfo {
  variant: "fp16" | "fp32";
  sizeLabel: string;
  cached: boolean;
  cached6s: boolean;
}

export async function getBrowserModelInfo(): Promise<BrowserModelInfo> {
  const { hasWebGpu, hasShaderF16 } = await detectWebGpuCapabilities();
  const preferred: ModelSpec = hasWebGpu && hasShaderF16 ? MODEL_FP16 : MODEL_FP32;
  const [cached, cached6s] = await Promise.all([
    isModelKeyCached(preferred.key),
    isModelKeyCached(MODEL_6S.key),
  ]);
  return {
    variant: preferred.key === MODEL_FP16.key ? "fp16" : "fp32",
    sizeLabel: preferred.sizeLabel,
    cached,
    cached6s,
  };
}

async function isModelKeyCached(modelKey: string): Promise<boolean> {
  if (typeof indexedDB === "undefined") return false;
  try {
    const db = await openModelDb();
    return await new Promise((resolve) => {
      const tx = db.transaction(STORE_NAME, "readonly");
      const req = tx.objectStore(STORE_NAME).count(modelKey);
      req.onsuccess = () => resolve(req.result > 0);
      req.onerror = () => resolve(false);
    });
  } catch {
    return false;
  }
}

export async function isBrowserModelCached(): Promise<boolean> {
  const info = await getBrowserModelInfo();
  return info.cached;
}

export async function clearBrowserModelCache(): Promise<void> {
  await releaseCachedSession();
  if (typeof indexedDB === "undefined") return;
  try {
    const db = await openModelDb();
    await new Promise<void>((resolve) => {
      const tx = db.transaction(STORE_NAME, "readwrite");
      const store = tx.objectStore(STORE_NAME);
      store.delete(MODEL_FP16.key);
      store.delete(MODEL_FP32.key);
      store.delete(MODEL_6S.key);
      tx.oncomplete = () => resolve();
      tx.onerror = () => resolve();
    });
  } catch {
    // ignore
  }
}

async function downloadModelWithProgress(
  spec: ModelSpec,
  onProgress: (p: BrowserAiProgress) => void
): Promise<ArrayBuffer> {
  onProgress({
    phase: "download",
    percent: 2,
    message: `Langkah 1/3 · Mengunduh model AI (sekali saja, ${spec.sizeLabel})...`,
  });

  const res = await fetch(spec.url, { mode: "cors" });
  if (!res.ok) {
    throw new Error(`Gagal mengunduh model AI (HTTP ${res.status}). Periksa koneksi internet.`);
  }

  const contentLength = res.headers.get("Content-Length");
  const exactTotal = contentLength ? parseInt(contentLength, 10) : 0;
  const total = exactTotal > 0 ? exactTotal : spec.sizeBytes;

  if (!res.body) {
    const buf = await res.arrayBuffer();
    await saveModelBufferToCache(spec.key, buf);
    onProgress({ phase: "download", percent: 55, message: "Langkah 1/3 · Model AI selesai diunduh." });
    return buf;
  }

  const reader = res.body.getReader();
  // Pre-allocate single buffer when Content-Length is known to avoid 2x RAM spike during concat
  let directBuf: Uint8Array | null = exactTotal > 0 ? new Uint8Array(exactTotal) : null;
  const fallbackChunks: Uint8Array[] = [];
  let loaded = 0;
  let lastReport = 0;

  while (true) {
    const { done, value } = await reader.read();
    if (done) break;
    if (value) {
      if (directBuf) {
        if (loaded + value.length <= directBuf.length) {
          directBuf.set(value, loaded);
        } else {
          // Unexpectedly larger than Content-Length -> switch safely to chunk list
          fallbackChunks.push(directBuf.subarray(0, loaded), value);
          directBuf = null;
        }
      } else {
        fallbackChunks.push(value);
      }
      loaded += value.length;
      const now = performance.now();
      if (now - lastReport > 120 || loaded >= total) {
        lastReport = now;
        const dlRatio = Math.min(1, loaded / total);
        const uiPct = Math.min(54, Math.max(2, Math.round(dlRatio * 54)));
        const loadedMb = (loaded / (1024 * 1024)).toFixed(1);
        const totalMb = (total / (1024 * 1024)).toFixed(1);
        onProgress({
          phase: "download",
          percent: uiPct,
          message: `Langkah 1/3 · Mengunduh model AI (sekali saja): ${loadedMb} / ${totalMb} MB`,
        });
      }
    }
  }

  let finalBytes: Uint8Array;
  if (directBuf) {
    finalBytes = loaded === directBuf.length ? directBuf : directBuf.slice(0, loaded);
  } else {
    finalBytes = new Uint8Array(loaded);
    let offset = 0;
    for (const chunk of fallbackChunks) {
      finalBytes.set(chunk, offset);
      offset += chunk.length;
    }
    fallbackChunks.length = 0;
  }

  onProgress({
    phase: "download",
    percent: 56,
    message: "Langkah 1/3 · Menyimpan model AI ke cache browser...",
  });

  const finalBuffer = finalBytes.buffer as ArrayBuffer;
  await saveModelBufferToCache(spec.key, finalBuffer);
  return finalBuffer;
}

async function resampleToStereo44100(
  src: AudioBuffer
): Promise<{ left: Float32Array; right: Float32Array }> {
  const targetRate = 44100;
  if (src.sampleRate === targetRate && src.numberOfChannels >= 2) {
    return {
      left: new Float32Array(src.getChannelData(0)),
      right: new Float32Array(src.getChannelData(1)),
    };
  }

  const targetFrames = Math.ceil(src.duration * targetRate);
  const offline = new OfflineAudioContext(2, targetFrames, targetRate);
  const source = offline.createBufferSource();
  source.buffer = src;
  source.connect(offline.destination);
  source.start(0);
  const rendered = await offline.startRendering();

  return {
    left: new Float32Array(rendered.getChannelData(0)),
    right: new Float32Array(rendered.getChannelData(1)),
  };
}

function buildAudioBuffer(
  ctx: AudioContext,
  left: Float32Array,
  right: Float32Array,
  sampleRate = 44100
): AudioBuffer {
  const buf = ctx.createBuffer(2, left.length, sampleRate);
  buf.getChannelData(0).set(left);
  buf.getChannelData(1).set(right);
  return buf;
}

export interface BrowserSeparationResult {
  tracks: StemTrack[];
  tracks2: StemTrack[] | null;
  tracks4: StemTrack[] | null;
  tracks6: StemTrack[] | null;
  provider: string;
  lowMemory: boolean;
}

interface ZeroLeakSeparated {
  vocals: { left: Float32Array; right: Float32Array };
  instrumental?: { left: Float32Array; right: Float32Array };
  drums?: { left: Float32Array; right: Float32Array };
  bass?: { left: Float32Array; right: Float32Array };
  guitar?: { left: Float32Array; right: Float32Array };
  piano?: { left: Float32Array; right: Float32Array };
  other?: { left: Float32Array; right: Float32Array };
}

/**
 * Custom zero-leak segment inference loop replacing demucs-web's DemucsProcessor.separate().
 * Fixes the ~69 MB/segment (~2 GB/song) undisposed ort.Tensor memory leak, avoids allocating
 * 4 full-song buffers in mobile 2-stem mode, eliminates per-segment intermediate array copies,
 * and yields cleanly between segments so V8/WebGPU GC reclaims temporary buffers on Android.
 */
async function runZeroLeakSeparate(
  ort: typeof import("onnxruntime-web"),
  session: import("onnxruntime-web").InferenceSession,
  leftChannel: Float32Array,
  rightChannel: Float32Array,
  collapseToTwoStems: boolean,
  lowMem: boolean,
  onSegmentProgress: (current: number, total: number) => void
): Promise<ZeroLeakSeparated> {
  const { CONSTANTS, prepareModelInput, standaloneMask, standaloneIspec } = await import(
    "demucs-web"
  );
  const { TRAINING_SAMPLES, MODEL_SPEC_BINS, MODEL_SPEC_FRAMES, SEGMENT_OVERLAP } = CONSTANTS;

  const totalSamples = leftChannel.length;
  const stride = Math.floor(TRAINING_SAMPLES * (1 - SEGMENT_OVERLAP));
  const numSegments = Math.max(1, Math.ceil(Math.max(0, totalSamples - TRAINING_SAMPLES) / stride) + 1);

  // Allocate ONLY 2 stereo buffers (vocals + instrumental) when collapseToTwoStems is true!
  const outCount = collapseToTwoStems ? 2 : 4;
  const outputs = Array.from({ length: outCount }, () => ({
    left: new Float32Array(totalSamples),
    right: new Float32Array(totalSamples),
  }));
  const weights = new Float32Array(totalSamples);

  // Reuse a single pair of segment buffers across all segments
  const segLeft = new Float32Array(TRAINING_SAMPLES);
  const segRight = new Float32Array(TRAINING_SAMPLES);
  const overlapWindow = new Float32Array(TRAINING_SAMPLES);

  let segmentIdx = 0;

  for (let start = 0; start < totalSamples; start += stride) {
    const end = Math.min(start + TRAINING_SAMPLES, totalSamples);
    const segmentLength = end - start;

    segLeft.fill(0);
    segRight.fill(0);
    segLeft.set(leftChannel.subarray(start, end), 0);
    segRight.set(rightChannel.subarray(start, end), 0);

    const input = prepareModelInput(segLeft, segRight);

    let waveformTensor: import("onnxruntime-web").Tensor | null = null;
    let magSpecTensor: import("onnxruntime-web").Tensor | null = null;
    let inferResults: Record<string, import("onnxruntime-web").Tensor> | null = null;

    try {
      waveformTensor = new ort.Tensor("float32", input.waveform, [1, 2, TRAINING_SAMPLES]);
      magSpecTensor = new ort.Tensor("float32", input.magSpec, [
        1,
        4,
        MODEL_SPEC_BINS,
        MODEL_SPEC_FRAMES,
      ]);

      const feeds: Record<string, import("onnxruntime-web").Tensor> = {};
      feeds[session.inputNames[0]] = waveformTensor;
      if (session.inputNames.length > 1) {
        feeds[session.inputNames[1]] = magSpecTensor;
      }

      inferResults = await session.run(feeds);

      // Immediately release input GPU/WASM tensors once session.run completes
      waveformTensor.dispose();
      waveformTensor = null;
      magSpecTensor.dispose();
      magSpecTensor = null;

      let timeData: Float32Array | null = null;
      let timeShape: readonly number[] | null = null;
      let freqData: Float32Array | null = null;

      for (const name of session.outputNames) {
        const tensor = inferResults[name];
        if (!tensor) continue;
        if (tensor.dims.length === 4 && tensor.dims[2] === 2) {
          timeData = tensor.data as Float32Array;
          timeShape = tensor.dims;
        } else if (tensor.dims.length === 5 && tensor.dims[2] === 4) {
          freqData = tensor.data as Float32Array;
        }
      }

      if (!timeData || !timeShape) {
        throw new Error("Tensor keluaran audio tidak ditemukan.");
      }

      const numTracks = timeShape[1]; // 4: 0=drums, 1=bass, 2=other, 3=vocals
      const numChannels = timeShape[2];
      const samples = timeShape[3];

      const halfStride = stride * 0.5;
      for (let i = 0; i < segmentLength; i++) {
        const fadeIn = Math.min(i / halfStride, 1);
        const fadeOut = Math.min((segmentLength - i) / halfStride, 1);
        overlapWindow[i] = Math.min(fadeIn, fadeOut);
      }

      const trackSpecs = freqData ? standaloneMask(freqData) : null;

      // Process and accumulate 1 track at a time (avoids holding all 4 iSTFT outputs simultaneously)
      for (let t = 0; t < numTracks; t++) {
        const freqOut = trackSpecs ? standaloneIspec(trackSpecs[t], TRAINING_SAMPLES) : null;
        if (trackSpecs) {
          // Allow GC of this track's spectrogram immediately after iSTFT
          (trackSpecs as unknown as Array<unknown>)[t] = null;
        }

        // Map Demucs track index (0=drums, 1=bass, 2=other, 3=vocals) into output slot
        const outSlot = collapseToTwoStems ? (t === 3 ? 0 : 1) : t;
        const dstL = outputs[outSlot].left;
        const dstR = outputs[outSlot].right;
        const baseL = t * numChannels * samples;
        const baseR = baseL + samples;

        if (freqOut) {
          const fL = freqOut.left;
          const fR = freqOut.right;
          for (let i = 0; i < segmentLength && start + i < totalSamples; i++) {
            const w = overlapWindow[i];
            dstL[start + i] += (timeData[baseL + i] + (fL[i] || 0)) * w;
            dstR[start + i] += (timeData[baseR + i] + (fR[i] || 0)) * w;
          }
        } else {
          for (let i = 0; i < segmentLength && start + i < totalSamples; i++) {
            const w = overlapWindow[i];
            dstL[start + i] += timeData[baseL + i] * w;
            dstR[start + i] += timeData[baseR + i] * w;
          }
        }
      }

      for (let i = 0; i < segmentLength && start + i < totalSamples; i++) {
        weights[start + i] += overlapWindow[i];
      }
    } finally {
      // CRITICAL: Dispose EVERY input and output ONNX tensor on every single segment!
      try {
        waveformTensor?.dispose();
      } catch {
        // ignore
      }
      try {
        magSpecTensor?.dispose();
      } catch {
        // ignore
      }
      if (inferResults) {
        for (const key of Object.keys(inferResults)) {
          try {
            inferResults[key]?.dispose();
          } catch {
            // ignore
          }
        }
        inferResults = null;
      }
    }

    segmentIdx++;
    onSegmentProgress(segmentIdx, numSegments);

    // Yield cleanly so UI paints progress & V8/WebGPU GC reclaims segment buffers
    await new Promise((r) => setTimeout(r, lowMem ? 25 : 4));
  }

  for (let s = 0; s < outCount; s++) {
    const outL = outputs[s].left;
    const outR = outputs[s].right;
    for (let i = 0; i < totalSamples; i++) {
      const w = weights[i];
      if (w > 0) {
        outL[i] = Math.max(-1, Math.min(1, outL[i] / w));
        outR[i] = Math.max(-1, Math.min(1, outR[i] / w));
      }
    }
  }

  if (collapseToTwoStems) {
    return {
      vocals: outputs[0],
      instrumental: outputs[1],
    };
  }

  return {
    drums: outputs[0],
    bass: outputs[1],
    other: outputs[2],
    vocals: outputs[3],
  };
}

/**
 * Zero-leak 6-stem inference loop for StemSplitio/htdemucs-6s-onnx (embedded STFT/iSTFT).
 * Input: mix [1, 2, 343980] float32 -> Output: stems [1, 6, 2, 343980] float32
 * Stem order: 0=drums, 1=bass, 2=other, 3=vocals, 4=guitar, 5=piano.
 */
async function runZeroLeakSeparate6s(
  ort: typeof import("onnxruntime-web"),
  session: import("onnxruntime-web").InferenceSession,
  leftChannel: Float32Array,
  rightChannel: Float32Array,
  lowMem: boolean,
  onSegmentProgress: (current: number, total: number) => void
): Promise<ZeroLeakSeparated> {
  const N_SAMPLES = 343980; // 7.8s @ 44.1kHz
  const overlap = Math.floor(N_SAMPLES / 4);
  const stride = N_SAMPLES - overlap;
  const totalSamples = leftChannel.length;
  const numSegments = Math.max(1, Math.ceil(Math.max(0, totalSamples - N_SAMPLES) / stride) + 1);

  const outputs = Array.from({ length: 6 }, () => ({
    left: new Float32Array(totalSamples),
    right: new Float32Array(totalSamples),
  }));
  const weights = new Float32Array(totalSamples);

  // Linear fade-in / fade-out window matching official htdemucs_6s infer.py
  const window = new Float32Array(N_SAMPLES);
  window.fill(1);
  for (let i = 0; i < overlap; i++) {
    const fade = i / Math.max(1, overlap - 1);
    window[i] = fade;
    window[N_SAMPLES - 1 - i] = fade;
  }

  const chunkFlat = new Float32Array(2 * N_SAMPLES);
  const inputName = session.inputNames[0];
  const outputName = session.outputNames[0];

  let segmentIdx = 0;
  for (let start = 0; start < totalSamples; start += stride) {
    const end = Math.min(start + N_SAMPLES, totalSamples);
    const clen = end - start;

    chunkFlat.fill(0);
    chunkFlat.set(leftChannel.subarray(start, end), 0);
    chunkFlat.set(rightChannel.subarray(start, end), N_SAMPLES);

    let mixTensor: import("onnxruntime-web").Tensor | null = null;
    let inferResults: Record<string, import("onnxruntime-web").Tensor> | null = null;

    try {
      mixTensor = new ort.Tensor("float32", chunkFlat, [1, 2, N_SAMPLES]);
      inferResults = await session.run({ [inputName]: mixTensor });
      mixTensor.dispose();
      mixTensor = null;

      const stemsTensor = inferResults[outputName];
      if (!stemsTensor) {
        throw new Error("Tensor keluaran 6-track tidak ditemukan.");
      }
      const data = stemsTensor.data as Float32Array;
      const stemStride = 2 * N_SAMPLES;

      for (let s = 0; s < 6; s++) {
        const dstL = outputs[s].left;
        const dstR = outputs[s].right;
        const baseL = s * stemStride;
        const baseR = baseL + N_SAMPLES;
        for (let i = 0; i < clen; i++) {
          const w = window[i];
          dstL[start + i] += data[baseL + i] * w;
          dstR[start + i] += data[baseR + i] * w;
        }
      }

      for (let i = 0; i < clen; i++) {
        weights[start + i] += window[i];
      }
    } finally {
      try {
        mixTensor?.dispose();
      } catch {
        // ignore
      }
      if (inferResults) {
        for (const key of Object.keys(inferResults)) {
          try {
            inferResults[key]?.dispose();
          } catch {
            // ignore
          }
        }
        inferResults = null;
      }
    }

    segmentIdx++;
    onSegmentProgress(segmentIdx, numSegments);
    await new Promise((r) => setTimeout(r, lowMem ? 25 : 4));
  }

  for (let s = 0; s < 6; s++) {
    const outL = outputs[s].left;
    const outR = outputs[s].right;
    for (let i = 0; i < totalSamples; i++) {
      const w = weights[i];
      if (w > 1e-8) {
        outL[i] = Math.max(-1, Math.min(1, outL[i] / w));
        outR[i] = Math.max(-1, Math.min(1, outR[i] / w));
      }
    }
  }

  return {
    drums: outputs[0],
    bass: outputs[1],
    other: outputs[2],
    vocals: outputs[3],
    guitar: outputs[4],
    piano: outputs[5],
  };
}

export async function separateInBrowserWithDemucs(
  audioCtx: AudioContext,
  sourceBuffer: AudioBuffer,
  mode: "2stems" | "4stems" | "6stems",
  onProgress: (p: BrowserAiProgress) => void
): Promise<BrowserSeparationResult> {
  const lowMem = isLowMemoryDevice();
  const want6s = mode === "6stems";
  const desiredKind: "4s" | "6s" = want6s ? "6s" : "4s";
  let baseSepPct = 15;

  // Release cached session if switching between 4-stem and 6-stem ONNX models
  if (cachedSession && cachedSessionKind !== desiredKind) {
    await releaseCachedSession();
  }

  // 1. Load & initialize ONNX InferenceSession
  if (!cachedSession || !cachedOrt) {
    onProgress({
      phase: "cache",
      percent: 2,
      message: want6s
        ? "Memeriksa cache model 6 Track (Gitar & Piano)..."
        : "Memeriksa dukungan GPU & cache model AI...",
    });

    const isSecure = typeof self !== "undefined" && Boolean(self.isSecureContext);
    const { hasWebGpu, hasShaderF16 } = await detectWebGpuCapabilities();
    const isIsolated = typeof self !== "undefined" && Boolean(self.crossOriginIsolated);
    const useFp16 = !want6s && hasWebGpu && hasShaderF16;
    const primarySpec: ModelSpec = want6s ? MODEL_6S : useFp16 ? MODEL_FP16 : MODEL_FP32;

    let modelBuffer: ArrayBuffer | null = await getCachedModelBuffer(primarySpec.key);
    if (!modelBuffer) {
      modelBuffer = await downloadModelWithProgress(primarySpec, onProgress);
      baseSepPct = 70;
    } else {
      baseSepPct = 20;
    }

    onProgress({
      phase: "init",
      percent: baseSepPct - 10,
      message: want6s
        ? "Langkah 2/3 · Memuat model 6 Track lokal (Gitar & Piano, sekitar 10-20 detik)..."
        : useFp16
        ? "Langkah 2/3 · Memuat runtime WebGPU FP16 hemat RAM (sekitar 3-10 detik)..."
        : hasWebGpu
        ? "Langkah 2/3 · Memuat runtime WebGPU & menyusun graf AI (sekitar 5-15 detik)..."
        : isSecure
        ? "Langkah 2/3 · Memuat runtime WASM & menyusun graf AI..."
        : "Langkah 2/3 · Mode HTTP tidak aman (WASM lambat) — buka HTTPS untuk WebGPU cepat...",
    });

    await new Promise((r) => setTimeout(r, 30));

    const ort = await import("onnxruntime-web");
    cachedOrt = ort;

    ort.env.wasm.wasmPaths = ORT_WASM_CDN;
    ort.env.wasm.numThreads =
      !lowMem && isIsolated
        ? Math.min(4, Math.max(1, navigator.hardwareConcurrency || 2))
        : 1;
    ort.env.wasm.simd = true;

    if (want6s) {
      // Verified flags for htdemucs_6s_fp16weights.onnx: disabled opt + memArena=false prevents WASM32 bad_alloc
      const opts6s: import("onnxruntime-web").InferenceSession.SessionOptions = {
        graphOptimizationLevel: "disabled",
        enableCpuMemArena: false,
        enableMemPattern: false,
      };
      try {
        if (hasWebGpu) {
          cachedProviderLabel = "WebGPU · 6 Track";
          cachedSession = await ort.InferenceSession.create(modelBuffer, {
            ...opts6s,
            executionProviders: ["webgpu", "wasm"],
          });
        } else {
          cachedProviderLabel = !lowMem && isIsolated ? "WASM Multi-Thread · 6 Track" : "WASM · 6 Track";
          cachedSession = await ort.InferenceSession.create(modelBuffer, {
            ...opts6s,
            executionProviders: ["wasm"],
          });
        }
        cachedSessionKind = "6s";
      } catch {
        // Fallback to pure WASM if WebGPU rejects any op in htdemucs_6s
        cachedProviderLabel = !lowMem && isIsolated ? "WASM Multi-Thread · 6 Track" : "WASM · 6 Track";
        cachedSession = await ort.InferenceSession.create(modelBuffer, {
          ...opts6s,
          executionProviders: ["wasm"],
        });
        cachedSessionKind = "6s";
      } finally {
        modelBuffer = null;
      }
    } else {
      const baseSessionFlags: import("onnxruntime-web").InferenceSession.SessionOptions = {
        graphOptimizationLevel: "basic",
        enableCpuMemArena: !lowMem,
        enableMemPattern: !lowMem,
      };

      const providers: import("onnxruntime-web").InferenceSession.ExecutionProviderConfig[] = useFp16
        ? ["webgpu"]
        : hasWebGpu
        ? ["webgpu", "wasm"]
        : ["wasm"];
      cachedProviderLabel = useFp16
        ? "WebGPU FP16"
        : hasWebGpu
        ? "WebGPU"
        : !lowMem && isIsolated
        ? "WASM Multi-Thread"
        : "WASM";

      try {
        cachedSession = await ort.InferenceSession.create(modelBuffer, {
          ...baseSessionFlags,
          executionProviders: providers,
        });
        cachedSessionKind = "4s";
      } catch {
        if (hasWebGpu) {
          modelBuffer = null;
          cachedProviderLabel = !lowMem && isIsolated ? "WASM Multi-Thread" : "WASM";
          let fp32Buffer: ArrayBuffer | null = await getCachedModelBuffer(MODEL_FP32.key);
          if (!fp32Buffer) {
            fp32Buffer = await downloadModelWithProgress(MODEL_FP32, onProgress);
          }
          try {
            cachedSession = await ort.InferenceSession.create(fp32Buffer, {
              ...baseSessionFlags,
              executionProviders: ["wasm"],
            });
            cachedSessionKind = "4s";
          } finally {
            fp32Buffer = null;
          }
        } else {
          throw new Error("Gagal menginisialisasi mesin AI ONNX di browser.");
        }
      } finally {
        modelBuffer = null;
      }
    }
  } else {
    baseSepPct = 10;
  }

  // 2. Resample to 44.1kHz stereo
  onProgress({
    phase: "resample",
    percent: baseSepPct,
    message: `Langkah 3/3 · Menyiapkan audio & mulai memisahkan (${cachedProviderLabel})...`,
  });
  await new Promise((r) => setTimeout(r, 20));
  let resampled: { left: Float32Array; right: Float32Array } | null =
    await resampleToStereo44100(sourceBuffer);

  // 3. Run zero-leak HTDemucs AI inference in browser
  const collapseToTwo = !want6s && lowMem && mode === "2stems";
  const onSeg = (currentSegment: number, totalSegments: number) => {
    const span = 99 - baseSepPct;
    const uiPct = Math.min(99, Math.round(baseSepPct + (currentSegment / totalSegments) * span));
    onProgress({
      phase: "separate",
      percent: uiPct,
      message: `Langkah 3/3 · Memisahkan audio (${cachedProviderLabel}) — bagian ${currentSegment}/${totalSegments}`,
    });
  };

  const separated = want6s
    ? await runZeroLeakSeparate6s(
        cachedOrt,
        cachedSession,
        resampled.left,
        resampled.right,
        lowMem,
        onSeg
      )
    : await runZeroLeakSeparate(
        cachedOrt,
        cachedSession,
        resampled.left,
        resampled.right,
        collapseToTwo,
        lowMem,
        onSeg
      );
  resampled = null;

  if (lowMem) {
    onProgress({
      phase: "separate",
      percent: 99,
      message: "Merapikan memori & menyusun track audio...",
    });
    await releaseCachedSession();
    await new Promise((r) => setTimeout(r, 80));
  }

  const makeTrack = (key: StemKey, l: Float32Array, r: Float32Array): StemTrack => {
    const preset = STEM_PRESETS[key];
    const buffer = buildAudioBuffer(audioCtx, l, r, 44100);
    return {
      key,
      label: preset.label,
      subtitle: preset.subtitle,
      color: preset.color,
      downloadName: preset.downloadName,
      buffer,
      peaks: extractPeaks(buffer, lowMem ? 320 : 640),
      volume: 0.95,
      pan: 0,
      muted: false,
      solo: false,
    };
  };

  if (collapseToTwo && separated.instrumental) {
    const vocalsTrack = makeTrack("vocals", separated.vocals.left, separated.vocals.right);
    const instrumentalTrack = makeTrack(
      "instrumental",
      separated.instrumental.left,
      separated.instrumental.right
    );
    const tracks2: StemTrack[] = [vocalsTrack, instrumentalTrack];

    onProgress({ phase: "done", percent: 100, message: "Pemisahan AI selesai." });
    return {
      tracks: tracks2,
      tracks2,
      tracks4: null,
      tracks6: null,
      provider: cachedProviderLabel,
      lowMemory: true,
    };
  }

  const drumsRaw = separated.drums!;
  const bassRaw = separated.bass!;
  const otherRaw = separated.other!;

  if (want6s && separated.guitar && separated.piano) {
    const guitarRaw = separated.guitar;
    const pianoRaw = separated.piano;
    const vocalsTrack = makeTrack("vocals", separated.vocals.left, separated.vocals.right);
    const drumsTrack = makeTrack("drums", drumsRaw.left, drumsRaw.right);
    const bassTrack = makeTrack("bass", bassRaw.left, bassRaw.right);
    const guitarTrack = makeTrack("guitar", guitarRaw.left, guitarRaw.right);
    const pianoTrack = makeTrack("piano", pianoRaw.left, pianoRaw.right);
    const otherTrack = makeTrack("other", otherRaw.left, otherRaw.right);

    const len = separated.vocals.left.length;
    const other4L = new Float32Array(len);
    const other4R = new Float32Array(len);
    const instL = new Float32Array(len);
    const instR = new Float32Array(len);
    for (let i = 0; i < len; i++) {
      const oL = guitarRaw.left[i] + pianoRaw.left[i] + otherRaw.left[i];
      const oR = guitarRaw.right[i] + pianoRaw.right[i] + otherRaw.right[i];
      other4L[i] = Math.max(-1, Math.min(1, oL));
      other4R[i] = Math.max(-1, Math.min(1, oR));
      instL[i] = Math.max(-1, Math.min(1, drumsRaw.left[i] + bassRaw.left[i] + oL));
      instR[i] = Math.max(-1, Math.min(1, drumsRaw.right[i] + bassRaw.right[i] + oR));
    }

    const tracks6: StemTrack[] = [
      { ...vocalsTrack },
      { ...drumsTrack },
      { ...bassTrack },
      guitarTrack,
      pianoTrack,
      otherTrack,
    ];
    const tracks4: StemTrack[] = [
      { ...vocalsTrack },
      { ...drumsTrack },
      { ...bassTrack },
      makeTrack("other", other4L, other4R),
    ];
    const tracks2: StemTrack[] = [{ ...vocalsTrack }, makeTrack("instrumental", instL, instR)];

    onProgress({ phase: "done", percent: 100, message: "Pemisahan 6 Track AI selesai." });
    return {
      tracks: tracks6,
      tracks2,
      tracks4,
      tracks6,
      provider: cachedProviderLabel,
      lowMemory: lowMem,
    };
  }

  if (lowMem) {
    const tracks4: StemTrack[] = [
      makeTrack("vocals", separated.vocals.left, separated.vocals.right),
      makeTrack("drums", drumsRaw.left, drumsRaw.right),
      makeTrack("bass", bassRaw.left, bassRaw.right),
      makeTrack("other", otherRaw.left, otherRaw.right),
    ];
    onProgress({ phase: "done", percent: 100, message: "Pemisahan AI selesai." });
    return {
      tracks: tracks4,
      tracks2: null,
      tracks4,
      tracks6: null,
      provider: cachedProviderLabel,
      lowMemory: true,
    };
  }

  // Desktop 4-stem path: build both 4-stem and 2-stem views for instant 0ms switching
  const vocalsTrack = makeTrack("vocals", separated.vocals.left, separated.vocals.right);
  const drumsTrack = makeTrack("drums", drumsRaw.left, drumsRaw.right);
  const bassTrack = makeTrack("bass", bassRaw.left, bassRaw.right);
  const otherTrack = makeTrack("other", otherRaw.left, otherRaw.right);

  const len = separated.vocals.left.length;
  const instL = new Float32Array(len);
  const instR = new Float32Array(len);
  for (let i = 0; i < len; i++) {
    instL[i] = Math.max(-1, Math.min(1, drumsRaw.left[i] + bassRaw.left[i] + otherRaw.left[i]));
    instR[i] = Math.max(-1, Math.min(1, drumsRaw.right[i] + bassRaw.right[i] + otherRaw.right[i]));
  }
  const instrumentalTrack = makeTrack("instrumental", instL, instR);

  const tracks2: StemTrack[] = [{ ...vocalsTrack }, instrumentalTrack];
  const tracks4: StemTrack[] = [{ ...vocalsTrack }, drumsTrack, bassTrack, otherTrack];
  const tracks = mode === "2stems" ? tracks2 : tracks4;

  onProgress({ phase: "done", percent: 100, message: "Pemisahan AI selesai." });

  return { tracks, tracks2, tracks4, tracks6: null, provider: cachedProviderLabel, lowMemory: false };
}
