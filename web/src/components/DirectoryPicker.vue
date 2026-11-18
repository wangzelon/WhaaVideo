<script setup lang="ts">
import { computed, ref, watch } from "vue";
import { ApiError, api } from "../api";
import type { DirectoryItem, Level } from "../types";
import AppModal from "./AppModal.vue";

const props = withDefaults(
  defineProps<{
    open: boolean;
    title?: string;
    allowRoot?: boolean;
    excludedIds?: string[];
  }>(),
  { title: "选择目录", allowRoot: true, excludedIds: () => [] },
);

const emit = defineEmits<{
  close: [];
  select: [choice: { id: string; name: string }];
}>();

const trail = ref<DirectoryItem[]>([]);
const children = ref<DirectoryItem[]>([]);
const loading = ref(false);
const error = ref("");
const atRoot = computed(() => trail.value.length === 0);
const canChoose = computed(() => !atRoot.value || props.allowRoot);

async function load(): Promise<void> {
  loading.value = true;
  error.value = "";
  try {
    const current = trail.value[trail.value.length - 1];
    const level = current
      ? await api.get<Level>(`/directories/${current.id}`)
      : await api.get<Level>("/home");
    children.value = level.directories;
  } catch (caught) {
    error.value = caught instanceof ApiError ? caught.message : "目录没有加载";
  } finally {
    loading.value = false;
  }
}

watch(
  () => props.open,
  (open) => {
    if (!open) return;
    trail.value = [];
    void load();
  },
);

function enter(directory: DirectoryItem): void {
  trail.value = [...trail.value, directory];
  void load();
}

function up(): void {
  trail.value = trail.value.slice(0, -1);
  void load();
}

function jump(index: number): void {
  trail.value = index < 0 ? [] : trail.value.slice(0, index + 1);
  void load();
}

function choose(): void {
  const current = trail.value[trail.value.length - 1];
  emit("select", current ? { id: current.id, name: current.name } : { id: "root", name: "根目录" });
}
</script>

<template>
  <AppModal :open="open" :title="title" @close="$emit('close')">
    <div class="stack">
      <div class="breadcrumb">
        <button type="button" @click="jump(-1)">根目录</button>
        <template v-for="(step, index) in trail" :key="step.id">
          <span>/</span>
          <button type="button" @click="jump(index)">{{ step.name }}</button>
        </template>
      </div>
      <p v-if="error" class="error-line">{{ error }}</p>
      <div v-if="children.length" class="table-wrap">
        <table class="table">
          <tbody>
            <tr
              v-for="child in children"
              :key="child.id"
              class="clickable"
              @click="!excludedIds.includes(child.id) && enter(child)"
            >
              <td class="name">{{ child.name }}</td>
              <td class="actions">
                <button
                  class="btn btn-quiet"
                  type="button"
                  :disabled="excludedIds.includes(child.id)"
                  @click.stop="enter(child)"
                >
                  进入
                </button>
              </td>
            </tr>
          </tbody>
        </table>
      </div>
      <p v-else-if="!loading" class="muted">这一层没有下级目录。</p>
      <p v-if="loading" class="muted">加载中…</p>
      <p class="muted small">选择这一层，或继续进入下一级。</p>
    </div>
    <template #footer>
      <button class="btn" type="button" :disabled="atRoot" @click="up">上一级</button>
      <button class="btn btn-primary" type="button" :disabled="!canChoose" @click="choose">
        选这一层
      </button>
    </template>
  </AppModal>
</template>
