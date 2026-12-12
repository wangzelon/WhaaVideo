<script setup lang="ts">
import { nextTick, onMounted, onUnmounted, ref, watch, type ComponentPublicInstance } from "vue";
import FileWaterfall from "../components/FileWaterfall.vue";
import Icon from "../components/Icon.vue";
import PullRefresh from "../components/PullRefresh.vue";
import { openLibraryFile } from "../nav";
import { api, expireSession, failureMessage, homeNonce, isExpired } from "../session";
import { asFile, asRecords, type LibraryFile } from "../types";

const pageSize = 20;
const query = ref("");
const files = ref<LibraryFile[]>([]);
const error = ref("");
const loading = ref(false);
const loadingMore = ref(false);
const searching = ref(false);
const page = ref(0);
const total = ref(0);
const hasMore = ref(true);
const scroller = ref<ComponentPublicInstance | null>(null);

async function load(reset: boolean): Promise<void> {
  if (reset) {
    if (loading.value) return;
    loading.value = true;
    error.value = "";
    searching.value = false;
    page.value = 0;
    hasMore.value = true;
  } else {
    if (loadingMore.value || !hasMore.value) return;
    loadingMore.value = true;
  }
  const nextPage = reset ? 0 : page.value + 1;
  try {
    const data = await api.get(`/files?page=${nextPage}&size=${pageSize}`);
    const batch = asRecords(data.files).map(asFile);
    total.value = Number(data.total ?? 0) || 0;
    files.value = reset ? batch : [...files.value, ...batch];
    page.value = nextPage;
    hasMore.value = files.value.length < total.value && batch.length > 0;
    error.value = "";
    await nextTick();
    onScroll();
  } catch (caught) {
    if (isExpired(caught)) {
      await expireSession();
      return;
    }
    error.value = failureMessage(caught);
  } finally {
    loading.value = false;
    loadingMore.value = false;
  }
}

async function search(reset: boolean): Promise<void> {
  const text = query.value.trim();
  if (!text) {
    await load(true);
    return;
  }
  if (reset) {
    if (loading.value) return;
    loading.value = true;
    error.value = "";
    searching.value = true;
    page.value = 0;
    hasMore.value = true;
  } else {
    if (loadingMore.value || !hasMore.value || loading.value) return;
    loadingMore.value = true;
  }
  const nextPage = reset ? 0 : page.value + 1;
  try {
    const result = await api.get(
      `/search?text=${encodeURIComponent(text)}&page=${nextPage}&size=${pageSize}`,
    );
    const batch = asRecords(result.files).map(asFile);
    total.value = Number(result.total ?? 0) || 0;
    files.value = reset ? batch : [...files.value, ...batch];
    page.value = nextPage;
    hasMore.value = files.value.length < total.value && batch.length > 0;
    error.value = "";
  } catch (caught) {
    if (isExpired(caught)) {
      await expireSession();
      return;
    }
    error.value = failureMessage(caught);
  } finally {
    loading.value = false;
    loadingMore.value = false;
  }
}

function scrollElement(): HTMLElement | null {
  const element = scroller.value?.$el;
  return element instanceof HTMLElement ? element : null;
}

function onScroll(): void {
  const element = scrollElement();
  if (!element || element.clientHeight === 0 || !hasMore.value || loading.value || loadingMore.value) return;
  if (element.scrollTop + element.clientHeight >= element.scrollHeight - 240) {
    void (searching.value ? search(false) : load(false));
  }
}

async function refresh(): Promise<void> {
  query.value = "";
  await load(true);
}

watch(homeNonce, () => {
  query.value = "";
  void load(true);
});

onMounted(() => {
  scrollElement()?.addEventListener("scroll", onScroll, { passive: true });
  void load(true);
});

onUnmounted(() => scrollElement()?.removeEventListener("scroll", onScroll));
</script>

<template>
  <section class="tab-page">
    <header class="appbar"><h1>首页</h1></header>
    <div class="search-row">
      <label class="search-field">
        <Icon name="search" />
        <input
          v-model="query"
          type="search"
          placeholder="搜索文件名或标签"
          enterkeyhint="search"
          @keydown.enter.prevent="search(true)"
        />
      </label>
      <button class="btn filled" type="button" :disabled="loading" @click="search(true)">搜索</button>
    </div>
    <div v-if="loading && files.length === 0" class="linear" />
    <div v-if="error" class="banner">
      <Icon name="error_outline" />
      <span>{{ error }}</span>
      <button class="btn text" type="button" @click="searching ? search(true) : load(true)">重试</button>
    </div>
    <PullRefresh ref="scroller" :refreshing="loading && files.length > 0" @refresh="refresh">
      <p v-if="files.length === 0 && !loading" class="empty">{{ searching ? "没有匹配的文件" : "还没有文件" }}</p>
      <FileWaterfall v-else :files="files" @open="openLibraryFile" />
      <div v-if="loadingMore" class="more"><span class="spinner" /></div>
      <p v-else-if="!hasMore && files.length > 0" class="end">已经到底了</p>
    </PullRefresh>
  </section>
</template>
