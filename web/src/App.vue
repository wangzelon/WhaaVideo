<script setup lang="ts">
import { computed, onMounted, ref } from "vue";

interface DirectoryItem {
  id: string;
  name: string;
}

interface LibraryFile {
  id: string;
  name: string;
  previewable: boolean;
  watchable: boolean;
  tags: string[];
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
      <p v-if="empty">{{ searching ? "没有符合的文件" : opened ? "这一层是空的" : "还没有文件" }}</p>
      <ul v-if="files.length > 0" class="files">
        <li v-for="file in files" :key="file.id">
          <span>{{ file.name }}</span>
          <span v-if="file.tags.length > 0">{{ file.tags.join(" ") }}</span>
          <button v-if="administrator" type="button" @click="removeFile(file)">删除</button>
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
      <div v-if="directories.length > 0" class="directories">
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
        <button v-if="!opened" type="button">来源</button>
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
      <p v-if="error" class="error">{{ error }}</p>
      <button v-if="opened || searching" type="button" class="directory" @click="loadHome">返回首页</button>
      <button type="button" @click="leave">退出</button>
    </section>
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

.error {
  margin: 0;
  color: #9f1239;
}

h1 {
  margin: 0;
  font-size: 1.4rem;
}
</style>
