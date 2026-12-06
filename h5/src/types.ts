export interface LibraryFile {
  id: string;
  name: string;
  previewable: boolean;
  image: boolean;
  text: boolean;
  html: boolean;
  watchable: boolean;
  tags: string[];
  videoStatus: string | null;
  transcodeError: string | null;
}

export interface LibraryDirectory {
  id: string;
  name: string;
}

export interface DirectoryChoice {
  id: string;
  name: string;
}

export const rootDirectory: DirectoryChoice = { id: "root", name: "根目录" };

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
}

export interface AccountItem {
  id: string;
  loginName: string;
  kind: string;
  enabled: boolean;
}

function record(value: unknown): Record<string, unknown> {
  return value && typeof value === "object" ? (value as Record<string, unknown>) : {};
}

export function asRecords(value: unknown): Record<string, unknown>[] {
  if (!Array.isArray(value)) return [];
  return value.map(record);
}

export function asFile(value: unknown): LibraryFile {
  const json = record(value);
  const tags = Array.isArray(json.tags) ? json.tags.map((tag) => String(tag)) : [];
  return {
    id: String(json.id ?? ""),
    name: String(json.name ?? ""),
    previewable: json.previewable === true,
    image: json.image === true,
    text: json.text === true,
    html: json.html === true,
    watchable: json.watchable === true,
    tags,
    videoStatus: json.videoStatus == null ? null : String(json.videoStatus),
    transcodeError: json.transcodeError == null ? null : String(json.transcodeError),
  };
}

export function asDirectory(value: unknown): LibraryDirectory {
  const json = record(value);
  return { id: String(json.id ?? ""), name: String(json.name ?? "") };
}

export function asSource(value: unknown): SourceItem {
  const json = record(value);
  return {
    id: String(json.id ?? ""),
    name: String(json.name ?? ""),
    directoryId: String(json.directoryId ?? ""),
    directoryName: String(json.directoryName ?? ""),
    sourceText: String(json.sourceText ?? ""),
    page: json.page === true,
    kind: json.kind === "ARTICLE" ? "ARTICLE" : "VIDEO",
    documentFormat: json.documentFormat === "pdf" ? "pdf" : "docx",
    cycleMinutes: Number(json.cycleMinutes ?? 0) || 0,
    nextRunAt: String(json.nextRunAt ?? ""),
    lastStartedAt: String(json.lastStartedAt ?? ""),
    lastFinishedAt: String(json.lastFinishedAt ?? ""),
    lastImportedCount: Number(json.lastImportedCount ?? 0) || 0,
    lastError: String(json.lastError ?? ""),
    running: json.running === true,
  };
}

export function asAccount(value: unknown): AccountItem {
  const json = record(value);
  return {
    id: String(json.id ?? ""),
    loginName: String(json.loginName ?? ""),
    kind: String(json.kind ?? "ORDINARY"),
    enabled: json.enabled === true,
  };
}
