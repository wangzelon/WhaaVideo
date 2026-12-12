<script setup lang="ts">
import { onMounted, ref } from "vue";
import AppBar from "../components/AppBar.vue";
import { requestBack } from "../nav";
import { api, expireSession, failureMessage, isExpired } from "../session";
import type { LibraryFile } from "../types";

const props = defineProps<{ file: LibraryFile }>();
const content = ref<string | null>(null);
const error = ref("");

onMounted(async () => {
  try {
    content.value = await api.text(`/files/${props.file.id}/inline`);
  } catch (caught) {
    if (isExpired(caught)) {
      await expireSession();
      return;
    }
    error.value = failureMessage(caught, "页面没有加载");
  }
});
</script>

<template>
  <section class="overlay-page">
    <AppBar :title="file.name" back @back="requestBack" />
    <p v-if="error" class="empty">{{ error }}</p>
    <div v-else-if="content === null" class="center fill"><span class="spinner" /></div>
    <iframe
      v-else
      class="html-frame"
      :srcdoc="content"
      sandbox="allow-scripts allow-forms allow-popups"
      referrerpolicy="no-referrer"
      :title="file.name"
    />
  </section>
</template>
