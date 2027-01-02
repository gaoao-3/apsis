import { describe, expect, it } from "vitest";
import {
  buildRemotePreviewProxyUrl,
  extractLocalhostUrlsFromMarkdown,
  parseLocalhostUrl,
} from "./previewUrl";

describe("previewUrl helpers", () => {
  it("parses localhost/loopback URLs and rejects blocked or non-local hosts", () => {
    const vite = parseLocalhostUrl("http://localhost:5173/dashboard?tab=1#top");
    expect(vite).toEqual({
      port: 5173,
      pathWithQuery: "/dashboard?tab=1#top",
      displayUrl: "http://localhost:5173/dashboard?tab=1#top",
      hostLabel: "localhost:5173",
    });

    const ipv4 = parseLocalhostUrl("127.0.0.1:3000/");
    expect(ipv4?.port).toBe(3000);
    expect(ipv4?.displayUrl).toBe("http://localhost:3000");

    const ipv6 = parseLocalhostUrl("http://[::1]:4173/app");
    expect(ipv6?.port).toBe(4173);
    expect(ipv6?.pathWithQuery).toBe("/app");

    const bare = parseLocalhostUrl("8080/health", { allowBarePort: true });
    expect(bare?.port).toBe(8080);
    expect(bare?.pathWithQuery).toBe("/health");

    expect(parseLocalhostUrl("http://localhost:5432")).toBeNull();
    expect(parseLocalhostUrl("http://localhost:6379")).toBeNull();
    expect(parseLocalhostUrl("https://example.com:5173/")).toBeNull();
    expect(parseLocalhostUrl("http://localhost/no-port")).toBeNull();
  });

  it("extracts deduplicated localhost URLs from markdown while stripping punctuation", () => {
    const md = [
      "服务已启动在 http://localhost:5173/。",
      "也可以访问 `http://127.0.0.1:5173/` 或 [API 文档](http://0.0.0.0:8080/docs?v=2)！",
      "数据库连接：http://localhost:5432 不应出现在预览列表。",
    ].join("\n");

    const found = extractLocalhostUrlsFromMarkdown(md);
    expect(found).toHaveLength(2);
    expect(found[0]?.port).toBe(5173);
    expect(found[0]?.displayUrl).toBe("http://localhost:5173");
    expect(found[1]?.port).toBe(8080);
    expect(found[1]?.pathWithQuery).toBe("/docs?v=2");

    const filtered = extractLocalhostUrlsFromMarkdown(
      "宿主机 http://127.0.0.1:3888/ 与前端 http://localhost:5173/",
      6,
      { excludePorts: [3888] },
    );
    expect(filtered).toHaveLength(1);
    expect(filtered[0]?.port).toBe(5173);
  });

  it("builds scoped remote preview proxy URL preserving query params and hash", () => {
    const target = parseLocalhostUrl("http://localhost:5173/preview?mode=mobile#panel");
    expect(target).not.toBeNull();
    const proxied = buildRemotePreviewProxyUrl("http://192.168.1.20:3888/", target!, "pv_abc123");
    expect(proxied).toBe(
      "http://192.168.1.20:3888/api/preview/proxy/5173/preview?mode=mobile&token=pv_abc123#panel",
    );
  });
});
