<script setup lang="ts">
import { onUnmounted, ref, watch } from "vue";
import { ApiError, api, expireSession } from "../session";

const props = defineProps<{ path: string; alt?: string }>();
const emit = defineEmits<{ error: []; load: [] }>();

const url = ref("");
const loading = ref(true);
let current = "";

async function load(path: string): Promise<void> {
  loading.value = true;
  if (current) URL.revokeObjectURL(current);
  current = "";
  url.value = "";
  try {
    const blob = await api.blob(path);
    current = URL.createObjectURL(blob);
    url.value = current;
  } catch (caught) {
    if (caught instanceof ApiError && caught.expired) {
      await expireSession();
      return;
    }
    emit("error");
  } finally {
    loading.value = false;
  }
}

watch(() => props.path, (path) => void load(path), { immediate: true });

onUnmounted(() => {
  if (current) URL.revokeObjectURL(current);
});
</script>

<template>
  <span v-if="loading" class="auth-image loading" />
  <img v-else-if="url" :src="url" :alt="alt ?? ''" @load="emit('load')" @error="emit('error')" />
</template>
