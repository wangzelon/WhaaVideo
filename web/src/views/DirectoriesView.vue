<script setup lang="ts">
import { computed, ref } from "vue";
import ConfirmDialog from "../components/ConfirmDialog.vue";
import DirectoryPicker from "../components/DirectoryPicker.vue";
import AppModal from "../components/AppModal.vue";
import { ApiError, administrator, api } from "../api";
import type { DirectoryChoice, DirectoryItem, LibraryFile, Level } from "../types";

const emit = defineEmits<{
  notice: [message: string];
  viewFiles: [choice: DirectoryChoice];
}>();

interface DirectoryTarget {
  id: string;
  name: string;
}

const PAGE_SIZE_OPTIONS = [10, 20, 50, 100];
const storedPageSize = Number(localStorage.getItem("whaa-page-size"));

const path = ref<DirectoryItem[]>([]);
const children = ref<DirectoryItem[]>([]);
const files = ref<LibraryFile[]>([]);
const loading = ref(false);
const busy = ref(false);
const error = ref("");
const pageSize = ref(PAGE_SIZE_OPTIONS.includes(storedPageSize) ? storedPageSize : 10);
const directoryPage = ref(0);
const filePage = ref(0);

const directoryPageCount = computed(() =>
  Math.max(1, Math.ceil(children.value.length / pageSize.value)),
);
const filePageCount = computed(() =>
  Math.max(1, Math.ceil(files.value.length / pageSize.value)),
);
const visibleDirectories = computed(() => pageOf(children.value, directoryPage.value));
const visibleFiles = computed(() => pageOf(files.value, filePage.value));

function pageOf<T>(items: T[], page: number): T[] {
  const start = page * pageSize.value;
  return items.slice(start, start + pageSize.value);
}

function resetPages(): void {
  directoryPage.value = 0;
  filePage.value = 0;
}

function clampPages(): void {
  directoryPage.value = Math.min(directoryPage.value, directoryPageCount.value - 1);
  filePage.value = Math.min(filePage.value, filePageCount.value - 1);
}

function changePageSize(): void {
  localStorage.setItem("whaa-page-size", String(pageSize.value));
  resetPages();
}

function goDirectoryPage(next: number): void {
  directoryPage.value = Math.min(Math.max(next, 0), directoryPageCount.value - 1);
}

function goFilePage(next: number): void {
  filePage.value = Math.min(Math.max(next, 0), filePageCount.value - 1);
}

const createOpen = ref(false);
const newDirectoryName = ref("");
const renameTarget = ref<DirectoryTarget | null>(null);
const renameName = ref("");
const moveTarget = ref<DirectoryTarget | null>(null);
const deleteTarget = ref<DirectoryTarget | null>(null);

const opened = computed(() => (path.value.length ? path.value[path.value.length - 1] : null));

function messageOf(caught: unknown, fallback: string): string {
  return caught instanceof ApiError ? caught.message : fallback;
}

async function load(): Promise<void> {
  loading.value = true;
  error.value = "";
  try {
    const level = opened.value
      ? await api.get<Level>(`/directories/${opened.value.id}`)
      : await api.get<Level>("/directories/root");
    children.value = level.directories;
    files.value = level.files;
    clampPages();
  } catch (caught) {
    error.value = messageOf(caught, "目录没有加载");
  } finally {
    loading.value = false;
  }
}

function goHome(): void {
  path.value = [];
  resetPages();
  void load();
}

function goTo(index: number): void {
  path.value = path.value.slice(0, index + 1);
  resetPages();
  void load();
}

function open(directory: DirectoryItem): void {
  path.value = [...path.value, directory];
  resetPages();
  void load();
}

function showFilesOfThisLayer(): void {
  const current = opened.value;
  emit(
    "viewFiles",
    current ? { id: current.id, name: current.name } : { id: "root", name: "根目录" },
  );
}

function openCreate(): void {
  newDirectoryName.value = "";
  createOpen.value = true;
}

async function create(): Promise<void> {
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
    await load();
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

function openRename(target: DirectoryTarget): void {
  renameTarget.value = target;
  renameName.value = target.name;
}

async function rename(): Promise<void> {
  const target = renameTarget.value;
  const name = renameName.value.trim();
  if (!target || !name) return;
  busy.value = true;
  try {
    await api.patch(`/directories/${target.id}`, { name });
    renameTarget.value = null;
    if (opened.value?.id === target.id) {
      path.value = [...path.value.slice(0, -1), { id: target.id, name }];
    }
    emit("notice", "已改名");
    await load();
  } catch (caught) {
    error.value =
      caught instanceof ApiError && caught.status === 409
        ? "同一层已经有这个目录"
        : messageOf(caught, "目录没有改名");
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
    await api.patch(`/directories/${target.id}`, { parentId: choice.id });
    emit("notice", `已移到“${choice.name}”`);
    moveTarget.value = null;
    await load();
  } catch (caught) {
    error.value =
      caught instanceof ApiError && caught.status === 409
        ? "不能把目录移进它自己的下级"
        : messageOf(caught, "目录没有移动");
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
    await api.delete(`/directories/${target.id}`);
    deleteTarget.value = null;
    if (opened.value?.id === target.id) {
      path.value = path.value.slice(0, -1);
      resetPages();
    }
    emit("notice", "目录已删除");
    await load();
  } catch (caught) {
    error.value =
      caught instanceof ApiError && caught.status === 409
        ? "这个目录被来源指向，不能删除"
        : messageOf(caught, "目录没有删除");
    deleteTarget.value = null;
  } finally {
    busy.value = false;
  }
}

function formatTime(value: string): string {
  const parsed = new Date(value);
  if (Number.isNaN(parsed.getTime())) return value;
  return parsed.toLocaleString("zh-CN", { dateStyle: "short", timeStyle: "short" });
}

void load();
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
      </div>
      <div class="row">
        <button class="btn" type="button" @click="showFilesOfThisLayer">
          在资源库里看这一层
        </button>
        <button class="btn" type="button" :disabled="loading" @click="load">刷新</button>
      </div>
    </header>

    <div class="panel-body stack">
      <div v-if="administrator" class="toolbar">
        <button class="btn" type="button" @click="openCreate">新建目录</button>
        <template v-if="opened">
          <button class="btn" type="button" @click="openRename(opened)">重命名当前目录</button>
          <button class="btn btn-danger" type="button" @click="deleteTarget = opened">
            删除当前目录
          </button>
        </template>
      </div>

      <p v-if="error" class="error-line">{{ error }}</p>
      <p v-if="loading" class="muted">加载中…</p>

      <div>
        <h3 class="section-title">下级目录（{{ children.length }}）</h3>
        <div v-if="children.length" class="table-wrap">
          <table class="table">
            <thead>
              <tr>
                <th>目录</th>
                <th>操作</th>
              </tr>
            </thead>
            <tbody>
              <tr
                v-for="directory in visibleDirectories"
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
                        @click.stop="openRename(directory)"
                      >
                        改名
                      </button>
                      <button
                        class="btn btn-quiet"
                        type="button"
                        @click.stop="moveTarget = directory"
                      >
                        移动
                      </button>
                      <button
                        class="btn btn-quiet danger"
                        type="button"
                        @click.stop="deleteTarget = directory"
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
        <p v-else-if="!loading" class="empty">这一层没有下级目录</p>
        <div v-if="children.length" class="pagination">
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
            :disabled="loading || directoryPage === 0"
            @click="goDirectoryPage(directoryPage - 1)"
          >
            上一页
          </button>
          <span class="muted small">
            第 {{ directoryPage + 1 }} / {{ directoryPageCount }} 页 · 共 {{ children.length }} 个
          </span>
          <button
            class="btn"
            type="button"
            :disabled="loading || directoryPage >= directoryPageCount - 1"
            @click="goDirectoryPage(directoryPage + 1)"
          >
            下一页
          </button>
        </div>
      </div>

      <div>
        <h3 class="section-title">这一层的文件（{{ files.length }}）</h3>
        <div v-if="files.length" class="table-wrap">
          <table class="table">
            <thead>
              <tr>
                <th>文件</th>
                <th>标签</th>
                <th>入库时间</th>
              </tr>
            </thead>
            <tbody>
              <tr v-for="file in visibleFiles" :key="file.id">
                <td class="name">
                  {{ file.name }}
                  <span v-if="file.videoStatus === 'PENDING'" class="badge warn">转码中</span>
                  <span v-if="file.videoStatus === 'FAILED'" class="badge danger">转码失败</span>
                </td>
                <td>
                  <div class="chips">
                    <span v-for="tag in file.tags" :key="tag" class="badge muted">{{ tag }}</span>
                  </div>
                </td>
                <td class="muted small">{{ formatTime(file.ingestedAt) }}</td>
              </tr>
            </tbody>
          </table>
        </div>
        <p v-else-if="!loading" class="empty">这一层还没有文件</p>
        <div v-if="files.length" class="pagination">
          <label class="page-size">
            每页
            <select v-model.number="pageSize" @change="changePageSize">
              <option v-for="option in PAGE_SIZE_OPTIONS" :key="'file-' + option" :value="option">
                {{ option }} 条
              </option>
            </select>
          </label>
          <button
            class="btn"
            type="button"
            :disabled="loading || filePage === 0"
            @click="goFilePage(filePage - 1)"
          >
            上一页
          </button>
          <span class="muted small">
            第 {{ filePage + 1 }} / {{ filePageCount }} 页 · 共 {{ files.length }} 个
          </span>
          <button
            class="btn"
            type="button"
            :disabled="loading || filePage >= filePageCount - 1"
            @click="goFilePage(filePage + 1)"
          >
            下一页
          </button>
        </div>
      </div>
    </div>
  </section>

  <AppModal :open="createOpen" title="新建目录" @close="createOpen = false">
    <div class="stack">
      <label class="field">
        <span>目录名称</span>
        <input v-model="newDirectoryName" autofocus @keyup.enter="create" />
      </label>
      <p class="muted small">{{ opened ? `建在“${opened.name}”里` : "建在根目录" }}</p>
    </div>
    <template #footer>
      <button class="btn" type="button" @click="createOpen = false">取消</button>
      <button class="btn btn-primary" type="button" :disabled="busy" @click="create">创建</button>
    </template>
  </AppModal>

  <AppModal :open="renameTarget !== null" title="重命名目录" @close="renameTarget = null">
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
    :excluded-ids="moveTarget ? [moveTarget.id] : []"
    @close="moveTarget = null"
    @select="moved"
  />

  <ConfirmDialog
    :open="deleteTarget !== null"
    :title="deleteTarget ? `删除目录“${deleteTarget.name}”？` : '删除目录'"
    message="其中的下级目录和文件会一起删除。被来源指向的目录不能删除。"
    confirm-label="删除"
    @cancel="deleteTarget = null"
    @confirm="confirmDelete"
  />
</template>
