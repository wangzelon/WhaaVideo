<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, ref, watch } from "vue";
import ConfirmDialog from "../components/ConfirmDialog.vue";
import DirectoryPicker from "../components/DirectoryPicker.vue";
import AppModal from "../components/AppModal.vue";
import { ApiError, administrator, api, downloadOriginal, inlineImage, inlineText, token } from "../api";
import type {
  DirectoryChoice,
  LibraryFile,
  OnlyOfficeConfigResponse,
  OnlyOfficeInstance,
} from "../types";

const props = defineProps<{ filter: DirectoryChoice | null }>();
const emit = defineEmits<{
  notice: [message: string];
  clearFilter: [];
}>();

const files = ref<LibraryFile[]>([]);
const loading = ref(false);
const busy = ref(false);
const error = ref("");
const searching = ref(false);
const searchText = ref("");
const query = ref("");

const rootChoice: DirectoryChoice = { id: "root", name: "根目录" };
const uploadTarget = ref<DirectoryChoice>({ ...rootChoice });
const uploadPickerOpen = ref(false);
const fileInput = ref<HTMLInputElement | null>(null);
const uploadStatus = ref("");

const PAGE_SIZE_OPTIONS = [10, 20, 50, 100];
const storedPageSize = Number(localStorage.getItem("whaa-page-size"));
const pageSize = ref(
  PAGE_SIZE_OPTIONS.includes(storedPageSize) ? storedPageSize : 10,
);
const page = ref(0);
const total = ref(0);
const searchResults = ref<LibraryFile[] | null>(null);
const pageCount = computed(() =>
  Math.max(1, Math.ceil(total.value / pageSize.value)),
);

function changePageSize(): void {
  localStorage.setItem("whaa-page-size", String(pageSize.value));
  page.value = 0;
  if (searching.value) {
    applySearchPage();
    return;
  }
  void load();
}

const renameTarget = ref<LibraryFile | null>(null);
const renameName = ref("");
const moveTarget = ref<LibraryFile | null>(null);
const deleteTarget = ref<LibraryFile | null>(null);
const tagsFile = ref<LibraryFile | null>(null);
const tagsText = ref("");

const previewFile = ref<LibraryFile | null>(null);
const previewError = ref("");
const imageFile = ref<LibraryFile | null>(null);
const imageUrl = ref("");
const imageError = ref("");
const textFile = ref<LibraryFile | null>(null);
const textContent = ref("");
const textError = ref("");
const htmlFile = ref<LibraryFile | null>(null);
const htmlContent = ref<string | null>(null);
const htmlError = ref("");
const watchFile = ref<LibraryFile | null>(null);
const playbackError = ref("");
const videoElement = ref<HTMLVideoElement | null>(null);
const bufferPercent = ref(0);
const bufferLabel = ref("正在加载…");
const showBufferOverlay = ref(false);

let onlyOfficeInstance: OnlyOfficeInstance | null = null;
let hlsPlayer: { destroy(): void } | null = null;
let playbackGeneration = 0;
let pollTimer: number | undefined;
let bufferTimer: number | undefined;
let bufferElement: HTMLVideoElement | null = null;
const onBufferRefresh = () => updateBufferUi();

const uploadDirectory = computed(() => uploadTarget.value.id);

function chooseFile(): void {
  fileInput.value?.click();
}

function choseUploadDirectory(choice: DirectoryChoice): void {
  uploadTarget.value = choice;
  uploadPickerOpen.value = false;
}

function messageOf(caught: unknown, fallback: string): string {
  return caught instanceof ApiError ? caught.message : fallback;
}

interface FilePage {
  files: LibraryFile[];
  total: number;
  page: number;
  size: number;
}

async function load(): Promise<void> {
  loading.value = true;
  error.value = "";
  try {
    const query = `page=${page.value}&size=${pageSize.value}`;
    const path = props.filter
      ? `/files?${query}&directoryId=${encodeURIComponent(props.filter.id)}`
      : `/files?${query}`;
    const body = await api.get<FilePage>(path);
    files.value = body.files;
    total.value = body.total;
    searching.value = false;
    searchResults.value = null;
    schedulePoll();
  } catch (caught) {
    error.value = messageOf(caught, "文件没有加载");
  } finally {
    loading.value = false;
  }
}

async function goPage(next: number): Promise<void> {
  const bounded = Math.min(Math.max(next, 0), pageCount.value - 1);
  if (bounded === page.value) return;
  page.value = bounded;
  if (searching.value) {
    applySearchPage();
    return;
  }
  await load();
}

function applySearchPage(): void {
  const all = searchResults.value ?? [];
  total.value = all.length;
  files.value = all.slice(
    page.value * pageSize.value,
    (page.value + 1) * pageSize.value,
  );
  schedulePoll();
}

async function refresh(): Promise<void> {
  if (searching.value) {
    loading.value = true;
    error.value = "";
    try {
      const body = await api.get<{ files: LibraryFile[] }>(
        `/search?text=${encodeURIComponent(searchText.value)}`,
      );
      searchResults.value = body.files;
      applySearchPage();
    } catch (caught) {
      error.value = messageOf(caught, "搜索结果没有刷新");
    } finally {
      loading.value = false;
    }
    return;
  }
  await load();
}

const MAX_UPLOAD_BYTES = 5 * 1024 * 1024 * 1024;

async function upload(event: Event): Promise<void> {
  const input = event.target as HTMLInputElement;
  const chosen = Array.from(input.files ?? []);
  input.value = "";
  if (!chosen.length) return;

  error.value = "";
  const oversized = chosen.find((file) => file.size > MAX_UPLOAD_BYTES);
  if (oversized) {
    error.value = `“${oversized.name}”超过 5 GB，单个文件最大 5 GB`;
    return;
  }
  const totalBytes = chosen.reduce((sum, file) => sum + file.size, 0);
  if (totalBytes > MAX_UPLOAD_BYTES) {
    error.value = "这次选的文件加起来超过 5 GB，请分批上传";
    return;
  }

  busy.value = true;
  const failures: string[] = [];
  let uploaded = 0;
  try {
    for (const [index, file] of chosen.entries()) {
      uploadStatus.value = `正在上传 ${index + 1}/${chosen.length}：${file.name}`;
      try {
        await api.upload<LibraryFile>("/files", file, {
          directoryId: uploadDirectory.value,
        });
        uploaded += 1;
      } catch (caught) {
        failures.push(`${file.name}（${messageOf(caught, "没有入库")}）`);
      }
    }
    if (uploaded > 0) {
      page.value = 0;
      await refresh();
    }
    if (failures.length === 0) {
      emit(
        "notice",
        chosen.length === 1
          ? `“${chosen[0].name}”已入库到“${uploadTarget.value.name}”`
          : `${uploaded} 个文件已入库到“${uploadTarget.value.name}”`,
      );
    } else {
      error.value = `${uploaded} 个成功，${failures.length} 个失败：${failures.join("；")}`;
    }
  } finally {
    busy.value = false;
    uploadStatus.value = "";
  }
}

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
    searchResults.value = body.files;
    searching.value = true;
    searchText.value = text;
    page.value = 0;
    applySearchPage();
  } catch (caught) {
    error.value = messageOf(caught, "没有搜到");
  } finally {
    loading.value = false;
  }
}

function clearSearch(): void {
  query.value = "";
  searchText.value = "";
  searchResults.value = null;
  page.value = 0;
  void load();
}

function openRename(file: LibraryFile): void {
  renameTarget.value = file;
  renameName.value = file.name;
}

async function rename(): Promise<void> {
  const target = renameTarget.value;
  const name = renameName.value.trim();
  if (!target || !name) return;
  busy.value = true;
  try {
    await api.patch(`/files/${target.id}`, { name });
    renameTarget.value = null;
    emit("notice", "已改名");
    await refresh();
  } catch (caught) {
    error.value = messageOf(caught, "没有改名");
    renameTarget.value = null;
  } finally {
    busy.value = false;
  }
}

async function moved(choice: { id: string; name: string }): Promise<void> {
  const target = moveTarget.value;
  if (!target) return;
  busy.value = true;
  try {
    await api.patch(`/files/${target.id}`, { directoryId: choice.id });
    emit("notice", `已移到“${choice.name}”`);
    moveTarget.value = null;
    await refresh();
  } catch (caught) {
    error.value = messageOf(caught, "没有移动");
    moveTarget.value = null;
  } finally {
    busy.value = false;
  }
}

async function confirmDelete(): Promise<void> {
  const target = deleteTarget.value;
  if (!target) return;
  busy.value = true;
  try {
    await api.delete(`/files/${target.id}`);
    deleteTarget.value = null;
    emit("notice", "已删除");
    await refresh();
    if (files.value.length === 0 && page.value > 0) {
      page.value -= 1;
      await refresh();
    }
  } catch (caught) {
    error.value = messageOf(caught, "没有删除");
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

async function openPreview(file: LibraryFile): Promise<void> {
  error.value = "";
  if (file.image) {
    await openImage(file);
    return;
  }
  if (file.text) {
    await openText(file);
    return;
  }
  if (file.html) {
    await openHtml(file);
    return;
  }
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

async function openImage(file: LibraryFile): Promise<void> {
  closeImage();
  imageFile.value = file;
  imageError.value = "";
  try {
    const blob = await inlineImage(file.id);
    imageUrl.value = URL.createObjectURL(blob);
  } catch (caught) {
    imageError.value = messageOf(caught, "图片没有加载");
  }
}

async function openText(file: LibraryFile): Promise<void> {
  closeText();
  textFile.value = file;
  textError.value = "";
  try {
    textContent.value = await inlineText(file.id);
  } catch (caught) {
    textError.value = messageOf(caught, "文本没有加载");
  }
}

function closeText(): void {
  textContent.value = "";
  textFile.value = null;
  textError.value = "";
}

async function openHtml(file: LibraryFile): Promise<void> {
  closeHtml();
  htmlFile.value = file;
  htmlError.value = "";
  try {
    htmlContent.value = await inlineText(file.id);
  } catch (caught) {
    htmlError.value = messageOf(caught, "页面没有加载");
  }
}

function closeHtml(): void {
  htmlContent.value = null;
  htmlFile.value = null;
  htmlError.value = "";
}

function closeImage(): void {
  if (imageUrl.value) URL.revokeObjectURL(imageUrl.value);
  imageUrl.value = "";
  imageFile.value = null;
  imageError.value = "";
}

function closePreview(): void {
  onlyOfficeInstance?.destroyEditor();
  onlyOfficeInstance = null;
  previewFile.value = null;
  previewError.value = "";
}

function updateBufferUi(): void {
  const element = videoElement.value;
  if (!element) return;
  const duration = element.duration;
  if (!Number.isFinite(duration) || duration <= 0 || element.buffered.length === 0) {
    if (showBufferOverlay.value) {
      bufferLabel.value = "正在加载…";
      bufferPercent.value = 0;
    }
    return;
  }
  const bufferedEnd = element.buffered.end(element.buffered.length - 1);
  const ahead = Math.max(0, bufferedEnd - element.currentTime);
  const percent = Math.max(0, Math.min(100, (bufferedEnd / duration) * 100));
  bufferPercent.value = percent;
  bufferLabel.value =
    ahead < 1
      ? `缓冲中 ${percent.toFixed(0)}%`
      : `已缓冲 ${percent.toFixed(0)}% · 超前 ${Math.floor(ahead)} 秒`;
  // Keep overlay while the player is waiting or has less than ~8s buffered ahead.
  const waiting = element.readyState < 3 || element.seeking;
  showBufferOverlay.value = waiting || ahead < 8;
}

function startBufferMonitor(element: HTMLVideoElement): void {
  stopBufferMonitor();
  bufferElement = element;
  element.addEventListener("progress", onBufferRefresh);
  element.addEventListener("waiting", onBufferRefresh);
  element.addEventListener("playing", onBufferRefresh);
  element.addEventListener("timeupdate", onBufferRefresh);
  element.addEventListener("loadedmetadata", onBufferRefresh);
  bufferTimer = window.setInterval(onBufferRefresh, 500);
}

function stopBufferMonitor(): void {
  if (bufferTimer !== undefined) {
    window.clearInterval(bufferTimer);
    bufferTimer = undefined;
  }
  if (!bufferElement) return;
  bufferElement.removeEventListener("progress", onBufferRefresh);
  bufferElement.removeEventListener("waiting", onBufferRefresh);
  bufferElement.removeEventListener("playing", onBufferRefresh);
  bufferElement.removeEventListener("timeupdate", onBufferRefresh);
  bufferElement.removeEventListener("loadedmetadata", onBufferRefresh);
  bufferElement = null;
}

function destroyPlayer(): void {
  stopBufferMonitor();
  hlsPlayer?.destroy();
  hlsPlayer = null;
  // Do not call video.load() here: resetting the media element while a new
  // HLS attach is starting aborts in-flight playlist fetches (Network → 已取消).
  const element = videoElement.value;
  if (element) {
    element.pause();
    element.removeAttribute("src");
  }
}

async function openPlayback(file: LibraryFile): Promise<void> {
  error.value = "";
  playbackError.value = "";
  const generation = ++playbackGeneration;
  destroyPlayer();
  watchFile.value = file;
  bufferPercent.value = 0;
  bufferLabel.value = "正在加载…";
  showBufferOverlay.value = true;
  await nextTick();
  if (generation !== playbackGeneration) return;
  try {
    const { default: HlsLibrary } = await import("hls.js");
    if (generation !== playbackGeneration) return;
    if (!HlsLibrary.isSupported()) {
      playbackError.value = "当前浏览器不支持 HLS 播放";
      return;
    }
    const element = videoElement.value;
    if (!element) {
      playbackError.value = "播放器暂时不可用";
      return;
    }
    element.preload = "auto";
    // Prefer filling the forward buffer as fast as the network allows (VOD).
    // Keep XHR (not progressive Fetch): xhrSetup auth is reliable, and FetchLoader
    // aborts showed up as canceled index.m3u8 requests in the admin modal.
    const player = new HlsLibrary({
      enableWorker: true,
      lowLatencyMode: false,
      backBufferLength: 90,
      maxBufferLength: 180,
      maxMaxBufferLength: 900,
      maxBufferSize: 250 * 1000 * 1000,
      maxBufferHole: 0.5,
      highBufferWatchdogPeriod: 1,
      nudgeMaxRetry: 5,
      startFragPrefetch: true,
      testBandwidth: true,
      progressive: false,
      autoStartLoad: true,
      fragLoadingTimeOut: 120,
      manifestLoadingTimeOut: 30,
      levelLoadingTimeOut: 30,
      xhrSetup(xhr) {
        xhr.setRequestHeader("Authorization", `Bearer ${token.value}`);
      },
    });
    hlsPlayer = player;
    let networkRetries = 0;
    player.on(HlsLibrary.Events.ERROR, (_event, data) => {
      if (generation !== playbackGeneration) return;
      if (!data.fatal) return;
      if (data.type === HlsLibrary.ErrorTypes.NETWORK_ERROR && networkRetries < 2) {
        networkRetries += 1;
        player.startLoad();
        return;
      }
      if (data.type === HlsLibrary.ErrorTypes.MEDIA_ERROR) {
        player.recoverMediaError();
        return;
      }
      playbackError.value = "视频播放中断";
      destroyPlayer();
    });
    player.on(HlsLibrary.Events.FRAG_BUFFERED, () => updateBufferUi());
    player.on(HlsLibrary.Events.FRAG_LOADED, () => updateBufferUi());
    player.on(HlsLibrary.Events.MANIFEST_PARSED, () => {
      void element.play().catch(() => {
        // Autoplay may be blocked until the user presses play on the controls.
      });
    });
    player.loadSource(`/files/${file.id}/playback/index.m3u8`);
    player.attachMedia(element);
    startBufferMonitor(element);
  } catch {
    if (generation === playbackGeneration) {
      playbackError.value = "播放器暂时不可用";
    }
  }
}

function closePlayback(): void {
  playbackGeneration += 1;
  destroyPlayer();
  watchFile.value = null;
  playbackError.value = "";
  showBufferOverlay.value = false;
  bufferPercent.value = 0;
  bufferLabel.value = "正在加载…";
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

watch(
  () => props.filter,
  (filter) => {
    uploadTarget.value = filter ? { ...filter } : { ...rootChoice };
    page.value = 0;
    query.value = "";
    searchText.value = "";
    searchResults.value = null;
    void load();
  },
);

onBeforeUnmount(() => {
  if (pollTimer !== undefined) window.clearInterval(pollTimer);
  closePreview();
  closeImage();
  closeText();
  closeHtml();
  closePlayback();
});

void load();
</script>

<template>
  <section class="panel">
    <header class="panel-head">
      <div class="row">
        <h2>资源库</h2>
        <span v-if="filter" class="badge">
          只看：{{ filter.name }}
          <button class="link-button" type="button" @click="$emit('clearFilter')">全部</button>
        </span>
        <span v-if="searching" class="badge">搜索结果：{{ searchText }}</span>
      </div>
      <div class="row">
        <button v-if="searching" class="btn" type="button" @click="clearSearch">清除搜索</button>
        <button class="btn" type="button" :disabled="loading" @click="refresh">刷新</button>
      </div>
    </header>

    <div class="panel-body stack">
      <div class="toolbar">
        <template v-if="administrator">
          <button class="btn" type="button" @click="uploadPickerOpen = true">
            上传位置：{{ uploadTarget.name }}
          </button>
          <button
            class="btn btn-primary"
            type="button"
            :disabled="busy"
            title="可以多选；单个文件最大 5 GB，一次最多 5 GB"
            @click="chooseFile"
          >
            上传文件
          </button>
          <span class="muted small">可多选 · 单个文件最大 5 GB</span>
          <input ref="fileInput" type="file" multiple hidden @change="upload" />
        </template>
        <form class="search" @submit.prevent="runSearch">
          <input v-model="query" placeholder="按文件名或标签搜索整棵树" aria-label="搜索" />
          <button class="btn" type="submit">搜索</button>
        </form>
      </div>

      <p v-if="uploadStatus" class="muted small">{{ uploadStatus }}</p>
      <p v-if="error" class="error-line">{{ error }}</p>
      <p v-if="loading" class="muted">加载中…</p>

      <div v-if="files.length" class="table-wrap">
        <table class="table">
          <thead>
            <tr>
              <th>文件</th>
              <th>所在目录</th>
              <th>标签</th>
              <th>入库时间</th>
              <th>操作</th>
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
              <td class="muted small path">{{ file.directoryPath }}</td>
              <td>
                <div class="chips">
                  <span v-for="tag in file.tags" :key="tag" class="badge muted">{{ tag }}</span>
                </div>
              </td>
              <td class="muted small time">{{ formatTime(file.ingestedAt) }}</td>
              <td>
                <div class="actions">
                  <button
                    v-if="file.previewable || file.image || file.text || file.html"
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
                    <button class="btn btn-quiet" type="button" @click="openRename(file)">
                      改名
                    </button>
                    <button class="btn btn-quiet" type="button" @click="moveTarget = file">
                      移动
                    </button>
                    <button class="btn btn-quiet" type="button" @click="download(file)">
                      下载原件
                    </button>
                    <button
                      class="btn btn-quiet danger"
                      type="button"
                      @click="deleteTarget = file"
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

      <p v-if="!loading && total === 0" class="empty">
        {{ searching ? "没有符合的文件" : filter ? "这个目录里还没有文件" : "库里还没有文件" }}
      </p>

      <div v-if="total > 0" class="pagination">
        <label class="page-size">
          每页
          <select v-model.number="pageSize" @change="changePageSize">
            <option v-for="option in PAGE_SIZE_OPTIONS" :key="option" :value="option">
              {{ option }} 条
            </option>
          </select>
        </label>
        <button
          class="btn"
          type="button"
          :disabled="loading || page === 0"
          @click="goPage(page - 1)"
        >
          上一页
        </button>
        <span class="muted small">
          第 {{ page + 1 }} / {{ pageCount }} 页 · 共 {{ total }} 个
        </span>
        <button
          class="btn"
          type="button"
          :disabled="loading || page >= pageCount - 1"
          @click="goPage(page + 1)"
        >
          下一页
        </button>
      </div>
    </div>
  </section>

  <AppModal
    :open="renameTarget !== null"
    title="重命名文件"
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
    @close="moveTarget = null"
    @select="moved"
  />

  <DirectoryPicker
    :open="uploadPickerOpen"
    title="选择上传位置"
    @close="uploadPickerOpen = false"
    @select="choseUploadDirectory"
  />

  <ConfirmDialog
    :open="deleteTarget !== null"
    :title="deleteTarget ? `删除“${deleteTarget.name}”？` : '删除'"
    message="原件和已经生成的可观看版本会一起去掉。"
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
    expandable
    @close="closePreview"
  >
    <p v-if="previewError" class="error-line">{{ previewError }}</p>
    <div id="onlyoffice-editor" class="onlyoffice"></div>
  </AppModal>

  <AppModal
    :open="imageFile !== null"
    :title="imageFile ? `预览 ${imageFile.name}` : '预览'"
    wide
    expandable
    @close="closeImage"
  >
    <p v-if="imageError" class="error-line">{{ imageError }}</p>
    <div class="image-view">
      <img v-if="imageUrl" :src="imageUrl" :alt="imageFile?.name ?? '图片预览'" />
      <p v-else class="muted">正在加载图片…</p>
    </div>
  </AppModal>

  <AppModal
    :open="textFile !== null"
    :title="textFile ? `预览 ${textFile.name}` : '预览'"
    wide
    expandable
    @close="closeText"
  >
    <p v-if="textError" class="error-line">{{ textError }}</p>
    <pre v-else class="text-view">{{ textContent || "正在加载文本…" }}</pre>
  </AppModal>

  <AppModal
    :open="htmlFile !== null"
    :title="htmlFile ? `预览 ${htmlFile.name}` : '预览'"
    wide
    expandable
    @close="closeHtml"
  >
    <p v-if="htmlError" class="error-line">{{ htmlError }}</p>
    <iframe
      v-else-if="htmlContent !== null"
      class="html-view"
      :srcdoc="htmlContent"
      sandbox="allow-scripts allow-forms allow-popups"
      referrerpolicy="no-referrer"
      :title="htmlFile?.name ?? 'HTML 预览'"
    ></iframe>
    <p v-else class="muted">正在加载页面…</p>
  </AppModal>

  <AppModal
    :open="watchFile !== null"
    :title="watchFile ? `播放 ${watchFile.name}` : '播放'"
    wide
    @close="closePlayback"
  >
    <p v-if="playbackError" class="error-line">{{ playbackError }}</p>
    <div class="video-wrap">
      <video ref="videoElement" controls playsinline preload="auto"></video>
      <div v-if="showBufferOverlay && !playbackError" class="video-buffer-overlay">
        <div class="progress-track video-buffer-track">
          <div class="progress-fill" :style="{ width: `${bufferPercent}%` }"></div>
        </div>
        <span class="video-buffer-label">{{ bufferLabel }}</span>
      </div>
    </div>
  </AppModal>
</template>
