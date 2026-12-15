/// <reference lib="webworker" />

import * as ort from "onnxruntime-web";

const ORT_WASM_CDN = "https://cdn.jsdelivr.net/npm/onnxruntime-web@1.31.1/dist/";
const N_SAMPLES = 343_980; // 7.8s @ 44.1kHz

interface RunWorkerRequest {
  type: "run";
  modelBuffer?: ArrayBuffer | null;
  left: Float32Array;
  right: Float32Array;
  numThreads: number;
}

interface ReleaseWorkerRequest {
  type: "release";
}

type WorkerRequest = RunWorkerRequest | ReleaseWorkerRequest;

let cachedSession: ort.InferenceSession | null = null;
let configuredThreads = 0;

async function releaseSession() {
  if (!cachedSession) return;
  const s = cachedSession;
  cachedSession = null;
  try {
    await s.release();
  } catch {
    // ignore
  }
}

self.onmessage = async (event: MessageEvent<WorkerRequest>) => {
  const msg = event.data;

  if (msg.type === "release") {
    await releaseSession();
    self.postMessage({ type: "released" });
    return;
  }

  if (msg.type !== "run") return;

  try {
    if (!cachedSession) {
      if (!msg.modelBuffer) {
        throw new Error("Buffer model 6 Track tidak tersedia di worker.");
      }
      ort.env.wasm.wasmPaths = ORT_WASM_CDN;
      ort.env.wasm.simd = true;
      configuredThreads = Math.max(1, Math.min(4, msg.numThreads || 1));
      ort.env.wasm.numThreads = configuredThreads;

      self.postMessage({
        type: "stage",
        stage: "init",
        provider: configuredThreads > 1 ? "WASM Multi-Thread · 6 Track" : "WASM · 6 Track",
      });

      const opts6s: ort.InferenceSession.SessionOptions = {
        graphOptimizationLevel: "disabled",
        enableCpuMemArena: false,
        enableMemPattern: false,
        executionProviders: ["wasm"],
      };

      try {
        cachedSession = await ort.InferenceSession.create(new Uint8Array(msg.modelBuffer), opts6s);
      } catch (firstErr) {
        // Fallback to single-thread WASM if browser blocks nested pthread workers
        if (configuredThreads > 1) {
          configuredThreads = 1;
          ort.env.wasm.numThreads = 1;
          cachedSession = await ort.InferenceSession.create(
            new Uint8Array(msg.modelBuffer),
            opts6s
          );
        } else {
          throw firstErr;
        }
      }
    }

    const session = cachedSession;
    const leftChannel = msg.left;
    const rightChannel = msg.right;
    const totalSamples = leftChannel.length;

    const overlap = Math.floor(N_SAMPLES * 0.15);
    const stride = N_SAMPLES - overlap;
    const numSegments = Math.max(1, Math.ceil(totalSamples / stride));

    const providerLabel =
      configuredThreads > 1 ? "WASM Multi-Thread · 6 Track" : "WASM · 6 Track";

    self.postMessage({
      type: "stage",
      stage: "separate",
      provider: providerLabel,
      totalSegments: numSegments,
    });

    const outputs = Array.from({ length: 6 }, () => ({
      left: new Float32Array(totalSamples),
      right: new Float32Array(totalSamples),
    }));
    const weights = new Float32Array(totalSamples);

    const win = new Float32Array(N_SAMPLES);
    win.fill(1.0);
    for (let i = 0; i < overlap; i++) {
      const fade = i / Math.max(1, overlap - 1);
      win[i] = fade;
      win[N_SAMPLES - 1 - i] = fade;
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

      let mixTensor: ort.Tensor | null = null;
      let inferResults: Record<string, ort.Tensor> | null = null;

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
            const w = win[i];
            dstL[start + i] += data[baseL + i] * w;
            dstR[start + i] += data[baseR + i] * w;
          }
        }

        for (let i = 0; i < clen; i++) {
          weights[start + i] += win[i];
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
      self.postMessage({
        type: "progress",
        current: segmentIdx,
        total: numSegments,
        provider: providerLabel,
      });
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

    const transferList: Transferable[] = [];
    for (let s = 0; s < 6; s++) {
      transferList.push(outputs[s].left.buffer, outputs[s].right.buffer);
    }

    self.postMessage(
      {
        type: "done",
        provider: providerLabel,
        stems: {
          drums: outputs[0],
          bass: outputs[1],
          other: outputs[2],
          vocals: outputs[3],
          guitar: outputs[4],
          piano: outputs[5],
        },
      },
      transferList
    );
  } catch (err) {
    self.postMessage({
      type: "error",
      message: err instanceof Error ? err.message : "Gagal menjalankan model 6 Track di worker.",
    });
  }
};
