<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, ref } from "vue";
import ConfirmDialog from "../components/ConfirmDialog.vue";
import DirectoryPicker from "../components/DirectoryPicker.vue";
import AppModal from "../components/AppModal.vue";
import { ApiError, administrator, api, downloadOriginal, token } from "../api";
import type {
  DirectoryItem,
  LibraryFile,
  Level,
  OnlyOfficeConfigResponse,
  OnlyOfficeInstance,
} from "../types";

const emit = defineEmits<{ notice: [message: string] }>();

type TargetKind = "file" | "directory";

interface Target {
  kind: TargetKind;
  id: string;
  name: string;
}

const path = ref<DirectoryItem[]>([]);
const files = ref<LibraryFile[]>([]);
const directories = ref<DirectoryItem[]>([]);
const loading = ref(false);
const busy = ref(false);
const error = ref("");

const searching = ref(false);
const query = ref("");
const searchText = ref("");
const opened = computed(() => (path.value.length ? path.value[path.value.length - 1] : null));
const showFileActions = computed(
  () =>
    administrator.value ||
    files.value.some((file) => file.previewable || file.watchable),
);

const createOpen = ref(false);
const newDirectoryName = ref("");
const renameTarget = ref<Target | null>(null);
const renameName = ref("");
const moveTarget = ref<Target | null>(null);
const deleteTarget = ref<Target | null>(null);
const deleteMessage = ref("");
const tagsFile = ref<LibraryFile | null>(null);
const tagsText = ref("");

const previewFile = ref<LibraryFile | null>(null);
const previewError = ref("");
const watchFile = ref<LibraryFile | null>(null);
const playbackError = ref("");
const videoElement = ref<HTMLVideoElement | null>(null);

let onlyOfficeInstance: OnlyOfficeInstance | null = null;
let hlsPlayer: { destroy(): void } | null = null;
let pollTimer: number | undefined;

function messageOf(caught: unknown, fallback: string): string {
  return caught instanceof ApiError ? caught.message : fallback;
}

async function loadLevel(): Promise<void> {
  loading.value = true;
  error.value = "";
  try {
    const level = opened.value
      ? await api.get<Level>(`/directories/${opened.value.id}`)
      : await api.get<Level>("/home");
    files.value = level.files;
    directories.value = level.directories;
    searching.value = false;
    schedulePoll();
  } catch (caught) {
    error.value = messageOf(caught, "这一层没有加载");
  } finally {
    loading.value = false;
  }
}

function goHome(): void {
  path.value = [];
  void loadLevel();
}

function goTo(index: number): void {
  path.value = path.value.slice(0, index + 1);
  void loadLevel();
}

function open(directory: DirectoryItem): void {
  path.value = [...path.value, directory];
  void loadLevel();
}

async function refresh(): Promise<void> {
  if (searching.value) {
    await runSearch();
    return;
  }
  await loadLevel();
}

// ------------------------------------------------------------------ 文件操作

async function upload(event: Event): Promise<void> {
  const input = event.target as HTMLInputElement;
  const file = input.files?.[0];
  input.value = "";
  if (!file) return;
  busy.value = true;
  error.value = "";
  try {
    const fields: Record<string, string> = opened.value
      ? { directoryId: opened.value.id }
      : {};
    await api.upload<LibraryFile>("/files", file, fields);
    emit("notice", `“${file.name}”已入库`);
    await refresh();
  } catch (caught) {
    error.value = messageOf(caught, "文件没有入库");
  } finally {
    busy.value = false;
  }
}

function openCreate(): void {
  newDirectoryName.value = "";
  createOpen.value = true;
}

async function createDirectory(): Promise<void> {
  const name = newDirectoryName.value.trim();
  if (!name) return;
  busy.value = true;
  try {
    await api.post("/directories", {
      name,
      ...(opened.value ? { parentId: opened.value.id } : {}),
    });
    createOpen.value = false;
    emit("notice", "目录已建好");
    await refresh();
  } catch (caught) {
    error.value =
      caught instanceof ApiError && caught.status === 409
        ? "同一层已经有这个目录"
        : messageOf(caught, "目录没有建成");
    createOpen.value = false;
  } finally {
    busy.value = false;
  }
}

function openRename(kind: TargetKind, item: { id: string; name: string }): void {
  renameTarget.value = { kind, id: item.id, name: item.name };
  renameName.value = item.name;
}

async function rename(): Promise<void> {
  const target = renameTarget.value;
  const name = renameName.value.trim();
  if (!target || !name) return;
  busy.value = true;
  try {
    const endpoint =
      target.kind === "file" ? `/files/${target.id}` : `/directories/${target.id}`;
    await api.patch(endpoint, { name });
    renameTarget.value = null;
    if (target.kind === "directory" && opened.value?.id === target.id) {
      path.value = [...path.value.slice(0, -1), { id: target.id, name }];
    }
    await refresh();
  } catch (caught) {
    error.value =
      caught instanceof ApiError && caught.status === 409
        ? "同一层已经有这个目录"
        : messageOf(caught, "没有改名");
    renameTarget.value = null;
  } finally {
    busy.value = false;
  }
}

function openMove(kind: TargetKind, item: { id: string; name: string }): void {
  moveTarget.value = { kind, id: item.id, name: item.name };
}

async function moved(choice: { id: string; name: string }): Promise<void> {
  const target = moveTarget.value;
  if (!target) return;
  busy.value = true;
  try {
    if (target.kind === "file") {
      await api.patch(`/files/${target.id}`, { directoryId: choice.id });
    } else {
      await api.patch(`/directories/${target.id}`, { parentId: choice.id });
    }
    emit("notice", `已移到“${choice.name}”`);
    moveTarget.value = null;
    await refresh();
  } catch (caught) {
    error.value =
      caught instanceof ApiError && caught.status === 409
        ? "不能移进这个位置"
        : messageOf(caught, "没有移动");
    moveTarget.value = null;
  } finally {
    busy.value = false;
  }
}

function askDelete(kind: TargetKind, item: { id: string; name: string }): void {
  deleteTarget.value = { kind, id: item.id, name: item.name };
  deleteMessage.value =
    kind === "file"
      ? "原件和已经生成的可观看版本会一起去掉。"
      : "其中的下级目录和文件会一起删除。被来源指向的目录不能删除。";
}

async function confirmDelete(): Promise<void> {
  const target = deleteTarget.value;
  if (!target) return;
  busy.value = true;
  try {
    await api.delete(
      target.kind === "file" ? `/files/${target.id}` : `/directories/${target.id}`,
    );
    deleteTarget.value = null;
    if (target.kind === "directory" && opened.value?.id === target.id) {
      path.value = path.value.slice(0, -1);
    }
    emit("notice", "已删除");
    await refresh();
  } catch (caught) {
    error.value =
      caught instanceof ApiError && caught.status === 409
        ? "这个目录被来源指向，不能删除"
        : messageOf(caught, "没有删除");
    deleteTarget.value = null;
  } finally {
    busy.value = false;
  }
}

function openTags(file: LibraryFile): void {
  tagsFile.value = file;
  tagsText.value = file.tags.join(" ");
}

async function writeTags(): Promise<void> {
  const file = tagsFile.value;
  if (!file) return;
  const tags = tagsText.value
    .split(/[\s,，]+/)
    .map((word) => word.trim())
    .filter((word) => word.length > 0);
  busy.value = true;
  try {
    const saved = await api.put<LibraryFile>(`/files/${file.id}/tags`, { tags });
    files.value = files.value.map((item) => (item.id === saved.id ? saved : item));
    tagsFile.value = null;
    emit("notice", "标签已写好");
  } catch (caught) {
    error.value = messageOf(caught, "标签没有写上");
    tagsFile.value = null;
  } finally {
    busy.value = false;
  }
}

async function download(file: LibraryFile): Promise<void> {
  try {
    await downloadOriginal(file.id, file.name);
    emit("notice", `正在下载“${file.name}”`);
  } catch (caught) {
    error.value = messageOf(caught, "原件没有下载");
  }
}

// -------------------------------------------------------------------- 搜索

async function runSearch(): Promise<void> {
  const text = query.value.trim();
  if (!text) {
    error.value = "请输入要搜索的文字";
    return;
  }
  loading.value = true;
  error.value = "";
  try {
    const body = await api.get<{ files: LibraryFile[] }>(
      `/search?text=${encodeURIComponent(text)}`,
    );
    files.value = body.files;
    directories.value = [];
    searching.value = true;
    searchText.value = text;
    schedulePoll();
  } catch (caught) {
    error.value = messageOf(caught, "没有搜到");
  } finally {
    loading.value = false;
  }
}

function clearSearch(): void {
  query.value = "";
  searchText.value = "";
  void loadLevel();
}

// ------------------------------------------------------------------ 预览播放

async function openPreview(file: LibraryFile): Promise<void> {
  error.value = "";
  previewError.value = "";
  previewFile.value = file;
  await nextTick();
  try {
    const body = await api.get<OnlyOfficeConfigResponse>(`/files/${file.id}/preview`);
    await loadOnlyOfficeApi(body.apiScriptUrl);
    if (!window.DocsAPI) throw new Error("ONLYOFFICE API did not load");
    onlyOfficeInstance = new window.DocsAPI.DocEditor("onlyoffice-editor", body.config);
  } catch (caught) {
    previewError.value = messageOf(caught, "预览服务暂不可用");
  }
}

function closePreview(): void {
  onlyOfficeInstance?.destroyEditor();
  onlyOfficeInstance = null;
  previewFile.value = null;
  previewError.value = "";
}

async function openPlayback(file: LibraryFile): Promise<void> {
  error.value = "";
  playbackError.value = "";
  closePlayback();
  watchFile.value = file;
  await nextTick();
  try {
    const { default: HlsLibrary } = await import("hls.js");
    if (!HlsLibrary.isSupported()) {
      playbackError.value = "当前浏览器不支持 HLS 播放";
      return;
    }
    const element = videoElement.value;
    if (!element) {
      playbackError.value = "播放器暂时不可用";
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
        playbackError.value = "视频播放中断";
        closePlayback();
      }
    });
    player.on(HlsLibrary.Events.MEDIA_ATTACHED, () => {
      player.loadSource(`/files/${file.id}/playback/index.m3u8`);
    });
    player.attachMedia(element);
  } catch {
    playbackError.value = "播放器暂时不可用";
  }
}

function closePlayback(): void {
  hlsPlayer?.destroy();
  hlsPlayer = null;
  videoElement.value?.pause();
  videoElement.value?.removeAttribute("src");
  videoElement.value?.load();
  watchFile.value = null;
  playbackError.value = "";
}

function loadOnlyOfficeApi(url: string): Promise<void> {
  if (window.DocsAPI) return Promise.resolve();
  return new Promise((resolve, reject) => {
    const script = document.createElement("script");
    script.src = url;
    script.async = true;
    script.onload = () =>
      window.DocsAPI ? resolve() : reject(new Error("ONLYOFFICE API did not initialize"));
    script.onerror = () => reject(new Error("ONLYOFFICE API failed to load"));
    document.head.append(script);
  });
}

// ---------------------------------------------------------------- 转码状态

function schedulePoll(): void {
  const pending = files.value.some((file) => file.videoStatus === "PENDING");
  if (!pending) {
    if (pollTimer !== undefined) {
      window.clearInterval(pollTimer);
      pollTimer = undefined;
    }
    return;
  }
  if (pollTimer !== undefined) return;
  pollTimer = window.setInterval(() => {
    void refreshPending();
  }, 4000);
}

async function refreshPending(): Promise<void> {
  const pending = files.value.filter((file) => file.videoStatus === "PENDING");
  if (!pending.length) {
    schedulePoll();
    return;
  }
  for (const file of pending) {
    try {
      const updated = await api.get<LibraryFile>(`/files/${file.id}/playback/status`);
      files.value = files.value.map((item) => (item.id === updated.id ? updated : item));
    } catch {
      return;
    }
  }
  schedulePoll();
}

function formatTime(value: string): string {
  const parsed = new Date(value);
  if (Number.isNaN(parsed.getTime())) return value;
  return parsed.toLocaleString("zh-CN", { dateStyle: "short", timeStyle: "short" });
}

onBeforeUnmount(() => {
  if (pollTimer !== undefined) window.clearInterval(pollTimer);
  closePreview();
  closePlayback();
});

void loadLevel();
</script>

<template>
  <section class="panel">
    <header class="panel-head">
      <div class="breadcrumb">
        <button type="button" @click="goHome">首页</button>
        <template v-for="(step, index) in path" :key="step.id">
          <span>/</span>
          <button
            type="button"
            :class="{ current: index === path.length - 1 }"
            @click="goTo(index)"
          >
            {{ step.name }}
          </button>
        </template>
        <span v-if="searching" class="current">搜索结果：{{ searchText }}</span>
      </div>
      <div class="row">
        <button v-if="searching" class="btn" type="button" @click="clearSearch">清除搜索</button>
        <button class="btn" type="button" :disabled="loading" @click="refresh">刷新</button>
      </div>
    </header>

    <div class="panel-body stack">
      <div class="toolbar">
        <template v-if="administrator">
          <label class="btn">
            上传文件
            <input type="file" hidden @change="upload" />
          </label>
          <button v-if="!searching" class="btn" type="button" @click="openCreate">新建目录</button>
          <template v-if="opened && !searching">
            <button class="btn" type="button" @click="openRename('directory', opened)">
              重命名当前目录
            </button>
            <button class="btn btn-danger" type="button" @click="askDelete('directory', opened)">
              删除当前目录
            </button>
          </template>
        </template>
        <form class="search" @submit.prevent="runSearch">
          <input v-model="query" placeholder="按文件名或标签搜索整棵树" aria-label="搜索" />
          <button class="btn" type="submit">搜索</button>
        </form>
      </div>

      <p v-if="error" class="error-line">{{ error }}</p>
      <p v-if="loading" class="muted">加载中…</p>

      <div v-if="files.length" class="table-wrap">
        <table class="table">
          <thead>
            <tr>
              <th>文件</th>
              <th>标签</th>
              <th>入库时间</th>
              <th v-if="showFileActions">操作</th>
            </tr>
          </thead>
          <tbody>
            <tr v-for="file in files" :key="file.id">
              <td class="name">
                {{ file.name }}
                <span v-if="file.videoStatus === 'PENDING'" class="badge warn">转码中</span>
                <span v-if="file.videoStatus === 'FAILED'" class="badge danger">转码失败</span>
                <div v-if="administrator && file.transcodeError" class="error small">
                  {{ file.transcodeError }}
                </div>
              </td>
              <td>
                <div class="chips">
                  <span v-for="tag in file.tags" :key="tag" class="badge muted">{{ tag }}</span>
                </div>
              </td>
              <td class="muted small">{{ formatTime(file.ingestedAt) }}</td>
              <td v-if="showFileActions">
                <div class="actions">
                  <button
                    v-if="file.previewable"
                    class="btn btn-quiet"
                    type="button"
                    @click="openPreview(file)"
                  >
                    预览
                  </button>
                  <button
                    v-if="file.watchable"
                    class="btn btn-quiet"
                    type="button"
                    @click="openPlayback(file)"
                  >
                    播放
                  </button>
                  <template v-if="administrator">
                    <button class="btn btn-quiet" type="button" @click="openTags(file)">
                      写标签
                    </button>
                    <button class="btn btn-quiet" type="button" @click="openRename('file', file)">
                      改名
                    </button>
                    <button class="btn btn-quiet" type="button" @click="openMove('file', file)">
                      移动
                    </button>
                    <button class="btn btn-quiet" type="button" @click="download(file)">
                      下载原件
                    </button>
                    <button
                      class="btn btn-quiet danger"
                      type="button"
                      @click="askDelete('file', file)"
                    >
                      删除
                    </button>
                  </template>
                </div>
              </td>
            </tr>
          </tbody>
        </table>
      </div>

      <div v-if="directories.length" class="table-wrap">
        <table class="table">
          <thead>
            <tr>
              <th>目录</th>
              <th>操作</th>
            </tr>
          </thead>
          <tbody>
            <tr
              v-for="directory in directories"
              :key="directory.id"
              class="clickable"
              @click="open(directory)"
            >
              <td class="name">{{ directory.name }}</td>
              <td>
                <div class="actions">
                  <button class="btn btn-quiet" type="button" @click.stop="open(directory)">
                    打开
                  </button>
                  <template v-if="administrator">
                    <button
                      class="btn btn-quiet"
                      type="button"
                      @click.stop="openRename('directory', directory)"
                    >
                      改名
                    </button>
                    <button
                      class="btn btn-quiet"
                      type="button"
                      @click.stop="openMove('directory', directory)"
                    >
                      移动
                    </button>
                    <button
                      class="btn btn-quiet danger"
                      type="button"
                      @click.stop="askDelete('directory', directory)"
                    >
                      删除
                    </button>
                  </template>
                </div>
              </td>
            </tr>
          </tbody>
        </table>
      </div>

      <p v-if="!loading && !files.length && !directories.length" class="empty">
        {{ searching ? "没有符合的文件" : opened ? "这一层是空的" : "库里还没有文件" }}
      </p>
    </div>
  </section>

  <AppModal :open="createOpen" title="新建目录" @close="createOpen = false">
    <div class="stack">
      <label class="field">
        <span>目录名称</span>
        <input v-model="newDirectoryName" autofocus @keyup.enter="createDirectory" />
      </label>
      <p class="muted small">
        {{ opened ? `建在“${opened.name}”里` : "建在根目录" }}
      </p>
    </div>
    <template #footer>
      <button class="btn" type="button" @click="createOpen = false">取消</button>
      <button class="btn btn-primary" type="button" :disabled="busy" @click="createDirectory">
        创建
      </button>
    </template>
  </AppModal>

  <AppModal
    :open="renameTarget !== null"
    :title="renameTarget?.kind === 'file' ? '重命名文件' : '重命名目录'"
    @close="renameTarget = null"
  >
    <label class="field">
      <span>新名称</span>
      <input v-model="renameName" autofocus @keyup.enter="rename" />
    </label>
    <template #footer>
      <button class="btn" type="button" @click="renameTarget = null">取消</button>
      <button class="btn btn-primary" type="button" :disabled="busy" @click="rename">保存</button>
    </template>
  </AppModal>

  <DirectoryPicker
    :open="moveTarget !== null"
    :title="moveTarget ? `把“${moveTarget.name}”移到` : '移动'"
    :excluded-ids="moveTarget?.kind === 'directory' ? [moveTarget.id] : []"
    @close="moveTarget = null"
    @select="moved"
  />

  <ConfirmDialog
    :open="deleteTarget !== null"
    :title="deleteTarget ? `删除“${deleteTarget.name}”？` : '删除'"
    :message="deleteMessage"
    confirm-label="删除"
    @cancel="deleteTarget = null"
    @confirm="confirmDelete"
  />

  <AppModal
    :open="tagsFile !== null"
    :title="tagsFile ? `给“${tagsFile.name}”写标签` : '写标签'"
    @close="tagsFile = null"
  >
    <label class="field">
      <span>标签（用空格或逗号分开）</span>
      <input v-model="tagsText" autofocus placeholder="例如 培训 产品" @keyup.enter="writeTags" />
    </label>
    <p class="muted small">清空后保存就是不贴标签。</p>
    <template #footer>
      <button class="btn" type="button" @click="tagsFile = null">取消</button>
      <button class="btn btn-primary" type="button" :disabled="busy" @click="writeTags">
        保存
      </button>
    </template>
  </AppModal>

  <AppModal
    :open="previewFile !== null"
    :title="previewFile ? `预览 ${previewFile.name}` : '预览'"
    wide
    @close="closePreview"
  >
    <p v-if="previewError" class="error-line">{{ previewError }}</p>
    <div id="onlyoffice-editor" class="onlyoffice"></div>
  </AppModal>

  <AppModal
    :open="watchFile !== null"
    :title="watchFile ? `播放 ${watchFile.name}` : '播放'"
    wide
    @close="closePlayback"
  >
    <p v-if="playbackError" class="error-line">{{ playbackError }}</p>
    <div class="video-wrap">
      <video ref="videoElement" controls playsinline></video>
    </div>
  </AppModal>
</template>
