<script setup lang="ts">
import { computed, ref } from "vue";
import type { LibraryFile } from "../types";
import AuthImage from "./AuthImage.vue";
import Icon from "./Icon.vue";

const props = defineProps<{ file: LibraryFile }>();
const emit = defineEmits<{ open: [] }>();
const imageFailed = ref(false);

const status = computed(() => {
  if (props.file.videoStatus === "PENDING") return "转码中";
  if (props.file.videoStatus === "FAILED") return "转码失败";
  return "";
});

const subtitle = computed(() => {
  const parts = [];
  if (props.file.tags.length) parts.push(props.file.tags.join(" · "));
  if (status.value) parts.push(status.value);
  return parts.join("  ·  ");
});

const placeholder = computed(() => {
  if (props.file.watchable || props.file.videoStatus) return "play_circle";
  if (props.file.previewable) return "description";
  if (props.file.text) return "article";
  if (props.file.html) return "code";
  return "file";
});

const imagePath = computed(() =>
  props.file.image ? `/files/${props.file.id}/inline` : `/files/${props.file.id}/playback/poster.jpg`,
);

const showPhoto = computed(
  () => !imageFailed.value && (props.file.image || props.file.watchable),
);
</script>

<template>
  <button class="file-card" type="button" @click="emit('open')">
    <span class="cover">
      <AuthImage
        v-if="showPhoto"
        :path="imagePath"
        :alt="file.name"
        @error="imageFailed = true"
      />
      <span v-else class="cover-fallback">
        <Icon :name="imageFailed && file.image ? 'broken_image' : placeholder" :size="40" />
      </span>
      <span v-if="file.watchable" class="play-badge"><Icon name="play_arrow" :size="18" /></span>
    </span>
    <span class="file-card-body">
      <span class="file-card-title">{{ file.name }}</span>
      <span v-if="subtitle" class="file-card-sub">{{ subtitle }}</span>
    </span>
  </button>
</template>
