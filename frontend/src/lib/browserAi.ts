import {
  extractPeaks,
  STEM_PRESETS,
  type StemKey,
  type StemTrack,
} from "@/lib/audioEngine";

const DB_NAME = "urainada_ai_models_v1";
const STORE_NAME = "models";
const MODEL_KEY = "htdemucs_embedded_v1";
const MODEL_URL =
  "https://huggingface.co/timcsy/demucs-web-onnx/resolve/main/htdemucs_embedded.onnx";
const ORT_WASM_CDN = "https://cdn.jsdelivr.net/npm/onnxruntime-web@1.31.1/dist/";

export interface BrowserAiProgress {
  phase: "cache" | "download" | "init" | "resample" | "separate" | "done";
  percent: number; // 0..100
  message: string;
}

// Keep loaded processor in memory across splits in the same tab session (desktop)
let cachedProcessor: import("demucs-web").DemucsProcessor | null = null;
let cachedProviderLabel: string = "WASM";

export function isLowMemoryDevice(): boolean {
  if (typeof navigator === "undefined") return false;
  const uaMobile = /Android|iPhone|iPad|iPod|Mobile|Opera Mini|IEMobile/i.test(navigator.userAgent);
  const devMem = (navigator as Navigator & { deviceMemory?: number }).deviceMemory;
  return uaMobile || (typeof devMem === "number" && devMem <= 4);
}

async function releaseCachedProcessor(): Promise<void> {
  if (!cachedProcessor) return;
  const proc = cachedProcessor as unknown as {
    session?: { release?: () => Promise<void> } | null;
  };
  cachedProcessor = null;
  try {
    if (proc.session && typeof proc.session.release === "function") {
      await proc.session.release();
    }
    proc.session = null;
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

async function getCachedModelBuffer(): Promise<ArrayBuffer | null> {
  try {
    const db = await openModelDb();
    return await new Promise((resolve, reject) => {
      const tx = db.transaction(STORE_NAME, "readonly");
      const req = tx.objectStore(STORE_NAME).get(MODEL_KEY);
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

async function saveModelBufferToCache(buffer: ArrayBuffer): Promise<void> {
  try {
    const db = await openModelDb();
    await new Promise<void>((resolve, reject) => {
      const tx = db.transaction(STORE_NAME, "readwrite");
      tx.objectStore(STORE_NAME).put(buffer, MODEL_KEY);
      tx.oncomplete = () => resolve();
      tx.onerror = () => reject(tx.error);
    });
  } catch {
    // Ignore storage quota errors cleanly
  }
}

export async function isBrowserModelCached(): Promise<boolean> {
  if (typeof indexedDB === "undefined") return false;
  try {
    const db = await openModelDb();
    return await new Promise((resolve) => {
      const tx = db.transaction(STORE_NAME, "readonly");
      const req = tx.objectStore(STORE_NAME).count(MODEL_KEY);
      req.onsuccess = () => resolve(req.result > 0);
      req.onerror = () => resolve(false);
    });
  } catch {
    return false;
  }
}

export async function clearBrowserModelCache(): Promise<void> {
  await releaseCachedProcessor();
  if (typeof indexedDB === "undefined") return;
  try {
    const db = await openModelDb();
    await new Promise<void>((resolve) => {
      const tx = db.transaction(STORE_NAME, "readwrite");
      tx.objectStore(STORE_NAME).delete(MODEL_KEY);
      tx.oncomplete = () => resolve();
      tx.onerror = () => resolve();
    });
  } catch {
    // ignore
  }
}

async function downloadModelWithProgress(
  onProgress: (p: BrowserAiProgress) => void
): Promise<ArrayBuffer> {
  onProgress({
    phase: "download",
    percent: 2,
    message: "Langkah 1/3 · Mengunduh model AI (sekali saja, ~172 MB)...",
  });

  const res = await fetch(MODEL_URL, { mode: "cors" });
  if (!res.ok) {
    throw new Error(`Gagal mengunduh model AI (HTTP ${res.status}). Periksa koneksi internet.`);
  }

  const contentLength = res.headers.get("Content-Length");
  const total = contentLength ? parseInt(contentLength, 10) : 180_500_000;

  if (!res.body) {
    const buf = await res.arrayBuffer();
    onProgress({ phase: "download", percent: 55, message: "Langkah 1/3 · Model AI selesai diunduh." });
    return buf;
  }

  const reader = res.body.getReader();
  const chunks: Uint8Array[] = [];
  let loaded = 0;
  let lastReport = 0;

  while (true) {
    const { done, value } = await reader.read();
    if (done) break;
    if (value) {
      chunks.push(value);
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

  const combined = new Uint8Array(loaded);
  let offset = 0;
  for (const chunk of chunks) {
    combined.set(chunk, offset);
    offset += chunk.length;
  }

  onProgress({
    phase: "download",
    percent: 56,
    message: "Langkah 1/3 · Menyimpan model AI ke cache browser...",
  });

  await saveModelBufferToCache(combined.buffer);
  return combined.buffer;
}

async function detectWebGpuAvailable(): Promise<boolean> {
  if (typeof navigator === "undefined") return false;
  const nav = navigator as Navigator & {
    gpu?: { requestAdapter: () => Promise<unknown | null> };
  };
  if (!nav.gpu) return false;
  try {
    const adapter = await nav.gpu.requestAdapter();
    return Boolean(adapter);
  } catch {
    return false;
  }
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
  provider: string;
  lowMemory: boolean;
}

export async function separateInBrowserWithDemucs(
  audioCtx: AudioContext,
  sourceBuffer: AudioBuffer,
  mode: "2stems" | "4stems",
  onProgress: (p: BrowserAiProgress) => void
): Promise<BrowserSeparationResult> {
  const lowMem = isLowMemoryDevice();
  let baseSepPct = 15;

  // 1. Load & initialize ONNX Runtime + DemucsProcessor
  if (!cachedProcessor) {
    onProgress({
      phase: "cache",
      percent: 2,
      message: "Memeriksa cache model AI di browser...",
    });

    let modelBuffer: ArrayBuffer | null = await getCachedModelBuffer();
    if (!modelBuffer) {
      modelBuffer = await downloadModelWithProgress(onProgress);
      baseSepPct = 70;
    } else {
      baseSepPct = 20;
    }

    const isSecure = typeof self !== "undefined" && Boolean(self.isSecureContext);
    const hasWebGpu = await detectWebGpuAvailable();
    const isIsolated = typeof self !== "undefined" && Boolean(self.crossOriginIsolated);

    onProgress({
      phase: "init",
      percent: baseSepPct - 10,
      message: hasWebGpu
        ? "Langkah 2/3 · Memuat runtime WebGPU & menyusun graf AI (sekitar 5-15 detik)..."
        : isSecure
        ? "Langkah 2/3 · Memuat runtime WASM & menyusun graf AI..."
        : "Langkah 2/3 · Mode HTTP tidak aman (WASM lambat) — buka HTTPS untuk WebGPU cepat...",
    });

    // Yield 1 frame so UI paints the status before heavy initialization
    await new Promise((r) => setTimeout(r, 30));

    const [ort, { DemucsProcessor }] = await Promise.all([
      import("onnxruntime-web"),
      import("demucs-web"),
    ]);

    ort.env.wasm.wasmPaths = ORT_WASM_CDN;
    const maxThreads = lowMem ? 2 : 4;
    ort.env.wasm.numThreads = isIsolated
      ? Math.min(maxThreads, Math.max(1, navigator.hardwareConcurrency || 2))
      : 1;
    ort.env.wasm.simd = true;

    const providers = hasWebGpu ? ["webgpu", "wasm"] : ["wasm"];
    cachedProviderLabel = hasWebGpu ? "WebGPU" : isIsolated ? "WASM Multi-Thread" : "WASM";

    const reportSegment = (ev: import("demucs-web").DemucsProgressEvent) => {
      const span = 99 - baseSepPct;
      const uiPct = Math.min(99, Math.round(baseSepPct + ev.progress * span));
      onProgress({
        phase: "separate",
        percent: uiPct,
        message: `Langkah 3/3 · Memisahkan audio (${cachedProviderLabel}) — bagian ${ev.currentSegment}/${ev.totalSegments}`,
      });
    };

    const processor = new DemucsProcessor({
      ort,
      sessionOptions: {
        executionProviders: providers,
        graphOptimizationLevel: "basic",
      },
      onProgress: reportSegment,
    });

    try {
      await processor.loadModel(modelBuffer);
    } catch {
      if (hasWebGpu) {
        cachedProviderLabel = isIsolated ? "WASM Multi-Thread" : "WASM";
        const wasmProcessor = new DemucsProcessor({
          ort,
          sessionOptions: {
            executionProviders: ["wasm"],
            graphOptimizationLevel: "basic",
          },
          onProgress: reportSegment,
        });
        await wasmProcessor.loadModel(modelBuffer);
        cachedProcessor = wasmProcessor;
      } else {
        throw new Error("Gagal menginisialisasi mesin AI ONNX di browser.");
      }
    } finally {
      // Release 172 MB raw ArrayBuffer immediately before running heavy inference
      modelBuffer = null;
    }

    if (!cachedProcessor) {
      cachedProcessor = processor;
    }
  } else {
    baseSepPct = 10;
    (cachedProcessor as unknown as { onProgress: (ev: import("demucs-web").DemucsProgressEvent) => void }).onProgress =
      (ev) => {
        const span = 99 - baseSepPct;
        const uiPct = Math.min(99, Math.round(baseSepPct + ev.progress * span));
        onProgress({
          phase: "separate",
          percent: uiPct,
          message: `Memisahkan audio (${cachedProviderLabel}) — bagian ${ev.currentSegment}/${ev.totalSegments}`,
        });
      };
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

  // 3. Run HTDemucs AI inference in browser
  const separated = await cachedProcessor.separate(resampled.left, resampled.right);
  // Release resampled input buffer (~85 MB on 4-min song) immediately
  resampled = null;

  // On mobile / low-memory devices, release the ~450 MB ONNX session BEFORE allocating AudioBuffers
  if (lowMem) {
    onProgress({
      phase: "separate",
      percent: 99,
      message: "Merapikan memori & menyusun track audio...",
    });
    await releaseCachedProcessor();
    await new Promise((r) => setTimeout(r, 60));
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

  if (lowMem) {
    // Low-memory mobile path: allocate ONLY the requested stems (avoids 5-buffer OOM crash)
    if (mode === "2stems") {
      // Sum instrumental IN-PLACE inside drums arrays (0 bytes extra allocation!)
      const len = separated.vocals.left.length;
      const instL = separated.drums.left;
      const instR = separated.drums.right;
      const bassL = separated.bass.left;
      const bassR = separated.bass.right;
      const otherL = separated.other.left;
      const otherR = separated.other.right;
      for (let i = 0; i < len; i++) {
        instL[i] = Math.max(-1, Math.min(1, instL[i] + bassL[i] + otherL[i]));
        instR[i] = Math.max(-1, Math.min(1, instR[i] + bassR[i] + otherR[i]));
      }
      const vocalsTrack = makeTrack("vocals", separated.vocals.left, separated.vocals.right);
      const instrumentalTrack = makeTrack("instrumental", instL, instR);
      const tracks2: StemTrack[] = [vocalsTrack, instrumentalTrack];

      onProgress({
        phase: "done",
        percent: 100,
        message: "Pemisahan AI selesai.",
      });
      return {
        tracks: tracks2,
        tracks2,
        tracks4: null,
        provider: cachedProviderLabel,
        lowMemory: true,
      };
    }

    const tracks4: StemTrack[] = [
      makeTrack("vocals", separated.vocals.left, separated.vocals.right),
      makeTrack("drums", separated.drums.left, separated.drums.right),
      makeTrack("bass", separated.bass.left, separated.bass.right),
      makeTrack("other", separated.other.left, separated.other.right),
    ];
    onProgress({
      phase: "done",
      percent: 100,
      message: "Pemisahan AI selesai.",
    });
    return {
      tracks: tracks4,
      tracks2: null,
      tracks4,
      provider: cachedProviderLabel,
      lowMemory: true,
    };
  }

  // Desktop path: build both 4-stem and 2-stem views for instant 0ms switching
  const vocalsTrack = makeTrack("vocals", separated.vocals.left, separated.vocals.right);
  const drumsTrack = makeTrack("drums", separated.drums.left, separated.drums.right);
  const bassTrack = makeTrack("bass", separated.bass.left, separated.bass.right);
  const otherTrack = makeTrack("other", separated.other.left, separated.other.right);

  const len = separated.vocals.left.length;
  const instL = new Float32Array(len);
  const instR = new Float32Array(len);
  for (let i = 0; i < len; i++) {
    instL[i] = Math.max(
      -1,
      Math.min(1, separated.drums.left[i] + separated.bass.left[i] + separated.other.left[i])
    );
    instR[i] = Math.max(
      -1,
      Math.min(1, separated.drums.right[i] + separated.bass.right[i] + separated.other.right[i])
    );
  }
  const instrumentalTrack = makeTrack("instrumental", instL, instR);

  const tracks2: StemTrack[] = [{ ...vocalsTrack }, instrumentalTrack];
  const tracks4: StemTrack[] = [{ ...vocalsTrack }, drumsTrack, bassTrack, otherTrack];
  const tracks = mode === "2stems" ? tracks2 : tracks4;

  onProgress({
    phase: "done",
    percent: 100,
    message: "Pemisahan AI selesai.",
  });

  return { tracks, tracks2, tracks4, provider: cachedProviderLabel, lowMemory: false };
}
