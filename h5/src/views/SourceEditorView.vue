<script setup lang="ts">
import { ref } from "vue";
import AppBar from "../components/AppBar.vue";
import Icon from "../components/Icon.vue";
import { pickDirectory, requestBack } from "../nav";
import { api, ApiError, expireSession, failureMessage, isExpired } from "../session";
import { rootDirectory, type SourceItem } from "../types";

const props = defineProps<{ source: SourceItem | null }>();

const name = ref(props.source?.name ?? "");
const text = ref(props.source?.sourceText ?? "");
const kind = ref<"VIDEO" | "ARTICLE">(props.source?.kind === "ARTICLE" ? "ARTICLE" : "VIDEO");
const documentFormat = ref<"pdf" | "docx">(props.source?.documentFormat === "pdf" ? "pdf" : "docx");
const page = ref(props.source?.page ?? false);
const cycleHours = ref(
  props.source && props.source.cycleMinutes > 0
    ? String(props.source.cycleMinutes / 60).replace(/\.0$/, "")
    : "",
);
const directory = ref(
  !props.source || props.source.directoryId === "root" || !props.source.directoryId
    ? rootDirectory
    : { id: props.source.directoryId, name: props.source.directoryName },
);
const saving = ref(false);
const error = ref("");

async function chooseDirectory(): Promise<void> {
  const chosen = await pickDirectory({ title: "选择来源的目标目录" });
  if (chosen) directory.value = chosen;
}

async function save(): Promise<void> {
  const trimmedName = name.value.trim();
  const trimmedText = text.value.trim();
  const article = kind.value === "ARTICLE";
  const rawHours = cycleHours.value.trim();
  const hours = Number(rawHours);
  if (!trimmedName) {
    error.value = "请填写来源名称";
    return;
  }
  if (!trimmedText) {
    error.value = article ? "请填写文章地址，每行一个" : "请填写页面地址或视频直链";
    return;
  }
  if (rawHours && (!/^\d+$/.test(rawHours) || hours < 1)) {
    error.value = "周期至少为 1 小时，0 表示不重复";
    return;
  }
  saving.value = true;
  error.value = "";
  const body = {
    name: trimmedName,
    sourceText: trimmedText,
    page: article ? false : page.value,
    kind: kind.value,
    documentFormat: article ? documentFormat.value : null,
    directoryId: directory.value.id,
    cycleMinutes: !rawHours || hours <= 0 ? null : hours * 60,
  };
  try {
    if (props.source) await api.put(`/sources/${props.source.id}`, body);
    else await api.post("/sources", body);
    requestBack();
  } catch (caught) {
    if (isExpired(caught)) {
      await expireSession();
      return;
    }
    error.value =
      caught instanceof ApiError && caught.status === 400
        ? "来源没有保存：地址只能是 http 或 https，文章要选择 PDF 或 Word，周期不得短于 1 小时"
        : caught instanceof ApiError
          ? "来源没有保存"
          : failureMessage(caught);
  } finally {
    saving.value = false;
  }
}
</script>

<template>
  <section class="overlay-page">
    <AppBar :title="source ? '修改来源' : '新建来源'" back @back="requestBack">
      <button class="btn text" type="button" :disabled="saving" @click="save">保存</button>
    </AppBar>
    <div class="page-scroll form-page">
      <label class="field">
        <span>来源名称</span>
        <input v-model="name" type="text" />
      </label>
      <label class="field">
        <span>类型</span>
        <select v-model="kind">
          <option value="VIDEO">视频</option>
          <option value="ARTICLE">文章</option>
        </select>
      </label>
      <label v-if="kind === 'VIDEO'" class="switch-row">
        <span>
          <strong>页面来源</strong>
          <small>{{
            page ? "页内链接；微博/小红书/抖音/快手/B站/爱奇艺/腾讯/优酷公开分享页" : "每行一条视频直链"
          }}</small>
        </span>
        <input v-model="page" type="checkbox" role="switch" />
      </label>
      <label v-else class="field">
        <span>总结后的文件</span>
        <select v-model="documentFormat">
          <option value="docx">Word（docx）</option>
          <option value="pdf">PDF</option>
        </select>
      </label>
      <label class="field">
        <span>{{
          kind === "ARTICLE" ? "文章地址（每行一个）" : page ? "页面地址" : "视频直链（每行一个）"
        }}</span>
        <textarea v-model="text" :rows="kind === 'ARTICLE' || !page ? 6 : 3" placeholder="https://" />
      </label>
      <p v-if="kind === 'ARTICLE'" class="sub">
        读取网页正文后入库。未配置总结服务时保存全文。同一地址再次执行会跳过，不会替换已经入库的文件。
      </p>
      <label class="field">
        <span>重复执行间隔（小时，留空表示不重复）</span>
        <input v-model="cycleHours" type="text" inputmode="numeric" />
      </label>
      <button class="tile" type="button" @click="chooseDirectory">
        <Icon name="folder_outline" />
        <span class="grow">
          <span class="title">目标目录</span>
          <span class="sub">{{ directory.name }}</span>
        </span>
        <Icon name="chevron_right" />
      </button>
      <p v-if="error" class="error-text">{{ error }}</p>
      <button class="btn filled block" type="button" :disabled="saving" @click="save">
        <span v-if="saving" class="spinner tiny light" />
        <span v-else>保存来源</span>
      </button>
    </div>
  </section>
</template>
