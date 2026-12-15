export type SaveFileKind = "mp3" | "wav" | "zip";

interface FilePickerAcceptType {
  description?: string;
  accept: Record<string, string[]>;
}

interface WritableFileStreamLike {
  write: (data: Blob) => Promise<void>;
  close: () => Promise<void>;
}

interface FileSystemFileHandleLike {
  name?: string;
  createWritable: () => Promise<WritableFileStreamLike>;
}

interface SaveFilePickerWindow extends Window {
  showSaveFilePicker?: (options?: {
    suggestedName?: string;
    types?: FilePickerAcceptType[];
  }) => Promise<FileSystemFileHandleLike>;
}

export interface SaveTargetResult {
  cancelled: boolean;
  handle: FileSystemFileHandleLike | null;
  finalName: string;
}

const FILE_TYPE_CONFIG: Record<SaveFileKind, FilePickerAcceptType> = {
  mp3: {
    description: "Audio MP3",
    accept: { "audio/mpeg": [".mp3"] },
  },
  wav: {
    description: "Audio WAV (Lossless)",
    accept: { "audio/wav": [".wav"] },
  },
  zip: {
    description: "Arsip Playlist ZIP",
    accept: { "application/zip": [".zip"] },
  },
};

function isMobileUserAgent(): boolean {
  if (typeof navigator === "undefined") return false;
  return /Android|iPhone|iPad|iPod|Mobile/i.test(navigator.userAgent || "");
}

export function triggerClassicBlobDownload(blob: Blob, filename: string): void {
  const url = URL.createObjectURL(blob);
  const a = document.createElement("a");
  a.href = url;
  a.download = filename;
  document.body.appendChild(a);
  a.click();
  a.remove();
  setTimeout(() => URL.revokeObjectURL(url), 3000);
}

/**
 * Prompts the user to pick the destination folder & filename IMMEDIATELY on click
 * (when supported on desktop Chromium/Brave/Edge via File System Access API),
 * before heavy audio rendering begins. Falls back cleanly on mobile/Firefox/Safari.
 */
export async function pickSaveTargetFirst(
  suggestedName: string,
  kind: SaveFileKind
): Promise<SaveTargetResult> {
  if (typeof window === "undefined" || isMobileUserAgent()) {
    return { cancelled: false, handle: null, finalName: suggestedName };
  }

  const picker = (window as SaveFilePickerWindow).showSaveFilePicker;
  if (typeof picker !== "function") {
    return { cancelled: false, handle: null, finalName: suggestedName };
  }

  try {
    const handle = await picker({
      suggestedName,
      types: [FILE_TYPE_CONFIG[kind]],
    });
    return {
      cancelled: false,
      handle,
      finalName: handle?.name || suggestedName,
    };
  } catch (err) {
    const domErr = err as { name?: string };
    if (domErr?.name === "AbortError") {
      return { cancelled: true, handle: null, finalName: suggestedName };
    }
    // SecurityError / NotAllowedError / unsupported environment: fall back silently
    return { cancelled: false, handle: null, finalName: suggestedName };
  }
}

/**
 * Writes the rendered Blob directly to the pre-selected FileSystemFileHandle
 * (zero second Save dialog!), or triggers classic download if no handle was acquired.
 */
export async function commitSavedBlob(
  target: SaveTargetResult,
  blob: Blob
): Promise<string> {
  if (target.handle) {
    try {
      const writable = await target.handle.createWritable();
      await writable.write(blob);
      await writable.close();
      return target.finalName;
    } catch {
      // Fallback so rendered audio is never lost if OS write fails
      triggerClassicBlobDownload(blob, target.finalName);
      return target.finalName;
    }
  }

  triggerClassicBlobDownload(blob, target.finalName);
  return target.finalName;
}
