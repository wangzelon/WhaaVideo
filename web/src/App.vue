<script setup lang="ts">
import { computed, onMounted, ref } from "vue";

interface Home {
  accountKind: string;
  files: unknown[];
  directories: unknown[];
}

const loginName = ref("");
const password = ref("");
const error = ref("");
const token = ref(sessionStorage.getItem("token") ?? "");
const accountKind = ref("");
const administrator = computed(() => accountKind.value === "ADMINISTRATOR");
const files = ref<unknown[]>([]);
const directories = ref<unknown[]>([]);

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
    sessionStorage.removeItem("token");
    return;
  }
  const body = (await response.json()) as Home;
  accountKind.value = body.accountKind;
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
      <h1>首页</h1>
      <p v-if="files.length === 0 && directories.length === 0">还没有文件</p>
      <div v-if="administrator" class="actions">
        <button type="button">新建目录</button>
        <button type="button">上传</button>
        <button type="button">来源</button>
      </div>
      <p v-if="error" class="error">{{ error }}</p>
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

.actions {
  display: flex;
  gap: 0.5rem;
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
