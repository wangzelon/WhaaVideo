<script setup lang="ts">
import { onMounted, onUnmounted, ref } from "vue";
import AppBar from "../components/AppBar.vue";
import { requestBack } from "../nav";
import { api, ApiError, expireSession } from "../session";
import type { LibraryFile } from "../types";

const props = defineProps<{ file: LibraryFile }>();
const loading = ref(true);
const error = ref("");
const host = ref<HTMLElement | null>(null);
let editor: { destroyEditor(): void } | null = null;

function loadScript(url: string): Promise<void> {
  if (window.DocsAPI) return Promise.resolve();
  return new Promise((resolve, reject) => {
    const script = document.createElement("script");
    script.src = url;
    script.async = true;
    script.onload = () => (window.DocsAPI ? resolve() : reject(new Error("missing")));
    script.onerror = () => reject(new Error("load"));
    document.head.append(script);
  });
}

async function load(): Promise<void> {
  loading.value = true;
  error.value = "";
  try {
    const response = await api.get(`/files/${props.file.id}/preview`);
    const scriptUrl = String(response.apiScriptUrl ?? "");
    const config = response.config;
    const scriptUri = new URL(scriptUrl);
    if (!["http:", "https:"].includes(scriptUri.protocol) || !scriptUri.host) {
      throw new ApiError(null, "预览服务地址无效");
    }
    if (!config || typeof config !== "object") throw new ApiError(null, "预览服务暂不可用");
    await loadScript(scriptUrl);
    editor?.destroyEditor();
    if (!host.value || !window.DocsAPI) throw new ApiError(null, "预览服务暂不可用");
    host.value.innerHTML = '<div id="onlyoffice-editor" class="office-editor"></div>';
    editor = new window.DocsAPI.DocEditor("onlyoffice-editor", config as Record<string, unknown>);
  } catch (caught) {
    if (caught instanceof ApiError && caught.expired) {
      await expireSession();
      return;
    }
    error.value = caught instanceof ApiError ? caught.message : "预览服务暂不可用";
  } finally {
    loading.value = false;
  }
}

onMounted(() => void load());
onUnmounted(() => editor?.destroyEditor());
</script>

<template>
  <section class="overlay-page">
    <AppBar :title="file.name" back @back="requestBack" />
    <div class="office-body">
      <div ref="host" class="office-host" />
      <div v-if="loading" class="center fill overlay-center"><span class="spinner" /></div>
      <div v-if="error" class="center fill overlay-center">
        <p>{{ error }}</p>
        <button class="btn outlined" type="button" @click="load">重试</button>
      </div>
    </div>
  </section>
</template>
