<script setup lang="ts">
import { computed } from "vue";
import AppBar from "../components/AppBar.vue";
import Icon from "../components/Icon.vue";
import { push } from "../nav";
import { accountKind, apiRoot, loginName, logout } from "../session";

const kindLabel = computed(() => (accountKind.value === "ADMINISTRATOR" ? "管理员账号" : "普通账号"));

async function signOut(): Promise<void> {
  await logout(false);
}
</script>

<template>
  <section class="tab-page">
    <AppBar title="我的" />
    <div class="page-scroll profile">
      <div class="avatar"><Icon name="person_outline" :size="40" /></div>
      <p class="profile-name">{{ loginName || "未记录登录名" }}</p>
      <p class="profile-kind">{{ kindLabel }}</p>
      <button class="tile" type="button" @click="push({ name: 'settings' })">
        <Icon name="dns" />
        <span class="grow">
          <span class="title">服务器设置</span>
          <span class="sub">{{ apiRoot() }}</span>
        </span>
        <Icon name="chevron_right" />
      </button>
      <div class="divider" />
      <button class="tile danger" type="button" @click="signOut">
        <Icon name="logout" />
        <span class="title">退出登录</span>
      </button>
    </div>
  </section>
</template>
