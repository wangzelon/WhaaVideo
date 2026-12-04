<script setup lang="ts">
import { ref } from "vue";
import AppBar from "../components/AppBar.vue";
import AuthImage from "../components/AuthImage.vue";
import { requestBack } from "../nav";
import type { LibraryFile } from "../types";

defineProps<{ file: LibraryFile }>();

const scale = ref(1);
const failed = ref(false);
let pinchDistance = 0;

function distance(event: TouchEvent): number {
  const [a, b] = [event.touches[0], event.touches[1]];
  if (!a || !b) return 0;
  return Math.hypot(a.clientX - b.clientX, a.clientY - b.clientY);
}

function onWheel(event: WheelEvent): void {
  const next = scale.value * (event.deltaY < 0 ? 1.1 : 0.9);
  scale.value = Math.min(4, Math.max(0.5, next));
}

function onTouchStart(event: TouchEvent): void {
  if (event.touches.length === 2) pinchDistance = distance(event);
}

function onTouchMove(event: TouchEvent): void {
  if (event.touches.length !== 2 || pinchDistance <= 0) return;
  const next = distance(event);
  scale.value = Math.min(4, Math.max(0.5, scale.value * (next / pinchDistance)));
  pinchDistance = next;
}
</script>

<template>
  <section class="overlay-page image-page">
    <AppBar :title="file.name" back @back="requestBack" />
    <div class="image-stage" @wheel.prevent="onWheel" @touchstart="onTouchStart" @touchmove.prevent="onTouchMove">
      <p v-if="failed">图片没有加载</p>
      <div v-else class="zoom-target" :style="{ transform: `scale(${scale})` }">
        <AuthImage :path="`/files/${file.id}/inline`" :alt="file.name" @error="failed = true" />
      </div>
    </div>
  </section>
</template>
