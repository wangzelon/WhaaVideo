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
import type { DirectoryChoice, Section } from "./types";
import AppIcon from "./components/AppIcon.vue";
import AccountsView from "./views/AccountsView.vue";
import DirectoriesView from "./views/DirectoriesView.vue";
import FilesView from "./views/FilesView.vue";
import SourcesView from "./views/SourcesView.vue";

const loginName = ref("");
const password = ref("");
const error = ref("");
const signingIn = ref(false);

const section = ref<Section>("directories");
const fileFilter = ref<DirectoryChoice | null>(null);
const notice = ref("");
let noticeTimer: number | undefined;

const sections = computed<{ id: Section; label: string }[]>(() => {
  const items: { id: Section; label: string }[] = [
    { id: "directories", label: "资源目录" },
    { id: "files", label: "资源库" },
  ];
  if (administrator.value) {
    items.push(
      { id: "accounts", label: "账号管理" },
      { id: "sources", label: "数据来源" },
    );
  }
  return items;
});

const title = computed(
  () => sections.value.find((item) => item.id === section.value)?.label ?? "资源目录",
);

const subtitle = computed(() => {
  switch (section.value) {
    case "directories":
      return "维护资源目录；点开一层能看到它的下级目录和这一层的文件";
    case "files":
      return administrator.value
        ? "维护资源库；每一行都显示它所在的目录"
        : "可以浏览、预览、播放和搜索的资源";
    case "accounts":
      return "创建账号，改登录名和类型，重设口令，停用或启用";
    default:
      return "配置视频或文章来源，手动执行并查看执行结果";
  }
});

function readHash(): Section {
  const value = location.hash.replace(/^#\/?/, "");
  if (value === "files") return "files";
  if (value === "accounts" && administrator.value) return "accounts";
  if (value === "sources" && administrator.value) return "sources";
  return "directories";
}

function go(next: Section): void {
  section.value = next;
  location.hash = `#/${next}`;
}

/** Opens the file page showing only what lives in one directory. */
function browseFiles(choice: DirectoryChoice): void {
  fileFilter.value = choice;
  go("files");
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
  section.value = "directories";
  fileFilter.value = null;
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
        一个组织的共享影音与文档库。普通账号浏览目录、预览办公文件、播放视频并按标签搜索；管理员账号在这里维护目录与文件、配置来源并把视频或文章总结入库、管理谁能进入。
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
          <p>{{ subtitle }}</p>
        </div>
      </header>
      <div class="content">
        <DirectoriesView
          v-if="section === 'directories'"
          @notice="note"
          @view-files="browseFiles"
        />
        <FilesView
          v-else-if="section === 'files'"
          :filter="fileFilter"
          @notice="note"
          @clear-filter="fileFilter = null"
        />
        <AccountsView v-else-if="section === 'accounts'" @notice="note" />
        <SourcesView v-else @notice="note" />
      </div>
    </main>
  </div>

  <div v-if="notice" class="toast">{{ notice }}</div>
</template>
