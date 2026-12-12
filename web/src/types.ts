export interface DirectoryItem {
  id: string;
  name: string;
}

export interface LibraryFile {
  id: string;
  name: string;
  ingestedAt: string;
  directoryId: string;
  directoryName: string;
  directoryPath: string;
  previewable: boolean;
  image: boolean;
  text: boolean;
  html: boolean;
  watchable: boolean;
  videoStatus: "PENDING" | "READY" | "FAILED" | null;
  transcodeError?: string | null;
  tags: string[];
}

export interface Level {
  name?: string;
  files: LibraryFile[];
  directories: DirectoryItem[];
  total?: number;
  page?: number;
  size?: number;
}

export interface OnlyOfficeConfigResponse {
  apiScriptUrl: string;
  config: Record<string, unknown>;
}

export interface OnlyOfficeInstance {
  destroyEditor(): void;
}

export interface SourceDownloadProgress {
  index: number;
  totalCount: number;
  phase: string;
  currentAddress: string;
  percent: number | null;
  speed: string;
  eta: string;
  message: string;
}

export interface SourceProgress {
  phase: string;
  doneCount: number;
  totalCount: number;
  currentAddress: string;
  percent: number | null;
  speed: string;
  eta: string;
  message: string;
  downloads?: SourceDownloadProgress[];
}

export interface SourceItem {
  id: string;
  name: string;
  directoryId: string;
  directoryName: string;
  sourceText: string;
  page: boolean;
  kind: "VIDEO" | "ARTICLE";
  documentFormat: string;
  cycleMinutes: number;
  nextRunAt: string;
  lastStartedAt: string;
  lastFinishedAt: string;
  lastImportedCount: number;
  lastError: string;
  running: boolean;
  progress?: SourceProgress | null;
}

export interface AccountItem {
  id: string;
  loginName: string;
  kind: "ORDINARY" | "ADMINISTRATOR";
  enabled: boolean;
}

export type Section = "directories" | "files" | "accounts" | "sources";

export interface DirectoryChoice {
  id: string;
  name: string;
}
