<script setup lang="ts">
import { computed, onMounted, onBeforeUnmount, ref } from "vue";
import {
  ApiError,
  administrator,
  currentLoginName,
  login,
  logout,
  token,
} from "./api";
import type { Section } from "./types";
import AppIcon from "./components/AppIcon.vue";
import AccountsView from "./views/AccountsView.vue";
import LibraryView from "./views/LibraryView.vue";
import SourcesView from "./views/SourcesView.vue";

const loginName = ref("");
const password = ref("");
const error = ref("");
const signingIn = ref(false);

const section = ref<Section>("library");
const notice = ref("");
let noticeTimer: number | undefined;

const sections = computed<{ id: Section; label: string }[]>(() => {
  const items: { id: Section; label: string }[] = [
    { id: "library", label: "文件库" },
  ];
  if (administrator.value) {
    items.push(
      { id: "accounts", label: "账号管理" },
      { id: "sources", label: "来源（爬虫）" },
    );
  }
  return items;
});

const title = computed(
  () => sections.value.find((item) => item.id === section.value)?.label ?? "文件库",
);

function readHash(): Section {
  const value = location.hash.replace(/^#\/?/, "");
  if (value === "accounts" && administrator.value) return "accounts";
  if (value === "sources" && administrator.value) return "sources";
  return "library";
}

function go(next: Section): void {
  section.value = next;
  location.hash = `#/${next}`;
}

function note(message: string): void {
  notice.value = message;
  if (noticeTimer !== undefined) window.clearTimeout(noticeTimer);
  noticeTimer = window.setTimeout(() => {
    notice.value = "";
  }, 3000);
}

async function enter(): Promise<void> {
  error.value = "";
  signingIn.value = true;
  try {
    await login(loginName.value.trim(), password.value);
    password.value = "";
    section.value = readHash();
  } catch (caught) {
    error.value =
      caught instanceof ApiError ? caught.message : "无法连接服务器，请稍后重试";
  } finally {
    signingIn.value = false;
  }
}

async function leave(): Promise<void> {
  await logout();
  section.value = "library";
  location.hash = "";
}

function onHashChange(): void {
  section.value = readHash();
}

onMounted(() => {
  section.value = readHash();
  window.addEventListener("hashchange", onHashChange);
});

onBeforeUnmount(() => {
  window.removeEventListener("hashchange", onHashChange);
  if (noticeTimer !== undefined) window.clearTimeout(noticeTimer);
});
</script>

<template>
  <form v-if="!token" class="login" @submit.prevent="enter">
    <section class="login-brand">
      <h1>WhaaVideo</h1>
      <p>
        一个组织的共享影音与文档库。普通账号浏览目录、预览办公文件、播放视频并按标签搜索；管理员账号在这里维护目录与文件、配置来源并把视频抓取入库、管理谁能进入。
      </p>
    </section>
    <section class="login-form">
      <div class="login-card">
        <h2>登录</h2>
        <label class="field">
          <span>登录名</span>
          <input v-model="loginName" name="loginName" autocomplete="username" required />
        </label>
        <label class="field">
          <span>口令</span>
          <input
            v-model="password"
            name="password"
            type="password"
            autocomplete="current-password"
            required
          />
        </label>
        <p v-if="error" class="error-line">{{ error }}</p>
        <button class="btn btn-primary" type="submit" :disabled="signingIn">
          {{ signingIn ? "登录中…" : "登录" }}
        </button>
      </div>
    </section>
  </form>

  <div v-else class="shell">
    <aside class="sidebar">
      <div class="brand">
        <span class="brand-mark">W</span>
        <span>WhaaVideo</span>
      </div>
      <nav class="nav">
        <button
          v-for="item in sections"
          :key="item.id"
          class="nav-item"
          :class="{ active: section === item.id }"
          type="button"
          @click="go(item.id)"
        >
          <span class="nav-icon"><AppIcon :name="item.id" /></span>
          <span>{{ item.label }}</span>
        </button>
      </nav>
      <div class="sidebar-foot">
        <span><strong>{{ currentLoginName }}</strong> · {{ administrator ? "管理员账号" : "普通账号" }}</span>
        <button class="btn" type="button" @click="leave">退出登录</button>
      </div>
    </aside>

    <main class="main">
      <header class="topbar">
        <div>
          <h1>{{ title }}</h1>
          <p>{{ administrator ? "可以维护目录与文件、配置来源、管理账号" : "可以浏览、预览、播放和搜索" }}</p>
        </div>
      </header>
      <div class="content">
        <LibraryView v-if="section === 'library'" @notice="note" />
        <AccountsView v-else-if="section === 'accounts'" @notice="note" />
        <SourcesView v-else @notice="note" />
      </div>
    </main>
  </div>

  <div v-if="notice" class="toast">{{ notice }}</div>
</template>
