<script setup lang="ts">
import Icon from "./Icon.vue";

defineProps<{ title: string; back?: boolean }>();
defineEmits<{ back: [] }>();
</script>

<template>
  <header class="appbar">
    <button v-if="back" class="icon-btn" type="button" aria-label="返回" @click="$emit('back')">
      <Icon name="arrow_back" />
    </button>
    <h1>{{ title }}</h1>
    <div class="appbar-actions"><slot /></div>
  </header>
</template>
