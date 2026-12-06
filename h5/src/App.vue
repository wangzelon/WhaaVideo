<script setup lang="ts">
import { computed, onMounted, ref } from "vue";
import Icon from "./components/Icon.vue";
import { notify, pickDirectory, push, snack, stack, type Screen } from "./nav";
import {
  accountKind,
  administrator,
  api,
  apiRoot,
  bootstrap,
  expireSession,
  failureMessage,
  homeNonce,
  isExpired,
  libraryNonce,
  login,
  loginError,
  loginName,
  logout,
  restore,
  restoring,
  sessionError,
  token,
} from "./session";
import type { LibraryFile, SourceItem } from "./types";
import AccountView from "./views/AccountView.vue";
import DirectoryPickerView from "./views/DirectoryPickerView.vue";
import HomeView from "./views/HomeView.vue";
import ImagePreviewView from "./views/ImagePreviewView.vue";
import LibraryView from "./views/LibraryView.vue";
import MaintenanceView from "./views/MaintenanceView.vue";
import MyView from "./views/MyView.vue";
import OfficePreviewView from "./views/OfficePreviewView.vue";
import ServerSettingsView from "./views/ServerSettingsView.vue";
import SourceEditorView from "./views/SourceEditorView.vue";
import SourceListView from "./views/SourceListView.vue";
import HtmlPreviewView from "./views/HtmlPreviewView.vue";
import TextPreviewView from "./views/TextPreviewView.vue";
import VideoPlaybackView from "./views/VideoPlaybackView.vue";

const tab = ref<"home" | "library" | "maintenance" | "my">("home");
const nameInput = ref("");
const password = ref("");
const busy = ref(false);
const uploading = ref(false);
const fileInput = ref<HTMLInputElement | null>(null);
let uploadDirectoryId = "root";

const top = computed(() => stack.value[stack.value.length - 1] ?? null);
const signedIn = computed(() => Boolean(token.value) && Boolean(accountKind.value) && !sessionError.value);

function fileOf(screen: Screen): LibraryFile {
  if (
    screen.name === "image" ||
    screen.name === "text" ||
    screen.name === "html" ||
    screen.name === "office" ||
    screen.name === "video"
  ) {
    return screen.file;
  }
  throw new Error("不是文件页面");
}

function editorSource(screen: Screen): SourceItem | null {
  return screen.name === "source-editor" ? screen.source : null;
}

function pickerTitle(screen: Screen): string {
  return screen.name === "picker" ? screen.title : "";
}

function pickerExcluded(screen: Screen): string[] {
  return screen.name === "picker" ? screen.excludedIds : [];
}

function pickerAllowRoot(screen: Screen): boolean {
  return screen.name === "picker" ? screen.allowRoot : true;
}

onMounted(() => {
  nameInput.value = loginName.value;
  void restore();
});

async function submit(): Promise<void> {
  busy.value = true;
  loginError.value = null;
  try {
    await login(nameInput.value.trim(), password.value);
    password.value = "";
    tab.value = "home";
  } catch (caught) {
    loginError.value = failureMessage(caught);
  } finally {
    busy.value = false;
  }
}

async function retry(): Promise<void> {
  busy.value = true;
  await bootstrap();
  busy.value = false;
}

function selectTab(next: "home" | "library" | "maintenance" | "my"): void {
  if (!administrator.value && next === "maintenance") return;
  tab.value = next;
}

async function uploadFromCenter(): Promise<void> {
  if (uploading.value) return;
  const destination = await pickDirectory({ title: "上传到哪个目录" });
  if (!destination) return;
  uploadDirectoryId = destination.id;
  fileInput.value?.click();
}

async function onPicked(event: Event): Promise<void> {
  const input = event.target as HTMLInputElement;
  const file = input.files?.[0];
  input.value = "";
  if (!file) return;
  uploading.value = true;
  notify(`“${file.name}”正在后台上传，可切换到其他应用`);
  try {
    const fields: Record<string, string> = {};
    if (uploadDirectoryId !== "root") fields.directoryId = uploadDirectoryId;
    await api.upload("/files", file, fields);
    notify(`“${file.name}”已入库`);
    homeNonce.value += 1;
    libraryNonce.value += 1;
  } catch (caught) {
    if (isExpired(caught)) {
      await expireSession();
      return;
    }
    notify(failureMessage(caught));
  } finally {
    uploading.value = false;
  }
}
</script>

<template>
  <div class="stage">
    <div class="shell">
      <div v-if="restoring" class="center fill"><span class="spinner" /></div>

      <form v-else-if="!token" v-show="!top" class="login" @submit.prevent="submit">
        <h1>WhaaVideo</h1>
        <label class="field">
          <span>登录名</span>
          <input v-model="nameInput" type="text" autocomplete="username" :disabled="busy" />
        </label>
        <label class="field">
          <span>口令</span>
          <input
            v-model="password"
            type="password"
            autocomplete="current-password"
            :disabled="busy"
            @keydown.enter.prevent="submit"
          />
        </label>
        <p v-if="loginError" class="error-text center-text">{{ loginError }}</p>
        <button class="btn filled block" type="submit" :disabled="busy">
          <span v-if="busy" class="spinner tiny light" />
          <span v-else>登录</span>
        </button>
        <button class="btn text server-link" type="button" :disabled="busy" @click="push({ name: 'settings' })">
          <Icon name="dns" :size="18" />
          <span>服务器：{{ apiRoot() }}</span>
        </button>
      </form>

      <div v-else-if="sessionError && !accountKind" v-show="!top" class="center fill session-error">
        <p>{{ sessionError }}</p>
        <button class="btn filled" type="button" :disabled="busy" @click="retry">
          <span v-if="busy" class="spinner tiny light" />
          <span v-else>重试</span>
        </button>
        <button class="btn text" type="button" @click="logout(true)">返回登录</button>
      </div>

      <div v-else-if="signedIn" v-show="!top" class="main">
        <HomeView v-show="tab === 'home'" />
        <LibraryView v-show="tab === 'library'" />
        <MaintenanceView v-if="administrator" v-show="tab === 'maintenance'" />
        <MyView v-show="tab === 'my'" />
        <nav class="navbar" :aria-label="administrator ? '管理员导航' : '导航'">
          <button class="nav-item" :class="{ active: tab === 'home' }" type="button" @click="selectTab('home')">
            <span class="indicator"><Icon :name="tab === 'home' ? 'home' : 'home_outline'" /></span>
            <span>首页</span>
          </button>
          <button class="nav-item" :class="{ active: tab === 'library' }" type="button" @click="selectTab('library')">
            <span class="indicator"><Icon :name="tab === 'library' ? 'folder' : 'folder_outline'" /></span>
            <span>资源库</span>
          </button>
          <button v-if="administrator" class="nav-item" type="button" @click="uploadFromCenter">
            <span class="indicator">
              <span v-if="uploading" class="spinner tiny" />
              <Icon v-else name="add_circle_outline" />
            </span>
            <span>上传</span>
          </button>
          <button
            v-if="administrator"
            class="nav-item"
            :class="{ active: tab === 'maintenance' }"
            type="button"
            @click="selectTab('maintenance')"
          >
            <span class="indicator"><Icon name="build" /></span>
            <span>维护</span>
          </button>
          <button class="nav-item" :class="{ active: tab === 'my' }" type="button" @click="selectTab('my')">
            <span class="indicator"><Icon :name="tab === 'my' ? 'person' : 'person_outline'" /></span>
            <span>我的</span>
          </button>
        </nav>
      </div>

      <template v-for="screen in stack" :key="screen.key">
        <div v-show="top?.key === screen.key" class="overlay">
          <ServerSettingsView v-if="screen.name === 'settings'" />
          <SourceListView v-else-if="screen.name === 'sources'" />
          <SourceEditorView v-else-if="screen.name === 'source-editor'" :source="editorSource(screen)" />
          <AccountView v-else-if="screen.name === 'accounts'" />
          <DirectoryPickerView
            v-else-if="screen.name === 'picker'"
            :title="pickerTitle(screen)"
            :excluded-ids="pickerExcluded(screen)"
            :allow-root="pickerAllowRoot(screen)"
          />
          <ImagePreviewView v-else-if="screen.name === 'image'" :file="fileOf(screen)" />
          <TextPreviewView v-else-if="screen.name === 'text'" :file="fileOf(screen)" />
          <HtmlPreviewView v-else-if="screen.name === 'html'" :file="fileOf(screen)" />
          <OfficePreviewView v-else-if="screen.name === 'office'" :file="fileOf(screen)" />
          <VideoPlaybackView v-else-if="screen.name === 'video'" :file="fileOf(screen)" />
        </div>
      </template>

      <input ref="fileInput" class="hidden-input" type="file" @change="onPicked" />
      <div v-if="snack" class="snack">{{ snack }}</div>
    </div>
  </div>
</template>
