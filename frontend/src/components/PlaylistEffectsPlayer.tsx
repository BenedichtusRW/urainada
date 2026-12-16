"use client";

import {
  forwardRef,
  type RefObject,
  useCallback,
  useEffect,
  useImperativeHandle,
  useMemo,
  useRef,
  useState,
} from "react";
import {
  Archive,
  Download,
  FolderPlus,
  ListMusic,
  Loader2,
  Lock,
  Music2,
  Pause,
  Play,
  Plus,
  Puzzle,
  Repeat,
  Repeat1,
  RotateCcw,
  Shield,
  Shuffle,
  SkipBack,
  SkipForward,
  Sliders,
  Trash2,
  Unlock,
  Volume2,
  VolumeX,
  X,
} from "lucide-react";
import {
  buildZipBlob,
  computeEffectivePitchSemitones,
  computeEffectiveRate,
  DEFAULT_PLAYLIST_FX,
  PLAYLIST_EQ_PRESETS,
  PLAYLIST_FX_PRESETS,
  PlaylistEffectsEngine,
  renderPlaylistFileWithFx,
  sanitizeExportFilename,
  type ExportFormat,
  type PlaylistFxState,
  type ZipEntryInput,
} from "@/lib/playlistEngine";

import SupportFooter from "@/components/SupportFooter";
import { commitSavedBlob, pickSaveTargetFirst } from "@/lib/fileSaver";
import {
  clearPlaylistCache,
  getPlaylistCacheLimits,
  isMobilePlaylistDevice,
  loadPlaylistPrefs,
  loadValidCachedPlaylistTracks,
  savePlaylistPrefs,
  syncPlaylistQueueToCache,
  type PlaylistCacheSummary,
} from "@/lib/playlistStorage";

export interface PlaylistEffectsPlayerHandle {
  pause: () => void;
  togglePlay: () => void;
  addFiles: (files: FileList | File[]) => void;
}

interface PlaylistEffectsPlayerProps {
  playerRef?: RefObject<PlaylistEffectsPlayerHandle | null>;
  theme: "light" | "dark";
  palette?: "indigo" | "teal" | "gold";
  compactLandscape?: boolean;
  onBeforePlay?: () => void;
  onQueueCountChange?: (count: number) => void;
  onPlayingChange?: (playing: boolean) => void;
  onExportComplete?: (fileName?: string) => void;
  onFilesPicked?: () => void;
}

interface PlaylistItem {
  id: string;
  file: File;
  title: string;
  sizeLabel: string;
  url: string;
  signature: string;
}

type RepeatMode = "all" | "one" | "off";

const AUDIO_EXTENSIONS = [".mp3", ".wav", ".flac", ".ogg", ".m4a", ".aac", ".opus", ".webm"];

function isSupportedAudioFile(file: File): boolean {
  if (file.type && file.type.startsWith("audio/")) return true;
  const lower = file.name.toLowerCase();
  return AUDIO_EXTENSIONS.some((ext) => lower.endsWith(ext));
}

function cleanTrackTitle(fileName: string): string {
  return fileName.replace(/\.[^/.]+$/, "").trim() || fileName;
}

function formatBytes(bytes: number): string {
  if (!Number.isFinite(bytes) || bytes <= 0) return "0 B";
  if (bytes < 1024 * 1024) return `${Math.max(1, Math.round(bytes / 1024))} KB`;
  return `${(bytes / (1024 * 1024)).toFixed(1)} MB`;
}

function formatClock(sec: number): string {
  if (!Number.isFinite(sec) || sec < 0) return "0:00";
  const mins = Math.floor(sec / 60);
  const secs = Math.floor(sec % 60);
  return `${mins}:${secs.toString().padStart(2, "0")}`;
}

function fxMatchesPreset(a: PlaylistFxState, b: PlaylistFxState): boolean {
  return (
    Math.abs(a.speed - b.speed) < 0.005 &&
    Math.abs(a.pitch - b.pitch) < 0.05 &&
    a.preservesPitch === b.preservesPitch &&
    a.bass === b.bass &&
    a.mid === b.mid &&
    a.treble === b.treble &&
    Math.abs(a.reverbWet - b.reverbWet) < 0.01
  );
}

const PlaylistEffectsPlayer = forwardRef<PlaylistEffectsPlayerHandle, PlaylistEffectsPlayerProps>(
  function PlaylistEffectsPlayer(
    {
      playerRef,
      theme,
      palette = "indigo",
      compactLandscape = false,
      onBeforePlay,
      onQueueCountChange,
      onPlayingChange,
      onExportComplete,
      onFilesPicked,
    },
    ref
  ) {
    const engineRef = useRef<PlaylistEffectsEngine | null>(null);
    const fileInputRef = useRef<HTMLInputElement | null>(null);
    const folderInputRef = useRef<HTMLInputElement | null>(null);
    const spectrumCanvasRef = useRef<HTMLCanvasElement | null>(null);

    const [queue, setQueue] = useState<PlaylistItem[]>([]);
    const [activeIndex, setActiveIndex] = useState<number>(-1);
    const [isPlaying, setIsPlaying] = useState(false);
    const [currentTime, setCurrentTime] = useState(0);
    const [duration, setDuration] = useState(0);
    const [volume, setVolume] = useState(0.9);
    const [muted, setMuted] = useState(false);
    const [shuffle, setShuffle] = useState(false);
    const [repeatMode, setRepeatMode] = useState<RepeatMode>("all");
    const [fx, setFx] = useState<PlaylistFxState>({ ...DEFAULT_PLAYLIST_FX });
    const [bypassFx, setBypassFx] = useState(false);
    const [exportFormat, setExportFormat] = useState<ExportFormat>("mp3");
    const [exportingItemId, setExportingItemId] = useState<string | null>(null);
    const [singleExportProgress, setSingleExportProgress] = useState<{
      title: string;
      percent: number;
      label: string;
    } | null>(null);
    const [bulkProgress, setBulkProgress] = useState<{
      current: number;
      total: number;
      title: string;
      detail?: string;
    } | null>(null);
    const bulkCancelRef = useRef(false);
    const [isDragging, setIsDragging] = useState(false);
    const [errorMessage, setErrorMessage] = useState<string | null>(null);
    const [cacheSummary, setCacheSummary] = useState<PlaylistCacheSummary | null>(null);
    const hydratedCacheRef = useRef(false);
    const hydratedPrefsRef = useRef(false);
    const skipNextSyncRef = useRef(false);
    const syncAbortRef = useRef<AbortController | null>(null);

    const queueRef = useRef<PlaylistItem[]>([]);
    const activeIndexRef = useRef<number>(-1);
    const currentTimeRef = useRef<number>(0);
    const shuffleRef = useRef<boolean>(false);
    const repeatModeRef = useRef<RepeatMode>("all");
    const onBeforePlayRef = useRef(onBeforePlay);
    const handleNextRef = useRef<(fromEnded?: boolean) => void>(() => {});

    useEffect(() => {
      queueRef.current = queue;
      onQueueCountChange?.(queue.length);
    }, [queue, onQueueCountChange]);

    useEffect(() => {
      activeIndexRef.current = activeIndex;
    }, [activeIndex]);

    useEffect(() => {
      shuffleRef.current = shuffle;
    }, [shuffle]);

    useEffect(() => {
      repeatModeRef.current = repeatMode;
    }, [repeatMode]);

    useEffect(() => {
      onBeforePlayRef.current = onBeforePlay;
    }, [onBeforePlay]);

    useEffect(() => {
      onPlayingChange?.(isPlaying);
    }, [isPlaying, onPlayingChange]);

    const activeTrack =
      activeIndex >= 0 && activeIndex < queue.length ? queue[activeIndex] : null;

    const activePresetId = useMemo(() => {
      const found = PLAYLIST_FX_PRESETS.find((p) => fxMatchesPreset(fx, p.fx));
      return found ? found.id : "custom";
    }, [fx]);

    const activePresetLabel = useMemo(() => {
      const found = PLAYLIST_FX_PRESETS.find((p) => p.id === activePresetId);
      return found ? found.label : "Kustom";
    }, [activePresetId]);

    const effectiveRate = useMemo(() => computeEffectiveRate(fx), [fx]);
    const effectivePitch = useMemo(() => computeEffectivePitchSemitones(fx), [fx]);

    const playIndex = useCallback(async (idx: number, autoPlay = true) => {
      const list = queueRef.current;
      const eng = engineRef.current;
      if (!eng || idx < 0 || idx >= list.length) return;
      setErrorMessage(null);
      setActiveIndex(idx);
      activeIndexRef.current = idx;
      if (autoPlay) {
        onBeforePlayRef.current?.();
        eng.unlock();
      }
      await eng.loadSource(list[idx].url, autoPlay);
    }, []);

    const handleNext = useCallback(
      (fromEnded = false) => {
        const list = queueRef.current;
        if (list.length === 0) return;
        const cur = activeIndexRef.current;
        const rep = repeatModeRef.current;

        if (fromEnded && rep === "one" && cur >= 0 && cur < list.length) {
          const eng = engineRef.current;
          if (eng) {
            eng.seek(0);
            void eng.play();
          }
          return;
        }

        if (shuffleRef.current && list.length > 1) {
          let nextIdx = cur;
          for (let tries = 0; tries < 6 && nextIdx === cur; tries++) {
            nextIdx = Math.floor(Math.random() * list.length);
          }
          void playIndex(nextIdx, true);
          return;
        }

        const nextIdx = cur + 1;
        if (nextIdx < list.length) {
          void playIndex(nextIdx, true);
        } else if (rep === "all" || !fromEnded) {
          void playIndex(0, true);
        } else {
          setIsPlaying(false);
        }
      },
      [playIndex]
    );

    const handlePrev = useCallback(() => {
      const list = queueRef.current;
      if (list.length === 0) return;
      const eng = engineRef.current;
      if (currentTimeRef.current > 3 && eng) {
        eng.seek(0);
        return;
      }
      const cur = activeIndexRef.current;
      const prevIdx = cur > 0 ? cur - 1 : list.length - 1;
      void playIndex(prevIdx, true);
    }, [playIndex]);

    useEffect(() => {
      handleNextRef.current = handleNext;
    }, [handleNext]);

    const handleTogglePlay = useCallback(async () => {
      const eng = engineRef.current;
      const list = queueRef.current;
      if (!eng || list.length === 0) return;

      if (eng.getIsPlaying()) {
        eng.pause();
        return;
      }

      onBeforePlayRef.current?.();
      eng.unlock();

      if (activeIndexRef.current < 0 || activeIndexRef.current >= list.length) {
        await playIndex(0, true);
        return;
      }
      await eng.play();
    }, [playIndex]);

    const handleAddFiles = useCallback(
      (fileList: FileList | File[]) => {
        const incoming = Array.from(fileList).filter(isSupportedAudioFile);
        if (incoming.length === 0) {
          setErrorMessage(
            "Tidak ada file audio yang dikenali. Pilih file MP3, M4A, WAV, FLAC, OGG, atau AAC."
          );
          return;
        }
        setErrorMessage(null);

        const existingSignatures = new Set(queueRef.current.map((item) => item.signature));
        const additions: PlaylistItem[] = [];
        for (const file of incoming) {
          const signature = `${file.name}__${file.size}__${file.lastModified}`;
          if (existingSignatures.has(signature)) continue;
          existingSignatures.add(signature);
          additions.push({
            id: `${Date.now()}-${Math.random().toString(36).slice(2, 9)}`,
            file,
            title: cleanTrackTitle(file.name),
            sizeLabel: formatBytes(file.size),
            url: URL.createObjectURL(file),
            signature,
          });
        }

        if (additions.length === 0) return;

        const wasEmpty = queueRef.current.length === 0;
        const merged = [...queueRef.current, ...additions];
        queueRef.current = merged;
        setQueue(merged);

        if (wasEmpty) {
          setActiveIndex(0);
          activeIndexRef.current = 0;
          const eng = engineRef.current;
          if (eng) {
            onBeforePlayRef.current?.();
            void eng.loadSource(merged[0].url, true);
          }
        }
      },
      []
    );

    const handleRemoveTrack = useCallback(
      (idx: number) => {
        const list = queueRef.current;
        if (idx < 0 || idx >= list.length) return;
        const target = list[idx];
        URL.revokeObjectURL(target.url);

        const nextList = list.filter((_, i) => i !== idx);
        queueRef.current = nextList;
        setQueue(nextList);

        const cur = activeIndexRef.current;
        const wasPlaying = engineRef.current?.getIsPlaying() ?? false;

        if (nextList.length === 0) {
          setActiveIndex(-1);
          activeIndexRef.current = -1;
          setCurrentTime(0);
          setDuration(0);
          setIsPlaying(false);
          engineRef.current?.stopAndClear();
          return;
        }

        if (idx === cur) {
          const replacementIdx = Math.min(idx, nextList.length - 1);
          void playIndex(replacementIdx, wasPlaying);
        } else if (idx < cur) {
          const shifted = cur - 1;
          setActiveIndex(shifted);
          activeIndexRef.current = shifted;
        }
      },
      [playIndex]
    );

    const handleClearQueue = useCallback(() => {
      syncAbortRef.current?.abort();
      for (const item of queueRef.current) {
        URL.revokeObjectURL(item.url);
      }
      queueRef.current = [];
      setQueue([]);
      setActiveIndex(-1);
      activeIndexRef.current = -1;
      setCurrentTime(0);
      setDuration(0);
      setIsPlaying(false);
      setErrorMessage(null);
      setCacheSummary(null);
      engineRef.current?.stopAndClear();
      void clearPlaylistCache();
    }, []);

    // Initialize streaming DSP engine once and clean up ObjectURLs on unmount
    useEffect(() => {
      const engine = new PlaylistEffectsEngine();
      engineRef.current = engine;
      engine.setCallbacks({
        onEnded: () => handleNextRef.current(true),
        onStateChange: (snap) => {
          currentTimeRef.current = snap.currentTime;
          setCurrentTime(snap.currentTime);
          setDuration(snap.duration);
          setIsPlaying(snap.isPlaying);
        },
        onError: (msg) => setErrorMessage(msg),
      });

      return () => {
        syncAbortRef.current?.abort();
        for (const item of queueRef.current) {
          URL.revokeObjectURL(item.url);
        }
        engine.destroy();
        engineRef.current = null;
      };
    }, []);

    // Restore saved Playlist effects + 24-hour temporary queue cache once on mount
    useEffect(() => {
      let cancelled = false;
      const savedPrefs = loadPlaylistPrefs();
      if (savedPrefs) {
        setFx(savedPrefs.fx);
        setVolume(savedPrefs.volume);
        setShuffle(savedPrefs.shuffle);
        setRepeatMode(savedPrefs.repeatMode);
      }
      hydratedPrefsRef.current = true;

      const isMobile = isMobilePlaylistDevice();
      const { maxMb } = getPlaylistCacheLimits(isMobile);

      void loadValidCachedPlaylistTracks().then(({ tracks, expiresAt }) => {
        if (cancelled) return;
        hydratedCacheRef.current = true;
        if (queueRef.current.length > 0 || tracks.length === 0) return;

        const restoredItems: PlaylistItem[] = tracks.map((t, idx) => ({
          id: `cached-${idx}-${t.savedAt}-${Math.random().toString(36).slice(2, 7)}`,
          file: t.file,
          title: t.title,
          sizeLabel: formatBytes(t.file.size),
          url: URL.createObjectURL(t.file),
          signature: t.signature,
        }));

        skipNextSyncRef.current = true;
        queueRef.current = restoredItems;
        setQueue(restoredItems);

        const preferredIdx = savedPrefs?.activeSignature
          ? restoredItems.findIndex((item) => item.signature === savedPrefs.activeSignature)
          : -1;
        const startIdx = preferredIdx >= 0 ? preferredIdx : 0;
        setActiveIndex(startIdx);
        activeIndexRef.current = startIdx;
        void engineRef.current?.loadSource(restoredItems[startIdx].url, false);

        setCacheSummary({
          cachedCount: restoredItems.length,
          totalCount: restoredItems.length,
          expiresAt,
          hitLimit: false,
          maxMb,
        });
      });

      return () => {
        cancelled = true;
      };
    }, []);

    // Auto-save Playlist effects & playback preferences (<1 KB in localStorage)
    useEffect(() => {
      if (!hydratedPrefsRef.current) return;
      const timer = window.setTimeout(() => {
        savePlaylistPrefs({
          fx,
          volume,
          shuffle,
          repeatMode,
          activeSignature: activeTrack?.signature ?? null,
        });
      }, 250);
      return () => window.clearTimeout(timer);
    }, [fx, volume, shuffle, repeatMode, activeTrack?.signature]);

    // Zero-lag background sequential 24-hour queue caching (1 file / 150ms, capped safely by device)
    useEffect(() => {
      if (!hydratedCacheRef.current) return;
      if (skipNextSyncRef.current) {
        skipNextSyncRef.current = false;
        return;
      }
      syncAbortRef.current?.abort();
      if (queue.length === 0) {
        setCacheSummary(null);
        void clearPlaylistCache();
        return;
      }

      const controller = new AbortController();
      syncAbortRef.current = controller;
      const isMobile = isMobilePlaylistDevice();

      void syncPlaylistQueueToCache(
        queue.map((item) => ({
          signature: item.signature,
          title: item.title,
          file: item.file,
        })),
        isMobile,
        controller.signal
      ).then((summary) => {
        if (!controller.signal.aborted) {
          setCacheSummary(summary);
        }
      });

      return () => {
        controller.abort();
      };
    }, [queue]);

    // Sync DSP parameters live (editing any effect automatically exits temporary Original compare)
    useEffect(() => {
      setBypassFx(false);
      engineRef.current?.setBypass(false);
      engineRef.current?.setFx(fx);
    }, [fx]);

    useEffect(() => {
      engineRef.current?.setBypass(bypassFx);
    }, [bypassFx]);

    const hasActiveFx = useMemo(
      () =>
        Math.abs(fx.speed - 1) > 0.005 ||
        Math.abs(fx.pitch) > 0.05 ||
        !fx.preservesPitch ||
        fx.bass !== 0 ||
        fx.mid !== 0 ||
        fx.treble !== 0 ||
        fx.reverbWet > 0.005,
      [fx]
    );

    useEffect(() => {
      engineRef.current?.setVolume(muted ? 0 : volume);
    }, [volume, muted]);

    // Expose pause / toggle / addFiles to parent shell (supports both direct ref and next/dynamic playerRef)
    useImperativeHandle(
      playerRef ?? ref,
      () => ({
        pause: () => engineRef.current?.pause(),
        togglePlay: () => {
          void handleTogglePlay();
        },
        addFiles: (files: FileList | File[]) => handleAddFiles(files),
      }),
      [handleTogglePlay, handleAddFiles]
    );

    // Media Session API for Android/iOS lock-screen & notification bar controls
    useEffect(() => {
      if (typeof navigator === "undefined" || !("mediaSession" in navigator)) return;
      const ms = navigator.mediaSession;
      if (activeTrack) {
        if (typeof MediaMetadata !== "undefined") {
          ms.metadata = new MediaMetadata({
            title: activeTrack.title,
            artist: `UraiNada · ${activePresetLabel}`,
            album: "Pemutar Efek Playlist",
          });
        }
        ms.playbackState = isPlaying ? "playing" : "paused";
      } else {
        ms.metadata = null;
        ms.playbackState = "none";
      }

      try {
        ms.setActionHandler("play", () => {
          void handleTogglePlay();
        });
        ms.setActionHandler("pause", () => {
          engineRef.current?.pause();
        });
        ms.setActionHandler("previoustrack", () => handlePrev());
        ms.setActionHandler("nexttrack", () => handleNext(false));
        ms.setActionHandler("seekto", (details) => {
          if (typeof details.seekTime === "number") {
            engineRef.current?.seek(details.seekTime);
          }
        });
      } catch {
        // Some browsers do not support every MediaSession action
      }
    }, [activeTrack, activePresetLabel, isPlaying, handleTogglePlay, handlePrev, handleNext]);

    // Lightweight live mini spectrum bars
    useEffect(() => {
      const canvas = spectrumCanvasRef.current;
      if (!canvas) return;
      const ctx = canvas.getContext("2d");
      if (!ctx) return;

      let rafId = 0;
      const barCount = 24;
      const isLight = theme === "light";

      const render = () => {
        const dpr = window.devicePixelRatio || 1;
        const rect = canvas.getBoundingClientRect();
        const width = Math.max(120, Math.floor(rect.width));
        const height = Math.max(28, Math.floor(rect.height));

        if (canvas.width !== width * dpr || canvas.height !== height * dpr) {
          canvas.width = width * dpr;
          canvas.height = height * dpr;
        }

        ctx.save();
        ctx.scale(dpr, dpr);
        ctx.clearRect(0, 0, width, height);

        const freq = isPlaying ? engineRef.current?.getFrequencyData() ?? null : null;
        const accentHex =
          getComputedStyle(document.documentElement).getPropertyValue("--accent").trim() || "#4f46e5";
        const gap = 3;
        const barW = Math.max(2, (width - gap * (barCount - 1)) / barCount);

        for (let i = 0; i < barCount; i++) {
          let norm = 0.14;
          if (freq && freq.length > 0) {
            const idx = Math.min(freq.length - 1, Math.floor((i / barCount) * freq.length * 0.8));
            norm = Math.max(0.14, freq[idx] / 255);
          } else {
            norm = 0.16 + Math.sin(i * 0.55) * 0.08 + Math.cos(i * 1.1) * 0.04;
          }
          const barH = norm * (height - 2);
          const x = i * (barW + gap);
          const y = height - barH;

          if (!isPlaying) {
            ctx.fillStyle = isLight ? "rgba(15,23,42,0.18)" : "rgba(248,250,252,0.2)";
          } else if (norm > 0.72) {
            ctx.fillStyle = accentHex;
          } else {
            ctx.fillStyle = isLight ? "#1e293b" : "#e2e8f0";
          }
          ctx.beginPath();
          ctx.roundRect(x, y, barW, barH, 1.5);
          ctx.fill();
        }
        ctx.restore();

        if (isPlaying) {
          rafId = requestAnimationFrame(render);
        }
      };

      render();
      return () => cancelAnimationFrame(rafId);
    }, [isPlaying, theme, palette]);

    const isExporting = exportingItemId !== null || bulkProgress !== null;

    const fxFileSlug = useMemo(() => {
      if (activePresetId === "normal") return "normal";
      if (activePresetId !== "custom") return activePresetId;
      return "efek_kustom";
    }, [activePresetId]);

    const handleDownloadSingle = useCallback(
      async (item: PlaylistItem) => {
        if (exportingItemId !== null || bulkProgress !== null) return;
        setErrorMessage(null);

        const base = sanitizeExportFilename(item.title);
        const suggestedName = `${base}_${fxFileSlug}.${exportFormat}`;
        const saveTarget = await pickSaveTargetFirst(suggestedName, exportFormat);
        if (saveTarget.cancelled) return;

        setExportingItemId(item.id);
        setSingleExportProgress({
          title: item.title,
          percent: 5,
          label: "Menyiapkan ekspor...",
        });

        // On mobile, pause live playback while rendering to avoid Android audio stutter / call interference
        const isMobile =
          typeof navigator !== "undefined" &&
          /Android|iPhone|iPad|iPod|Mobile/i.test(navigator.userAgent || "");
        if (isMobile && engineRef.current?.getIsPlaying()) {
          engineRef.current.pause();
        }

        try {
          const blob = await renderPlaylistFileWithFx(
            item.file,
            fx,
            exportFormat,
            192,
            (p) => {
              setSingleExportProgress({
                title: item.title,
                percent: p.percent,
                label: p.label,
              });
            }
          );
          const finalName = await commitSavedBlob(saveTarget, blob);
          onExportComplete?.(finalName);
        } catch (err) {
          setErrorMessage(
            err instanceof Error
              ? `Gagal mengekspor "${item.title}": ${err.message}`
              : `Gagal mengekspor "${item.title}".`
          );
        } finally {
          setExportingItemId(null);
          setSingleExportProgress(null);
        }
      },
      [exportingItemId, bulkProgress, fx, exportFormat, fxFileSlug, onExportComplete]
    );

    const handleDownloadBulkZip = useCallback(async () => {
      const list = queueRef.current;
      if (list.length === 0 || exportingItemId !== null || bulkProgress !== null) return;

      if (list.length === 1) {
        await handleDownloadSingle(list[0]);
        return;
      }

      setErrorMessage(null);
      const snapshotFx: PlaylistFxState = { ...fx };
      const chosenFormat = exportFormat;
      const suggestedZipName = `UraiNada_${fxFileSlug}_${chosenFormat.toUpperCase()}_${list.length}lagu.zip`;
      const saveTarget = await pickSaveTargetFirst(suggestedZipName, "zip");
      if (saveTarget.cancelled) return;

      bulkCancelRef.current = false;

      const isMobile =
        typeof navigator !== "undefined" &&
        /Android|iPhone|iPad|iPod|Mobile/i.test(navigator.userAgent || "");
      if (isMobile && engineRef.current?.getIsPlaying()) {
        engineRef.current.pause();
      }

      const entries: ZipEntryInput[] = [];
      let failedCount = 0;

      try {
        for (let i = 0; i < list.length; i++) {
          if (bulkCancelRef.current) break;
          const item = list[i];
          setBulkProgress({
            current: i + 1,
            total: list.length,
            title: item.title,
            detail: "Membaca file...",
          });
          // Yield a frame so UI progress bar and Cancel button stay responsive
          await new Promise((r) => setTimeout(r, 20));
          if (bulkCancelRef.current) break;

          try {
            const blob = await renderPlaylistFileWithFx(
              item.file,
              snapshotFx,
              chosenFormat,
              192,
              (p) => {
                if (!bulkCancelRef.current) {
                  setBulkProgress({
                    current: i + 1,
                    total: list.length,
                    title: item.title,
                    detail: p.label,
                  });
                }
              }
            );
            const buf = await blob.arrayBuffer();
            const safeName = `${sanitizeExportFilename(item.title)}_${fxFileSlug}.${chosenFormat}`;
            entries.push({ name: safeName, data: new Uint8Array(buf) });
          } catch {
            failedCount++;
          }
        }

        if (bulkCancelRef.current) {
          setErrorMessage("Ekspor massal dibatalkan.");
          return;
        }
        if (entries.length === 0) {
          setErrorMessage("Semua lagu gagal dirender oleh browser. Coba format MP3 atau file lain.");
          return;
        }

        const zipBlob = buildZipBlob(entries);
        const finalName = await commitSavedBlob(saveTarget, zipBlob);
        onExportComplete?.(finalName);

        if (failedCount > 0) {
          setErrorMessage(
            `${entries.length} lagu berhasil diunduh ke .zip (${failedCount} file tidak bisa didekode browser).`
          );
        }
      } catch (err) {
        setErrorMessage(
          err instanceof Error
            ? `Gagal membuat arsip .zip: ${err.message}`
            : "Gagal membuat arsip .zip playlist."
        );
      } finally {
        bulkCancelRef.current = false;
        setBulkProgress(null);
      }
    }, [exportingItemId, bulkProgress, fx, exportFormat, fxFileSlug, handleDownloadSingle, onExportComplete]);

    const cycleRepeatMode = () => {
      setRepeatMode((prev) => (prev === "all" ? "one" : prev === "one" ? "off" : "all"));
    };

    const repeatLabel =
      repeatMode === "all"
        ? "Ulang Semua"
        : repeatMode === "one"
        ? "Ulang 1 Lagu"
        : "Tanpa Ulang";

    const progressPct = duration > 0 ? Math.min(100, (currentTime / duration) * 100) : 0;

    // Live EQ curve coordinates (exact Studio EqPanel geometry)
    const mapEqY = (db: number) => 50 - (db / 12) * 35;
    const eqYBass = mapEqY(fx.bass);
    const eqYMid = mapEqY(fx.mid);
    const eqYTreble = mapEqY(fx.treble);
    const eqPathD = `M 0 ${eqYBass} C 50 ${eqYBass}, 95 ${eqYBass}, 140 ${eqYMid} C 185 ${eqYMid}, 220 ${eqYTreble}, 280 ${eqYTreble}`;
    const eqAreaD = `${eqPathD} L 280 100 L 0 100 Z`;
    const eqGridStroke = theme === "light" ? "rgba(24,24,22,0.08)" : "rgba(255,255,255,0.08)";
    const eqMidStroke = theme === "light" ? "rgba(24,24,22,0.18)" : "rgba(255,255,255,0.18)";

    return (
      <main
        className={`mx-auto w-full max-w-7xl flex-1 ${
          compactLandscape
            ? "space-y-3 py-3 pl-[max(0.75rem,env(safe-area-inset-left))] pr-[max(0.75rem,env(safe-area-inset-right))]"
            : "space-y-5 px-4 py-5 sm:px-6 sm:py-7 lg:px-8"
        }`}
        onDragOver={(e) => {
          e.preventDefault();
          e.stopPropagation();
          setIsDragging(true);
        }}
        onDragLeave={(e) => {
          e.stopPropagation();
          if (e.currentTarget === e.target) setIsDragging(false);
        }}
        onDrop={(e) => {
          e.preventDefault();
          e.stopPropagation();
          setIsDragging(false);
          if (e.dataTransfer.files && e.dataTransfer.files.length > 0) {
            handleAddFiles(e.dataTransfer.files);
          }
        }}
      >
        <input
          ref={fileInputRef}
          type="file"
          accept="audio/*,.mp3,.wav,.flac,.ogg,.m4a,.aac,.opus"
          multiple
          onChange={(e) => {
            if (e.target.files && e.target.files.length > 0) {
              handleAddFiles(e.target.files);
            }
            e.target.value = "";
            onFilesPicked?.();
          }}
          className="hidden"
        />
        <input
          ref={folderInputRef}
          type="file"
          multiple
          {...({ webkitdirectory: "", directory: "" } as Record<string, string>)}
          onChange={(e) => {
            if (e.target.files && e.target.files.length > 0) {
              handleAddFiles(e.target.files);
            }
            e.target.value = "";
            onFilesPicked?.();
          }}
          className="hidden"
        />

        {/* Hero Heading */}
        <section className={`flex flex-col justify-between sm:flex-row sm:items-end ${compactLandscape ? "gap-1.5" : "gap-3"}`}>
          <div>
            <h1
              className={
                compactLandscape
                  ? "text-base font-extrabold tracking-tight"
                  : "text-2xl font-extrabold tracking-tight sm:text-3xl"
              }
            >
              Pemutar Efek Playlist
            </h1>
            <p
              className={compactLandscape ? "mt-0.5 text-[11px]" : "mt-1 text-sm sm:text-base"}
              style={{ color: "var(--text-muted)" }}
            >
              Pilih banyak lagu dari perangkat lalu putar terus-menerus dengan Slowed + Reverb,
              Nightcore, Bass Boost, Lo-Fi, Konser, atau EQ — tanpa unggah dan tanpa simpan.
            </p>
          </div>
          <div
            className={`inline-flex shrink-0 items-center gap-1.5 self-start rounded-full border font-semibold sm:self-auto ${
              compactLandscape ? "px-2.5 py-1 text-[10px]" : "gap-2 px-3 py-1.5 text-[11px]"
            }`}
            style={{
              backgroundColor: "var(--bg-panel)",
              borderColor: "var(--border-subtle)",
              color: "var(--text-muted)",
            }}
          >
            <span className="h-1.5 w-1.5 rounded-full bg-emerald-500" />
            <span>Streaming Lokal · 0 Kredit · Hemat RAM</span>
          </div>
        </section>

        {errorMessage && (
          <div
            className="flex items-center justify-between gap-3 rounded-2xl border px-4 py-3 text-xs font-semibold"
            style={{
              backgroundColor: "var(--accent-soft)",
              borderColor: "var(--accent)",
              color: "var(--text-main)",
            }}
          >
            <span>{errorMessage}</span>
            <button
              type="button"
              onClick={() => setErrorMessage(null)}
              className="rounded-lg p-1 hover:opacity-75"
              aria-label="Tutup pesan"
            >
              <X className="h-4 w-4" />
            </button>
          </div>
        )}

        <div
          className={`grid items-start ${
            compactLandscape
              ? "grid-cols-12 gap-3"
              : "grid-cols-1 gap-6 lg:grid-cols-12"
          }`}
        >
          {/* LEFT COLUMN (7 cols): Now Playing Deck + Global Effects Rack */}
          <div className={compactLandscape ? "col-span-7 space-y-3" : "space-y-5 lg:col-span-7"}>
            {/* NOW PLAYING CARD (Hidden on portrait mobile when queue is empty so upload card appears first!) */}
            <section
              className={`border ${
                compactLandscape
                  ? "block space-y-2.5 rounded-2xl p-3.5"
                  : `space-y-4 rounded-3xl p-5 sm:p-6 ${queue.length === 0 ? "hidden lg:block" : "block"}`
              }`}
              style={{
                backgroundColor: "var(--bg-panel)",
                borderColor: "var(--border-subtle)",
                boxShadow: "var(--shadow-card)",
              }}
            >
              <div className="flex items-start justify-between gap-3">
                <div className={`flex min-w-0 items-center ${compactLandscape ? "gap-2.5" : "gap-3.5"}`}>
                  <div
                    className={`flex shrink-0 items-center justify-center ${
                      compactLandscape ? "h-9 w-9 rounded-xl" : "h-12 w-12 rounded-2xl"
                    }`}
                    style={{
                      backgroundColor: activeTrack ? "var(--accent-soft)" : "var(--bg-subtle)",
                      color: activeTrack ? "var(--accent)" : "var(--text-faint)",
                    }}
                  >
                    <Music2 className={compactLandscape ? "h-4 w-4" : "h-6 w-6"} />
                  </div>
                  <div className="min-w-0">
                    <div className="flex flex-wrap items-center gap-2">
                      <span
                        className="rounded-md px-2 py-0.5 font-mono text-[10px] font-bold uppercase tracking-wider"
                        style={{
                          backgroundColor: "var(--accent-soft)",
                          color: "var(--accent)",
                        }}
                      >
                        {activePresetLabel}
                      </span>
                      {queue.length > 0 && activeIndex >= 0 && (
                        <span
                          className="font-mono text-[11px] font-medium"
                          style={{ color: "var(--text-faint)" }}
                        >
                          Lagu {activeIndex + 1} / {queue.length}
                        </span>
                      )}
                    </div>
                    <h2
                      className={`mt-0.5 truncate font-extrabold ${
                        compactLandscape ? "text-sm" : "mt-1 text-base sm:text-lg"
                      }`}
                    >
                      {activeTrack ? activeTrack.title : "Belum ada lagu dipilih"}
                    </h2>
                  </div>
                </div>

                {/* Mini Live Spectrum */}
                <div className={compactLandscape ? "w-24 shrink-0" : "hidden w-32 shrink-0 sm:block"}>
                  <canvas ref={spectrumCanvasRef} className={compactLandscape ? "h-8 w-full" : "h-10 w-full"} />
                </div>
              </div>

              {/* Seek Bar */}
              <div className="space-y-1.5">
                <input
                  type="range"
                  min={0}
                  max={duration > 0 ? duration : 100}
                  step={0.25}
                  value={Math.min(currentTime, duration || 100)}
                  disabled={!activeTrack || duration <= 0}
                  onChange={(e) => {
                    const nextSec = Number(e.target.value);
                    setCurrentTime(nextSec);
                    engineRef.current?.seek(nextSec);
                  }}
                  className="h-2 w-full cursor-pointer disabled:cursor-not-allowed disabled:opacity-40"
                  style={{
                    background: `linear-gradient(to right, var(--accent) ${progressPct}%, var(--border-subtle) ${progressPct}%)`,
                  }}
                  aria-label="Posisi lagu"
                />
                <div
                  className="flex justify-between font-mono text-[11px]"
                  style={{ color: "var(--text-muted)" }}
                >
                  <span>{formatClock(currentTime)}</span>
                  <span>{formatClock(duration)}</span>
                </div>
              </div>

              {/* Transport Controls */}
              <div className="flex flex-col gap-3 pt-1 sm:flex-row sm:flex-wrap sm:items-center sm:justify-between">
                <div className="flex w-full items-center justify-between gap-1.5 sm:w-auto sm:justify-start sm:gap-2">
                  <button
                    type="button"
                    onClick={() => setShuffle((prev) => !prev)}
                    title={shuffle ? "Acak aktif" : "Acak mati"}
                    className="flex h-9 w-9 items-center justify-center rounded-xl border transition"
                    style={{
                      backgroundColor: shuffle ? "var(--accent-soft)" : "var(--bg-subtle)",
                      borderColor: shuffle ? "var(--accent)" : "var(--border-subtle)",
                      color: shuffle ? "var(--accent)" : "var(--text-muted)",
                    }}
                  >
                    <Shuffle className="h-4 w-4" />
                  </button>

                  <button
                    type="button"
                    onClick={handlePrev}
                    disabled={queue.length === 0}
                    title="Lagu sebelumnya"
                    className="flex h-9 w-9 items-center justify-center rounded-xl border transition disabled:opacity-35"
                    style={{
                      backgroundColor: "var(--bg-subtle)",
                      borderColor: "var(--border-subtle)",
                      color: "var(--text-main)",
                    }}
                  >
                    <SkipBack className="h-4 w-4" />
                  </button>

                  <button
                    type="button"
                    onClick={() => void handleTogglePlay()}
                    disabled={queue.length === 0}
                    title={isPlaying ? "Jeda (Space)" : "Putar (Space)"}
                    className={`flex items-center justify-center rounded-full shadow-md transition hover:scale-105 disabled:opacity-35 ${
                      compactLandscape ? "h-9 w-9" : "h-11 w-11"
                    }`}
                    style={{
                      backgroundColor: "var(--ink-bg)",
                      color: "var(--ink-fg)",
                    }}
                  >
                    {isPlaying ? (
                      <Pause className={compactLandscape ? "h-4 w-4 fill-current" : "h-5 w-5 fill-current"} />
                    ) : (
                      <Play className={compactLandscape ? "ml-0.5 h-4 w-4 fill-current" : "ml-0.5 h-5 w-5 fill-current"} />
                    )}
                  </button>

                  <button
                    type="button"
                    onClick={() => handleNext(false)}
                    disabled={queue.length === 0}
                    title="Lagu berikutnya"
                    className="flex h-9 w-9 items-center justify-center rounded-xl border transition disabled:opacity-35"
                    style={{
                      backgroundColor: "var(--bg-subtle)",
                      borderColor: "var(--border-subtle)",
                      color: "var(--text-main)",
                    }}
                  >
                    <SkipForward className="h-4 w-4" />
                  </button>

                  <button
                    type="button"
                    onClick={cycleRepeatMode}
                    title={repeatLabel}
                    className="flex h-9 items-center gap-1 rounded-xl border px-2.5 text-[11px] font-bold transition"
                    style={{
                      backgroundColor:
                        repeatMode !== "off" ? "var(--accent-soft)" : "var(--bg-subtle)",
                      borderColor:
                        repeatMode !== "off" ? "var(--accent)" : "var(--border-subtle)",
                      color: repeatMode !== "off" ? "var(--accent)" : "var(--text-muted)",
                    }}
                  >
                    {repeatMode === "one" ? (
                      <Repeat1 className="h-4 w-4" />
                    ) : (
                      <Repeat className="h-4 w-4" />
                    )}
                    <span className="hidden sm:inline">{repeatLabel}</span>
                  </button>
                </div>

                {/* Master Volume */}
                <div className="flex w-full items-center gap-2.5 sm:w-auto">
                  <button
                    type="button"
                    onClick={() => setMuted((prev) => !prev)}
                    title={muted ? "Nyalakan suara" : "Bisukan suara"}
                    className="flex h-8 w-8 shrink-0 items-center justify-center rounded-lg border transition"
                    style={{
                      backgroundColor: "var(--bg-subtle)",
                      borderColor: "var(--border-subtle)",
                      color: "var(--text-main)",
                    }}
                  >
                    {muted || volume === 0 ? (
                      <VolumeX className="h-4 w-4" />
                    ) : (
                      <Volume2 className="h-4 w-4" />
                    )}
                  </button>
                  <input
                    type="range"
                    min={0}
                    max={1}
                    step={0.02}
                    value={muted ? 0 : volume}
                    onChange={(e) => {
                      setMuted(false);
                      setVolume(Number(e.target.value));
                    }}
                    className="h-1.5 flex-1 cursor-pointer sm:w-24 sm:flex-none"
                    aria-label="Volume utama"
                  />
                </div>
              </div>

              {activeTrack && (
                <div
                  className="space-y-2.5 border-t pt-3"
                  style={{ borderColor: "var(--border-subtle)" }}
                >
                  <div className="flex flex-wrap items-center justify-between gap-2">
                    <span className="text-[11px]" style={{ color: "var(--text-faint)" }}>
                      Simpan lagu yang sedang diputar beserta efek aktifnya (0 kredit).
                    </span>
                    <button
                      type="button"
                      disabled={isExporting}
                      onClick={() => void handleDownloadSingle(activeTrack)}
                      title={`Unduh lagu aktif dengan efek (${exportFormat.toUpperCase()})`}
                      className="inline-flex items-center gap-1.5 rounded-xl border px-3 py-1.5 text-xs font-bold transition hover:opacity-85 disabled:opacity-40"
                      style={{
                        backgroundColor: "var(--bg-canvas)",
                        borderColor: "var(--border-strong)",
                        color: "var(--text-main)",
                      }}
                    >
                      {exportingItemId === activeTrack.id ? (
                        <Loader2 className="h-3.5 w-3.5 animate-spin" style={{ color: "var(--accent)" }} />
                      ) : (
                        <Download className="h-3.5 w-3.5" style={{ color: "var(--accent)" }} />
                      )}
                      <span>
                        {exportingItemId === activeTrack.id && singleExportProgress
                          ? `${singleExportProgress.percent}%`
                          : `Unduh Lagu Ini (${exportFormat.toUpperCase()})`}
                      </span>
                    </button>
                  </div>

                  {singleExportProgress && (
                    <div
                      className="space-y-1.5 rounded-2xl border px-3.5 py-2.5"
                      style={{
                        backgroundColor: "var(--accent-soft)",
                        borderColor: "var(--accent)",
                      }}
                    >
                      <div className="flex items-center justify-between gap-2 text-[11px] font-bold">
                        <span className="flex min-w-0 items-center gap-1.5">
                          <Loader2
                            className="h-3.5 w-3.5 shrink-0 animate-spin"
                            style={{ color: "var(--accent)" }}
                          />
                          <span className="truncate">
                            {singleExportProgress.label} · {singleExportProgress.title}
                          </span>
                        </span>
                        <span className="shrink-0 font-mono">{singleExportProgress.percent}%</span>
                      </div>
                      <div
                        className="h-1.5 w-full overflow-hidden rounded-full"
                        style={{ backgroundColor: "var(--bg-panel)" }}
                      >
                        <div
                          className="h-full rounded-full transition-[width] duration-150"
                          style={{
                            width: `${Math.max(4, singleExportProgress.percent)}%`,
                            backgroundColor: "var(--accent)",
                          }}
                        />
                      </div>
                    </div>
                  )}
                </div>
              )}
            </section>

            {/* GLOBAL EFFECTS RACK CARD */}
            <section
              className={`border ${
                compactLandscape
                  ? "space-y-3 rounded-2xl p-3.5"
                  : "space-y-5 rounded-3xl p-5 sm:p-6"
              }`}
              style={{
                backgroundColor: "var(--bg-panel)",
                borderColor: "var(--border-subtle)",
                boxShadow: "var(--shadow-card)",
              }}
            >
              <div className="flex flex-wrap items-center justify-between gap-2">
                <div className="flex items-center gap-2">
                  <Sliders className={compactLandscape ? "h-3.5 w-3.5" : "h-4 w-4"} style={{ color: "var(--accent)" }} />
                  <h3 className={compactLandscape ? "text-xs font-extrabold" : "text-sm font-extrabold sm:text-base"}>
                    Efek Global (Otomatis ke Semua Lagu)
                  </h3>
                </div>
                <div className="flex items-center gap-2">
                  <span
                    className="rounded-lg border px-2 py-1 font-mono text-[11px] font-semibold"
                    style={{
                      backgroundColor: "var(--bg-canvas)",
                      borderColor: "var(--border-subtle)",
                      color: "var(--text-muted)",
                    }}
                  >
                    {effectiveRate.toFixed(2)}x ·{" "}
                    {effectivePitch > 0 ? `+${effectivePitch}` : effectivePitch} st
                  </span>
                  {(hasActiveFx || bypassFx) && (
                    <button
                      type="button"
                      onClick={() => setBypassFx((prev) => !prev)}
                      title="Bandingkan suara asli tanpa menghapus setelan efekmu"
                      className="inline-flex items-center gap-1 rounded-lg border px-2.5 py-1 text-xs font-bold transition hover:opacity-85"
                      style={{
                        backgroundColor: bypassFx ? "var(--accent)" : "var(--bg-subtle)",
                        borderColor: bypassFx ? "var(--accent)" : "var(--border-subtle)",
                        color: bypassFx ? "#ffffff" : "var(--text-main)",
                      }}
                    >
                      <span>{bypassFx ? "Sedang Asli" : "Bandingkan Asli"}</span>
                    </button>
                  )}
                  <button
                    type="button"
                    onClick={() => {
                      setBypassFx(false);
                      setFx({ ...DEFAULT_PLAYLIST_FX });
                    }}
                    className="inline-flex items-center gap-1 rounded-lg border px-2.5 py-1 text-xs font-bold transition hover:opacity-85"
                    style={{
                      backgroundColor: "var(--bg-subtle)",
                      borderColor: "var(--border-subtle)",
                      color: "var(--text-main)",
                    }}
                  >
                    <RotateCcw className="h-3 w-3" />
                    <span>Reset</span>
                  </button>
                </div>
              </div>

              {/* 1-Click Presets */}
              <div className="flex flex-wrap gap-2">
                {PLAYLIST_FX_PRESETS.map((preset) => {
                  const active = activePresetId === preset.id;
                  return (
                    <button
                      key={preset.id}
                      type="button"
                      onClick={() => setFx({ ...preset.fx })}
                      title={preset.hint}
                      className="rounded-xl border px-3 py-1.5 text-xs font-bold transition"
                      style={{
                        backgroundColor: active ? "var(--accent)" : "var(--bg-canvas)",
                        borderColor: active ? "var(--accent)" : "var(--border-subtle)",
                        color: active ? "#ffffff" : "var(--text-main)",
                      }}
                    >
                      {preset.label}
                    </button>
                  );
                })}
              </div>

              {/* Pitch / Tape Mode Toggle */}
              <button
                type="button"
                onClick={() =>
                  setFx((prev) => ({
                    ...prev,
                    preservesPitch: !prev.preservesPitch,
                    pitch: !prev.preservesPitch ? 0 : prev.pitch,
                  }))
                }
                className="flex w-full items-center justify-between gap-2 rounded-2xl border px-3.5 py-2.5 text-left transition"
                style={{
                  backgroundColor: "var(--bg-canvas)",
                  borderColor: "var(--border-subtle)",
                }}
              >
                <div className="flex items-center gap-2.5">
                  {fx.preservesPitch ? (
                    <Lock
                      className="h-4 w-4 shrink-0"
                      style={{ color: "var(--text-muted)" }}
                    />
                  ) : (
                    <Unlock
                      className="h-4 w-4 shrink-0"
                      style={{ color: "var(--accent)" }}
                    />
                  )}
                  <div>
                    <p className="text-xs font-bold">
                      {fx.preservesPitch ? "Nada Terkunci" : "Mode Pita / Vinyl"}
                    </p>
                    <p className="text-[11px]" style={{ color: "var(--text-muted)" }}>
                      {fx.preservesPitch
                        ? "Tempo berubah tanpa ubah nada"
                        : "Nada ikut turun/naik (Slowed & Nightcore)"}
                    </p>
                  </div>
                </div>
                <span
                  className="rounded-md px-2 py-0.5 font-mono text-[10px] font-bold"
                  style={{
                    backgroundColor: fx.preservesPitch
                      ? "var(--bg-subtle)"
                      : "var(--accent)",
                    color: fx.preservesPitch ? "var(--text-muted)" : "#ffffff",
                  }}
                >
                  {fx.preservesPitch ? "KUNCI" : "BEBAS"}
                </span>
              </button>

              {/* Fine-Tune Sliders */}
              <div className="grid grid-cols-1 gap-4 sm:grid-cols-2">
                {/* Speed */}
                <div className="space-y-1.5">
                  <div className="flex justify-between text-xs font-bold">
                    <span>Tempo / Kecepatan</span>
                    <span className="font-mono" style={{ color: "var(--accent)" }}>
                      {fx.speed.toFixed(2)}x
                    </span>
                  </div>
                  <input
                    type="range"
                    min={0.5}
                    max={1.5}
                    step={0.01}
                    value={fx.speed}
                    onChange={(e) =>
                      setFx((prev) => ({ ...prev, speed: Number(e.target.value) }))
                    }
                    className="h-1.5 w-full cursor-pointer"
                  />
                </div>

                {/* Pitch */}
                <div className="space-y-1.5">
                  <div className="flex justify-between text-xs font-bold">
                    <span>Geser Nada (Pitch)</span>
                    <span className="font-mono" style={{ color: "var(--accent)" }}>
                      {fx.pitch > 0 ? `+${fx.pitch}` : fx.pitch} st
                    </span>
                  </div>
                  <input
                    type="range"
                    min={-6}
                    max={6}
                    step={0.5}
                    value={fx.pitch}
                    onChange={(e) => {
                      const nextPitch = Number(e.target.value);
                      setFx((prev) => ({
                        ...prev,
                        pitch: nextPitch,
                        preservesPitch: nextPitch !== 0 ? false : prev.preservesPitch,
                      }));
                    }}
                    className="h-1.5 w-full cursor-pointer"
                  />
                </div>

                {/* Reverb */}
                <div className="space-y-1.5 sm:col-span-2">
                  <div className="flex justify-between text-xs font-bold">
                    <span>Reverb / Gema Ruangan</span>
                    <span className="font-mono" style={{ color: "var(--accent)" }}>
                      {Math.round(fx.reverbWet * 100)}%
                    </span>
                  </div>
                  <input
                    type="range"
                    min={0}
                    max={0.85}
                    step={0.01}
                    value={fx.reverbWet}
                    onChange={(e) =>
                      setFx((prev) => ({ ...prev, reverbWet: Number(e.target.value) }))
                    }
                    className="h-1.5 w-full cursor-pointer"
                  />
                </div>

                {/* Studio-Grade Equalizer Curve + Quick EQ Presets + 3-Band Sliders */}
                <div className="space-y-3 sm:col-span-2">
                  {/* Live Frequency Response Curve (120Hz · 1kHz · 8kHz) */}
                  <div
                    className="overflow-hidden rounded-2xl border p-2.5"
                    style={{
                      backgroundColor: "var(--bg-canvas)",
                      borderColor: "var(--border-subtle)",
                    }}
                  >
                    <svg viewBox="0 0 280 100" className="h-24 w-full" preserveAspectRatio="none">
                      <defs>
                        <linearGradient id="eqFillPlaylistAccent" x1="0" y1="0" x2="0" y2="1">
                          <stop offset="0%" stopColor="var(--accent)" stopOpacity="0.24" />
                          <stop offset="100%" stopColor="var(--accent)" stopOpacity="0.0" />
                        </linearGradient>
                      </defs>
                      <line
                        x1="0"
                        y1="15"
                        x2="280"
                        y2="15"
                        stroke={eqGridStroke}
                        strokeDasharray="3 3"
                      />
                      <line x1="0" y1="50" x2="280" y2="50" stroke={eqMidStroke} />
                      <line
                        x1="0"
                        y1="85"
                        x2="280"
                        y2="85"
                        stroke={eqGridStroke}
                        strokeDasharray="3 3"
                      />
                      <path d={eqAreaD} fill="url(#eqFillPlaylistAccent)" />
                      <path d={eqPathD} fill="none" stroke="var(--accent)" strokeWidth="2.25" />
                      <circle cx="48" cy={eqYBass} r="4" fill="var(--accent)" />
                      <circle cx="140" cy={eqYMid} r="4" fill="var(--accent)" />
                      <circle cx="232" cy={eqYTreble} r="4" fill="var(--accent)" />
                    </svg>
                    <div
                      className="mt-1 flex justify-between px-2 font-mono text-[10px]"
                      style={{ color: "var(--text-faint)" }}
                    >
                      <span>120Hz</span>
                      <span>1kHz</span>
                      <span>8kHz</span>
                    </div>
                  </div>

                  {/* Quick EQ Presets (Combinable with Slowed + Reverb / Nightcore!) */}
                  <div className="flex flex-wrap items-center gap-1.5">
                    <span
                      className="mr-1 font-mono text-[10px] font-bold uppercase tracking-wider"
                      style={{ color: "var(--text-faint)" }}
                    >
                      EQ
                    </span>
                    {PLAYLIST_EQ_PRESETS.map((p) => {
                      const isSelected =
                        fx.bass === p.bass && fx.mid === p.mid && fx.treble === p.treble;
                      return (
                        <button
                          key={p.name}
                          type="button"
                          onClick={() =>
                            setFx((prev) => ({
                              ...prev,
                              bass: p.bass,
                              mid: p.mid,
                              treble: p.treble,
                            }))
                          }
                          className="inline-flex items-center gap-1.5 rounded-lg border px-2.5 py-1 text-[11px] font-semibold transition"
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
                          {p.name}
                        </button>
                      );
                    })}
                  </div>

                  {/* 3-Band EQ Sliders */}
                  <div
                    className="grid grid-cols-1 gap-3.5 rounded-2xl border p-3.5 sm:grid-cols-3"
                    style={{
                      backgroundColor: "var(--bg-canvas)",
                      borderColor: "var(--border-subtle)",
                    }}
                  >
                    {(
                      [
                        { key: "bass", label: "Bass (120 Hz)" },
                        { key: "mid", label: "Vokal / Tengah (1 kHz)" },
                        { key: "treble", label: "Treble / Jernih (8 kHz)" },
                      ] as const
                    ).map((band) => (
                      <div key={band.key} className="space-y-1.5">
                        <div className="flex justify-between text-[11px] font-bold">
                          <span>{band.label}</span>
                          <span className="font-mono" style={{ color: "var(--accent)" }}>
                            {fx[band.key] > 0 ? `+${fx[band.key]}` : fx[band.key]} dB
                          </span>
                        </div>
                        <input
                          type="range"
                          min={-12}
                          max={12}
                          step={1}
                          value={fx[band.key]}
                          onChange={(e) =>
                            setFx((prev) => ({
                              ...prev,
                              [band.key]: Number(e.target.value),
                            }))
                          }
                          className="h-1.5 w-full cursor-pointer"
                        />
                      </div>
                    ))}
                  </div>

                  {/* Anti-Clip Limiter Toggle (Matches Studio EqPanel) */}
                  <button
                    type="button"
                    onClick={() =>
                      setFx((prev) => ({ ...prev, limiterEnabled: !prev.limiterEnabled }))
                    }
                    className="flex w-full items-center justify-between gap-2 rounded-2xl border px-3.5 py-2.5 text-left transition"
                    style={{
                      backgroundColor: "var(--bg-canvas)",
                      borderColor: "var(--border-subtle)",
                    }}
                  >
                    <div className="flex items-center gap-2.5">
                      <Shield
                        className="h-4 w-4 shrink-0"
                        style={{
                          color: fx.limiterEnabled ? "var(--accent)" : "var(--text-muted)",
                        }}
                      />
                      <div>
                        <p className="text-xs font-bold">Penjaga Volume (Limiter)</p>
                        <p className="text-[11px]" style={{ color: "var(--text-muted)" }}>
                          Mencegah suara pecah saat Bass Boost atau Reverb dinaikkan
                        </p>
                      </div>
                    </div>
                    <span
                      className="rounded-md px-2 py-0.5 font-mono text-[10px] font-bold"
                      style={{
                        backgroundColor: fx.limiterEnabled
                          ? "var(--accent)"
                          : "var(--bg-subtle)",
                        color: fx.limiterEnabled ? "#ffffff" : "var(--text-muted)",
                      }}
                    >
                      {fx.limiterEnabled ? "ON" : "OFF"}
                    </span>
                  </button>
                </div>
              </div>
            </section>
          </div>

          {/* RIGHT COLUMN (5 cols): Playlist Queue (Appears FIRST on portrait mobile when empty!) */}
          <section
            className={`flex flex-col border ${
              compactLandscape
                ? "col-span-5 space-y-2.5 rounded-2xl p-3.5"
                : `space-y-4 rounded-3xl p-5 sm:p-6 lg:col-span-5 ${
                    queue.length === 0 ? "order-first lg:order-none" : ""
                  }`
            }`}
            style={{
              backgroundColor: "var(--bg-panel)",
              borderColor: isDragging ? "var(--accent)" : "var(--border-subtle)",
              boxShadow: "var(--shadow-card)",
            }}
          >
            <div className="flex flex-wrap items-center justify-between gap-2">
              <div className="flex items-center gap-2">
                <ListMusic className={compactLandscape ? "h-3.5 w-3.5" : "h-4 w-4"} style={{ color: "var(--accent)" }} />
                <h3 className={compactLandscape ? "text-xs font-extrabold" : "text-sm font-extrabold sm:text-base"}>
                  Antrean Playlist ({queue.length})
                </h3>
              </div>

              {queue.length > 0 && (
                <div className="flex items-center gap-1.5">
                  <button
                    type="button"
                    onClick={() => fileInputRef.current?.click()}
                    className="inline-flex items-center gap-1 rounded-xl px-2.5 py-1.5 text-xs font-bold text-white transition hover:opacity-90"
                    style={{ backgroundColor: "var(--accent)" }}
                  >
                    <Plus className="h-3.5 w-3.5" />
                    <span>Lagu</span>
                  </button>
                  <button
                    type="button"
                    onClick={() => folderInputRef.current?.click()}
                    title="Pilih satu folder lagu sekaligus (Desktop)"
                    className="hidden items-center gap-1 rounded-xl border px-2.5 py-1.5 text-xs font-bold transition hover:opacity-85 sm:inline-flex"
                    style={{
                      backgroundColor: "var(--bg-subtle)",
                      borderColor: "var(--border-subtle)",
                      color: "var(--text-main)",
                    }}
                  >
                    <FolderPlus className="h-3.5 w-3.5" />
                    <span>Folder</span>
                  </button>
                  <button
                    type="button"
                    onClick={handleClearQueue}
                    title="Kosongkan antrean"
                    className="btn-danger-icon inline-flex h-8 w-8 items-center justify-center rounded-xl border"
                    style={{
                      backgroundColor: "var(--bg-subtle)",
                      borderColor: "var(--border-subtle)",
                    }}
                  >
                    <Trash2 className="h-3.5 w-3.5" />
                  </button>
                </div>
              )}
            </div>

            {queue.length === 0 ? (
              <div
                className={`flex flex-col items-center justify-center rounded-2xl border-2 border-dashed text-center ${
                  compactLandscape ? "px-3 py-5" : "px-5 py-12"
                }`}
                style={{
                  borderColor: isDragging ? "var(--accent)" : "var(--border-strong)",
                  backgroundColor: "var(--bg-canvas)",
                }}
              >
                <ListMusic
                  className={compactLandscape ? "mb-2 h-7 w-7" : "mb-3 h-10 w-10"}
                  style={{ color: "var(--accent)" }}
                />
                <p className={compactLandscape ? "text-xs font-extrabold" : "text-sm font-extrabold"}>
                  Pilih banyak lagu sekaligus
                </p>
                <p
                  className={`mt-1 max-w-xs ${compactLandscape ? "text-[11px]" : "text-xs"}`}
                  style={{ color: "var(--text-muted)" }}
                >
                  Tandai 10 sampai 100 lagu dari File Manager HP atau laptop. Lagu diputar
                  langsung secara lokal tanpa diunggah ke server.
                </p>
                <div className={`flex flex-wrap items-center justify-center gap-2 ${compactLandscape ? "mt-3" : "mt-5"}`}>
                  <button
                    type="button"
                    onClick={() => fileInputRef.current?.click()}
                    className={`inline-flex items-center gap-1.5 rounded-xl font-bold text-white shadow-sm transition hover:opacity-90 ${
                      compactLandscape ? "px-3 py-2 text-[11px]" : "gap-2 px-4 py-2.5 text-xs"
                    }`}
                    style={{ backgroundColor: "var(--accent)" }}
                  >
                    <Plus className={compactLandscape ? "h-3.5 w-3.5" : "h-4 w-4"} />
                    <span>Pilih Banyak Lagu</span>
                  </button>
                  <button
                    type="button"
                    onClick={() => folderInputRef.current?.click()}
                    className={`hidden items-center gap-1.5 rounded-xl border font-bold transition hover:opacity-85 sm:inline-flex ${
                      compactLandscape ? "px-3 py-2 text-[11px]" : "gap-2 px-4 py-2.5 text-xs"
                    }`}
                    style={{
                      backgroundColor: "var(--bg-panel)",
                      borderColor: "var(--border-strong)",
                      color: "var(--text-main)",
                    }}
                  >
                    <FolderPlus className={compactLandscape ? "h-3.5 w-3.5" : "h-4 w-4"} />
                    <span>Buka Folder</span>
                  </button>
                </div>
              </div>
            ) : (
              <div
                className={`space-y-1.5 overflow-y-auto pr-1 ${
                  compactLandscape ? "max-h-[250px]" : "max-h-[480px]"
                }`}
              >
                {queue.map((item, idx) => {
                  const isCurrent = idx === activeIndex;
                  return (
                    <div
                      key={item.id}
                      onClick={() => void playIndex(idx, true)}
                      className="group flex cursor-pointer items-center justify-between gap-2.5 rounded-2xl border px-3 py-2.5 transition"
                      style={{
                        backgroundColor: isCurrent
                          ? "var(--accent-soft)"
                          : "var(--bg-canvas)",
                        borderColor: isCurrent ? "var(--accent)" : "var(--border-subtle)",
                      }}
                    >
                      <div className="flex min-w-0 items-center gap-2.5">
                        <span
                          className="flex h-6 w-6 shrink-0 items-center justify-center rounded-lg font-mono text-[11px] font-bold"
                          style={{
                            backgroundColor: isCurrent
                              ? "var(--accent)"
                              : "var(--bg-subtle)",
                            color: isCurrent ? "#ffffff" : "var(--text-muted)",
                          }}
                        >
                          {isCurrent && isPlaying ? (
                            <Pause className="h-3 w-3 fill-current" />
                          ) : (
                            idx + 1
                          )}
                        </span>
                        <div className="min-w-0">
                          <p className="truncate text-xs font-bold">{item.title}</p>
                          <p
                            className="font-mono text-[10px]"
                            style={{ color: "var(--text-faint)" }}
                          >
                            {item.sizeLabel}
                            {isCurrent ? " · Sedang dipilih" : ""}
                          </p>
                        </div>
                      </div>

                      <div className="flex shrink-0 items-center gap-1">
                        <button
                          type="button"
                          disabled={isExporting}
                          onClick={(e) => {
                            e.stopPropagation();
                            void handleDownloadSingle(item);
                          }}
                          title={`Unduh "${item.title}" dengan efek (${exportFormat.toUpperCase()})`}
                          className="flex h-7 w-7 items-center justify-center rounded-lg opacity-70 transition hover:opacity-100 disabled:opacity-35"
                          style={{ color: "var(--text-muted)" }}
                        >
                          {exportingItemId === item.id ? (
                            <Loader2 className="h-3.5 w-3.5 animate-spin" style={{ color: "var(--accent)" }} />
                          ) : (
                            <Download className="h-3.5 w-3.5" />
                          )}
                        </button>
                        <button
                          type="button"
                          disabled={bulkProgress !== null}
                          onClick={(e) => {
                            e.stopPropagation();
                            handleRemoveTrack(idx);
                          }}
                          title="Hapus dari antrean"
                          className="btn-danger-icon flex h-7 w-7 items-center justify-center rounded-lg border border-transparent opacity-70 disabled:opacity-30"
                        >
                          <X className="h-3.5 w-3.5" />
                        </button>
                      </div>
                    </div>
                  );
                })}
              </div>
            )}

            {/* Queue Export Controls (Format MP3/WAV + Bulk ZIP directly inside Antrean Playlist) */}
            {queue.length > 0 && (
              <div
                className="space-y-2.5 border-t pt-3.5"
                style={{ borderColor: "var(--border-subtle)" }}
              >
                <div className="flex flex-wrap items-center justify-between gap-2">
                  <div className="flex items-center gap-2">
                    <span
                      className="font-mono text-[10px] font-bold uppercase tracking-wider"
                      style={{ color: "var(--text-faint)" }}
                    >
                      Format
                    </span>
                    <div
                      className="inline-flex rounded-lg border p-0.5"
                      style={{
                        backgroundColor: "var(--bg-subtle)",
                        borderColor: "var(--border-subtle)",
                      }}
                    >
                      {(
                        [
                          { id: "mp3" as const, label: "MP3", hint: "192 kbps · Ringan untuk HP" },
                          { id: "wav" as const, label: "WAV", hint: "Lossless 16-bit · Kualitas penuh" },
                        ]
                      ).map((fmt) => (
                        <button
                          key={fmt.id}
                          type="button"
                          disabled={isExporting}
                          onClick={() => setExportFormat(fmt.id)}
                          title={fmt.hint}
                          className="rounded-md px-2.5 py-1 font-mono text-[11px] font-bold transition disabled:opacity-50"
                          style={{
                            backgroundColor:
                              exportFormat === fmt.id ? "var(--bg-panel)" : "transparent",
                            color:
                              exportFormat === fmt.id ? "var(--text-main)" : "var(--text-muted)",
                            boxShadow:
                              exportFormat === fmt.id ? "0 1px 2px rgba(0,0,0,0.08)" : "none",
                          }}
                        >
                          {fmt.label}
                        </button>
                      ))}
                    </div>
                  </div>

                  <button
                    type="button"
                    disabled={isExporting}
                    onClick={() => void handleDownloadBulkZip()}
                    title={`Unduh seluruh ${queue.length} lagu sekaligus dengan efek aktif (${exportFormat.toUpperCase()})`}
                    className="inline-flex items-center gap-1.5 rounded-xl px-3 py-1.5 text-xs font-bold transition hover:opacity-90 disabled:opacity-40"
                    style={{
                      backgroundColor: "var(--ink-bg)",
                      color: "var(--ink-fg)",
                    }}
                  >
                    {bulkProgress ? (
                      <Loader2 className="h-3.5 w-3.5 animate-spin" />
                    ) : (
                      <Archive className="h-3.5 w-3.5" />
                    )}
                    <span>
                      {bulkProgress
                        ? `${bulkProgress.current}/${bulkProgress.total}`
                        : queue.length > 1
                        ? `Unduh Semua (.zip · ${exportFormat.toUpperCase()})`
                        : `Unduh (${exportFormat.toUpperCase()})`}
                    </span>
                  </button>
                </div>

                {bulkProgress && (
                  <div
                    className="space-y-1.5 rounded-2xl border px-3.5 py-2.5"
                    style={{
                      backgroundColor: "var(--accent-soft)",
                      borderColor: "var(--accent)",
                    }}
                  >
                    <div className="flex items-center justify-between gap-2 text-[11px] font-bold">
                      <span className="flex min-w-0 items-center gap-1.5">
                        <Loader2 className="h-3.5 w-3.5 shrink-0 animate-spin" style={{ color: "var(--accent)" }} />
                        <span className="truncate">
                          Merender {bulkProgress.current}/{bulkProgress.total} ({exportFormat.toUpperCase()}):{" "}
                          {bulkProgress.title}
                          {bulkProgress.detail ? ` — ${bulkProgress.detail}` : ""}
                        </span>
                      </span>
                      <button
                        type="button"
                        onClick={() => {
                          bulkCancelRef.current = true;
                        }}
                        className="shrink-0 rounded-md border px-2 py-0.5 text-[10px] font-bold"
                        style={{
                          backgroundColor: "var(--bg-panel)",
                          borderColor: "var(--border-strong)",
                          color: "var(--text-main)",
                        }}
                      >
                        Batal
                      </button>
                    </div>
                    <div
                      className="h-1.5 w-full overflow-hidden rounded-full"
                      style={{ backgroundColor: "var(--bg-panel)" }}
                    >
                      <div
                        className="h-full rounded-full transition-[width] duration-200"
                        style={{
                          width: `${Math.round((bulkProgress.current / bulkProgress.total) * 100)}%`,
                          backgroundColor: "var(--accent)",
                        }}
                      />
                    </div>
                  </div>
                )}

                {exportFormat === "wav" && queue.length >= 6 && !bulkProgress && (
                  <p className="text-[11px]" style={{ color: "var(--text-faint)" }}>
                    Catatan: WAV lossless berukuran sekitar 35–45 MB per lagu. Pilih MP3 jika ingin ukuran .zip ringan untuk HP.
                  </p>
                )}
                {fx.preservesPitch && Math.abs(fx.speed - 1) > 0.01 && !bulkProgress && (
                  <p className="text-[11px]" style={{ color: "var(--text-faint)" }}>
                    Catatan ekspor: saat disimpan ke file, perubahan tempo mengikuti nada alami (gaya Slowed / Nightcore).
                  </p>
                )}
              </div>
            )}

            <p
              className="border-t pt-3 text-[11px] leading-relaxed"
              style={{
                borderColor: "var(--border-subtle)",
                color: "var(--text-faint)",
              }}
            >
              {queue.length > 0 && cacheSummary && cacheSummary.cachedCount > 0 && cacheSummary.expiresAt ? (
                <>
                  Tersimpan sementara di perangkat (
                  <strong style={{ color: "var(--text-muted)" }}>
                    {cacheSummary.cachedCount}
                    {cacheSummary.hitLimit ? ` dari ${queue.length}` : ""} lagu
                  </strong>
                  {cacheSummary.hitLimit ? `, batas aman ${cacheSummary.maxMb} MB` : ""}) · hangus
                  otomatis dalam ~
                  {Math.max(1, Math.ceil((cacheSummary.expiresAt - Date.now()) / (60 * 60 * 1000)))}{" "}
                  jam.
                </>
              ) : (
                <>
                  Privasi penuh: lagu diputar lokal tanpa diunggah ke server. Antrean sementara
                  disimpan aman di perangkat (maks. 60 MB HP / 150 MB Laptop) dan hangus otomatis
                  dalam 24 jam.
                </>
              )}
            </p>
          </section>
        </div>

        {/* Compact Desktop Companion Extension Banner (hidden on mobile screens) */}
        <section
          className="hidden items-center justify-between gap-4 rounded-2xl border px-4 py-3 sm:flex"
          style={{
            backgroundColor: "var(--bg-panel)",
            borderColor: "var(--border-subtle)",
          }}
        >
          <div className="flex min-w-0 items-center gap-3">
            <div
              className="flex h-9 w-9 shrink-0 items-center justify-center rounded-xl"
              style={{
                backgroundColor: "var(--accent-soft)",
                color: "var(--accent-text)",
              }}
            >
              <Puzzle className="h-4 w-4" />
            </div>
            <div className="min-w-0">
              <p className="text-xs font-extrabold">
                UraiNada FX untuk YouTube, YouTube Music &amp; Spotify Web
              </p>
              <p className="text-[11px]" style={{ color: "var(--text-muted)" }}>
                Pasang ekstensi Chrome / Brave / Edge gratis (100% lokal) untuk pakai Slowed + Reverb, Bass Boost, Konser &amp; EQ langsung di tab musikmu.
              </p>
            </div>
          </div>
          <div className="flex shrink-0 items-center gap-2">
            <a
              href="/downloads/UraiNada-FX-v1.1.1.zip"
              download="UraiNada-FX-v1.1.1.zip"
              className="inline-flex items-center gap-1.5 rounded-xl px-3 py-1.5 text-xs font-bold text-white transition hover:opacity-90"
              style={{ backgroundColor: "var(--accent)" }}
            >
              <Download className="h-3.5 w-3.5" />
              <span>Unduh Ekstensi (.zip)</span>
            </a>
            <a
              href="https://github.com/BenedichtusRW/urainada/tree/main/extension"
              target="_blank"
              rel="noopener noreferrer"
              className="inline-flex items-center rounded-xl border px-3 py-1.5 text-xs font-bold transition hover:opacity-85"
              style={{
                backgroundColor: "var(--bg-subtle)",
                borderColor: "var(--border-subtle)",
                color: "var(--text-main)",
              }}
            >
              Cara Pasang
            </a>
          </div>
        </section>

        <SupportFooter />
      </main>
    );
  }
);

export default PlaylistEffectsPlayer;
