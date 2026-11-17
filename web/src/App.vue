<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, onMounted, ref } from "vue";
import type Hls from "hls.js";

interface DirectoryItem {
  id: string;
  name: string;
}

interface SourceItem {
  id: string;
  name: string;
  directoryName: string;
  sourceText: string;
  page: boolean;
  cycleMinutes: number;
  cycleHoursDraft: number;
  lastStartedAt: string;
  lastFinishedAt: string;
  lastImportedCount: number;
  lastError: string;
  running: boolean;
}

interface AccountItem {
  id: string;
  loginName: string;
  kind: "ORDINARY" | "ADMINISTRATOR";
  enabled: boolean;
  passwordDraft: string;
}

interface LibraryFile {
  id: string;
  name: string;
  previewable: boolean;
  watchable: boolean;
  videoStatus: "PENDING" | "READY" | "FAILED" | null;
  transcodeError?: string | null;
  tags: string[];
}

interface OnlyOfficeConfigResponse {
  apiScriptUrl: string;
  config: Record<string, unknown>;
}

interface OnlyOfficeInstance {
  destroyEditor(): void;
}

declare global {
  interface Window {
    DocsAPI?: {
      DocEditor: new (placeholderId: string, config: Record<string, unknown>) => OnlyOfficeInstance;
    };
  }
}

interface Level {
  accountKind?: string;
  name?: string;
  files: LibraryFile[];
  directories: DirectoryItem[];
}

const loginName = ref("");
const password = ref("");
const directoryName = ref("");
const nextName = ref("");
const query = ref("");
const searching = ref(false);
const tagDrafts = ref<Record<string, string>>({});
const creating = ref(false);
const error = ref("");
const token = ref(sessionStorage.getItem("token") ?? "");
const accountKind = ref("");
const administrator = computed(() => accountKind.value === "ADMINISTRATOR");
const opened = ref<DirectoryItem | null>(null);
const files = ref<LibraryFile[]>([]);
const directories = ref<DirectoryItem[]>([]);
const previewing = ref<LibraryFile | null>(null);
const watching = ref<LibraryFile | null>(null);
const showSources = ref(false);
const showAccounts = ref(false);
const sources = ref<SourceItem[]>([]);
const accounts = ref<AccountItem[]>([]);
const newAccountName = ref("");
const newAccountPassword = ref("");
const newAccountKind = ref<"ORDINARY" | "ADMINISTRATOR">("ORDINARY");
const sourceName = ref("");
const sourceText = ref("");
const sourceIsPage = ref(false);
const sourceCycleHours = ref(0);
const videoElement = ref<HTMLVideoElement | null>(null);
let onlyOfficeInstance: OnlyOfficeInstance | null = null;
let hlsPlayer: Hls | null = null;
let statusPoll: number | undefined;
const empty = computed(() => files.value.length === 0 && directories.value.length === 0);

async function enter(): Promise<void> {
  error.value = "";
  const response = await fetch("/logins", {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify({
      loginName: loginName.value,
      password: password.value,
    }),
  });
  if (!response.ok) {
    error.value = "登录名或口令不正确";
    return;
  }
  const body = (await response.json()) as { token: string };
  token.value = body.token;
  sessionStorage.setItem("token", body.token);
  await loadHome();
}

async function leave(): Promise<void> {
  error.value = "";
  const response = await fetch("/logins/current", {
    method: "DELETE",
    headers: { Authorization: `Bearer ${token.value}` },
  });
  if (!response.ok && response.status !== 401) {
    error.value = "退出没有完成";
    return;
  }
  token.value = "";
  closePlayback();
  accountKind.value = "";
  opened.value = null;
  files.value = [];
  directories.value = [];
  creating.value = false;
  directoryName.value = "";
  nextName.value = "";
  query.value = "";
  searching.value = false;
  tagDrafts.value = {};
  password.value = "";
  sessionStorage.removeItem("token");
}

async function loadHome(): Promise<void> {
  const response = await fetch("/home", {
    headers: { Authorization: `Bearer ${token.value}` },
  });
  if (response.status === 401) {
    token.value = "";
    accountKind.value = "";
    opened.value = null;
    files.value = [];
    directories.value = [];
    sessionStorage.removeItem("token");
    return;
  }
  const body = (await response.json()) as Level;
  opened.value = null;
  searching.value = false;
  accountKind.value = body.accountKind ?? "";
  files.value = body.files;
  directories.value = body.directories;
}

async function runSearch(): Promise<void> {
  error.value = "";
  const text = query.value.trim();
  if (!text) {
    error.value = "请输入要搜索的文字";
    return;
  }
  const response = await fetch(`/search?text=${encodeURIComponent(text)}`, {
    headers: { Authorization: `Bearer ${token.value}` },
  });
  if (response.status === 401) {
    token.value = "";
    accountKind.value = "";
    sessionStorage.removeItem("token");
    return;
  }
  if (!response.ok) {
    error.value = "没有搜到";
    return;
  }
  const body = (await response.json()) as { files: LibraryFile[] };
  opened.value = null;
  searching.value = true;
  files.value = body.files;
  directories.value = [];
}

async function writeTags(file: LibraryFile): Promise<void> {
  error.value = "";
  const raw = tagDrafts.value[file.id] ?? file.tags.join(" ");
  const tags = raw.split(/[\s,，]+/).filter((word) => word.trim().length > 0);
  const response = await fetch(`/files/${file.id}/tags`, {
    method: "PUT",
    headers: {
      "Content-Type": "application/json",
      Authorization: `Bearer ${token.value}`,
    },
    body: JSON.stringify({ tags }),
  });
  if (!response.ok) {
    error.value = "标签没有写上";
    return;
  }
  const saved = (await response.json()) as LibraryFile;
  files.value = files.value.map((item) => (item.id === saved.id ? saved : item));
  delete tagDrafts.value[file.id];
}

async function openPreview(file: LibraryFile): Promise<void> {
  error.value = "";
  closePreview();
  const response = await fetch(`/files/${file.id}/preview`, {
    headers: { Authorization: `Bearer ${token.value}` },
  });
  if (response.status === 401) {
    token.value = "";
    accountKind.value = "";
    sessionStorage.removeItem("token");
    return;
  }
  if (!response.ok) {
    error.value = response.status === 503 ? "预览服务暂不可用" : "文件暂时无法预览";
    return;
  }
  const body = (await response.json()) as OnlyOfficeConfigResponse;
  previewing.value = file;
  await nextTick();
  try {
    await loadOnlyOfficeApi(body.apiScriptUrl);
    if (!window.DocsAPI) {
      throw new Error("ONLYOFFICE API did not load");
    }
    onlyOfficeInstance = new window.DocsAPI.DocEditor("onlyoffice-editor", body.config);
  } catch {
    closePreview();
    error.value = "预览服务暂不可用";
  }
}

async function playVideo(file: LibraryFile): Promise<void> {
  error.value = "";
  closePreview();
  closePlayback();
  try {
    const { default: HlsLibrary } = await import("hls.js");
    if (!HlsLibrary.isSupported()) {
      error.value = "当前浏览器不支持 HLS 播放";
      return;
    }
    watching.value = file;
    await nextTick();
    const element = videoElement.value;
    if (!element) {
      closePlayback();
      error.value = "播放器暂时不可用";
      return;
    }
    const player = new HlsLibrary({
      xhrSetup(xhr) {
        xhr.setRequestHeader("Authorization", `Bearer ${token.value}`);
      },
    });
    hlsPlayer = player;
    player.on(HlsLibrary.Events.ERROR, (_event, data) => {
      if (data.fatal) {
        error.value = "视频播放中断";
        closePlayback();
      }
    });
    player.on(HlsLibrary.Events.MEDIA_ATTACHED, () => {
      player.loadSource(`/files/${file.id}/playback/index.m3u8`);
    });
    player.attachMedia(element);
  } catch {
    closePlayback();
    error.value = "播放器暂时不可用";
  }
}

function closePlayback(): void {
  hlsPlayer?.destroy();
  hlsPlayer = null;
  if (videoElement.value) {
    videoElement.value.pause();
    videoElement.value.removeAttribute("src");
    videoElement.value.load();
  }
  watching.value = null;
}

async function retryTranscode(file: LibraryFile): Promise<void> {
  error.value = "";
  const response = await fetch(`/files/${file.id}/playback/retry`, {
    method: "POST",
    headers: { Authorization: `Bearer ${token.value}` },
  });
  if (!response.ok) {
    error.value = "没有重新开始转码";
    return;
  }
  const updated = (await response.json()) as LibraryFile;
  files.value = files.value.map((item) => (item.id === updated.id ? updated : item));
}

async function refreshPendingVideoStatuses(): Promise<void> {
  const pending = files.value.filter((file) => file.videoStatus === "PENDING");
  await Promise.all(pending.map(async (file) => {
    const response = await fetch(`/files/${file.id}/playback/status`, {
      headers: { Authorization: `Bearer ${token.value}` },
    });
    if (!response.ok) {
      return;
    }
    const updated = (await response.json()) as LibraryFile;
    files.value = files.value.map((item) => (item.id === updated.id ? updated : item));
  }));
}

function videoStatusLabel(file: LibraryFile): string {
  if (file.videoStatus === "PENDING") return "转码中";
  if (file.videoStatus === "FAILED") return "转码失败";
  return "";
}

function loadOnlyOfficeApi(url: string): Promise<void> {
  if (window.DocsAPI) {
    return Promise.resolve();
  }
  return new Promise((resolve, reject) => {
    const script = document.createElement("script");
    script.src = url;
    script.async = true;
    script.dataset.onlyofficeApi = "true";
    script.onload = () => (window.DocsAPI ? resolve() : reject(new Error("ONLYOFFICE API did not initialize")));
    script.onerror = () => reject(new Error("ONLYOFFICE API failed to load"));
    document.head.append(script);
  });
}

function closePreview(): void {
  onlyOfficeInstance?.destroyEditor();
  onlyOfficeInstance = null;
  previewing.value = null;
}

async function upload(event: Event): Promise<void> {
  const input = event.target as HTMLInputElement;
  const chosen = input.files?.[0];
  if (!chosen) {
    return;
  }
  error.value = "";
  const body = new FormData();
  body.append("file", chosen);
  if (opened.value) {
    body.append("directoryId", opened.value.id);
  }
  const response = await fetch("/files", {
    method: "POST",
    headers: { Authorization: `Bearer ${token.value}` },
    body,
  });
  input.value = "";
  if (!response.ok) {
    error.value = "文件没有入库";
    return;
  }
  if (opened.value) {
    await openDirectory(opened.value);
    return;
  }
  await loadHome();
}

async function createDirectory(): Promise<void> {
  error.value = "";
  const response = await fetch("/directories", {
    method: "POST",
    headers: {
      "Content-Type": "application/json",
      Authorization: `Bearer ${token.value}`,
    },
    body: JSON.stringify({
      name: directoryName.value,
      ...(opened.value ? { parentId: opened.value.id } : {}),
    }),
  });
  if (response.status === 409) {
    error.value = "同一层已经有这个目录";
    return;
  }
  if (!response.ok) {
    error.value = "目录没有建成";
    return;
  }
  directoryName.value = "";
  creating.value = false;
  if (opened.value) {
    await openDirectory(opened.value);
    return;
  }
  await loadHome();
}

async function renameOpened(): Promise<void> {
  if (!opened.value) {
    return;
  }
  error.value = "";
  const response = await fetch(`/directories/${opened.value.id}`, {
    method: "PATCH",
    headers: {
      "Content-Type": "application/json",
      Authorization: `Bearer ${token.value}`,
    },
    body: JSON.stringify({ name: nextName.value }),
  });
  if (response.status === 409) {
    error.value = "同一层已经有这个目录";
    return;
  }
  if (!response.ok) {
    error.value = "目录没有改名";
    return;
  }
  const current = opened.value;
  nextName.value = "";
  await openDirectory(current);
}

async function removeOpened(): Promise<void> {
  if (!opened.value) {
    return;
  }
  error.value = "";
  const response = await fetch(`/directories/${opened.value.id}`, {
    method: "DELETE",
    headers: { Authorization: `Bearer ${token.value}` },
  });
  if (!response.ok) {
    error.value = "目录没有删除";
    return;
  }
  await loadHome();
}

async function removeFile(file: LibraryFile): Promise<void> {
  error.value = "";
  const response = await fetch(`/files/${file.id}`, {
    method: "DELETE",
    headers: { Authorization: `Bearer ${token.value}` },
  });
  if (!response.ok) {
    error.value = "文件没有删除";
    return;
  }
  if (opened.value) {
    await openDirectory(opened.value);
    return;
  }
  if (searching.value) {
    files.value = files.value.filter((item) => item.id !== file.id);
    return;
  }
  await loadHome();
}

async function moveFileToRoot(file: LibraryFile): Promise<void> {
  error.value = "";
  const response = await fetch(`/files/${file.id}`, {
    method: "PATCH",
    headers: {
      "Content-Type": "application/json",
      Authorization: `Bearer ${token.value}`,
    },
    body: JSON.stringify({ directoryId: "root" }),
  });
  if (!response.ok) {
    error.value = "文件没有移动";
    return;
  }
  if (opened.value) {
    await openDirectory(opened.value);
  }
}

async function downloadOriginal(file: LibraryFile): Promise<void> {
  error.value = "";
  const response = await fetch(`/files/${file.id}/original`, {
    headers: { Authorization: `Bearer ${token.value}` },
  });
  if (response.status === 401) {
    token.value = "";
    accountKind.value = "";
    sessionStorage.removeItem("token");
    return;
  }
  if (!response.ok) {
    error.value = "原件没有下载";
    return;
  }
  const url = URL.createObjectURL(await response.blob());
  const link = document.createElement("a");
  link.href = url;
  link.download = file.name;
  link.click();
  URL.revokeObjectURL(url);
}

async function openSources(): Promise<void> {
  showSources.value = true;
  const response = await fetch("/sources", { headers: { Authorization: `Bearer ${token.value}` } });
  if (!response.ok) {
    error.value = "来源没有加载";
    return;
  }
  sources.value = ((await response.json()) as { sources: SourceItem[] }).sources.map((item) => ({
    ...item,
    cycleHoursDraft: item.cycleMinutes / 60,
  }));
}

async function createSource(): Promise<void> {
  const response = await fetch("/sources", {
    method: "POST",
    headers: { "Content-Type": "application/json", Authorization: `Bearer ${token.value}` },
    body: JSON.stringify({
      name: sourceName.value,
      sourceText: sourceText.value,
      page: sourceIsPage.value,
      cycleMinutes: sourceCycleHours.value > 0 ? Math.round(sourceCycleHours.value * 60) : null,
      directoryId: opened.value?.id ?? "root",
    }),
  });
  if (!response.ok) {
    error.value = "来源没有保存";
    return;
  }
  sourceName.value = "";
  sourceText.value = "";
  sourceCycleHours.value = 0;
  await openSources();
}

async function updateSourceBinding(source: SourceItem): Promise<void> {
  const response = await fetch(`/sources/${source.id}`, {
    method: "PUT",
    headers: { "Content-Type": "application/json", Authorization: `Bearer ${token.value}` },
    body: JSON.stringify({
      name: source.name,
      sourceText: source.sourceText,
      page: source.page,
      directoryId: opened.value?.id ?? "root",
      cycleMinutes: source.cycleHoursDraft > 0 ? Math.round(source.cycleHoursDraft * 60) : null,
    }),
  });
  if (!response.ok) {
    error.value = "来源设置没有保存（周期至少为 1 小时）";
    return;
  }
  await openSources();
}

async function executeSource(source: SourceItem): Promise<void> {
  const response = await fetch(`/sources/${source.id}/executions`, {
    method: "POST",
    headers: { Authorization: `Bearer ${token.value}` },
  });
  if (response.status === 409) {
    error.value = "这个来源正在执行";
    return;
  }
  if (!response.ok) {
    error.value = "来源没有开始执行";
    return;
  }
  error.value = "来源已开始执行";
  window.setTimeout(() => void openSources(), 1500);
}

async function removeSource(source: SourceItem): Promise<void> {
  const response = await fetch(`/sources/${source.id}`, {
    method: "DELETE",
    headers: { Authorization: `Bearer ${token.value}` },
  });
  if (!response.ok) {
    error.value = "来源没有删除";
    return;
  }
  sources.value = sources.value.filter((item) => item.id !== source.id);
}

async function openAccounts(): Promise<void> {
  showAccounts.value = true;
  const response = await fetch("/accounts", { headers: { Authorization: `Bearer ${token.value}` } });
  if (!response.ok) {
    error.value = "账号没有加载";
    return;
  }
  accounts.value = ((await response.json()) as { accounts: AccountItem[] }).accounts.map((account) => ({
    ...account,
    passwordDraft: "",
  }));
}

async function createAccount(): Promise<void> {
  const response = await fetch("/accounts", {
    method: "POST",
    headers: { "Content-Type": "application/json", Authorization: `Bearer ${token.value}` },
    body: JSON.stringify({ loginName: newAccountName.value, password: newAccountPassword.value, kind: newAccountKind.value }),
  });
  if (!response.ok) {
    error.value = response.status === 409 ? "登录名已被使用" : "账号没有创建";
    return;
  }
  newAccountName.value = "";
  newAccountPassword.value = "";
  await openAccounts();
}

async function updateAccount(account: AccountItem, changes: Record<string, unknown>): Promise<void> {
  const response = await fetch(`/accounts/${account.id}`, {
    method: "PATCH",
    headers: { "Content-Type": "application/json", Authorization: `Bearer ${token.value}` },
    body: JSON.stringify(changes),
  });
  if (!response.ok) {
    error.value = response.status === 409 ? "操作会停用自己或移除最后一名管理员" : "账号修改没有保存";
    return;
  }
  account.passwordDraft = "";
  const updated = (await response.json()) as AccountItem & { currentLoginInvalidated?: boolean };
  if (updated.currentLoginInvalidated) {
    token.value = "";
    sessionStorage.removeItem("token");
    accountKind.value = "";
    showAccounts.value = false;
    error.value = "账号凭据已更新，请重新登录";
    return;
  }
  await openAccounts();
}

async function openDirectory(directory: DirectoryItem): Promise<void> {
  error.value = "";
  const response = await fetch(`/directories/${directory.id}`, {
    headers: { Authorization: `Bearer ${token.value}` },
  });
  if (response.status === 401) {
    token.value = "";
    accountKind.value = "";
    opened.value = null;
    sessionStorage.removeItem("token");
    return;
  }
  if (!response.ok) {
    error.value = "目录没有打开";
    return;
  }
  const body = (await response.json()) as Level;
  opened.value = { id: directory.id, name: body.name ?? directory.name };
  searching.value = false;
  files.value = body.files;
  directories.value = body.directories;
}

onMounted(() => {
  if (token.value) {
    void loadHome();
  }
  statusPoll = window.setInterval(() => {
    void refreshPendingVideoStatuses();
    if (showSources.value) void openSources();
  }, 4000);
});

onBeforeUnmount(() => {
  closePreview();
  closePlayback();
  if (statusPoll !== undefined) window.clearInterval(statusPoll);
});
</script>

<template>
  <main class="shell">
    <form v-if="!token" class="card" @submit.prevent="enter">
      <h1>WhaaVideo</h1>
      <label>
        登录名
        <input v-model="loginName" name="loginName" autocomplete="username" required />
      </label>
      <label>
        口令
        <input v-model="password" name="password" type="password" autocomplete="current-password" required />
      </label>
      <p v-if="error" class="error">{{ error }}</p>
      <button type="submit">登录</button>
    </form>
    <section v-else class="card">
      <h1>{{ searching ? "搜索" : opened ? opened.name : "首页" }}</h1>
      <form class="create" @submit.prevent="runSearch">
        <label>
          搜索
          <input v-model="query" name="query" />
        </label>
        <button type="submit">搜索</button>
      </form>
      <p v-if="empty && !showSources">{{ searching ? "没有符合的文件" : opened ? "这一层是空的" : "还没有文件" }}</p>
      <ul v-if="!showSources && files.length > 0" class="files">
        <li v-for="file in files" :key="file.id">
          <span>{{ file.name }}</span>
          <span v-if="file.tags.length > 0">{{ file.tags.join(" ") }}</span>
          <span v-if="file.videoStatus && file.videoStatus !== 'READY'">{{ videoStatusLabel(file) }}</span>
          <span v-if="administrator && file.transcodeError" class="transcode-error">{{ file.transcodeError }}</span>
          <button v-if="file.previewable" type="button" @click="openPreview(file)">预览</button>
          <button v-if="file.watchable" type="button" @click="playVideo(file)">播放</button>
          <button
            v-if="administrator && file.videoStatus === 'FAILED'"
            type="button"
            @click="retryTranscode(file)"
          >
            重新转码
          </button>
          <button v-if="administrator" type="button" @click="removeFile(file)">删除</button>
          <button v-if="administrator" type="button" @click="downloadOriginal(file)">下载原件</button>
          <button v-if="administrator && opened" type="button" @click="moveFileToRoot(file)">移到根目录</button>
          <form v-if="administrator" class="tags" @submit.prevent="writeTags(file)">
            <input
              :value="tagDrafts[file.id] ?? file.tags.join(' ')"
              name="tags"
              aria-label="标签"
              @input="tagDrafts[file.id] = ($event.target as HTMLInputElement).value"
            />
            <button type="submit">写标签</button>
          </form>
        </li>
      </ul>
      <div v-if="!showSources && directories.length > 0" class="directories">
        <button
          v-for="directory in directories"
          :key="directory.id"
          type="button"
          class="directory"
          @click="openDirectory(directory)"
        >
          {{ directory.name }}
        </button>
      </div>
      <div v-if="administrator" class="actions">
        <button type="button" @click="openSources">来源</button>
        <button type="button" @click="openAccounts">账号管理</button>
        <button type="button" @click="creating = true">新建目录</button>
        <button v-if="opened" type="button" @click="removeOpened">删除目录</button>
      </div>
      <form v-if="administrator && opened" class="create" @submit.prevent="renameOpened">
        <label>
          新名称
          <input v-model="nextName" name="nextName" required />
        </label>
        <button type="submit">改名</button>
      </form>
      <label v-if="administrator" class="upload">
        {{ opened ? "上传" : "放进根目录" }}
        <input name="file" type="file" @change="upload" />
      </label>
      <form v-if="creating" class="create" @submit.prevent="createDirectory">
        <label>
          目录名称
          <input v-model="directoryName" name="directoryName" required />
        </label>
        <button type="submit">创建</button>
      </form>
      <section v-if="showSources" class="source-panel">
        <h2>来源</h2>
        <form class="create" @submit.prevent="createSource">
          <label>来源名称<input v-model="sourceName" required /></label>
          <label><input v-model="sourceIsPage" type="checkbox" />页面来源</label>
          <label>页面地址或视频直链（每行一个）<textarea v-model="sourceText" required rows="4"></textarea></label>
          <label>重复执行间隔（小时，0 表示不重复）<input v-model.number="sourceCycleHours" type="number" min="0" step="1" /></label>
          <button type="submit">保存来源</button>
        </form>
        <ul class="files">
          <li v-for="source in sources" :key="source.id">
            <strong>{{ source.name }}</strong><span>目录：{{ source.directoryName }}</span>
            <span v-if="source.running">执行中</span>
            <span v-if="source.lastFinishedAt">上次入库 {{ source.lastImportedCount }} 个</span>
            <span v-if="source.lastError" class="error">{{ source.lastError }}</span>
            <label>周期（小时，0 表示关闭）<input v-model.number="source.cycleHoursDraft" type="number" min="0" step="1" /></label>
            <button type="button" @click="updateSourceBinding(source)">保存周期并绑定当前目录</button>
            <button type="button" @click="executeSource(source)">执行</button>
            <button type="button" @click="removeSource(source)">删除来源</button>
          </li>
        </ul>
        <button type="button" class="directory" @click="showSources = false">返回文件</button>
      </section>
      <section v-if="showAccounts" class="source-panel">
        <h2>账号管理</h2>
        <form class="create" @submit.prevent="createAccount">
          <label>登录名<input v-model="newAccountName" required /></label>
          <label>初始口令<input v-model="newAccountPassword" type="password" required /></label>
          <label>账号类型<select v-model="newAccountKind"><option value="ORDINARY">普通账号</option><option value="ADMINISTRATOR">管理员账号</option></select></label>
          <button type="submit">创建账号</button>
        </form>
        <ul class="files">
          <li v-for="account in accounts" :key="account.id" class="account-row">
            <input v-model="account.loginName" aria-label="登录名" />
            <select v-model="account.kind" aria-label="账号类型"><option value="ORDINARY">普通账号</option><option value="ADMINISTRATOR">管理员账号</option></select>
            <button type="button" @click="updateAccount(account, { loginName: account.loginName, kind: account.kind })">保存名称和类型</button>
            <input v-model="account.passwordDraft" type="password" placeholder="重设口令" />
            <button type="button" :disabled="!account.passwordDraft" @click="updateAccount(account, { password: account.passwordDraft })">重设口令</button>
            <button type="button" @click="updateAccount(account, { enabled: !account.enabled })">{{ account.enabled ? "停用" : "启用" }}</button>
            <span>{{ account.enabled ? "启用" : "已停用" }}</span>
          </li>
        </ul>
        <button type="button" class="directory" @click="showAccounts = false">返回文件</button>
      </section>
      <p v-if="error" class="error">{{ error }}</p>
      <button v-if="opened || searching" type="button" class="directory" @click="loadHome">返回首页</button>
      <button type="button" @click="leave">退出</button>
    </section>
    <div v-if="previewing" class="preview-overlay" role="dialog" aria-modal="true" :aria-label="`预览 ${previewing.name}`" @click.self="closePreview">
      <section class="preview-card">
        <header class="preview-header">
          <strong>{{ previewing.name }}</strong>
          <button type="button" @click="closePreview">关闭预览</button>
        </header>
        <div id="onlyoffice-editor" class="onlyoffice-editor"></div>
      </section>
    </div>
    <div v-if="watching" class="preview-overlay" role="dialog" aria-modal="true" :aria-label="`播放 ${watching.name}`" @click.self="closePlayback">
      <section class="preview-card video-card">
        <header class="preview-header">
          <strong>{{ watching.name }}</strong>
          <button type="button" @click="closePlayback">关闭播放</button>
        </header>
        <video ref="videoElement" controls playsinline></video>
      </section>
    </div>
  </main>
</template>

<style>
:root {
  color: #1c1917;
  background: #f4f1ea;
  font-family: "Segoe UI", "PingFang SC", sans-serif;
}

body {
  margin: 0;
}

.shell {
  min-height: 100vh;
  display: grid;
  place-items: center;
}

.card {
  width: min(24rem, calc(100% - 2rem));
  display: grid;
  gap: 0.9rem;
  padding: 1.5rem;
  background: #fffdf8;
  border: 1px solid #e7e0d4;
}

label {
  display: grid;
  gap: 0.35rem;
  font-size: 0.9rem;
}

input,
button {
  font: inherit;
}

input {
  padding: 0.55rem 0.65rem;
  border: 1px solid #d6d3d1;
  background: white;
}

button {
  padding: 0.6rem 0.8rem;
  border: 0;
  background: #1c1917;
  color: #fffdf8;
  cursor: pointer;
}

.actions,
.files {
  display: flex;
  gap: 0.5rem;
}

.files {
  flex-direction: column;
  margin: 0;
  padding: 0;
  list-style: none;
}

.files li,
.tags {
  display: flex;
  gap: 0.4rem;
  align-items: center;
  flex-wrap: wrap;
}

.files button {
  padding: 0.25rem 0.45rem;
  background: transparent;
  color: #1c1917;
  border: 1px solid #e7e0d4;
}

.upload {
  display: grid;
  gap: 0.35rem;
}

.directories {
  display: grid;
  gap: 0.4rem;
}

button.directory {
  background: transparent;
  color: #1c1917;
  border: 1px solid #e7e0d4;
  text-align: left;
}

.create {
  display: grid;
  gap: 0.6rem;
}

.source-panel { display: grid; gap: 0.8rem; }
textarea { font: inherit; padding: 0.55rem 0.65rem; }
.account-row { align-items: stretch !important; }

.error {
  margin: 0;
  color: #9f1239;
}

.preview-overlay {
  position: fixed;
  inset: 0;
  z-index: 10;
  display: grid;
  place-items: center;
  padding: 1rem;
  background: rgb(28 25 23 / 70%);
}

.preview-card {
  display: flex;
  width: min(1100px, 100%);
  height: min(850px, 100%);
  flex-direction: column;
  gap: 0.75rem;
  padding: 1rem;
  background: #fffdf8;
}

.preview-header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 1rem;
}

.onlyoffice-editor {
  min-height: 0;
  flex: 1;
}

.video-card video {
  width: 100%;
  min-height: 0;
  flex: 1;
  background: #111;
}

.transcode-error {
  max-width: 30rem;
  color: #9f1239;
  overflow-wrap: anywhere;
}

h1 {
  margin: 0;
  font-size: 1.4rem;
}
</style>
