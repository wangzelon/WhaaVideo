import { computed, ref } from "vue";

const tokenKey = "whaa-token";
const kindKey = "whaa-account-kind";
const loginKey = "whaa-login-name";

/** The login this browser holds. It is kept so a reload stays signed in. */
export const token = ref(sessionStorage.getItem(tokenKey) ?? "");
export const accountKind = ref(sessionStorage.getItem(kindKey) ?? "");
export const currentLoginName = ref(sessionStorage.getItem(loginKey) ?? "");
export const administrator = computed(() => accountKind.value === "ADMINISTRATOR");

export class ApiError extends Error {
  constructor(
    readonly status: number,
    message: string,
  ) {
    super(message);
    this.name = "ApiError";
  }
}

function forget(): void {
  token.value = "";
  accountKind.value = "";
  currentLoginName.value = "";
  sessionStorage.removeItem(tokenKey);
  sessionStorage.removeItem(kindKey);
  sessionStorage.removeItem(loginKey);
}

/** Ends this browser's login state without waiting for the server. */
export function forgetLogin(): void {
  forget();
}

function failure(response: Response): ApiError {
  if (response.status === 401) {
    forget();
    return new ApiError(401, "登录已过期，请重新登录");
  }
  const messages: Record<number, string> = {
    400: "请求不符合要求",
    403: "当前账号无权执行这个操作",
    404: "找不到对应的内容",
    409: "服务器拒绝了这次操作",
    413: "文件太大：单个文件最大 5 GB",
  };
  return new ApiError(
    response.status,
    messages[response.status] ?? `请求失败（${response.status}）`,
  );
}

async function send<T>(
  method: string,
  path: string,
  body?: unknown,
  form?: FormData,
): Promise<T> {
  const headers: Record<string, string> = {};
  if (token.value) headers.Authorization = `Bearer ${token.value}`;
  let payload: BodyInit | undefined;
  if (form) {
    payload = form;
  } else if (body !== undefined) {
    headers["Content-Type"] = "application/json";
    payload = JSON.stringify(body);
  }
  const response = await fetch(path, { method, headers, body: payload });
  if (!response.ok) throw failure(response);
  if (response.status === 204) return undefined as T;
  const text = await response.text();
  return (text ? (JSON.parse(text) as T) : undefined) as T;
}

export const api = {
  get<T>(path: string): Promise<T> {
    return send<T>("GET", path);
  },
  post<T>(path: string, body?: unknown): Promise<T> {
    return send<T>("POST", path, body);
  },
  put<T>(path: string, body?: unknown): Promise<T> {
    return send<T>("PUT", path, body);
  },
  patch<T>(path: string, body?: unknown): Promise<T> {
    return send<T>("PATCH", path, body);
  },
  delete(path: string): Promise<void> {
    return send<void>("DELETE", path);
  },
  upload<T>(path: string, file: File, fields: Record<string, string> = {}): Promise<T> {
    const form = new FormData();
    form.append("file", file);
    for (const [key, value] of Object.entries(fields)) form.append(key, value);
    return send<T>("POST", path, undefined, form);
  },
};

/** Opens a login and remembers who it belongs to. */
export async function login(loginName: string, password: string): Promise<void> {
  const response = await fetch("/logins", {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify({ loginName, password }),
  });
  if (!response.ok) throw new ApiError(response.status, "登录名或口令不正确");
  const body = (await response.json()) as { token: string };
  token.value = body.token;
  sessionStorage.setItem(tokenKey, body.token);
  currentLoginName.value = loginName;
  sessionStorage.setItem(loginKey, loginName);
  const home = await api.get<{ accountKind: string }>("/home");
  accountKind.value = home.accountKind;
  sessionStorage.setItem(kindKey, home.accountKind);
}

/** Ends only this browser's login; other clients keep theirs. */
export async function logout(): Promise<void> {
  if (token.value) {
    try {
      await fetch("/logins/current", {
        method: "DELETE",
        headers: { Authorization: `Bearer ${token.value}` },
      });
    } catch {
      // A login the server already forgot is already ended.
    }
  }
  forget();
}

/** Loads a picture's bytes so the page can show it with the login attached. */
export async function inlineImage(fileId: string): Promise<Blob> {
  const response = await fetch(`/files/${fileId}/inline`, {
    headers: { Authorization: `Bearer ${token.value}` },
  });
  if (!response.ok) throw failure(response);
  return response.blob();
}

/** Loads a plain text file's content, decoded as UTF-8. */
export async function inlineText(fileId: string): Promise<string> {
  const response = await fetch(`/files/${fileId}/inline`, {
    headers: { Authorization: `Bearer ${token.value}` },
  });
  if (!response.ok) throw failure(response);
  return response.text();
}

/** Saves the original of a file through the browser's download mechanism. */
export async function downloadOriginal(fileId: string, fileName: string): Promise<void> {
  const response = await fetch(`/files/${fileId}/original`, {
    headers: { Authorization: `Bearer ${token.value}` },
  });
  if (!response.ok) throw failure(response);
  const url = URL.createObjectURL(await response.blob());
  const link = document.createElement("a");
  link.href = url;
  link.download = fileName;
  link.click();
  URL.revokeObjectURL(url);
}
