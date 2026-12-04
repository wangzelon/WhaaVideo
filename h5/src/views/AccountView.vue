<script setup lang="ts">
import { onMounted, ref } from "vue";
import AppBar from "../components/AppBar.vue";
import Dialog from "../components/Dialog.vue";
import Icon from "../components/Icon.vue";
import PullRefresh from "../components/PullRefresh.vue";
import { requestBack } from "../nav";
import { api, ApiError, expireSession, failureMessage, isExpired } from "../session";
import { asAccount, asRecords, type AccountItem } from "../types";

const accounts = ref<AccountItem[]>([]);
const loading = ref(true);
const error = ref("");
const notice = ref("");
const busyId = ref("");

const creating = ref(false);
const createName = ref("");
const createPassword = ref("");
const createKind = ref("ORDINARY");

const editing = ref<AccountItem | null>(null);
const editName = ref("");
const editKind = ref("ORDINARY");

const resetting = ref<AccountItem | null>(null);
const resetPassword = ref("");

async function load(): Promise<void> {
  try {
    const data = await api.get("/accounts");
    accounts.value = asRecords(data.accounts).map(asAccount);
    loading.value = false;
    error.value = "";
  } catch (caught) {
    if (isExpired(caught)) {
      await expireSession();
      return;
    }
    error.value = failureMessage(caught);
    loading.value = false;
  }
}

async function create(): Promise<void> {
  creating.value = false;
  try {
    await api.post("/accounts", {
      loginName: createName.value.trim(),
      password: createPassword.value,
      kind: createKind.value,
    });
    notice.value = "账号已创建";
    error.value = "";
    await load();
  } catch (caught) {
    if (isExpired(caught)) {
      await expireSession();
      return;
    }
    error.value = caught instanceof ApiError && caught.status === 409 ? "登录名已被使用" : "账号没有创建";
  }
}

async function patch(
  account: AccountItem,
  body: Record<string, unknown>,
  conflict: string,
  failure: string,
): Promise<void> {
  busyId.value = account.id;
  error.value = "";
  notice.value = "";
  try {
    const updated = await api.patch(`/accounts/${account.id}`, body);
    if (updated.currentLoginInvalidated === true) {
      await expireSession();
      return;
    }
    await load();
  } catch (caught) {
    if (isExpired(caught)) {
      await expireSession();
      return;
    }
    error.value = caught instanceof ApiError && caught.status === 409 ? conflict : failure;
  } finally {
    busyId.value = "";
  }
}

async function saveEdit(): Promise<void> {
  const account = editing.value;
  editing.value = null;
  if (!account) return;
  await patch(
    account,
    { loginName: editName.value.trim(), kind: editKind.value },
    "不能修改自己的类型，也不能把最后一名管理员改成普通账号",
    "账号修改没有保存",
  );
}

async function savePassword(): Promise<void> {
  const account = resetting.value;
  const password = resetPassword.value;
  resetting.value = null;
  if (!account || !password) return;
  await patch(account, { password }, "口令不符合要求", "口令没有重设");
}

function openCreate(): void {
  createName.value = "";
  createPassword.value = "";
  createKind.value = "ORDINARY";
  creating.value = true;
}

function openEdit(account: AccountItem): void {
  editName.value = account.loginName;
  editKind.value = account.kind;
  editing.value = account;
}

function openReset(account: AccountItem): void {
  resetPassword.value = "";
  resetting.value = account;
}

onMounted(() => void load());
</script>

<template>
  <section class="overlay-page">
    <AppBar title="账号管理" back @back="requestBack">
      <button class="icon-btn" type="button" aria-label="刷新" @click="load"><Icon name="refresh" /></button>
    </AppBar>
    <PullRefresh :refreshing="loading && accounts.length > 0" @refresh="load">
      <div v-if="loading && accounts.length === 0" class="linear" />
      <div v-if="error" class="banner"><Icon name="error_outline" /><span>{{ error }}</span></div>
      <div v-if="notice" class="banner"><Icon name="info_outline" /><span>{{ notice }}</span></div>
      <article v-for="account in accounts" :key="account.id" class="card">
        <div class="card-head">
          <h2>{{ account.loginName }}</h2>
          <span class="chip">{{ account.kind === "ADMINISTRATOR" ? "管理员账号" : "普通账号" }}</span>
          <span v-if="!account.enabled" class="chip">已停用</span>
        </div>
        <div class="actions">
          <button class="btn outlined" type="button" :disabled="busyId === account.id" @click="openEdit(account)">
            <Icon name="edit" :size="18" />改登录名和类型
          </button>
          <button class="btn outlined" type="button" :disabled="busyId === account.id" @click="openReset(account)">
            <Icon name="password" :size="18" />重设口令
          </button>
          <button
            class="btn text"
            type="button"
            :disabled="busyId === account.id"
            @click="patch(account, { enabled: !account.enabled }, '不能停用自己，也不能停用最后一名管理员', account.enabled ? '账号没有停用' : '账号没有启用')"
          >
            <Icon :name="account.enabled ? 'block' : 'check_circle'" :size="18" />
            {{ account.enabled ? "停用" : "启用" }}
          </button>
        </div>
      </article>
    </PullRefresh>
    <button class="fab" type="button" @click="openCreate"><Icon name="person_add" />新建账号</button>
    <Dialog v-if="creating" title="新建账号" confirm-label="创建" @cancel="creating = false" @confirm="create">
      <label class="field"><span>登录名</span><input v-model="createName" type="text" /></label>
      <label class="field"><span>初始口令</span><input v-model="createPassword" type="password" /></label>
      <label class="field">
        <span>账号类型</span>
        <select v-model="createKind">
          <option value="ORDINARY">普通账号</option>
          <option value="ADMINISTRATOR">管理员账号</option>
        </select>
      </label>
    </Dialog>
    <Dialog v-if="editing" title="修改登录名和类型" confirm-label="保存" @cancel="editing = null" @confirm="saveEdit">
      <label class="field"><span>登录名</span><input v-model="editName" type="text" /></label>
      <label class="field">
        <span>账号类型</span>
        <select v-model="editKind">
          <option value="ORDINARY">普通账号</option>
          <option value="ADMINISTRATOR">管理员账号</option>
        </select>
      </label>
      <p class="hint">改登录名或类型后，这个账号的全部登录会失效。</p>
    </Dialog>
    <Dialog
      v-if="resetting"
      :title="`重设“${resetting.loginName}”的口令`"
      confirm-label="重设"
      @cancel="resetting = null"
      @confirm="savePassword"
    >
      <label class="field"><span>新口令</span><input v-model="resetPassword" type="password" /></label>
    </Dialog>
  </section>
</template>
