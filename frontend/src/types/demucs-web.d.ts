declare module "demucs-web" {
  export const CONSTANTS: {
    SAMPLE_RATE: number;
    FFT_SIZE: number;
    HOP_SIZE: number;
    TRAINING_SAMPLES: number;
    MODEL_SPEC_BINS: number;
    MODEL_SPEC_FRAMES: number;
    SEGMENT_OVERLAP: number;
    TRACKS: readonly ["drums", "bass", "other", "vocals"];
    DEFAULT_MODEL_URL: string;
  };

  export interface DemucsProgressEvent {
    progress: number;
    currentSegment: number;
    totalSegments: number;
  }

  export interface DemucsStereoOutput {
    left: Float32Array;
    right: Float32Array;
  }

  export interface DemucsSeparationResult {
    drums: DemucsStereoOutput;
    bass: DemucsStereoOutput;
    other: DemucsStereoOutput;
    vocals: DemucsStereoOutput;
  }

  export interface DemucsProcessorOptions {
    ort: unknown;
    modelPath?: string;
    sessionOptions?: Record<string, unknown>;
    onProgress?: (event: DemucsProgressEvent) => void;
    onLog?: (phase: string, msg: string) => void;
    onDownloadProgress?: (loaded: number, total: number) => void;
  }

  export class DemucsProcessor {
    constructor(options?: DemucsProcessorOptions);
    loadModel(modelPathOrBuffer?: string | ArrayBuffer): Promise<unknown>;
    separate(leftChannel: Float32Array, rightChannel: Float32Array): Promise<DemucsSeparationResult>;
  }
}
