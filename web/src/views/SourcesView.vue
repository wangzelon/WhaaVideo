<script setup lang="ts">
import { onBeforeUnmount, ref } from "vue";
import AppModal from "../components/AppModal.vue";
import ConfirmDialog from "../components/ConfirmDialog.vue";
import DirectoryPicker from "../components/DirectoryPicker.vue";
import { ApiError, api } from "../api";
import type { SourceItem } from "../types";

const emit = defineEmits<{ notice: [message: string] }>();

interface SourceForm {
  name: string;
  sourceText: string;
  page: boolean;
  cycleHours: string | number;
  directoryId: string;
  directoryName: string;
}

interface ShareHostItem {
  id: string;
  host: string;
  label: string;
  enabled: boolean;
  createdAt: string;
}

const sources = ref<SourceItem[]>([]);
const shareHosts = ref<ShareHostItem[]>([]);
const loading = ref(false);
const hostsLoading = ref(false);
const busy = ref(false);
const error = ref("");

const editorOpen = ref(false);
const editing = ref<SourceItem | null>(null);
const form = ref<SourceForm>(blankForm());

const pickerOpen = ref(false);
const resultTarget = ref<SourceItem | null>(null);
const deleteTarget = ref<SourceItem | null>(null);
const hostDeleteTarget = ref<ShareHostItem | null>(null);

const hostForm = ref({ host: "", label: "", enabled: true });

let timer: number | undefined;

function blankForm(): SourceForm {
  return {
    name: "",
    sourceText: "",
    page: false,
    cycleHours: "",
    directoryId: "root",
    directoryName: "根目录",
  };
}

function messageOf(caught: unknown, fallback: string): string {
  return caught instanceof ApiError ? caught.message : fallback;
}

async function load(): Promise<void> {
  loading.value = true;
  error.value = "";
  try {
    const body = await api.get<{ sources: SourceItem[] }>("/sources");
    sources.value = body.sources;
    schedule();
  } catch (caught) {
    error.value = messageOf(caught, "来源没有加载");
  } finally {
    loading.value = false;
  }
}

async function loadShareHosts(): Promise<void> {
  hostsLoading.value = true;
  try {
    const body = await api.get<{ shareHosts: ShareHostItem[] }>("/share-hosts");
    shareHosts.value = body.shareHosts;
  } catch (caught) {
    error.value = messageOf(caught, "分享域名没有加载");
  } finally {
    hostsLoading.value = false;
  }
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
    void load();
  }, 4000);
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
  if (!name) {
    error.value = "请填写来源名称";
    return;
  }
  if (!sourceText) {
    error.value = "请填写页面地址或视频直链";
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
    page: form.value.page,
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
        ? "来源没有保存：地址只能是 http 或 https，周期不得短于 1 小时"
        : messageOf(caught, "来源没有保存");
    editorOpen.value = false;
  } finally {
    busy.value = false;
  }
}

async function execute(source: SourceItem): Promise<void> {
  busy.value = true;
  error.value = "";
  try {
    await api.post(`/sources/${source.id}/executions`);
    emit("notice", `“${source.name}”已开始执行`);
    await load();
  } catch (caught) {
    error.value =
      caught instanceof ApiError && caught.status === 409
        ? "这个来源正在执行"
        : messageOf(caught, "来源没有开始执行");
  } finally {
    busy.value = false;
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

async function addShareHost(): Promise<void> {
  const host = hostForm.value.host.trim();
  const label = hostForm.value.label.trim();
  if (!host) {
    error.value = "请填写域名";
    return;
  }
  if (!label) {
    error.value = "请填写展示名";
    return;
  }
  busy.value = true;
  error.value = "";
  try {
    await api.post("/share-hosts", {
      host,
      label,
      enabled: hostForm.value.enabled,
    });
    hostForm.value = { host: "", label: "", enabled: true };
    emit("notice", "分享域名已添加");
    await loadShareHosts();
  } catch (caught) {
    error.value =
      caught instanceof ApiError && caught.status === 409
        ? "这个域名已经存在"
        : caught instanceof ApiError && caught.status === 400
          ? "域名格式不对"
          : messageOf(caught, "分享域名没有添加");
  } finally {
    busy.value = false;
  }
}

async function toggleShareHost(item: ShareHostItem): Promise<void> {
  busy.value = true;
  error.value = "";
  try {
    await api.put(`/share-hosts/${item.id}`, {
      host: item.host,
      label: item.label,
      enabled: !item.enabled,
    });
    await loadShareHosts();
  } catch (caught) {
    error.value = messageOf(caught, "分享域名没有更新");
  } finally {
    busy.value = false;
  }
}

async function removeShareHost(): Promise<void> {
  const target = hostDeleteTarget.value;
  if (!target) return;
  busy.value = true;
  try {
    await api.delete(`/share-hosts/${target.id}`);
    hostDeleteTarget.value = null;
    emit("notice", "分享域名已删除");
    await loadShareHosts();
  } catch (caught) {
    error.value = messageOf(caught, "分享域名没有删除");
    hostDeleteTarget.value = null;
  } finally {
    busy.value = false;
  }
}

onBeforeUnmount(() => {
  if (timer !== undefined) window.clearInterval(timer);
});

void load();
void loadShareHosts();
</script>

<template>
  <section class="panel">
    <header class="panel-head">
      <h2>数据来源</h2>
      <div class="row">
        <button class="btn" type="button" :disabled="loading" @click="load">刷新</button>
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
                <div class="muted small">{{ source.page ? "页面来源" : "直链来源" }}</div>
              </td>
              <td>{{ source.directoryName }}</td>
              <td>{{ cycleLabel(source) }}</td>
              <td class="muted small">{{ formatTime(source.nextRunAt) }}</td>
              <td class="muted small">{{ formatTime(source.lastFinishedAt) }}</td>
              <td>{{ source.lastImportedCount }}</td>
              <td>
                <span v-if="source.running" class="badge warn">执行中</span>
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
                    :disabled="source.running || busy"
                    @click="execute(source)"
                  >
                    执行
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
        还没有来源。来源把一组视频直链或一个页面上的视频入库到选定目录。
      </p>
      <p class="muted small">
        公开分享页经 yt-dlp 入库，域名见下方配置。来源保存后不会自动执行；周期从一次执行的开始时间算起，最短 1 小时。删除来源不会删除已经入库的文件。
      </p>
    </div>
  </section>

  <section class="panel">
    <header class="panel-head">
      <h2>分享页域名</h2>
      <button class="btn" type="button" :disabled="hostsLoading" @click="loadShareHosts">刷新</button>
    </header>
    <div class="panel-body stack">
      <p class="muted small">
        命中且启用的域名会走 yt-dlp；其它页面仍扫 HTML 里的视频直链。
      </p>
      <div class="row" style="align-items: flex-end; flex-wrap: wrap; gap: 0.75rem">
        <label class="field" style="flex: 1 1 10rem">
          <span>域名</span>
          <input v-model="hostForm.host" placeholder="例如 douyin.com" />
        </label>
        <label class="field" style="flex: 1 1 8rem">
          <span>展示名</span>
          <input v-model="hostForm.label" placeholder="例如 抖音" />
        </label>
        <label class="field-inline" style="margin-bottom: 0.35rem">
          <input v-model="hostForm.enabled" type="checkbox" />
          <span>启用</span>
        </label>
        <button class="btn btn-primary" type="button" :disabled="busy" @click="addShareHost">
          添加
        </button>
      </div>
      <p v-if="hostsLoading" class="muted">加载中…</p>
      <div v-else-if="shareHosts.length" class="table-wrap">
        <table class="table">
          <thead>
            <tr>
              <th>域名</th>
              <th>展示名</th>
              <th>状态</th>
              <th>操作</th>
            </tr>
          </thead>
          <tbody>
            <tr v-for="item in shareHosts" :key="item.id">
              <td class="name">{{ item.host }}</td>
              <td>{{ item.label }}</td>
              <td>
                <span v-if="item.enabled" class="badge">启用</span>
                <span v-else class="badge muted">停用</span>
              </td>
              <td>
                <div class="actions">
                  <button
                    class="btn btn-quiet"
                    type="button"
                    :disabled="busy"
                    @click="toggleShareHost(item)"
                  >
                    {{ item.enabled ? "停用" : "启用" }}
                  </button>
                  <button
                    class="btn btn-quiet danger"
                    type="button"
                    @click="hostDeleteTarget = item"
                  >
                    删除
                  </button>
                </div>
              </td>
            </tr>
          </tbody>
        </table>
      </div>
      <p v-else class="empty">还没有分享域名。首次启动会写入默认平台域名。</p>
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
      <label class="field-inline">
        <input v-model="form.page" type="checkbox" />
        <span>页面来源（页内视频直链，或已配置域名的公开分享页经 yt-dlp）</span>
      </label>
      <label class="field">
        <span>{{ form.page ? "页面地址" : "视频直链（每行一个）" }}</span>
        <textarea
          v-model="form.sourceText"
          :rows="form.page ? 2 : 5"
          placeholder="https://"
        ></textarea>
      </label>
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
    :open="hostDeleteTarget !== null"
    :title="hostDeleteTarget ? `删除域名“${hostDeleteTarget.host}”？` : '删除域名'"
    message="删除后该域名不再走 yt-dlp，已有来源不受影响。"
    confirm-label="删除"
    @cancel="hostDeleteTarget = null"
    @confirm="removeShareHost"
  />
</template>
