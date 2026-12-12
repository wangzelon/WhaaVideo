<script setup lang="ts">
import { computed, onMounted, ref, watch } from "vue";
import AppBar from "../components/AppBar.vue";
import Dialog from "../components/Dialog.vue";
import Icon from "../components/Icon.vue";
import PullRefresh from "../components/PullRefresh.vue";
import Sheet from "../components/Sheet.vue";
import { notify, openLibraryFile, pickDirectory } from "../nav";
import {
  administrator,
  api,
  ApiError,
  expireSession,
  failureMessage,
  homeNonce,
  isExpired,
  libraryNonce,
} from "../session";
import { asDirectory, asFile, asRecords, type LibraryDirectory, type LibraryFile } from "../types";

interface Level {
  title: string;
  directoryId: string | null;
  files: LibraryFile[];
  directories: LibraryDirectory[];
  fileTotal: number;
  filePage: number;
  fileSize: number;
}

const levels = ref<Level[]>([]);
const error = ref("");
const loading = ref(false);
const loadingMore = ref(false);
const working = ref(false);
const bootFailed = ref(false);
const level = computed(() => levels.value[levels.value.length - 1] ?? null);

const sheet = ref<{ title: string; items: { id: string; label: string; icon: string }[] } | null>(null);
let sheetPick: ((id: string) => void) | null = null;

const promptOpen = ref(false);
const promptTitle = ref("");
const promptLabel = ref("");
const promptValue = ref("");
const promptConfirm = ref("确定");
let promptResolve: ((value: string | null) => void) | null = null;

const confirmOpen = ref(false);
const confirmTitle = ref("");
const confirmMessage = ref("");
const confirmLabel = ref("删除");
let confirmResolve: ((value: boolean) => void) | null = null;

function askText(title: string, label: string, initial = "", confirm = "确定"): Promise<string | null> {
  promptTitle.value = title;
  promptLabel.value = label;
  promptValue.value = initial;
  promptConfirm.value = confirm;
  promptOpen.value = true;
  return new Promise((resolve) => {
    promptResolve = resolve;
  });
}

function closePrompt(value: string | null): void {
  promptOpen.value = false;
  promptResolve?.(value);
  promptResolve = null;
}

function askConfirm(title: string, message: string, confirm = "删除"): Promise<boolean> {
  confirmTitle.value = title;
  confirmMessage.value = message;
  confirmLabel.value = confirm;
  confirmOpen.value = true;
  return new Promise((resolve) => {
    confirmResolve = resolve;
  });
}

function closeConfirm(value: boolean): void {
  confirmOpen.value = false;
  confirmResolve?.(value);
  confirmResolve = null;
}

function openSheet(
  title: string,
  items: { id: string; label: string; icon: string }[],
): Promise<string | null> {
  sheet.value = { title, items };
  return new Promise((resolve) => {
    sheetPick = (id) => {
      sheet.value = null;
      sheetPick = null;
      resolve(id);
    };
  });
}

function closeSheet(): void {
  sheet.value = null;
  sheetPick?.("");
  sheetPick = null;
}

function chooseSheet(id: string): void {
  const pick = sheetPick;
  sheet.value = null;
  sheetPick = null;
  pick?.(id);
}

async function guard<T>(action: () => Promise<T>, failure: string, conflict?: string): Promise<T | null> {
  try {
    return await action();
  } catch (caught) {
    if (isExpired(caught)) {
      await expireSession();
      return null;
    }
    if (caught instanceof ApiError && caught.status === 409 && conflict) error.value = conflict;
    else error.value = caught instanceof ApiError ? failure : failureMessage(caught);
    return null;
  }
}

function readLevel(data: Record<string, unknown>, title: string, directoryId: string | null): Level {
  const files = asRecords(data.files).map(asFile);
  return {
    title: String(data.name ?? title),
    directoryId,
    files,
    directories: asRecords(data.directories).map(asDirectory),
    fileTotal: Number(data.total ?? files.length) || 0,
    filePage: Number(data.page ?? 0) || 0,
    fileSize: Number(data.size ?? 50) || 50,
  };
}

async function loadMoreFiles(): Promise<void> {
  const current = level.value;
  if (!current?.directoryId || loadingMore.value || current.files.length >= current.fileTotal) return;
  loadingMore.value = true;
  const data = await guard(
    () => api.get(`/directories/${current.directoryId}?page=${current.filePage + 1}&size=${current.fileSize}`),
    "这一层没有加载完",
  );
  loadingMore.value = false;
  if (!data || level.value?.directoryId !== current.directoryId) return;
  const next = [...levels.value];
  const more = readLevel(data, current.title, current.directoryId);
  next[next.length - 1] = {
    ...current,
    files: [...current.files, ...more.files],
    fileTotal: more.fileTotal,
    filePage: more.filePage,
    fileSize: more.fileSize,
  };
  levels.value = next;
}

async function refresh(): Promise<void> {
  const current = level.value;
  if (!current || current.directoryId == null) {
    await loadRoot();
    return;
  }
  const data = await guard(
    () => api.get(`/directories/${current.directoryId}`),
    "这一层没有刷新",
  );
  if (!data) return;
  const next = [...levels.value];
  next[next.length - 1] = readLevel(data, current.title, current.directoryId);
  levels.value = next;
}

async function loadRoot(): Promise<void> {
  loading.value = true;
  error.value = "";
  bootFailed.value = false;
  const data = await guard(() => api.get("/directories/root"), "资源库没有加载");
  loading.value = false;
  if (!data) {
    bootFailed.value = levels.value.length === 0;
    return;
  }
  levels.value = [readLevel(data, "资源库", null)];
  bootFailed.value = false;
}

async function openDirectory(directory: LibraryDirectory): Promise<void> {
  loading.value = true;
  error.value = "";
  const data = await guard(() => api.get(`/directories/${directory.id}`), "目录没有打开");
  if (data) levels.value = [...levels.value, readLevel(data, directory.name, directory.id)];
  loading.value = false;
}

function goBack(): void {
  if (levels.value.length <= 1) return;
  levels.value = levels.value.slice(0, -1);
}

async function uploadHere(file: File): Promise<void> {
  working.value = true;
  error.value = "";
  notify(`“${file.name}”正在后台上传，可切换到其他应用`);
  try {
    const directoryId = level.value?.directoryId;
    const fields: Record<string, string> = {};
    if (directoryId) fields.directoryId = directoryId;
    await api.upload("/files", file, fields);
    notify(`“${file.name}”已入库`);
    homeNonce.value++;
    await refresh();
  } catch (caught) {
    if (isExpired(caught)) {
      await expireSession();
      return;
    }
    error.value = failureMessage(caught);
  } finally {
    working.value = false;
  }
}

function onUploadInput(event: Event): void {
  const input = event.target as HTMLInputElement;
  const file = input.files?.[0];
  input.value = "";
  if (file) void uploadHere(file);
}

async function createDirectory(): Promise<void> {
  const name = await askText("新建目录", "目录名称");
  if (!name?.trim()) return;
  const parentId = level.value?.directoryId;
  await guard(
    () =>
      api.post("/directories", {
        name: name.trim(),
        ...(parentId ? { parentId } : {}),
      }),
    "目录没有建成",
    "同一层已经有这个目录",
  );
  await refresh();
}

async function renameLevel(): Promise<void> {
  const current = level.value;
  if (!current?.directoryId) return;
  const name = await askText("重命名目录", "新名称", current.title);
  if (!name?.trim()) return;
  await guard(
    () => api.patch(`/directories/${current.directoryId}`, { name: name.trim() }),
    "目录没有改名",
    "同一层已经有这个目录",
  );
  await refresh();
}

async function deleteLevel(): Promise<void> {
  const current = level.value;
  if (!current?.directoryId) return;
  const confirmed = await askConfirm(`删除目录“${current.title}”？`, "其中的下级目录和文件会一起删除。");
  if (!confirmed) return;
  working.value = true;
  error.value = "";
  try {
    await api.delete(`/directories/${current.directoryId}`);
    if (levels.value.length > 1) {
      levels.value = levels.value.slice(0, -1);
      await refresh();
    } else {
      await loadRoot();
    }
  } catch (caught) {
    if (isExpired(caught)) {
      await expireSession();
      return;
    }
    error.value =
      caught instanceof ApiError && caught.status === 409 ? "这个目录被来源指向，不能删除" : "目录没有删除";
  } finally {
    working.value = false;
  }
}

async function openTools(): Promise<void> {
  const inside = level.value?.directoryId != null;
  const action = await openSheet("目录维护", [
    { id: "upload", label: inside ? "上传到这个目录" : "放进根目录", icon: "upload_file" },
    { id: "create", label: "新建目录", icon: "create_folder" },
    ...(inside
      ? [
          { id: "rename", label: "重命名当前目录", icon: "edit" },
          { id: "delete", label: "删除当前目录", icon: "delete" },
        ]
      : []),
  ]);
  if (action === "upload") document.getElementById("library-upload")?.click();
  if (action === "create") await createDirectory();
  if (action === "rename") await renameLevel();
  if (action === "delete") await deleteLevel();
}

async function directoryMenu(directory: LibraryDirectory): Promise<void> {
  const action = await openSheet(directory.name, [
    { id: "rename", label: "改名", icon: "edit" },
    { id: "move", label: "移动", icon: "folder_outline" },
    { id: "delete", label: "删除", icon: "delete" },
  ]);
  if (action === "rename") {
    const name = await askText("重命名目录", "新名称", directory.name);
    if (!name?.trim()) return;
    await guard(
      () => api.patch(`/directories/${directory.id}`, { name: name.trim() }),
      "目录没有改名",
      "同一层已经有这个目录",
    );
    await refresh();
  }
  if (action === "move") {
    const chosen = await pickDirectory({
      title: `把“${directory.name}”移到`,
      excludedIds: [directory.id],
    });
    if (!chosen) return;
    await guard(
      () => api.patch(`/directories/${directory.id}`, { parentId: chosen.id }),
      "目录没有移动",
      "不能把目录移进它自己的下级",
    );
    await refresh();
  }
  if (action === "delete") {
    const confirmed = await askConfirm(`删除目录“${directory.name}”？`, "其中的下级目录和文件会一起删除。");
    if (!confirmed) return;
    await guard(() => api.delete(`/directories/${directory.id}`), "目录没有删除", "这个目录被来源指向，不能删除");
    await refresh();
  }
}

function fileDetails(file: LibraryFile): string {
  const status = file.videoStatus === "PENDING" ? "转码中" : file.videoStatus === "FAILED" ? "转码失败" : "";
  return [
    file.tags.length ? file.tags.join(" · ") : "",
    status,
    administrator.value && file.transcodeError ? file.transcodeError : "",
  ]
    .filter(Boolean)
    .join("  |  ");
}

async function fileMenu(file: LibraryFile): Promise<void> {
  const action = await openSheet(file.name, [
    { id: "tags", label: "写标签", icon: "edit" },
    { id: "rename", label: "改名", icon: "edit" },
    { id: "move", label: "移动", icon: "folder_outline" },
    { id: "download", label: "下载原件", icon: "cloud_download" },
    { id: "delete", label: "删除", icon: "delete" },
  ]);
  if (action === "tags") {
    const raw = await askText(`给“${file.name}”写标签`, "标签（用空格或逗号分开）", file.tags.join(" "), "写下");
    if (raw == null) return;
    const tags = raw
      .split(/[\s,，]+/)
      .map((word) => word.trim())
      .filter(Boolean);
    const saved = await guard(() => api.put(`/files/${file.id}/tags`, { tags }), "标签没有写上");
    if (!saved) return;
    const nextFile = asFile(saved);
    const current = level.value;
    if (!current) return;
    const next = [...levels.value];
    next[next.length - 1] = {
      ...current,
      files: current.files.map((item) => (item.id === nextFile.id ? nextFile : item)),
    };
    levels.value = next;
  }
  if (action === "rename") {
    const name = await askText("重命名文件", "新名称", file.name);
    if (!name?.trim()) return;
    await guard(() => api.patch(`/files/${file.id}`, { name: name.trim() }), "文件没有改名");
    await refresh();
  }
  if (action === "move") {
    const chosen = await pickDirectory({ title: `把“${file.name}”移到` });
    if (!chosen) return;
    await guard(() => api.patch(`/files/${file.id}`, { directoryId: chosen.id }), "文件没有移动");
    await refresh();
  }
  if (action === "download") {
    working.value = true;
    error.value = "";
    try {
      await api.download(`/files/${file.id}/original`, file.name);
      notify(`已下载到${file.name}`);
    } catch (caught) {
      if (isExpired(caught)) {
        await expireSession();
        return;
      }
      error.value = caught instanceof ApiError ? "原件没有下载" : failureMessage(caught);
    } finally {
      working.value = false;
    }
  }
  if (action === "delete") {
    const confirmed = await askConfirm(`删除“${file.name}”？`, "原件和已经生成的可观看版本会一起去掉。");
    if (!confirmed) return;
    await guard(() => api.delete(`/files/${file.id}`), "文件没有删除");
    await refresh();
  }
}

watch(libraryNonce, () => {
  if (levels.value.length) void refresh();
});

onMounted(() => void loadRoot());
</script>

<template>
  <section class="tab-page">
    <AppBar :title="level?.title ?? '资源库'" :back="levels.length > 1" @back="goBack">
      <button
        v-if="administrator"
        class="icon-btn"
        type="button"
        aria-label="目录维护"
        :disabled="working"
        @click="openTools"
      >
        <span v-if="working" class="spinner tiny" />
        <Icon v-else name="create_folder" />
      </button>
    </AppBar>
    <input id="library-upload" class="hidden-input" type="file" @change="onUploadInput" />
    <div v-if="bootFailed && !level" class="center fill">
      <p>{{ error || "资源库没有加载" }}</p>
      <button class="btn filled" type="button" @click="refresh">重试</button>
    </div>
    <div v-else-if="loading && !level" class="center fill"><span class="spinner" /></div>
    <PullRefresh v-else :refreshing="loading" @refresh="refresh">
      <div v-if="error" class="banner">
        <Icon name="error_outline" />
        <span>{{ error }}</span>
        <button class="icon-btn" type="button" aria-label="收起" @click="error = ''"><Icon name="close" /></button>
      </div>
      <p v-if="level && level.directoryId == null && level.directories.length === 0" class="empty">这一层没有目录</p>
      <p v-else-if="level && level.directoryId != null && level.directories.length === 0 && level.files.length === 0" class="empty">
        这一层是空的
      </p>
      <template v-if="level">
        <div v-for="directory in level.directories" :key="directory.id" class="tile-row">
          <button class="tile" type="button" @click="openDirectory(directory)">
            <Icon name="folder_outline" />
            <span class="grow"><span class="title">{{ directory.name }}</span></span>
            <Icon v-if="!administrator" name="chevron_right" />
          </button>
          <button
            v-if="administrator"
            class="icon-btn"
            type="button"
            aria-label="目录操作"
            @click="directoryMenu(directory)"
          >
            <Icon name="more_vert" />
          </button>
        </div>
        <template v-if="level.directoryId != null">
          <div v-for="file in level.files" :key="file.id" class="tile-row">
          <button class="tile" type="button" @click="openLibraryFile(file)">
            <Icon :name="file.watchable ? 'video_file' : 'file'" />
            <span class="grow">
              <span class="title">{{ file.name }}</span>
              <span v-if="fileDetails(file)" class="sub">{{ fileDetails(file) }}</span>
            </span>
          </button>
          <button
            v-if="file.previewable || file.image || file.text || file.html"
            class="icon-btn"
            type="button"
            aria-label="预览"
            @click="openLibraryFile(file)"
          >
            <Icon name="visibility" />
          </button>
          <button
            v-if="file.watchable"
            class="icon-btn"
            type="button"
            aria-label="播放"
            @click="openLibraryFile(file)"
          >
            <Icon name="play_circle" />
          </button>
          <button v-if="administrator" class="icon-btn" type="button" aria-label="文件操作" @click="fileMenu(file)">
            <Icon name="more_vert" />
          </button>
          </div>
          <button
            v-if="level.files.length < level.fileTotal"
            class="btn text"
            type="button"
            :disabled="loadingMore"
            @click="loadMoreFiles"
          >
            {{ loadingMore ? "加载中…" : "加载更多" }}
          </button>
        </template>
      </template>
    </PullRefresh>
    <Sheet v-if="sheet" @close="closeSheet">
      <p class="sheet-title">{{ sheet.title }}</p>
      <button v-for="item in sheet.items" :key="item.id" class="tile" type="button" @click="chooseSheet(item.id)">
        <Icon :name="item.icon" />
        <span class="title">{{ item.label }}</span>
      </button>
    </Sheet>
    <Dialog
      v-if="promptOpen"
      :title="promptTitle"
      :confirm-label="promptConfirm"
      @cancel="closePrompt(null)"
      @confirm="closePrompt(promptValue)"
    >
      <label class="field">
        <span>{{ promptLabel }}</span>
        <input v-model="promptValue" type="text" autofocus />
      </label>
    </Dialog>
    <Dialog
      v-if="confirmOpen"
      :title="confirmTitle"
      :confirm-label="confirmLabel"
      @cancel="closeConfirm(false)"
      @confirm="closeConfirm(true)"
    >
      <p>{{ confirmMessage }}</p>
    </Dialog>
  </section>
</template>
