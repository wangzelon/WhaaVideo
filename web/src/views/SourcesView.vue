<script setup lang="ts">
import { onBeforeUnmount, ref } from "vue";
import AppModal from "../components/AppModal.vue";
import ConfirmDialog from "../components/ConfirmDialog.vue";
import DirectoryPicker from "../components/DirectoryPicker.vue";
import { ApiError, api } from "../api";
import type { SourceDownloadProgress, SourceItem, SourceProgress } from "../types";

const emit = defineEmits<{ notice: [message: string] }>();

interface SourceForm {
  name: string;
  sourceText: string;
  page: boolean;
  kind: "VIDEO" | "ARTICLE";
  documentFormat: "pdf" | "docx";
  cycleHours: string | number;
  directoryId: string;
  directoryName: string;
}

interface CookiesStatus {
  present: boolean;
  sizeBytes: number;
  updatedAt: string;
}

const sources = ref<SourceItem[]>([]);
const cookies = ref<CookiesStatus>({ present: false, sizeBytes: 0, updatedAt: "" });
const loading = ref(false);
const cookiesBusy = ref(false);
const busy = ref(false);
/** Source id whose execute request is in flight (does not block other sources). */
const startingId = ref<string | null>(null);
const error = ref("");

const editorOpen = ref(false);
const editing = ref<SourceItem | null>(null);
const form = ref<SourceForm>(blankForm());

const pickerOpen = ref(false);
const resultTarget = ref<SourceItem | null>(null);
const deleteTarget = ref<SourceItem | null>(null);
const clearCookiesOpen = ref(false);
const cookiesFileInput = ref<HTMLInputElement | null>(null);

let timer: number | undefined;

function blankForm(): SourceForm {
  return {
    name: "",
    sourceText: "",
    page: false,
    kind: "VIDEO",
    documentFormat: "docx",
    cycleHours: "",
    directoryId: "root",
    directoryName: "根目录",
  };
}

function kindOf(source: SourceItem): "VIDEO" | "ARTICLE" {
  return source.kind === "ARTICLE" ? "ARTICLE" : "VIDEO";
}

function formatOf(source: SourceItem): "pdf" | "docx" {
  return source.documentFormat === "pdf" ? "pdf" : "docx";
}

function kindLabel(source: SourceItem): string {
  if (kindOf(source) === "ARTICLE") {
    return formatOf(source) === "pdf" ? "文章 · PDF" : "文章 · Word";
  }
  return source.page ? "视频 · 页面" : "视频 · 直链";
}

function messageOf(caught: unknown, fallback: string): string {
  return caught instanceof ApiError ? caught.message : fallback;
}

async function load(quiet = false): Promise<void> {
  if (!quiet) loading.value = true;
  if (!quiet) error.value = "";
  try {
    const body = await api.get<{ sources: SourceItem[] }>("/sources");
    sources.value = body.sources;
    if (resultTarget.value) {
      const latest = body.sources.find((item) => item.id === resultTarget.value?.id);
      if (latest) resultTarget.value = latest;
    }
    schedule();
  } catch (caught) {
    error.value = messageOf(caught, "来源没有加载");
  } finally {
    if (!quiet) loading.value = false;
  }
}

async function loadCookies(): Promise<void> {
  try {
    cookies.value = await api.get<CookiesStatus>("/ytdlp-cookies");
  } catch (caught) {
    error.value = messageOf(caught, "Cookie 状态没有加载");
  }
}

async function onCookiesPicked(event: Event): Promise<void> {
  const input = event.target as HTMLInputElement;
  const file = input.files?.[0];
  input.value = "";
  if (!file) return;
  cookiesBusy.value = true;
  error.value = "";
  try {
    cookies.value = await api.upload<CookiesStatus>("/ytdlp-cookies", file);
    emit("notice", "Cookie 文件已上传，仅用于 yt-dlp");
  } catch (caught) {
    error.value =
      caught instanceof ApiError && caught.status === 400
        ? "Cookie 文件格式不对，请上传 Netscape cookies.txt"
        : messageOf(caught, "Cookie 没有上传");
  } finally {
    cookiesBusy.value = false;
  }
}

async function clearCookies(): Promise<void> {
  cookiesBusy.value = true;
  error.value = "";
  try {
    await api.delete("/ytdlp-cookies");
    clearCookiesOpen.value = false;
    emit("notice", "Cookie 文件已清除");
    await loadCookies();
  } catch (caught) {
    error.value = messageOf(caught, "Cookie 没有清除");
    clearCookiesOpen.value = false;
  } finally {
    cookiesBusy.value = false;
  }
}

function cookiesLabel(): string {
  if (!cookies.value.present) return "未上传";
  const when = cookies.value.updatedAt ? formatTime(cookies.value.updatedAt) : "—";
  return `已上传（${cookies.value.sizeBytes} 字节，${when}）`;
}

function schedule(): void {
  const running = sources.value.some((source) => source.running);
  if (!running) {
    if (timer !== undefined) {
      window.clearInterval(timer);
      timer = undefined;
    }
    return;
  }
  if (timer !== undefined) return;
  timer = window.setInterval(() => {
    void load(true);
  }, 2000);
}

function progressPercent(
  progress: SourceProgress | SourceDownloadProgress | null | undefined,
): number {
  if (!progress) return 0;
  if (typeof progress.percent === "number" && Number.isFinite(progress.percent)) {
    return Math.max(0, Math.min(100, progress.percent));
  }
  if ("doneCount" in progress && progress.totalCount > 0) {
    return Math.max(0, Math.min(100, (progress.doneCount / progress.totalCount) * 100));
  }
  return 0;
}

function progressLabel(
  progress: SourceProgress | SourceDownloadProgress | null | undefined,
): string {
  if (!progress) return "执行中";
  const parts: string[] = [];
  if (progress.message) parts.push(progress.message);
  if (typeof progress.percent === "number" && Number.isFinite(progress.percent)) {
    parts.push(`${progress.percent.toFixed(1)}%`);
  }
  if (progress.speed) parts.push(progress.speed);
  if (progress.eta) parts.push(`剩余 ${progress.eta}`);
  return parts.join(" · ") || "执行中";
}

function activeDownloads(progress: SourceProgress | null | undefined): SourceDownloadProgress[] {
  return progress?.downloads?.length ? progress.downloads : [];
}

function shortUrl(value: string): string {
  if (!value) return "";
  return value.length > 64 ? `${value.slice(0, 64)}…` : value;
}

function cycleLabel(source: SourceItem): string {
  if (!source.cycleMinutes) return "不重复";
  const hours = source.cycleMinutes / 60;
  return `每 ${Number.isInteger(hours) ? hours : hours.toFixed(1)} 小时`;
}

function formatTime(value: string): string {
  if (!value) return "—";
  const parsed = new Date(value);
  if (Number.isNaN(parsed.getTime())) return value;
  return parsed.toLocaleString("zh-CN", { dateStyle: "short", timeStyle: "short" });
}

function openCreate(): void {
  editing.value = null;
  form.value = blankForm();
  editorOpen.value = true;
}

function openEdit(source: SourceItem): void {
  editing.value = source;
  form.value = {
    name: source.name,
    sourceText: source.sourceText,
    page: source.page,
    kind: kindOf(source),
    documentFormat: formatOf(source),
    cycleHours: source.cycleMinutes ? String(source.cycleMinutes / 60) : "",
    directoryId: source.directoryId,
    directoryName: source.directoryName,
  };
  editorOpen.value = true;
}

function choseDirectory(choice: { id: string; name: string }): void {
  form.value.directoryId = choice.id;
  form.value.directoryName = choice.name;
  pickerOpen.value = false;
}

async function save(): Promise<void> {
  const name = form.value.name.trim();
  const sourceText = form.value.sourceText.trim();
  const article = form.value.kind === "ARTICLE";
  if (!name) {
    error.value = "请填写来源名称";
    return;
  }
  if (!sourceText) {
    error.value = article ? "请填写文章地址，每行一个" : "请填写页面地址或视频直链";
    return;
  }
  const rawHours = String(form.value.cycleHours).trim();
  const hours = rawHours === "" ? null : Number(rawHours);
  if (hours !== null && (!Number.isFinite(hours) || hours < 1)) {
    error.value = "周期至少为 1 小时，留空表示不重复";
    return;
  }
  const body = {
    name,
    sourceText,
    page: article ? false : form.value.page,
    kind: form.value.kind,
    documentFormat: article ? form.value.documentFormat : null,
    directoryId: form.value.directoryId,
    cycleMinutes: hours === null ? null : Math.round(hours * 60),
  };
  busy.value = true;
  error.value = "";
  try {
    if (editing.value) {
      await api.put(`/sources/${editing.value.id}`, body);
      emit("notice", "来源已保存");
    } else {
      await api.post("/sources", body);
      emit("notice", "来源已创建");
    }
    editorOpen.value = false;
    await load();
  } catch (caught) {
    error.value =
      caught instanceof ApiError && caught.status === 400
        ? "来源没有保存：地址只能是 http 或 https，文章要选择 PDF 或 Word，周期不得短于 1 小时"
        : messageOf(caught, "来源没有保存");
    editorOpen.value = false;
  } finally {
    busy.value = false;
  }
}

async function execute(source: SourceItem): Promise<void> {
  startingId.value = source.id;
  error.value = "";
  try {
    await api.post(`/sources/${source.id}/executions`);
    emit("notice", `“${source.name}”已开始执行（会依次处理其中的全部地址）`);
    await load();
  } catch (caught) {
    error.value =
      caught instanceof ApiError && caught.status === 409
        ? `“${source.name}”正在执行中，同一来源会依次处理全部地址，请等结束后再点`
        : messageOf(caught, "来源没有开始执行");
  } finally {
    startingId.value = null;
  }
}

async function remove(): Promise<void> {
  const target = deleteTarget.value;
  if (!target) return;
  busy.value = true;
  try {
    await api.delete(`/sources/${target.id}`);
    deleteTarget.value = null;
    emit("notice", "来源已删除，已经入库的文件留在目录里");
    await load();
  } catch (caught) {
    error.value = messageOf(caught, "来源没有删除");
    deleteTarget.value = null;
  } finally {
    busy.value = false;
  }
}

onBeforeUnmount(() => {
  if (timer !== undefined) window.clearInterval(timer);
});

void load();
void loadCookies();
</script>

<template>
  <section class="panel">
    <header class="panel-head">
      <h2>数据来源</h2>
      <div class="row">
        <button class="btn" type="button" :disabled="loading" @click="() => load()">刷新</button>
        <button class="btn btn-primary" type="button" @click="openCreate">新建来源</button>
      </div>
    </header>
    <div class="panel-body stack">
      <p v-if="error" class="error-line">{{ error }}</p>
      <p v-if="loading" class="muted">加载中…</p>
      <div v-if="sources.length" class="table-wrap">
        <table class="table">
          <thead>
            <tr>
              <th>名称</th>
              <th>目标目录</th>
              <th>周期</th>
              <th>下次执行</th>
              <th>上次执行</th>
              <th>入库</th>
              <th>状态</th>
              <th>操作</th>
            </tr>
          </thead>
          <tbody>
            <tr v-for="source in sources" :key="source.id">
              <td class="name">
                {{ source.name }}
                <div class="muted small">{{ kindLabel(source) }}</div>
              </td>
              <td>{{ source.directoryName }}</td>
              <td>{{ cycleLabel(source) }}</td>
              <td class="muted small">{{ formatTime(source.nextRunAt) }}</td>
              <td class="muted small">{{ formatTime(source.lastFinishedAt) }}</td>
              <td>{{ source.lastImportedCount }}</td>
              <td>
                <div v-if="source.running" class="source-progress">
                  <div class="source-progress-meta">
                    <span class="badge warn">执行中</span>
                    <span
                      v-if="!activeDownloads(source.progress).length"
                      class="muted small"
                    >{{ progressLabel(source.progress) }}</span>
                    <span
                      v-else-if="source.progress?.totalCount"
                      class="muted small"
                    >{{ source.progress.doneCount }}/{{ source.progress.totalCount }}</span>
                  </div>
                  <template v-if="activeDownloads(source.progress).length">
                    <div
                      v-for="lane in activeDownloads(source.progress)"
                      :key="lane.index"
                      class="source-progress-lane"
                    >
                      <div class="source-progress-meta">
                        <span class="muted small">{{ progressLabel(lane) }}</span>
                      </div>
                      <div
                        class="progress-track"
                        :title="lane.currentAddress || '执行中'"
                      >
                        <div
                          class="progress-fill"
                          :style="{ width: `${progressPercent(lane)}%` }"
                        ></div>
                      </div>
                      <div
                        v-if="lane.currentAddress"
                        class="muted small source-progress-url"
                        :title="lane.currentAddress"
                      >
                        {{ shortUrl(lane.currentAddress) }}
                      </div>
                    </div>
                  </template>
                  <template v-else>
                    <div
                      class="progress-track"
                      :title="source.progress?.currentAddress || '执行中'"
                    >
                      <div
                        class="progress-fill"
                        :style="{ width: `${progressPercent(source.progress)}%` }"
                      ></div>
                    </div>
                    <div
                      v-if="source.progress?.currentAddress"
                      class="muted small source-progress-url"
                      :title="source.progress.currentAddress"
                    >
                      {{ shortUrl(source.progress.currentAddress) }}
                    </div>
                  </template>
                </div>
                <span v-else-if="source.lastError" class="badge danger" :title="source.lastError">
                  有地址没拿到
                </span>
                <span v-else-if="source.lastFinishedAt" class="badge">正常</span>
                <span v-else class="badge muted">还没执行</span>
              </td>
              <td>
                <div class="actions">
                  <button
                    class="btn btn-quiet"
                    type="button"
                    :disabled="source.running || startingId === source.id"
                    @click="execute(source)"
                  >
                    {{ startingId === source.id ? "启动中…" : "执行" }}
                  </button>
                  <button class="btn btn-quiet" type="button" @click="resultTarget = source">
                    结果
                  </button>
                  <button class="btn btn-quiet" type="button" @click="openEdit(source)">
                    修改
                  </button>
                  <button
                    class="btn btn-quiet danger"
                    type="button"
                    @click="deleteTarget = source"
                  >
                    删除
                  </button>
                </div>
              </td>
            </tr>
          </tbody>
        </table>
      </div>
      <p v-else-if="!loading" class="empty">
        还没有来源。视频来源经 yt-dlp 入库；文章来源读取网页正文，总结成 PDF 或 Word 后入库。
      </p>
      <p class="muted small">
        视频地址经 yt-dlp 解析；播放列表/频道每次最多入库 100 条。文章来源每行一个网页，读出正文后总结成 PDF 或 Word，同一次最多 30 篇；同一地址不会重复入库，也不会替换已经入库的文件。一个来源点一次「执行」会依次处理其中全部地址，执行中不能重复点；不同来源可并行（默认最多 5
        个，可用 SOURCE_EXECUTION_CONCURRENCY 调整）。来源保存后不会自动执行；周期从一次执行的开始时间算起，最短 1
        小时。删除来源不会删除已经入库的文件。
      </p>
    </div>
  </section>

  <section class="panel">
    <header class="panel-head">
      <h2>yt-dlp Cookie</h2>
      <button class="btn" type="button" :disabled="cookiesBusy" @click="loadCookies">刷新</button>
    </header>
    <div class="panel-body stack">
      <p class="muted small">
        上传 Netscape 格式的 cookies.txt，供视频来源里需要登录的公开分享页使用（如部分小红书链接）。文章来源不使用这份 Cookie。Cookie
        等同登录态，有封号风险；过期后请重新导出上传。付费墙与 DRM 仍不支持。
      </p>
      <p>
        <strong>状态：</strong>{{ cookiesLabel() }}
      </p>
      <div class="row">
        <input
          ref="cookiesFileInput"
          type="file"
          accept=".txt,text/plain"
          hidden
          @change="onCookiesPicked"
        />
        <button
          class="btn btn-primary"
          type="button"
          :disabled="cookiesBusy"
          @click="cookiesFileInput?.click()"
        >
          上传 cookies.txt
        </button>
        <button
          class="btn btn-quiet danger"
          type="button"
          :disabled="cookiesBusy || !cookies.present"
          @click="clearCookiesOpen = true"
        >
          清除
        </button>
      </div>
    </div>
  </section>

  <AppModal
    :open="editorOpen"
    :title="editing ? `修改来源“${editing.name}”` : '新建来源'"
    @close="editorOpen = false"
  >
    <div class="stack">
      <label class="field">
        <span>来源名称</span>
        <input v-model="form.name" autofocus />
      </label>
      <label class="field">
        <span>类型</span>
        <select v-model="form.kind">
          <option value="VIDEO">视频</option>
          <option value="ARTICLE">文章</option>
        </select>
      </label>
      <label v-if="form.kind === 'VIDEO'" class="field-inline">
        <input v-model="form.page" type="checkbox" />
        <span>页面来源（单个视频、分享页或播放列表；经 yt-dlp，列表最多 100 条）</span>
      </label>
      <label v-else class="field">
        <span>总结后的文件</span>
        <select v-model="form.documentFormat">
          <option value="docx">Word（docx）</option>
          <option value="pdf">PDF</option>
        </select>
      </label>
      <label class="field">
        <span>{{
          form.kind === "ARTICLE"
            ? "文章地址（每行一个）"
            : form.page
              ? "页面地址"
              : "视频地址（每行一个，经 yt-dlp）"
        }}</span>
        <textarea
          v-model="form.sourceText"
          :rows="form.kind === 'ARTICLE' || !form.page ? 5 : 2"
          placeholder="https://"
        ></textarea>
      </label>
      <p v-if="form.kind === 'ARTICLE'" class="muted small">
        读取网页正文后入库。未配置总结服务时保存全文；配置 ARTICLE_SUMMARY_BASE_URL 后改用该接口生成摘要。生成 PDF 需要中文字体。同一地址再次执行会跳过。
      </p>
      <div class="row" style="align-items: flex-end">
        <label class="field" style="flex: 1 1 12rem">
          <span>重复执行间隔（小时，留空表示不重复）</span>
          <input v-model="form.cycleHours" type="number" min="1" step="1" placeholder="例如 24" />
        </label>
        <div class="field" style="flex: 1 1 12rem">
          <span>目标目录</span>
          <div class="row">
            <strong>{{ form.directoryName }}</strong>
            <button class="btn" type="button" @click="pickerOpen = true">选择目录</button>
          </div>
        </div>
      </div>
    </div>
    <template #footer>
      <button class="btn" type="button" @click="editorOpen = false">取消</button>
      <button class="btn btn-primary" type="button" :disabled="busy" @click="save">保存</button>
    </template>
  </AppModal>

  <DirectoryPicker
    :open="pickerOpen"
    title="选择来源的目标目录"
    @close="pickerOpen = false"
    @select="choseDirectory"
  />

  <AppModal
    :open="resultTarget !== null"
    :title="resultTarget ? `“${resultTarget.name}”的执行结果` : '执行结果'"
    @close="resultTarget = null"
  >
    <div v-if="resultTarget" class="stack">
      <p>
        <strong>状态：</strong>
        {{ resultTarget.running ? "执行中" : resultTarget.lastFinishedAt ? "上次执行已结束" : "还没执行过" }}
      </p>
      <div v-if="resultTarget.running && resultTarget.progress" class="source-progress">
        <template v-if="activeDownloads(resultTarget.progress).length">
          <div class="source-progress-meta">
            <span class="muted small">
              {{ resultTarget.progress.message || `下载中 ${resultTarget.progress.doneCount}/${resultTarget.progress.totalCount}` }}
            </span>
          </div>
          <div
            v-for="lane in activeDownloads(resultTarget.progress)"
            :key="lane.index"
            class="source-progress-lane"
          >
            <div class="source-progress-meta">
              <span class="muted small">{{ progressLabel(lane) }}</span>
            </div>
            <div class="progress-track">
              <div
                class="progress-fill"
                :style="{ width: `${progressPercent(lane)}%` }"
              ></div>
            </div>
            <p v-if="lane.currentAddress" class="muted small">
              {{ lane.currentAddress }}
            </p>
          </div>
        </template>
        <template v-else>
          <div class="source-progress-meta">
            <span class="muted small">{{ progressLabel(resultTarget.progress) }}</span>
          </div>
          <div class="progress-track">
            <div
              class="progress-fill"
              :style="{ width: `${progressPercent(resultTarget.progress)}%` }"
            ></div>
          </div>
          <p v-if="resultTarget.progress.currentAddress" class="muted small">
            {{ resultTarget.progress.currentAddress }}
          </p>
        </template>
      </div>
      <p><strong>开始：</strong>{{ formatTime(resultTarget.lastStartedAt) }}</p>
      <p><strong>结束：</strong>{{ formatTime(resultTarget.lastFinishedAt) }}</p>
      <p><strong>上次入库：</strong>{{ resultTarget.lastImportedCount }} 个文件</p>
      <div>
        <strong>没有拿到的地址：</strong>
        <p v-if="resultTarget.lastError" class="error" style="white-space: pre-wrap">
          {{ resultTarget.lastError }}
        </p>
        <p v-else class="muted">这次执行没有失败记录。</p>
      </div>
    </div>
    <template #footer>
      <button class="btn" type="button" @click="resultTarget = null">关闭</button>
    </template>
  </AppModal>

  <ConfirmDialog
    :open="deleteTarget !== null"
    :title="deleteTarget ? `删除来源“${deleteTarget.name}”？` : '删除来源'"
    message="已经入库的文件会留在原来的目录里。"
    confirm-label="删除"
    @cancel="deleteTarget = null"
    @confirm="remove"
  />

  <ConfirmDialog
    :open="clearCookiesOpen"
    title="清除 yt-dlp Cookie？"
    message="清除后需要登录的分享页将再次失败，直到重新上传。"
    confirm-label="清除"
    @cancel="clearCookiesOpen = false"
    @confirm="clearCookies"
  />
</template>
