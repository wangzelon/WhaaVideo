/** A server address made of a scheme, a host and an optional port. */
export interface ServerAddress {
  scheme: "http" | "https";
  host: string;
  port: number | null;
}

export function parseServerAddress(value: string): ServerAddress {
  const trimmed = value.trim();
  try {
    const uri = new URL(trimmed);
    if (uri.hostname) {
      return {
        scheme: uri.protocol === "https:" ? "https" : "http",
        host: uri.hostname,
        port: uri.port ? Number(uri.port) : null,
      };
    }
  } catch {
    // Fall through to the page origin so the form is never empty.
  }
  return parseServerAddress(window.location.origin);
}

export function serverBaseUrl(address: ServerAddress): string {
  return address.port == null
    ? `${address.scheme}://${address.host}`
    : `${address.scheme}://${address.host}:${address.port}`;
}

export function validateHost(host: string): string | null {
  const value = host.trim();
  if (!value) return "请填写服务器地址";
  if (/\s/.test(value)) return "服务器地址里不能有空格";
  if (value.includes("://") || value.includes("/")) return "这里只填 IP 或域名，不要填 http://";
  if (value.includes(":")) return "端口请填在下面的端口里";
  return null;
}

export function validatePort(port: string): string | null {
  const value = port.trim();
  if (!value) return null;
  const parsed = Number(value);
  if (!Number.isInteger(parsed) || parsed < 1 || parsed > 65535) return "端口要在 1 到 65535 之间";
  return null;
}

/** The address requests actually use. An empty saved value means this page's origin. */
export function effectiveBaseUrl(saved: string): string {
  const value = saved.trim().replace(/\/+$/, "");
  if (!value) return window.location.origin;
  return value;
}
