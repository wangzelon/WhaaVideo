<script setup lang="ts">
defineProps<{
  title: string;
  confirmLabel?: string;
  cancelLabel?: string;
}>();
defineEmits<{ confirm: []; cancel: [] }>();
</script>

<template>
  <div class="scrim" @click.self="$emit('cancel')">
    <div class="dialog" role="dialog" :aria-label="title">
      <h2>{{ title }}</h2>
      <div class="dialog-body"><slot /></div>
      <div class="dialog-actions">
        <button class="btn text" type="button" @click="$emit('cancel')">{{ cancelLabel ?? "取消" }}</button>
        <button class="btn filled" type="button" @click="$emit('confirm')">{{ confirmLabel ?? "确定" }}</button>
      </div>
    </div>
  </div>
</template>
