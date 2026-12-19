import assert from "node:assert/strict";
import fs from "node:fs";
import http from "node:http";
import type { AddressInfo } from "node:net";
import os from "node:os";
import path from "node:path";
import test from "node:test";
import { sha256 } from "../auth.ts";
import { ChannelRegistry } from "../channels/ChannelRegistry.ts";
import { PiModelProviderStore } from "../channels/PiModelProviders.ts";
import type { DaemonConfig } from "../config.ts";
import { KeyCodeDatabase } from "../db.ts";
import { createApiRouter } from "../routes.ts";
import { SseHub } from "../sse.ts";
import { WsHub } from "../ws.ts";
import {
  WebParseError,
  decodeHtmlEntities,
  parseHtmlDocument,
  parseWebPage,
  validateWebParseUrl,
} from "./webParserService.ts";

function makeTempConfig(root: string, port = 3888): DaemonConfig {
  return {
    port,
    host: "127.0.0.1",
    dataDir: root,
    dbPath: path.join(root, "web-parse.sqlite"),
    sessionsDir: path.join(root, "sessions"),
    uploadsDir: path.join(root, "uploads"),
    worktreesDir: path.join(root, "worktrees"),
    piBin: "pi",
    agyBin: "agy",
    agyAccountsDir: path.join(root, "agy-accounts"),
    agyDisabledAccountsDir: path.join(root, "disabled-agy"),
    agyDefaultAccount: "",
    agyAutoApprove: false,
    turnStallMs: 90_000,
  };
}

function listenServer(
  handler: http.RequestListener,
): Promise<{ server: http.Server; baseUrl: string; port: number }> {
  return new Promise((resolve, reject) => {
    const server = http.createServer(handler);
    server.once("error", reject);
    server.listen(0, "127.0.0.1", () => {
      const addr = server.address() as AddressInfo;
      resolve({ server, baseUrl: `http://127.0.0.1:${addr.port}`, port: addr.port });
    });
  });
}

function closeServer(server: http.Server): Promise<void> {
  return new Promise((resolve) => server.close(() => resolve()));
}

test("decodeHtmlEntities decodes named, decimal, and hex entities", () => {
  assert.equal(
    decodeHtmlEntities("A &amp; B &lt;tag&gt; &quot;hi&quot; &#39;ok&#39; &#x2192; &mdash; &nbsp;end"),
    'A & B <tag> "hi" \'ok\' → —  end',
  );
});

test("parseHtmlDocument extracts metadata, isolates article with nested divs, preserves code/table/links/lazy images", () => {
  const html = `<!doctype html>
  <html lang="zh-CN">
  <head>
    <meta content="示例站点" property="og:site_name">
    <meta name="description" content="一篇测试网页解析的文章摘要">
    <meta content="Alice" name="author">
    <meta property="article:published_time" content="2026-12-19T08:00:00Z">
    <meta property="og:image" content="/assets/cover.png">
    <title>Apsis 网页解析指南</title>
    <style>.hidden { display: none; }</style>
    <script>console.log("should be removed")</script>
  </head>
  <body>
    <nav><a href="/home">首页导航</a><a href="/about">关于我们</a></nav>
    <article>
      <div class="wrapper">
        <div class="inner">
          <h1>深入理解网页解析</h1>
          <p>这是一段足够长的正文内容，用于验证文章提取逻辑会正确识别 <strong>article</strong> 标签并在内部存在多层嵌套 div 时完整保留所有后续段落、代码块、表格和图片资源，而不会因为遇到第一个闭合 div 标签就被提前截断。</p>
          <h2>代码示例</h2>
          <pre><code class="language-ts">const greeting = "hello &amp; world";\nconsole.log(greeting);</code></pre>
          <h2>特性对比</h2>
          <table>
            <thead><tr><th>能力</th><th>状态</th></tr></thead>
            <tbody>
              <tr><td>正文提取</td><td>支持 | 完整</td></tr>
              <tr><td>懒加载图片</td><td>支持</td></tr>
            </tbody>
          </table>
          <p>参考文档：<a href="/docs/guide">官方指南</a> 与 <a href="javascript:alert(1)">危险脚本</a>。</p>
          <p><img data-src="/images/diagram.webp" alt="架构图"></p>
        </div>
      </div>
      <ul>
        <li>第一项</li>
        <li>第二项
          <ol>
            <li>子项 A</li>
            <li>子项 B</li>
          </ol>
        </li>
      </ul>
      <blockquote><p>引用一句话 &mdash; 测试</p></blockquote>
    </article>
    <footer>版权所有 © 2026 噪声页脚</footer>
  </body>
  </html>`;

  const parsed = parseHtmlDocument(html, "https://example.com/posts/parser-guide");
  assert.equal(parsed.title, "Apsis 网页解析指南");
  assert.equal(parsed.siteName, "示例站点");
  assert.equal(parsed.description, "一篇测试网页解析的文章摘要");
  assert.equal(parsed.author, "Alice");
  assert.equal(parsed.publishedAt, "2026-12-19T08:00:00Z");
  assert.equal(parsed.imageUrl, "https://example.com/assets/cover.png");
  assert.equal(parsed.lang, "zh-CN");
  assert.equal(parsed.source, "server-fetch");

  // 导航/页脚/脚本被剔除
  assert.ok(!parsed.markdown.includes("首页导航"));
  assert.ok(!parsed.markdown.includes("噪声页脚"));
  assert.ok(!parsed.markdown.includes("should be removed"));

  // 嵌套 div 后内容完整保留
  assert.ok(parsed.markdown.includes("# 深入理解网页解析"));
  assert.ok(parsed.markdown.includes("**article**"));
  assert.ok(parsed.markdown.includes("```ts\nconst greeting = \"hello & world\";\nconsole.log(greeting);\n```"));
  assert.ok(parsed.markdown.includes("| 能力 | 状态 |"));
  assert.ok(parsed.markdown.includes("| 正文提取 | 支持 \\| 完整 |"));
  assert.ok(parsed.markdown.includes("[官方指南](https://example.com/docs/guide)"));
  assert.ok(!parsed.markdown.includes("javascript:alert"));
  assert.ok(parsed.markdown.includes("![架构图](https://example.com/images/diagram.webp)"));
  assert.ok(parsed.markdown.includes("- 第一项"));
  assert.ok(parsed.markdown.includes("1. 子项 A"));
  assert.ok(parsed.markdown.includes("> 引用一句话 — 测试"));

  assert.deepEqual(parsed.headings, ["深入理解网页解析", "代码示例", "特性对比"]);
  assert.deepEqual(parsed.links, [{ text: "官方指南", url: "https://example.com/docs/guide" }]);
  assert.ok(parsed.wordCount > 50);
  assert.equal(parsed.truncated, false);
});

test("parseHtmlDocument truncates cleanly when exceeding maxChars", () => {
  const longPara = `<p>${"这是一段重复的正文句子。".repeat(180)}</p>`;
  const html = `<html><head><title>长文</title></head><body><article>${longPara}\n\n${longPara}</article></body></html>`;
  const parsed = parseHtmlDocument(html, "https://example.com/long", { maxChars: 1200 });
  assert.equal(parsed.truncated, true);
  assert.ok(parsed.charCount <= 1200);
  assert.ok(parsed.readingMinutes >= 1);
});

test("validateWebParseUrl enforces SSRF and protocol boundaries while allowing 80/443 and dev ports", () => {
  assert.equal(validateWebParseUrl("https://example.com/docs").hostname, "example.com");
  assert.equal(validateWebParseUrl("http://example.com:80/hello").port, "");
  assert.equal(validateWebParseUrl("http://127.0.0.1:5173/", 3888).port, "5173");

  const rejectCases: Array<[string, number]> = [
    ["file:///etc/passwd", 400],
    ["javascript:alert(1)", 400],
    ["http://169.254.169.254/latest/meta-data", 403],
    ["http://metadata.google.internal/", 403],
    ["http://0.0.0.0:3000/", 403],
    ["http://127.0.0.1:6379/", 403],
    ["http://127.0.0.1:3888/api/health", 403],
  ];
  for (const [badUrl, expectedStatus] of rejectCases) {
    assert.throws(
      () => validateWebParseUrl(badUrl, 3888),
      (err: unknown) => err instanceof WebParseError && err.status === expectedStatus,
      `Expected ${badUrl} to fail with ${expectedStatus}`,
    );
  }
});

test("parseWebPage handles fetch, redirects, GBK, markdown, json, binary rejection, and webview-dom mode", async () => {
  const { server, baseUrl } = await listenServer((req, res) => {
    const reqPath = (req.url ?? "/").split("?")[0];
    if (reqPath === "/redirect") {
      res.writeHead(302, { location: "/page" });
      res.end();
      return;
    }
    if (reqPath === "/redirect-meta") {
      res.writeHead(302, { location: "http://169.254.169.254/latest/meta-data" });
      res.end();
      return;
    }
    if (reqPath === "/page") {
      res.writeHead(200, { "content-type": "text/html; charset=utf-8" });
      res.end("<html><head><title>本地测试页</title></head><body><main><h1>你好 Apsis</h1><p>服务端抓取成功。</p></main></body></html>");
      return;
    }
    if (reqPath === "/gbk") {
      // "你好" in GBK is C4 E3 BA C3, wrapped in minimal HTML with meta charset=gb2312
      const prefix = Buffer.from('<html><head><meta charset="gb2312"><title>', "ascii");
      const titleBytes = Buffer.from([0xc4, 0xe3, 0xba, 0xc3]);
      const mid = Buffer.from("</title></head><body><p>", "ascii");
      const bodyBytes = Buffer.from([0xd6, 0xd0, 0xce, 0xc4]); // "中文" in GBK
      const suffix = Buffer.from("</p></body></html>", "ascii");
      res.writeHead(200, { "content-type": "text/html" });
      res.end(Buffer.concat([prefix, titleBytes, mid, bodyBytes, suffix]));
      return;
    }
    if (reqPath === "/doc.md") {
      res.writeHead(200, { "content-type": "text/markdown; charset=utf-8" });
      res.end("# Markdown 标题\n\n正文段落。");
      return;
    }
    if (reqPath === "/plain.txt") {
      res.writeHead(200, { "content-type": "text/plain; charset=utf-8" });
      res.end("纯文本内容示例");
      return;
    }
    if (reqPath === "/data.json") {
      res.writeHead(200, { "content-type": "application/json" });
      res.end('{"hello":"world","count":2}');
      return;
    }
    if (reqPath === "/blob.bin") {
      res.writeHead(200, { "content-type": "application/octet-stream" });
      res.end(Buffer.from([0, 1, 2, 3]));
      return;
    }
    res.writeHead(404);
    res.end("not found");
  });

  try {
    const redir = await parseWebPage({ url: `${baseUrl}/redirect`, selfPort: 3888 });
    assert.equal(redir.finalUrl, `${baseUrl}/page`);
    assert.equal(redir.title, "本地测试页");
    assert.ok(redir.markdown.includes("服务端抓取成功"));

    await assert.rejects(
      () => parseWebPage({ url: `${baseUrl}/redirect-meta`, selfPort: 3888 }),
      (err: unknown) => err instanceof WebParseError && err.status === 403,
    );

    const gbk = await parseWebPage({ url: `${baseUrl}/gbk`, selfPort: 3888 });
    assert.equal(gbk.title, "你好");
    assert.ok(gbk.markdown.includes("中文"));

    const md = await parseWebPage({ url: `${baseUrl}/doc.md`, selfPort: 3888 });
    assert.equal(md.title, "Markdown 标题");
    assert.ok(md.markdown.includes("正文段落"));

    const plain = await parseWebPage({ url: `${baseUrl}/plain.txt`, selfPort: 3888 });
    assert.equal(plain.markdown, "纯文本内容示例");

    const json = await parseWebPage({ url: `${baseUrl}/data.json`, selfPort: 3888 });
    assert.ok(json.markdown.includes("```json"));
    assert.ok(json.markdown.includes('"hello": "world"'));

    await assert.rejects(
      () => parseWebPage({ url: `${baseUrl}/blob.bin`, selfPort: 3888 }),
      (err: unknown) => err instanceof WebParseError && err.status === 415,
    );

    const dom = await parseWebPage({
      url: "https://spa.example.com/app",
      html: "<html><head><title>SPA 页面</title></head><body><main><h1>动态渲染</h1><p>来自 WebView DOM。</p></main></body></html>",
      selfPort: 3888,
    });
    assert.equal(dom.source, "webview-dom");
    assert.equal(dom.title, "SPA 页面");
    assert.ok(dom.markdown.includes("来自 WebView DOM。"));
  } finally {
    await closeServer(server);
  }
});

test("POST /api/web/parse requires auth and returns parsed page when authenticated", async () => {
  const root = fs.mkdtempSync(path.join(os.tmpdir(), "apsis-web-route-"));
  const cfg = makeTempConfig(root, 3888);
  fs.mkdirSync(cfg.uploadsDir, { recursive: true });
  const db = new KeyCodeDatabase(cfg.dbPath);
  const deviceToken = "kc_test_web_parse_token";
  db.registerDevice("dev_web_test", "Test Phone", sha256(deviceToken));
  const channels = new ChannelRegistry(cfg, db);

  const router = createApiRouter({
    config: cfg,
    db,
    pi: {} as never,
    engines: {} as never,
    channels,
    providers: new PiModelProviderStore(),
    wsHub: new WsHub(),
    sseHub: new SseHub(),
    environmentId: "env-web-test",
  });

  try {
    const unauth = await router.request("http://127.0.0.1:3888/api/web/parse", {
      method: "POST",
      headers: { "content-type": "application/json" },
      body: JSON.stringify({ url: "https://example.com" }),
    });
    assert.equal(unauth.status, 401);

    const ok = await router.request("http://127.0.0.1:3888/api/web/parse", {
      method: "POST",
      headers: {
        "content-type": "application/json",
        authorization: `Bearer ${deviceToken}`,
      },
      body: JSON.stringify({
        url: "https://example.com/demo",
        html: "<html><head><title>路由验证</title></head><body><main><p>API 返回正常。</p></main></body></html>",
      }),
    });
    assert.equal(ok.status, 200);
    const data = (await ok.json()) as { title: string; source: string; markdown: string };
    assert.equal(data.title, "路由验证");
    assert.equal(data.source, "webview-dom");
    assert.ok(data.markdown.includes("API 返回正常。"));

    const blocked = await router.request("http://127.0.0.1:3888/api/web/parse", {
      method: "POST",
      headers: {
        "content-type": "application/json",
        authorization: `Bearer ${deviceToken}`,
      },
      body: JSON.stringify({ url: "http://127.0.0.1:3888/api/health" }),
    });
    assert.equal(blocked.status, 403);
  } finally {
    db.sqlite.close();
    fs.rmSync(root, { recursive: true, force: true });
  }
});
