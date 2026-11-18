<script setup lang="ts">
import AppModal from "./AppModal.vue";

withDefaults(
  defineProps<{
    open: boolean;
    title: string;
    message: string;
    confirmLabel?: string;
  }>(),
  { confirmLabel: "确定" },
);

defineEmits<{ confirm: []; cancel: [] }>();
</script>

<template>
  <AppModal :open="open" :title="title" @close="$emit('cancel')">
    <p class="muted">{{ message }}</p>
    <template #footer>
      <button class="btn" type="button" @click="$emit('cancel')">取消</button>
      <button class="btn btn-danger" type="button" @click="$emit('confirm')">
        {{ confirmLabel }}
      </button>
    </template>
  </AppModal>
</template>
