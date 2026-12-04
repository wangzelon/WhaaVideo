<script setup lang="ts">
import { computed, onMounted, onUnmounted, ref } from "vue";
import type { LibraryFile } from "../types";
import FileCard from "./FileCard.vue";

const props = defineProps<{ files: LibraryFile[] }>();
const emit = defineEmits<{ open: [file: LibraryFile] }>();

const root = ref<HTMLElement | null>(null);
const columnCount = ref(2);
let observer: ResizeObserver | null = null;

function applyWidth(width: number): void {
  if (width >= 840) columnCount.value = 4;
  else if (width >= 520) columnCount.value = 3;
  else columnCount.value = 2;
}

onMounted(() => {
  if (!root.value) return;
  applyWidth(root.value.clientWidth);
  observer = new ResizeObserver((entries) => {
    applyWidth(entries[0]?.contentRect.width ?? 0);
  });
  observer.observe(root.value);
});

onUnmounted(() => observer?.disconnect());

const columns = computed(() => {
  const count = columnCount.value;
  const buckets: LibraryFile[][] = Array.from({ length: count }, () => []);
  props.files.forEach((file, index) => {
    buckets[index % count]?.push(file);
  });
  return buckets;
});
</script>

<template>
  <div ref="root" class="waterfall">
    <div v-for="(column, index) in columns" :key="index" class="waterfall-col">
      <FileCard v-for="file in column" :key="file.id" :file="file" @open="emit('open', file)" />
    </div>
  </div>
</template>
