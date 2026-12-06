<script setup lang="ts">
import { onMounted, onUnmounted, ref, watch } from "vue";
import AppBar from "../components/AppBar.vue";
import Dialog from "../components/Dialog.vue";
import Icon from "../components/Icon.vue";
import PullRefresh from "../components/PullRefresh.vue";
import { push, requestBack, stack } from "../nav";
import { api, ApiError, expireSession, failureMessage, isExpired } from "../session";
import { asRecords, asSource, type SourceItem } from "../types";
import { cycleLabel, formatInstant } from "../format";

const sources = ref<SourceItem[]>([]);
const loading = ref(true);
const error = ref("");
const notice = ref("");
const busyId = ref("");
const pendingDelete = ref<SourceItem | null>(null);
let poll = 0;

function schedule(): void {
  window.clearInterval(poll);
  poll = 0;
  if (!sources.value.some((source) => source.running)) return;
  poll = window.setInterval(() => void load(), 4000);
}

async function load(): Promise<void> {
  try {
    const data = await api.get("/sources");
    sources.value = asRecords(data.sources).map(asSource);
    loading.value = false;
    error.value = "";
    schedule();
  } catch (caught) {
    if (isExpired(caught)) {
      await expireSession();
      return;
    }
    error.value = failureMessage(caught);
    loading.value = false;
  }
}

async function execute(source: SourceItem): Promise<void> {
  busyId.value = source.id;
  error.value = "";
  notice.value = "";
  try {
    await api.post(`/sources/${source.id}/executions`);
    notice.value = "来源已开始执行";
    await load();
  } catch (caught) {
    if (isExpired(caught)) {
      await expireSession();
      return;
    }
    error.value = caught instanceof ApiError && caught.status === 409 ? "这个来源正在执行" : "来源没有开始执行";
  } finally {
    busyId.value = "";
  }
}

async function remove(): Promise<void> {
  const source = pendingDelete.value;
  pendingDelete.value = null;
  if (!source) return;
  try {
    await api.delete(`/sources/${source.id}`);
    await load();
  } catch (caught) {
    if (isExpired(caught)) {
      await expireSession();
      return;
    }
    error.value = "来源没有删除";
  }
}

onMounted(() => void load());
onUnmounted(() => window.clearInterval(poll));

watch(
  () => stack.value[stack.value.length - 1]?.key,
  () => {
    if (stack.value[stack.value.length - 1]?.name === "sources") void load();
  },
);
</script>

<template>
  <section class="overlay-page">
    <AppBar title="来源" back @back="requestBack">
      <button class="icon-btn" type="button" aria-label="刷新" @click="load"><Icon name="refresh" /></button>
    </AppBar>
    <PullRefresh :refreshing="loading && sources.length > 0" @refresh="load">
      <div v-if="loading && sources.length === 0" class="linear" />
      <div v-if="error" class="banner"><Icon name="error_outline" /><span>{{ error }}</span></div>
      <div v-if="notice" class="banner"><Icon name="info_outline" /><span>{{ notice }}</span></div>
      <div v-if="!loading && sources.length === 0" class="tile static">
        <Icon name="inbox" />
        <span class="grow">
          <span class="title">还没有来源</span>
          <span class="sub">视频来源经 yt-dlp 入库；文章来源把网页总结成 PDF 或 Word。</span>
        </span>
      </div>
      <article v-for="source in sources" :key="source.id" class="card">
        <div class="card-head">
          <h2>{{ source.name }}</h2>
          <span v-if="source.running" class="chip"><span class="spinner tiny" />执行中</span>
        </div>
        <p>{{ source.kind === "ARTICLE" ? (source.documentFormat === "pdf" ? "文章 · PDF" : "文章 · Word") : source.page ? "视频 · 页面" : "视频 · 直链" }}</p>
        <p>目录：{{ source.directoryName }}</p>
        <p>{{ cycleLabel(source.cycleMinutes) }}</p>
        <p v-if="source.nextRunAt">下次执行：{{ formatInstant(source.nextRunAt) }}</p>
        <p v-if="source.lastFinishedAt">
          上次执行：{{ formatInstant(source.lastFinishedAt) }}，入库 {{ source.lastImportedCount }} 个
        </p>
        <p v-if="source.lastError" class="error-text">{{ source.lastError }}</p>
        <p v-if="source.sourceText" class="clamp">
          {{
            source.kind === "ARTICLE"
              ? `文章地址：${source.sourceText}`
              : source.page
                ? `页面地址：${source.sourceText}`
                : source.sourceText
          }}
        </p>
        <div class="actions">
          <button class="btn tonal" type="button" :disabled="source.running || busyId === source.id" @click="execute(source)">
            <Icon name="play_arrow" :size="18" />执行
          </button>
          <button class="btn outlined" type="button" @click="push({ name: 'source-editor', source })">
            <Icon name="edit" :size="18" />修改
          </button>
          <button class="btn text" type="button" @click="pendingDelete = source">
            <Icon name="delete" :size="18" />删除
          </button>
        </div>
      </article>
    </PullRefresh>
    <button class="fab" type="button" @click="push({ name: 'source-editor', source: null })">
      <Icon name="add" />新建来源
    </button>
    <Dialog
      v-if="pendingDelete"
      :title="`删除来源“${pendingDelete.name}”？`"
      confirm-label="删除"
      cancel-label="不删"
      @cancel="pendingDelete = null"
      @confirm="remove"
    >
      <p>已经入库的文件会留在原来的目录里。</p>
    </Dialog>
  </section>
</template>
