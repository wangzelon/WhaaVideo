import { ref } from "vue";
import type { DirectoryChoice, LibraryFile, SourceItem } from "./types";

export type Screen =
  | { key: number; name: "settings" }
  | { key: number; name: "sources" }
  | { key: number; name: "source-editor"; source: SourceItem | null }
  | { key: number; name: "accounts" }
  | {
      key: number;
      name: "picker";
      title: string;
      excludedIds: string[];
      allowRoot: boolean;
      resolve: (value: DirectoryChoice | null) => void;
    }
  | { key: number; name: "image" | "text" | "html" | "office" | "video"; file: LibraryFile };

export type ScreenInput =
  | { name: "settings" }
  | { name: "sources" }
  | { name: "source-editor"; source: SourceItem | null }
  | { name: "accounts" }
  | {
      name: "picker";
      title: string;
      excludedIds: string[];
      allowRoot: boolean;
      resolve: (value: DirectoryChoice | null) => void;
    }
  | { name: "image" | "text" | "html" | "office" | "video"; file: LibraryFile };

let sequence = 1;
export const stack = ref<Screen[]>([]);

let backGuard: (() => boolean) | null = null;
let pickerResult: DirectoryChoice | null | undefined;
let skippingHistory = false;

export function setBackGuard(guard: (() => boolean) | null): void {
  backGuard = guard;
}

function popInternal(): void {
  const top = stack.value[stack.value.length - 1];
  if (!top) return;
  if (top.name === "picker") {
    top.resolve(pickerResult === undefined ? null : pickerResult);
    pickerResult = undefined;
  }
  stack.value = stack.value.slice(0, -1);
}

export function push(screen: ScreenInput): void {
  stack.value = [...stack.value, { ...screen, key: sequence++ } as Screen];
  history.pushState({ whaa: sequence }, "");
}

export function requestBack(): void {
  history.back();
}

export function popAll(): void {
  const depth = stack.value.length;
  for (const screen of stack.value) {
    if (screen.name === "picker") screen.resolve(null);
  }
  stack.value = [];
  backGuard = null;
  if (depth > 0) {
    skippingHistory = true;
    history.go(-depth);
  }
}

export function pickDirectory(options: {
  title: string;
  excludedIds?: string[];
  allowRoot?: boolean;
}): Promise<DirectoryChoice | null> {
  return new Promise((resolve) => {
    push({
      name: "picker",
      title: options.title,
      excludedIds: options.excludedIds ?? [],
      allowRoot: options.allowRoot ?? true,
      resolve,
    });
  });
}

export function finishPicker(value: DirectoryChoice | null): void {
  const top = stack.value[stack.value.length - 1];
  if (top?.name !== "picker") return;
  pickerResult = value;
  history.back();
}

export const snack = ref("");
let snackTimer = 0;

export function openLibraryFile(file: LibraryFile): void {
  if (file.image) {
    push({ name: "image", file });
    return;
  }
  if (file.text) {
    push({ name: "text", file });
    return;
  }
  if (file.html) {
    push({ name: "html", file });
    return;
  }
  if (file.previewable) {
    push({ name: "office", file });
    return;
  }
  if (file.watchable) {
    push({ name: "video", file });
    return;
  }
  notify(`“${file.name}”暂不能打开`);
}

export function notify(message: string): void {
  snack.value = message;
  window.clearTimeout(snackTimer);
  snackTimer = window.setTimeout(() => {
    if (snack.value === message) snack.value = "";
  }, 3200);
}

window.addEventListener("popstate", () => {
  if (skippingHistory) {
    skippingHistory = false;
    return;
  }
  if (backGuard?.()) return;
  if (stack.value.length) popInternal();
});
