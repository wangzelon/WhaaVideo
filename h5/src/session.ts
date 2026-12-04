import { computed, ref } from "vue";
import { effectiveBaseUrl } from "./serverAddress";
import { popAll } from "./nav";

const baseKey = "whaa-h5-base-url";
const tokenKey = "whaa-h5-token";
const nameKey = "whaa-h5-login-name";

export const baseUrl = ref(localStorage.getItem(baseKey) ?? "");
export const token = ref(localStorage.getItem(tokenKey) ?? "");
export const loginName = ref(localStorage.getItem(nameKey) ?? "");
export const accountKind = ref("");
export const sessionError = ref<string | null>(null);
export const loginError = ref<string | null>(null);
export const restoring = ref(true);
export const homeNonce = ref(0);
export const libraryNonce = ref(0);

export const administrator = computed(() => accountKind.value === "ADMINISTRATOR");

export class ApiError extends Error {
  constructor(
    readonly status: number | null,
    message: string,
  ) {
    super(message);
    this.name = "ApiError";
  }

  get expired(): boolean {
    return this.status === 401;
  }
}

export function apiRoot(): string {
  return effectiveBaseUrl(baseUrl.value).replace(/\/+$/, "");
}

function messageFor(status: number): string {
  switch (status) {
    case 401:
      return "登录已过期，请重新登录";
    case 403:
      return "当前账号无权执行此操作";
    case 404:
      return "找不到对应的内容";
    case 409:
      return "服务器拒绝了这次操作";
    case 503:
      return "预览服务暂不可用";
    default:
      return `请求失败（${status}）`;
  }
}

async function send(
  method: string,
  path: string,
  body?: unknown,
  form?: FormData,
  timeoutMs = 12_000,
): Promise<Response> {
  const headers: Record<string, string> = {};
  if (token.value) headers.Authorization = `Bearer ${token.value}`;
  let payload: BodyInit | undefined;
  if (form) {
    payload = form;
  } else if (body !== undefined) {
    headers["Content-Type"] = "application/json";
    payload = JSON.stringify(body);
  }
  const controller = new AbortController();
  const timer = window.setTimeout(() => controller.abort(), timeoutMs);
  try {
    return await fetch(`${apiRoot()}${path}`, {
      method,
      headers,
      body: payload,
      signal: controller.signal,
    });
  } catch (caught) {
    if (caught instanceof DOMException && caught.name === "AbortError") {
      throw new ApiError(null, timeoutMs > 20_000 ? "上传超时，请检查网络后重试" : "无法连接服务器，请稍后重试");
    }
    throw new ApiError(null, "无法连接服务器，请稍后重试");
  } finally {
    window.clearTimeout(timer);
  }
}

async function readJson(response: Response): Promise<Record<string, unknown>> {
  if (response.status === 401) throw new ApiError(401, "登录已过期，请重新登录");
  if (response.ok) {
    const text = await response.text();
    if (!text) return {};
    try {
      const parsed: unknown = JSON.parse(text);
      return parsed && typeof parsed === "object" ? (parsed as Record<string, unknown>) : {};
    } catch {
      throw new ApiError(null, "服务器返回了无法识别的数据");
    }
  }
  throw new ApiError(response.status, messageFor(response.status));
}

export const api = {
  get(path: string): Promise<Record<string, unknown>> {
    return send("GET", path).then(readJson);
  },
  post(path: string, body?: unknown): Promise<Record<string, unknown>> {
    return send("POST", path, body).then(readJson);
  },
  put(path: string, body?: unknown): Promise<Record<string, unknown>> {
    return send("PUT", path, body).then(readJson);
  },
  patch(path: string, body?: unknown): Promise<Record<string, unknown>> {
    return send("PATCH", path, body).then(readJson);
  },
  async delete(path: string): Promise<void> {
    const response = await send("DELETE", path);
    if (response.status === 401) throw new ApiError(401, "登录已过期，请重新登录");
    if (response.status === 204 || response.ok) return;
    throw new ApiError(response.status, messageFor(response.status));
  },
  async text(path: string): Promise<string> {
    const response = await send("GET", path);
    if (response.status === 401) throw new ApiError(401, "登录已过期，请重新登录");
    if (!response.ok) throw new ApiError(response.status, messageFor(response.status));
    return response.text();
  },
  async blob(path: string): Promise<Blob> {
    const response = await send("GET", path);
    if (response.status === 401) throw new ApiError(401, "登录已过期，请重新登录");
    if (!response.ok) throw new ApiError(response.status, messageFor(response.status));
    return response.blob();
  },
  upload(path: string, file: File, fields: Record<string, string> = {}): Promise<Record<string, unknown>> {
    const form = new FormData();
    form.append("file", file, file.name);
    for (const [key, value] of Object.entries(fields)) form.append(key, value);
    return send("POST", path, undefined, form, 60 * 60 * 1000).then(readJson);
  },
  async download(path: string, name: string): Promise<void> {
    const blob = await api.blob(path);
    const url = URL.createObjectURL(blob);
    const link = document.createElement("a");
    link.href = url;
    link.download = name;
    link.click();
    URL.revokeObjectURL(url);
  },
};

export async function probe(url: string): Promise<string | null> {
  const root = url.replace(/\/+$/, "");
  const controller = new AbortController();
  const timer = window.setTimeout(() => controller.abort(), 8000);
  try {
    const response = await fetch(`${root}/home`, { signal: controller.signal });
    if (response.status === 401 || response.status === 403) return null;
    if (response.status >= 200 && response.status < 300) return null;
    return `服务器有回应，但不像是这个服务的地址（${response.status}）`;
  } catch {
    return `连不上 ${root}，请检查 IP、端口和网络`;
  } finally {
    window.clearTimeout(timer);
  }
}

function rememberToken(value: string): void {
  token.value = value;
  if (value) localStorage.setItem(tokenKey, value);
  else localStorage.removeItem(tokenKey);
}

function rememberName(value: string): void {
  loginName.value = value;
  if (value) localStorage.setItem(nameKey, value);
  else localStorage.removeItem(nameKey);
}

export function rememberBase(value: string): void {
  baseUrl.value = value;
  if (value) localStorage.setItem(baseKey, value);
  else localStorage.removeItem(baseKey);
}

export async function login(name: string, password: string): Promise<void> {
  let response: Response;
  try {
    const controller = new AbortController();
    const timer = window.setTimeout(() => controller.abort(), 12_000);
    try {
      response = await fetch(`${apiRoot()}/logins`, {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({ loginName: name, password }),
        signal: controller.signal,
      });
    } finally {
      window.clearTimeout(timer);
    }
  } catch {
    throw new ApiError(null, "无法连接服务器，请稍后重试");
  }
  if (response.status === 401 || response.status === 400) {
    throw new ApiError(401, "登录名或口令不正确");
  }
  if (!response.ok) throw new ApiError(response.status, `登录没有完成（${response.status}）`);
  const body = (await response.json()) as { token?: string };
  if (!body.token) throw new ApiError(null, "服务器返回了无法识别的数据");
  rememberToken(body.token);
  rememberName(name);
  await bootstrap();
}

export async function endLogin(): Promise<void> {
  if (!token.value) return;
  try {
    await fetch(`${apiRoot()}/logins/current`, {
      method: "DELETE",
      headers: { Authorization: `Bearer ${token.value}` },
    });
  } catch {
    // A login the server already forgot is already ended.
  }
}

export async function logout(localOnly = false): Promise<void> {
  if (!localOnly) await endLogin();
  rememberToken("");
  rememberName("");
  accountKind.value = "";
  sessionError.value = null;
}

export async function expireSession(): Promise<void> {
  await logout(true);
  loginError.value = "登录已过期，请重新登录";
  popAll();
}

export async function bootstrap(): Promise<void> {
  sessionError.value = null;
  try {
    const data = await api.get("/home");
    accountKind.value = String(data.accountKind ?? "");
    sessionError.value = null;
  } catch (caught) {
    if (caught instanceof ApiError && caught.expired) {
      await logout(true);
      loginError.value = "登录已过期，请重新登录";
      return;
    }
    sessionError.value = caught instanceof ApiError ? caught.message : "无法连接服务器，请稍后重试";
  }
}

export async function restore(): Promise<void> {
  restoring.value = true;
  try {
    if (!token.value) return;
    await bootstrap();
  } finally {
    restoring.value = false;
  }
}

export function failureMessage(caught: unknown, fallback = "无法连接服务器，请稍后重试"): string {
  return caught instanceof ApiError ? caught.message : fallback;
}

export function isExpired(caught: unknown): boolean {
  return caught instanceof ApiError && caught.expired;
}
