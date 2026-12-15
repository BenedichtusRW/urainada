import { DEFAULT_PLAYLIST_FX, type PlaylistFxState } from "@/lib/playlistEngine";

const PLAYLIST_PREFS_KEY = "urainada_playlist_prefs_v1";
const PLAYLIST_DB_NAME = "urainada_playlist_cache_v1";
const PLAYLIST_STORE = "tracks";
const PLAYLIST_TTL_MS = 24 * 60 * 60 * 1000; // 24 hours auto-expiry
const WRITE_DELAY_MS = 150; // Breathing gap between single-file writes (0 audio stutter)

const MOBILE_MAX_BYTES = 60 * 1024 * 1024; // 60 MB safe mobile cap
const MOBILE_MAX_TRACKS = 15;
const DESKTOP_MAX_BYTES = 150 * 1024 * 1024; // 150 MB safe desktop cap
const DESKTOP_MAX_TRACKS = 35;

export type PlaylistRepeatPref = "all" | "one" | "off";

export interface PlaylistSavedPrefs {
  fx: PlaylistFxState;
  volume: number;
  shuffle: boolean;
  repeatMode: PlaylistRepeatPref;
  activeSignature: string | null;
}

interface StoredPlaylistRecord {
  signature: string;
  order: number;
  title: string;
  fileName: string;
  mimeType: string;
  size: number;
  lastModified: number;
  blob: Blob;
  savedAt: number;
  expiresAt: number;
}

export interface RestoredPlaylistTrack {
  signature: string;
  title: string;
  file: File;
  savedAt: number;
  expiresAt: number;
}

export interface PlaylistSyncInputItem {
  signature: string;
  title: string;
  file: File;
}

export interface PlaylistCacheSummary {
  cachedCount: number;
  totalCount: number;
  expiresAt: number | null;
  hitLimit: boolean;
  maxMb: number;
}

export function isMobilePlaylistDevice(): boolean {
  if (typeof navigator === "undefined") return false;
  return /Android|iPhone|iPad|iPod|Mobile/i.test(navigator.userAgent);
}

export function getPlaylistCacheLimits(isMobile: boolean): {
  maxBytes: number;
  maxTracks: number;
  maxMb: number;
} {
  return isMobile
    ? { maxBytes: MOBILE_MAX_BYTES, maxTracks: MOBILE_MAX_TRACKS, maxMb: 60 }
    : { maxBytes: DESKTOP_MAX_BYTES, maxTracks: DESKTOP_MAX_TRACKS, maxMb: 150 };
}

export function loadPlaylistPrefs(): PlaylistSavedPrefs | null {
  if (typeof window === "undefined") return null;
  try {
    const raw = localStorage.getItem(PLAYLIST_PREFS_KEY);
    if (!raw) return null;
    const parsed = JSON.parse(raw) as Partial<PlaylistSavedPrefs>;
    const fx: PlaylistFxState = {
      ...DEFAULT_PLAYLIST_FX,
      ...(parsed.fx ?? {}),
    };
    const volume =
      typeof parsed.volume === "number" && Number.isFinite(parsed.volume)
        ? Math.max(0, Math.min(1, parsed.volume))
        : 0.9;
    const repeatMode: PlaylistRepeatPref =
      parsed.repeatMode === "all" || parsed.repeatMode === "one" || parsed.repeatMode === "off"
        ? parsed.repeatMode
        : "all";
    return {
      fx,
      volume,
      shuffle: Boolean(parsed.shuffle),
      repeatMode,
      activeSignature: typeof parsed.activeSignature === "string" ? parsed.activeSignature : null,
    };
  } catch {
    return null;
  }
}

export function savePlaylistPrefs(prefs: PlaylistSavedPrefs): void {
  if (typeof window === "undefined") return;
  try {
    localStorage.setItem(PLAYLIST_PREFS_KEY, JSON.stringify(prefs));
  } catch {
    // ignore storage failures
  }
}

function openPlaylistDb(): Promise<IDBDatabase> {
  return new Promise((resolve, reject) => {
    if (typeof indexedDB === "undefined") {
      reject(new Error("IndexedDB unavailable"));
      return;
    }
    const req = indexedDB.open(PLAYLIST_DB_NAME, 1);
    req.onupgradeneeded = () => {
      const db = req.result;
      if (!db.objectStoreNames.contains(PLAYLIST_STORE)) {
        db.createObjectStore(PLAYLIST_STORE, { keyPath: "signature" });
      }
    };
    req.onsuccess = () => resolve(req.result);
    req.onerror = () => reject(req.error);
  });
}

function sleep(ms: number): Promise<void> {
  return new Promise((resolve) => window.setTimeout(resolve, ms));
}

function getAllKeys(db: IDBDatabase): Promise<string[]> {
  return new Promise((resolve, reject) => {
    const tx = db.transaction(PLAYLIST_STORE, "readonly");
    const req = tx.objectStore(PLAYLIST_STORE).getAllKeys();
    req.onsuccess = () => resolve((req.result ?? []).map(String));
    req.onerror = () => reject(req.error);
  });
}

function getAllRecords(db: IDBDatabase): Promise<StoredPlaylistRecord[]> {
  return new Promise((resolve, reject) => {
    const tx = db.transaction(PLAYLIST_STORE, "readonly");
    const req = tx.objectStore(PLAYLIST_STORE).getAll();
    req.onsuccess = () => resolve((req.result ?? []) as StoredPlaylistRecord[]);
    req.onerror = () => reject(req.error);
  });
}

function putSingleRecord(db: IDBDatabase, record: StoredPlaylistRecord): Promise<void> {
  return new Promise((resolve, reject) => {
    const tx = db.transaction(PLAYLIST_STORE, "readwrite");
    tx.objectStore(PLAYLIST_STORE).put(record);
    tx.oncomplete = () => resolve();
    tx.onerror = () => reject(tx.error);
    tx.onabort = () => reject(tx.error ?? new Error("IDB transaction aborted"));
  });
}

function deleteSingleKey(db: IDBDatabase, key: string): Promise<void> {
  return new Promise((resolve) => {
    const tx = db.transaction(PLAYLIST_STORE, "readwrite");
    tx.objectStore(PLAYLIST_STORE).delete(key);
    tx.oncomplete = () => resolve();
    tx.onerror = () => resolve();
  });
}

export async function clearPlaylistCache(): Promise<void> {
  if (typeof indexedDB === "undefined") return;
  try {
    const db = await openPlaylistDb();
    await new Promise<void>((resolve) => {
      const tx = db.transaction(PLAYLIST_STORE, "readwrite");
      tx.objectStore(PLAYLIST_STORE).clear();
      tx.oncomplete = () => resolve();
      tx.onerror = () => resolve();
    });
    db.close();
  } catch {
    // ignore
  }
}

export async function loadValidCachedPlaylistTracks(): Promise<{
  tracks: RestoredPlaylistTrack[];
  expiresAt: number | null;
}> {
  if (typeof indexedDB === "undefined") {
    return { tracks: [], expiresAt: null };
  }
  let db: IDBDatabase | null = null;
  try {
    db = await openPlaylistDb();
    const records = await getAllRecords(db);
    const now = Date.now();
    const valid: StoredPlaylistRecord[] = [];
    const expiredKeys: string[] = [];

    for (const rec of records) {
      if (!rec || !rec.blob || typeof rec.expiresAt !== "number" || rec.expiresAt <= now) {
        if (rec?.signature) expiredKeys.push(rec.signature);
      } else {
        valid.push(rec);
      }
    }

    for (const key of expiredKeys) {
      await deleteSingleKey(db, key);
    }

    valid.sort((a, b) => a.order - b.order);

    const tracks: RestoredPlaylistTrack[] = valid.map((rec) => ({
      signature: rec.signature,
      title: rec.title,
      file: new File([rec.blob], rec.fileName, {
        type: rec.mimeType || rec.blob.type || "audio/mpeg",
        lastModified: rec.lastModified || rec.savedAt,
      }),
      savedAt: rec.savedAt,
      expiresAt: rec.expiresAt,
    }));

    const expiresAt =
      valid.length > 0 ? Math.min(...valid.map((r) => r.expiresAt)) : null;

    return { tracks, expiresAt };
  } catch {
    return { tracks: [], expiresAt: null };
  } finally {
    db?.close();
  }
}

export async function syncPlaylistQueueToCache(
  items: PlaylistSyncInputItem[],
  isMobile: boolean,
  signal: AbortSignal
): Promise<PlaylistCacheSummary> {
  const { maxBytes, maxTracks, maxMb } = getPlaylistCacheLimits(isMobile);
  if (items.length === 0) {
    await clearPlaylistCache();
    return { cachedCount: 0, totalCount: 0, expiresAt: null, hitLimit: false, maxMb };
  }

  // Select safe subset that fits within mobile/desktop byte & track guardrails
  const selected: Array<{ item: PlaylistSyncInputItem; order: number }> = [];
  let runningBytes = 0;
  let hitLimit = false;
  for (let i = 0; i < items.length; i++) {
    const item = items[i];
    const sz = item.file.size || 0;
    if (selected.length >= maxTracks || runningBytes + sz > maxBytes) {
      hitLimit = true;
      continue;
    }
    runningBytes += sz;
    selected.push({ item, order: i });
  }

  let db: IDBDatabase | null = null;
  try {
    db = await openPlaylistDb();
    if (signal.aborted) {
      return { cachedCount: 0, totalCount: items.length, expiresAt: null, hitLimit, maxMb };
    }

    const existingKeys = new Set(await getAllKeys(db));
    const keepKeys = new Set(selected.map((s) => s.item.signature));

    // 1) Remove tracks that were deleted from queue or fell outside cap
    for (const oldKey of existingKeys) {
      if (signal.aborted) break;
      if (!keepKeys.has(oldKey)) {
        await deleteSingleKey(db, oldKey);
      }
    }

    // 2) Sequentially write ONLY newly added tracks, 1 per transaction + 150ms breathing delay
    const now = Date.now();
    const expiresAt = now + PLAYLIST_TTL_MS;
    let cachedCount = 0;
    let quotaStopped = false;

    for (const { item, order } of selected) {
      if (signal.aborted) break;
      if (existingKeys.has(item.signature)) {
        cachedCount++;
        continue;
      }
      if (quotaStopped) {
        hitLimit = true;
        continue;
      }
      try {
        await putSingleRecord(db, {
          signature: item.signature,
          order,
          title: item.title,
          fileName: item.file.name,
          mimeType: item.file.type || "audio/mpeg",
          size: item.file.size,
          lastModified: item.file.lastModified,
          blob: item.file,
          savedAt: now,
          expiresAt,
        });
        cachedCount++;
      } catch {
        // QuotaExceededError or browser storage restriction — stop gracefully without crashing
        quotaStopped = true;
        hitLimit = true;
        continue;
      }
      if (!signal.aborted) {
        await sleep(WRITE_DELAY_MS);
      }
    }

    return {
      cachedCount,
      totalCount: items.length,
      expiresAt: cachedCount > 0 ? expiresAt : null,
      hitLimit: hitLimit || cachedCount < items.length,
      maxMb,
    };
  } catch {
    return {
      cachedCount: 0,
      totalCount: items.length,
      expiresAt: null,
      hitLimit: true,
      maxMb,
    };
  } finally {
    db?.close();
  }
}
