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

export type LocalHistoryMode = "2stems" | "4stems" | "6stems";

export interface LocalHistoryMeta {
  id: string;
  fileName: string;
  fileKey: string;
  preferredMode: LocalHistoryMode;
  createdAt: string;
  updatedAt: number;
  duration: number;
  bpm: number;
  musicalKey: string;
  sizeBytes: number;
  format?: "wav" | "mp3";
  availableModes?: LocalHistoryMode[];
}

interface StoredLocalHistoryRecord extends LocalHistoryMeta {
  stems: Partial<Record<StemKey, Blob>> & {
    other4s?: Blob;
  };
}

export interface SaveLocalHistoryInput {
  fileName: string;
  fileKey: string;
  preferredMode: LocalHistoryMode;
  duration: number;
  bpm: number;
  musicalKey: string;
  tracks4?: StemTrack[];
  tracks6?: StemTrack[];
}

export interface SaveCloudMp3HistoryInput {
  fileName: string;
  fileKey: string;
  preferredMode: LocalHistoryMode;
  duration: number;
  bpm: number;
  musicalKey: string;
  mp3Blobs: Partial<Record<StemKey, Blob>> & { other4s?: Blob };
}

export interface RestoredLocalSession {
  meta: LocalHistoryMeta;
  tracks2: StemTrack[] | null;
  tracks4: StemTrack[] | null;
  tracks6: StemTrack[] | null;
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

function computeAvailableModes(
  stems: Partial<Record<StemKey, Blob>> & { other4s?: Blob }
): LocalHistoryMode[] {
  const modes: LocalHistoryMode[] = [];
  const has6 = Boolean(
    stems.vocals && stems.drums && stems.bass && stems.guitar && stems.piano && stems.other
  );
  const has4 = Boolean(stems.vocals && stems.drums && stems.bass && (stems.other4s || stems.other));
  const has2 = Boolean(stems.vocals && (stems.instrumental || has4 || has6));
  if (has2) modes.push("2stems");
  if (has4) modes.push("4stems");
  if (has6) modes.push("6stems");
  return modes;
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
    format: rec.format ?? "wav",
    availableModes: rec.availableModes ?? computeAvailableModes(rec.stems),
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

async function persistRecordWithPruning(
  db: IDBDatabase,
  existing: StoredLocalHistoryRecord[],
  record: StoredLocalHistoryRecord
): Promise<LocalHistoryMeta[]> {
  const others = existing.filter((r) => r.id !== record.id);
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
    const aggressivePrune = others.slice(1).map((r) => r.id);
    await writeTx(aggressivePrune);
  }

  const updated = await getAllRecords(db);
  return updated.map(stripBlobs);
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

  const sourceList = input.tracks6 && input.tracks6.length >= 6 ? input.tracks6 : input.tracks4 ?? [];
  const vocals = sourceList.find((t) => t.key === "vocals");
  const drums = sourceList.find((t) => t.key === "drums");
  const bass = sourceList.find((t) => t.key === "bass");
  const other = sourceList.find((t) => t.key === "other");
  const guitar = sourceList.find((t) => t.key === "guitar");
  const piano = sourceList.find((t) => t.key === "piano");

  if (!vocals || !drums || !bass || !other) {
    return listLocalHistoryMeta();
  }

  const stems: Partial<Record<StemKey, Blob>> = {
    vocals: audioBufferToWavBlob(vocals.buffer),
    drums: audioBufferToWavBlob(drums.buffer),
    bass: audioBufferToWavBlob(bass.buffer),
    other: audioBufferToWavBlob(other.buffer),
  };
  if (guitar && piano) {
    stems.guitar = audioBufferToWavBlob(guitar.buffer);
    stems.piano = audioBufferToWavBlob(piano.buffer);
  }

  const sizeBytes = Object.values(stems).reduce((acc, b) => acc + (b?.size ?? 0), 0);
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
      format: "wav",
      availableModes: computeAvailableModes(stems),
      stems,
    };

    return await persistRecordWithPruning(db, existing, record);
  } catch {
    return listLocalHistoryMeta();
  }
}

/**
 * Stores compact compressed MP3 stems (~3 MB each) directly into IndexedDB with zero encode overhead.
 * Safe on Android/iOS mobile and merges additional stems when the user switches 2 -> 4 -> 6 Track.
 */
export async function saveCloudMp3HistorySession(
  input: SaveCloudMp3HistoryInput
): Promise<LocalHistoryMeta[]> {
  if (typeof indexedDB === "undefined") return [];
  if (Object.keys(input.mp3Blobs).length === 0) return listLocalHistoryMeta();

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
    const sameFile = existing.find((r) => r.fileKey === input.fileKey);
    const id = sameFile ? sameFile.id : `cloudmp3_${now}_${Math.random().toString(36).slice(2, 7)}`;

    const mergedStems: Partial<Record<StemKey, Blob>> & { other4s?: Blob } = {
      ...(sameFile?.stems ?? {}),
      ...input.mp3Blobs,
    };
    const sizeBytes = Object.values(mergedStems).reduce((acc, b) => acc + (b?.size ?? 0), 0);

    const record: StoredLocalHistoryRecord = {
      id,
      fileName: input.fileName,
      fileKey: input.fileKey,
      preferredMode: input.preferredMode,
      createdAt: sameFile?.createdAt ?? createdAt,
      updatedAt: now,
      duration: input.duration,
      bpm: input.bpm,
      musicalKey: input.musicalKey,
      sizeBytes,
      format: "mp3",
      availableModes: computeAvailableModes(mergedStems),
      stems: mergedStems,
    };

    return await persistRecordWithPruning(db, existing, record);
  } catch {
    return listLocalHistoryMeta();
  }
}

function buildStemTrack(key: StemKey, buffer: AudioBuffer, lowMemory = false): StemTrack {
  const preset = STEM_PRESETS[key];
  return {
    key,
    label: preset.label,
    subtitle: preset.subtitle,
    color: preset.color,
    downloadName: preset.downloadName,
    buffer,
    peaks: extractPeaks(buffer, lowMemory ? 320 : 640),
    volume: 0.95,
    pan: 0,
    muted: false,
    solo: false,
  };
}

function sumAudioBuffers(audioCtx: AudioContext, buffers: AudioBuffer[]): AudioBuffer {
  const sampleRate = buffers[0].sampleRate;
  const length = Math.max(...buffers.map((b) => b.length));
  const channels = Math.min(2, Math.max(...buffers.map((b) => b.numberOfChannels)));
  const out = audioCtx.createBuffer(channels, length, sampleRate);

  for (let ch = 0; ch < channels; ch++) {
    const dst = out.getChannelData(ch);
    const srcs = buffers.map((b) => b.getChannelData(Math.min(ch, b.numberOfChannels - 1)));
    for (let i = 0; i < length; i++) {
      let sum = 0;
      for (let s = 0; s < srcs.length; s++) {
        sum += srcs[s][i] ?? 0;
      }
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

    if (!record || !record.stems.vocals) return null;

    const meta = stripBlobs(record);
    const { vocals, instrumental, drums, bass, guitar, piano, other, other4s } = record.stems;

    // Fast ultra-low-RAM restore for mobile/2-stem MP3 records (only decodes 2 compact MP3s!)
    if (
      vocals &&
      instrumental &&
      (lowMemory && record.preferredMode === "2stems" || (!drums && !bass))
    ) {
      const vocalsBuf = await decodeBuffer(await vocals.arrayBuffer());
      const instBuf = await decodeBuffer(await instrumental.arrayBuffer());
      const tracks2: StemTrack[] = [
        buildStemTrack("vocals", vocalsBuf, lowMemory),
        buildStemTrack("instrumental", instBuf, lowMemory),
      ];
      return { meta, tracks2, tracks4: null, tracks6: null };
    }

    // Decode available stems sequentially to keep peak mobile RAM minimal
    const vocalsBuf = await decodeBuffer(await vocals.arrayBuffer());
    const vocalsTrack = buildStemTrack("vocals", vocalsBuf, lowMemory);

    const has6 = Boolean(drums && bass && guitar && piano && other);
    const has4 = Boolean(drums && bass && (other4s || other));

    let tracks2: StemTrack[] | null = null;
    let tracks4: StemTrack[] | null = null;
    let tracks6: StemTrack[] | null = null;

    if (has6 && drums && bass && guitar && piano && other) {
      const drumsBuf = await decodeBuffer(await drums.arrayBuffer());
      const bassBuf = await decodeBuffer(await bass.arrayBuffer());
      const guitarBuf = await decodeBuffer(await guitar.arrayBuffer());
      const pianoBuf = await decodeBuffer(await piano.arrayBuffer());
      const otherBuf = await decodeBuffer(await other.arrayBuffer());

      const drumsTrack = buildStemTrack("drums", drumsBuf, lowMemory);
      const bassTrack = buildStemTrack("bass", bassBuf, lowMemory);
      const guitarTrack = buildStemTrack("guitar", guitarBuf, lowMemory);
      const pianoTrack = buildStemTrack("piano", pianoBuf, lowMemory);
      const otherTrack = buildStemTrack("other", otherBuf, lowMemory);

      tracks6 = [
        { ...vocalsTrack },
        { ...drumsTrack },
        { ...bassTrack },
        guitarTrack,
        pianoTrack,
        otherTrack,
      ];

      if (!lowMemory || record.preferredMode === "4stems") {
        const other4Buf = other4s
          ? await decodeBuffer(await other4s.arrayBuffer())
          : sumAudioBuffers(audioCtx, [guitarBuf, pianoBuf, otherBuf]);
        tracks4 = [
          { ...vocalsTrack },
          { ...drumsTrack },
          { ...bassTrack },
          buildStemTrack("other", other4Buf, lowMemory),
        ];
      }

      if (!lowMemory || record.preferredMode === "2stems") {
        const instBuf = instrumental
          ? await decodeBuffer(await instrumental.arrayBuffer())
          : sumAudioBuffers(audioCtx, [drumsBuf, bassBuf, guitarBuf, pianoBuf, otherBuf]);
        tracks2 = [{ ...vocalsTrack }, buildStemTrack("instrumental", instBuf, lowMemory)];
      }

      return { meta, tracks2, tracks4, tracks6 };
    }

    if (has4 && drums && bass && (other4s || other)) {
      const drumsBuf = await decodeBuffer(await drums.arrayBuffer());
      const bassBuf = await decodeBuffer(await bass.arrayBuffer());
      const otherBuf = await decodeBuffer(await (other4s ?? other)!.arrayBuffer());

      if (lowMemory && record.preferredMode === "2stems") {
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
        tracks2 = [{ ...vocalsTrack }, buildStemTrack("instrumental", drumsBuf, lowMemory)];
        return { meta, tracks2, tracks4: null, tracks6: null };
      }

      const drumsTrack = buildStemTrack("drums", drumsBuf, lowMemory);
      const bassTrack = buildStemTrack("bass", bassBuf, lowMemory);
      const otherTrack = buildStemTrack("other", otherBuf, lowMemory);
      const instBuf = instrumental
        ? await decodeBuffer(await instrumental.arrayBuffer())
        : sumAudioBuffers(audioCtx, [drumsBuf, bassBuf, otherBuf]);

      tracks2 = [{ ...vocalsTrack }, buildStemTrack("instrumental", instBuf, lowMemory)];
      tracks4 = [{ ...vocalsTrack }, drumsTrack, bassTrack, otherTrack];
      return { meta, tracks2, tracks4, tracks6: null };
    }

    if (instrumental) {
      const instBuf = await decodeBuffer(await instrumental.arrayBuffer());
      tracks2 = [vocalsTrack, buildStemTrack("instrumental", instBuf, lowMemory)];
      return { meta, tracks2, tracks4: null, tracks6: null };
    }

    return null;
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
      const req = tx.objectStore(HISTORY_STORE_NAME).delete(id);
      req.onsuccess = () => {};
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
