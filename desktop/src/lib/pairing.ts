export interface ParsedPairingLink {
  readonly url: string;
  readonly code: string;
}

/**
 * 规范化宿主机基础 URL：自动补齐 http://、去除尾部斜杠。
 */
export function normalizeBaseUrl(raw: string): string {
  const trimmed = raw.trim();
  if (!trimmed) return "";
  const withScheme = /^https?:\/\//i.test(trimmed) ? trimmed : `http://${trimmed}`;
  return withScheme.replace(/\/+$/, "");
}

/**
 * 解析 `keycode://pair?url=...&code=...` 或 `apsis://pair?...` 配对深链。
 */
export function parsePairingLink(raw: string): ParsedPairingLink | null {
  const trimmed = raw.trim();
  if (!trimmed) return null;
  if (!/^(keycode|apsis):\/\//i.test(trimmed)) return null;
  try {
    const normalized = trimmed.replace(/^(keycode|apsis):\/\//i, "https://");
    const parsed = new URL(normalized);
    const urlParam = parsed.searchParams.get("url")?.trim() ?? "";
    const codeParam = parsed.searchParams.get("code")?.trim() ?? "";
    if (!urlParam || !codeParam) return null;
    return {
      url: normalizeBaseUrl(urlParam),
      code: codeParam,
    };
  } catch {
    return null;
  }
}

/**
 * 将 HTTP(S) 基础地址转换为对应的 WebSocket `/ws?token=...` 地址。
 */
export function buildWebSocketUrl(baseUrl: string, accessToken: string): string {
  const clean = normalizeBaseUrl(baseUrl);
  const wsBase = clean.replace(/^https:\/\//i, "wss://").replace(/^http:\/\//i, "ws://");
  return `${wsBase}/ws?token=${encodeURIComponent(accessToken)}`;
}
