<script setup lang="ts">
import { onMounted, onUnmounted, ref } from "vue";

const props = defineProps<{ refreshing?: boolean }>();
const emit = defineEmits<{ refresh: [] }>();

const root = ref<HTMLElement | null>(null);
const pull = ref(0);
let startY = 0;
let tracking = false;
let pulling = false;

function onDown(event: PointerEvent): void {
  const target = event.target;
  if (!(target instanceof Element)) return;
  if (target.closest("input, textarea, select")) return;
  if (!root.value || root.value.scrollTop > 0 || props.refreshing) return;
  startY = event.clientY;
  tracking = true;
  pulling = false;
}

function onMove(event: PointerEvent): void {
  if (!tracking || !root.value) return;
  const delta = event.clientY - startY;
  if (delta > 8 && root.value.scrollTop <= 0) {
    pulling = true;
    pull.value = Math.min((delta - 8) * 0.45, 72);
    event.preventDefault();
  } else if (!pulling && delta < -4) {
    tracking = false;
  }
}

function onUp(): void {
  if (!tracking) return;
  tracking = false;
  if (pull.value > 52) emit("refresh");
  pull.value = 0;
  pulling = false;
}

onMounted(() => {
  const element = root.value;
  if (!element) return;
  element.addEventListener("pointerdown", onDown);
  element.addEventListener("pointermove", onMove, { passive: false });
  element.addEventListener("pointerup", onUp);
  element.addEventListener("pointercancel", onUp);
});

onUnmounted(() => {
  const element = root.value;
  if (!element) return;
  element.removeEventListener("pointerdown", onDown);
  element.removeEventListener("pointermove", onMove);
  element.removeEventListener("pointerup", onUp);
  element.removeEventListener("pointercancel", onUp);
});
</script>

<template>
  <div ref="root" class="pull">
    <div class="pull-indicator" :style="{ height: `${refreshing ? 48 : pull}px` }">
      <span v-if="refreshing || pull > 16" class="spinner" />
    </div>
    <slot />
  </div>
</template>
