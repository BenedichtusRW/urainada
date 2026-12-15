/// <reference lib="webworker" />

import { Mp3Encoder } from "@breezystack/lamejs";

interface EncodeRequest {
  left: Float32Array;
  right: Float32Array | null;
  sampleRate: number;
  kbps: number;
}

function float32ToInt16Slice(src: Float32Array, start: number, end: number): Int16Array {
  const len = end - start;
  const out = new Int16Array(len);
  for (let i = 0; i < len; i++) {
    const s = Math.max(-1, Math.min(1, src[start + i]));
    out[i] = s < 0 ? Math.round(s * 0x8000) : Math.round(s * 0x7fff);
  }
  return out;
}

self.onmessage = (event: MessageEvent<EncodeRequest>) => {
  try {
    const { left, right, sampleRate, kbps } = event.data;
    const numChannels = right ? 2 : 1;
    const encoder = new Mp3Encoder(numChannels, sampleRate, kbps);
    const totalSamples = left.length;
    const blockSize = 1152;
    const chunks: Uint8Array[] = [];
    let totalBytes = 0;
    let lastReportedPct = -1;

    for (let i = 0; i < totalSamples; i += blockSize) {
      const end = Math.min(totalSamples, i + blockSize);
      const lChunk = float32ToInt16Slice(left, i, end);
      const rChunk = right ? float32ToInt16Slice(right, i, end) : undefined;
      const encoded = rChunk
        ? encoder.encodeBuffer(lChunk, rChunk)
        : encoder.encodeBuffer(lChunk);
      if (encoded.length > 0) {
        const copy = new Uint8Array(encoded.length);
        copy.set(encoded);
        chunks.push(copy);
        totalBytes += copy.length;
      }

      const pct = Math.min(99, Math.floor((end / Math.max(1, totalSamples)) * 100));
      if (pct >= lastReportedPct + 4) {
        lastReportedPct = pct;
        self.postMessage({ type: "progress", percent: pct });
      }
    }

    const tail = encoder.flush();
    if (tail.length > 0) {
      const copy = new Uint8Array(tail.length);
      copy.set(tail);
      chunks.push(copy);
      totalBytes += copy.length;
    }

    const merged = new Uint8Array(new ArrayBuffer(totalBytes));
    let offset = 0;
    for (const c of chunks) {
      merged.set(c, offset);
      offset += c.length;
    }

    self.postMessage(
      { type: "done", buffer: merged.buffer },
      [merged.buffer]
    );
  } catch (err) {
    self.postMessage({
      type: "error",
      message: err instanceof Error ? err.message : "Gagal meng-encode audio ke MP3.",
    });
  }
};
