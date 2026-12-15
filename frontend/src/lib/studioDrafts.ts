import type {
  EqSettings,
  StemKey,
  StemTrack,
  StudioFxSettings,
  TrackCutRegion,
} from "@/lib/audioEngine";

const DRAFTS_STORAGE_KEY = "urainada_studio_drafts_v1";
const MAX_STUDIO_DRAFTS = 5;

export type DraftSeparationMode = "2stems" | "4stems" | "6stems";

export interface StudioTrackDraft {
  volume: number;
  pan: number;
  muted: boolean;
  solo: boolean;
  clipStart?: number;
  clipEnd?: number;
  cutRegions?: TrackCutRegion[];
}

export interface StudioDraftRecord {
  draftKey: string;
  fileName: string;
  separationMode: DraftSeparationMode;
  updatedAt: number;
  trimStart: number;
  trimEnd: number;
  loopEnabled: boolean;
  cutterScope: "global" | "pro";
  eq: EqSettings;
  fx: StudioFxSettings;
  speed: number;
  pitch: number;
  trackEdits: Partial<Record<StemKey, StudioTrackDraft>>;
}

export function normalizeDraftKey(fileName: string): string {
  return fileName.trim().toLowerCase();
}

export function listStudioDrafts(): StudioDraftRecord[] {
  if (typeof window === "undefined") return [];
  try {
    const raw = localStorage.getItem(DRAFTS_STORAGE_KEY);
    if (!raw) return [];
    const parsed = JSON.parse(raw);
    if (!Array.isArray(parsed)) return [];
    return parsed
      .filter((d): d is StudioDraftRecord => Boolean(d && typeof d.draftKey === "string"))
      .sort((a, b) => (b.updatedAt ?? 0) - (a.updatedAt ?? 0))
      .slice(0, MAX_STUDIO_DRAFTS);
  } catch {
    return [];
  }
}

export function getStudioDraft(fileName: string): StudioDraftRecord | null {
  const key = normalizeDraftKey(fileName);
  if (!key) return null;
  return listStudioDrafts().find((d) => d.draftKey === key) ?? null;
}

export function saveStudioDraft(draft: StudioDraftRecord): StudioDraftRecord[] {
  if (typeof window === "undefined") return [];
  const key = normalizeDraftKey(draft.fileName);
  if (!key) return listStudioDrafts();
  const normalized: StudioDraftRecord = { ...draft, draftKey: key };
  const others = listStudioDrafts().filter((d) => d.draftKey !== key);
  const next = [normalized, ...others].slice(0, MAX_STUDIO_DRAFTS);
  try {
    localStorage.setItem(DRAFTS_STORAGE_KEY, JSON.stringify(next));
  } catch {
    // ignore storage quota failures
  }
  return next;
}

export function deleteStudioDraft(fileName: string): StudioDraftRecord[] {
  if (typeof window === "undefined") return [];
  const key = normalizeDraftKey(fileName);
  const next = listStudioDrafts().filter((d) => d.draftKey !== key);
  try {
    localStorage.setItem(DRAFTS_STORAGE_KEY, JSON.stringify(next));
  } catch {
    // ignore
  }
  return next;
}

export function clearAllStudioDrafts(): void {
  if (typeof window === "undefined") return;
  try {
    localStorage.removeItem(DRAFTS_STORAGE_KEY);
  } catch {
    // ignore
  }
}

export function buildStudioDraftRecord(input: {
  fileName: string;
  separationMode: DraftSeparationMode;
  trimStart: number;
  trimEnd: number;
  loopEnabled: boolean;
  cutterScope: "global" | "pro";
  eq: EqSettings;
  fx: StudioFxSettings;
  speed: number;
  pitch: number;
  tracks: StemTrack[];
}): StudioDraftRecord {
  const trackEdits: Partial<Record<StemKey, StudioTrackDraft>> = {};
  for (const t of input.tracks) {
    trackEdits[t.key] = {
      volume: t.volume,
      pan: t.pan,
      muted: t.muted,
      solo: t.solo,
      clipStart: t.clipStart,
      clipEnd: t.clipEnd,
      cutRegions: t.cutRegions ? t.cutRegions.map((c) => ({ ...c })) : [],
    };
  }
  return {
    draftKey: normalizeDraftKey(input.fileName),
    fileName: input.fileName,
    separationMode: input.separationMode,
    updatedAt: Date.now(),
    trimStart: input.trimStart,
    trimEnd: input.trimEnd,
    loopEnabled: input.loopEnabled,
    cutterScope: input.cutterScope,
    eq: { ...input.eq },
    fx: { ...input.fx },
    speed: input.speed,
    pitch: input.pitch,
    trackEdits,
  };
}

export function hasMeaningfulStudioEdits(
  draft: Pick<
    StudioDraftRecord,
    "trimStart" | "trimEnd" | "eq" | "fx" | "speed" | "pitch" | "trackEdits"
  >,
  duration: number
): boolean {
  if (draft.trimStart > 0.05) return true;
  if (duration > 0.5 && draft.trimEnd > 0 && Math.abs(draft.trimEnd - duration) > 0.15) return true;
  if (draft.eq.bass !== 0 || draft.eq.mid !== 0 || draft.eq.treble !== 0) return true;
  if (draft.fx.reverbWet > 0.01 || draft.fx.karaokeCenterCut || !draft.fx.limiterEnabled) return true;
  if (Math.abs(draft.speed - 1.0) > 0.01 || draft.pitch !== 0) return true;

  for (const edit of Object.values(draft.trackEdits)) {
    if (!edit) continue;
    if (edit.muted || edit.solo) return true;
    if (Math.abs(edit.volume - 0.95) > 0.02 || Math.abs(edit.pan) > 0.02) return true;
    if (typeof edit.clipStart === "number" && edit.clipStart > 0.05) return true;
    if (
      duration > 0.5 &&
      typeof edit.clipEnd === "number" &&
      edit.clipEnd > 0 &&
      Math.abs(edit.clipEnd - duration) > 0.15
    ) {
      return true;
    }
    if (edit.cutRegions && edit.cutRegions.length > 0) return true;
  }
  return false;
}

export function applyDraftToTracks(
  tracks: StemTrack[],
  draft: StudioDraftRecord,
  duration: number
): StemTrack[] {
  return tracks.map((t) => {
    const saved = draft.trackEdits[t.key];
    if (!saved) return t;
    const safeStart =
      typeof saved.clipStart === "number"
        ? Math.max(0, Math.min(Math.max(0, duration - 0.5), saved.clipStart))
        : undefined;
    const safeEnd =
      typeof saved.clipEnd === "number"
        ? Math.min(duration, Math.max(Math.min(duration, (safeStart ?? 0) + 0.5), saved.clipEnd))
        : undefined;
    const safeCuts = (saved.cutRegions ?? [])
      .filter((c) => typeof c.start === "number" && typeof c.end === "number" && c.end > c.start + 0.2)
      .map((c) => ({
        id: c.id,
        start: Math.max(safeStart ?? 0, Math.min(duration, c.start)),
        end: Math.min(safeEnd ?? duration, Math.max(0, c.end)),
      }))
      .filter((c) => c.end > c.start + 0.2);

    return {
      ...t,
      volume: Math.max(0, Math.min(1.25, saved.volume)),
      pan: Math.max(-1, Math.min(1, saved.pan)),
      muted: Boolean(saved.muted),
      solo: Boolean(saved.solo),
      clipStart: safeStart,
      clipEnd: safeEnd,
      cutRegions: safeCuts,
    };
  });
}
