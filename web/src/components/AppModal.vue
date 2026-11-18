<script setup lang="ts">
defineProps<{ open: boolean; title: string; wide?: boolean }>();
defineEmits<{ close: [] }>();
</script>

<template>
  <div v-if="open" class="modal-overlay" @click.self="$emit('close')">
    <section class="modal" :class="{ wide }" role="dialog" aria-modal="true">
      <header class="modal-head">
        <h2>{{ title }}</h2>
        <button class="icon-button" type="button" aria-label="关闭" @click="$emit('close')">
          ✕
        </button>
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
