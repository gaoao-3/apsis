export const BLOCKED_PREVIEW_PORTS = new Set<number>([
  22, 25, 53, 80, 111, 443, 631, 2375, 2376, 3306, 5353, 5432, 6379, 7890, 7891, 9090, 9222, 11211, 27017,
]);

export interface ParsedLocalhostTarget {
  readonly port: number;
  readonly pathWithQuery: string;
  readonly displayUrl: string;
  readonly hostLabel: string;
}

const LOCAL_HOSTS = new Set(["localhost", "127.0.0.1", "0.0.0.0", "::1", "[::1]"]);

export function parseLocalhostUrl(
  rawInput: string,
  opts?: { allowBarePort?: boolean },
): ParsedLocalhostTarget | null {
  const trimmed = rawInput.trim().replace(/^[<("'`]+|[>)"'`.,;!?\u3002\uff0c\uff1b\uff1a\u3001]+$/g, "");
  if (!trimmed) return null;

  if (opts?.allowBarePort) {
    const barePortMatch = /^:?(\d{2,5})(\/.*)?$/.exec(trimmed);
    if (barePortMatch) {
      const port = Number.parseInt(barePortMatch[1], 10);
      if (port < 1 || port > 65535 || BLOCKED_PREVIEW_PORTS.has(port)) return null;
      const suffix = barePortMatch[2] || "/";
      const normalizedPath = suffix.startsWith("/") ? suffix : `/${suffix}`;
      const displaySuffix = normalizedPath === "/" ? "" : normalizedPath;
      return {
        port,
        pathWithQuery: normalizedPath,
        displayUrl: `http://localhost:${port}${displaySuffix}`,
        hostLabel: `localhost:${port}`,
      };
    }
  }

  let candidate = trimmed;
  if (!/^https?:\/\//i.test(candidate)) {
    if (/^(?:localhost|127\.0\.0\.1|0\.0\.0\.0|\[::1\]):\d{2,5}(?:[/?#].*)?$/i.test(candidate)) {
      candidate = `http://${candidate}`;
    } else {
      return null;
    }
  }

  let parsed: URL;
  try {
    parsed = new URL(candidate);
  } catch {
    return null;
  }

  if (parsed.protocol !== "http:" && parsed.protocol !== "https:") return null;
  const host = parsed.hostname.toLowerCase();
  if (!LOCAL_HOSTS.has(host)) return null;
  if (!parsed.port) return null;

  const port = Number.parseInt(parsed.port, 10);
  if (!Number.isInteger(port) || port < 1 || port > 65535 || BLOCKED_PREVIEW_PORTS.has(port)) {
    return null;
  }

  const pathname = parsed.pathname || "/";
  const pathWithQuery = `${pathname}${parsed.search}${parsed.hash}`;
  const displaySuffix = pathWithQuery === "/" ? "" : pathWithQuery;
  return {
    port,
    pathWithQuery,
    displayUrl: `http://localhost:${port}${displaySuffix}`,
    hostLabel: `localhost:${port}`,
  };
}

const MARKDOWN_LOCALHOST_RE =
  /(?:https?:\/\/)?(?:localhost|127\.0\.0\.1|0\.0\.0\.0|\[::1\]):\d{2,5}(?:\/[^\s<>()"'`\u3002\uff0c\uff1b\uff1a\u3001]*)?/gi;

function detectCurrentAppPort(): number | null {
  if (typeof window === "undefined") return null;
  const port = Number.parseInt(window.location.port, 10);
  return Number.isInteger(port) && port > 0 ? port : null;
}

export function extractLocalhostUrlsFromMarkdown(
  markdown: string,
  limit = 6,
  opts?: { excludePorts?: Iterable<number> },
): ParsedLocalhostTarget[] {
  if (!markdown) return [];
  const excluded = new Set<number>(opts?.excludePorts ?? []);
  if (!opts?.excludePorts) {
    const selfPort = detectCurrentAppPort();
    if (selfPort !== null) excluded.add(selfPort);
  }
  const seen = new Set<string>();
  const results: ParsedLocalhostTarget[] = [];
  let match: RegExpExecArray | null;
  MARKDOWN_LOCALHOST_RE.lastIndex = 0;

  while ((match = MARKDOWN_LOCALHOST_RE.exec(markdown)) !== null) {
    const parsed = parseLocalhostUrl(match[0]);
    if (!parsed) continue;
    if (excluded.has(parsed.port)) continue;
    const key = `${parsed.port}|${parsed.pathWithQuery}`;
    if (seen.has(key)) continue;
    seen.add(key);
    results.push(parsed);
    if (results.length >= limit) break;
  }
  return results;
}

export function buildRemotePreviewProxyUrl(
  hostBaseUrl: string,
  target: Pick<ParsedLocalhostTarget, "port" | "pathWithQuery">,
  previewToken: string,
): string {
  const cleanBase = hostBaseUrl.replace(/\/+$/, "");
  const rawPath = target.pathWithQuery || "/";
  const hashIdx = rawPath.indexOf("#");
  const hash = hashIdx >= 0 ? rawPath.slice(hashIdx) : "";
  const withoutHash = hashIdx >= 0 ? rawPath.slice(0, hashIdx) : rawPath;
  const queryIdx = withoutHash.indexOf("?");
  const pathname = (queryIdx >= 0 ? withoutHash.slice(0, queryIdx) : withoutHash) || "/";
  const existingQuery = queryIdx >= 0 ? withoutHash.slice(queryIdx + 1) : "";

  const normalizedPath = pathname.startsWith("/") ? pathname : `/${pathname}`;
  const params = new URLSearchParams(existingQuery);
  params.set("token", previewToken);
  const qs = params.toString();

  return `${cleanBase}/api/preview/proxy/${target.port}${normalizedPath}${qs ? `?${qs}` : ""}${hash}`;
}
