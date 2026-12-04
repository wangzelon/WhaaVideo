<script setup lang="ts">
import { onMounted, ref } from "vue";
import AppBar from "../components/AppBar.vue";
import Icon from "../components/Icon.vue";
import { finishPicker, requestBack } from "../nav";
import { api, expireSession, failureMessage, isExpired } from "../session";
import { asDirectory, asRecords, rootDirectory, type DirectoryChoice, type LibraryDirectory } from "../types";

const props = defineProps<{
  title: string;
  excludedIds: string[];
  allowRoot: boolean;
}>();

const levels = ref<DirectoryChoice[]>([rootDirectory]);
const children = ref<LibraryDirectory[]>([]);
const loading = ref(true);
const error = ref("");
const current = () => levels.value[levels.value.length - 1] ?? rootDirectory;

async function load(): Promise<void> {
  loading.value = true;
  error.value = "";
  const here = current();
  try {
    const data = here.id === "root" ? await api.get("/home") : await api.get(`/directories/${here.id}`);
    children.value = asRecords(data.directories).map(asDirectory);
  } catch (caught) {
    if (isExpired(caught)) {
      await expireSession();
      return;
    }
    error.value = failureMessage(caught);
  } finally {
    loading.value = false;
  }
}

function enter(directory: LibraryDirectory): void {
  levels.value = [...levels.value, { id: directory.id, name: directory.name }];
  void load();
}

function back(): void {
  if (levels.value.length <= 1) {
    requestBack();
    return;
  }
  levels.value = levels.value.slice(0, -1);
  void load();
}

onMounted(() => void load());
</script>

<template>
  <section class="overlay-page">
    <AppBar :title="current().id === 'root' ? title : current().name" back @back="back" />
    <div class="crumb">
      <Icon name="account_tree" />
      <span>{{ levels.map((item) => item.name).join(" / ") }}</span>
    </div>
    <div v-if="loading" class="linear" />
    <div v-if="error" class="banner">
      <Icon name="error_outline" />
      <span>{{ error }}</span>
      <button class="btn text" type="button" @click="load">重试</button>
    </div>
    <div class="page-scroll">
      <p v-if="!loading && children.length === 0" class="empty">这一层没有下级目录</p>
      <button
        v-for="directory in children"
        :key="directory.id"
        class="tile"
        type="button"
        :disabled="excludedIds.includes(directory.id)"
        @click="enter(directory)"
      >
        <Icon name="folder_outline" />
        <span class="grow">
          <span class="title">{{ directory.name }}</span>
          <span v-if="excludedIds.includes(directory.id)" class="sub">不能选这一层</span>
        </span>
        <Icon name="chevron_right" />
      </button>
    </div>
    <div class="dock">
      <button
        class="btn filled block"
        type="button"
        :disabled="current().id === 'root' && !allowRoot"
        @click="finishPicker(current())"
      >
        {{ current().id === "root" ? "选根目录" : `选“${current().name}”` }}
      </button>
    </div>
  </section>
</template>
