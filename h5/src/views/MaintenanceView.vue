<script setup lang="ts">
import AppBar from "../components/AppBar.vue";
import Icon from "../components/Icon.vue";
import { push } from "../nav";

function openSources(): void {
  push({ name: "sources" });
}

function openAccounts(): void {
  push({ name: "accounts" });
}
</script>

<template>
  <section class="tab-page">
    <AppBar title="维护" />
    <div class="page-scroll">
      <button class="tile" type="button" @click="openSources">
        <Icon name="cloud_download" />
        <span class="grow">
          <span class="title">来源</span>
          <span class="sub">爬取入库与周期执行</span>
        </span>
        <Icon name="chevron_right" />
      </button>
      <button class="tile" type="button" @click="openAccounts">
        <Icon name="manage_accounts" />
        <span class="grow">
          <span class="title">账号管理</span>
          <span class="sub">创建、停用与重设口令</span>
        </span>
        <Icon name="chevron_right" />
      </button>
      <div class="divider" />
      <div class="tile static">
        <span class="grow">
          <span class="title">目录与文件维护</span>
          <span class="sub">在「资源库」里对当前目录或单个文件操作</span>
        </span>
      </div>
    </div>
  </section>
</template>
