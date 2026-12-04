<script setup lang="ts">
defineEmits<{ close: [] }>();
</script>

<template>
  <div class="sheet-scrim" @click.self="$emit('close')">
    <div class="sheet" role="dialog">
      <div class="sheet-handle" />
      <slot />
    </div>
  </div>
</template>
