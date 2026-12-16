"use client";

import { useCallback, useEffect, useLayoutEffect, useMemo, useRef, useState } from "react";
import Link from "next/link";
import dynamic from "next/dynamic";
import {
  Activity,
  CheckCircle2,
  ChevronDown,
  Clock,
  Coffee,
  Download,
  FolderOpen,
  Gauge,
  History,
  Layers,
  Loader2,
  Lock,
  Maximize2,
  MicOff,
  Minimize2,
  Moon,
  Music,
  Pause,
  Play,
  Plus,
  Redo2,
  Repeat,
  RotateCcw,
  Scissors,
  Settings,
  Sliders,
  Smartphone,
  Sun,
  Trash2,
  Undo2,
  Upload,
  Volume2,
  VolumeX,
  X,
  ZoomIn,
} from "lucide-react";
import {
  analyzeAudioMetrics,
  audioBufferToMp3Blob,
  audioBufferToWavBlob,
  extractPeaks,
  generateStudioDemoStems,
  hasTrackCustomEdits,
  renderMixdownToAudio,
  STEM_PRESETS,
  StudioAudioEngine,
  validateAudioFileClient,
  type AudioMetrics,
  type EqSettings,
  type ExportFormat,
  type StemKey,
  type StemTrack,
  type StudioFxSettings,
} from "@/lib/audioEngine";
import {
  clearBrowserModelCache,
  getBrowserModelInfo,
  separateInBrowserWithDemucs,
} from "@/lib/browserAi";
import {
  clearLocalHistory,
  deleteLocalHistorySession,
  listLocalHistoryMeta,
  restoreLocalHistorySession,
  saveCloudMp3HistorySession,
  saveLocalHistorySession,
  type LocalHistoryMeta,
} from "@/lib/localHistory";
import {
  applyDraftToTracks,
  buildStudioDraftRecord,
  clearAllStudioDrafts,
  deleteStudioDraft,
  getStudioDraft,
  hasMeaningfulStudioEdits,
  listStudioDrafts,
  normalizeDraftKey,
  saveStudioDraft,
  type StudioDraftRecord,
} from "@/lib/studioDrafts";
import SpectrumVisualizer from "@/components/SpectrumVisualizer";
import TrackWaveformCanvas from "@/components/TrackWaveformCanvas";
import TrimRangeBar from "@/components/TrimRangeBar";
import EqPanel from "@/components/EqPanel";
import UraiNadaLogo from "@/components/UraiNadaLogo";
import BrandMicroIntro from "@/components/BrandMicroIntro";
import type { PlaylistEffectsPlayerHandle } from "@/components/PlaylistEffectsPlayer";
import SupportFooter, {
  GITHUB_PROFILE_URL,
  SOCIABUZZ_SUPPORT_URL,
} from "@/components/SupportFooter";
import { commitSavedBlob, pickSaveTargetFirst } from "@/lib/fileSaver";

type ViewMode = "simple" | "pro" | "playlist";
type ThemeMode = "light" | "dark";
type PaletteMode = "indigo" | "teal" | "gold";
type WorkspaceView = "mixer" | "library";
type InspectorPanel = "eq" | "speed" | "cutter" | null;
type SeparationMode = "2stems" | "4stems" | "6stems";
type EngineSource = "browser" | "server";
type JobStatus = "idle" | "uploading" | "queued" | "processing" | "done" | "error";
type ServerHealth = "online" | "offline";

const useIsomorphicLayoutEffect =
  typeof window !== "undefined" ? useLayoutEffect : useEffect;

const PlaylistEffectsPlayer = dynamic(
  () => import("@/components/PlaylistEffectsPlayer"),
  {
    ssr: false,
    loading: () => (
      <div className="mx-auto flex w-full max-w-7xl flex-1 items-center justify-center px-4 py-16">
        <div
          className="inline-flex items-center gap-2.5 rounded-2xl border px-4 py-3 text-xs font-bold"
          style={{
            backgroundColor: "var(--bg-panel)",
            borderColor: "var(--border-subtle)",
            color: "var(--text-muted)",
          }}
        >
          <span
            className="h-3.5 w-3.5 animate-spin rounded-full border-2 border-current border-t-transparent"
            style={{ color: "var(--accent-text)" }}
          />
          <span>Memuat Pemutar Efek Playlist...</span>
        </div>
      </div>
    ),
  }
);

interface StatusResponse {
  status: "queued" | "processing" | "done" | "error";
  engine?: string;
  instrumental_url?: string;
  vocals_url?: string;
  stems?: Record<string, string>;
  mode_stems?: Partial<Record<SeparationMode, Record<string, string>>>;
  detail?: string;
}

interface HistoryItem {
  id: string;
  fileName: string;
  mode: SeparationMode;
  createdAt: string;
  stems: Record<string, string>;
  modeStems?: Partial<Record<SeparationMode, Record<string, string>>>;
}

interface PublicStats {
  configured: boolean;
  views: number;
  separations: number;
  exports: number;
}

interface TrackEditState {
  volume: number;
  pan: number;
  muted: boolean;
  solo: boolean;
  clipStart?: number;
  clipEnd?: number;
  cutRegions?: Array<{ id: string; start: number; end: number }>;
}

interface StudioEditSnapshot {
  trackEdits: Partial<Record<StemKey, TrackEditState>>;
  trimStart: number;
  trimEnd: number;
  cutterScope: "global" | "pro";
  eq: EqSettings;
  fx: StudioFxSettings;
  speed: number;
  pitch: number;
}

interface FullscreenDocument extends Document {
  webkitFullscreenElement?: Element | null;
  webkitExitFullscreen?: () => Promise<void> | void;
}

interface FullscreenElement extends HTMLElement {
  webkitRequestFullscreen?: () => Promise<void> | void;
}

interface LockableOrientation extends ScreenOrientation {
  lock?: (orientation: "landscape" | "portrait" | "any") => Promise<void>;
}

interface BeforeInstallPromptEvent extends Event {
  prompt: () => Promise<void>;
  userChoice: Promise<{ outcome: "accepted" | "dismissed"; platform: string }>;
}

const DEFAULT_API_BASE =
  process.env.NEXT_PUBLIC_API_BASE_URL ||
  "https://benedichtusrw--urainada-gpu-api-web.us-east.modal.run";
const HISTORY_KEY = "urainada_history_v1";
const THEME_KEY = "urainada_theme_v2";
const PALETTE_KEY = "urainada_palette_v1";
const VIEW_KEY = "urainada_view_v1";

const PALETTE_OPTIONS: Array<{
  id: PaletteMode;
  label: string;
  shortLabel: string;
  swatch: string;
  hi: string;
  desc: string;
}> = [
  {
    id: "gold",
    label: "Studio Emas",
    shortLabel: "Emas",
    swatch: "#d97706",
    hi: "#fbbf24",
    desc: "Senada logo utama · Monokrom konsol analog",
  },
  {
    id: "indigo",
    label: "Prisma Indigo",
    shortLabel: "Indigo",
    swatch: "#4f46e5",
    hi: "#818cf8",
    desc: "Modern & nyaman untuk AI audio + Slowed Reverb",
  },
  {
    id: "teal",
    label: "Resonansi Teal",
    shortLabel: "Teal",
    swatch: "#0d9488",
    hi: "#2dd4bf",
    desc: "Adem di mata untuk pemakaian berjam-jam",
  },
];
const ENGINE_KEY = "urainada_engine_v3";
const LOCAL_STATS_KEY = "urainada_local_stats_v1";
const VISIT_SESSION_KEY = "urainada_visit_counted_v1";

function isLikelyMobileDevice(): boolean {
  if (typeof navigator === "undefined") return false;
  return /Android|iPhone|iPad|iPod|Mobile/i.test(navigator.userAgent || "");
}

function formatStatCount(n: number): string {
  return n.toLocaleString("id-ID");
}

function readLocalFallbackStats(): PublicStats {
  try {
    const raw = localStorage.getItem(LOCAL_STATS_KEY);
    if (raw) {
      const parsed = JSON.parse(raw) as Partial<PublicStats>;
      return {
        configured: false,
        views: Number(parsed.views) || 0,
        separations: Number(parsed.separations) || 0,
        exports: Number(parsed.exports) || 0,
      };
    }
  } catch {
    // ignore
  }
  return { configured: false, views: 0, separations: 0, exports: 0 };
}

function bumpLocalFallbackStats(event: "view" | "separate" | "export"): PublicStats {
  const cur = readLocalFallbackStats();
  const next: PublicStats = {
    configured: false,
    views: cur.views + (event === "view" ? 1 : 0),
    separations: cur.separations + (event === "separate" ? 1 : 0),
    exports: cur.exports + (event === "export" ? 1 : 0),
  };
  try {
    localStorage.setItem(LOCAL_STATS_KEY, JSON.stringify(next));
  } catch {
    // ignore
  }
  return next;
}

function formatClock(sec: number): string {
  if (!Number.isFinite(sec) || sec < 0) return "0:00";
  const mins = Math.floor(sec / 60);
  const secs = Math.floor(sec % 60);
  return `${mins}:${secs.toString().padStart(2, "0")}`;
}

function formatTimecode(sec: number): string {
  if (!Number.isFinite(sec) || sec < 0) return "00:00.0";
  const mins = Math.floor(sec / 60);
  const secs = Math.floor(sec % 60);
  const tenths = Math.floor((sec % 1) * 10);
  return `${mins.toString().padStart(2, "0")}:${secs.toString().padStart(2, "0")}.${tenths}`;
}

function reconstructMixBuffer(ctx: AudioContext, stems: StemTrack[]): AudioBuffer | null {
  if (stems.length === 0) return null;
  const sampleRate = stems[0].buffer.sampleRate;
  const length = stems.reduce((max, t) => Math.max(max, t.buffer.length), 0);
  if (length <= 0) return null;

  const mix = ctx.createBuffer(2, length, sampleRate);
  const outL = mix.getChannelData(0);
  const outR = mix.getChannelData(1);

  for (const stem of stems) {
    const buf = stem.buffer;
    const srcL = buf.getChannelData(0);
    const srcR = buf.numberOfChannels > 1 ? buf.getChannelData(1) : srcL;
    const len = Math.min(length, buf.length);
    for (let i = 0; i < len; i++) {
      outL[i] += srcL[i];
      outR[i] += srcR[i];
    }
  }
  for (let i = 0; i < length; i++) {
    if (outL[i] > 1) outL[i] = 1;
    else if (outL[i] < -1) outL[i] = -1;
    if (outR[i] > 1) outR[i] = 1;
    else if (outR[i] < -1) outR[i] = -1;
  }
  return mix;
}

export default function UraiNadaPage() {
  const engineRef = useRef<StudioAudioEngine | null>(null);
  const playlistPlayerRef = useRef<PlaylistEffectsPlayerHandle | null>(null);
  const sourceBufferRef = useRef<AudioBuffer | null>(null);
  const fileInputRef = useRef<HTMLInputElement | null>(null);
  const pollTimerRef = useRef<ReturnType<typeof setInterval> | null>(null);
  const elapsedTimerRef = useRef<ReturnType<typeof setInterval> | null>(null);
  const separatedCacheRef = useRef<{
    fileKey: string;
    tracks2: StemTrack[] | null;
    tracks4: StemTrack[] | null;
    tracks6: StemTrack[] | null;
  } | null>(null);
  const separationModeRef = useRef<SeparationMode>("2stems");
  const timelineScrollersRef = useRef<Map<string, HTMLDivElement>>(new Map());
  const cloudTicketRef = useRef<{ ticket: string; exp: number } | null>(null);
  const cloudSessionRef = useRef<{
    jobId: string;
    fileKey: string;
    title: string;
    modeStems: Partial<Record<SeparationMode, Record<string, string>>>;
    decodedByUrl: Map<string, StemTrack>;
    rawMp3ByUrl: Map<string, ArrayBuffer>;
  } | null>(null);

  // Universal UX Preferences (Dark Mode default; SSR defaults to "simple" for rich SEO HTML + 0 jump via <head> boot sync)
  const [theme, setTheme] = useState<ThemeMode>("dark");
  const [palette, setPalette] = useState<PaletteMode>("gold");
  const [viewMode, setViewMode] = useState<ViewMode>("simple");
  const prefsHydratedRef = useRef(false);
  const [workspaceView, setWorkspaceView] = useState<WorkspaceView>("mixer");
  const [inspector, setInspector] = useState<InspectorPanel>(null);
  const [cutterScope, setCutterScope] = useState<"global" | "pro">("global");
  const [selectedProTrackKey, setSelectedProTrackKey] = useState<StemKey | null>(null);
  const [proLockNotice, setProLockNotice] = useState(false);
  const [showSettingsModal, setShowSettingsModal] = useState(false);
  const [showCloudConfirmModal, setShowCloudConfirmModal] = useState(false);
  const [showMobileLocalWarning, setShowMobileLocalWarning] = useState(false);
  const [showProResetConfirmModal, setShowProResetConfirmModal] = useState(false);
  const [studioFxBypass, setStudioFxBypass] = useState(false);
  const [playlistPlaying, setPlaylistPlaying] = useState(false);
  const [playlistEverOpened, setPlaylistEverOpened] = useState(false);
  const [completionModal, setCompletionModal] = useState<{
    kind: "separate" | "export";
    title: string;
    subtitle: string;
    fileName?: string;
  } | null>(null);

  // Engine & Server Config (Auto: Laptop = Browser AI $0 | Mobile = Cloud AI 0% RAM crash)
  const [engineSource, setEngineSource] = useState<EngineSource>("browser");
  const [isMobileClient, setIsMobileClient] = useState(false);
  const [canFullscreen, setCanFullscreen] = useState(false);
  const [landscapeActive, setLandscapeActive] = useState(false);
  const [wantedLandscape, setWantedLandscape] = useState(false);
  const [showLandscapeResumeBar, setShowLandscapeResumeBar] = useState(false);
  const wantedLandscapeRef = useRef(false);
  const landscapeUsedFullscreenRef = useRef(false);
  const pendingLandscapeResumeRef = useRef(false);
  const leftAppWhileLandscapeRef = useRef(false);
  const [isShortLandscapeViewport, setIsShortLandscapeViewport] = useState(false);
  const [landscapeNote, setLandscapeNote] = useState<string | null>(null);
  const [deferredInstallPrompt, setDeferredInstallPrompt] =
    useState<BeforeInstallPromptEvent | null>(null);
  const [isStandalonePwa, setIsStandalonePwa] = useState(false);
  const [showManualInstallGuide, setShowManualInstallGuide] = useState(false);
  const isCompactLandscape = landscapeActive || isShortLandscapeViewport;
  const [modelCached, setModelCached] = useState(false);
  const [model6sCached, setModel6sCached] = useState(false);
  const [modelSizeLabel, setModelSizeLabel] = useState("~88 MB");
  const [modelVariant, setModelVariant] = useState<"fp16" | "fp32">("fp16");
  const [serverHealth, setServerHealth] = useState<ServerHealth>("online");

  const canUse6Track = engineSource === "server" || !isMobileClient;

  // Audio Project State
  const [projectTitle, setProjectTitle] = useState("Belum ada lagu");
  const [projectSource, setProjectSource] = useState<"CONTOH" | "LOKAL" | "TERPISAH">("LOKAL");
  const [tracks, setTracks] = useState<StemTrack[]>([]);
  const [uploadedFile, setUploadedFile] = useState<File | null>(null);
  const [isDraggingGlobal, setIsDraggingGlobal] = useState(false);
  const [isLoadingAudio, setIsLoadingAudio] = useState(false);
  const [loadingAudioLabel, setLoadingAudioLabel] = useState("Memuat gelombang suara...");

  // Telemetry & Metronome
  const [metrics, setMetrics] = useState<AudioMetrics>({
    bpm: 118,
    musicalKey: "A Minor",
    peakDb: -1.2,
    rmsDb: -11.4,
    sampleRate: 44100,
  });
  const [metronomeOn, setMetronomeOn] = useState(false);
  const [customBpm, setCustomBpm] = useState(118);

  // Separation Job State
  const [separationMode, setSeparationMode] = useState<SeparationMode>("2stems");
  const [switchingMode, setSwitchingMode] = useState<SeparationMode | null>(null);
  const [jobStatus, setJobStatus] = useState<JobStatus>("idle");
  const [progressPercent, setProgressPercent] = useState(0);
  const [statusMessage, setStatusMessage] = useState("");
  const [errorMessage, setErrorMessage] = useState<string | null>(null);
  const [elapsedSec, setElapsedSec] = useState(0);

  // Playback & DSP State
  const [isPlaying, setIsPlaying] = useState(false);
  const [currentTime, setCurrentTime] = useState(0);
  const [duration, setDuration] = useState(0);
  const [stemLevels, setStemLevels] = useState<Partial<Record<StemKey, number>>>({});
  const [zoom, setZoom] = useState<1 | 2 | 4>(1);

  const [eq, setEq] = useState<EqSettings>({ bass: 0, mid: 0, treble: 0 });
  const [fx, setFx] = useState<StudioFxSettings>({
    reverbWet: 0,
    limiterEnabled: true,
    karaokeCenterCut: false,
  });
  const [speed, setSpeed] = useState(1.0);
  const [pitch, setPitch] = useState(0);
  const [loopEnabled, setLoopEnabled] = useState(false);
  const [trimStart, setTrimStart] = useState(0);
  const [trimEnd, setTrimEnd] = useState(0);

  // Studio Undo / Redo History (Ctrl+Z / Ctrl+Y / CapCut-style step reversal)
  const undoStackRef = useRef<StudioEditSnapshot[]>([]);
  const redoStackRef = useRef<StudioEditSnapshot[]>([]);
  const lastUndoPushRef = useRef<{ group: string; at: number }>({ group: "", at: 0 });
  const [historyCounts, setHistoryCounts] = useState<{ undo: number; redo: number }>({
    undo: 0,
    redo: 0,
  });
  const studioStateRef = useRef<{
    tracks: StemTrack[];
    trimStart: number;
    trimEnd: number;
    cutterScope: "global" | "pro";
    eq: EqSettings;
    fx: StudioFxSettings;
    speed: number;
    pitch: number;
  }>({
    tracks: [],
    trimStart: 0,
    trimEnd: 0,
    cutterScope: "global",
    eq: { bass: 0, mid: 0, treble: 0 },
    fx: { reverbWet: 0, limiterEnabled: true, karaokeCenterCut: false },
    speed: 1.0,
    pitch: 0,
  });
  studioStateRef.current = { tracks, trimStart, trimEnd, cutterScope, eq, fx, speed, pitch };

  const captureStudioSnapshot = useCallback((): StudioEditSnapshot => {
    const cur = studioStateRef.current;
    const trackEdits: Partial<Record<StemKey, TrackEditState>> = {};
    for (const t of cur.tracks) {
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
      trackEdits,
      trimStart: cur.trimStart,
      trimEnd: cur.trimEnd,
      cutterScope: cur.cutterScope,
      eq: { ...cur.eq },
      fx: { ...cur.fx },
      speed: cur.speed,
      pitch: cur.pitch,
    };
  }, []);

  const clearStudioUndoHistory = useCallback(() => {
    undoStackRef.current = [];
    redoStackRef.current = [];
    lastUndoPushRef.current = { group: "", at: 0 };
    setHistoryCounts({ undo: 0, redo: 0 });
  }, []);

  const recordUndoPoint = useCallback(
    (group: string) => {
      if (studioStateRef.current.tracks.length === 0) return;
      const now = Date.now();
      if (
        group.startsWith("drag:") &&
        lastUndoPushRef.current.group === group &&
        now - lastUndoPushRef.current.at < 750
      ) {
        lastUndoPushRef.current.at = now;
        return;
      }
      const snap = captureStudioSnapshot();
      undoStackRef.current.push(snap);
      if (undoStackRef.current.length > 40) {
        undoStackRef.current.shift();
      }
      redoStackRef.current = [];
      lastUndoPushRef.current = { group, at: now };
      setHistoryCounts({ undo: undoStackRef.current.length, redo: 0 });
    },
    [captureStudioSnapshot]
  );

  const applyStudioSnapshot = useCallback((snap: StudioEditSnapshot) => {
    setTracks((prev) => {
      const next = prev.map((t) => {
        const saved = snap.trackEdits[t.key];
        if (!saved) return t;
        return {
          ...t,
          volume: saved.volume,
          pan: saved.pan,
          muted: saved.muted,
          solo: saved.solo,
          clipStart: saved.clipStart,
          clipEnd: saved.clipEnd,
          cutRegions: saved.cutRegions ? saved.cutRegions.map((c) => ({ ...c })) : [],
        };
      });
      engineRef.current?.updateTrackMixer(next);
      return next;
    });
    setTrimStart(snap.trimStart);
    setTrimEnd(snap.trimEnd);
    setCutterScope(snap.cutterScope);
    setEq({ ...snap.eq });
    setFx({ ...snap.fx });
    setSpeed(snap.speed);
    setPitch(snap.pitch);
  }, []);

  const handleUndo = useCallback(() => {
    const prevSnap = undoStackRef.current.pop();
    if (!prevSnap) return;
    const curSnap = captureStudioSnapshot();
    redoStackRef.current.push(curSnap);
    if (redoStackRef.current.length > 40) {
      redoStackRef.current.shift();
    }
    lastUndoPushRef.current = { group: "", at: 0 };
    applyStudioSnapshot(prevSnap);
    setHistoryCounts({
      undo: undoStackRef.current.length,
      redo: redoStackRef.current.length,
    });
  }, [applyStudioSnapshot, captureStudioSnapshot]);

  const handleRedo = useCallback(() => {
    const nextSnap = redoStackRef.current.pop();
    if (!nextSnap) return;
    const curSnap = captureStudioSnapshot();
    undoStackRef.current.push(curSnap);
    if (undoStackRef.current.length > 40) {
      undoStackRef.current.shift();
    }
    lastUndoPushRef.current = { group: "", at: 0 };
    applyStudioSnapshot(nextSnap);
    setHistoryCounts({
      undo: undoStackRef.current.length,
      redo: redoStackRef.current.length,
    });
  }, [applyStudioSnapshot, captureStudioSnapshot]);
  const [isExporting, setIsExporting] = useState(false);
  const [showExportMenu, setShowExportMenu] = useState(false);
  const [exportingStemId, setExportingStemId] = useState<string | null>(null);
  const [publicStats, setPublicStats] = useState<PublicStats | null>(null);

  const [history, setHistory] = useState<HistoryItem[]>([]);
  const [localHistory, setLocalHistory] = useState<LocalHistoryMeta[]>([]);
  const [restoringHistoryId, setRestoringHistoryId] = useState<string | null>(null);
  const [studioDrafts, setStudioDrafts] = useState<StudioDraftRecord[]>([]);
  const [draftSavedNotice, setDraftSavedNotice] = useState(false);
  const [dismissedResumeBanner, setDismissedResumeBanner] = useState(false);
  const exportedRevisionRef = useRef<string | null>(null);

  const draftKeysSet = useMemo(
    () => new Set(studioDrafts.map((d) => d.draftKey)),
    [studioDrafts]
  );

  const resumableDraft = useMemo(() => {
    for (const draft of studioDrafts) {
      const matched = localHistory.find(
        (item) => normalizeDraftKey(item.fileName) === draft.draftKey
      );
      if (matched) return { draft, historyItem: matched };
    }
    return null;
  }, [studioDrafts, localHistory]);

  const buildCurrentDraftSnapshot = useCallback((): {
    draft: StudioDraftRecord;
    meaningful: boolean;
    signature: string;
  } | null => {
    if (tracks.length === 0 || duration <= 0 || projectSource === "CONTOH") return null;
    const draft = buildStudioDraftRecord({
      fileName: projectTitle,
      separationMode,
      trimStart,
      trimEnd,
      loopEnabled,
      cutterScope,
      eq,
      fx,
      speed,
      pitch,
      tracks,
    });
    const meaningful = hasMeaningfulStudioEdits(draft, duration);
    const signature = JSON.stringify({
      fileName: draft.draftKey,
      separationMode: draft.separationMode,
      trimStart: draft.trimStart,
      trimEnd: draft.trimEnd,
      loopEnabled: draft.loopEnabled,
      cutterScope: draft.cutterScope,
      eq: draft.eq,
      fx: draft.fx,
      speed: draft.speed,
      pitch: draft.pitch,
      trackEdits: draft.trackEdits,
    });
    return { draft, meaningful, signature };
  }, [
    tracks,
    duration,
    projectSource,
    projectTitle,
    separationMode,
    trimStart,
    trimEnd,
    loopEnabled,
    cutterScope,
    eq,
    fx,
    speed,
    pitch,
  ]);

  const normalizedBaseUrl = useMemo(() => DEFAULT_API_BASE.trim().replace(/\/+$/, ""), []);

  const getCloudAuthHeaders = useCallback(async (forceRefresh = false): Promise<HeadersInit> => {
    const nowSec = Math.floor(Date.now() / 1000);
    const cached = cloudTicketRef.current;
    if (!forceRefresh && cached && cached.exp - 60 > nowSec) {
      return { "X-UraiNada-Ticket": cached.ticket };
    }

    const res = await fetch("/api/cloud-ticket", { method: "POST" });
    if (!res.ok) {
      const errBody = await res.json().catch(() => ({}));
      throw new Error(errBody.detail || `Gagal mendapatkan tiket akses cloud (HTTP ${res.status})`);
    }
    const data = (await res.json()) as { ticket: string; exp: number };
    cloudTicketRef.current = { ticket: data.ticket, exp: data.exp };
    return { "X-UraiNada-Ticket": data.ticket };
  }, []);

  const stopTimers = useCallback(() => {
    if (pollTimerRef.current) {
      clearInterval(pollTimerRef.current);
      pollTimerRef.current = null;
    }
    if (elapsedTimerRef.current) {
      clearInterval(elapsedTimerRef.current);
      elapsedTimerRef.current = null;
    }
  }, []);

  useEffect(() => {
    if (!prefsHydratedRef.current) return;
    document.documentElement.setAttribute("data-theme", theme);
    try {
      localStorage.setItem(THEME_KEY, theme);
    } catch {
      // ignore
    }
  }, [theme]);

  useEffect(() => {
    if (!prefsHydratedRef.current) return;
    document.documentElement.setAttribute("data-palette", palette);
    try {
      localStorage.setItem(PALETTE_KEY, palette);
    } catch {
      // ignore
    }
  }, [palette]);

  const handleViewModeChange = useCallback((next: ViewMode) => {
    setViewMode(next);
    if (next === "playlist") {
      setPlaylistEverOpened(true);
    }
    try {
      localStorage.setItem(VIEW_KEY, next);
    } catch {
      // ignore
    }
  }, []);

  const applyEngineSourceChange = useCallback((next: EngineSource) => {
    setEngineSource(next);
    try {
      localStorage.setItem(ENGINE_KEY, next);
    } catch {
      // ignore
    }
    if (next === "browser" && isLikelyMobileDevice() && separationModeRef.current === "6stems") {
      setSeparationMode("4stems");
      separationModeRef.current = "4stems";
    }
  }, []);

  const handleEngineSourceChange = useCallback(
    (next: EngineSource) => {
      if (next === "browser" && isMobileClient && engineSource !== "browser") {
        setShowMobileLocalWarning(true);
        return;
      }
      applyEngineSourceChange(next);
    },
    [isMobileClient, engineSource, applyEngineSourceChange]
  );

  const buildCurrentDraftSnapshotRef = useRef(buildCurrentDraftSnapshot);
  buildCurrentDraftSnapshotRef.current = buildCurrentDraftSnapshot;

  const loadDemoSession = useCallback(async () => {
    setIsLoadingAudio(true);
    setErrorMessage(null);
    try {
      const demoStems = await generateStudioDemoStems();
      const maxDur = demoStems.reduce((m, t) => Math.max(m, t.buffer.duration), 0);
      engineRef.current?.setTracks(demoStems);
      setTracks(demoStems);
      clearStudioUndoHistory();
      setDuration(maxDur);
      setCurrentTime(0);
      setTrimStart(0);
      setTrimEnd(maxDur);
      setIsPlaying(false);
      setUploadedFile(null);
      sourceBufferRef.current = null;
      separatedCacheRef.current = null;
      cloudSessionRef.current = null;
      setProjectTitle("Lagu Contoh Studio");
      setProjectSource("CONTOH");
      setWorkspaceView("mixer");
      setMetrics({
        bpm: 118,
        musicalKey: "A Minor",
        peakDb: -1.2,
        rmsDb: -11.4,
        sampleRate: 44100,
      });
      setCustomBpm(118);
      setFx((prev) => ({ ...prev, karaokeCenterCut: false }));
    } catch {
      setErrorMessage("Gagal memuat lagu contoh di browser.");
    } finally {
      setIsLoadingAudio(false);
    }
  }, [clearStudioUndoHistory]);

  const openCompletionModal = useCallback(
    (kind: "separate" | "export", fileName?: string) => {
      setCompletionModal(
        kind === "separate"
          ? {
              kind,
              title: "Pemisahan Vokal Selesai!",
              subtitle:
                "Dibuat gratis tanpa iklan oleh ben_dev. Merasa terbantu? Bantuanmu di SociaBuzz dipakai langsung untuk biaya sewa VPS & server AI supaya proses makin cepat.",
            }
          : {
              kind,
              title: "Unduhan Selesai!",
              fileName,
              subtitle:
                "Dibuat gratis tanpa iklan oleh ben_dev. Merasa terbantu? Bantuanmu di SociaBuzz dipakai langsung untuk biaya sewa VPS & server AI supaya proses makin cepat.",
            }
      );
    },
    []
  );

  const recordPublicStat = useCallback(
    async (event: "view" | "separate" | "export", fileName?: string) => {
      if (event === "export") {
        const snap = buildCurrentDraftSnapshotRef.current();
        if (snap) exportedRevisionRef.current = snap.signature;
      }
      if (event === "separate" || event === "export") {
        openCompletionModal(event, fileName);
      }
      try {
        const res = await fetch("/api/stats", {
          method: "POST",
          headers: { "Content-Type": "application/json" },
          body: JSON.stringify({ event }),
        });
        if (res.ok) {
          const data = (await res.json()) as PublicStats;
          if (data.configured) {
            setPublicStats(data);
            return;
          }
        }
      } catch {
        // ignore network error and use local fallback
      }
      setPublicStats(bumpLocalFallbackStats(event));
    },
    [openCompletionModal]
  );

  // Dedicated mount-only AudioEngine lifecycle (NEVER recreated on state updates!)
  useEffect(() => {
    const engine = new StudioAudioEngine();
    engineRef.current = engine;
    return () => {
      stopTimers();
      engine.destroy();
      if (engineRef.current === engine) {
        engineRef.current = null;
      }
    };
  }, [stopTimers]);

  // Synchronously align theme, palette, and viewMode before first browser paint after hydration (0 F5 jump)
  useIsomorphicLayoutEffect(() => {
    let resolvedView: ViewMode = "simple";
    try {
      const savedTheme = localStorage.getItem(THEME_KEY) as ThemeMode | null;
      if (savedTheme === "light" || savedTheme === "dark") {
        setTheme(savedTheme);
        document.documentElement.setAttribute("data-theme", savedTheme);
      }
      const savedPalette = localStorage.getItem(PALETTE_KEY) as PaletteMode | null;
      if (savedPalette === "indigo" || savedPalette === "teal" || savedPalette === "gold") {
        setPalette(savedPalette);
        document.documentElement.setAttribute("data-palette", savedPalette);
      }
      const modeParam =
        typeof window !== "undefined"
          ? new URLSearchParams(window.location.search).get("mode")?.toLowerCase()
          : null;
      const savedView = localStorage.getItem(VIEW_KEY) as ViewMode | null;
      if (modeParam === "playlist") {
        resolvedView = "playlist";
      } else if (modeParam === "studio" || modeParam === "pro") {
        resolvedView = "pro";
      } else if (modeParam === "mudah" || modeParam === "simple") {
        resolvedView = "simple";
      } else if (savedView === "simple" || savedView === "pro" || savedView === "playlist") {
        resolvedView = savedView;
      }
      if (resolvedView === "playlist") {
        setPlaylistEverOpened(true);
      }
      setViewMode(resolvedView);
    } catch {
      // ignore
    }
    prefsHydratedRef.current = true;
    if (resolvedView === "simple" && typeof document !== "undefined") {
      document.documentElement.removeAttribute("data-boot-cloak");
    }
  }, []);

  useIsomorphicLayoutEffect(() => {
    if (prefsHydratedRef.current && typeof document !== "undefined") {
      document.documentElement.removeAttribute("data-boot-cloak");
    }
  }, [viewMode]);

  useEffect(() => {
    try {
      const mobile = isLikelyMobileDevice();
      setIsMobileClient(mobile);
      if (typeof document !== "undefined") {
        const rootEl = document.documentElement as FullscreenElement;
        setCanFullscreen(Boolean(rootEl.requestFullscreen || rootEl.webkitRequestFullscreen));
      }
      const savedEngine = localStorage.getItem(ENGINE_KEY) as EngineSource | null;
      if (savedEngine === "browser" || savedEngine === "server") {
        setEngineSource(savedEngine);
      } else {
        setEngineSource(mobile ? "server" : "browser");
      }
      const rawHistory = localStorage.getItem(HISTORY_KEY);
      if (rawHistory) setHistory(JSON.parse(rawHistory));
    } catch {
      // ignore
    }

    getBrowserModelInfo().then((info) => {
      setModelCached(info.cached);
      setModel6sCached(info.cached6s);
      setModelSizeLabel(info.sizeLabel);
      setModelVariant(info.variant);
    });
    listLocalHistoryMeta().then(setLocalHistory);
    setStudioDrafts(listStudioDrafts());

    let alreadyVisited = false;
    try {
      alreadyVisited = sessionStorage.getItem(VISIT_SESSION_KEY) === "1";
      if (!alreadyVisited) sessionStorage.setItem(VISIT_SESSION_KEY, "1");
    } catch {
      // ignore
    }

    if (!alreadyVisited) {
      void recordPublicStat("view");
    } else {
      fetch("/api/stats")
        .then((r) => (r.ok ? r.json() : null))
        .then((data: PublicStats | null) => {
          if (data && data.configured) {
            setPublicStats(data);
          } else {
            setPublicStats(readLocalFallbackStats());
          }
        })
        .catch(() => {
          setPublicStats(readLocalFallbackStats());
        });
    }
  }, [recordPublicStat]);

  useEffect(() => {
    if (engineSource === "browser" && isMobileClient && separationMode === "6stems") {
      setSeparationMode("4stems");
    }
  }, [engineSource, isMobileClient, separationMode]);

  // Detect phone landscape viewport (works both with in-app Fullscreen Landscape & native rotation)
  useEffect(() => {
    const checkViewport = () => {
      if (typeof window === "undefined") return;
      setIsShortLandscapeViewport(
        window.innerWidth > window.innerHeight &&
          window.innerHeight <= 540 &&
          window.innerWidth <= 1024
      );
    };
    checkViewport();
    window.addEventListener("resize", checkViewport);
    window.addEventListener("orientationchange", checkViewport);
    return () => {
      window.removeEventListener("resize", checkViewport);
      window.removeEventListener("orientationchange", checkViewport);
    };
  }, []);

  // Keep Mobile Landscape Fullscreen state in sync if user exits via Android Back / swipe gesture
  useEffect(() => {
    const syncFullscreenState = () => {
      if (!landscapeUsedFullscreenRef.current) return;
      const doc = document as FullscreenDocument;
      const active = Boolean(doc.fullscreenElement || doc.webkitFullscreenElement);
      if (!active) {
        if (document.hidden || leftAppWhileLandscapeRef.current) {
          pendingLandscapeResumeRef.current = true;
        }
        try {
          (screen.orientation as LockableOrientation | undefined)?.unlock?.();
        } catch {
          // ignore
        }
        delete document.documentElement.dataset.landscape;
        setLandscapeActive(false);
      }
    };
    document.addEventListener("fullscreenchange", syncFullscreenState);
    document.addEventListener("webkitfullscreenchange", syncFullscreenState);
    return () => {
      document.removeEventListener("fullscreenchange", syncFullscreenState);
      document.removeEventListener("webkitfullscreenchange", syncFullscreenState);
      delete document.documentElement.dataset.landscape;
    };
  }, []);

  // Track standalone PWA status & capture native browser "Install App" prompt
  useEffect(() => {
    if (typeof window === "undefined") return;
    const standalone =
      window.matchMedia?.("(display-mode: standalone)").matches ||
      Boolean((navigator as Navigator & { standalone?: boolean }).standalone);
    setIsStandalonePwa(standalone);

    const onBeforeInstall = (e: Event) => {
      e.preventDefault();
      setDeferredInstallPrompt(e as BeforeInstallPromptEvent);
    };
    const onAppInstalled = () => {
      setDeferredInstallPrompt(null);
      setIsStandalonePwa(true);
      setShowManualInstallGuide(false);
    };
    window.addEventListener("beforeinstallprompt", onBeforeInstall);
    window.addEventListener("appinstalled", onAppInstalled);
    return () => {
      window.removeEventListener("beforeinstallprompt", onBeforeInstall);
      window.removeEventListener("appinstalled", onAppInstalled);
    };
  }, []);

  const handleInstallPwa = useCallback(async () => {
    if (deferredInstallPrompt) {
      try {
        await deferredInstallPrompt.prompt();
        const choice = await deferredInstallPrompt.userChoice;
        if (choice.outcome === "accepted") {
          setDeferredInstallPrompt(null);
          setShowManualInstallGuide(false);
        }
        return;
      } catch {
        // Fallback to manual browser steps if prompt could not be shown
      }
    }
    setShowManualInstallGuide((prev) => !prev);
  }, [deferredInstallPrompt]);

  const handleEnterLandscape = useCallback(async (silent = false) => {
    if (!silent) {
      setLandscapeNote(null);
      wantedLandscapeRef.current = true;
      setWantedLandscape(true);
    }

    const standaloneNow =
      typeof window !== "undefined" &&
      (window.matchMedia?.("(display-mode: standalone)").matches ||
        Boolean((navigator as Navigator & { standalone?: boolean }).standalone));
    const ori = screen.orientation as LockableOrientation | undefined;

    // PATH A: Installed PWA (standalone) — lock orientation directly WITHOUT requestFullscreen!
    // Avoids Android fullscreen toast AND auto-relocks seamlessly after returning from File Picker.
    if (standaloneNow && ori?.lock) {
      try {
        await ori.lock("landscape");
        landscapeUsedFullscreenRef.current = false;
        pendingLandscapeResumeRef.current = false;
        setShowLandscapeResumeBar(false);
        document.documentElement.dataset.landscape = "1";
        setLandscapeActive(true);
        if (!silent && viewMode === "simple") {
          setViewMode("pro");
          try {
            localStorage.setItem(VIEW_KEY, "pro");
          } catch {
            // ignore
          }
        }
        if (!silent) setShowSettingsModal(false);
        return;
      } catch {
        // Some Android builds still require fullscreen before orientation.lock — fall through to Path B
      }
    }

    // PATH B: In-Browser (or PWA fallback) — Fullscreen + Orientation Lock
    const rootEl = document.documentElement as FullscreenElement;
    const doc = document as FullscreenDocument;
    try {
      if (!doc.fullscreenElement && !doc.webkitFullscreenElement) {
        if (rootEl.requestFullscreen) {
          await rootEl.requestFullscreen();
        } else if (rootEl.webkitRequestFullscreen) {
          await rootEl.webkitRequestFullscreen();
        } else {
          if (!silent) {
            setLandscapeNote("Browser ini membatasi layar penuh otomatis. Buka kunci rotasi HP untuk memiringkan layar.");
          }
          return;
        }
      }
      landscapeUsedFullscreenRef.current = true;
      try {
        await ori?.lock?.("landscape");
      } catch {
        // Fullscreen still succeeded even if orientation lock is restricted by OS
      }
      pendingLandscapeResumeRef.current = false;
      setShowLandscapeResumeBar(false);
      document.documentElement.dataset.landscape = "1";
      setLandscapeActive(true);
      if (!silent && viewMode === "simple") {
        setViewMode("pro");
        try {
          localStorage.setItem(VIEW_KEY, "pro");
        } catch {
          // ignore
        }
      }
      if (!silent) {
        setShowSettingsModal(false);
      }
    } catch {
      if (silent && wantedLandscapeRef.current) {
        // Android Chrome/PWA requires a real tap gesture after returning from File Picker
        pendingLandscapeResumeRef.current = true;
        setShowLandscapeResumeBar(true);
      } else if (!silent) {
        setLandscapeNote("Gagal masuk layar penuh. Pastikan browser mengizinkan mode layar penuh.");
      }
    }
  }, [viewMode]);

  const tryReenterLandscape = useCallback(() => {
    if (!wantedLandscapeRef.current) return;
    pendingLandscapeResumeRef.current = true;
    void handleEnterLandscape(true);
  }, [handleEnterLandscape]);

  const handleExitLandscape = useCallback(async () => {
    setLandscapeNote(null);
    wantedLandscapeRef.current = false;
    pendingLandscapeResumeRef.current = false;
    leftAppWhileLandscapeRef.current = false;
    landscapeUsedFullscreenRef.current = false;
    setShowLandscapeResumeBar(false);
    setWantedLandscape(false);
    try {
      (screen.orientation as LockableOrientation | undefined)?.unlock?.();
    } catch {
      // ignore
    }
    const doc = document as FullscreenDocument;
    try {
      if (doc.fullscreenElement && doc.exitFullscreen) {
        await doc.exitFullscreen();
      } else if (doc.webkitFullscreenElement && doc.webkitExitFullscreen) {
        await doc.webkitExitFullscreen();
      }
    } catch {
      // ignore
    }
    delete document.documentElement.dataset.landscape;
    setLandscapeActive(false);
  }, []);

  // Auto-resume Landscape when returning from Android File Picker (works instantly in PWA,
  // and on very next tap in Chrome/Brave when Android OS revoked gesture during file browsing)
  useEffect(() => {
    const onBlurOrHide = () => {
      if (wantedLandscapeRef.current) {
        leftAppWhileLandscapeRef.current = true;
      }
    };
    const onReturnToApp = () => {
      if (document.visibilityState === "hidden") {
        onBlurOrHide();
        return;
      }
      if (wantedLandscapeRef.current && leftAppWhileLandscapeRef.current) {
        leftAppWhileLandscapeRef.current = false;
        pendingLandscapeResumeRef.current = true;
        setShowLandscapeResumeBar(true);
        // Small delay lets Android Activity finish transitioning back before attempting re-lock
        window.setTimeout(() => {
          if (wantedLandscapeRef.current) {
            void handleEnterLandscape(true);
          }
        }, 120);
      }
    };
    const onFirstTapAfterPicker = (e: MouseEvent) => {
      if (!pendingLandscapeResumeRef.current || !wantedLandscapeRef.current) return;
      const target = e.target as HTMLElement | null;
      if (target?.closest('[data-exit-landscape="1"]')) {
        pendingLandscapeResumeRef.current = false;
        setShowLandscapeResumeBar(false);
        return;
      }
      pendingLandscapeResumeRef.current = false;
      setShowLandscapeResumeBar(false);
      void handleEnterLandscape(true);
    };

    window.addEventListener("blur", onBlurOrHide);
    window.addEventListener("focus", onReturnToApp);
    document.addEventListener("visibilitychange", onReturnToApp);
    document.addEventListener("click", onFirstTapAfterPicker, true);
    return () => {
      window.removeEventListener("blur", onBlurOrHide);
      window.removeEventListener("focus", onReturnToApp);
      document.removeEventListener("visibilitychange", onReturnToApp);
      document.removeEventListener("click", onFirstTapAfterPicker, true);
    };
  }, [handleEnterLandscape]);

  useEffect(() => {
    let rafId = 0;
    let lastTs = 0;
    const tick = (ts: number) => {
      const eng = engineRef.current;
      if (eng && ts - lastTs >= 33) {
        lastTs = ts;
        const playing = eng.getIsPlaying();
        setIsPlaying(playing);
        setCurrentTime(eng.getCurrentTime());
        setStemLevels(playing ? eng.getStemLevels() : {});
      }
      rafId = requestAnimationFrame(tick);
    };
    rafId = requestAnimationFrame(tick);
    return () => cancelAnimationFrame(rafId);
  }, []);

  useEffect(() => {
    setStudioFxBypass(false);
    engineRef.current?.setFxBypass(false);
    engineRef.current?.setEq(eq);
  }, [eq]);

  useEffect(() => {
    setStudioFxBypass(false);
    engineRef.current?.setFxBypass(false);
    engineRef.current?.setFx(fx);
  }, [fx]);

  useEffect(() => {
    setStudioFxBypass(false);
    engineRef.current?.setFxBypass(false);
    engineRef.current?.setSpeedAndPitch(speed, pitch);
  }, [speed, pitch]);

  useEffect(() => {
    engineRef.current?.setFxBypass(studioFxBypass);
  }, [studioFxBypass]);

  const hasStudioMasterFx = useMemo(
    () =>
      eq.bass !== 0 ||
      eq.mid !== 0 ||
      eq.treble !== 0 ||
      fx.reverbWet > 0.005 ||
      fx.karaokeCenterCut ||
      Math.abs(speed - 1) > 0.005 ||
      Math.abs(pitch) > 0.05,
    [eq, fx, speed, pitch]
  );

  useEffect(() => {
    engineRef.current?.setLoop(loopEnabled, trimStart, trimEnd);
  }, [loopEnabled, trimStart, trimEnd]);

  // Auto-save Studio edit draft per song (400ms debounced, max 5 songs in localStorage)
  useEffect(() => {
    const snap = buildCurrentDraftSnapshot();
    if (!snap) {
      setDraftSavedNotice(false);
      return;
    }
    const timer = window.setTimeout(() => {
      if (snap.meaningful) {
        setStudioDrafts(saveStudioDraft(snap.draft));
        setDraftSavedNotice(true);
      } else {
        setStudioDrafts((prev) =>
          prev.some((d) => d.draftKey === snap.draft.draftKey)
            ? deleteStudioDraft(snap.draft.fileName)
            : prev
        );
        setDraftSavedNotice(false);
      }
    }, 400);
    return () => window.clearTimeout(timer);
  }, [buildCurrentDraftSnapshot]);

  // Flush draft synchronously on pagehide & warn before accidental refresh/close while editing
  useEffect(() => {
    const flushDraftNow = () => {
      const snap = buildCurrentDraftSnapshot();
      if (snap && snap.meaningful) {
        saveStudioDraft(snap.draft);
      }
    };
    const handleBeforeUnload = (e: BeforeUnloadEvent) => {
      const snap = buildCurrentDraftSnapshot();
      if (!snap || !snap.meaningful) return;
      saveStudioDraft(snap.draft);
      if (exportedRevisionRef.current === snap.signature) return;
      e.preventDefault();
      e.returnValue = "";
    };
    window.addEventListener("pagehide", flushDraftNow);
    window.addEventListener("beforeunload", handleBeforeUnload);
    return () => {
      window.removeEventListener("pagehide", flushDraftNow);
      window.removeEventListener("beforeunload", handleBeforeUnload);
    };
  }, [buildCurrentDraftSnapshot]);

  useEffect(() => {
    engineRef.current?.setMetronome(metronomeOn, customBpm);
  }, [metronomeOn, customBpm]);

  useEffect(() => {
    separationModeRef.current = separationMode;
  }, [separationMode]);

  useEffect(() => {
    if (zoom === 1) {
      timelineScrollersRef.current.forEach((el) => {
        el.scrollLeft = 0;
      });
    }
  }, [zoom]);

  const registerTimelineScroller = useCallback((id: string, el: HTMLDivElement | null) => {
    if (el) {
      timelineScrollersRef.current.set(id, el);
    } else {
      timelineScrollersRef.current.delete(id);
    }
  }, []);

  const registerRulerScroller = useCallback(
    (el: HTMLDivElement | null) => {
      registerTimelineScroller("ruler", el);
    },
    [registerTimelineScroller]
  );

  const handleTimelineScroll = useCallback((scrollLeft: number, source: HTMLDivElement) => {
    timelineScrollersRef.current.forEach((el) => {
      if (el !== source && Math.abs(el.scrollLeft - scrollLeft) > 1) {
        el.scrollLeft = scrollLeft;
      }
    });
  }, []);

  const handlePlaylistBeforePlay = useCallback(() => {
    const eng = engineRef.current;
    if (eng && eng.getIsPlaying()) {
      eng.pause();
      setIsPlaying(false);
    }
  }, []);

  const togglePlay = useCallback(async () => {
    const eng = engineRef.current;
    if (!eng || tracks.length === 0) return;
    if (eng.getIsPlaying()) {
      eng.pause();
      setIsPlaying(false);
    } else {
      playlistPlayerRef.current?.pause();
      const startPos =
        loopEnabled && (currentTime < trimStart || currentTime >= trimEnd) ? trimStart : undefined;
      await eng.play(startPos);
      setIsPlaying(true);
    }
  }, [tracks.length, loopEnabled, currentTime, trimStart, trimEnd]);

  const handleSeek = useCallback((time: number) => {
    engineRef.current?.seek(time);
    setCurrentTime(time);
  }, []);

  const handleSetTrimStart = useCallback(
    (next: number) => {
      if (duration <= 0) return;
      recordUndoPoint("drag:trimStart");
      const clamped = Math.max(0, Math.min(Math.max(0, trimEnd - 0.5), next));
      setTrimStart(clamped);
    },
    [duration, trimEnd, recordUndoPoint]
  );

  const handleSetTrimEnd = useCallback(
    (next: number) => {
      if (duration <= 0) return;
      recordUndoPoint("drag:trimEnd");
      const clamped = Math.min(duration, Math.max(Math.min(duration, trimStart + 0.5), next));
      setTrimEnd(clamped);
    },
    [duration, trimStart, recordUndoPoint]
  );

  const handleNudgeTrimStart = useCallback(
    (delta: number) => {
      if (duration <= 0) return;
      recordUndoPoint("nudge:trimStart");
      setTrimStart((prev) =>
        Math.max(0, Math.min(Math.max(0, trimEnd - 0.5), Number((prev + delta).toFixed(2))))
      );
    },
    [duration, trimEnd, recordUndoPoint]
  );

  const handleNudgeTrimEnd = useCallback(
    (delta: number) => {
      if (duration <= 0) return;
      recordUndoPoint("nudge:trimEnd");
      setTrimEnd((prev) =>
        Math.min(duration, Math.max(Math.min(duration, trimStart + 0.5), Number((prev + delta).toFixed(2))))
      );
    },
    [duration, trimStart, recordUndoPoint]
  );

  const handleMarkTrimStart = useCallback(() => {
    if (duration <= 0.5) return;
    recordUndoPoint("mark:trimStart");
    const now = engineRef.current?.getCurrentTime() ?? currentTime;
    const clampedA = Math.max(0, Math.min(duration - 0.5, Number(now.toFixed(2))));
    setTrimStart(clampedA);
    if (trimEnd <= clampedA + 0.5) {
      setTrimEnd(duration);
    }
  }, [duration, currentTime, trimEnd, recordUndoPoint]);

  const handleMarkTrimEnd = useCallback(() => {
    if (duration <= 0.5) return;
    recordUndoPoint("mark:trimEnd");
    const now = engineRef.current?.getCurrentTime() ?? currentTime;
    const clampedB = Math.min(duration, Math.max(0.5, Number(now.toFixed(2))));
    setTrimEnd(clampedB);
    if (trimStart >= clampedB - 0.5) {
      setTrimStart(0);
    }
  }, [duration, currentTime, trimStart, recordUndoPoint]);

  const handlePreviewTrimSegment = useCallback(async () => {
    const eng = engineRef.current;
    if (!eng || tracks.length === 0 || duration <= 0) return;
    eng.unlock();
    playlistPlayerRef.current?.pause();
    const safeStart = Math.max(0, Math.min(duration - 0.2, trimStart));
    const safeEnd = Math.min(duration, Math.max(safeStart + 0.5, trimEnd));
    setLoopEnabled(true);
    eng.setLoop(true, safeStart, safeEnd);
    await eng.play(safeStart);
    setCurrentTime(safeStart);
    setIsPlaying(true);
  }, [tracks.length, duration, trimStart, trimEnd]);

  const updateTracks = useCallback((updater: (prev: StemTrack[]) => StemTrack[]) => {
    setTracks((prev) => {
      const next = updater(prev);
      engineRef.current?.updateTrackMixer(next);
      return next;
    });
  }, []);

  const canUseProCutter = tracks.length > 1;
  const effectiveCutterScope: "global" | "pro" = canUseProCutter ? cutterScope : "global";

  const activeProTrack = useMemo(() => {
    if (tracks.length === 0) return null;
    return tracks.find((t) => t.key === selectedProTrackKey) ?? tracks[0];
  }, [tracks, selectedProTrackKey]);

  const editedProTrackCount = useMemo(
    () => tracks.filter((t) => hasTrackCustomEdits(t, duration)).length,
    [tracks, duration]
  );

  useEffect(() => {
    if (!canUseProCutter && cutterScope === "pro") {
      setCutterScope("global");
    }
    if (canUseProCutter && proLockNotice) {
      setProLockNotice(false);
    }
  }, [canUseProCutter, cutterScope, proLockNotice]);

  useEffect(() => {
    if (tracks.length > 0 && (!selectedProTrackKey || !tracks.some((t) => t.key === selectedProTrackKey))) {
      setSelectedProTrackKey(tracks[0].key);
    }
  }, [tracks, selectedProTrackKey]);

  const handleTrackClipStart = useCallback(
    (key: StemKey, nextStart: number) => {
      if (duration <= 0) return;
      recordUndoPoint(`drag:clipStart:${key}`);
      updateTracks((prev) =>
        prev.map((t) => {
          if (t.key !== key) return t;
          const curEnd = t.clipEnd ?? duration;
          const clamped = Math.max(0, Math.min(Math.max(0, curEnd - 0.5), Number(nextStart.toFixed(2))));
          return { ...t, clipStart: clamped };
        })
      );
    },
    [duration, updateTracks, recordUndoPoint]
  );

  const handleTrackClipEnd = useCallback(
    (key: StemKey, nextEnd: number) => {
      if (duration <= 0) return;
      recordUndoPoint(`drag:clipEnd:${key}`);
      updateTracks((prev) =>
        prev.map((t) => {
          if (t.key !== key) return t;
          const curStart = t.clipStart ?? 0;
          const clamped = Math.min(duration, Math.max(Math.min(duration, curStart + 0.5), Number(nextEnd.toFixed(2))));
          return { ...t, clipEnd: clamped };
        })
      );
    },
    [duration, updateTracks, recordUndoPoint]
  );

  const handleNudgeTrackClip = useCallback(
    (key: StemKey, edge: "start" | "end", delta: number) => {
      if (duration <= 0) return;
      recordUndoPoint(`nudge:clip:${key}:${edge}`);
      updateTracks((prev) =>
        prev.map((t) => {
          if (t.key !== key) return t;
          const curStart = t.clipStart ?? 0;
          const curEnd = t.clipEnd ?? duration;
          if (edge === "start") {
            const next = Math.max(0, Math.min(Math.max(0, curEnd - 0.5), Number((curStart + delta).toFixed(2))));
            return { ...t, clipStart: next };
          }
          const next = Math.min(duration, Math.max(Math.min(duration, curStart + 0.5), Number((curEnd + delta).toFixed(2))));
          return { ...t, clipEnd: next };
        })
      );
    },
    [duration, updateTracks, recordUndoPoint]
  );

  const handleMarkTrackClipAtCurrent = useCallback(
    (key: StemKey, edge: "start" | "end") => {
      if (duration <= 0.5) return;
      recordUndoPoint(`mark:clip:${key}:${edge}`);
      const now = Number((engineRef.current?.getCurrentTime() ?? currentTime).toFixed(2));
      updateTracks((prev) =>
        prev.map((t) => {
          if (t.key !== key) return t;
          const curStart = t.clipStart ?? 0;
          const curEnd = t.clipEnd ?? duration;
          if (edge === "start") {
            const clampedA = Math.max(0, Math.min(duration - 0.5, now));
            return {
              ...t,
              clipStart: clampedA,
              clipEnd: curEnd <= clampedA + 0.5 ? duration : curEnd,
            };
          }
          const clampedB = Math.min(duration, Math.max(0.5, now));
          return {
            ...t,
            clipStart: curStart >= clampedB - 0.5 ? 0 : curStart,
            clipEnd: clampedB,
          };
        })
      );
    },
    [duration, currentTime, updateTracks, recordUndoPoint]
  );

  const handleAddTrackMiddleCut = useCallback(
    (key: StemKey) => {
      if (duration <= 1) return;
      recordUndoPoint(`addCut:${key}`);
      const now = Number((engineRef.current?.getCurrentTime() ?? currentTime).toFixed(2));
      updateTracks((prev) =>
        prev.map((t) => {
          if (t.key !== key) return t;
          const winStart = t.clipStart ?? 0;
          const winEnd = t.clipEnd ?? duration;
          const span = winEnd - winStart;
          if (span < 1.2) return t;
          const defaultLen = Math.min(4, Math.max(1, Number((span * 0.2).toFixed(1))));
          let cutStart = Math.max(winStart + 0.2, Math.min(winEnd - defaultLen - 0.2, now));
          if (!Number.isFinite(cutStart) || cutStart < winStart) cutStart = winStart + 0.2;
          const cutEnd = Math.min(winEnd - 0.1, Number((cutStart + defaultLen).toFixed(2)));
          if (cutEnd - cutStart < 0.4) return t;
          const id = `cut_${Date.now()}_${Math.random().toString(36).slice(2, 6)}`;
          return {
            ...t,
            cutRegions: [...(t.cutRegions ?? []), { id, start: Number(cutStart.toFixed(2)), end: cutEnd }],
          };
        })
      );
    },
    [duration, currentTime, updateTracks, recordUndoPoint]
  );

  const handleUpdateTrackMiddleCut = useCallback(
    (key: StemKey, cutId: string, field: "start" | "end", value: number) => {
      if (duration <= 0) return;
      recordUndoPoint(`drag:cut:${key}:${cutId}:${field}`);
      updateTracks((prev) =>
        prev.map((t) => {
          if (t.key !== key) return t;
          const winStart = t.clipStart ?? 0;
          const winEnd = t.clipEnd ?? duration;
          const nextCuts = (t.cutRegions ?? []).map((c) => {
            if (c.id !== cutId) return c;
            if (field === "start") {
              return {
                ...c,
                start: Math.max(winStart, Math.min(c.end - 0.4, Number(value.toFixed(2)))),
              };
            }
            return {
              ...c,
              end: Math.min(winEnd, Math.max(c.start + 0.4, Number(value.toFixed(2)))),
            };
          });
          return { ...t, cutRegions: nextCuts };
        })
      );
    },
    [duration, updateTracks, recordUndoPoint]
  );

  const handleRemoveTrackMiddleCut = useCallback(
    (key: StemKey, cutId: string) => {
      recordUndoPoint(`removeCut:${key}:${cutId}`);
      updateTracks((prev) =>
        prev.map((t) =>
          t.key === key
            ? { ...t, cutRegions: (t.cutRegions ?? []).filter((c) => c.id !== cutId) }
            : t
        )
      );
    },
    [updateTracks, recordUndoPoint]
  );

  const handleResetTrackEdits = useCallback(
    (key: StemKey) => {
      recordUndoPoint(`resetTrack:${key}`);
      updateTracks((prev) =>
        prev.map((t) =>
          t.key === key ? { ...t, clipStart: 0, clipEnd: duration, cutRegions: [] } : t
        )
      );
    },
    [duration, updateTracks, recordUndoPoint]
  );

  const handleResetAllTrackEdits = useCallback(() => {
    recordUndoPoint("resetAllTracks");
    updateTracks((prev) =>
      prev.map((t) => ({ ...t, clipStart: 0, clipEnd: duration, cutRegions: [] }))
    );
  }, [duration, updateTracks, recordUndoPoint]);

  const handlePreviewProTrackSegment = useCallback(async () => {
    const eng = engineRef.current;
    if (!eng || !activeProTrack || duration <= 0) return;
    eng.unlock();
    playlistPlayerRef.current?.pause();
    const startPos = Math.max(0, Math.min(duration - 0.2, (activeProTrack.clipStart ?? 0) > 1.5 ? (activeProTrack.clipStart ?? 0) - 1.5 : 0));
    await eng.play(startPos);
    setCurrentTime(startPos);
    setIsPlaying(true);
  }, [activeProTrack, duration]);

  useEffect(() => {
    const onKeyDown = (e: KeyboardEvent) => {
      if (e.key === "Escape" && showProResetConfirmModal) {
        setShowProResetConfirmModal(false);
        return;
      }
      if (e.key === "Escape" && completionModal) {
        setCompletionModal(null);
        return;
      }
      const targetEl = e.target as HTMLElement | null;
      const tag = targetEl?.tagName;
      const inputType = tag === "INPUT" ? (targetEl as HTMLInputElement).type : "";
      const isTextTyping =
        tag === "TEXTAREA" ||
        (tag === "INPUT" &&
          inputType !== "range" &&
          inputType !== "checkbox" &&
          inputType !== "radio" &&
          inputType !== "button");
      const hasBlockingModal =
        showSettingsModal ||
        showCloudConfirmModal ||
        showMobileLocalWarning ||
        showProResetConfirmModal ||
        completionModal !== null;

      // CapCut-style Undo / Redo (Ctrl+Z / Cmd+Z, Ctrl+Y / Ctrl+Shift+Z / Cmd+Shift+Z)
      if ((e.ctrlKey || e.metaKey) && !e.altKey && viewMode !== "playlist") {
        if (!hasBlockingModal && !isTextTyping) {
          const lower = e.key.toLowerCase();
          if (lower === "z" && !e.shiftKey) {
            if (undoStackRef.current.length > 0) {
              e.preventDefault();
              handleUndo();
            }
            return;
          }
          if (lower === "y" || (lower === "z" && e.shiftKey)) {
            if (redoStackRef.current.length > 0) {
              e.preventDefault();
              handleRedo();
            }
            return;
          }
        }
        return;
      }

      if (
        isTextTyping ||
        hasBlockingModal ||
        e.ctrlKey ||
        e.metaKey ||
        e.altKey
      ) {
        return;
      }
      if (viewMode === "playlist") {
        if (e.code === "Space") {
          e.preventDefault();
          playlistPlayerRef.current?.togglePlay();
        }
        return;
      }
      if (e.code === "Space") {
        e.preventDefault();
        togglePlay();
      } else if (e.key.toLowerCase() === "r") {
        handleSeek(loopEnabled ? trimStart : 0);
      } else if (e.key.toLowerCase() === "l") {
        setLoopEnabled((prev) => !prev);
      } else if (e.key.toLowerCase() === "c") {
        setMetronomeOn((prev) => !prev);
      } else if (e.key === "[" && tracks.length > 0 && duration > 0.5) {
        e.preventDefault();
        if (effectiveCutterScope === "pro" && inspector === "cutter" && activeProTrack) {
          handleMarkTrackClipAtCurrent(activeProTrack.key, "start");
        } else {
          handleMarkTrimStart();
        }
      } else if (e.key === "]" && tracks.length > 0 && duration > 0.5) {
        e.preventDefault();
        if (effectiveCutterScope === "pro" && inspector === "cutter" && activeProTrack) {
          handleMarkTrackClipAtCurrent(activeProTrack.key, "end");
        } else {
          handleMarkTrimEnd();
        }
      }
    };
    window.addEventListener("keydown", onKeyDown);
    return () => window.removeEventListener("keydown", onKeyDown);
  }, [
    viewMode,
    togglePlay,
    handleSeek,
    handleMarkTrimStart,
    handleMarkTrimEnd,
    handleMarkTrackClipAtCurrent,
    handleUndo,
    handleRedo,
    effectiveCutterScope,
    inspector,
    activeProTrack,
    tracks.length,
    duration,
    loopEnabled,
    trimStart,
    showSettingsModal,
    showCloudConfirmModal,
    showMobileLocalWarning,
    showProResetConfirmModal,
    completionModal,
  ]);

  const applyMixPreset = (preset: "full" | "karaoke" | "acapella" | "rhythm") => {
    recordUndoPoint(`preset:${preset}`);
    updateTracks((prev) =>
      prev.map((t) => {
        if (preset === "full") return { ...t, muted: false, solo: false };
        if (preset === "karaoke") return { ...t, muted: t.key === "vocals", solo: false };
        if (preset === "acapella") return { ...t, muted: false, solo: t.key === "vocals" };
        return { ...t, muted: !(t.key === "drums" || t.key === "bass"), solo: false };
      })
    );
  };

  const getFileCacheKey = (file: File) => `${file.name}:${file.size}:${file.lastModified}`;

  const persistCloudMp3History = useCallback(
    (
      session: {
        fileKey: string;
        title: string;
        modeStems: Partial<Record<SeparationMode, Record<string, string>>>;
        rawMp3ByUrl: Map<string, ArrayBuffer>;
      },
      activeMode: SeparationMode,
      maxDur: number,
      meta: AudioMetrics
    ) => {
      const mp3Blobs: Partial<Record<StemKey, Blob>> & { other4s?: Blob } = {};
      const collectFrom = (map?: Record<string, string>, is4Stem = false) => {
        if (!map) return;
        for (const [k, rel] of Object.entries(map)) {
          const fullUrl = rel.startsWith("http") ? rel : `${normalizedBaseUrl}${rel}`;
          const raw = session.rawMp3ByUrl.get(fullUrl);
          if (!raw) continue;
          const blob = new Blob([raw], { type: "audio/mpeg" });
          if (is4Stem && k === "other") {
            mp3Blobs.other4s = blob;
          } else {
            mp3Blobs[k as StemKey] = blob;
          }
        }
      };
      collectFrom(session.modeStems["2stems"], false);
      collectFrom(session.modeStems["4stems"], true);
      collectFrom(session.modeStems["6stems"], false);

      if (Object.keys(mp3Blobs).length === 0) return;

      void saveCloudMp3HistorySession({
        fileName: session.title,
        fileKey: session.fileKey,
        preferredMode: activeMode,
        duration: maxDur,
        bpm: meta.bpm,
        musicalKey: meta.musicalKey,
        mp3Blobs,
      }).then((updatedList) => {
        setLocalHistory(updatedList);
        setHistory((prev) => {
          const next = prev.filter((h) => h.fileName !== session.title);
          if (next.length !== prev.length) {
            try {
              localStorage.setItem(HISTORY_KEY, JSON.stringify(next));
            } catch {
              // ignore
            }
          }
          return next;
        });
      });
    },
    [normalizedBaseUrl]
  );

  const handleSeparationModeChange = async (nextMode: SeparationMode) => {
    const prevMode = separationModeRef.current;
    setSeparationMode(nextMode);
    separationModeRef.current = nextMode;

    // 1) Cloud All-in-One session: switch 2 / 4 / 6 Track live with 0 extra AI compute
    const cloudSession = cloudSessionRef.current;
    if (cloudSession && projectSource === "TERPISAH" && switchingMode === null) {
      const targetStemMap = cloudSession.modeStems[nextMode];
      if (targetStemMap) {
        engineRef.current?.unlock();
        setSwitchingMode(nextMode);
        setErrorMessage(null);
        try {
          const loaded = await loadRemoteStems(targetStemMap, cloudSession.title, {
            preservePlayback: true,
            cacheMap: cloudSession.decodedByUrl,
            rawMp3Map: cloudSession.rawMp3ByUrl,
          });
          if (loaded) {
            setStatusMessage(
              nextMode === "2stems"
                ? "Beralih ke 2 Track (Vokal & Instrumen · 0 kredit tambahan)."
                : nextMode === "4stems"
                ? "Beralih ke 4 Track (Vokal, Drum, Bass, Instrumen · 0 kredit tambahan)."
                : "Beralih ke 6 Track (Vokal, Drum, Bass, Gitar, Piano, Lainnya · 0 kredit tambahan)."
            );
            persistCloudMp3History(cloudSession, nextMode, loaded.maxDur, loaded.detected);
          }
        } finally {
          setSwitchingMode(null);
        }
        return;
      }

      // Legacy Cloud history item without 6stems map: never leave pill out of sync
      setSeparationMode(prevMode);
      separationModeRef.current = prevMode;
      setErrorMessage(
        "Riwayat lama ini belum menyimpan 6 Track. Klik 'Ganti Audio' lalu 'Pisah Vokal AI' untuk memisahkan ulang ke 6 Track."
      );
      return;
    }

    // 2) Browser AI / Permanent Local History session: instant 0ms switch OR on-demand desktop 6-Track upgrade ($0)
    const cached = separatedCacheRef.current;
    if (cached && projectSource === "TERPISAH") {
      const targetList =
        nextMode === "2stems"
          ? cached.tracks2
          : nextMode === "6stems"
          ? cached.tracks6
          : cached.tracks4;
      if (targetList) {
        const eng = engineRef.current;
        const nextTracks = targetList.map((t) => ({ ...t }));
        const wasPlaying = eng?.getIsPlaying() ?? false;
        const pos = eng?.getCurrentTime() ?? currentTime;
        eng?.setTracks(nextTracks);
        setTracks(nextTracks);
        clearStudioUndoHistory();
        setErrorMessage(null);
        if (eng) {
          eng.seek(pos);
          if (wasPlaying) {
            void eng.play(pos);
          }
        }
        setStatusMessage(
          nextMode === "2stems"
            ? "Beralih instan ke 2 Track (Vokal & Instrumen)."
            : nextMode === "6stems"
            ? "Beralih instan ke 6 Track (Vokal, Drum, Bass, Gitar, Piano, Lainnya)."
            : "Beralih instan ke 4 Track (Vokal, Drum, Bass, Instrumen)."
        );
        return;
      }

      if (nextMode === "6stems" && !isMobileClient) {
        const eng = engineRef.current;
        const mixBuf =
          sourceBufferRef.current ??
          (uploadedFile
            ? null
            : eng
            ? reconstructMixBuffer(eng.ensureContext(), cached.tracks4 ?? cached.tracks2 ?? tracks)
            : null);
        if (uploadedFile || mixBuf) {
          setErrorMessage(null);
          await runBrowserSeparation(
            uploadedFile,
            mixBuf,
            "6stems",
            "Memisahkan 6 Track (Gitar & Piano) secara lokal di browser...",
            { fileKey: cached.fileKey, fileName: projectTitle }
          );
          return;
        }
      }

      // Target stem mode not present and cannot be upgraded automatically: revert pill so UI stays accurate
      setSeparationMode(prevMode);
      separationModeRef.current = prevMode;
      setErrorMessage(
        "Riwayat ini baru menyimpan 2 & 4 Track. Klik 'Ganti Audio' lalu 'Pisah Vokal AI' dengan file lagu asli untuk membuat 6 Track."
      );
    }
  };

  const handleFileImport = async (file: File | null) => {
    if (!file) return;
    const maxMb = 50;
    const validation = await validateAudioFileClient(file, maxMb);
    if (!validation.ok) {
      setErrorMessage(validation.error ?? "File audio tidak valid.");
      return;
    }

    setErrorMessage(null);
    setIsLoadingAudio(true);
    setUploadedFile(file);
    separatedCacheRef.current = null;
    cloudSessionRef.current = null;

    try {
      const eng = engineRef.current;
      if (!eng) throw new Error("Pemutar audio belum siap.");
      const arrayBuf = await file.arrayBuffer();
      const audioBuf = await eng.decodeArrayBuffer(arrayBuf);
      sourceBufferRef.current = audioBuf;
      const detected = analyzeAudioMetrics(audioBuf);
      setMetrics(detected);
      setCustomBpm(detected.bpm);

      const preset = STEM_PRESETS.original;
      const masterTrack: StemTrack = {
        key: "original",
        label: file.name.replace(/\.[^.]+$/, ""),
        subtitle: `${(file.size / (1024 * 1024)).toFixed(2)} MB · ${detected.bpm} BPM · ${detected.musicalKey}`,
        color: preset.color,
        downloadName: `${file.name.replace(/\.[^.]+$/, "")}.wav`,
        buffer: audioBuf,
        peaks: extractPeaks(audioBuf, 640),
        volume: 0.95,
        pan: 0,
        muted: false,
        solo: false,
      };

      const savedLocalDraft = getStudioDraft(file.name);
      const hasLocalDraft = Boolean(savedLocalDraft && savedLocalDraft.trackEdits.original);
      const readyTracks = hasLocalDraft && savedLocalDraft
        ? applyDraftToTracks([masterTrack], savedLocalDraft, audioBuf.duration)
        : [masterTrack];

      eng.setTracks(readyTracks);
      if (hasLocalDraft) {
        eng.updateTrackMixer(readyTracks);
      }
      setTracks(readyTracks);
      clearStudioUndoHistory();
      exportedRevisionRef.current = null;
      setDuration(audioBuf.duration);
      setCurrentTime(0);
      if (hasLocalDraft && savedLocalDraft) {
        const safeStart = Math.max(0, Math.min(Math.max(0, audioBuf.duration - 0.5), savedLocalDraft.trimStart));
        const safeEnd =
          savedLocalDraft.trimEnd > safeStart + 0.4
            ? Math.min(audioBuf.duration, savedLocalDraft.trimEnd)
            : audioBuf.duration;
        setTrimStart(safeStart);
        setTrimEnd(safeEnd);
        setLoopEnabled(savedLocalDraft.loopEnabled);
        setCutterScope("global");
        setEq({ ...savedLocalDraft.eq });
        setFx({ ...savedLocalDraft.fx });
        setSpeed(savedLocalDraft.speed);
        setPitch(savedLocalDraft.pitch);
        setStatusMessage("Draft editan terakhir berhasil dipulihkan.");
      } else {
        setTrimStart(0);
        setTrimEnd(audioBuf.duration);
        setLoopEnabled(false);
        setCutterScope("global");
        setEq({ bass: 0, mid: 0, treble: 0 });
        setFx((prev) => ({ ...prev, reverbWet: 0, karaokeCenterCut: false }));
        setSpeed(1.0);
        setPitch(0);
      }
      setIsPlaying(false);
      setProjectTitle(file.name);
      setProjectSource("LOKAL");
      setWorkspaceView("mixer");
      setJobStatus("idle");
    } catch {
      setErrorMessage("Gagal membaca file audio. Pastikan file tidak rusak.");
    } finally {
      setIsLoadingAudio(false);
    }
  };

  const loadRemoteStems = useCallback(
    async (
      stemMap: Record<string, string>,
      title: string,
      options?: {
        autoPlay?: boolean;
        preservePlayback?: boolean;
        cacheMap?: Map<string, StemTrack>;
        rawMp3Map?: Map<string, ArrayBuffer>;
      }
    ): Promise<{ loaded: StemTrack[]; detected: AudioMetrics; maxDur: number } | null> => {
      const eng = engineRef.current;
      if (!eng) return null;

      const lowMem = isLikelyMobileDevice();
      const autoPlay = options?.autoPlay ?? false;
      const preservePlayback = options?.preservePlayback ?? false;
      const cacheMap = options?.cacheMap;
      const rawMp3Map = options?.rawMp3Map;

      if (lowMem) {
        // Free original decoded buffer (~45 MB) before loading separated stems on mobile
        sourceBufferRef.current = null;
      }

      const wasPlaying = preservePlayback ? eng.getIsPlaying() : false;
      const prevPos = preservePlayback ? eng.getCurrentTime() : 0;

      setIsLoadingAudio(true);
      setLoadingAudioLabel("Menyiapkan track audio...");
      setErrorMessage(null);
      try {
        const orderedKeys: StemKey[] = [
          "vocals",
          "instrumental",
          "drums",
          "bass",
          "guitar",
          "piano",
          "other",
        ];
        const entries = orderedKeys
          .filter((k) => Boolean(stemMap[k]))
          .map((k) => [k, stemMap[k]] as [StemKey, string]);

        if (entries.length === 0) throw new Error("Hasil pemisahan tidak ditemukan.");

        const neededUrls = new Set<string>();
        const total = entries.length;
        let downloadedCount = 0;

        const fetchRawWithTimeout = async (url: string, headers: HeadersInit): Promise<Response> => {
          const controller = new AbortController();
          const timer = setTimeout(() => controller.abort(), 35000);
          try {
            return await fetch(url, { headers, signal: controller.signal });
          } catch (err) {
            if (err instanceof DOMException && err.name === "AbortError") {
              throw new Error("Koneksi unduh track timeout (>35 detik). Coba tekan mode track lagi.");
            }
            throw err;
          } finally {
            clearTimeout(timer);
          }
        };

        // Step 1: Fetch all missing compressed MP3s in parallel (tiny ~3 MB each, fast over HTTP/2!)
        const sharedAuthHeaders = await getCloudAuthHeaders();
        const rawItems = await Promise.all(
          entries.map(async ([key, relOrAbsUrl]) => {
            const fullUrl = relOrAbsUrl.startsWith("http")
              ? relOrAbsUrl
              : `${normalizedBaseUrl}${relOrAbsUrl}`;
            neededUrls.add(fullUrl);

            const cachedTrack = cacheMap?.get(fullUrl);
            if (cachedTrack) {
              downloadedCount += 1;
              return { key, fullUrl, cachedTrack, rawBuf: null as ArrayBuffer | null };
            }

            const cachedRaw = rawMp3Map?.get(fullUrl);
            if (cachedRaw) {
              downloadedCount += 1;
              return { key, fullUrl, cachedTrack: null as StemTrack | null, rawBuf: cachedRaw };
            }

            setLoadingAudioLabel(`Mengunduh track (${downloadedCount}/${total})...`);
            let res = await fetchRawWithTimeout(fullUrl, sharedAuthHeaders);
            if (res.status === 403) {
              const freshHeaders = await getCloudAuthHeaders(true);
              res = await fetchRawWithTimeout(fullUrl, freshHeaders);
            }
            if (res.status === 404) {
              throw new Error(
                "File sementara di cloud sudah kedaluwarsa (>30 menit). Silakan unggah ulang lagu untuk memisahkan lagi."
              );
            }
            if (!res.ok) throw new Error(`Gagal memuat track ${key} (HTTP ${res.status})`);
            const buf = await res.arrayBuffer();
            rawMp3Map?.set(fullUrl, buf);
            downloadedCount += 1;
            setLoadingAudioLabel(`Mengunduh track (${downloadedCount}/${total})...`);
            return { key, fullUrl, cachedTrack: null as StemTrack | null, rawBuf: buf };
          })
        );

        // Step 2: Decode AudioBuffers (sequentially on mobile to keep peak RAM tiny, parallel on desktop)
        const buildTrack = async (
          item: { key: StemKey; fullUrl: string; cachedTrack: StemTrack | null; rawBuf: ArrayBuffer | null },
          idx: number
        ): Promise<StemTrack> => {
          if (item.cachedTrack) {
            return { ...item.cachedTrack, key: item.key };
          }
          const preset = STEM_PRESETS[item.key];
          setLoadingAudioLabel(`Memuat gelombang ${idx + 1}/${total} (${preset.label})...`);
          const decoded = await eng.decodeArrayBuffer(item.rawBuf!);
          const built: StemTrack = {
            key: item.key,
            label: preset.label,
            subtitle: preset.subtitle,
            color: preset.color,
            downloadUrl: item.fullUrl,
            downloadName: preset.downloadName,
            buffer: decoded,
            peaks: extractPeaks(decoded, 640),
            volume: 0.95,
            pan: 0,
            muted: false,
            solo: false,
          };
          cacheMap?.set(item.fullUrl, built);
          return built;
        };

        let loaded: StemTrack[];
        if (lowMem) {
          loaded = [];
          for (let i = 0; i < rawItems.length; i++) {
            loaded.push(await buildTrack(rawItems[i], i));
          }
          // Trim non-active heavy PCM buffers on mobile (compressed ~3MB MP3 stays in rawMp3Map for 0-byte re-switch!)
          if (cacheMap) {
            for (const url of Array.from(cacheMap.keys())) {
              if (!neededUrls.has(url)) cacheMap.delete(url);
            }
          }
        } else {
          loaded = await Promise.all(rawItems.map((it, i) => buildTrack(it, i)));
        }

        const maxDur = loaded.reduce((m, t) => Math.max(m, t.buffer.duration), 0);
        const refBuf =
          loaded.find((t) => t.key === "instrumental" || t.key === "drums")?.buffer ?? loaded[0].buffer;
        const detected = analyzeAudioMetrics(refBuf);
        setMetrics(detected);
        setCustomBpm(detected.bpm);

        eng.setTracks(loaded);
        setTracks(loaded);
        clearStudioUndoHistory();
        setDuration(maxDur);
        const resumePos = preservePlayback ? Math.min(prevPos, Math.max(0, maxDur - 0.1)) : 0;
        setCurrentTime(resumePos);
        if (!preservePlayback) {
          setTrimStart(0);
          setTrimEnd(maxDur);
        }
        setProjectTitle(title);
        setProjectSource("TERPISAH");
        setWorkspaceView("mixer");
        setFx((prev) => ({ ...prev, karaokeCenterCut: false }));

        if (preservePlayback) {
          eng.seek(resumePos);
          if (wasPlaying) {
            try {
              await eng.play(resumePos);
              setIsPlaying(true);
            } catch {
              setIsPlaying(false);
            }
          } else {
            setIsPlaying(false);
          }
        } else if (autoPlay) {
          try {
            playlistPlayerRef.current?.pause();
            await eng.play(0);
            setIsPlaying(true);
          } catch {
            setIsPlaying(false);
          }
        } else {
          setIsPlaying(false);
        }

        return { loaded, detected, maxDur };
      } catch (err) {
        setErrorMessage(err instanceof Error ? err.message : "Gagal memuat hasil dari server.");
        return null;
      } finally {
        setIsLoadingAudio(false);
        setLoadingAudioLabel("Memuat gelombang suara...");
      }
    },
    [normalizedBaseUrl, getCloudAuthHeaders, clearStudioUndoHistory]
  );

  const runBrowserSeparation = async (
    targetFile: File | null,
    overrideBuffer: AudioBuffer | null,
    targetMode: SeparationMode,
    introMessage = "Menyiapkan AI HTDemucs di browser...",
    fallbackMeta?: { fileKey: string; fileName: string }
  ) => {
    const modeForBrowser: SeparationMode =
      targetMode === "6stems" && isLikelyMobileDevice() ? "4stems" : targetMode;
    const resolvedTitle = targetFile ? targetFile.name : fallbackMeta?.fileName || projectTitle;
    const fileKey = targetFile
      ? getFileCacheKey(targetFile)
      : fallbackMeta?.fileKey || `local:${resolvedTitle}`;

    const existingCache =
      separatedCacheRef.current?.fileKey === fileKey ? separatedCacheRef.current : null;
    const cachedList = existingCache
      ? modeForBrowser === "2stems"
        ? existingCache.tracks2
        : modeForBrowser === "6stems"
        ? existingCache.tracks6
        : existingCache.tracks4
      : null;
    if (cachedList) {
      const eng = engineRef.current;
      const cachedTracks = cachedList.map((t) => ({ ...t }));
      const maxDur = cachedTracks.reduce((m, t) => Math.max(m, t.buffer.duration), 0);
      eng?.setTracks(cachedTracks);
      setTracks(cachedTracks);
      clearStudioUndoHistory();
      setDuration(maxDur);
      setCurrentTime(0);
      setTrimStart(0);
      setTrimEnd(maxDur);
      setProjectTitle(resolvedTitle);
      setProjectSource("TERPISAH");
      setWorkspaceView("mixer");
      setFx((prev) => ({ ...prev, karaokeCenterCut: false }));
      setJobStatus("done");
      setProgressPercent(100);
      setStatusMessage(
        modeForBrowser === "2stems"
          ? "Siap instan (2 Track: Vokal & Instrumen)."
          : modeForBrowser === "6stems"
          ? "Siap instan (6 Track: Vokal, Drum, Bass, Gitar, Piano, Lainnya)."
          : "Siap instan (4 Track: Vokal, Drum, Bass, Instrumen)."
      );
      return;
    }

    setElapsedSec(0);
    setProgressPercent(2);
    const startedAt = Date.now();
    elapsedTimerRef.current = setInterval(() => {
      setElapsedSec(Math.floor((Date.now() - startedAt) / 1000));
    }, 500);

    setJobStatus("processing");
    setStatusMessage(
      modeForBrowser === "6stems"
        ? "Menyiapkan model 6 Track (Gitar & Piano) di browser..."
        : introMessage
    );
    try {
      const eng = engineRef.current;
      if (!eng) throw new Error("Mesin audio belum siap.");
      eng.pause();
      setIsPlaying(false);

      let srcBuf = overrideBuffer ?? sourceBufferRef.current;
      if (!srcBuf) {
        if (!targetFile) {
          throw new Error("Audio sumber tidak tersedia. Silakan unggah ulang file lagunya.");
        }
        const arr = await targetFile.arrayBuffer();
        srcBuf = await eng.decodeArrayBuffer(arr);
        sourceBufferRef.current = srcBuf;
      }

      const result = await separateInBrowserWithDemucs(
        eng.ensureContext(),
        srcBuf,
        modeForBrowser,
        (p) => {
          setProgressPercent(p.percent);
          setStatusMessage(p.message);
        }
      );

      stopTimers();
      if (modeForBrowser === "6stems") {
        setModel6sCached(true);
      } else {
        setModelCached(true);
      }

      if (result.lowMemory) {
        sourceBufferRef.current = null;
      }

      const prevSame =
        separatedCacheRef.current?.fileKey === fileKey ? separatedCacheRef.current : null;
      separatedCacheRef.current = {
        fileKey,
        tracks2: result.tracks2 ?? prevSame?.tracks2 ?? null,
        tracks4: result.tracks4 ?? prevSame?.tracks4 ?? null,
        tracks6: result.tracks6 ?? prevSame?.tracks6 ?? null,
      };
      cloudSessionRef.current = null;

      const curMode = separationModeRef.current;
      const chosenList =
        (curMode === "2stems"
          ? result.tracks2
          : curMode === "6stems"
          ? result.tracks6
          : result.tracks4) ?? result.tracks;
      const activeTracks = chosenList.map((t) => ({ ...t }));

      const maxDur = activeTracks.reduce((m, t) => Math.max(m, t.buffer.duration), 0);
      eng.setTracks(activeTracks);
      setTracks(activeTracks);
      clearStudioUndoHistory();
      setDuration(maxDur);
      setCurrentTime(0);
      setTrimStart(0);
      setTrimEnd(maxDur);
      setProjectTitle(resolvedTitle);
      setProjectSource("TERPISAH");
      setWorkspaceView("mixer");
      setFx((prev) => ({ ...prev, karaokeCenterCut: false }));
      setJobStatus("done");
      setProgressPercent(100);
      setStatusMessage(
        result.lowMemory
          ? `Selesai (Mode Hemat RAM · ${result.provider}).`
          : `Selesai dipisahkan di browser (${result.provider}).`
      );
      void recordPublicStat("separate");

      const refBuf =
        activeTracks.find((t) => t.key === "drums" || t.key === "instrumental")?.buffer ??
        activeTracks[0].buffer;
      const detectedMeta = analyzeAudioMetrics(refBuf);
      setMetrics(detectedMeta);
      setCustomBpm(detectedMeta.bpm);

      if ((result.tracks6 || result.tracks4) && (!result.lowMemory || maxDur <= 90)) {
        const tracks6ToSave = result.tracks6 ?? undefined;
        const tracks4ToSave = result.tracks4 ?? undefined;
        const prefMode: SeparationMode =
          curMode === "6stems" && tracks6ToSave
            ? "6stems"
            : curMode === "2stems"
            ? "2stems"
            : "4stems";
        setTimeout(() => {
          void saveLocalHistorySession({
            fileName: resolvedTitle,
            fileKey,
            preferredMode: prefMode,
            duration: maxDur,
            bpm: detectedMeta.bpm,
            musicalKey: detectedMeta.musicalKey,
            tracks4: tracks4ToSave,
            tracks6: tracks6ToSave,
          }).then((updatedList) => setLocalHistory(updatedList));
        }, 700);
      }
    } catch (err) {
      stopTimers();
      setJobStatus("error");
      setProgressPercent(0);
      if (projectSource === "TERPISAH") {
        const actualMode: SeparationMode =
          tracks.length >= 6 ? "6stems" : tracks.length <= 2 ? "2stems" : "4stems";
        setSeparationMode(actualMode);
        separationModeRef.current = actualMode;
      }
      setErrorMessage(
        err instanceof Error
          ? `Pemisahan di browser gagal: ${err.message}`
          : "Gagal menjalankan pemisahan AI di browser."
      );
    }
  };

  const executeSeparation = async (
    targetFile: File,
    overrideBuffer: AudioBuffer | null,
    targetMode: SeparationMode
  ) => {
    stopTimers();
    setErrorMessage(null);

    // --- JALUR OPSIONAL: AI LOKAL DI BROWSER (WebGPU FP16 / WASM) ---
    if (engineSource === "browser") {
      await runBrowserSeparation(targetFile, overrideBuffer, targetMode);
      return;
    }

    // --- JALUR UTAMA (DEFAULT): SERVER CLOUD AI (1x PROSES -> BEBAS 2/4/6 TRACK) ---
    const fileKey = getFileCacheKey(targetFile);
    const existingCloud =
      cloudSessionRef.current?.fileKey === fileKey ? cloudSessionRef.current : null;
    const cachedCloudStems = existingCloud?.modeStems[targetMode];
    if (existingCloud && cachedCloudStems) {
      setSwitchingMode(targetMode);
      try {
        const loaded = await loadRemoteStems(cachedCloudStems, existingCloud.title, {
          preservePlayback: false,
          cacheMap: existingCloud.decodedByUrl,
          rawMp3Map: existingCloud.rawMp3ByUrl,
        });
        if (loaded) {
          setJobStatus("done");
          setProgressPercent(100);
          setStatusMessage("Dimuat instan tanpa proses AI ulang (0 kredit tambahan).");
        }
      } finally {
        setSwitchingMode(null);
      }
      return;
    }

    setElapsedSec(0);
    setProgressPercent(8);
    const cloudStartedAt = Date.now();
    elapsedTimerRef.current = setInterval(() => {
      setElapsedSec(Math.floor((Date.now() - cloudStartedAt) / 1000));
    }, 500);

    setJobStatus("uploading");
    setStatusMessage("Mengunggah lagu untuk pemisahan lengkap (2, 4, & 6 Track)...");

    try {
      engineRef.current?.pause();
      setIsPlaying(false);

      const buildUploadForm = () => {
        const fd = new FormData();
        fd.append("file", targetFile);
        fd.append("mode", targetMode);
        return fd;
      };

      let authHeaders = await getCloudAuthHeaders();
      let res = await fetch(`${normalizedBaseUrl}/api/separate`, {
        method: "POST",
        headers: authHeaders,
        body: buildUploadForm(),
      });
      if (res.status === 403) {
        authHeaders = await getCloudAuthHeaders(true);
        res = await fetch(`${normalizedBaseUrl}/api/separate`, {
          method: "POST",
          headers: authHeaders,
          body: buildUploadForm(),
        });
      }

      if (!res.ok) {
        const errBody = await res.json().catch(() => ({}));
        const isTransientOrQuota = res.status >= 500 || res.status === 402 || res.status === 429;
        if (isTransientOrQuota && !isLikelyMobileDevice()) {
          stopTimers();
          await runBrowserSeparation(
            targetFile,
            overrideBuffer,
            targetMode,
            "Server cloud sedang sibuk — beralih otomatis ke AI Browser..."
          );
          return;
        }
        throw new Error(errBody.detail || `Permintaan ditolak (HTTP ${res.status})`);
      }

      setServerHealth("online");
      const data = await res.json();
      const jobId: string = data.job_id;
      setJobStatus("queued");
      setProgressPercent(22);
      setStatusMessage("Lagu diterima. Menyiapkan mesin pemisah audio cloud...");

      let pollTick = 0;
      let isPolling = false;
      pollTimerRef.current = setInterval(async () => {
        if (isPolling) return;
        isPolling = true;
        pollTick += 1;
        try {
          let pollHeaders = await getCloudAuthHeaders();
          let statusRes = await fetch(`${normalizedBaseUrl}/api/status/${jobId}`, {
            headers: pollHeaders,
          });
          if (statusRes.status === 403) {
            pollHeaders = await getCloudAuthHeaders(true);
            statusRes = await fetch(`${normalizedBaseUrl}/api/status/${jobId}`, {
              headers: pollHeaders,
            });
          }
          if (!statusRes.ok) throw new Error(`Gagal mengecek progres (HTTP ${statusRes.status})`);
          const job: StatusResponse = await statusRes.json();

          if (job.status === "queued") {
            setJobStatus("queued");
            setProgressPercent((prev) => Math.min(44, Math.max(prev, 22 + pollTick * 3)));
            setStatusMessage("Menyiapkan mesin pemisah audio cloud...");
          } else if (job.status === "processing") {
            setJobStatus("processing");
            setProgressPercent((prev) => Math.min(92, Math.max(prev + 2, 52)));
            setStatusMessage("Memisahkan vokal dan instrumen di server cloud...");
          } else if (job.status === "done") {
            stopTimers();
            setJobStatus("done");
            setProgressPercent(96);
            setStatusMessage("Selesai dipisahkan. Mengunduh hasil track audio...");

            const allModeStems: Partial<Record<SeparationMode, Record<string, string>>> =
              job.mode_stems ? { ...job.mode_stems } : {};
            const activeMode = separationModeRef.current;
            const stemMap: Record<string, string> =
              allModeStems[activeMode] ?? (job.stems ? { ...job.stems } : {});
            if (!stemMap.instrumental && job.instrumental_url && activeMode === "2stems") {
              stemMap.instrumental = job.instrumental_url;
            }
            if (!stemMap.vocals && job.vocals_url) stemMap.vocals = job.vocals_url;
            if (!allModeStems[activeMode]) allModeStems[activeMode] = stemMap;

            const decodedByUrl = new Map<string, StemTrack>();
            const rawMp3ByUrl = new Map<string, ArrayBuffer>();
            cloudSessionRef.current = {
              jobId,
              fileKey,
              title: targetFile.name,
              modeStems: allModeStems,
              decodedByUrl,
              rawMp3ByUrl,
            };

            const newItem: HistoryItem = {
              id: jobId,
              fileName: targetFile.name,
              mode: activeMode,
              createdAt: new Date().toLocaleTimeString("id-ID", {
                hour: "2-digit",
                minute: "2-digit",
              }),
              stems: stemMap,
              modeStems: allModeStems,
            };
            setHistory((prev) => {
              const next = [newItem, ...prev.filter((h) => h.id !== jobId)].slice(0, 8);
              try {
                localStorage.setItem(HISTORY_KEY, JSON.stringify(next));
              } catch {
                // ignore
              }
              return next;
            });

            const loadedResult = await loadRemoteStems(stemMap, targetFile.name, {
              cacheMap: decodedByUrl,
              rawMp3Map: rawMp3ByUrl,
            });
            setProgressPercent(100);
            setStatusMessage("Selesai! Disimpan permanen di perangkat & bebas ganti 2, 4, atau 6 Track.");
            void recordPublicStat("separate");

            if (loadedResult && cloudSessionRef.current) {
              persistCloudMp3History(
                cloudSessionRef.current,
                activeMode,
                loadedResult.maxDur,
                loadedResult.detected
              );
            }
          } else if (job.status === "error") {
            stopTimers();
            setJobStatus("error");
            setProgressPercent(0);
            setErrorMessage(job.detail || "Terjadi kendala saat memproses lagu.");
          }
        } catch (err) {
          stopTimers();
          setJobStatus("error");
          setProgressPercent(0);
          setErrorMessage(err instanceof Error ? err.message : "Koneksi ke server terputus.");
        } finally {
          isPolling = false;
        }
      }, 1500);
    } catch (err) {
      stopTimers();
      const isNetworkFailure = err instanceof TypeError;
      if (isNetworkFailure && !isLikelyMobileDevice()) {
        await runBrowserSeparation(
          targetFile,
          overrideBuffer,
          targetMode,
          "Server cloud tidak terjangkau — beralih otomatis ke AI Browser..."
        );
        return;
      }
      setJobStatus("error");
      setProgressPercent(0);
      setErrorMessage(
        err instanceof Error
          ? err.message
          : "Server cloud belum dapat dihubungi. Coba lagi sebentar atau ganti mode di Pengaturan."
      );
    }
  };

  const openLocalFilePicker = () => {
    fileInputRef.current?.click();
  };

  const startSeparation = async () => {
    if (!uploadedFile || projectSource === "TERPISAH") {
      openLocalFilePicker();
      return;
    }

    if (engineSource === "server") {
      const fileKey = getFileCacheKey(uploadedFile);
      const alreadyCachedCloud =
        cloudSessionRef.current?.fileKey === fileKey &&
        Boolean(cloudSessionRef.current.modeStems[separationModeRef.current]);
      if (!alreadyCachedCloud) {
        setShowCloudConfirmModal(true);
        return;
      }
    }

    await executeSeparation(uploadedFile, sourceBufferRef.current, separationModeRef.current);
  };

  const confirmCloudSeparation = async () => {
    setShowCloudConfirmModal(false);
    if (!uploadedFile) return;
    await executeSeparation(uploadedFile, sourceBufferRef.current, separationModeRef.current);
  };

  const handleOpenLocalHistory = async (id: string) => {
    const eng = engineRef.current;
    if (!eng) return;
    // Unlock mobile AudioContext synchronously inside user tap gesture
    eng.unlock();
    setRestoringHistoryId(id);
    setIsLoadingAudio(true);
    setErrorMessage(null);
    try {
      const restored = await restoreLocalHistorySession(
        id,
        eng.ensureContext(),
        (raw) => eng.decodeArrayBuffer(raw),
        isLikelyMobileDevice()
      );
      if (!restored) {
        setErrorMessage("Data riwayat tidak ditemukan atau sudah terhapus.");
        listLocalHistoryMeta().then(setLocalHistory);
        return;
      }

      separatedCacheRef.current = {
        fileKey: restored.meta.fileKey,
        tracks2: restored.tracks2,
        tracks4: restored.tracks4,
        tracks6: restored.tracks6,
      };
      cloudSessionRef.current = null;

      const savedDraft = getStudioDraft(restored.meta.fileName);
      const desiredMode = savedDraft?.separationMode ?? restored.meta.preferredMode;
      const chosenTracks =
        (desiredMode === "6stems"
          ? restored.tracks6
          : desiredMode === "4stems"
          ? restored.tracks4
          : restored.tracks2) ??
        restored.tracks2 ??
        restored.tracks4 ??
        restored.tracks6;

      if (!chosenTracks || chosenTracks.length === 0) {
        setErrorMessage("Track audio pada riwayat ini tidak tersedia.");
        return;
      }

      const resolvedMode: SeparationMode =
        chosenTracks === restored.tracks6
          ? "6stems"
          : chosenTracks === restored.tracks4
          ? "4stems"
          : "2stems";
      setSeparationMode(resolvedMode);
      separationModeRef.current = resolvedMode;

      const baseTracks = chosenTracks.map((t) => ({ ...t }));
      const maxDur = baseTracks.reduce((m, t) => Math.max(m, t.buffer.duration), 0);
      const activeTracks = savedDraft
        ? applyDraftToTracks(baseTracks, savedDraft, maxDur)
        : baseTracks;

      eng.setTracks(activeTracks);
      if (savedDraft) {
        eng.updateTrackMixer(activeTracks);
      }
      setTracks(activeTracks);
      clearStudioUndoHistory();
      exportedRevisionRef.current = null;
      setDuration(maxDur);
      setCurrentTime(0);
      if (savedDraft) {
        const safeStart = Math.max(0, Math.min(Math.max(0, maxDur - 0.5), savedDraft.trimStart));
        const safeEnd =
          savedDraft.trimEnd > safeStart + 0.4
            ? Math.min(maxDur, savedDraft.trimEnd)
            : maxDur;
        setTrimStart(safeStart);
        setTrimEnd(safeEnd);
        setLoopEnabled(savedDraft.loopEnabled);
        setCutterScope(activeTracks.length > 1 ? savedDraft.cutterScope : "global");
        setEq({ ...savedDraft.eq });
        setFx({ ...savedDraft.fx, karaokeCenterCut: false });
        setSpeed(savedDraft.speed);
        setPitch(savedDraft.pitch);
        if (savedDraft.cutterScope === "pro" && activeTracks.length > 1) {
          setInspector("cutter");
        }
      } else {
        setTrimStart(0);
        setTrimEnd(maxDur);
        setLoopEnabled(false);
        setCutterScope("global");
        setEq({ bass: 0, mid: 0, treble: 0 });
        setFx((prev) => ({ ...prev, reverbWet: 0, karaokeCenterCut: false }));
        setSpeed(1.0);
        setPitch(0);
      }
      setUploadedFile(null);
      sourceBufferRef.current = null;
      setProjectTitle(restored.meta.fileName);
      setProjectSource("TERPISAH");
      setMetrics({
        bpm: restored.meta.bpm,
        musicalKey: restored.meta.musicalKey,
        peakDb: -1.5,
        rmsDb: -12.0,
        sampleRate: 44100,
      });
      setCustomBpm(restored.meta.bpm);
      setWorkspaceView("mixer");
      setJobStatus("done");
      setProgressPercent(100);
      setStatusMessage(
        savedDraft
          ? "Draft editan terakhir berhasil dipulihkan."
          : "Dimuat instan dari Riwayat browser."
      );
      try {
        playlistPlayerRef.current?.pause();
        await eng.play(0);
        setIsPlaying(true);
      } catch {
        setIsPlaying(false);
      }
    } catch {
      setErrorMessage("Gagal membuka riwayat dari browser.");
    } finally {
      setIsLoadingAudio(false);
      setRestoringHistoryId(null);
    }
  };

  const handleOpenServerHistory = async (item: HistoryItem) => {
    const eng = engineRef.current;
    if (!eng) return;
    // Unlock mobile AudioContext synchronously inside user tap gesture
    eng.unlock();
    setRestoringHistoryId(item.id);
    setErrorMessage(null);
    try {
      const decodedByUrl = new Map<string, StemTrack>();
      const rawMp3ByUrl = new Map<string, ArrayBuffer>();
      const modeStems: Partial<Record<SeparationMode, Record<string, string>>> =
        item.modeStems ? { ...item.modeStems } : { [item.mode]: item.stems };
      const initialMode = item.modeStems?.["2stems"] && isLikelyMobileDevice() ? "2stems" : item.mode;
      const initialStems = modeStems[initialMode] ?? item.stems;

      cloudSessionRef.current = {
        jobId: item.id,
        fileKey: `history:${item.id}`,
        title: item.fileName,
        modeStems,
        decodedByUrl,
        rawMp3ByUrl,
      };
      separatedCacheRef.current = null;

      const loaded = await loadRemoteStems(initialStems, item.fileName, {
        autoPlay: true,
        cacheMap: decodedByUrl,
        rawMp3Map: rawMp3ByUrl,
      });
      if (loaded) {
        setSeparationMode(initialMode);
        separationModeRef.current = initialMode;
        setJobStatus("done");
        setProgressPercent(100);
        setStatusMessage(
          item.modeStems
            ? "Dimuat & disimpan permanen ke Riwayat perangkat (bebas ganti 2, 4, atau 6 Track)."
            : "Dimuat & disimpan permanen ke Riwayat perangkat."
        );
        if (cloudSessionRef.current) {
          persistCloudMp3History(cloudSessionRef.current, initialMode, loaded.maxDur, loaded.detected);
        }
      }
    } finally {
      setRestoringHistoryId(null);
    }
  };

  const handleDeleteServerHistoryItem = (id: string) => {
    setHistory((prev) => {
      const next = prev.filter((h) => h.id !== id);
      try {
        localStorage.setItem(HISTORY_KEY, JSON.stringify(next));
      } catch {
        // ignore
      }
      return next;
    });
  };

  const handleDeleteLocalHistoryItem = async (id: string) => {
    const target = localHistory.find((item) => item.id === id);
    const next = await deleteLocalHistorySession(id);
    setLocalHistory(next);
    if (target) {
      setStudioDrafts(deleteStudioDraft(target.fileName));
    }
  };

  const handleClearAllHistory = async () => {
    await clearLocalHistory();
    clearAllStudioDrafts();
    setLocalHistory([]);
    setStudioDrafts([]);
    setHistory([]);
    try {
      localStorage.removeItem(HISTORY_KEY);
    } catch {
      // ignore
    }
  };

  const handleExportCustomMix = async (format: ExportFormat = "mp3") => {
    if (tracks.length === 0) return;
    setShowExportMenu(false);
    setErrorMessage(null);

    const safeName = projectTitle.replace(/\.[^.]+$/, "").replace(/[^a-zA-Z0-9_-]+/g, "_");
    const suggestedName = `${safeName}_urainada.${format}`;
    const saveTarget = await pickSaveTargetFirst(suggestedName, format);
    if (saveTarget.cancelled) return;

    setIsExporting(true);
    try {
      const start = Math.max(0, trimStart);
      const end = trimEnd > start + 0.2 ? trimEnd : duration;
      const audioBlob = await renderMixdownToAudio(tracks, eq, fx, speed, pitch, start, end, format);
      const finalName = await commitSavedBlob(saveTarget, audioBlob);
      void recordPublicStat("export", finalName);
    } catch (err) {
      setErrorMessage(
        err instanceof Error ? err.message : `Gagal menyimpan file ${format.toUpperCase()}.`
      );
    } finally {
      setIsExporting(false);
    }
  };

  const handleDownloadSingleStem = async (track: StemTrack, format: ExportFormat = "wav") => {
    const baseName = track.downloadName.replace(/\.[^.]+$/, "");
    const suggestedName = `${baseName}.${format}`;
    const saveTarget = await pickSaveTargetFirst(suggestedName, format);
    if (saveTarget.cancelled) return;

    const stemToken = `${track.key}:${format}`;
    setExportingStemId(stemToken);
    try {
      const blob = hasTrackCustomEdits(track, duration)
        ? await renderMixdownToAudio(
            [{ ...track, muted: false, solo: false, volume: 1, pan: 0 }],
            { bass: 0, mid: 0, treble: 0 },
            { reverbWet: 0, limiterEnabled: false, karaokeCenterCut: false },
            1,
            0,
            0,
            track.buffer.duration,
            format
          )
        : format === "mp3"
        ? await audioBufferToMp3Blob(track.buffer, 192)
        : audioBufferToWavBlob(track.buffer);
      const finalName = await commitSavedBlob(saveTarget, blob);
      void recordPublicStat("export", finalName);
    } catch {
      setErrorMessage(`Gagal mengunduh track ${track.label} (${format.toUpperCase()}).`);
    } finally {
      setExportingStemId(null);
    }
  };

  const toggleInspector = (panel: Exclude<InspectorPanel, null>) => {
    setWorkspaceView("mixer");
    setInspector((prev) => (prev === panel ? null : panel));
  };

  const anySolo = tracks.some((t) => t.solo);
  const hasOriginalTrack = tracks.some((t) => t.key === "original");
  const hasVocalsTrack = tracks.some((t) => t.key === "vocals");
  const isStemKaraokeOn =
    hasVocalsTrack &&
    tracks.filter((t) => t.key === "vocals").every((t) => (anySolo ? !t.solo : t.muted));
  const isBusy = jobStatus === "uploading" || jobStatus === "queued" || jobStatus === "processing";
  const eqModified =
    eq.bass !== 0 ||
    eq.mid !== 0 ||
    eq.treble !== 0 ||
    fx.reverbWet > 0 ||
    fx.karaokeCenterCut ||
    isStemKaraokeOn;
  const speedModified = speed !== 1.0 || pitch !== 0 || metronomeOn;
  const cutterModified =
    loopEnabled ||
    trimStart > 0.1 ||
    (duration > 0 && trimEnd < duration - 0.1) ||
    editedProTrackCount > 0;

  const activeMixPreset = useMemo<"full" | "karaoke" | "acapella" | "rhythm" | "custom">(() => {
    if (tracks.length === 0) return "custom";
    const audibleKeys = tracks.filter((t) => (anySolo ? t.solo : !t.muted)).map((t) => t.key);
    if (audibleKeys.length === tracks.length) return "full";
    if (audibleKeys.length === 1 && audibleKeys[0] === "vocals") return "acapella";
    const hasVocals = tracks.some((t) => t.key === "vocals");
    if (hasVocals && !audibleKeys.includes("vocals") && audibleKeys.length === tracks.length - 1) {
      return "karaoke";
    }
    const rhythmCount = tracks.filter((t) => t.key === "drums" || t.key === "bass").length;
    if (
      rhythmCount > 0 &&
      audibleKeys.length === rhythmCount &&
      audibleKeys.every((k) => k === "drums" || k === "bass")
    ) {
      return "rhythm";
    }
    return "custom";
  }, [tracks, anySolo]);

  const rulerTicks = useMemo(() => {
    const count = 8 * zoom;
    if (duration <= 0) return Array.from({ length: count + 1 }, (_, i) => `0:${i.toString().padStart(2, "0")}`);
    return Array.from({ length: count + 1 }, (_, i) => formatClock((duration / count) * i));
  }, [duration, zoom]);

  const combinedTrimPeaks = useMemo(() => {
    if (tracks.length === 0) return [];
    const audible = tracks.filter((t) => (anySolo ? t.solo : !t.muted));
    const sourceTracks = audible.length > 0 ? audible : tracks;
    const len = sourceTracks[0]?.peaks.length ?? 0;
    if (len === 0) return [];
    if (sourceTracks.length === 1) return sourceTracks[0].peaks;
    const out = new Array<number>(len).fill(0);
    for (const tr of sourceTracks) {
      for (let i = 0; i < len && i < tr.peaks.length; i++) {
        if (tr.peaks[i] > out[i]) out[i] = tr.peaks[i];
      }
    }
    return out;
  }, [tracks, anySolo]);

  return (
    <div
      data-urainada-shell="1"
      className={`flex flex-col ${
        viewMode === "pro"
          ? landscapeActive
            ? "h-[100dvh] overflow-hidden"
            : "min-h-screen md:h-screen md:overflow-hidden"
          : "min-h-screen"
      }`}
      style={{ backgroundColor: "var(--bg-app)", color: "var(--text-main)" }}
      onDragOver={(e) => {
        e.preventDefault();
        setIsDraggingGlobal(true);
      }}
      onDragLeave={(e) => {
        if (e.currentTarget === e.target) setIsDraggingGlobal(false);
      }}
      onDrop={(e) => {
        e.preventDefault();
        setIsDraggingGlobal(false);
        if (viewMode === "playlist") {
          if (e.dataTransfer.files && e.dataTransfer.files.length > 0) {
            playlistPlayerRef.current?.addFiles(e.dataTransfer.files);
          }
          return;
        }
        const f = e.dataTransfer.files?.[0] ?? null;
        if (f) handleFileImport(f);
      }}
    >
      <BrandMicroIntro />
      <input
        ref={fileInputRef}
        type="file"
        accept=".mp3,.wav,.flac,.ogg,.m4a,audio/*"
        onChange={(e) => {
          const picked = e.target.files?.[0] ?? null;
          e.target.value = "";
          tryReenterLandscape();
          handleFileImport(picked);
        }}
        className="hidden"
      />

      {/* Full-Window Drop Overlay */}
      {isDraggingGlobal && (
        <div
          className="fixed inset-0 z-50 flex items-center justify-center backdrop-blur-sm"
          style={{
            backgroundColor: "var(--bg-drop)",
          }}
        >
          <div
            className="flex flex-col items-center rounded-3xl border-2 border-dashed px-14 py-12 text-center"
            style={{
              borderColor: "var(--accent)",
              backgroundColor: "var(--bg-panel)",
              boxShadow: "var(--shadow-card)",
            }}
          >
            <Upload className="mb-4 h-12 w-12" style={{ color: "var(--accent)" }} />
            <p className="text-xl font-bold">
              {viewMode === "playlist"
                ? "Lepaskan banyak lagu ke antrean Playlist"
                : "Lepaskan file lagu di sini"}
            </p>
            <p className="mt-1 text-sm" style={{ color: "var(--text-muted)" }}>
              {viewMode === "playlist"
                ? "MP3, M4A, WAV, FLAC, OGG, atau AAC (diputar langsung tanpa unggah)"
                : "MP3, WAV, FLAC, OGG, atau M4A (maksimal 50 MB)"}
            </p>
          </div>
        </div>
      )}

      {/* ===================================================================== */}
      {/* SLEEK 52px TOP HEADER                                                 */}
      {/* ===================================================================== */}
      <header
        className="z-30 shrink-0 border-b backdrop-blur-md"
        style={{
          backgroundColor: "var(--bg-header)",
          borderColor: "var(--border-subtle)",
        }}
      >
        <div
          className={`flex items-center justify-between gap-2 sm:gap-3 ${
            landscapeActive
              ? "h-[40px] pl-[max(0.625rem,env(safe-area-inset-left))] pr-[max(0.625rem,env(safe-area-inset-right))]"
              : "h-[52px] px-2.5 sm:px-4"
          }`}
        >
          {/* Left: Brand + View Switcher */}
          <div className="flex min-w-0 items-center gap-2 sm:gap-3">
            <div className="flex items-center gap-2">
              <UraiNadaLogo className="h-7 w-7 shrink-0 sm:h-8 sm:w-8" />
              <span className="hidden text-sm font-extrabold tracking-tight md:inline sm:text-base">
                UraiNada
              </span>
            </div>

            <div
              className="inline-flex shrink-0 rounded-lg border p-0.5"
              style={{
                backgroundColor: "var(--bg-subtle)",
                borderColor: "var(--border-strong)",
              }}
            >
              <button
                type="button"
                onClick={() => handleViewModeChange("simple")}
                className="rounded-md px-2 py-1 text-[11px] font-bold transition sm:px-3 sm:text-xs"
                style={{
                  backgroundColor: viewMode === "simple" ? "var(--accent)" : "transparent",
                  color: viewMode === "simple" ? "#ffffff" : "var(--text-muted)",
                  boxShadow: viewMode === "simple" ? "0 1px 3px rgba(0,0,0,0.22)" : "none",
                }}
              >
                Mudah
              </button>
              <button
                type="button"
                onClick={() => handleViewModeChange("pro")}
                className="inline-flex items-center gap-1.5 rounded-md px-2 py-1 text-[11px] font-bold transition sm:px-3 sm:text-xs"
                style={{
                  backgroundColor: viewMode === "pro" ? "var(--accent)" : "transparent",
                  color: viewMode === "pro" ? "#ffffff" : "var(--text-muted)",
                  boxShadow: viewMode === "pro" ? "0 1px 3px rgba(0,0,0,0.22)" : "none",
                }}
              >
                <span>Studio</span>
                {isPlaying && viewMode !== "pro" && (
                  <span className="eq-mini" aria-label="Sedang memutar di Studio">
                    <span className="eq-mini-bar" />
                    <span className="eq-mini-bar" />
                    <span className="eq-mini-bar" />
                  </span>
                )}
              </button>
              <button
                type="button"
                onClick={() => handleViewModeChange("playlist")}
                onMouseEnter={() => {
                  void import("@/components/PlaylistEffectsPlayer");
                }}
                onTouchStart={() => {
                  void import("@/components/PlaylistEffectsPlayer");
                }}
                className="inline-flex items-center gap-1.5 rounded-md px-2 py-1 text-[11px] font-bold transition sm:px-3 sm:text-xs"
                style={{
                  backgroundColor: viewMode === "playlist" ? "var(--accent)" : "transparent",
                  color: viewMode === "playlist" ? "#ffffff" : "var(--text-muted)",
                  boxShadow: viewMode === "playlist" ? "0 1px 3px rgba(0,0,0,0.22)" : "none",
                }}
              >
                <span>Playlist</span>
                {playlistPlaying && viewMode !== "playlist" && (
                  <span className="eq-mini" aria-label="Sedang memutar di Playlist">
                    <span className="eq-mini-bar" />
                    <span className="eq-mini-bar" />
                    <span className="eq-mini-bar" />
                  </span>
                )}
              </button>
            </div>
          </div>

          {/* Right: Palette Swatches + Theme + Settings + Export */}
          <div className="flex shrink-0 items-center gap-1.5 sm:gap-2">
            {/* 1-Click Live Palette Switcher (Desktop/Tablet quick test; also inside Settings for Mobile) */}
            <div
              className="hidden h-8 items-center gap-1 rounded-lg border px-1.5 sm:inline-flex"
              title="Coba ganti tema warna UraiNada"
              style={{
                backgroundColor: "var(--bg-subtle)",
                borderColor: "var(--border-subtle)",
              }}
            >
              {PALETTE_OPTIONS.map((opt) => {
                const active = palette === opt.id;
                return (
                  <button
                    key={opt.id}
                    type="button"
                    onClick={() => setPalette(opt.id)}
                    title={`Tema ${opt.label}`}
                    aria-label={`Pilih tema warna ${opt.label}`}
                    className="flex h-5 w-5 items-center justify-center rounded-full transition hover:scale-110"
                    style={{
                      backgroundColor: opt.swatch,
                      boxShadow: active
                        ? "0 0 0 2px var(--bg-panel), 0 0 0 3.5px var(--text-main)"
                        : "none",
                      opacity: active ? 1 : 0.72,
                    }}
                  />
                );
              })}
            </div>

            <button
              type="button"
              onClick={() => setTheme((t) => (t === "light" ? "dark" : "light"))}
              title={theme === "light" ? "Ubah ke tema gelap" : "Ubah ke tema terang"}
              aria-label={theme === "light" ? "Ubah ke tema gelap" : "Ubah ke tema terang"}
              className="inline-flex h-8 w-8 items-center justify-center gap-1.5 rounded-lg border text-xs font-bold transition hover:opacity-90 md:w-auto md:px-2.5"
              style={{
                backgroundColor: theme === "light" ? "#18181b" : "#ffffff",
                borderColor: theme === "light" ? "#18181b" : "#e4e6eb",
                color: theme === "light" ? "#f8fafc" : "#111318",
              }}
            >
              {theme === "light" ? <Moon className="h-3.5 w-3.5" /> : <Sun className="h-3.5 w-3.5" />}
              <span className="hidden md:inline">{theme === "light" ? "Gelap" : "Terang"}</span>
            </button>

            {landscapeActive ? (
              <button
                type="button"
                data-exit-landscape="1"
                onClick={() => void handleExitLandscape()}
                title="Keluar Mode Landscape"
                aria-label="Keluar Mode Landscape"
                className="inline-flex h-8 items-center gap-1 rounded-lg border px-2 text-[11px] font-bold transition hover:opacity-85"
                style={{
                  backgroundColor: "var(--accent-soft)",
                  borderColor: "var(--accent)",
                  color: "var(--accent-text)",
                }}
              >
                <Minimize2 className="h-3.5 w-3.5 shrink-0" />
                <span>Keluar</span>
              </button>
            ) : wantedLandscape && canFullscreen ? (
              <button
                type="button"
                onClick={() => void handleEnterLandscape(false)}
                title="Kembali ke Mode Landscape Layar Penuh"
                aria-label="Kembali ke Mode Landscape"
                className="inline-flex h-8 items-center gap-1 rounded-lg px-2 text-[11px] font-bold text-white transition hover:opacity-90"
                style={{ backgroundColor: "var(--accent)" }}
              >
                <Maximize2 className="h-3.5 w-3.5 shrink-0" />
                <span>Landscape</span>
              </button>
            ) : null}

            <button
              type="button"
              data-exit-landscape="1"
              onClick={() => setShowSettingsModal(true)}
              title="Pengaturan, Tema Warna & Privasi"
              className="relative flex h-8 w-8 items-center justify-center rounded-lg border transition"
              style={{
                backgroundColor: "var(--bg-subtle)",
                borderColor: "var(--border-subtle)",
                color: "var(--text-main)",
              }}
            >
              <Settings className="h-3.5 w-3.5" />
              <span
                className="absolute right-1.5 top-1.5 h-1.5 w-1.5 rounded-full"
                style={{
                  backgroundColor:
                    engineSource === "browser" || serverHealth === "online"
                      ? "#10b981"
                      : serverHealth === "offline"
                      ? "#ef4444"
                      : "#f59e0b",
                }}
              />
            </button>

            {viewMode !== "playlist" && (
            <div className="relative">
              <button
                type="button"
                onClick={() => setShowExportMenu((prev) => !prev)}
                disabled={tracks.length === 0 || isExporting}
                title="Simpan Audio (MP3 / WAV)"
                aria-label="Simpan Audio"
                className="inline-flex h-8 w-8 items-center justify-center gap-1.5 rounded-lg text-xs font-bold transition disabled:opacity-40 sm:w-auto sm:px-3"
                style={{
                  backgroundColor: "var(--ink-bg)",
                  color: "var(--ink-fg)",
                }}
              >
                {isExporting ? (
                  <Loader2 className="h-3.5 w-3.5 animate-spin" />
                ) : (
                  <Download className="h-3.5 w-3.5" />
                )}
                <span className="hidden sm:inline">Simpan Audio</span>
                <ChevronDown className="hidden h-3 w-3 opacity-75 sm:inline" />
              </button>

              {showExportMenu && (
                <>
                  <div
                    className="fixed inset-0 z-40"
                    onClick={() => setShowExportMenu(false)}
                  />
                  <div
                    className="absolute right-0 top-10 z-50 w-60 space-y-1 rounded-2xl border p-1.5 shadow-xl"
                    style={{
                      backgroundColor: "var(--bg-panel)",
                      borderColor: "var(--border-subtle)",
                    }}
                  >
                    <button
                      type="button"
                      onClick={() => void handleExportCustomMix("mp3")}
                      className="flex w-full items-center justify-between gap-2 rounded-xl px-3 py-2.5 text-left transition hover:opacity-85"
                      style={{ backgroundColor: "var(--accent-soft)" }}
                    >
                      <div>
                        <p className="text-xs font-bold" style={{ color: "var(--text-main)" }}>
                          Unduh MP3 (Ringan)
                        </p>
                        <p className="text-[10px]" style={{ color: "var(--text-muted)" }}>
                          192 kbps · Cocok untuk HP & WhatsApp
                        </p>
                      </div>
                      <span
                        className="rounded px-1.5 py-0.5 font-mono text-[10px] font-bold text-white"
                        style={{ backgroundColor: "var(--accent)" }}
                      >
                        MP3
                      </span>
                    </button>

                    <button
                      type="button"
                      onClick={() => void handleExportCustomMix("wav")}
                      className="flex w-full items-center justify-between gap-2 rounded-xl px-3 py-2.5 text-left transition hover:opacity-85"
                      style={{ backgroundColor: "var(--bg-canvas)" }}
                    >
                      <div>
                        <p className="text-xs font-bold" style={{ color: "var(--text-main)" }}>
                          Unduh WAV (Studio)
                        </p>
                        <p className="text-[10px]" style={{ color: "var(--text-muted)" }}>
                          Lossless 16-bit · Kualitas penuh
                        </p>
                      </div>
                      <span
                        className="rounded border px-1.5 py-0.5 font-mono text-[10px] font-bold"
                        style={{
                          borderColor: "var(--border-strong)",
                          color: "var(--text-main)",
                        }}
                      >
                        WAV
                      </span>
                    </button>
                  </div>
                </>
              )}
            </div>
            )}
          </div>
        </div>
      </header>

      {/* Crisp 1-Tap Return-to-Landscape Bar after Android File Picker closes */}
      {showLandscapeResumeBar && !landscapeActive && wantedLandscape && canFullscreen && (
        <div
          className="z-20 flex shrink-0 items-center justify-between gap-2 border-b px-3 py-1.5 text-xs font-bold"
          style={{
            backgroundColor: "var(--accent)",
            borderColor: "var(--accent)",
            color: "#ffffff",
          }}
        >
          <button
            type="button"
            onClick={() => void handleEnterLandscape(false)}
            className="flex min-w-0 flex-1 items-center gap-2 text-left"
          >
            <Maximize2 className="h-3.5 w-3.5 shrink-0" />
            <span className="truncate">Ketuk di sini untuk kembali ke Mode Landscape</span>
          </button>
          <button
            type="button"
            data-exit-landscape="1"
            onClick={() => void handleExitLandscape()}
            aria-label="Tetap mode potret"
            className="shrink-0 rounded-md p-1 transition hover:bg-black/15"
          >
            <X className="h-3.5 w-3.5" />
          </button>
        </div>
      )}

      {/* ===================================================================== */}
      {/* VIEW 1: MODE MUDAH (Wide 2-Column Apple Bento — Zero Empty Margins)   */}
      {/* ===================================================================== */}
      {viewMode === "simple" && (
        <main
          className={`mx-auto w-full max-w-7xl flex-1 ${
            isCompactLandscape
              ? "space-y-3 py-3 pl-[max(0.75rem,env(safe-area-inset-left))] pr-[max(0.75rem,env(safe-area-inset-right))]"
              : "space-y-6 px-4 py-6 sm:px-6 sm:py-8 lg:px-8"
          }`}
        >
          <section className="flex flex-col justify-between gap-2 sm:flex-row sm:items-end">
            <div>
              <h1
                className={
                  isCompactLandscape
                    ? "text-base font-extrabold tracking-tight"
                    : "text-2xl font-extrabold tracking-tight sm:text-3xl"
                }
              >
                Pisahkan suara penyanyi dan musik latar dengan mudah.
              </h1>
              <p
                className={isCompactLandscape ? "mt-0.5 text-[11px]" : "mt-1 text-sm sm:text-base"}
                style={{ color: "var(--text-muted)" }}
              >
                Unggah lagu di sebelah kiri, lalu langsung putar, atur suara, dan unduh hasilnya di sebelah kanan.
              </p>
            </div>
          </section>

          <div
            className={`grid items-start ${
              isCompactLandscape
                ? "grid-cols-12 gap-3"
                : "grid-cols-1 gap-6 lg:grid-cols-12"
            }`}
          >
            {/* LEFT COLUMN (5 cols): Langkah 1 — Pilih Lagu & Tujuan */}
            <section
              className={`border ${
                isCompactLandscape
                  ? "col-span-5 space-y-2.5 rounded-2xl p-3.5"
                  : "space-y-4 rounded-3xl p-5 sm:p-6 lg:col-span-5"
              }`}
              style={{
                backgroundColor: "var(--bg-panel)",
                borderColor: "var(--border-subtle)",
                boxShadow: "var(--shadow-card)",
              }}
            >
              <div className="flex items-center justify-between">
                <span className="font-mono text-[11px] font-bold uppercase tracking-wider" style={{ color: "var(--text-faint)" }}>
                  1. Pilih Lagu
                </span>
                {uploadedFile && (
                  <span
                    className="rounded-md px-2 py-0.5 font-mono text-[10px] font-bold"
                    style={{ backgroundColor: "var(--accent-soft)", color: "var(--accent)" }}
                  >
                    SIAP PROSES
                  </span>
                )}
              </div>

              <div
                onClick={() => {
                  if (!isBusy) {
                    openLocalFilePicker();
                  }
                }}
                className={`flex cursor-pointer flex-col items-center justify-center rounded-2xl border-2 border-dashed text-center transition ${
                  isCompactLandscape ? "px-3 py-3.5" : "px-5 py-7"
                }`}
                style={{
                  backgroundColor: "var(--bg-canvas)",
                  borderColor: uploadedFile ? "var(--accent)" : "var(--border-strong)",
                }}
              >
                <div
                  className={`flex items-center justify-center ${
                    isCompactLandscape ? "mb-1.5 h-8 w-8 rounded-xl" : "mb-2.5 h-11 w-11 rounded-2xl"
                  }`}
                  style={{ backgroundColor: "var(--accent-soft)", color: "var(--accent)" }}
                >
                  <Upload className={isCompactLandscape ? "h-4 w-4" : "h-5 w-5"} />
                </div>

                {uploadedFile ? (
                  <>
                    <p className={`max-w-full truncate font-bold ${isCompactLandscape ? "text-xs" : "text-sm"}`}>{uploadedFile.name}</p>
                    <p className={`mt-0.5 ${isCompactLandscape ? "text-[11px]" : "mt-1 text-xs"}`} style={{ color: "var(--text-muted)" }}>
                      {(uploadedFile.size / (1024 * 1024)).toFixed(2)} MB · Klik untuk ganti lagu
                    </p>
                  </>
                ) : (
                  <>
                    <p className={`font-bold ${isCompactLandscape ? "text-xs" : "text-sm sm:text-base"}`}>Pilih file lagu atau seret ke sini</p>
                    <p className={isCompactLandscape ? "mt-0.5 text-[11px]" : "mt-1 text-xs"} style={{ color: "var(--text-muted)" }}>
                      MP3, WAV, FLAC, OGG, M4A (maks. 50 MB)
                    </p>
                    <span
                      className={`inline-flex items-center gap-1.5 rounded-xl font-bold text-white shadow-sm transition ${
                        isCompactLandscape ? "mt-2 px-3 py-1.5 text-[11px]" : "mt-3.5 px-4 py-2 text-xs"
                      }`}
                      style={{ backgroundColor: "var(--accent)" }}
                    >
                      <FolderOpen className="h-3.5 w-3.5" />
                      <span>Pilih File Lagu</span>
                    </span>
                  </>
                )}
              </div>

              {/* Clean Mode Info / Live Switcher */}
              {engineSource === "server" && projectSource !== "TERPISAH" ? (
                <div
                  className="rounded-2xl border px-4 py-3 text-xs"
                  style={{
                    backgroundColor: "var(--bg-subtle)",
                    borderColor: "var(--border-subtle)",
                    color: "var(--text-muted)",
                  }}
                >
                  <p className="font-bold" style={{ color: "var(--text-main)" }}>
                    1x Proses Otomatis Lengkap (2 · 4 · 6 Track)
                  </p>
                  <p className="mt-0.5 leading-relaxed">
                    Tidak perlu pilih mode di awal — setelah selesai, bebas pindah kapan saja antara <strong>2 Track</strong> (Karaoke), <strong>4 Track</strong> (Band), atau <strong>6 Track</strong> (Gitar &amp; Piano) tanpa proses ulang.
                  </p>
                </div>
              ) : (
              <div className="space-y-2">
                {[
                  {
                    id: "2stems" as const,
                    title: "Karaoke & Vokal",
                    count: "2 Track",
                    desc: "Suara penyanyi & musik latar terpisah bersih dan ringan di HP.",
                  },
                  {
                    id: "4stems" as const,
                    title: "Pecah Band",
                    count: "4 Track",
                    desc: "Pisahkan Vokal, Drum, Bass, dan Instrumen lainnya.",
                  },
                  ...(canUse6Track
                    ? [
                        {
                          id: "6stems" as const,
                          title: "Studio Lengkap",
                          count: "6 Track",
                          desc:
                            engineSource === "browser"
                              ? "Pisahan khusus Gitar & Piano langsung di browser laptop (~130 MB sekali unduh)."
                              : "Tambah pisahan khusus Gitar dan Piano secara terpisah.",
                        },
                      ]
                    : []),
                ].map((opt) => {
                  const selected = separationMode === opt.id;
                  return (
                    <button
                      key={opt.id}
                      type="button"
                      disabled={switchingMode !== null}
                      onClick={() => void handleSeparationModeChange(opt.id)}
                      className="flex w-full items-center justify-between gap-3 rounded-2xl border px-4 py-3 text-left transition disabled:opacity-60"
                      style={{
                        backgroundColor: selected ? "var(--accent-soft)" : "var(--bg-subtle)",
                        borderColor: selected ? "var(--accent)" : "var(--border-subtle)",
                      }}
                    >
                      <div className="min-w-0">
                        <p className="text-sm font-bold">{opt.title}</p>
                        <p className="mt-0.5 text-xs" style={{ color: "var(--text-muted)" }}>
                          {opt.desc}
                        </p>
                      </div>
                      <span
                        className="inline-flex shrink-0 items-center gap-1 rounded-md px-2 py-0.5 font-mono text-[11px] font-bold"
                        style={{
                          backgroundColor: selected ? "var(--accent)" : "var(--bg-panel)",
                          color: selected ? "#ffffff" : "var(--text-muted)",
                        }}
                      >
                        {switchingMode === opt.id && <Loader2 className="h-3 w-3 animate-spin" />}
                        {opt.count}
                      </span>
                    </button>
                  );
                })}
              </div>
              )}

              {/* Actions — shown once a file is selected or separation is running */}
              <div className="space-y-2 pt-1">
                {(uploadedFile || isBusy) && (
                  <button
                    type="button"
                    onClick={startSeparation}
                    disabled={isBusy}
                    className={`inline-flex w-full items-center justify-center gap-2 font-bold transition disabled:opacity-50 ${
                      isCompactLandscape ? "rounded-xl px-4 py-2.5 text-xs" : "rounded-2xl px-5 py-3.5 text-sm"
                    }`}
                    style={
                      uploadedFile && projectSource === "LOKAL"
                        ? { backgroundColor: "var(--accent)", color: "#ffffff" }
                        : {
                            backgroundColor: "var(--ink-bg)",
                            color: "var(--ink-fg)",
                          }
                    }
                  >
                    {isBusy ? (
                      <>
                        <Loader2 className="h-4 w-4 animate-spin" />
                        <span>
                          Memproses... {progressPercent}% ({formatClock(elapsedSec)})
                        </span>
                      </>
                    ) : (
                      <span>
                        {uploadedFile && projectSource === "LOKAL"
                          ? "Pisah Vokal AI"
                          : "Pilih Lagu Lain"}
                      </span>
                    )}
                  </button>
                )}

                {!isBusy && (
                  <p className="text-center text-[11px]" style={{ color: "var(--text-faint)" }}>
                    Hanya mau atur Tempo, EQ, atau Potong lagu? Langsung buka di Mode Studio atau tab Playlist (gratis 0 kuota AI).
                  </p>
                )}

                {isBusy && (
                  <div
                    className="space-y-1.5 rounded-2xl border p-3"
                    style={{
                      backgroundColor: "var(--bg-canvas)",
                      borderColor: "var(--border-subtle)",
                    }}
                  >
                    <div className="flex items-center justify-between gap-2 text-[11px] font-semibold">
                      <span className="truncate">{statusMessage}</span>
                      <span className="shrink-0 font-mono font-bold" style={{ color: "var(--accent)" }}>
                        {progressPercent}%
                      </span>
                    </div>
                    <div
                      className="h-2 w-full overflow-hidden rounded-full"
                      style={{ backgroundColor: "var(--bg-subtle)" }}
                    >
                      <div
                        className="h-full rounded-full transition-[width] duration-300"
                        style={{
                          width: `${Math.max(4, progressPercent)}%`,
                          backgroundColor: "var(--accent)",
                        }}
                      />
                    </div>
                  </div>
                )}

                {hasOriginalTrack ? (
                  <button
                    type="button"
                    onClick={() =>
                      setFx((prev) => ({ ...prev, karaokeCenterCut: !prev.karaokeCenterCut }))
                    }
                    className="inline-flex w-full items-center justify-center gap-2 rounded-2xl border px-4 py-2.5 text-xs font-bold transition"
                    style={{
                      backgroundColor: fx.karaokeCenterCut ? "var(--ink-bg)" : "var(--bg-subtle)",
                      borderColor: "var(--border-subtle)",
                      color: fx.karaokeCenterCut ? "var(--ink-fg)" : "var(--text-main)",
                    }}
                  >
                    <MicOff className="h-4 w-4" />
                    <span>{fx.karaokeCenterCut ? "Karaoke Cepat Lokal: AKTIF" : "Coba Karaoke Cepat Lokal"}</span>
                  </button>
                ) : tracks.length > 0 ? (
                  <button
                    type="button"
                    onClick={loadDemoSession}
                    className="inline-flex w-full items-center justify-center gap-2 rounded-2xl border px-4 py-2.5 text-xs font-bold transition"
                    style={{
                      backgroundColor: "var(--bg-subtle)",
                      borderColor: "var(--border-subtle)",
                      color: "var(--text-main)",
                    }}
                  >
                    <Music className="h-4 w-4" />
                    <span>Muat Lagu Contoh</span>
                  </button>
                ) : null}
              </div>

              {errorMessage && (
                <div
                  className="rounded-xl border px-4 py-3 text-xs font-medium"
                  style={{
                    backgroundColor: "var(--accent-soft)",
                    borderColor: "var(--accent)",
                  }}
                >
                  {errorMessage}
                </div>
              )}
            </section>

            {/* RIGHT COLUMN (7 cols): Langkah 2 — Pemutar, Slider Track & Unduh */}
            <section
              className={`border ${
                isCompactLandscape
                  ? "col-span-7 space-y-3 rounded-2xl p-3.5"
                  : "space-y-5 rounded-3xl p-5 sm:p-6 lg:col-span-7"
              }`}
              style={{
                backgroundColor: "var(--bg-panel)",
                borderColor: "var(--border-subtle)",
                boxShadow: "var(--shadow-card)",
              }}
            >
              <div className="flex items-center justify-between">
                <span className="font-mono text-[11px] font-bold uppercase tracking-wider" style={{ color: "var(--text-faint)" }}>
                  2. Putar, Atur Suara & Unduh
                </span>
                {tracks.length > 0 && (
                  <span className="font-mono text-xs font-semibold" style={{ color: "var(--text-muted)" }}>
                    {metrics.bpm} BPM · {metrics.musicalKey}
                  </span>
                )}
              </div>

              {tracks.length === 0 && !isLoadingAudio ? (
                <div className="space-y-4 py-4">
                  <div
                    className="flex flex-col items-center rounded-2xl border border-dashed px-5 py-8 text-center"
                    style={{
                      backgroundColor: "var(--bg-canvas)",
                      borderColor: "var(--border-strong)",
                    }}
                  >
                    <Music className="mb-2.5 h-8 w-8" style={{ color: "var(--text-faint)" }} />
                    <p className="text-sm font-bold sm:text-base">
                      Hasil pemisahan akan muncul di sini
                    </p>
                    <p className="mt-1 max-w-md text-xs leading-relaxed" style={{ color: "var(--text-muted)" }}>
                      Unggah lagu di kolom kiri untuk mulai memisahkan vokal dan musik, atau coba langsung menggunakan lagu contoh interaktif.
                    </p>
                    <button
                      type="button"
                      onClick={loadDemoSession}
                      className="mt-4 inline-flex items-center gap-2 rounded-xl border px-4 py-2 text-xs font-bold transition hover:opacity-85"
                      style={{
                        backgroundColor: "var(--bg-panel)",
                        borderColor: "var(--border-strong)",
                        color: "var(--text-main)",
                      }}
                    >
                      <Play className="h-3.5 w-3.5 fill-current" style={{ color: "var(--accent-text)" }} />
                      Coba Lagu Contoh (4 Track)
                    </button>
                  </div>

                  {localHistory.length + history.length > 0 && (
                    <div className="space-y-2">
                      <div className="flex items-center justify-between gap-2">
                        <p className="font-mono text-[10px] font-bold uppercase tracking-wider" style={{ color: "var(--text-faint)" }}>
                          Lanjutkan dari Riwayat
                        </p>
                        <button
                          type="button"
                          onClick={() => {
                            handleViewModeChange("pro");
                            setWorkspaceView("library");
                          }}
                          className="text-[11px] font-bold underline-offset-4 hover:underline"
                          style={{ color: "var(--accent-text)" }}
                        >
                          Lihat Semua ({localHistory.length + history.length})
                        </button>
                      </div>
                      <div
                        className={`grid gap-2 ${
                          localHistory.length + history.length === 1 ? "grid-cols-1" : "grid-cols-1 sm:grid-cols-2"
                        }`}
                      >
                        {localHistory.slice(0, 4).map((item) => (
                          <button
                            key={item.id}
                            type="button"
                            onClick={() => handleOpenLocalHistory(item.id)}
                            disabled={restoringHistoryId !== null}
                            className="flex items-center justify-between gap-2 rounded-xl border px-3.5 py-2.5 text-left transition hover:opacity-85 disabled:opacity-50"
                            style={{
                              backgroundColor: "var(--bg-canvas)",
                              borderColor: "var(--border-subtle)",
                            }}
                          >
                            <div className="min-w-0">
                              <p className="truncate text-xs font-bold">{item.fileName}</p>
                              <p className="font-mono text-[10px]" style={{ color: "var(--text-faint)" }}>
                                {item.preferredMode === "6stems" ? "6 Track" : item.preferredMode === "2stems" ? "2 Track" : "4 Track"} · {formatClock(item.duration)} · {item.createdAt}
                              </p>
                            </div>
                            {restoringHistoryId === item.id ? (
                              <Loader2 className="h-3.5 w-3.5 shrink-0 animate-spin" style={{ color: "var(--accent-text)" }} />
                            ) : (
                              <span
                                className="flex h-6 w-6 shrink-0 items-center justify-center rounded-full"
                                style={{ backgroundColor: "var(--accent-soft)", color: "var(--accent-text)" }}
                              >
                                <Play className="ml-0.5 h-3 w-3 fill-current" />
                              </span>
                            )}
                          </button>
                        ))}
                        {history.slice(0, Math.max(1, 4 - localHistory.length)).map((item) => (
                          <button
                            key={item.id}
                            type="button"
                            onClick={() => handleOpenServerHistory(item)}
                            disabled={restoringHistoryId !== null}
                            className="flex items-center justify-between gap-2 rounded-xl border px-3.5 py-2.5 text-left transition hover:opacity-85 disabled:opacity-50"
                            style={{
                              backgroundColor: "var(--bg-canvas)",
                              borderColor: "var(--border-subtle)",
                            }}
                          >
                            <div className="min-w-0">
                              <p className="truncate text-xs font-bold">{item.fileName}</p>
                              <p className="font-mono text-[10px]" style={{ color: "var(--text-faint)" }}>
                                CLOUD · {item.mode === "2stems" ? "2 Track" : item.mode === "6stems" ? "6 Track" : "4 Track"} · {item.createdAt}
                              </p>
                            </div>
                            {restoringHistoryId === item.id ? (
                              <Loader2 className="h-3.5 w-3.5 shrink-0 animate-spin" style={{ color: "var(--accent-text)" }} />
                            ) : (
                              <span
                                className="flex h-6 w-6 shrink-0 items-center justify-center rounded-full"
                                style={{ backgroundColor: "var(--accent-soft)", color: "var(--accent-text)" }}
                              >
                                <Play className="ml-0.5 h-3 w-3 fill-current" />
                              </span>
                            )}
                          </button>
                        ))}
                      </div>
                    </div>
                  )}
                </div>
              ) : (
                <>
                  <div
                    className="flex flex-col justify-between gap-4 border-b pb-4 sm:flex-row sm:items-center"
                    style={{ borderColor: "var(--border-subtle)" }}
                  >
                    <div className="flex items-center gap-3.5">
                      <button
                        type="button"
                        onClick={togglePlay}
                        disabled={tracks.length === 0 || isLoadingAudio}
                        className="flex h-12 w-12 shrink-0 items-center justify-center rounded-2xl transition hover:opacity-90 disabled:opacity-40"
                        style={{ backgroundColor: "var(--ink-bg)", color: "var(--ink-fg)" }}
                        aria-label={isPlaying ? "Jeda lagu" : "Putar lagu"}
                      >
                        {isPlaying ? (
                          <Pause className="h-5 w-5 fill-current" />
                        ) : (
                          <Play className="ml-0.5 h-5 w-5 fill-current" />
                        )}
                      </button>
                      <div className="min-w-0">
                        <span
                          className="rounded-md px-2 py-0.5 font-mono text-[10px] font-bold"
                          style={{ backgroundColor: "var(--bg-subtle)", color: "var(--text-muted)" }}
                        >
                          {projectSource}
                        </span>
                        <h2 className="mt-1 truncate text-base font-extrabold sm:text-lg">{projectTitle}</h2>
                      </div>
                    </div>

                    <div className="flex flex-wrap items-center gap-2">
                      {projectSource === "TERPISAH" && (
                        <div
                          className="inline-flex select-none rounded-xl border p-0.5"
                          style={{
                            backgroundColor: "var(--bg-subtle)",
                            borderColor: "var(--border-subtle)",
                          }}
                        >
                          {(
                            [
                              { id: "2stems" as const, label: "2 Track" },
                              { id: "4stems" as const, label: "4 Track" },
                              ...(canUse6Track
                                ? [{ id: "6stems" as const, label: "6 Track" }]
                                : []),
                            ]
                          ).map((m) => (
                            <button
                              key={m.id}
                              type="button"
                              disabled={switchingMode !== null}
                              onClick={() => void handleSeparationModeChange(m.id)}
                              className="inline-flex select-none items-center gap-1 rounded-lg px-2.5 py-1 text-[11px] font-bold transition disabled:opacity-60"
                              style={{
                                backgroundColor: separationMode === m.id ? "var(--bg-panel)" : "transparent",
                                color: separationMode === m.id ? "var(--text-main)" : "var(--text-muted)",
                              }}
                            >
                              {switchingMode === m.id && <Loader2 className="h-3 w-3 animate-spin" />}
                              {m.label}
                            </button>
                          ))}
                        </div>
                      )}
                      <button
                        type="button"
                        onClick={() => handleSeek(0)}
                        className="inline-flex items-center gap-1.5 rounded-xl border px-3 py-1.5 text-xs font-semibold"
                        style={{
                          backgroundColor: "var(--bg-subtle)",
                          borderColor: "var(--border-subtle)",
                        }}
                      >
                        <RotateCcw className="h-3.5 w-3.5" />
                        Ulang
                      </button>
                      <span className="font-mono text-sm font-bold tabular-nums">
                        {formatClock(currentTime)}{" "}
                        <span style={{ color: "var(--text-faint)" }}>/ {formatClock(duration)}</span>
                      </span>
                    </div>
                  </div>

                  <input
                    type="range"
                    min="0"
                    max={Math.max(0.1, duration)}
                    step="0.05"
                    value={currentTime}
                    onChange={(e) => handleSeek(parseFloat(e.target.value))}
                    className="h-2 w-full cursor-pointer"
                    aria-label="Posisi waktu lagu"
                  />

                  {tracks.length > 1 && (
                    <div className="flex flex-wrap items-center gap-2">
                      <span className="mr-1 text-xs font-semibold" style={{ color: "var(--text-muted)" }}>
                        Pilihan Cepat:
                      </span>
                      {[
                        { id: "full" as const, label: "Lagu Penuh" },
                        { id: "karaoke" as const, label: "Karaoke (Tanpa Vokal)" },
                        { id: "acapella" as const, label: "Suara Penyanyi Saja" },
                      ].map((btn) => {
                        const isActive = activeMixPreset === btn.id;
                        return (
                          <button
                            key={btn.id}
                            type="button"
                            onClick={() => applyMixPreset(btn.id)}
                            className="inline-flex items-center gap-1.5 rounded-xl border px-3 py-1.5 text-xs font-bold transition"
                            style={{
                              backgroundColor: isActive ? "var(--ink-bg)" : "var(--bg-subtle)",
                              borderColor: isActive ? "var(--ink-bg)" : "var(--border-subtle)",
                              color: isActive ? "var(--ink-fg)" : "var(--text-main)",
                            }}
                          >
                            {isActive && (
                              <span
                                className="h-1.5 w-1.5 rounded-full"
                                style={{ backgroundColor: "var(--accent)" }}
                              />
                            )}
                            {btn.label}
                          </button>
                        );
                      })}
                    </div>
                  )}

                  {isLoadingAudio ? (
                    <div className="flex h-36 items-center justify-center text-sm" style={{ color: "var(--text-muted)" }}>
                      <Loader2 className="mr-2 h-4 w-4 animate-spin" />
                      {loadingAudioLabel}
                    </div>
                  ) : (
                    <div className="space-y-2.5">
                      {tracks.map((track) => {
                        const isAudible = anySolo ? track.solo : !track.muted;
                        return (
                          <div
                            key={track.key}
                            className="flex flex-col gap-3 rounded-2xl border px-4 py-3 sm:flex-row sm:items-center"
                            style={{
                              backgroundColor: "var(--bg-canvas)",
                              borderColor: "var(--border-subtle)",
                              opacity: isAudible ? 1 : 0.65,
                            }}
                          >
                            <div className="flex min-w-[165px] items-center gap-2.5">
                              <span
                                className="h-3 w-3 shrink-0 rounded-full"
                                style={{ backgroundColor: track.color }}
                              />
                              <div className="min-w-0">
                                <p className="truncate text-sm font-bold">{track.label}</p>
                                <p className="truncate text-[11px]" style={{ color: "var(--text-muted)" }}>
                                  {track.subtitle}
                                </p>
                              </div>
                            </div>

                            <div className="flex flex-1 items-center gap-2.5">
                              <button
                                type="button"
                                onClick={() => {
                                  recordUndoPoint(`mute:${track.key}`);
                                  updateTracks((prev) =>
                                    prev.map((t) =>
                                      t.key === track.key ? { ...t, muted: !t.muted, solo: false } : t
                                    )
                                  );
                                }}
                                className="rounded-lg border p-1.5"
                                style={{
                                  backgroundColor: "var(--bg-panel)",
                                  borderColor: "var(--border-subtle)",
                                  color: isAudible ? "var(--text-main)" : "var(--accent)",
                                }}
                              >
                                {isAudible ? <Volume2 className="h-4 w-4" /> : <VolumeX className="h-4 w-4" />}
                              </button>

                              <input
                                type="range"
                                min="0"
                                max="1.25"
                                step="0.01"
                                value={track.muted ? 0 : track.volume}
                                onChange={(e) => {
                                  const val = parseFloat(e.target.value);
                                  recordUndoPoint(`drag:vol:${track.key}`);
                                  updateTracks((prev) =>
                                    prev.map((t) =>
                                      t.key === track.key ? { ...t, volume: val, muted: val === 0 } : t
                                    )
                                  );
                                }}
                                className="h-2 flex-1 cursor-pointer"
                              />

                              <span className="w-10 text-right font-mono text-xs font-bold tabular-nums">
                                {!isAudible ? "0%" : `${Math.round(track.volume * 100)}%`}
                              </span>
                            </div>

                            <div className="flex shrink-0 items-center gap-1.5">
                              <button
                                type="button"
                                onClick={() => void handleDownloadSingleStem(track, "mp3")}
                                disabled={exportingStemId !== null}
                                className="inline-flex items-center justify-center gap-1 rounded-xl px-2.5 py-1.5 text-xs font-bold text-white transition hover:opacity-90 disabled:opacity-50"
                                style={{ backgroundColor: "var(--accent)" }}
                                title={`Unduh ${track.label} sebagai MP3 ringan`}
                              >
                                {exportingStemId === `${track.key}:mp3` ? (
                                  <Loader2 className="h-3 w-3 animate-spin" />
                                ) : (
                                  <Download className="h-3 w-3" />
                                )}
                                MP3
                              </button>
                              <button
                                type="button"
                                onClick={() => void handleDownloadSingleStem(track, "wav")}
                                disabled={exportingStemId !== null}
                                className="inline-flex items-center justify-center gap-1 rounded-xl border px-2.5 py-1.5 text-xs font-bold transition hover:opacity-85 disabled:opacity-50"
                                style={{
                                  backgroundColor: "var(--bg-panel)",
                                  borderColor: "var(--border-subtle)",
                                }}
                                title={`Unduh ${track.label} sebagai WAV kualitas studio`}
                              >
                                {exportingStemId === `${track.key}:wav` ? (
                                  <Loader2 className="h-3 w-3 animate-spin" />
                                ) : (
                                  <Download className="h-3 w-3" />
                                )}
                                WAV
                              </button>
                            </div>
                          </div>
                        );
                      })}
                    </div>
                  )}
                </>
              )}
            </section>
          </div>

          {publicStats && (
            <div className="flex justify-center pt-1">
              <div
                title={
                  publicStats.configured
                    ? "Statistik penggunaan publik secara langsung"
                    : "Mode statistik lokal (hubungkan Upstash Redis di Vercel Storage untuk hitungan global)"
                }
                className="inline-flex flex-wrap items-center justify-center gap-x-4 gap-y-1 rounded-full border px-4 py-1.5 font-mono text-[11px]"
                style={{
                  backgroundColor: "var(--bg-panel)",
                  borderColor: "var(--border-subtle)",
                  color: "var(--text-muted)",
                }}
              >
                <span className="inline-flex items-center gap-1.5">
                  <span
                    className="h-1.5 w-1.5 rounded-full"
                    style={{ backgroundColor: publicStats.configured ? "#10b981" : "#f59e0b" }}
                  />
                  <strong style={{ color: "var(--text-main)" }}>
                    {formatStatCount(publicStats.views)}
                  </strong>{" "}
                  Kunjungan
                </span>
                <span style={{ color: "var(--border-strong)" }}>·</span>
                <span>
                  <strong style={{ color: "var(--text-main)" }}>
                    {formatStatCount(publicStats.separations)}
                  </strong>{" "}
                  Lagu Dipisah
                </span>
                <span style={{ color: "var(--border-strong)" }}>·</span>
                <span>
                  <strong style={{ color: "var(--text-main)" }}>
                    {formatStatCount(publicStats.exports)}
                  </strong>{" "}
                  Unduhan
                </span>
              </div>
            </div>
          )}

          {/* SEO-Friendly Collapsible FAQ & Feature Overview (Zero Studio Clutter) */}
          <section
            aria-label="Panduan dan Pertanyaan Umum UraiNada"
            className="space-y-3 rounded-3xl border p-5 sm:p-6"
            style={{
              backgroundColor: "var(--bg-panel)",
              borderColor: "var(--border-subtle)",
            }}
          >
            <div className="space-y-1">
              <h2 className="text-sm font-extrabold sm:text-base">
                Tentang UraiNada — Pemisah Vokal &amp; Musik AI Gratis
              </h2>
              <p className="text-xs leading-relaxed" style={{ color: "var(--text-muted)" }}>
                UraiNada (Urai Nada) membantu musisi, penyanyi karaoke, dan kreator konten
                memisahkan suara penyanyi, drum, bass, gitar, dan piano dari lagu MP3, WAV, FLAC,
                OGG, atau M4A langsung di browser tanpa login, sekaligus memutar playlist dengan
                efek Slowed + Reverb, Nightcore, dan Bass Boost.
              </p>
            </div>
            <div className="grid grid-cols-1 gap-2 sm:grid-cols-2">
              {[
                {
                  q: "Apa beda 2 Track, 4 Track, dan 6 Track?",
                  a: "2 Track memisahkan Suara Penyanyi dan Musik Karaoke. 4 Track memisahkan Vokal, Drum, Bass, dan Instrumen Lainnya. 6 Track memisahkan hingga Gitar dan Piano secara terpisah dengan AI HTDemucs.",
                },
                {
                  q: "Apakah file lagu saya diunggah atau disimpan?",
                  a: "Di laptop/PC pemisahan AI berjalan 100% lokal di browser tanpa unggah. Di HP pemisahan dibantu Cloud AI ringan agar RAM tidak penuh dan file asli langsung dihapus otomatis setelah selesai.",
                },
                {
                  q: "Bagaimana cara pakai Slowed + Reverb banyak lagu sekaligus?",
                  a: "Buka tab Playlist di bagian atas, pilih 10 sampai 100 lagu dari perangkat, lalu aktifkan Slowed + Reverb, Nightcore, Bass Boost, Lo-Fi, atau Konser. Hasilnya bisa diunduh satuan atau sekaligus sebagai arsip ZIP (MP3/WAV).",
                },
                {
                  q: "Bisa potong lagu, ubah tempo, atau atur EQ tanpa pisah AI?",
                  a: "Bisa. Cukup buka file audio di Mode Studio lalu langsung atur Equalizer 3-Band, Reverb, Tempo & Nada, atau Potong & Loop A-B gratis tanpa menyentuh kuota pemisahan AI.",
                },
              ].map((item) => (
                <details
                  key={item.q}
                  className="rounded-2xl border px-3.5 py-2.5 text-xs"
                  style={{
                    backgroundColor: "var(--bg-canvas)",
                    borderColor: "var(--border-subtle)",
                  }}
                >
                  <summary className="cursor-pointer font-bold">{item.q}</summary>
                  <p className="mt-1.5 leading-relaxed" style={{ color: "var(--text-muted)" }}>
                    {item.a}
                  </p>
                </details>
              ))}
            </div>
          </section>

          <SupportFooter />
        </main>
      )}

      {/* ===================================================================== */}
      {/* VIEW 2: MODE STUDIO (3-Pane Apple macOS Logic / Linear Shell)         */}
      {/* ===================================================================== */}
      {viewMode === "pro" && (
        <div className="flex min-h-0 flex-1 flex-col md:flex-row md:overflow-hidden">
          {/* PANE 1: LEFT MACOS SIDEBAR (2-Row Mobile Dock + Vertical Desktop Sidebar) */}
          <aside
            className={`flex shrink-0 flex-col gap-2 border-b px-3 py-2 md:items-stretch md:justify-between md:overflow-y-auto md:border-r md:border-b-0 ${
              landscapeActive
                ? "md:w-[144px] md:px-2 md:py-2"
                : "md:w-52 md:px-3 md:pt-4 md:pb-3"
            }`}
            style={{
              backgroundColor: "var(--bg-sidebar)",
              borderColor: "var(--border-subtle)",
            }}
          >
            <div className="flex flex-col gap-2 md:items-stretch md:gap-4">
              {/* Row 1 on mobile (scrollable nav), stacked vertically on desktop */}
              <div className="flex flex-row items-center gap-1.5 overflow-x-auto md:flex-col md:items-stretch md:gap-4 md:overflow-visible">
                {/* Single Clean File Action: subtle neutral when empty dropzone owns primary CTA, emphasized once audio is loaded */}
                <button
                  type="button"
                  onClick={openLocalFilePicker}
                  disabled={isBusy}
                  title={
                    tracks.length > 0
                      ? "Ganti file audio lokal tanpa menjalankan AI (gratis untuk EQ, Tempo & Potong)"
                      : "Buka file audio lokal dari perangkat"
                  }
                  className="flex shrink-0 items-center justify-center gap-1.5 whitespace-nowrap rounded-xl border px-3 py-2 text-xs font-bold transition hover:opacity-90 disabled:opacity-45 md:w-full md:gap-2"
                  style={
                    tracks.length > 0
                      ? {
                          backgroundColor: "var(--accent-soft)",
                          borderColor: "var(--accent)",
                          color: "var(--accent-text)",
                        }
                      : {
                          backgroundColor: "var(--bg-panel)",
                          borderColor: "var(--border-subtle)",
                          color: "var(--text-main)",
                        }
                  }
                >
                  {tracks.length > 0 ? (
                    <FolderOpen className="h-4 w-4 shrink-0" />
                  ) : (
                    <Plus className="h-4 w-4 shrink-0" />
                  )}
                  <span>{tracks.length > 0 ? "Ganti Audio" : "Buka File Audio"}</span>
                </button>

                {/* Group 1: WORKSPACE (Switches Center View Immediately) */}
                <div className="flex shrink-0 flex-row gap-1.5 md:flex-col">
                  <p
                    className="mb-1 hidden px-2.5 font-mono text-[10px] font-bold uppercase tracking-wider md:block"
                    style={{ color: "var(--text-faint)" }}
                  >
                    Workspace
                  </p>
                  <button
                    type="button"
                    onClick={() => setWorkspaceView("mixer")}
                    className="flex shrink-0 items-center gap-2 rounded-lg px-2.5 py-2 text-xs font-semibold transition md:gap-2.5"
                    style={{
                      backgroundColor: workspaceView === "mixer" ? "var(--bg-panel)" : "transparent",
                      color: workspaceView === "mixer" ? "var(--text-main)" : "var(--text-muted)",
                      boxShadow: workspaceView === "mixer" ? "0 1px 2px rgba(0,0,0,0.06)" : "none",
                    }}
                  >
                    <Layers
                      className="h-4 w-4 shrink-0"
                      style={{ color: workspaceView === "mixer" ? "var(--accent)" : "var(--text-faint)" }}
                    />
                    <span>Mixer Track</span>
                  </button>

                  <button
                    type="button"
                    onClick={() => setWorkspaceView("library")}
                    className="flex shrink-0 items-center justify-between gap-2 rounded-lg px-2.5 py-2 text-xs font-semibold transition"
                    style={{
                      backgroundColor: workspaceView === "library" ? "var(--bg-panel)" : "transparent",
                      color: workspaceView === "library" ? "var(--text-main)" : "var(--text-muted)",
                      boxShadow: workspaceView === "library" ? "0 1px 2px rgba(0,0,0,0.06)" : "none",
                    }}
                  >
                    <span className="flex items-center gap-2 md:gap-2.5">
                      <History
                        className="h-4 w-4 shrink-0"
                        style={{ color: workspaceView === "library" ? "var(--accent)" : "var(--text-faint)" }}
                      />
                      <span>Riwayat</span>
                    </span>
                    {localHistory.length + history.length > 0 && (
                      <span
                        className="rounded-full px-1.5 py-0.2 font-mono text-[10px] font-bold"
                        style={{ backgroundColor: "var(--bg-subtle)", color: "var(--text-muted)" }}
                      >
                        {localHistory.length + history.length}
                      </span>
                    )}
                  </button>
                </div>
              </div>

              {/* Group 2: INSPEKTOR EFEK (Always-Visible 3-Column Strip on Mobile, Vertical Group on Desktop) */}
              <div className="grid grid-cols-3 gap-1.5 md:flex md:flex-col">
                <p
                  className="mb-1 hidden px-2.5 font-mono text-[10px] font-bold uppercase tracking-wider md:block"
                  style={{ color: "var(--text-faint)" }}
                >
                  Inspektor Efek
                </p>

                {[
                  { id: "eq" as const, label: "Equalizer & Efek", mobileLabel: "EQ & Efek", icon: Sliders, activeDot: eqModified },
                  { id: "speed" as const, label: "Tempo & Nada", mobileLabel: "Tempo", icon: Gauge, activeDot: speedModified },
                  { id: "cutter" as const, label: "Potong & Loop", mobileLabel: "Potong A-B", icon: Scissors, activeDot: cutterModified },
                ].map((tool) => {
                  const Icon = tool.icon;
                  const isOpen = inspector === tool.id && workspaceView === "mixer";
                  return (
                    <button
                      key={tool.id}
                      type="button"
                      onClick={() => toggleInspector(tool.id)}
                      className="flex items-center justify-center gap-1.5 rounded-lg border px-2 py-2 text-[11px] font-semibold transition md:justify-between md:border-0 md:px-2.5 md:text-xs"
                      style={{
                        backgroundColor: isOpen ? "var(--bg-panel)" : "transparent",
                        borderColor: isOpen ? "var(--accent)" : "var(--border-subtle)",
                        color: isOpen ? "var(--text-main)" : "var(--text-muted)",
                        boxShadow: isOpen ? "0 1px 2px rgba(0,0,0,0.06)" : "none",
                      }}
                    >
                      <span className="flex min-w-0 items-center gap-1.5 md:gap-2.5">
                        <Icon
                          className="h-3.5 w-3.5 shrink-0 md:h-4 md:w-4"
                          style={{ color: isOpen ? "var(--accent-text)" : "var(--text-faint)" }}
                        />
                        <span className="truncate md:hidden">{tool.mobileLabel}</span>
                        <span className="hidden md:inline">{tool.label}</span>
                      </span>
                      {tool.activeDot && (
                        <span
                          className="h-1.5 w-1.5 shrink-0 rounded-full"
                          style={{ backgroundColor: "var(--accent)" }}
                        />
                      )}
                    </button>
                  );
                })}
              </div>
            </div>

            {/* Pinned Sidebar Footer (Always Visible Inside Locked macOS Viewport; hidden in tight phone landscape) */}
            <div
              className={landscapeActive ? "hidden" : "hidden space-y-2 border-t pt-3 pb-8 md:block"}
              style={{ borderColor: "var(--border-subtle)" }}
            >
              {publicStats && (
                <div
                  title={
                    publicStats.configured
                      ? "Statistik penggunaan publik secara langsung"
                      : "Mode statistik lokal (hubungkan Upstash Redis di Vercel Storage untuk hitungan global)"
                  }
                  className="rounded-xl border p-2.5 font-mono text-[10px]"
                  style={{
                    backgroundColor: "var(--bg-panel)",
                    borderColor: "var(--border-subtle)",
                    color: "var(--text-muted)",
                  }}
                >
                  <div className="mb-1.5 flex items-center gap-1.5 font-sans text-[10px] font-bold uppercase tracking-wider" style={{ color: "var(--text-faint)" }}>
                    <span
                      className="h-1.5 w-1.5 rounded-full"
                      style={{ backgroundColor: publicStats.configured ? "#10b981" : "#f59e0b" }}
                    />
                    <span>Statistik Web</span>
                  </div>
                  <div className="flex justify-between">
                    <span>Kunjungan</span>
                    <strong style={{ color: "var(--text-main)" }}>{formatStatCount(publicStats.views)}</strong>
                  </div>
                  <div className="mt-1 flex justify-between">
                    <span>Lagu Dipisah</span>
                    <strong style={{ color: "var(--text-main)" }}>{formatStatCount(publicStats.separations)}</strong>
                  </div>
                  <div className="mt-1 flex justify-between">
                    <span>Unduhan</span>
                    <strong style={{ color: "var(--text-main)" }}>{formatStatCount(publicStats.exports)}</strong>
                  </div>
                </div>
              )}

              <div
                className="rounded-xl border p-2.5 font-mono text-[10px]"
                style={{
                  backgroundColor: "var(--bg-panel)",
                  borderColor: "var(--border-subtle)",
                  color: "var(--text-muted)",
                }}
              >
                <div className="flex justify-between">
                  <span>Putar / Jeda</span>
                  <kbd className="font-bold">Space</kbd>
                </div>
                <div className="mt-1 flex justify-between">
                  <span>Ulang / Loop</span>
                  <kbd className="font-bold">R / L</kbd>
                </div>
                <div className="mt-1 flex justify-between">
                  <span>Metronome</span>
                  <kbd className="font-bold">C</kbd>
                </div>
                <div className="mt-1 flex justify-between">
                  <span>Set Potong A / B</span>
                  <kbd className="font-bold">[ / ]</kbd>
                </div>
                <div className="mt-1 flex items-center justify-between gap-2 whitespace-nowrap">
                  <span>Undo / Redo</span>
                  <kbd className="font-bold">Ctrl+Z/Y</kbd>
                </div>
              </div>

              <div
                className="space-y-1.5 rounded-xl border p-2.5 text-[10px]"
                style={{
                  backgroundColor: "var(--bg-panel)",
                  borderColor: "var(--border-subtle)",
                  color: "var(--text-muted)",
                }}
              >
                <a
                  href={SOCIABUZZ_SUPPORT_URL}
                  target="_blank"
                  rel="noopener noreferrer"
                  className="flex items-center justify-center gap-1.5 rounded-lg px-2 py-1.5 font-bold transition hover:opacity-90"
                  style={{
                    backgroundColor: "var(--accent-soft)",
                    color: "var(--accent-text)",
                  }}
                >
                  <Coffee className="h-3.5 w-3.5 shrink-0" />
                  <span>Bantu Biaya VPS</span>
                </a>
                <p className="text-center" style={{ color: "var(--text-faint)" }}>
                  Built by{" "}
                  <a
                    href={GITHUB_PROFILE_URL}
                    target="_blank"
                    rel="noopener noreferrer"
                    className="font-bold underline-offset-2 hover:underline"
                    style={{ color: "var(--text-main)" }}
                  >
                    ben_dev
                  </a>
                </p>
              </div>
            </div>
          </aside>

          {/* PANE 2: CENTER MAIN WORKSPACE */}
          <main className="flex min-w-0 flex-1 flex-col overflow-hidden">
            {/* =============================================================== */}
            {/* WORKSPACE A: MIXER TRACK TIMELINE                               */}
            {/* =============================================================== */}
            {workspaceView === "mixer" && (
              <div className="flex min-h-0 flex-1 flex-col">
                {/* Slim Single-Row Action Bar (Shown only when tracks are loaded) */}
                {tracks.length > 0 && (
                <div
                  className="flex shrink-0 flex-wrap items-center justify-between gap-2 border-b px-4 py-2.5"
                  style={{
                    backgroundColor: "var(--bg-app)",
                    borderColor: "var(--border-subtle)",
                  }}
                >
                  {/* Left: Song Title + Auto-Saved Draft Dot + Quick Mix Pills */}
                  <div className="flex flex-wrap items-center gap-1.5">
                    <span className="mr-1 max-w-[180px] truncate text-xs font-extrabold sm:text-sm">
                      {projectTitle}
                    </span>
                    {draftSavedNotice && (
                      <span
                        title="Editan otomatis tersimpan di browser jika halaman tidak sengaja ter-refresh"
                        className="mr-1 hidden items-center gap-1 rounded-full border px-2 py-0.5 font-mono text-[10px] font-semibold sm:inline-flex"
                        style={{
                          backgroundColor: "var(--bg-panel)",
                          borderColor: "var(--border-subtle)",
                          color: "var(--text-muted)",
                        }}
                      >
                        <span className="h-1.5 w-1.5 rounded-full bg-emerald-500" />
                        <span>Draft</span>
                      </span>
                    )}

                    {tracks.length > 1 &&
                      [
                        { id: "full" as const, label: "Penuh" },
                        { id: "karaoke" as const, label: "Karaoke" },
                        { id: "acapella" as const, label: "Vokal" },
                      ].map((p) => {
                        const isActive = activeMixPreset === p.id;
                        return (
                          <button
                            key={p.id}
                            type="button"
                            onClick={() => applyMixPreset(p.id)}
                            className="inline-flex items-center gap-1.5 rounded-lg border px-2.5 py-1 text-xs font-semibold transition"
                            style={{
                              backgroundColor: isActive ? "var(--ink-bg)" : "var(--bg-panel)",
                              borderColor: isActive ? "var(--ink-bg)" : "var(--border-subtle)",
                              color: isActive ? "var(--ink-fg)" : "var(--text-main)",
                            }}
                          >
                            {isActive && (
                              <span
                                className="h-1.5 w-1.5 rounded-full"
                                style={{ backgroundColor: "var(--accent)" }}
                              />
                            )}
                            {p.label}
                          </button>
                        );
                      })}

                    {tracks.some((t) => t.key === "drums" || t.key === "bass") && (
                      <button
                        type="button"
                        onClick={() => applyMixPreset("rhythm")}
                        className="inline-flex items-center gap-1.5 rounded-lg border px-2.5 py-1 text-xs font-semibold transition"
                        style={{
                          backgroundColor: activeMixPreset === "rhythm" ? "var(--ink-bg)" : "var(--bg-panel)",
                          borderColor: activeMixPreset === "rhythm" ? "var(--ink-bg)" : "var(--border-subtle)",
                          color: activeMixPreset === "rhythm" ? "var(--ink-fg)" : "var(--text-main)",
                        }}
                      >
                        {activeMixPreset === "rhythm" && (
                          <span
                            className="h-1.5 w-1.5 rounded-full"
                            style={{ backgroundColor: "var(--accent)" }}
                          />
                        )}
                        Drum & Bass
                      </button>
                    )}

                    {hasOriginalTrack && (
                      <button
                        type="button"
                        onClick={() => {
                          recordUndoPoint("toggle:karaokeLokal");
                          setFx((prev) => ({ ...prev, karaokeCenterCut: !prev.karaokeCenterCut }));
                        }}
                        className="inline-flex items-center gap-1 rounded-lg border px-2.5 py-1 text-xs font-bold transition"
                        style={{
                          backgroundColor: fx.karaokeCenterCut ? "var(--accent)" : "var(--bg-panel)",
                          borderColor: fx.karaokeCenterCut ? "var(--accent)" : "var(--border-subtle)",
                          color: fx.karaokeCenterCut ? "#ffffff" : "var(--text-main)",
                        }}
                      >
                        <MicOff className="h-3.5 w-3.5" />
                        Karaoke Lokal
                      </button>
                    )}
                  </div>

                  {/* Right: A/B Compare + Undo/Redo + Zoom + Mode + ONE Primary CTA */}
                  <div className="flex flex-wrap items-center gap-2">
                    {(hasStudioMasterFx || studioFxBypass) && (
                      <button
                        type="button"
                        onClick={() => setStudioFxBypass((prev) => !prev)}
                        title="Bandingkan suara asli tanpa menghapus setelan EQ, Reverb, atau Tempo"
                        className="inline-flex h-7 items-center rounded-lg border px-2 text-[11px] font-bold transition hover:opacity-85"
                        style={{
                          backgroundColor: studioFxBypass ? "var(--accent)" : "var(--bg-panel)",
                          borderColor: studioFxBypass ? "var(--accent)" : "var(--border-subtle)",
                          color: studioFxBypass ? "#ffffff" : "var(--text-main)",
                        }}
                      >
                        {studioFxBypass ? "Sedang Asli" : "Bandingkan Asli"}
                      </button>
                    )}

                    <div
                      className="inline-flex select-none items-center gap-0.5 rounded-lg border p-0.5"
                      style={{
                        backgroundColor: "var(--bg-panel)",
                        borderColor: "var(--border-subtle)",
                      }}
                    >
                      <button
                        type="button"
                        onClick={handleUndo}
                        disabled={historyCounts.undo === 0}
                        title="Urungkan langkah terakhir (Ctrl+Z)"
                        aria-label="Urungkan (Ctrl+Z)"
                        className="inline-flex h-6 w-6 items-center justify-center rounded transition hover:opacity-80 disabled:cursor-not-allowed disabled:opacity-30"
                        style={{ color: "var(--text-main)" }}
                      >
                        <Undo2 className="h-3.5 w-3.5" />
                      </button>
                      <button
                        type="button"
                        onClick={handleRedo}
                        disabled={historyCounts.redo === 0}
                        title="Ulangi langkah (Ctrl+Y / Ctrl+Shift+Z)"
                        aria-label="Ulangi (Ctrl+Y)"
                        className="inline-flex h-6 w-6 items-center justify-center rounded transition hover:opacity-80 disabled:cursor-not-allowed disabled:opacity-30"
                        style={{ color: "var(--text-main)" }}
                      >
                        <Redo2 className="h-3.5 w-3.5" />
                      </button>
                    </div>

                    <div
                      title="Perbesar tampilan gelombang suara (Zoom)"
                      className="inline-flex select-none items-center gap-0.5 rounded-lg border p-0.5 font-mono text-[10px]"
                      style={{
                        backgroundColor: "var(--bg-panel)",
                        borderColor: "var(--border-subtle)",
                      }}
                    >
                      <ZoomIn className="mx-1 h-3 w-3" style={{ color: "var(--text-faint)" }} />
                      {([1, 2, 4] as const).map((z) => (
                        <button
                          key={z}
                          type="button"
                          onClick={() => setZoom(z)}
                          title={`Zoom gelombang ${z}x`}
                          className="select-none rounded px-1.5 py-0.5 font-bold transition"
                          style={{
                            backgroundColor: zoom === z ? "var(--ink-bg)" : "transparent",
                            color: zoom === z ? "var(--ink-fg)" : "var(--text-muted)",
                          }}
                        >
                          {z}x
                        </button>
                      ))}
                    </div>

                    <div
                      className="inline-flex select-none rounded-lg border p-0.5"
                      style={{
                        backgroundColor: "var(--bg-subtle)",
                        borderColor: "var(--border-subtle)",
                      }}
                    >
                      {(
                        [
                          { id: "2stems" as const, label: "2 Track" },
                          { id: "4stems" as const, label: "4 Track" },
                          ...(canUse6Track
                            ? [{ id: "6stems" as const, label: "6 Track" }]
                            : []),
                        ]
                      ).map((m) => (
                        <button
                          key={m.id}
                          type="button"
                          disabled={switchingMode !== null || isBusy}
                          onClick={() => void handleSeparationModeChange(m.id)}
                          className="inline-flex select-none items-center gap-1 rounded-md px-2 py-1 text-[11px] font-bold transition disabled:opacity-60"
                          style={{
                            backgroundColor: separationMode === m.id ? "var(--bg-panel)" : "transparent",
                            color: separationMode === m.id ? "var(--text-main)" : "var(--text-muted)",
                          }}
                        >
                          {switchingMode === m.id && <Loader2 className="h-3 w-3 animate-spin" />}
                          {m.label}
                        </button>
                      ))}
                    </div>

                    {uploadedFile && projectSource === "LOKAL" && (
                      <button
                        type="button"
                        onClick={startSeparation}
                        disabled={isBusy}
                        className="inline-flex items-center gap-1.5 rounded-lg px-3.5 py-1.5 text-xs font-bold text-white transition disabled:opacity-45"
                        style={{ backgroundColor: "var(--accent)" }}
                      >
                        {isBusy ? <Loader2 className="h-3.5 w-3.5 animate-spin" /> : null}
                        <span>Pisah Vokal AI</span>
                      </button>
                    )}
                  </div>
                </div>
                )}

                {/* Progress / Error Notices */}
                {isBusy && (
                  <div
                    className="shrink-0 space-y-1.5 border-b px-4 py-2.5"
                    style={{
                      backgroundColor: "var(--accent-soft)",
                      borderColor: "var(--accent)",
                    }}
                  >
                    <div className="flex items-center justify-between gap-3 text-xs font-bold">
                      <span className="flex min-w-0 items-center gap-2">
                        <Loader2 className="h-3.5 w-3.5 shrink-0 animate-spin" style={{ color: "var(--accent)" }} />
                        <span className="truncate">{statusMessage}</span>
                      </span>
                      <span className="flex shrink-0 items-center gap-2 font-mono">
                        <span>{progressPercent}%</span>
                        <Clock className="h-3.5 w-3.5" />
                        <span>{formatClock(elapsedSec)}</span>
                      </span>
                    </div>
                    <div
                      className="h-1.5 w-full overflow-hidden rounded-full"
                      style={{ backgroundColor: "var(--bg-panel)" }}
                    >
                      <div
                        className="h-full rounded-full transition-[width] duration-300"
                        style={{
                          width: `${Math.max(4, progressPercent)}%`,
                          backgroundColor: "var(--accent)",
                        }}
                      />
                    </div>
                  </div>
                )}

                {errorMessage && (
                  <div
                    className="flex shrink-0 items-center justify-between gap-2 border-b px-4 py-2 text-xs font-medium"
                    style={{
                      backgroundColor: "var(--accent-soft)",
                      borderColor: "var(--accent)",
                    }}
                  >
                    <span>{errorMessage}</span>
                    <button type="button" onClick={() => setErrorMessage(null)}>
                      <X className="h-3.5 w-3.5" />
                    </button>
                  </div>
                )}

                {/* Unified macOS Multi-Track Timeline Canvas (Centered when empty, scrollable for 6 tracks!) */}
                <div
                  className={`flex min-h-0 flex-1 flex-col overflow-y-auto ${
                    tracks.length === 0 && !isLoadingAudio
                      ? isCompactLandscape
                        ? "p-2.5"
                        : "p-5 sm:p-8"
                      : isCompactLandscape
                      ? "p-2"
                      : "p-3 sm:p-4"
                  }`}
                >
                  <div
                    className={`shrink-0 overflow-hidden rounded-2xl border ${
                      tracks.length === 0 && !isLoadingAudio ? "mx-auto my-auto w-full max-w-2xl" : "w-full"
                    }`}
                    style={{
                      backgroundColor: "var(--bg-panel)",
                      borderColor: "var(--border-subtle)",
                      boxShadow: "var(--shadow-card)",
                    }}
                  >
                    {/* Sticky Timecode Ruler */}
                    {tracks.length > 0 && (
                      <div
                        className="sticky top-0 z-10 hidden items-center border-b lg:flex"
                        style={{
                          backgroundColor: "var(--bg-subtle)",
                          borderColor: "var(--border-subtle)",
                        }}
                      >
                        <div
                          className="w-64 shrink-0 border-r px-4 py-1.5 font-mono text-[10px] font-bold uppercase tracking-wider"
                          style={{ borderColor: "var(--border-subtle)", color: "var(--text-muted)" }}
                        >
                          Track ({tracks.length})
                        </div>
                        <div
                          ref={registerRulerScroller}
                          onScroll={(e) => handleTimelineScroll(e.currentTarget.scrollLeft, e.currentTarget)}
                          className="min-w-0 flex-1 overflow-x-hidden px-2"
                        >
                          <div
                            className="flex justify-between py-1.5 font-mono text-[10px]"
                            style={{
                              width: `${zoom * 100}%`,
                              minWidth: "100%",
                              color: "var(--text-faint)",
                            }}
                          >
                            {rulerTicks.map((t, i) => (
                              <span key={i}>{t}</span>
                            ))}
                          </div>
                        </div>
                      </div>
                    )}

                    {isLoadingAudio ? (
                      <div
                        className="flex h-60 items-center justify-center text-sm"
                        style={{ color: "var(--text-muted)" }}
                      >
                        <Loader2 className="mr-2 h-4 w-4 animate-spin" />
                        {loadingAudioLabel}
                      </div>
                    ) : tracks.length === 0 ? (
                      <div
                        className={`flex flex-col items-center justify-center text-center ${
                          isCompactLandscape ? "p-3" : "p-5 sm:p-7"
                        }`}
                      >
                        {resumableDraft && !dismissedResumeBanner && (
                          <div
                            className={`flex w-full items-center justify-between gap-3 rounded-2xl border text-left ${
                              isCompactLandscape ? "mb-2.5 px-3 py-2" : "mb-5 px-4 py-3"
                            }`}
                            style={{
                              backgroundColor: "var(--accent-soft)",
                              borderColor: "var(--accent)",
                            }}
                          >
                            <div className="min-w-0">
                              <div className="flex items-center gap-1.5 text-[11px] font-bold" style={{ color: "var(--accent-text)" }}>
                                <span className="h-1.5 w-1.5 rounded-full bg-emerald-500" />
                                <span>Draft editan terakhir tersimpan</span>
                              </div>
                              <p className="mt-0.5 truncate text-xs font-extrabold" style={{ color: "var(--text-main)" }}>
                                {resumableDraft.historyItem.fileName}
                              </p>
                            </div>
                            <div className="flex shrink-0 items-center gap-1.5">
                              <button
                                type="button"
                                onClick={() => handleOpenLocalHistory(resumableDraft.historyItem.id)}
                                disabled={restoringHistoryId !== null}
                                className="inline-flex items-center gap-1.5 rounded-xl px-3 py-1.5 text-xs font-bold text-white transition hover:opacity-90 disabled:opacity-50"
                                style={{ backgroundColor: "var(--accent)" }}
                              >
                                {restoringHistoryId === resumableDraft.historyItem.id ? (
                                  <Loader2 className="h-3.5 w-3.5 animate-spin" />
                                ) : (
                                  <RotateCcw className="h-3.5 w-3.5" />
                                )}
                                <span>Lanjutkan</span>
                              </button>
                              <button
                                type="button"
                                onClick={() => setDismissedResumeBanner(true)}
                                aria-label="Tutup banner draft"
                                className="rounded-lg p-1 opacity-70 transition hover:opacity-100"
                                style={{ color: "var(--text-muted)" }}
                              >
                                <X className="h-3.5 w-3.5" />
                              </button>
                            </div>
                          </div>
                        )}

                        {/* Clean Interactive Studio Drop Zone (Horizontal compact bar in 360px phone landscape!) */}
                        {isCompactLandscape ? (
                          <div
                            onClick={() => {
                              if (!isBusy) openLocalFilePicker();
                            }}
                            className="flex w-full cursor-pointer items-center justify-between gap-3 rounded-xl border-2 border-dashed px-3.5 py-3 text-left transition hover:opacity-95"
                            style={{
                              backgroundColor: "var(--bg-canvas)",
                              borderColor: "var(--border-strong)",
                            }}
                          >
                            <div className="flex min-w-0 items-center gap-2.5">
                              <div
                                className="flex h-9 w-9 shrink-0 items-center justify-center rounded-xl"
                                style={{ backgroundColor: "var(--accent-soft)", color: "var(--accent-text)" }}
                              >
                                <Upload className="h-4 w-4" />
                              </div>
                              <div className="min-w-0">
                                <h2 className="truncate text-xs font-extrabold tracking-tight">
                                  Seret lagu ke sini atau pilih file
                                </h2>
                                <p
                                  className="truncate font-mono text-[10px]"
                                  style={{ color: "var(--text-muted)" }}
                                >
                                  MP3 · WAV · FLAC · OGG · M4A · 2/4/6 Track
                                </p>
                              </div>
                            </div>
                            <div
                              onClick={(e) => e.stopPropagation()}
                              className="flex shrink-0 items-center gap-1.5"
                            >
                              <button
                                type="button"
                                onClick={openLocalFilePicker}
                                disabled={isBusy}
                                className="inline-flex items-center gap-1.5 rounded-lg px-3 py-1.5 text-[11px] font-bold text-white transition hover:opacity-90 disabled:opacity-45"
                                style={{ backgroundColor: "var(--accent)" }}
                              >
                                <FolderOpen className="h-3.5 w-3.5" />
                                <span>Buka File</span>
                              </button>
                              <button
                                type="button"
                                onClick={loadDemoSession}
                                className="inline-flex items-center gap-1 rounded-lg border px-2.5 py-1.5 text-[11px] font-bold transition hover:opacity-85"
                                style={{
                                  backgroundColor: "var(--bg-panel)",
                                  borderColor: "var(--border-strong)",
                                  color: "var(--text-main)",
                                }}
                              >
                                <Music className="h-3.5 w-3.5" style={{ color: "var(--accent-text)" }} />
                                <span>Contoh</span>
                              </button>
                            </div>
                          </div>
                        ) : (
                          <div
                            onClick={() => {
                              if (!isBusy) openLocalFilePicker();
                            }}
                            className="flex w-full cursor-pointer flex-col items-center rounded-2xl border-2 border-dashed px-5 py-7 transition hover:opacity-95 sm:px-8 sm:py-9"
                            style={{
                              backgroundColor: "var(--bg-canvas)",
                              borderColor: "var(--border-strong)",
                            }}
                          >
                            <div
                              className="mb-3 flex h-12 w-12 items-center justify-center rounded-2xl"
                              style={{ backgroundColor: "var(--accent-soft)", color: "var(--accent-text)" }}
                            >
                              <Upload className="h-6 w-6" />
                            </div>
                            <h2 className="text-base font-extrabold tracking-tight sm:text-lg">
                              Seret lagu ke sini atau pilih file
                            </h2>
                            <p
                              className="mt-1 font-mono text-[11px]"
                              style={{ color: "var(--text-muted)" }}
                            >
                              MP3 · WAV · FLAC · OGG · M4A · maks. 50 MB · 2 / 4 / 6 Track
                            </p>

                            {engineSource !== "server" && (
                              <div
                                onClick={(e) => e.stopPropagation()}
                                className="mt-4 inline-flex select-none rounded-xl border p-1"
                                style={{
                                  backgroundColor: "var(--bg-subtle)",
                                  borderColor: "var(--border-subtle)",
                                }}
                              >
                                {(
                                  [
                                    { id: "2stems" as const, label: "2 Track" },
                                    { id: "4stems" as const, label: "4 Track" },
                                    ...(canUse6Track
                                      ? [{ id: "6stems" as const, label: "6 Track" }]
                                      : []),
                                  ]
                                ).map((m) => (
                                  <button
                                    key={m.id}
                                    type="button"
                                    onClick={() => void handleSeparationModeChange(m.id)}
                                    className="select-none rounded-lg px-3 py-1 text-xs font-bold transition"
                                    style={{
                                      backgroundColor: separationMode === m.id ? "var(--ink-bg)" : "transparent",
                                      color: separationMode === m.id ? "var(--ink-fg)" : "var(--text-muted)",
                                    }}
                                  >
                                    {m.label}
                                  </button>
                                ))}
                              </div>
                            )}

                            <div
                              onClick={(e) => e.stopPropagation()}
                              className="mt-5 flex flex-wrap items-center justify-center gap-2.5"
                            >
                              <button
                                type="button"
                                onClick={openLocalFilePicker}
                                disabled={isBusy}
                                className="inline-flex items-center gap-2 rounded-xl px-5 py-2.5 text-xs font-bold text-white transition hover:opacity-90 disabled:opacity-45 sm:text-sm"
                                style={{ backgroundColor: "var(--accent)" }}
                              >
                                <FolderOpen className="h-4 w-4" />
                                Buka File Lagu
                              </button>
                              <button
                                type="button"
                                onClick={loadDemoSession}
                                className="inline-flex items-center gap-2 rounded-xl border px-4 py-2.5 text-xs font-bold transition hover:opacity-85 sm:text-sm"
                                style={{
                                  backgroundColor: "var(--bg-panel)",
                                  borderColor: "var(--border-strong)",
                                  color: "var(--text-main)",
                                }}
                              >
                                <Music className="h-4 w-4" style={{ color: "var(--accent-text)" }} />
                                Coba Lagu Contoh
                              </button>
                            </div>
                          </div>
                        )}

                        {localHistory.length + history.length > 0 && (
                          <div
                            className={`w-full border-t text-left ${
                              isCompactLandscape ? "mt-3 space-y-1.5 pt-2.5" : "mt-6 space-y-2.5 pt-5"
                            }`}
                            style={{ borderColor: "var(--border-subtle)" }}
                          >
                            <div className="flex items-center justify-between">
                              <span
                                className="font-mono text-[10px] font-bold uppercase tracking-wider"
                                style={{ color: "var(--text-faint)" }}
                              >
                                Lanjutkan Lagu Sebelumnya
                              </span>
                              <button
                                type="button"
                                onClick={() => setWorkspaceView("library")}
                                className="text-xs font-bold underline underline-offset-4"
                                style={{ color: "var(--accent)" }}
                              >
                                Lihat Semua ({localHistory.length + history.length})
                              </button>
                            </div>
                            <div
                              className={`grid gap-2 ${
                                localHistory.length + history.length === 1 ? "grid-cols-1" : "grid-cols-1 sm:grid-cols-2"
                              }`}
                            >
                              {localHistory.slice(0, 4).map((item) => (
                                <button
                                  key={item.id}
                                  type="button"
                                  onClick={() => handleOpenLocalHistory(item.id)}
                                  disabled={restoringHistoryId !== null}
                                  className="flex items-center justify-between gap-3 rounded-xl border px-3.5 py-2.5 text-left transition hover:opacity-85 disabled:opacity-50"
                                  style={{
                                    backgroundColor: "var(--bg-canvas)",
                                    borderColor: "var(--border-subtle)",
                                  }}
                                >
                                  <div className="min-w-0">
                                    <div className="flex items-center gap-1.5">
                                      <p className="truncate text-xs font-bold">{item.fileName}</p>
                                      {draftKeysSet.has(normalizeDraftKey(item.fileName)) && (
                                        <span
                                          className="shrink-0 rounded px-1.5 py-0.2 font-mono text-[9px] font-extrabold uppercase"
                                          style={{
                                            backgroundColor: "var(--accent-soft)",
                                            color: "var(--accent-text)",
                                          }}
                                        >
                                          Draft
                                        </span>
                                      )}
                                    </div>
                                    <p className="font-mono text-[10px]" style={{ color: "var(--text-faint)" }}>
                                      {item.preferredMode === "6stems"
                                        ? "6 Track"
                                        : item.preferredMode === "2stems"
                                        ? "2 Track"
                                        : "4 Track"}{" "}
                                      · {item.bpm} BPM · {formatClock(item.duration)}
                                    </p>
                                  </div>
                                  {restoringHistoryId === item.id ? (
                                    <Loader2 className="h-4 w-4 shrink-0 animate-spin" style={{ color: "var(--accent-text)" }} />
                                  ) : (
                                    <span
                                      className="flex h-7 w-7 shrink-0 items-center justify-center rounded-full"
                                      style={{ backgroundColor: "var(--accent-soft)", color: "var(--accent-text)" }}
                                    >
                                      <Play className="ml-0.5 h-3.5 w-3.5 fill-current" />
                                    </span>
                                  )}
                                </button>
                              ))}
                              {history.slice(0, Math.max(1, 4 - localHistory.length)).map((item) => (
                                <button
                                  key={item.id}
                                  type="button"
                                  onClick={() => handleOpenServerHistory(item)}
                                  disabled={restoringHistoryId !== null}
                                  className="flex items-center justify-between gap-3 rounded-xl border px-3.5 py-2.5 text-left transition hover:opacity-85 disabled:opacity-50"
                                  style={{
                                    backgroundColor: "var(--bg-canvas)",
                                    borderColor: "var(--border-subtle)",
                                  }}
                                >
                                  <div className="min-w-0">
                                    <p className="truncate text-xs font-bold">{item.fileName}</p>
                                    <p className="font-mono text-[10px]" style={{ color: "var(--text-faint)" }}>
                                      CLOUD · {item.mode === "2stems" ? "2 Track" : item.mode === "6stems" ? "6 Track" : "4 Track"} · {item.createdAt}
                                    </p>
                                  </div>
                                  {restoringHistoryId === item.id ? (
                                    <Loader2 className="h-4 w-4 shrink-0 animate-spin" style={{ color: "var(--accent-text)" }} />
                                  ) : (
                                    <span
                                      className="flex h-7 w-7 shrink-0 items-center justify-center rounded-full"
                                      style={{ backgroundColor: "var(--accent-soft)", color: "var(--accent-text)" }}
                                    >
                                      <Play className="ml-0.5 h-3.5 w-3.5 fill-current" />
                                    </span>
                                  )}
                                </button>
                              ))}
                            </div>
                          </div>
                        )}

                        <nav
                          aria-label="Panduan Fitur UraiNada"
                          className="mt-6 flex flex-wrap items-center justify-center gap-x-3 gap-y-1 text-[11px] font-semibold"
                          style={{ color: "var(--text-faint)" }}
                        >
                          <Link href="/pemisah-vokal" className="underline-offset-4 transition hover:underline">
                            Pemisah Vokal AI
                          </Link>
                          <span aria-hidden="true">·</span>
                          <Link href="/slowed-reverb" className="underline-offset-4 transition hover:underline">
                            Slowed + Reverb Playlist
                          </Link>
                          <span aria-hidden="true">·</span>
                          <Link href="/tentang" className="underline-offset-4 transition hover:underline">
                            Tentang UraiNada
                          </Link>
                        </nav>

                        {publicStats && (
                          <div
                            className="mt-6 inline-flex flex-wrap items-center justify-center gap-x-3 gap-y-1 rounded-full border px-3.5 py-1 font-mono text-[10px] md:hidden"
                            style={{
                              backgroundColor: "var(--bg-canvas)",
                              borderColor: "var(--border-subtle)",
                              color: "var(--text-muted)",
                            }}
                          >
                            <span className="inline-flex items-center gap-1.5">
                              <span
                                className="h-1.5 w-1.5 rounded-full"
                                style={{ backgroundColor: publicStats.configured ? "#10b981" : "#f59e0b" }}
                              />
                              <strong style={{ color: "var(--text-main)" }}>
                                {formatStatCount(publicStats.views)}
                              </strong>{" "}
                              Kunjungan
                            </span>
                            <span style={{ color: "var(--border-strong)" }}>·</span>
                            <span>
                              <strong style={{ color: "var(--text-main)" }}>
                                {formatStatCount(publicStats.separations)}
                              </strong>{" "}
                              Dipisah
                            </span>
                            <span style={{ color: "var(--border-strong)" }}>·</span>
                            <span>
                              <strong style={{ color: "var(--text-main)" }}>
                                {formatStatCount(publicStats.exports)}
                              </strong>{" "}
                              Unduhan
                            </span>
                          </div>
                        )}
                      </div>
                    ) : (
                      <div>
                        {tracks.map((track) => {
                          const isAudible = anySolo ? track.solo : !track.muted;
                          const isProTimeline = effectiveCutterScope === "pro" && inspector === "cutter";
                          return (
                            <TrackWaveformCanvas
                              key={track.key}
                              track={track}
                              theme={theme}
                              palette={palette}
                              isAudible={isAudible}
                              liveLevel={stemLevels[track.key] ?? 0}
                              zoom={zoom}
                              currentTime={currentTime}
                              duration={duration}
                              trimStart={isProTimeline ? (track.clipStart ?? 0) : trimStart}
                              trimEnd={isProTimeline ? (track.clipEnd ?? duration) : trimEnd}
                              showTrimRegion={isProTimeline || loopEnabled || inspector === "cutter"}
                              cutRegions={track.cutRegions}
                              trimAccentColor={isProTimeline ? track.color : undefined}
                              isProMode={isProTimeline}
                              isProSelected={isProTimeline && activeProTrack?.key === track.key}
                              onSelectProTrack={() => setSelectedProTrackKey(track.key)}
                              registerScroller={registerTimelineScroller}
                              onTimelineScroll={handleTimelineScroll}
                              onSeek={handleSeek}
                              onTrimStartChange={
                                isProTimeline
                                  ? (val) => handleTrackClipStart(track.key, val)
                                  : handleSetTrimStart
                              }
                              onTrimEndChange={
                                isProTimeline
                                  ? (val) => handleTrackClipEnd(track.key, val)
                                  : handleSetTrimEnd
                              }
                              onToggleMute={() => {
                                recordUndoPoint(`mute:${track.key}`);
                                updateTracks((prev) =>
                                  prev.map((t) =>
                                    t.key === track.key ? { ...t, muted: !t.muted, solo: false } : t
                                  )
                                );
                              }}
                              onToggleSolo={() => {
                                recordUndoPoint(`solo:${track.key}`);
                                updateTracks((prev) =>
                                  prev.map((t) =>
                                    t.key === track.key ? { ...t, solo: !t.solo, muted: false } : t
                                  )
                                );
                              }}
                              onVolumeChange={(val) => {
                                recordUndoPoint(`drag:vol:${track.key}`);
                                updateTracks((prev) =>
                                  prev.map((t) =>
                                    t.key === track.key ? { ...t, volume: val, muted: val === 0 } : t
                                  )
                                );
                              }}
                              onPanChange={(val) => {
                                recordUndoPoint(`drag:pan:${track.key}`);
                                updateTracks((prev) =>
                                  prev.map((t) => (t.key === track.key ? { ...t, pan: val } : t))
                                );
                              }}
                              onDownloadStem={() => handleDownloadSingleStem(track)}
                            />
                          );
                        })}
                      </div>
                    )}
                  </div>
                </div>
              </div>
            )}

            {/* =============================================================== */}
            {/* WORKSPACE B: RIWAYAT & KOLEKSI (Immediate Full-Pane Switch!)    */}
            {/* =============================================================== */}
            {workspaceView === "library" && (
              <div className="min-h-0 flex-1 overflow-y-auto p-5 sm:p-8">
                <div className="mx-auto max-w-4xl space-y-6">
                  <div className="flex flex-wrap items-center justify-between gap-3">
                    <div>
                      <h1 className="text-xl font-extrabold tracking-tight">Riwayat & Koleksi Audio</h1>
                      <p className="text-sm" style={{ color: "var(--text-muted)" }}>
                        Pilih lagu yang pernah dipisahkan untuk langsung dimuat kembali ke Mixer.
                      </p>
                    </div>
                    <div className="flex items-center gap-2">
                      <button
                        type="button"
                        onClick={loadDemoSession}
                        className="inline-flex items-center gap-1.5 rounded-xl border px-3 py-2 text-xs font-bold transition hover:opacity-85"
                        style={{
                          backgroundColor: "var(--bg-subtle)",
                          borderColor: "var(--border-subtle)",
                          color: "var(--text-main)",
                        }}
                      >
                        <Music className="h-3.5 w-3.5" style={{ color: "var(--accent-text)" }} />
                        <span>Lagu Contoh</span>
                      </button>
                      <button
                        type="button"
                        onClick={() => setWorkspaceView("mixer")}
                        className="rounded-xl border px-3.5 py-2 text-xs font-bold transition hover:opacity-85"
                        style={{
                          backgroundColor: "var(--bg-panel)",
                          borderColor: "var(--border-subtle)",
                        }}
                      >
                        Kembali ke Mixer
                      </button>
                    </div>
                  </div>

                  {errorMessage && (
                    <div
                      className="rounded-xl border px-4 py-3 text-xs font-medium"
                      style={{
                        backgroundColor: "var(--accent-soft)",
                        borderColor: "var(--accent)",
                      }}
                    >
                      {errorMessage}
                    </div>
                  )}

                  {/* Saved Separation History List */}
                  <div
                    className="space-y-4 rounded-2xl border p-5"
                    style={{
                      backgroundColor: "var(--bg-panel)",
                      borderColor: "var(--border-subtle)",
                      boxShadow: "var(--shadow-card)",
                    }}
                  >
                    <div className="flex items-center justify-between">
                      <div>
                        <h2 className="text-sm font-bold">Riwayat Pemisahan di Browser Ini</h2>
                        <p className="text-[11px]" style={{ color: "var(--text-muted)" }}>
                          Tersimpan permanen di perangkat (maks. 5 lagu terakhir) — tetap aman meski halaman di-refresh.
                        </p>
                      </div>
                      {localHistory.length + history.length > 0 && (
                        <button
                          type="button"
                          onClick={handleClearAllHistory}
                          className="btn-danger-soft inline-flex shrink-0 items-center gap-1 rounded-lg border border-transparent px-2 py-1 text-xs font-semibold"
                        >
                          <Trash2 className="h-3.5 w-3.5" />
                          Hapus Semua
                        </button>
                      )}
                    </div>

                    {localHistory.length === 0 && history.length === 0 ? (
                      <div
                        className="rounded-xl border border-dashed px-6 py-10 text-center"
                        style={{
                          backgroundColor: "var(--bg-canvas)",
                          borderColor: "var(--border-strong)",
                        }}
                      >
                        <History
                          className="mx-auto mb-2 h-7 w-7"
                          style={{ color: "var(--text-faint)" }}
                        />
                        <p className="text-sm font-bold">Belum ada riwayat pemisahan</p>
                        <p className="mt-1 text-xs" style={{ color: "var(--text-muted)" }}>
                          Setiap lagu yang berhasil dipisahkan akan otomatis tersimpan di browser ini supaya bisa dibuka ulang tanpa proses AI lagi.
                        </p>
                      </div>
                    ) : (
                      <div className="grid grid-cols-1 gap-2.5 sm:grid-cols-2">
                        {localHistory.map((item) => (
                          <div
                            key={item.id}
                            className="flex items-center justify-between gap-2 rounded-xl border px-3.5 py-3 transition"
                            style={{
                              backgroundColor: "var(--bg-canvas)",
                              borderColor: "var(--border-subtle)",
                            }}
                          >
                            <button
                              type="button"
                              onClick={() => handleOpenLocalHistory(item.id)}
                              disabled={restoringHistoryId === item.id}
                              className="min-w-0 flex-1 text-left transition hover:opacity-80 disabled:opacity-50"
                            >
                              <div className="flex items-center gap-1.5">
                                <p className="truncate text-sm font-bold">{item.fileName}</p>
                                {draftKeysSet.has(normalizeDraftKey(item.fileName)) && (
                                  <span
                                    className="shrink-0 rounded px-1.5 py-0.5 font-mono text-[9px] font-extrabold uppercase"
                                    style={{
                                      backgroundColor: "var(--accent-soft)",
                                      color: "var(--accent-text)",
                                    }}
                                  >
                                    Draft
                                  </span>
                                )}
                              </div>
                              <p className="mt-0.5 font-mono text-[11px]" style={{ color: "var(--text-faint)" }}>
                                {(item.availableModes && item.availableModes.length > 0
                                  ? item.availableModes.map((m) => m.replace("stems", "")).join("/") + " Track"
                                  : item.preferredMode === "6stems"
                                  ? "6 Track"
                                  : item.preferredMode === "2stems"
                                  ? "2 Track"
                                  : "4 Track")}{" "}
                                {item.format === "mp3" ? "· MP3 " : ""}· {item.bpm} BPM · {formatClock(item.duration)} ·{" "}
                                {(item.sizeBytes / (1024 * 1024)).toFixed(1)} MB
                              </p>
                              <p className="font-mono text-[10px]" style={{ color: "var(--text-faint)" }}>
                                Disimpan {item.createdAt}
                              </p>
                            </button>
                            <div className="flex shrink-0 items-center gap-1.5">
                              <button
                                type="button"
                                onClick={() => handleOpenLocalHistory(item.id)}
                                disabled={restoringHistoryId === item.id}
                                className="inline-flex items-center gap-1 rounded-lg px-2.5 py-1.5 text-[11px] font-bold text-white transition hover:opacity-90 disabled:opacity-50"
                                style={{ backgroundColor: "var(--accent)" }}
                              >
                                {restoringHistoryId === item.id ? (
                                  <Loader2 className="h-3 w-3 animate-spin" />
                                ) : (
                                  <Play className="h-3 w-3 fill-current" />
                                )}
                                <span>Buka</span>
                              </button>
                              <button
                                type="button"
                                onClick={() => handleDeleteLocalHistoryItem(item.id)}
                                title="Hapus dari riwayat"
                                className="btn-danger-icon flex h-7 w-7 items-center justify-center rounded-lg border"
                                style={{
                                  backgroundColor: "var(--bg-panel)",
                                  borderColor: "var(--border-subtle)",
                                }}
                              >
                                <Trash2 className="h-3.5 w-3.5" />
                              </button>
                            </div>
                          </div>
                        ))}

                        {history.map((item) => (
                          <div
                            key={item.id}
                            className="flex items-center justify-between gap-2 rounded-xl border px-3.5 py-3 transition"
                            style={{
                              backgroundColor: "var(--bg-canvas)",
                              borderColor: "var(--border-subtle)",
                            }}
                          >
                            <button
                              type="button"
                              onClick={() => handleOpenServerHistory(item)}
                              disabled={restoringHistoryId !== null}
                              className="min-w-0 flex-1 text-left transition hover:opacity-80 disabled:opacity-50"
                            >
                              <div className="flex items-center gap-1.5">
                                <p className="truncate text-sm font-bold">{item.fileName}</p>
                                {draftKeysSet.has(normalizeDraftKey(item.fileName)) && (
                                  <span
                                    className="shrink-0 rounded px-1.5 py-0.5 font-mono text-[9px] font-extrabold uppercase"
                                    style={{
                                      backgroundColor: "var(--accent-soft)",
                                      color: "var(--accent-text)",
                                    }}
                                  >
                                    Draft
                                  </span>
                                )}
                              </div>
                              <p className="mt-0.5 font-mono text-[11px]" style={{ color: "var(--text-faint)" }}>
                                CLOUD · {item.mode === "2stems" ? "2 Track" : item.mode === "6stems" ? "6 Track" : "4 Track"} · {item.createdAt}
                              </p>
                              <p className="font-mono text-[10px]" style={{ color: "var(--text-faint)" }}>
                                Tersimpan sementara 30 menit di cloud
                              </p>
                            </button>
                            <div className="flex shrink-0 items-center gap-1.5">
                              <button
                                type="button"
                                onClick={() => handleOpenServerHistory(item)}
                                disabled={restoringHistoryId !== null}
                                className="inline-flex items-center gap-1 rounded-lg px-2.5 py-1.5 text-[11px] font-bold text-white transition hover:opacity-90 disabled:opacity-50"
                                style={{ backgroundColor: "var(--accent)" }}
                              >
                                {restoringHistoryId === item.id ? (
                                  <Loader2 className="h-3 w-3 animate-spin" />
                                ) : (
                                  <Play className="h-3 w-3 fill-current" />
                                )}
                                <span>{restoringHistoryId === item.id ? "Memuat..." : "Putar"}</span>
                              </button>
                              <button
                                type="button"
                                onClick={() => handleDeleteServerHistoryItem(item.id)}
                                title="Hapus dari riwayat"
                                className="btn-danger-icon flex h-7 w-7 items-center justify-center rounded-lg border"
                                style={{
                                  backgroundColor: "var(--bg-panel)",
                                  borderColor: "var(--border-subtle)",
                                }}
                              >
                                <Trash2 className="h-3.5 w-3.5" />
                              </button>
                            </div>
                          </div>
                        ))}
                      </div>
                    )}
                  </div>
                </div>
              </div>
            )}
          </main>

          {/* PANE 3: MACOS RIGHT INSPECTOR (Desktop Side Drawer + Mobile Bottom Sheet) */}
          {workspaceView === "mixer" && inspector !== null && (
            <>
              <div
                className="fixed inset-0 z-40 bg-black/45 backdrop-blur-[1px] md:hidden"
                onClick={() => setInspector(null)}
              />
              <aside
                className={`fixed inset-x-0 bottom-0 z-50 flex max-h-[85vh] w-full shrink-0 flex-col rounded-t-3xl border-t shadow-2xl md:static md:inset-auto md:z-auto md:max-h-none md:rounded-none md:border-t-0 md:border-l md:shadow-none ${
                  landscapeActive ? "md:w-[272px] xl:w-[300px]" : "md:w-[332px] xl:w-[356px]"
                }`}
                style={{
                  backgroundColor: "var(--bg-panel)",
                  borderColor: "var(--border-subtle)",
                }}
              >
                <div className="mx-auto mt-2 h-1 w-10 rounded-full md:hidden" style={{ backgroundColor: "var(--border-strong)" }} />
              <div
                className="flex items-center justify-between border-b px-4 py-3"
                style={{ borderColor: "var(--border-subtle)" }}
              >
                <h2 className="text-sm font-extrabold">
                  {inspector === "eq"
                    ? "Equalizer & Efek"
                    : inspector === "speed"
                    ? "Tempo & Nada"
                    : "Potong & Loop A-B"}
                </h2>
                <div className="flex items-center gap-1">
                  {tracks.length > 0 && (
                    <div
                      className="mr-1 inline-flex items-center gap-0.5 rounded-lg border p-0.5 md:hidden"
                      style={{
                        backgroundColor: "var(--bg-subtle)",
                        borderColor: "var(--border-subtle)",
                      }}
                    >
                      <button
                        type="button"
                        onClick={handleUndo}
                        disabled={historyCounts.undo === 0}
                        title="Urungkan (Ctrl+Z)"
                        aria-label="Urungkan (Ctrl+Z)"
                        className="inline-flex h-6 w-6 items-center justify-center rounded transition hover:opacity-80 disabled:cursor-not-allowed disabled:opacity-30"
                        style={{ color: "var(--text-main)" }}
                      >
                        <Undo2 className="h-3.5 w-3.5" />
                      </button>
                      <button
                        type="button"
                        onClick={handleRedo}
                        disabled={historyCounts.redo === 0}
                        title="Ulangi (Ctrl+Y)"
                        aria-label="Ulangi (Ctrl+Y)"
                        className="inline-flex h-6 w-6 items-center justify-center rounded transition hover:opacity-80 disabled:cursor-not-allowed disabled:opacity-30"
                        style={{ color: "var(--text-main)" }}
                      >
                        <Redo2 className="h-3.5 w-3.5" />
                      </button>
                    </div>
                  )}
                  <button
                    type="button"
                    onClick={() => setInspector(null)}
                    title="Tutup Inspektor"
                    className="rounded-lg p-1 transition hover:opacity-70"
                    style={{ color: "var(--text-muted)" }}
                  >
                    <X className="h-4 w-4" />
                  </button>
                </div>
              </div>

              <div className="min-h-0 flex-1 overflow-y-auto p-4 pb-[calc(1rem+env(safe-area-inset-bottom))] md:pb-4">
                {inspector === "eq" && (
                  <EqPanel
                    eq={eq}
                    fx={fx}
                    theme={theme}
                    hasOriginalTrack={hasOriginalTrack}
                    hasVocalsTrack={hasVocalsTrack}
                    isStemKaraokeOn={isStemKaraokeOn}
                    onToggleStemKaraoke={() => applyMixPreset(isStemKaraokeOn ? "full" : "karaoke")}
                    onChangeEq={(nextEq) => {
                      recordUndoPoint("drag:eq");
                      setEq(nextEq);
                    }}
                    onChangeFx={(nextFx) => {
                      recordUndoPoint("drag:fx");
                      setFx(nextFx);
                    }}
                  />
                )}

                {inspector === "speed" && (
                  <div className="space-y-4">
                    <div
                      className="space-y-3 rounded-xl border p-3.5"
                      style={{
                        backgroundColor: "var(--bg-canvas)",
                        borderColor: "var(--border-subtle)",
                      }}
                    >
                      <div className="space-y-1.5">
                        <div className="flex items-center justify-between text-xs">
                          <span className="font-semibold">Kecepatan (Tempo)</span>
                          <span className="font-mono font-bold" style={{ color: "var(--accent)" }}>
                            {speed.toFixed(2)}x
                          </span>
                        </div>
                        <input
                          type="range"
                          min="0.5"
                          max="1.75"
                          step="0.05"
                          value={speed}
                          onChange={(e) => {
                            recordUndoPoint("drag:speed");
                            setSpeed(parseFloat(e.target.value));
                          }}
                          className="h-1.5 w-full cursor-pointer"
                        />
                      </div>

                      <div className="space-y-1.5">
                        <div className="flex items-center justify-between text-xs">
                          <span className="font-semibold">Tinggi Nada (Pitch)</span>
                          <span className="font-mono font-bold" style={{ color: "var(--accent)" }}>
                            {pitch > 0 ? `+${pitch}` : pitch} Nada
                          </span>
                        </div>
                        <input
                          type="range"
                          min="-6"
                          max="6"
                          step="1"
                          value={pitch}
                          onChange={(e) => {
                            recordUndoPoint("drag:pitch");
                            setPitch(parseInt(e.target.value, 10));
                          }}
                          className="h-1.5 w-full cursor-pointer"
                        />
                      </div>
                    </div>

                    <div
                      className="space-y-2.5 rounded-xl border p-3.5"
                      style={{
                        backgroundColor: "var(--bg-canvas)",
                        borderColor: "var(--border-subtle)",
                      }}
                    >
                      <div className="flex items-center justify-between">
                        <span className="text-xs font-semibold">Metronome Ketukan</span>
                        <button
                          type="button"
                          onClick={() => setMetronomeOn((p) => !p)}
                          className="rounded-md px-2 py-0.5 font-mono text-[10px] font-bold"
                          style={{
                            backgroundColor: metronomeOn ? "var(--accent)" : "var(--bg-subtle)",
                            color: metronomeOn ? "#ffffff" : "var(--text-muted)",
                          }}
                        >
                          {metronomeOn ? "AKTIF" : "MATI"}
                        </button>
                      </div>
                      <input
                        type="range"
                        min="60"
                        max="200"
                        step="1"
                        value={customBpm}
                        onChange={(e) => setCustomBpm(parseInt(e.target.value, 10))}
                        className="h-1.5 w-full cursor-pointer"
                      />
                      <div className="flex justify-between font-mono text-[10px]" style={{ color: "var(--text-faint)" }}>
                        <span>60 BPM</span>
                        <span style={{ color: "var(--text-main)" }}>{customBpm} BPM</span>
                        <span>200 BPM</span>
                      </div>
                    </div>

                    <div className="space-y-1.5">
                      <p className="text-[11px] font-semibold" style={{ color: "var(--text-muted)" }}>
                        Preset Gaya Cepat
                      </p>
                      <div className="grid grid-cols-2 gap-1.5">
                        {[
                          { label: "Normal", s: 1.0, p: 0, rev: 0 },
                          { label: "Slowed + Reverb", s: 0.85, p: -1, rev: 0.35 },
                          { label: "Nightcore", s: 1.2, p: 2, rev: 0.08 },
                          { label: "Latihan (0.75x)", s: 0.75, p: 0, rev: 0 },
                        ].map((preset) => {
                          const isSelected =
                            Math.abs(speed - preset.s) < 0.01 &&
                            pitch === preset.p &&
                            Math.abs(fx.reverbWet - preset.rev) < 0.02;
                          return (
                            <button
                              key={preset.label}
                              type="button"
                              onClick={() => {
                                recordUndoPoint(`tempoPreset:${preset.label}`);
                                setSpeed(preset.s);
                                setPitch(preset.p);
                                setFx((prev) => ({ ...prev, reverbWet: preset.rev }));
                              }}
                              className="inline-flex items-center justify-center gap-1.5 rounded-lg border px-2.5 py-2 text-xs font-semibold transition"
                              style={{
                                backgroundColor: isSelected ? "var(--ink-bg)" : "var(--bg-subtle)",
                                borderColor: isSelected ? "var(--ink-bg)" : "var(--border-subtle)",
                                color: isSelected ? "var(--ink-fg)" : "var(--text-main)",
                              }}
                            >
                              {isSelected && (
                                <span
                                  className="h-1.5 w-1.5 rounded-full"
                                  style={{ backgroundColor: "var(--accent)" }}
                                />
                              )}
                              {preset.label}
                            </button>
                          );
                        })}
                      </div>
                    </div>

                    <button
                      type="button"
                      onClick={() => {
                        recordUndoPoint("reset:tempo");
                        setSpeed(1.0);
                        setPitch(0);
                        setCustomBpm(metrics.bpm);
                      }}
                      className="flex w-full items-center justify-center gap-1.5 rounded-xl border py-2 text-xs font-semibold"
                      style={{
                        backgroundColor: "var(--bg-subtle)",
                        borderColor: "var(--border-subtle)",
                      }}
                    >
                      <RotateCcw className="h-3.5 w-3.5" />
                      Reset Normal
                    </button>
                  </div>
                )}

                {inspector === "cutter" && (
                  <div className="space-y-3.5">
                    {tracks.length === 0 || duration <= 0 ? (
                      <div
                        className="rounded-xl border p-4 text-center text-xs"
                        style={{
                          backgroundColor: "var(--bg-canvas)",
                          borderColor: "var(--border-subtle)",
                          color: "var(--text-muted)",
                        }}
                      >
                        Buka file lagu terlebih dahulu untuk memotong dan mengulang bagian A-B.
                      </div>
                    ) : (
                      <>
                        {/* Scope Switcher: Semua Track (Default) vs Per Track (Pro — Unlocked after AI Separation) */}
                        <div className="space-y-1.5">
                          <div
                            className="grid grid-cols-2 gap-1 rounded-xl border p-1"
                            style={{
                              backgroundColor: "var(--bg-subtle)",
                              borderColor: "var(--border-subtle)",
                            }}
                          >
                            <button
                              type="button"
                              onClick={() => {
                                if (editedProTrackCount > 0) {
                                  setShowProResetConfirmModal(true);
                                  return;
                                }
                                setCutterScope("global");
                                setProLockNotice(false);
                              }}
                              className="rounded-lg px-2 py-1.5 text-[11px] font-bold transition"
                              style={{
                                backgroundColor:
                                  effectiveCutterScope === "global" ? "var(--bg-panel)" : "transparent",
                                color:
                                  effectiveCutterScope === "global"
                                    ? "var(--text-main)"
                                    : "var(--text-muted)",
                                boxShadow:
                                  effectiveCutterScope === "global"
                                    ? "0 1px 2px rgba(0,0,0,0.08)"
                                    : "none",
                              }}
                            >
                              Semua Track
                            </button>

                            <button
                              type="button"
                              onClick={() => {
                                if (!canUseProCutter) {
                                  setProLockNotice(true);
                                  return;
                                }
                                setProLockNotice(false);
                                setCutterScope("pro");
                              }}
                              title={
                                canUseProCutter
                                  ? "Potong masuk/keluar atau heningkan bagian tengah per instrumen secara terpisah"
                                  : "Pisahkan lagu dengan AI (2, 4, atau 6 Track) terlebih dahulu untuk membuka Mode Pro"
                              }
                              className="inline-flex items-center justify-center gap-1 rounded-lg px-2 py-1.5 text-[11px] font-bold transition"
                              style={{
                                backgroundColor:
                                  effectiveCutterScope === "pro" ? "var(--bg-panel)" : "transparent",
                                color: !canUseProCutter
                                  ? "var(--text-faint)"
                                  : effectiveCutterScope === "pro"
                                  ? "var(--accent-text)"
                                  : "var(--text-muted)",
                                boxShadow:
                                  effectiveCutterScope === "pro"
                                    ? "0 1px 2px rgba(0,0,0,0.08)"
                                    : "none",
                                opacity: canUseProCutter ? 1 : 0.72,
                              }}
                            >
                              {!canUseProCutter && <Lock className="h-3 w-3 shrink-0" />}
                              <span>Per Track (Pro)</span>
                              {canUseProCutter && editedProTrackCount > 0 && (
                                <span
                                  className="rounded-full px-1.5 py-0.2 font-mono text-[9px] font-extrabold text-white"
                                  style={{ backgroundColor: "var(--accent)" }}
                                >
                                  {editedProTrackCount}
                                </span>
                              )}
                            </button>
                          </div>

                          {!canUseProCutter && proLockNotice && (
                            <div
                              className="rounded-xl border px-3 py-2 text-[11px] leading-snug"
                              style={{
                                backgroundColor: "var(--accent-soft)",
                                borderColor: "var(--accent)",
                                color: "var(--text-main)",
                              }}
                            >
                              <strong>Mode Pro Per Track</strong> hanya aktif setelah lagu dipisahkan dengan{" "}
                              <strong>Pisah Vokal AI</strong> (2, 4, atau 6 Track) — baik lewat AI lokal perangkat maupun Cloud AI.
                            </div>
                          )}
                        </div>

                        {effectiveCutterScope === "global" ? (
                          <>
                            {/* Interactive Touch-First Visual A-B Waveform Bar (Global) */}
                            <TrimRangeBar
                              peaks={combinedTrimPeaks}
                              duration={duration}
                              currentTime={currentTime}
                              trimStart={trimStart}
                              trimEnd={trimEnd}
                              theme={theme}
                              palette={palette}
                              onSeek={handleSeek}
                              onTrimStartChange={handleSetTrimStart}
                              onTrimEndChange={handleSetTrimEnd}
                            />

                            {/* Built-in Transport + 1-Tap Preview Cut (Essential for Mobile & Desktop!) */}
                            <div className="grid grid-cols-2 gap-2">
                              <button
                                type="button"
                                onClick={togglePlay}
                                className="flex min-h-[38px] items-center justify-center gap-1.5 rounded-xl border px-2.5 py-2 text-xs font-bold transition hover:opacity-85"
                                style={{
                                  backgroundColor: "var(--ink-bg)",
                                  borderColor: "var(--ink-bg)",
                                  color: "var(--ink-fg)",
                                }}
                              >
                                {isPlaying ? (
                                  <Pause className="h-3.5 w-3.5 fill-current" />
                                ) : (
                                  <Play className="h-3.5 w-3.5 fill-current" />
                                )}
                                <span>{isPlaying ? "Jeda" : "Putar"}</span>
                                <span className="font-mono text-[10px] opacity-80">
                                  {formatTimecode(currentTime)}
                                </span>
                              </button>

                              <button
                                type="button"
                                onClick={() => void handlePreviewTrimSegment()}
                                title="Lompat ke titik A dan putar ulang potongan A-B"
                                className="flex min-h-[38px] items-center justify-center gap-1.5 whitespace-nowrap rounded-xl border px-2.5 py-2 text-xs font-bold transition hover:opacity-85"
                                style={{
                                  backgroundColor: "var(--accent-soft)",
                                  borderColor: "var(--accent)",
                                  color: "var(--accent-text)",
                                }}
                              >
                                <Play className="h-3.5 w-3.5 shrink-0 fill-current" />
                                <span>Putar A-B</span>
                              </button>
                            </div>

                            {/* Precision Global A & B Controls */}
                            <div
                              className="space-y-3.5 rounded-xl border p-3.5"
                              style={{
                                backgroundColor: "var(--bg-canvas)",
                                borderColor: "var(--border-subtle)",
                              }}
                            >
                              {/* Titik Mulai (A) */}
                              <div className="space-y-2">
                                <div className="flex items-center justify-between text-xs">
                                  <span className="font-bold">Titik Mulai (A)</span>
                                  <span className="font-mono font-bold tabular-nums" style={{ color: "var(--accent-text)" }}>
                                    {formatTimecode(trimStart)}
                                  </span>
                                </div>
                                <div className="flex items-center gap-1.5">
                                  <button
                                    type="button"
                                    onClick={() => handleNudgeTrimStart(-0.5)}
                                    className="min-h-[34px] rounded-lg border px-2 font-mono text-[11px] font-bold transition hover:opacity-80"
                                    style={{
                                      backgroundColor: "var(--bg-panel)",
                                      borderColor: "var(--border-subtle)",
                                      color: "var(--text-main)",
                                    }}
                                  >
                                    -0.5s
                                  </button>
                                  <button
                                    type="button"
                                    onClick={() => handleNudgeTrimStart(0.5)}
                                    className="min-h-[34px] rounded-lg border px-2 font-mono text-[11px] font-bold transition hover:opacity-80"
                                    style={{
                                      backgroundColor: "var(--bg-panel)",
                                      borderColor: "var(--border-subtle)",
                                      color: "var(--text-main)",
                                    }}
                                  >
                                    +0.5s
                                  </button>
                                  <button
                                    type="button"
                                    onClick={handleMarkTrimStart}
                                    title="Tetapkan titik mulai A di posisi putar sekarang (Shortcut: [)"
                                    className="flex min-h-[34px] flex-1 items-center justify-center gap-1 rounded-lg border px-2 text-[11px] font-bold transition hover:opacity-85"
                                    style={{
                                      backgroundColor: "var(--accent-soft)",
                                      borderColor: "var(--accent)",
                                      color: "var(--accent-text)",
                                    }}
                                  >
                                    <span>Set A di Sini</span>
                                    <kbd className="hidden font-mono text-[10px] opacity-80 md:inline">[</kbd>
                                  </button>
                                </div>
                                <input
                                  type="range"
                                  min="0"
                                  max={Math.max(0.5, duration - 0.5)}
                                  step="0.1"
                                  value={trimStart}
                                  onChange={(e) => handleSetTrimStart(parseFloat(e.target.value))}
                                  className="h-2 w-full cursor-pointer"
                                />
                              </div>

                              {/* Titik Selesai (B) */}
                              <div
                                className="space-y-2 border-t pt-3"
                                style={{ borderColor: "var(--border-subtle)" }}
                              >
                                <div className="flex items-center justify-between text-xs">
                                  <span className="font-bold">Titik Selesai (B)</span>
                                  <span className="font-mono font-bold tabular-nums" style={{ color: "var(--accent-text)" }}>
                                    {formatTimecode(trimEnd)}
                                  </span>
                                </div>
                                <div className="flex items-center gap-1.5">
                                  <button
                                    type="button"
                                    onClick={() => handleNudgeTrimEnd(-0.5)}
                                    className="min-h-[34px] rounded-lg border px-2 font-mono text-[11px] font-bold transition hover:opacity-80"
                                    style={{
                                      backgroundColor: "var(--bg-panel)",
                                      borderColor: "var(--border-subtle)",
                                      color: "var(--text-main)",
                                    }}
                                  >
                                    -0.5s
                                  </button>
                                  <button
                                    type="button"
                                    onClick={() => handleNudgeTrimEnd(0.5)}
                                    className="min-h-[34px] rounded-lg border px-2 font-mono text-[11px] font-bold transition hover:opacity-80"
                                    style={{
                                      backgroundColor: "var(--bg-panel)",
                                      borderColor: "var(--border-subtle)",
                                      color: "var(--text-main)",
                                    }}
                                  >
                                    +0.5s
                                  </button>
                                  <button
                                    type="button"
                                    onClick={handleMarkTrimEnd}
                                    title="Tetapkan titik selesai B di posisi putar sekarang (Shortcut: ])"
                                    className="flex min-h-[34px] flex-1 items-center justify-center gap-1 rounded-lg border px-2 text-[11px] font-bold transition hover:opacity-85"
                                    style={{
                                      backgroundColor: "var(--accent-soft)",
                                      borderColor: "var(--accent)",
                                      color: "var(--accent-text)",
                                    }}
                                  >
                                    <span>Set B di Sini</span>
                                    <kbd className="hidden font-mono text-[10px] opacity-80 md:inline">]</kbd>
                                  </button>
                                </div>
                                <input
                                  type="range"
                                  min="0.5"
                                  max={Math.max(0.5, duration)}
                                  step="0.1"
                                  value={trimEnd}
                                  onChange={(e) => handleSetTrimEnd(parseFloat(e.target.value))}
                                  className="h-2 w-full cursor-pointer"
                                />
                              </div>

                              <div
                                className="flex items-center justify-between border-t pt-2.5 font-mono text-[11px]"
                                style={{ borderColor: "var(--border-subtle)", color: "var(--text-muted)" }}
                              >
                                <span>Durasi potongan: {formatTimecode(Math.max(0, trimEnd - trimStart))}</span>
                                <button
                                  type="button"
                                  onClick={() => {
                                    recordUndoPoint("reset:globalTrim");
                                    setTrimStart(0);
                                    setTrimEnd(duration);
                                  }}
                                  className="font-bold underline"
                                  style={{ color: "var(--accent-text)" }}
                                >
                                  Penuh
                                </button>
                              </div>
                            </div>

                            <button
                              type="button"
                              onClick={() => setLoopEnabled((p) => !p)}
                              className="flex min-h-[40px] w-full items-center justify-center gap-2 rounded-xl border py-2.5 text-xs font-bold transition"
                              style={{
                                backgroundColor: loopEnabled ? "var(--accent-soft)" : "var(--bg-subtle)",
                                borderColor: loopEnabled ? "var(--accent)" : "var(--border-subtle)",
                                color: loopEnabled ? "var(--accent-text)" : "var(--text-main)",
                              }}
                            >
                              <Repeat className="h-3.5 w-3.5" />
                              {loopEnabled ? "Ulangi Area A-B: AKTIF" : "Aktifkan Pengulangan A-B"}
                            </button>
                          </>
                        ) : activeProTrack ? (
                          <>
                            {/* PRO MODE: Independent Per-Track Arrangement Trimmer */}
                            <div className="space-y-1.5">
                              <div className="flex items-center justify-between text-[11px]">
                                <span className="font-bold" style={{ color: "var(--text-muted)" }}>
                                  Pilih Instrumen yang Dipotong:
                                </span>
                                {editedProTrackCount > 0 && (
                                  <button
                                    type="button"
                                    onClick={handleResetAllTrackEdits}
                                    className="btn-danger-soft rounded px-1.5 py-0.5 text-[10px] font-bold"
                                  >
                                    Reset Semua
                                  </button>
                                )}
                              </div>
                              <div className="flex flex-wrap gap-1.5">
                                {tracks.map((tr) => {
                                  const selected = activeProTrack.key === tr.key;
                                  const edited = hasTrackCustomEdits(tr, duration);
                                  return (
                                    <button
                                      key={tr.key}
                                      type="button"
                                      onClick={() => setSelectedProTrackKey(tr.key)}
                                      className="inline-flex items-center gap-1.5 rounded-lg border px-2.5 py-1.5 text-[11px] font-bold transition"
                                      style={{
                                        backgroundColor: selected ? "var(--bg-canvas)" : "var(--bg-subtle)",
                                        borderColor: selected ? tr.color : "var(--border-subtle)",
                                        color: selected ? "var(--text-main)" : "var(--text-muted)",
                                      }}
                                    >
                                      <span
                                        className="h-2 w-2 shrink-0 rounded-full"
                                        style={{ backgroundColor: tr.color }}
                                      />
                                      <span className="max-w-[110px] truncate">{tr.label}</span>
                                      {edited && (
                                        <span
                                          className="h-1.5 w-1.5 shrink-0 rounded-full"
                                          style={{ backgroundColor: "var(--accent-text)" }}
                                        />
                                      )}
                                    </button>
                                  );
                                })}
                              </div>
                            </div>

                            {/* Track-Specific Interactive Mini Waveform (Touch-First Mobile + Desktop) */}
                            <TrimRangeBar
                              peaks={activeProTrack.peaks}
                              duration={duration}
                              currentTime={currentTime}
                              trimStart={activeProTrack.clipStart ?? 0}
                              trimEnd={activeProTrack.clipEnd ?? duration}
                              theme={theme}
                              palette={palette}
                              accentColor={activeProTrack.color}
                              cutRegions={activeProTrack.cutRegions ?? []}
                              onSeek={handleSeek}
                              onTrimStartChange={(val) => handleTrackClipStart(activeProTrack.key, val)}
                              onTrimEndChange={(val) => handleTrackClipEnd(activeProTrack.key, val)}
                            />

                            {/* Built-in Transport + Preview Track Entry */}
                            <div className="grid grid-cols-2 gap-2">
                              <button
                                type="button"
                                onClick={togglePlay}
                                className="flex min-h-[38px] items-center justify-center gap-1.5 rounded-xl border px-2.5 py-2 text-xs font-bold transition hover:opacity-85"
                                style={{
                                  backgroundColor: "var(--ink-bg)",
                                  borderColor: "var(--ink-bg)",
                                  color: "var(--ink-fg)",
                                }}
                              >
                                {isPlaying ? (
                                  <Pause className="h-3.5 w-3.5 fill-current" />
                                ) : (
                                  <Play className="h-3.5 w-3.5 fill-current" />
                                )}
                                <span>{isPlaying ? "Jeda" : "Putar"}</span>
                                <span className="font-mono text-[10px] opacity-80">
                                  {formatTimecode(currentTime)}
                                </span>
                              </button>

                              <button
                                type="button"
                                onClick={() => void handlePreviewProTrackSegment()}
                                title="Cek momen masuk track ini bersama track lainnya"
                                className="flex min-h-[38px] items-center justify-center gap-1.5 whitespace-nowrap rounded-xl border px-2.5 py-2 text-xs font-bold transition hover:opacity-85"
                                style={{
                                  backgroundColor: "var(--accent-soft)",
                                  borderColor: "var(--accent)",
                                  color: "var(--accent-text)",
                                }}
                              >
                                <Play className="h-3.5 w-3.5 shrink-0 fill-current" />
                                <span>Cek Masuk</span>
                              </button>
                            </div>

                            {/* Per-Track Entry (A) & Exit (B) Precision Card */}
                            <div
                              className="space-y-3 rounded-xl border p-3.5"
                              style={{
                                backgroundColor: "var(--bg-canvas)",
                                borderColor: "var(--border-subtle)",
                              }}
                            >
                              <div className="space-y-2">
                                <div className="flex items-center justify-between text-xs">
                                  <span className="font-bold">Mulai Bunyi (A)</span>
                                  <span className="font-mono font-bold tabular-nums" style={{ color: "var(--accent-text)" }}>
                                    {formatTimecode(activeProTrack.clipStart ?? 0)}
                                  </span>
                                </div>
                                <div className="flex items-center gap-1.5">
                                  <button
                                    type="button"
                                    onClick={() => handleNudgeTrackClip(activeProTrack.key, "start", -0.5)}
                                    className="min-h-[34px] rounded-lg border px-2 font-mono text-[11px] font-bold transition hover:opacity-80"
                                    style={{
                                      backgroundColor: "var(--bg-panel)",
                                      borderColor: "var(--border-subtle)",
                                      color: "var(--text-main)",
                                    }}
                                  >
                                    -0.5s
                                  </button>
                                  <button
                                    type="button"
                                    onClick={() => handleNudgeTrackClip(activeProTrack.key, "start", 0.5)}
                                    className="min-h-[34px] rounded-lg border px-2 font-mono text-[11px] font-bold transition hover:opacity-80"
                                    style={{
                                      backgroundColor: "var(--bg-panel)",
                                      borderColor: "var(--border-subtle)",
                                      color: "var(--text-main)",
                                    }}
                                  >
                                    +0.5s
                                  </button>
                                  <button
                                    type="button"
                                    onClick={() => handleMarkTrackClipAtCurrent(activeProTrack.key, "start")}
                                    className="flex min-h-[34px] flex-1 items-center justify-center gap-1 rounded-lg border px-2 text-[11px] font-bold transition hover:opacity-85"
                                    style={{
                                      backgroundColor: "var(--accent-soft)",
                                      borderColor: "var(--accent)",
                                      color: "var(--accent-text)",
                                    }}
                                  >
                                    <span>Set A di Sini</span>
                                    <kbd className="hidden font-mono text-[10px] opacity-80 md:inline">[</kbd>
                                  </button>
                                </div>
                                <input
                                  type="range"
                                  min="0"
                                  max={Math.max(0.5, duration - 0.5)}
                                  step="0.1"
                                  value={activeProTrack.clipStart ?? 0}
                                  onChange={(e) => handleTrackClipStart(activeProTrack.key, parseFloat(e.target.value))}
                                  className="h-2 w-full cursor-pointer"
                                />
                              </div>

                              <div
                                className="space-y-2 border-t pt-3"
                                style={{ borderColor: "var(--border-subtle)" }}
                              >
                                <div className="flex items-center justify-between text-xs">
                                  <span className="font-bold">Berhenti Bunyi (B)</span>
                                  <span className="font-mono font-bold tabular-nums" style={{ color: "var(--accent-text)" }}>
                                    {formatTimecode(activeProTrack.clipEnd ?? duration)}
                                  </span>
                                </div>
                                <div className="flex items-center gap-1.5">
                                  <button
                                    type="button"
                                    onClick={() => handleNudgeTrackClip(activeProTrack.key, "end", -0.5)}
                                    className="min-h-[34px] rounded-lg border px-2 font-mono text-[11px] font-bold transition hover:opacity-80"
                                    style={{
                                      backgroundColor: "var(--bg-panel)",
                                      borderColor: "var(--border-subtle)",
                                      color: "var(--text-main)",
                                    }}
                                  >
                                    -0.5s
                                  </button>
                                  <button
                                    type="button"
                                    onClick={() => handleNudgeTrackClip(activeProTrack.key, "end", 0.5)}
                                    className="min-h-[34px] rounded-lg border px-2 font-mono text-[11px] font-bold transition hover:opacity-80"
                                    style={{
                                      backgroundColor: "var(--bg-panel)",
                                      borderColor: "var(--border-subtle)",
                                      color: "var(--text-main)",
                                    }}
                                  >
                                    +0.5s
                                  </button>
                                  <button
                                    type="button"
                                    onClick={() => handleMarkTrackClipAtCurrent(activeProTrack.key, "end")}
                                    className="flex min-h-[34px] flex-1 items-center justify-center gap-1 rounded-lg border px-2 text-[11px] font-bold transition hover:opacity-85"
                                    style={{
                                      backgroundColor: "var(--accent-soft)",
                                      borderColor: "var(--accent)",
                                      color: "var(--accent-text)",
                                    }}
                                  >
                                    <span>Set B di Sini</span>
                                    <kbd className="hidden font-mono text-[10px] opacity-80 md:inline">]</kbd>
                                  </button>
                                </div>
                                <input
                                  type="range"
                                  min="0.5"
                                  max={Math.max(0.5, duration)}
                                  step="0.1"
                                  value={activeProTrack.clipEnd ?? duration}
                                  onChange={(e) => handleTrackClipEnd(activeProTrack.key, parseFloat(e.target.value))}
                                  className="h-2 w-full cursor-pointer"
                                />
                              </div>

                              <div
                                className="flex items-center justify-between border-t pt-2.5 font-mono text-[11px]"
                                style={{ borderColor: "var(--border-subtle)", color: "var(--text-muted)" }}
                              >
                                <span className="truncate">{activeProTrack.label}</span>
                                <button
                                  type="button"
                                  onClick={() => handleResetTrackEdits(activeProTrack.key)}
                                  className="shrink-0 font-bold underline"
                                  style={{ color: "var(--accent-text)" }}
                                >
                                  Reset Track
                                </button>
                              </div>
                            </div>

                            {/* Optional Middle Cut-Outs (Mute Instrument Mid-Song Then Bring It Back!) */}
                            <div
                              className="space-y-2.5 rounded-xl border p-3"
                              style={{
                                backgroundColor: "var(--bg-canvas)",
                                borderColor: "var(--border-subtle)",
                              }}
                            >
                              <div className="flex items-center justify-between gap-2">
                                <div>
                                  <p className="text-xs font-bold">Heningkan Bagian Tengah</p>
                                  <p className="text-[10px]" style={{ color: "var(--text-faint)" }}>
                                    Hilangkan {activeProTrack.label.toLowerCase()} di tengah lalu muncul lagi
                                  </p>
                                </div>
                                <button
                                  type="button"
                                  onClick={() => handleAddTrackMiddleCut(activeProTrack.key)}
                                  className="inline-flex shrink-0 items-center gap-1 rounded-lg border px-2 py-1 text-[11px] font-bold transition hover:opacity-85"
                                  style={{
                                    backgroundColor: "var(--bg-panel)",
                                    borderColor: "var(--border-strong)",
                                    color: "var(--text-main)",
                                  }}
                                >
                                  <Plus className="h-3 w-3" />
                                  <span>Potong</span>
                                </button>
                              </div>

                              {(activeProTrack.cutRegions ?? []).length > 0 && (
                                <div className="space-y-2">
                                  {(activeProTrack.cutRegions ?? []).map((cut, idx) => (
                                    <div
                                      key={cut.id}
                                      className="space-y-1.5 rounded-lg border p-2.5"
                                      style={{
                                        backgroundColor: "var(--bg-panel)",
                                        borderColor: "var(--border-subtle)",
                                      }}
                                    >
                                      <div className="flex items-center justify-between gap-2 text-[11px]">
                                        <span className="font-mono font-bold" style={{ color: "var(--danger)" }}>
                                          Potong #{idx + 1} · {formatTimecode(cut.start)} – {formatTimecode(cut.end)}
                                        </span>
                                        <button
                                          type="button"
                                          onClick={() => handleRemoveTrackMiddleCut(activeProTrack.key, cut.id)}
                                          title="Hapus potongan ini"
                                          className="btn-danger-icon flex h-6 w-6 items-center justify-center rounded-md border border-transparent"
                                        >
                                          <Trash2 className="h-3 w-3" />
                                        </button>
                                      </div>
                                      <div className="grid grid-cols-2 gap-2">
                                        <div className="space-y-0.5">
                                          <span className="font-mono text-[10px]" style={{ color: "var(--text-faint)" }}>
                                            Mulai hening
                                          </span>
                                          <input
                                            type="range"
                                            min={activeProTrack.clipStart ?? 0}
                                            max={Math.max(activeProTrack.clipStart ?? 0, cut.end - 0.4)}
                                            step="0.1"
                                            value={cut.start}
                                            onChange={(e) =>
                                              handleUpdateTrackMiddleCut(
                                                activeProTrack.key,
                                                cut.id,
                                                "start",
                                                parseFloat(e.target.value)
                                              )
                                            }
                                            className="h-1.5 w-full cursor-pointer"
                                          />
                                        </div>
                                        <div className="space-y-0.5">
                                          <span className="font-mono text-[10px]" style={{ color: "var(--text-faint)" }}>
                                            Muncul lagi
                                          </span>
                                          <input
                                            type="range"
                                            min={Math.min(activeProTrack.clipEnd ?? duration, cut.start + 0.4)}
                                            max={activeProTrack.clipEnd ?? duration}
                                            step="0.1"
                                            value={cut.end}
                                            onChange={(e) =>
                                              handleUpdateTrackMiddleCut(
                                                activeProTrack.key,
                                                cut.id,
                                                "end",
                                                parseFloat(e.target.value)
                                              )
                                            }
                                            className="h-1.5 w-full cursor-pointer"
                                          />
                                        </div>
                                      </div>
                                    </div>
                                  ))}
                                </div>
                              )}
                            </div>
                          </>
                        ) : null}

                        <div className="grid grid-cols-2 gap-2">
                          <button
                            type="button"
                            onClick={() => void handleExportCustomMix("mp3")}
                            disabled={isExporting}
                            className="flex min-h-[40px] w-full items-center justify-center gap-1.5 rounded-xl py-2.5 text-xs font-bold text-white transition hover:opacity-90 disabled:opacity-50"
                            style={{ backgroundColor: "var(--accent)" }}
                          >
                            {isExporting ? (
                              <Loader2 className="h-3.5 w-3.5 animate-spin" />
                            ) : (
                              <Download className="h-3.5 w-3.5" />
                            )}
                            {effectiveCutterScope === "pro" ? "Simpan Mix MP3" : "Potongan MP3"}
                          </button>
                          <button
                            type="button"
                            onClick={() => void handleExportCustomMix("wav")}
                            disabled={isExporting}
                            className="flex min-h-[40px] w-full items-center justify-center gap-1.5 rounded-xl border py-2.5 text-xs font-bold transition hover:opacity-85 disabled:opacity-50"
                            style={{
                              backgroundColor: "var(--bg-subtle)",
                              borderColor: "var(--border-subtle)",
                              color: "var(--text-main)",
                            }}
                          >
                            <Download className="h-3.5 w-3.5" />
                            {effectiveCutterScope === "pro" ? "Simpan Mix WAV" : "Potongan WAV"}
                          </button>
                        </div>
                      </>
                    )}
                  </div>
                )}
              </div>
            </aside>
            </>
          )}
        </div>
      )}

      {/* ===================================================================== */}
      {/* UNIVERSAL BOTTOM PLAYER DOCK (60px — Sticky on Mobile, Fixed on Mac)  */}
      {/* ===================================================================== */}
      {viewMode === "pro" && (
        <footer
          className="sticky bottom-0 z-30 shrink-0 border-t backdrop-blur-md md:static"
          style={{
            backgroundColor: "var(--bg-dock)",
            borderColor: "var(--border-subtle)",
          }}
        >
          <div
            className={`grid grid-cols-1 items-center gap-3 md:grid-cols-[1fr_auto_1fr] ${
              landscapeActive
                ? "h-[48px] pl-[max(0.75rem,env(safe-area-inset-left))] pr-[max(0.75rem,env(safe-area-inset-right))]"
                : "h-[60px] px-3 sm:px-4"
            }`}
          >
            {/* Left (1fr): Active Track + BPM Metronome + Musical Key */}
            <div className="hidden min-w-0 items-center gap-2.5 md:flex">
              <span
                className="h-2.5 w-2.5 shrink-0 rounded-full"
                style={{
                  backgroundColor: isPlaying ? "var(--accent)" : "var(--border-strong)",
                }}
              />
              <div className="min-w-0">
                <p className="max-w-[200px] truncate text-xs font-bold">
                  {tracks.length > 0 ? projectTitle : "Siap memutar audio"}
                </p>
                {tracks.length > 0 ? (
                  <div className="flex items-center gap-2 font-mono text-[10px]" style={{ color: "var(--text-muted)" }}>
                    <button
                      type="button"
                      onClick={() => setMetronomeOn((p) => !p)}
                      title={
                        metronomeOn
                          ? "Metronome sedang aktif — klik untuk mematikan (C)"
                          : "Nyalakan / Matikan Metronome (C)"
                      }
                      className={`inline-flex items-center gap-1 font-bold transition ${
                        metronomeOn ? "rounded px-1.5 py-0.5 text-white" : ""
                      }`}
                      style={{
                        backgroundColor: metronomeOn ? "var(--accent)" : "transparent",
                        color: metronomeOn ? "#ffffff" : "var(--text-muted)",
                      }}
                    >
                      <Activity className="h-3 w-3" />
                      <span>{metronomeOn ? `Metronome ON · ${customBpm} BPM` : `${customBpm} BPM`}</span>
                    </button>
                    <span>·</span>
                    <span>{metrics.musicalKey}</span>
                  </div>
                ) : (
                  <p className="font-mono text-[10px]" style={{ color: "var(--text-faint)" }}>
                    Pilih lagu atau coba contoh
                  </p>
                )}
              </div>
            </div>

            {/* Center (auto — Symmetrical 50% Screen Center): 00:00.0 [↺] (Play) [⇄] 00:16.2 */}
            <div className="flex items-center justify-center gap-2 sm:gap-2.5">
              <span
                className="w-14 text-right font-mono text-xs font-bold tabular-nums sm:w-16"
                style={{ color: "var(--text-main)" }}
              >
                {formatTimecode(currentTime)}
              </span>

              <button
                type="button"
                onClick={() => handleSeek(loopEnabled ? trimStart : 0)}
                title="Kembali ke awal (R)"
                className="flex h-8 w-8 shrink-0 items-center justify-center rounded-lg border transition hover:opacity-80"
                style={{
                  backgroundColor: "var(--bg-subtle)",
                  borderColor: "var(--border-subtle)",
                  color: "var(--text-main)",
                }}
              >
                <RotateCcw className="h-3.5 w-3.5" />
              </button>

              <button
                type="button"
                onClick={togglePlay}
                disabled={tracks.length === 0 || isLoadingAudio}
                title="Putar / Jeda (Space)"
                className="flex h-10 w-10 shrink-0 items-center justify-center rounded-full shadow-sm transition hover:scale-105 disabled:opacity-40"
                style={{ backgroundColor: "var(--ink-bg)", color: "var(--ink-fg)" }}
              >
                {isPlaying ? (
                  <Pause className="h-4 w-4 fill-current" />
                ) : (
                  <Play className="ml-0.5 h-4 w-4 fill-current" />
                )}
              </button>

              <button
                type="button"
                onClick={() => setLoopEnabled((p) => !p)}
                title="Ulangi Area A-B (L)"
                className="flex h-8 w-8 shrink-0 items-center justify-center rounded-lg border transition"
                style={{
                  backgroundColor: loopEnabled ? "var(--accent-soft)" : "var(--bg-subtle)",
                  borderColor: loopEnabled ? "var(--accent)" : "var(--border-subtle)",
                  color: loopEnabled ? "var(--accent)" : "var(--text-muted)",
                }}
              >
                <Repeat className="h-3.5 w-3.5" />
              </button>

              <span
                className="w-14 text-left font-mono text-xs tabular-nums sm:w-16"
                style={{ color: "var(--text-muted)" }}
              >
                {formatTimecode(duration)}
              </span>
            </div>

            {/* Right (1fr): Crisp Live Spectrum + L/R Meter */}
            <div className="hidden items-center justify-end md:flex">
              <SpectrumVisualizer engineRef={engineRef} isPlaying={isPlaying} theme={theme} palette={palette} />
            </div>
          </div>
        </footer>
      )}

      {/* ===================================================================== */}
      {/* VIEW 3: PEMUTAR EFEK PLAYLIST (Lazy-loaded, persistent once opened)  */}
      {/* ===================================================================== */}
      {playlistEverOpened && (
        <div className={viewMode === "playlist" ? "flex flex-1 flex-col" : "hidden"}>
          <PlaylistEffectsPlayer
            playerRef={playlistPlayerRef}
            theme={theme}
            palette={palette}
            compactLandscape={isCompactLandscape}
            onBeforePlay={handlePlaylistBeforePlay}
            onPlayingChange={setPlaylistPlaying}
            onExportComplete={(fileName) => void recordPublicStat("export", fileName)}
            onFilesPicked={tryReenterLandscape}
          />
        </div>
      )}

      {/* CLOUD AI 1-CLICK CONFIRMATION MODAL (Prevents accidental Cloud quota burn) */}
      {showCloudConfirmModal && uploadedFile && (
        <div
          className="fixed inset-0 z-50 flex items-center justify-center p-4 backdrop-blur-sm"
          style={{ backgroundColor: "rgba(0,0,0,0.48)" }}
          onClick={() => setShowCloudConfirmModal(false)}
        >
          <div
            className="w-full max-w-md space-y-4 rounded-3xl border p-6"
            style={{
              backgroundColor: "var(--bg-panel)",
              borderColor: "var(--border-subtle)",
              boxShadow: "var(--shadow-card)",
            }}
            onClick={(e) => e.stopPropagation()}
          >
            <div className="flex items-start justify-between gap-3">
              <div>
                <h3 className="text-base font-extrabold">Mulai Pisah Vokal dengan Cloud AI?</h3>
                <p className="mt-1 text-xs leading-relaxed" style={{ color: "var(--text-muted)" }}>
                  File <strong style={{ color: "var(--text-main)" }}>{uploadedFile.name}</strong> akan
                  diproses di server Cloud AI (1x proses langsung bebas ganti 2, 4, atau 6 Track).
                </p>
              </div>
              <button
                type="button"
                onClick={() => setShowCloudConfirmModal(false)}
                className="rounded-lg p-1 opacity-70 hover:opacity-100"
                aria-label="Tutup"
              >
                <X className="h-4 w-4" />
              </button>
            </div>

            <div
              className="rounded-2xl border px-3.5 py-2.5 text-[11px] leading-relaxed"
              style={{
                backgroundColor: "var(--bg-canvas)",
                borderColor: "var(--border-subtle)",
                color: "var(--text-muted)",
              }}
            >
              Jika hanya ingin mengatur <strong style={{ color: "var(--text-main)" }}>EQ, Reverb, Tempo/Nada, atau Potong &amp; Loop</strong>,
              kamu tidak perlu memisahkan vokal AI — cukup tutup pesan ini dan langsung atur gratis tanpa kuota.
            </div>

            <div className="flex items-center justify-end gap-2 pt-1">
              <button
                type="button"
                onClick={() => setShowCloudConfirmModal(false)}
                className="rounded-xl border px-4 py-2 text-xs font-bold transition hover:opacity-85"
                style={{
                  backgroundColor: "var(--bg-subtle)",
                  borderColor: "var(--border-subtle)",
                  color: "var(--text-main)",
                }}
              >
                Batal
              </button>
              <button
                type="button"
                onClick={() => void confirmCloudSeparation()}
                className="rounded-xl px-4 py-2 text-xs font-bold text-white transition hover:opacity-90"
                style={{ backgroundColor: "var(--accent)" }}
              >
                Mulai Pisah AI
              </button>
            </div>
          </div>
        </div>
      )}

      {/* SETTINGS MODAL (Compact, anti-clutter with collapsible privacy/engine details) */}
      {showSettingsModal && (() => {
        const hasAnyCache = modelCached || model6sCached;
        const cachedSizeText =
          modelCached && model6sCached
            ? modelVariant === "fp16"
              ? "~218 MB"
              : "~302 MB"
            : model6sCached
            ? "~130 MB"
            : modelSizeLabel;

        return (
          <div
            className="fixed inset-0 z-50 flex items-center justify-center p-4 backdrop-blur-sm"
            style={{ backgroundColor: "rgba(0,0,0,0.48)" }}
            onClick={() => setShowSettingsModal(false)}
          >
            <div
              className="max-h-[90vh] w-full max-w-md space-y-3.5 overflow-y-auto rounded-3xl border p-5"
              style={{
                backgroundColor: "var(--bg-panel)",
                borderColor: "var(--border-subtle)",
                boxShadow: "var(--shadow-card)",
              }}
              onClick={(e) => e.stopPropagation()}
            >
              {/* Compact Header */}
              <div className="flex items-center justify-between">
                <div className="flex items-center gap-2">
                  <Settings className="h-4 w-4" style={{ color: "var(--accent-text)" }} />
                  <h2 className="text-base font-bold">Pengaturan</h2>
                </div>
                <button
                  type="button"
                  onClick={() => setShowSettingsModal(false)}
                  aria-label="Tutup Pengaturan"
                  className="rounded-lg p-1.5 transition hover:opacity-80"
                  style={{ color: "var(--text-muted)" }}
                >
                  <X className="h-4 w-4" />
                </button>
              </div>

              {/* Color Palette Switcher (Mobile-only inside Settings; Desktop uses top-right 3 dots) */}
              <div className="space-y-1.5 sm:hidden">
                <span
                  className="block text-[11px] font-semibold uppercase tracking-wider"
                  style={{ color: "var(--text-faint)" }}
                >
                  Tema Warna
                </span>
                <div className="grid grid-cols-3 gap-2">
                  {PALETTE_OPTIONS.map((opt) => {
                    const active = palette === opt.id;
                    return (
                      <button
                        key={opt.id}
                        type="button"
                        onClick={() => setPalette(opt.id)}
                        className="flex items-center justify-center gap-1.5 rounded-xl border px-2.5 py-2 text-xs font-bold transition"
                        style={{
                          backgroundColor: active ? "var(--accent-soft)" : "var(--bg-canvas)",
                          borderColor: active ? "var(--accent)" : "var(--border-subtle)",
                        }}
                      >
                        <span
                          className="h-3 w-3 shrink-0 rounded-full"
                          style={{ backgroundColor: opt.swatch }}
                        />
                        <span className="truncate">{opt.shortLabel}</span>
                      </button>
                    );
                  })}
                </div>
              </div>

              {/* Mobile Fullscreen Landscape Mode (In-Browser Fullscreen + Orientation Lock) */}
              {(isMobileClient || landscapeActive) && (
                <div className="space-y-1.5">
                  <div
                    className="flex items-center justify-between gap-3 rounded-2xl border px-3.5 py-2.5"
                    style={{
                      backgroundColor: landscapeActive ? "var(--accent-soft)" : "var(--bg-canvas)",
                      borderColor: landscapeActive ? "var(--accent)" : "var(--border-subtle)",
                    }}
                  >
                    <div className="min-w-0">
                      <div className="flex items-center gap-1.5 text-xs font-bold">
                        {landscapeActive ? (
                          <Minimize2 className="h-3.5 w-3.5 shrink-0" style={{ color: "var(--accent-text)" }} />
                        ) : (
                          <Maximize2 className="h-3.5 w-3.5 shrink-0" style={{ color: "var(--accent-text)" }} />
                        )}
                        <span>{isStandalonePwa ? "Mode Landscape" : "Mode Landscape di Browser"}</span>
                      </div>
                      <div className="mt-0.5 text-[11px]" style={{ color: "var(--text-muted)" }}>
                        {landscapeActive
                          ? "Layar penuh miring aktif"
                          : canFullscreen
                          ? "Layar penuh miring tanpa buka kunci rotasi HP"
                          : "iOS Safari membatasi layar penuh; gunakan rotasi HP"}
                      </div>
                    </div>
                    {landscapeActive ? (
                      <button
                        type="button"
                        data-exit-landscape="1"
                        onClick={() => void handleExitLandscape()}
                        className="shrink-0 rounded-xl border px-3 py-1.5 text-xs font-bold transition hover:opacity-85"
                        style={{
                          backgroundColor: "var(--bg-panel)",
                          borderColor: "var(--border-strong)",
                          color: "var(--text-main)",
                        }}
                      >
                        Keluar
                      </button>
                    ) : canFullscreen ? (
                      <button
                        type="button"
                        onClick={() => void handleEnterLandscape()}
                        className="shrink-0 rounded-xl px-3 py-1.5 text-xs font-bold text-white transition hover:opacity-90"
                        style={{ backgroundColor: "var(--accent)" }}
                      >
                        Aktifkan
                      </button>
                    ) : (
                      <span
                        className="shrink-0 rounded-full px-2 py-0.5 font-mono text-[10px] font-semibold"
                        style={{
                          backgroundColor: "var(--bg-subtle)",
                          color: "var(--text-muted)",
                        }}
                      >
                        iOS
                      </span>
                    )}
                  </div>
                  {landscapeNote && (
                    <p className="px-1 text-[11px]" style={{ color: "var(--text-muted)" }}>
                      {landscapeNote}
                    </p>
                  )}
                </div>
              )}

              {/* Separate PWA Standalone App Installer (Removes Browser Address Bar Without Fullscreen Toast) */}
              {(isMobileClient || deferredInstallPrompt !== null || isStandalonePwa) && (
                <div
                  className="rounded-2xl border px-3.5 py-2.5"
                  style={{
                    backgroundColor: "var(--bg-canvas)",
                    borderColor: "var(--border-subtle)",
                  }}
                >
                  <div className="flex items-center justify-between gap-3">
                    <div className="min-w-0">
                      <div className="flex items-center gap-1.5 text-xs font-bold">
                        <Smartphone className="h-3.5 w-3.5 shrink-0" style={{ color: "var(--accent-text)" }} />
                        <span>Pasang Aplikasi (Layar Utama)</span>
                      </div>
                      <div className="mt-0.5 text-[11px]" style={{ color: "var(--text-muted)" }}>
                        {isStandalonePwa
                          ? "Berjalan mandiri tanpa bar alamat browser"
                          : "Buka langsung dari layar utama tanpa bar alamat browser"}
                      </div>
                    </div>
                    {isStandalonePwa ? (
                      <span
                        className="shrink-0 whitespace-nowrap rounded-full px-2 py-0.5 font-mono text-[10px] font-bold"
                        style={{
                          backgroundColor: "rgba(16,185,129,0.15)",
                          color: "#10b981",
                        }}
                      >
                        TERPASANG
                      </span>
                    ) : (
                      <button
                        type="button"
                        onClick={() => void handleInstallPwa()}
                        className="shrink-0 whitespace-nowrap rounded-xl border px-3 py-1.5 text-xs font-bold transition hover:opacity-85"
                        style={{
                          backgroundColor: deferredInstallPrompt ? "var(--ink-bg)" : "var(--bg-subtle)",
                          borderColor: deferredInstallPrompt ? "var(--ink-bg)" : "var(--border-strong)",
                          color: deferredInstallPrompt ? "var(--ink-fg)" : "var(--text-main)",
                        }}
                      >
                        {deferredInstallPrompt ? "Install" : showManualInstallGuide ? "Tutup" : "Cara Pasang"}
                      </button>
                    )}
                  </div>
                  {showManualInstallGuide && !isStandalonePwa && (
                    <div
                      className="mt-2.5 space-y-1 border-t pt-2 text-[11px] leading-relaxed"
                      style={{
                        borderColor: "var(--border-subtle)",
                        color: "var(--text-muted)",
                      }}
                    >
                      <p>
                        <strong style={{ color: "var(--text-main)" }}>Android (Chrome / Brave):</strong>{" "}
                        ketuk menu titik tiga di pojok browser -&gt; pilih{" "}
                        <strong style={{ color: "var(--text-main)" }}>Tambahkan ke layar utama</strong>{" "}
                        atau <strong style={{ color: "var(--text-main)" }}>Install aplikasi</strong>.
                      </p>
                      <p>
                        <strong style={{ color: "var(--text-main)" }}>iPhone (Safari):</strong>{" "}
                        ketuk ikon <strong style={{ color: "var(--text-main)" }}>Bagikan (Share)</strong>{" "}
                        -&gt; pilih <strong style={{ color: "var(--text-main)" }}>Tambah ke Layar Utama</strong>.
                      </p>
                    </div>
                  )}
                </div>
              )}

              {/* AI Separation Engine Selector */}
              <div className="space-y-1.5">
                <span
                  className="block text-[11px] font-semibold uppercase tracking-wider"
                  style={{ color: "var(--text-faint)" }}
                >
                  Mesin Pemisah AI
                </span>
                <div className="grid grid-cols-2 gap-2">
                  <button
                    type="button"
                    onClick={() => handleEngineSourceChange("server")}
                    className="rounded-2xl border p-3 text-left transition"
                    style={{
                      backgroundColor: engineSource === "server" ? "var(--accent-soft)" : "var(--bg-canvas)",
                      borderColor: engineSource === "server" ? "var(--accent)" : "var(--border-subtle)",
                    }}
                  >
                    <div className="flex items-center justify-between gap-1.5">
                      <span className="text-xs font-bold">Cloud AI</span>
                      <span
                        className="shrink-0 whitespace-nowrap rounded-full px-1.5 py-0.5 font-mono text-[9px] font-bold"
                        style={{
                          backgroundColor:
                            serverHealth === "online" ? "rgba(16,185,129,0.15)" : "var(--bg-subtle)",
                          color: serverHealth === "online" ? "#10b981" : "var(--text-muted)",
                        }}
                      >
                        {serverHealth === "online" ? "SIAP" : "OFFLINE"}
                      </span>
                    </div>
                    <p className="mt-1 text-[11px]" style={{ color: "var(--text-muted)" }}>
                      Ringan untuk HP
                    </p>
                  </button>

                  <button
                    type="button"
                    onClick={() => handleEngineSourceChange("browser")}
                    className="rounded-2xl border p-3 text-left transition"
                    style={{
                      backgroundColor: engineSource === "browser" ? "var(--accent-soft)" : "var(--bg-canvas)",
                      borderColor: engineSource === "browser" ? "var(--accent)" : "var(--border-subtle)",
                    }}
                  >
                    <div className="flex items-center justify-between gap-1.5">
                      <span className="text-xs font-bold">Lokal Browser</span>
                      <span
                        className="shrink-0 whitespace-nowrap rounded-full px-1.5 py-0.5 font-mono text-[9px] font-bold"
                        style={{
                          backgroundColor: hasAnyCache ? "rgba(16,185,129,0.15)" : "var(--bg-subtle)",
                          color: hasAnyCache ? "#10b981" : "var(--text-muted)",
                        }}
                      >
                        {hasAnyCache ? "SIAP" : modelSizeLabel}
                      </span>
                    </div>
                    <p className="mt-1 text-[11px]" style={{ color: "var(--text-muted)" }}>
                      Offline di Laptop
                    </p>
                  </button>
                </div>
              </div>

              {/* Compact 1-Row Cache Control */}
              {(engineSource === "browser" || hasAnyCache) && (
                <div
                  className="flex items-center justify-between gap-3 rounded-2xl border px-3.5 py-2.5"
                  style={{
                    backgroundColor: "var(--bg-canvas)",
                    borderColor: "var(--border-subtle)",
                  }}
                >
                  <div className="min-w-0">
                    <div className="text-xs font-bold">Cache Model</div>
                    <div className="text-[11px]" style={{ color: "var(--text-muted)" }}>
                      {hasAnyCache ? `${cachedSizeText} tersimpan` : "Belum diunduh"}
                    </div>
                  </div>
                  {hasAnyCache ? (
                    <button
                      type="button"
                      onClick={async () => {
                        await clearBrowserModelCache();
                        setModelCached(false);
                        setModel6sCached(false);
                      }}
                      className="btn-danger-soft inline-flex shrink-0 items-center gap-1.5 rounded-xl border px-3 py-1.5 text-xs font-bold"
                      style={{
                        backgroundColor: "var(--danger-soft)",
                        borderColor: "var(--danger)",
                      }}
                    >
                      <Trash2 className="h-3.5 w-3.5" />
                      Hapus
                    </button>
                  ) : (
                    <span
                      className="shrink-0 rounded-full px-2 py-0.5 font-mono text-[10px] font-semibold"
                      style={{
                        backgroundColor: "var(--bg-subtle)",
                        color: "var(--text-muted)",
                      }}
                    >
                      Otomatis
                    </span>
                  )}
                </div>
              )}

              {/* Collapsible Privacy & Technical Details Dropdown */}
              <details
                className="group rounded-2xl border"
                style={{
                  backgroundColor: "var(--bg-canvas)",
                  borderColor: "var(--border-subtle)",
                }}
              >
                <summary className="flex cursor-pointer list-none items-center justify-between gap-2 px-3.5 py-2.5 text-xs font-semibold select-none [&::-webkit-details-marker]:hidden">
                  <span className="flex items-center gap-2">
                    <Lock className="h-3.5 w-3.5 shrink-0 text-emerald-500" />
                    Privasi &amp; Detail Mesin
                  </span>
                  <ChevronDown
                    className="h-4 w-4 shrink-0 transition-transform duration-200 group-open:rotate-180"
                    style={{ color: "var(--text-muted)" }}
                  />
                </summary>
                <div
                  className="space-y-2 border-t px-3.5 py-3 text-[11px] leading-relaxed"
                  style={{
                    borderColor: "var(--border-subtle)",
                    color: "var(--text-muted)",
                  }}
                >
                  <p>
                    <strong style={{ color: "var(--text-main)" }}>Cloud AI:</strong> Lagu asli langsung dihapus
                    setelah selesai; file hasil hangus otomatis dalam 30 menit (maks. 50 MB, dukung 2/4/6 Track).
                  </p>
                  <p>
                    <strong style={{ color: "var(--text-main)" }}>Lokal Browser:</strong> Berjalan 100% di
                    perangkat tanpa mengunggah audio ke server.
                  </p>
                  <p>
                    <strong style={{ color: "var(--text-main)" }}>
                      Status Cache ({modelVariant === "fp16" ? "FP16" : "FP32"}):
                    </strong>{" "}
                    2/4 Track ({modelSizeLabel}) {modelCached ? "tersimpan" : "belum"} · 6 Track (~130 MB){" "}
                    {model6sCached ? "tersimpan" : "belum"}.
                  </p>
                </div>
              </details>

              {/* Clean Single-Row Footer */}
              <div
                className="flex items-center justify-between gap-2 border-t pt-3 text-[11px]"
                style={{
                  borderColor: "var(--border-subtle)",
                  color: "var(--text-muted)",
                }}
              >
                <span>
                  Built by{" "}
                  <a
                    href={GITHUB_PROFILE_URL}
                    target="_blank"
                    rel="noopener noreferrer"
                    className="font-bold underline-offset-2 hover:underline"
                    style={{ color: "var(--text-main)" }}
                  >
                    ben_dev
                  </a>
                </span>
                <a
                  href={SOCIABUZZ_SUPPORT_URL}
                  target="_blank"
                  rel="noopener noreferrer"
                  className="inline-flex items-center gap-1.5 rounded-lg px-2.5 py-1 font-bold transition hover:opacity-90"
                  style={{
                    backgroundColor: "var(--accent-soft)",
                    color: "var(--accent-text)",
                  }}
                >
                  <Coffee className="h-3.5 w-3.5" />
                  <span>Bantu Biaya VPS</span>
                </a>
              </div>
            </div>
          </div>
        );
      })()}

      {/* MOBILE LOCAL AI CONFIRMATION MODAL (Warns phone users before downloading 88-172 MB model) */}
      {showMobileLocalWarning && (
        <div
          className="fixed inset-0 z-50 flex items-center justify-center p-4 backdrop-blur-sm"
          style={{ backgroundColor: "rgba(0,0,0,0.52)" }}
          onClick={() => setShowMobileLocalWarning(false)}
        >
          <div
            className="w-full max-w-md space-y-4 rounded-3xl border p-6"
            style={{
              backgroundColor: "var(--bg-panel)",
              borderColor: "var(--border-subtle)",
              boxShadow: "var(--shadow-card)",
            }}
            onClick={(e) => e.stopPropagation()}
          >
            <div className="flex items-start justify-between gap-3">
              <div>
                <h3 className="text-base font-extrabold">Gunakan AI Lokal di HP?</h3>
                <p className="mt-1 text-xs leading-relaxed" style={{ color: "var(--text-muted)" }}>
                  Mode <strong style={{ color: "var(--text-main)" }}>Lokal di Browser</strong> pada HP
                  membutuhkan unduhan model AI ({modelSizeLabel}) ke memori browser serta memakai RAM
                  &amp; baterai cukup besar.
                </p>
              </div>
              <button
                type="button"
                onClick={() => setShowMobileLocalWarning(false)}
                className="rounded-lg p-1 opacity-70 hover:opacity-100"
                aria-label="Tutup"
              >
                <X className="h-4 w-4" />
              </button>
            </div>

            <div
              className="space-y-1 rounded-2xl border px-3.5 py-2.5 text-[11px] leading-relaxed"
              style={{
                backgroundColor: "var(--bg-canvas)",
                borderColor: "var(--border-subtle)",
                color: "var(--text-muted)",
              }}
            >
              <p>- Proses lebih lambat di HP dan berisiko menutup tab otomatis untuk lagu panjang (&gt;2 menit).</p>
              <p>- Khusus di HP hanya mendukung 2 &amp; 4 Track (untuk 6 Track &amp; anti-crash, tetap disarankan pakai Cloud AI).</p>
            </div>

            <div className="flex flex-wrap items-center justify-end gap-2 pt-1">
              <button
                type="button"
                onClick={() => setShowMobileLocalWarning(false)}
                className="rounded-xl px-4 py-2 text-xs font-bold text-white transition hover:opacity-90"
                style={{ backgroundColor: "var(--accent)" }}
              >
                Tetap Cloud AI (Disarankan)
              </button>
              <button
                type="button"
                onClick={() => {
                  setShowMobileLocalWarning(false);
                  applyEngineSourceChange("browser");
                }}
                className="rounded-xl border px-3.5 py-2 text-xs font-bold transition hover:opacity-85"
                style={{
                  backgroundColor: "var(--bg-subtle)",
                  borderColor: "var(--border-subtle)",
                  color: "var(--text-main)",
                }}
              >
                Lanjut AI Lokal
              </button>
            </div>
          </div>
        </div>
      )}

      {/* PRO-TO-GLOBAL CUTTER SWITCH CONFIRMATION MODAL */}
      {showProResetConfirmModal && (
        <div
          className="fixed inset-0 z-50 flex items-center justify-center p-4 backdrop-blur-sm"
          style={{ backgroundColor: "rgba(0,0,0,0.52)" }}
          onClick={() => setShowProResetConfirmModal(false)}
        >
          <div
            className="w-full max-w-sm space-y-4 rounded-3xl border p-5"
            style={{
              backgroundColor: "var(--bg-panel)",
              borderColor: "var(--border-subtle)",
              boxShadow: "var(--shadow-card)",
            }}
            onClick={(e) => e.stopPropagation()}
          >
            <div className="flex items-start justify-between gap-3">
              <div className="flex items-center gap-2">
                <Scissors className="h-4 w-4 shrink-0" style={{ color: "var(--accent-text)" }} />
                <h3 className="text-sm font-extrabold">Pindah ke Mode Semua Track?</h3>
              </div>
              <button
                type="button"
                onClick={() => setShowProResetConfirmModal(false)}
                className="rounded-lg p-1 opacity-70 transition hover:opacity-100"
                aria-label="Tutup"
              >
                <X className="h-4 w-4" />
              </button>
            </div>

            <p className="text-xs leading-relaxed" style={{ color: "var(--text-muted)" }}>
              Potongan khusus pada{" "}
              <strong style={{ color: "var(--text-main)" }}>{editedProTrackCount} track</strong> di
              Mode Pro akan dihapus dan dikembalikan penuh mengikuti mode{" "}
              <strong style={{ color: "var(--text-main)" }}>Semua Track</strong>.
            </p>

            <div className="grid grid-cols-2 gap-2 pt-1">
              <button
                type="button"
                onClick={() => setShowProResetConfirmModal(false)}
                className="rounded-xl border px-3 py-2 text-xs font-bold transition hover:opacity-85"
                style={{
                  backgroundColor: "var(--bg-subtle)",
                  borderColor: "var(--border-subtle)",
                  color: "var(--text-main)",
                }}
              >
                Tidak, Tetap Pro
              </button>
              <button
                type="button"
                onClick={() => {
                  handleResetAllTrackEdits();
                  setCutterScope("global");
                  setProLockNotice(false);
                  setShowProResetConfirmModal(false);
                }}
                className="rounded-xl px-3 py-2 text-xs font-bold text-white transition hover:opacity-90"
                style={{ backgroundColor: "#dc2626" }}
              >
                Ya, Reset &amp; Pindah
              </button>
            </div>
          </div>
        </div>
      )}

      {/* CENTERED COMPLETION & SUPPORT MODAL (Clear post-download / post-separation feedback) */}
      {completionModal && (
        <div
          className="fixed inset-0 z-50 flex items-center justify-center bg-black/50 p-4 backdrop-blur-[2px]"
          onClick={() => setCompletionModal(null)}
        >
          <div
            className="w-full max-w-md rounded-2xl border p-6 shadow-2xl"
            style={{
              backgroundColor: "var(--bg-panel)",
              borderColor: "var(--border-strong)",
              boxShadow: "var(--shadow-card)",
            }}
            onClick={(e) => e.stopPropagation()}
          >
            <div className="flex items-start justify-between gap-3">
              <div className="flex items-center gap-3">
                <div
                  className="flex h-11 w-11 shrink-0 items-center justify-center rounded-2xl"
                  style={{ backgroundColor: "rgba(16, 185, 129, 0.14)", color: "#10b981" }}
                >
                  <CheckCircle2 className="h-6 w-6" />
                </div>
                <div>
                  <h3 className="text-base font-extrabold tracking-tight">
                    {completionModal.title}
                  </h3>
                  <p className="text-xs font-medium" style={{ color: "var(--text-faint)" }}>
                    {completionModal.kind === "export"
                      ? "Tersimpan langsung di perangkatmu"
                      : "Siap diputar & diatur di Mixer"}
                  </p>
                </div>
              </div>
              <button
                type="button"
                onClick={() => setCompletionModal(null)}
                aria-label="Tutup dialog"
                className="rounded-lg p-1.5 opacity-65 transition hover:opacity-100"
                style={{ color: "var(--text-muted)" }}
              >
                <X className="h-4 w-4" />
              </button>
            </div>

            {completionModal.fileName && (
              <div
                className="mt-4 rounded-xl border px-3.5 py-2.5 font-mono text-xs font-semibold break-all"
                style={{
                  backgroundColor: "var(--bg-canvas)",
                  borderColor: "var(--border-subtle)",
                  color: "var(--text-main)",
                }}
              >
                {completionModal.fileName}
              </div>
            )}

            <div
              className="mt-4 rounded-xl border p-3.5"
              style={{
                backgroundColor: "var(--bg-canvas)",
                borderColor: "var(--border-subtle)",
              }}
            >
              <p className="text-xs leading-relaxed" style={{ color: "var(--text-muted)" }}>
                {completionModal.subtitle}
              </p>
            </div>

            <div className="mt-5 flex flex-col gap-2">
              <a
                href={SOCIABUZZ_SUPPORT_URL}
                target="_blank"
                rel="noopener noreferrer"
                className="flex min-h-[42px] w-full items-center justify-center gap-2 rounded-xl px-4 py-2.5 text-xs font-bold text-white transition hover:opacity-90"
                style={{ backgroundColor: "var(--accent)" }}
              >
                <Coffee className="h-4 w-4" />
                <span>Traktir Developer buat VPS</span>
              </a>
              <button
                type="button"
                onClick={() => setCompletionModal(null)}
                className="flex min-h-[40px] w-full items-center justify-center rounded-xl border px-4 py-2 text-xs font-bold transition hover:opacity-80"
                style={{
                  backgroundColor: "var(--bg-subtle)",
                  borderColor: "var(--border-subtle)",
                  color: "var(--text-main)",
                }}
              >
                {completionModal.kind === "export" ? "Selesai & Tutup" : "Mulai Atur Track"}
              </button>
            </div>
          </div>
        </div>
      )}
    </div>
  );
}
