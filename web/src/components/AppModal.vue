<script setup lang="ts">
import { onBeforeUnmount, onMounted, ref } from "vue";

defineProps<{
  open: boolean;
  title: string;
  wide?: boolean;
  expandable?: boolean;
}>();
defineEmits<{ close: [] }>();

const modalElement = ref<HTMLElement | null>(null);
const expanded = ref(false);

async function toggleExpand(): Promise<void> {
  const element = modalElement.value;
  if (!element) return;
  if (!expanded.value) {
    expanded.value = true;
    // Grow to the whole window when the browser allows it, and keep the
    // viewport-sized layout as the fallback.
    if (element.requestFullscreen) {
      try {
        await element.requestFullscreen();
      } catch {
        // Some browsers refuse without a user gesture; the CSS size still applies.
      }
    }
    return;
  }
  expanded.value = false;
  if (document.fullscreenElement) {
    try {
      await document.exitFullscreen();
    } catch {
      // Leaving fullscreen is best effort.
    }
  }
}

function onFullscreenChange(): void {
  if (!document.fullscreenElement) expanded.value = false;
}

onMounted(() => document.addEventListener("fullscreenchange", onFullscreenChange));
onBeforeUnmount(() =>
  document.removeEventListener("fullscreenchange", onFullscreenChange),
);
</script>

<template>
  <div v-if="open" class="modal-overlay" @click.self="$emit('close')">
    <section
      ref="modalElement"
      class="modal"
      :class="{ wide, maximized: expanded }"
      role="dialog"
      aria-modal="true"
    >
      <header class="modal-head">
        <h2>{{ title }}</h2>
        <div class="row">
          <button
            v-if="expandable"
            class="icon-button"
            type="button"
            :aria-label="expanded ? '退出全屏' : '全屏'"
            :title="expanded ? '退出全屏' : '全屏'"
            @click="toggleExpand"
          >
            <svg
              width="16"
              height="16"
              viewBox="0 0 24 24"
              fill="none"
              stroke="currentColor"
              stroke-width="1.8"
              stroke-linecap="round"
              stroke-linejoin="round"
              aria-hidden="true"
            >
              <template v-if="expanded">
                <path d="M9 4v5H4M15 20v-5h5M15 4v5h5M9 20v-5H4" />
              </template>
              <template v-else>
                <path d="M4 9V4h5M20 15v5h-5M20 9V4h-5M4 15v5h5" />
              </template>
            </svg>
          </button>
          <button class="icon-button" type="button" aria-label="关闭" @click="$emit('close')">
            ✕
          </button>
        </div>
      </header>
      <div class="modal-body">
        <slot />
      </div>
      <footer v-if="$slots.footer" class="modal-foot">
        <slot name="footer" />
      </footer>
    </section>
  </div>
</template>
