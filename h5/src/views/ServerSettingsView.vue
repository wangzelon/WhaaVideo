<script setup lang="ts">
import { computed, ref } from "vue";
import AppBar from "../components/AppBar.vue";
import { notify, requestBack } from "../nav";
import {
  parseServerAddress,
  serverBaseUrl,
  validateHost,
  validatePort,
  type ServerAddress,
} from "../serverAddress";
import { apiRoot, logout, probe, rememberBase, token } from "../session";

const current = parseServerAddress(apiRoot());
const scheme = ref<ServerAddress["scheme"]>(current.scheme);
const host = ref(current.host);
const port = ref(current.port == null ? "" : String(current.port));
const error = ref("");
const probeResult = ref("");
const saving = ref(false);
const probing = ref(false);

const preview = computed(() =>
  serverBaseUrl({
    scheme: scheme.value,
    host: host.value.trim() || "地址",
    port: Number.parseInt(port.value.trim(), 10) || null,
  }),
);

function clearFeedback(): void {
  error.value = "";
  probeResult.value = "";
}

function readAddress(): ServerAddress | null {
  const hostError = validateHost(host.value);
  if (hostError) {
    error.value = hostError;
    probeResult.value = "";
    return null;
  }
  const portError = validatePort(port.value);
  if (portError) {
    error.value = portError;
    probeResult.value = "";
    return null;
  }
  const parsed = Number.parseInt(port.value.trim(), 10);
  return {
    scheme: scheme.value,
    host: host.value.trim(),
    port: port.value.trim() ? parsed : null,
  };
}

async function save(): Promise<void> {
  const address = readAddress();
  if (!address) return;
  const next = serverBaseUrl(address);
  const signedIn = Boolean(token.value);
  if (next === apiRoot()) {
    requestBack();
    return;
  }
  saving.value = true;
  error.value = "";
  try {
    if (signedIn) await logout(false);
    rememberBase(next === window.location.origin ? "" : next);
    notify(signedIn ? `服务器已改为 ${apiRoot()}，请重新登录` : `服务器已改为 ${apiRoot()}`);
    requestBack();
  } catch {
    error.value = "设置没有保存，请再试一次";
  } finally {
    saving.value = false;
  }
}

async function testConnection(): Promise<void> {
  const address = readAddress();
  if (!address) return;
  probing.value = true;
  error.value = "";
  probeResult.value = "";
  const problem = await probe(serverBaseUrl(address));
  probing.value = false;
  probeResult.value = problem ?? "服务器有回应，可以保存";
}

async function reset(): Promise<void> {
  const signedIn = Boolean(token.value);
  if (signedIn) await logout(false);
  rememberBase("");
  notify(signedIn ? `服务器已改为 ${apiRoot()}，请重新登录` : `服务器已改为 ${apiRoot()}`);
  requestBack();
}
</script>

<template>
  <section class="overlay-page">
    <AppBar title="服务器设置" back @back="requestBack" />
    <div class="page-scroll form-page">
      <div class="tile static">
        <span class="grow">
          <span class="title">当前地址</span>
          <span class="sub">{{ apiRoot() }}</span>
        </span>
      </div>
      <label class="field">
        <span>协议</span>
        <select v-model="scheme">
          <option value="http">HTTP</option>
          <option value="https">HTTPS</option>
        </select>
      </label>
      <label class="field">
        <span>服务器地址（IP 或域名）</span>
        <input v-model="host" type="text" inputmode="url" placeholder="例如 192.168.1.10" autocomplete="off" @input="clearFeedback" />
      </label>
      <label class="field">
        <span>端口</span>
        <input v-model="port" type="text" inputmode="numeric" placeholder="例如 8080" @input="clearFeedback" />
      </label>
      <p class="hint">将使用：{{ preview }}</p>
      <p v-if="error" class="error-text">{{ error }}</p>
      <p v-if="probeResult" class="hint">{{ probeResult }}</p>
      <button class="btn filled block" type="button" :disabled="saving" @click="save">
        <span v-if="saving" class="spinner tiny light" />
        <span v-else>保存</span>
      </button>
      <button class="btn outlined block" type="button" :disabled="probing" @click="testConnection">
        <span v-if="probing" class="spinner tiny" />
        <span v-else>测试连接</span>
      </button>
      <button class="btn text block" type="button" @click="reset">恢复默认（当前站点）</button>
      <p class="hint">改到另一台服务器后，原来的登录会结束，需要用那台服务器上的账号重新登录。</p>
    </div>
  </section>
</template>
