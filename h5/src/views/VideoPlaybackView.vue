<script setup lang="ts">
import Hls from "hls.js";
import { computed, onMounted, onUnmounted, ref } from "vue";
import AppBar from "../components/AppBar.vue";
import AuthImage from "../components/AuthImage.vue";
import Icon from "../components/Icon.vue";
import Sheet from "../components/Sheet.vue";
import { formatClock, speedLabel } from "../format";
import { requestBack, setBackGuard } from "../nav";
import { api, apiRoot, expireSession, failureMessage, isExpired, token } from "../session";
import type { LibraryFile } from "../types";

const props = defineProps<{ file: LibraryFile }>();
const speeds = [0.5, 0.75, 1, 1.25, 1.5, 2];

const videoRef = ref<HTMLVideoElement | null>(null);
const stage = ref<HTMLElement | null>(null);
const error = ref("");
const ready = ref(false);
const playing = ref(false);
const buffering = ref(true);
const current = ref(0);
const duration = ref(0);
const buffered = ref(0);
const speed = ref(1);
const fullscreen = ref(false);
const controlsVisible = ref(true);
const speedOpen = ref(false);
let player: Hls | null = null;
let playbackGeneration = 0;
let hideTimer = 0;

const bufferLabel = computed(() => {
  const percent = Math.round(buffered.value * 100);
  if (!ready.value) return `正在加载 ${percent}%`;
  if (buffering.value) return `缓冲中 ${percent}%`;
  return `已缓冲 ${percent}%`;
});

function updateBuffer(): void {
  const video = videoRef.value;
  if (!video || !video.duration) {
    buffered.value = 0;
    return;
  }
  duration.value = video.duration;
  current.value = video.currentTime;
  const end = video.buffered.length ? video.buffered.end(video.buffered.length - 1) : 0;
  buffered.value = Math.min(1, end / video.duration);
  buffering.value = video.readyState < 3 && !video.paused;
}

function destroy(): void {
  player?.destroy();
  player = null;
  // Avoid video.load() here: resetting the media element can abort in-flight
  // HLS playlist fetches (Network → canceled) if a new attach is starting.
  const video = videoRef.value;
  if (video) {
    video.pause();
    video.removeAttribute("src");
  }
}

async function start(): Promise<void> {
  const generation = ++playbackGeneration;
  try {
    const status = await api.get(`/files/${props.file.id}/playback/status`);
    if (generation !== playbackGeneration) return;
    if (status.watchable !== true) {
      error.value = "视频尚未转码完成";
      buffering.value = false;
      return;
    }
    const video = videoRef.value;
    if (!video) {
      error.value = "视频加载失败，请稍后重试";
      return;
    }
    if (!Hls.isSupported()) {
      error.value = "当前浏览器不支持 HLS 播放";
      buffering.value = false;
      return;
    }
    // Prefer XHR over progressive Fetch: xhrSetup auth is reliable, and FetchLoader
    // aborts showed up as canceled index.m3u8 requests in the admin player.
    const hls = new Hls({
      enableWorker: true,
      lowLatencyMode: false,
      backBufferLength: 90,
      maxBufferLength: 180,
      maxMaxBufferLength: 900,
      maxBufferSize: 250 * 1000 * 1000,
      startFragPrefetch: true,
      autoStartLoad: true,
      progressive: false,
      xhrSetup(xhr) {
        xhr.setRequestHeader("Authorization", `Bearer ${token.value}`);
      },
    });
    if (generation !== playbackGeneration) {
      hls.destroy();
      return;
    }
    player = hls;
    let networkRetries = 0;
    hls.on(Hls.Events.ERROR, (_event, data) => {
      if (generation !== playbackGeneration) return;
      if (!data.fatal) return;
      if (data.type === Hls.ErrorTypes.NETWORK_ERROR && networkRetries < 2) {
        networkRetries += 1;
        hls.startLoad();
        return;
      }
      if (data.type === Hls.ErrorTypes.MEDIA_ERROR) {
        hls.recoverMediaError();
        return;
      }
      error.value = "视频播放失败，请检查网络后重试";
      destroy();
    });
    hls.on(Hls.Events.MANIFEST_PARSED, () => {
      if (generation !== playbackGeneration) return;
      ready.value = true;
      video.playbackRate = speed.value;
      void video.play().catch(() => {
        playing.value = false;
      });
    });
    hls.loadSource(`${apiRoot()}/files/${props.file.id}/playback/index.m3u8`);
    hls.attachMedia(video);
  } catch (caught) {
    if (generation !== playbackGeneration) return;
    if (isExpired(caught)) {
      await expireSession();
      return;
    }
    error.value = failureMessage(caught, "视频加载失败，请稍后重试");
    buffering.value = false;
  }
}

function togglePlay(): void {
  const video = videoRef.value;
  if (!video) return;
  if (video.paused) void video.play();
  else video.pause();
}

function seek(event: Event): void {
  const video = videoRef.value;
  if (!video) return;
  video.currentTime = Number((event.target as HTMLInputElement).value);
}

async function enterFullscreen(): Promise<void> {
  history.pushState({ whaaFs: true }, "");
  fullscreen.value = true;
  controlsVisible.value = true;
  const node = stage.value;
  if (node?.requestFullscreen) {
    try {
      await node.requestFullscreen();
    } catch {
      // CSS fullscreen still covers the page when the browser refuses the API.
    }
  }
}

function leaveFullscreen(): void {
  fullscreen.value = false;
  if (document.fullscreenElement) void document.exitFullscreen();
}

function toggleFullscreen(): void {
  if (fullscreen.value) requestBack();
  else void enterFullscreen();
}

function toggleControls(): void {
  if (!fullscreen.value) return;
  controlsVisible.value = !controlsVisible.value;
}

function applySpeed(value: number): void {
  speed.value = value;
  if (videoRef.value) videoRef.value.playbackRate = value;
  speedOpen.value = false;
}

function onTime(): void {
  playing.value = videoRef.value ? !videoRef.value.paused : false;
  updateBuffer();
}

function onFullscreenChange(): void {
  if (!document.fullscreenElement && fullscreen.value && history.state?.whaaFs) requestBack();
}

onMounted(() => {
  setBackGuard(() => {
    if (!fullscreen.value) return false;
    leaveFullscreen();
    return true;
  });
  document.addEventListener("fullscreenchange", onFullscreenChange);
  const video = videoRef.value;
  video?.addEventListener("timeupdate", onTime);
  video?.addEventListener("progress", onTime);
  video?.addEventListener("waiting", () => {
    buffering.value = true;
  });
  video?.addEventListener("playing", () => {
    playing.value = true;
    buffering.value = false;
    ready.value = true;
  });
  video?.addEventListener("pause", () => {
    playing.value = false;
  });
  video?.addEventListener("loadedmetadata", onTime);
  void start();
  hideTimer = window.setInterval(updateBuffer, 500);
});

onUnmounted(() => {
  playbackGeneration += 1;
  window.clearInterval(hideTimer);
  document.removeEventListener("fullscreenchange", onFullscreenChange);
  setBackGuard(null);
  destroy();
  if (fullscreen.value && document.fullscreenElement) void document.exitFullscreen();
});
</script>

<template>
  <section ref="stage" class="overlay-page video-page" :class="{ fullscreen }">
    <AppBar v-if="!fullscreen" :title="file.name" back @back="requestBack" />
    <div class="video-body" @click="toggleControls">
      <div v-if="error" class="center fill">
        <Icon name="error_outline" :size="40" />
        <p>{{ error }}</p>
      </div>
      <div v-else class="player-frame" :class="{ ready }">
        <AuthImage
          v-if="!ready"
          class="poster"
          :path="`/files/${file.id}/playback/poster.jpg`"
          alt=""
        />
        <video ref="videoRef" playsinline />
        <div v-if="!ready" class="buffer-overlay">
          <div class="linear determinate"><span :style="{ width: `${buffered * 100}%` }" /></div>
          <p>{{ bufferLabel }}</p>
        </div>
        <div v-if="fullscreen && controlsVisible" class="fs-top">
          <button class="icon-btn light" type="button" aria-label="退出全屏" @click.stop="toggleFullscreen">
            <Icon name="arrow_back" />
          </button>
          <span>{{ file.name }}</span>
        </div>
        <div v-if="ready && (!fullscreen || controlsVisible)" class="controls" @click.stop>
          <div class="scrub">
            <span class="scrub-buf" :style="{ width: `${buffered * 100}%` }" />
            <input type="range" min="0" :max="duration || 0" step="0.1" :value="current" @input="seek" />
          </div>
          <div class="control-row">
            <button
              class="icon-btn play-toggle"
              type="button"
              :aria-label="playing ? '暂停' : '播放'"
              @click="togglePlay"
            >
              <Icon :name="playing ? 'pause' : 'play_circle'" :size="36" />
            </button>
            <span>{{ formatClock(current) }} / {{ formatClock(duration) }}</span>
            <span class="spacer" />
            <button class="btn text" type="button" @click="speedOpen = true">{{ speedLabel(speed) }}</button>
            <button class="icon-btn" type="button" :aria-label="fullscreen ? '退出全屏' : '全屏'" @click="toggleFullscreen">
              <Icon :name="fullscreen ? 'fullscreen_exit' : 'fullscreen'" />
            </button>
          </div>
          <p v-if="buffering" class="buffer-line">{{ bufferLabel }}</p>
        </div>
      </div>
    </div>
    <Sheet v-if="speedOpen" @close="speedOpen = false">
      <p class="sheet-title">播放倍速</p>
      <button v-for="item in speeds" :key="item" class="tile" type="button" @click="applySpeed(item)">
        <span class="title">{{ speedLabel(item) }}</span>
        <Icon v-if="item === speed" name="check" />
      </button>
    </Sheet>
  </section>
</template>
