import {
  audioBufferToWavBlob,
  extractPeaks,
  STEM_PRESETS,
  type StemKey,
  type StemTrack,
} from "@/lib/audioEngine";

const HISTORY_DB_NAME = "urainada_history_db_v1";
const HISTORY_STORE_NAME = "sessions";
const MAX_LOCAL_SESSIONS = 5;

export interface LocalHistoryMeta {
  id: string;
  fileName: string;
  fileKey: string;
  preferredMode: "2stems" | "4stems";
  createdAt: string;
  updatedAt: number;
  duration: number;
  bpm: number;
  musicalKey: string;
  sizeBytes: number;
}

interface StoredLocalHistoryRecord extends LocalHistoryMeta {
  stems: {
    vocals: Blob;
    drums: Blob;
    bass: Blob;
    other: Blob;
  };
}

export interface SaveLocalHistoryInput {
  fileName: string;
  fileKey: string;
  preferredMode: "2stems" | "4stems";
  duration: number;
  bpm: number;
  musicalKey: string;
  tracks4: StemTrack[];
}

export interface RestoredLocalSession {
  meta: LocalHistoryMeta;
  tracks2: StemTrack[];
  tracks4: StemTrack[];
}

function openHistoryDb(): Promise<IDBDatabase> {
  return new Promise((resolve, reject) => {
    const req = indexedDB.open(HISTORY_DB_NAME, 1);
    req.onupgradeneeded = () => {
      const db = req.result;
      if (!db.objectStoreNames.contains(HISTORY_STORE_NAME)) {
        db.createObjectStore(HISTORY_STORE_NAME, { keyPath: "id" });
      }
    };
    req.onsuccess = () => resolve(req.result);
    req.onerror = () => reject(req.error);
  });
}

function stripBlobs(rec: StoredLocalHistoryRecord): LocalHistoryMeta {
  return {
    id: rec.id,
    fileName: rec.fileName,
    fileKey: rec.fileKey,
    preferredMode: rec.preferredMode,
    createdAt: rec.createdAt,
    updatedAt: rec.updatedAt,
    duration: rec.duration,
    bpm: rec.bpm,
    musicalKey: rec.musicalKey,
    sizeBytes: rec.sizeBytes,
  };
}

async function getAllRecords(db: IDBDatabase): Promise<StoredLocalHistoryRecord[]> {
  return new Promise((resolve, reject) => {
    const tx = db.transaction(HISTORY_STORE_NAME, "readonly");
    const req = tx.objectStore(HISTORY_STORE_NAME).getAll();
    req.onsuccess = () => {
      const rows = Array.isArray(req.result) ? (req.result as StoredLocalHistoryRecord[]) : [];
      rows.sort((a, b) => b.updatedAt - a.updatedAt);
      resolve(rows);
    };
    req.onerror = () => reject(req.error);
  });
}

export async function listLocalHistoryMeta(): Promise<LocalHistoryMeta[]> {
  if (typeof indexedDB === "undefined") return [];
  try {
    const db = await openHistoryDb();
    const rows = await getAllRecords(db);
    return rows.map(stripBlobs);
  } catch {
    return [];
  }
}

export async function saveLocalHistorySession(
  input: SaveLocalHistoryInput
): Promise<LocalHistoryMeta[]> {
  if (typeof indexedDB === "undefined") return [];

  const vocals = input.tracks4.find((t) => t.key === "vocals");
  const drums = input.tracks4.find((t) => t.key === "drums");
  const bass = input.tracks4.find((t) => t.key === "bass");
  const other = input.tracks4.find((t) => t.key === "other");

  if (!vocals || !drums || !bass || !other) {
    return listLocalHistoryMeta();
  }

  const vocalsBlob = audioBufferToWavBlob(vocals.buffer);
  const drumsBlob = audioBufferToWavBlob(drums.buffer);
  const bassBlob = audioBufferToWavBlob(bass.buffer);
  const otherBlob = audioBufferToWavBlob(other.buffer);
  const sizeBytes = vocalsBlob.size + drumsBlob.size + bassBlob.size + otherBlob.size;

  const now = Date.now();
  const createdAt = new Date(now).toLocaleString("id-ID", {
    day: "2-digit",
    month: "short",
    hour: "2-digit",
    minute: "2-digit",
  });

  try {
    const db = await openHistoryDb();
    const existing = await getAllRecords(db);

    // Replace matching fileKey so re-separating the same song updates cleanly
    const sameFile = existing.find((r) => r.fileKey === input.fileKey);
    const id = sameFile ? sameFile.id : `local_${now}_${Math.random().toString(36).slice(2, 7)}`;

    const record: StoredLocalHistoryRecord = {
      id,
      fileName: input.fileName,
      fileKey: input.fileKey,
      preferredMode: input.preferredMode,
      createdAt,
      updatedAt: now,
      duration: input.duration,
      bpm: input.bpm,
      musicalKey: input.musicalKey,
      sizeBytes,
      stems: {
        vocals: vocalsBlob,
        drums: drumsBlob,
        bass: bassBlob,
        other: otherBlob,
      },
    };

    const others = existing.filter((r) => r.id !== id);
    const toDelete = others.slice(Math.max(0, MAX_LOCAL_SESSIONS - 1));

    const writeTx = async (pruneIds: string[]) => {
      await new Promise<void>((resolve, reject) => {
        const tx = db.transaction(HISTORY_STORE_NAME, "readwrite");
        const store = tx.objectStore(HISTORY_STORE_NAME);
        for (const delId of pruneIds) {
          store.delete(delId);
        }
        store.put(record);
        tx.oncomplete = () => resolve();
        tx.onerror = () => reject(tx.error);
      });
    };

    try {
      await writeTx(toDelete.map((r) => r.id));
    } catch {
      // Retry once after pruning older records if browser quota is tight
      const aggressivePrune = others.slice(1).map((r) => r.id);
      await writeTx(aggressivePrune);
    }

    const updated = await getAllRecords(db);
    return updated.map(stripBlobs);
  } catch {
    return listLocalHistoryMeta();
  }
}

function buildStemTrack(key: StemKey, buffer: AudioBuffer): StemTrack {
  const preset = STEM_PRESETS[key];
  return {
    key,
    label: preset.label,
    subtitle: preset.subtitle,
    color: preset.color,
    downloadName: preset.downloadName,
    buffer,
    peaks: extractPeaks(buffer, 640),
    volume: 0.95,
    pan: 0,
    muted: false,
    solo: false,
  };
}

function sumInstrumentalBuffer(
  audioCtx: AudioContext,
  drums: AudioBuffer,
  bass: AudioBuffer,
  other: AudioBuffer
): AudioBuffer {
  const sampleRate = drums.sampleRate;
  const length = Math.max(drums.length, bass.length, other.length);
  const channels = Math.min(2, Math.max(drums.numberOfChannels, bass.numberOfChannels, other.numberOfChannels));
  const out = audioCtx.createBuffer(channels, length, sampleRate);

  for (let ch = 0; ch < channels; ch++) {
    const dst = out.getChannelData(ch);
    const dData = drums.getChannelData(Math.min(ch, drums.numberOfChannels - 1));
    const bData = bass.getChannelData(Math.min(ch, bass.numberOfChannels - 1));
    const oData = other.getChannelData(Math.min(ch, other.numberOfChannels - 1));
    for (let i = 0; i < length; i++) {
      const sum = (dData[i] ?? 0) + (bData[i] ?? 0) + (oData[i] ?? 0);
      dst[i] = Math.max(-1, Math.min(1, sum));
    }
  }
  return out;
}

export async function restoreLocalHistorySession(
  id: string,
  audioCtx: AudioContext,
  decodeBuffer: (raw: ArrayBuffer) => Promise<AudioBuffer>,
  lowMemory = false
): Promise<RestoredLocalSession | null> {
  if (typeof indexedDB === "undefined") return null;
  try {
    const db = await openHistoryDb();
    const record = await new Promise<StoredLocalHistoryRecord | null>((resolve, reject) => {
      const tx = db.transaction(HISTORY_STORE_NAME, "readonly");
      const req = tx.objectStore(HISTORY_STORE_NAME).get(id);
      req.onsuccess = () => resolve((req.result as StoredLocalHistoryRecord | undefined) ?? null);
      req.onerror = () => reject(req.error);
    });

    if (!record) return null;

    // Decode sequentially so mobile Chrome does not spike RAM by decoding 4 large WAVs at once
    const vocalsBuf = await decodeBuffer(await record.stems.vocals.arrayBuffer());
    const drumsBuf = await decodeBuffer(await record.stems.drums.arrayBuffer());
    const bassBuf = await decodeBuffer(await record.stems.bass.arrayBuffer());
    const otherBuf = await decodeBuffer(await record.stems.other.arrayBuffer());

    const vocalsTrack = buildStemTrack("vocals", vocalsBuf);

    if (lowMemory && record.preferredMode === "2stems") {
      // Sum instrumental in-place into drumsBuf to avoid allocating a 5th AudioBuffer on mobile
      const chCount = Math.min(2, drumsBuf.numberOfChannels);
      const len = drumsBuf.length;
      for (let ch = 0; ch < chCount; ch++) {
        const d = drumsBuf.getChannelData(ch);
        const b = bassBuf.getChannelData(Math.min(ch, bassBuf.numberOfChannels - 1));
        const o = otherBuf.getChannelData(Math.min(ch, otherBuf.numberOfChannels - 1));
        for (let i = 0; i < len; i++) {
          d[i] = Math.max(-1, Math.min(1, d[i] + (b[i] ?? 0) + (o[i] ?? 0)));
        }
      }
      const instrumentalTrack = buildStemTrack("instrumental", drumsBuf);
      return {
        meta: stripBlobs(record),
        tracks2: [{ ...vocalsTrack }, instrumentalTrack],
        tracks4: [{ ...vocalsTrack }, instrumentalTrack],
      };
    }

    const instBuf = sumInstrumentalBuffer(audioCtx, drumsBuf, bassBuf, otherBuf);

    const drumsTrack = buildStemTrack("drums", drumsBuf);
    const bassTrack = buildStemTrack("bass", bassBuf);
    const otherTrack = buildStemTrack("other", otherBuf);
    const instrumentalTrack = buildStemTrack("instrumental", instBuf);

    return {
      meta: stripBlobs(record),
      tracks2: [{ ...vocalsTrack }, instrumentalTrack],
      tracks4: [{ ...vocalsTrack }, drumsTrack, bassTrack, otherTrack],
    };
  } catch {
    return null;
  }
}

export async function deleteLocalHistorySession(id: string): Promise<LocalHistoryMeta[]> {
  if (typeof indexedDB === "undefined") return [];
  try {
    const db = await openHistoryDb();
    await new Promise<void>((resolve, reject) => {
      const tx = db.transaction(HISTORY_STORE_NAME, "readwrite");
      tx.objectStore(HISTORY_STORE_NAME).delete(id);
      tx.oncomplete = () => resolve();
      tx.onerror = () => reject(tx.error);
    });
    return listLocalHistoryMeta();
  } catch {
    return listLocalHistoryMeta();
  }
}

export async function clearLocalHistory(): Promise<void> {
  if (typeof indexedDB === "undefined") return;
  try {
    const db = await openHistoryDb();
    await new Promise<void>((resolve) => {
      const tx = db.transaction(HISTORY_STORE_NAME, "readwrite");
      tx.objectStore(HISTORY_STORE_NAME).clear();
      tx.oncomplete = () => resolve();
      tx.onerror = () => resolve();
    });
  } catch {
    // ignore
  }
}
