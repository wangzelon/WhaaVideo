<script setup lang="ts">
import { ref } from "vue";
import AppModal from "../components/AppModal.vue";
import { ApiError, api, currentLoginName, forgetLogin } from "../api";
import type { AccountItem } from "../types";

const emit = defineEmits<{ notice: [message: string] }>();

type Kind = AccountItem["kind"];
type AccountResponse = AccountItem & { currentLoginInvalidated?: boolean };

const accounts = ref<AccountItem[]>([]);
const loading = ref(false);
const busy = ref(false);
const error = ref("");

const createOpen = ref(false);
const newLoginName = ref("");
const newPassword = ref("");
const newKind = ref<Kind>("ORDINARY");

const editTarget = ref<AccountItem | null>(null);
const editLoginName = ref("");
const editKind = ref<Kind>("ORDINARY");

const passwordTarget = ref<AccountItem | null>(null);
const passwordDraft = ref("");

function messageOf(caught: unknown, fallback: string): string {
  return caught instanceof ApiError ? caught.message : fallback;
}

function kindLabel(kind: Kind): string {
  return kind === "ADMINISTRATOR" ? "管理员账号" : "普通账号";
}

async function load(): Promise<void> {
  loading.value = true;
  error.value = "";
  try {
    const body = await api.get<{ accounts: AccountItem[] }>("/accounts");
    accounts.value = body.accounts;
  } catch (caught) {
    error.value = messageOf(caught, "账号没有加载");
  } finally {
    loading.value = false;
  }
}

function openCreate(): void {
  newLoginName.value = "";
  newPassword.value = "";
  newKind.value = "ORDINARY";
  createOpen.value = true;
}

async function create(): Promise<void> {
  const loginName = newLoginName.value.trim();
  if (!loginName || !newPassword.value) {
    error.value = "请填写登录名和初始口令";
    return;
  }
  busy.value = true;
  try {
    await api.post("/accounts", {
      loginName,
      password: newPassword.value,
      kind: newKind.value,
    });
    createOpen.value = false;
    emit("notice", `账号“${loginName}”已创建`);
    await load();
  } catch (caught) {
    error.value =
      caught instanceof ApiError && caught.status === 409
        ? "登录名已被使用"
        : messageOf(caught, "账号没有创建");
    createOpen.value = false;
  } finally {
    busy.value = false;
  }
}

function openEdit(account: AccountItem): void {
  editTarget.value = account;
  editLoginName.value = account.loginName;
  editKind.value = account.kind;
}

async function saveEdit(): Promise<void> {
  const target = editTarget.value;
  const loginName = editLoginName.value.trim();
  if (!target || !loginName) return;
  busy.value = true;
  try {
    const updated = await api.patch<AccountResponse>(`/accounts/${target.id}`, {
      loginName,
      kind: editKind.value,
    });
    editTarget.value = null;
    if (updated.currentLoginInvalidated) {
      forgetLogin();
      return;
    }
    emit("notice", "账号已更新");
    await load();
  } catch (caught) {
    error.value =
      caught instanceof ApiError && caught.status === 409
        ? "不能修改自己的类型，也不能把最后一名管理员改成普通账号"
        : messageOf(caught, "账号修改没有保存");
    editTarget.value = null;
  } finally {
    busy.value = false;
  }
}

function openPassword(account: AccountItem): void {
  passwordTarget.value = account;
  passwordDraft.value = "";
}

async function resetPassword(): Promise<void> {
  const target = passwordTarget.value;
  if (!target || !passwordDraft.value) return;
  busy.value = true;
  try {
    const updated = await api.patch<AccountResponse>(`/accounts/${target.id}`, {
      password: passwordDraft.value,
    });
    passwordTarget.value = null;
    if (updated.currentLoginInvalidated) {
      forgetLogin();
      return;
    }
    emit("notice", "口令已重设，这个账号的全部登录已失效");
    await load();
  } catch (caught) {
    error.value = messageOf(caught, "口令没有重设");
    passwordTarget.value = null;
  } finally {
    busy.value = false;
  }
}

async function toggle(account: AccountItem): Promise<void> {
  busy.value = true;
  try {
    const updated = await api.patch<AccountResponse>(`/accounts/${account.id}`, {
      enabled: !account.enabled,
    });
    if (updated.currentLoginInvalidated) {
      forgetLogin();
      return;
    }
    emit("notice", account.enabled ? "账号已停用" : "账号已启用");
    await load();
  } catch (caught) {
    error.value =
      caught instanceof ApiError && caught.status === 409
        ? "不能停用自己，也不能停用最后一名管理员"
        : messageOf(caught, "账号没有更新");
  } finally {
    busy.value = false;
  }
}

void load();
</script>

<template>
  <section class="panel">
    <header class="panel-head">
      <h2>账号</h2>
      <div class="row">
        <button class="btn" type="button" :disabled="loading" @click="load">刷新</button>
        <button class="btn btn-primary" type="button" @click="openCreate">新建账号</button>
      </div>
    </header>
    <div class="panel-body stack">
      <p v-if="error" class="error-line">{{ error }}</p>
      <p v-if="loading" class="muted">加载中…</p>
      <div class="table-wrap">
        <table class="table">
          <thead>
            <tr>
              <th>登录名</th>
              <th>类型</th>
              <th>状态</th>
              <th>操作</th>
            </tr>
          </thead>
          <tbody>
            <tr v-for="account in accounts" :key="account.id">
              <td class="name">
                {{ account.loginName }}
                <span v-if="account.loginName === currentLoginName" class="badge">当前登录</span>
              </td>
              <td>{{ kindLabel(account.kind) }}</td>
              <td>
                <span class="badge" :class="account.enabled ? '' : 'muted'">
                  {{ account.enabled ? "启用" : "已停用" }}
                </span>
              </td>
              <td>
                <div class="actions">
                  <button class="btn btn-quiet" type="button" @click="openEdit(account)">
                    改登录名和类型
                  </button>
                  <button class="btn btn-quiet" type="button" @click="openPassword(account)">
                    重设口令
                  </button>
                  <button
                    class="btn btn-quiet"
                    :class="{ danger: account.enabled }"
                    type="button"
                    :disabled="busy"
                    @click="toggle(account)"
                  >
                    {{ account.enabled ? "停用" : "启用" }}
                  </button>
                </div>
              </td>
            </tr>
          </tbody>
        </table>
      </div>
      <p class="muted small">
        账号不删除，只能停用。停用、改登录名或重设口令都会让这个账号的全部登录失效；改自己的凭据后当前网页会退出。
      </p>
    </div>
  </section>

  <AppModal :open="createOpen" title="新建账号" @close="createOpen = false">
    <div class="stack">
      <label class="field">
        <span>登录名</span>
        <input v-model="newLoginName" autofocus />
      </label>
      <label class="field">
        <span>初始口令</span>
        <input v-model="newPassword" type="password" />
      </label>
      <label class="field">
        <span>账号类型</span>
        <select v-model="newKind">
          <option value="ORDINARY">普通账号</option>
          <option value="ADMINISTRATOR">管理员账号</option>
        </select>
      </label>
    </div>
    <template #footer>
      <button class="btn" type="button" @click="createOpen = false">取消</button>
      <button class="btn btn-primary" type="button" :disabled="busy" @click="create">创建</button>
    </template>
  </AppModal>

  <AppModal
    :open="editTarget !== null"
    :title="editTarget ? `修改“${editTarget.loginName}”` : '修改账号'"
    @close="editTarget = null"
  >
    <div class="stack">
      <label class="field">
        <span>登录名</span>
        <input v-model="editLoginName" autofocus />
      </label>
      <label class="field">
        <span>账号类型</span>
        <select v-model="editKind">
          <option value="ORDINARY">普通账号</option>
          <option value="ADMINISTRATOR">管理员账号</option>
        </select>
      </label>
      <p class="muted small">改登录名或类型后，这个账号的全部登录会失效。</p>
    </div>
    <template #footer>
      <button class="btn" type="button" @click="editTarget = null">取消</button>
      <button class="btn btn-primary" type="button" :disabled="busy" @click="saveEdit">保存</button>
    </template>
  </AppModal>

  <AppModal
    :open="passwordTarget !== null"
    :title="passwordTarget ? `重设“${passwordTarget.loginName}”的口令` : '重设口令'"
    @close="passwordTarget = null"
  >
    <label class="field">
      <span>新口令</span>
      <input v-model="passwordDraft" type="password" autofocus @keyup.enter="resetPassword" />
    </label>
    <template #footer>
      <button class="btn" type="button" @click="passwordTarget = null">取消</button>
      <button class="btn btn-primary" type="button" :disabled="busy" @click="resetPassword">
        重设
      </button>
    </template>
  </AppModal>
</template>
