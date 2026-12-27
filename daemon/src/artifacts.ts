import fs from "node:fs";
import path from "node:path";

import type { DaemonConfig } from "./config.ts";
import type { KeyCodeDatabase } from "./db.ts";
import type { DaemonEventBus } from "./pi/runtime.ts";
import { getEnvPath, setEnvPath } from "./platform.ts";
import type { ArtifactKind, ArtifactSummary } from "./types.ts";

export const MAX_ARTIFACT_BYTES = 5 * 1024 * 1024; // 5 MiB UTF-8

export function normalizeArtifactKind(raw: string | null | undefined): ArtifactKind {
  const v = (raw ?? "").trim().toLowerCase();
  if (v === "markdown" || v === "md" || v === "doc") return "markdown";
  if (v === "svg") return "svg";
  if (v === "mermaid" || v === "mmd") return "mermaid";
  return "html";
}

/** 供 Agy 与 Pi 共同注入的 Apsis 客户端渲染与页面产物约定。 */
export const APSIS_CLIENT_RENDER_INSTRUCTIONS = `客户端渲染、页面产物与快捷交互约定（Apsis 移动端）：
- 图表绘制：需要流程图、架构图、时序图或矢量图时，使用 \`\`\`mermaid 或 \`\`\`svg 代码块（客户端离线高清渲染，切勿用 ASCII 字符画）。
- 交互式页面产物（类 Kettu Artifacts）：当用户需要设计稿、可交互原型、可视化报告、方案对比页、数据看板或长文档时，优先生成「页面产物」而不是在回复里倾倒大段 HTML：
  1. 推荐通过命令行工具 \`apsis-artifact\` 创建或迭代版本（已注入 PATH 与环境令牌，不污染项目 Git 目录）：
     - 新建：\`apsis-artifact create --title "标题" --kind html --note "初版说明" --file /tmp/page.html\`（或通过 stdin 传入）
     - 迭代：\`apsis-artifact update art_xxx --note "修改说明" --file /tmp/page.html\`
     - 查询：\`apsis-artifact list\` / \`apsis-artifact read art_xxx\`
     成功后在回复中用 \`[标题](apsis://artifact/art_xxx)\` 或独占一行的 \`<!--apsis-artifact: art_xxx-->\` 展示产物卡片即可，回复正文保持简洁。
  2. 若无须调用命令行，也可直接输出带元数据的代码块 \`\`\`apsis-artifact title="标题" kind="html" note="说明"\`\`\`，服务端会自动入库存档并转为交互卡片。
  3. HTML 页面产物应做到移动端友好（自适应宽度、支持 \`prefers-color-scheme\` 深浅色、单文件自包含 CSS/JS，避免依赖外网 CDN）；可调用 \`window.apsis\` 桥接能力：\`sendAction("短句")\`（将用户选择发回会话）、\`copyText(str)\`（复制文本到系统剪贴板）、\`toast(msg)\`（原生轻提示）、\`haptic("light"|"confirm"|"heavy")\`（触感反馈）、\`openArtifact("art_xxx")\`（跳转到另一产物并支持返回）、\`downloadFile(name, contentOrDataUrl, mimeType)\`（导出 CSV/JSON/PNG 等文件）、\`getState/setState(k,v)\`（按产物隔离的本地状态持久化），以及内置的 **Apsis Motion Kit**（已自动注入 \`#apsis-motion-kit\`，随客户端自动适配 \`data-apsis-style="retro"|"glass"\`）：CSS 类 \`.apsis-reveal\`（滚动/首屏错峰浮现）、\`.apsis-press\`（弹簧按压+自动微震动）、\`.apsis-eq\`（3 列实时遥测波形）、\`.apsis-rail\`（分段/流光进度轨）、\`.apsis-badge-run\`（运行态雷达环）、\`.apsis-handle\`/\`[data-apsis-handle]\`（拖拽手柄）、\`.apsis-board\`/\`.apsis-lane\`/\`[data-apsis-kanban]\`（横向看板泳道容器）、\`.apsis-chart\` 搭配 \`.apsis-bar\`/\`.apsis-bar-h\`/\`.apsis-line\`/\`.apsis-area\`/\`.apsis-dot\`/\`.apsis-ring\`（滚动入场图表元素），以及 JS API \`window.apsis.motion.configure({speed,intensity,haptics,style})\`（全局调速/幅度/触感）、\`sweep(el,{color,duration,pop})\`（确认横扫）、\`shake(el,{color,duration})\`（阻尼微颤）、\`stagger(selector,{step,from})\`（错峰显影）、\`flipNumber(el,val,{direction:'up'|'down'|'pop',card,bounce})\`（数字卡片翻牌跳动）、\`countUp(el,target,{easing:'outCubic'|'outBack',cardBounce,prefix,suffix})\`（数字滚动）、\`transition(target,nextElOrFn,{preset:'slide-left'|'slide-right'|'depth'|'fade-up'|'pixel-wipe',duration,distance})\`（页面/Tab 转场）、\`sortable(container,{group,handle,longPress,onReorder,onMove})\`（触控拖拽排序 + 跨组 2D FLIP 换位）、\`kanban(board,{laneSelector,listSelector,handle,onMove})\`（横向多泳道看板拖拽 + 边缘自动滚屏 + 空泳道落位 + 跨泳道触感）与 \`animateChart(root,{duration,step,easing:'spring'|'outBack'|'steps'})\`（柱状/折线面积/环形图入场与重播）。
- 下一步快捷胶囊：仅在每轮最终回复最末尾（所有代码块之外），可附带 1~2 行简短的 \`<!--apsis-next: 用户最可能输入的下一步短句-->\`。`;

export const APSIS_PROMPT_CONTEXT_START = "<apsis-context>";
export const APSIS_PROMPT_CONTEXT_END = "</apsis-context>";

/** 供 Antigravity Hub 会话注入的包装指令块；投影回客户端时会被自动剥离。 */
export function buildApsisHubContextBlock(threadId: string, workspaceCwd: string | null): string {
  const cliHint = workspaceCwd
    ? `若通过命令行调用 \`apsis-artifact create\`，请附带 \`--thread "${threadId}" --cwd "${workspaceCwd}"\`；`
    : `若通过命令行调用 \`apsis-artifact create\`，请附带 \`--thread "${threadId}"\`；`;
  const hubNote = [
    `注：当前为 Antigravity Hub 会话。在 Apsis 移动端会话中请勿使用 \`write_file\` 写本地 \`brain/*.md\` 充当预览报告（即使写了服务端也会尽量转入产物库）；请优先直接产出 Apsis 交互卡片：${cliHint}`,
    "若当前 shell 中 `apsis-artifact` 不可用或返回 401（例如 Hub 为外部启动或跨 daemon 重启存活），请直接使用上述第 2 种方式输出 ```apsis-artifact title=\"标题\" kind=\"html\" note=\"说明\"``` 代码块，服务端会自动入库并转为交互卡片。",
  ].join("");
  return `${APSIS_PROMPT_CONTEXT_START}\n${APSIS_CLIENT_RENDER_INSTRUCTIONS}\n${hubNote}\n${APSIS_PROMPT_CONTEXT_END}`;
}

/** 剥离注入到 Hub 用户消息首部或尾部的 `<apsis-context>...</apsis-context>` 隐藏上下文块。 */
export function stripApsisContextBlock(text: string): string {
  if (!text || !text.includes(APSIS_PROMPT_CONTEXT_START)) return text;
  const startEsc = APSIS_PROMPT_CONTEXT_START.replace(/[.*+?^${}()|[\]\\]/g, "\\$&");
  const endEsc = APSIS_PROMPT_CONTEXT_END.replace(/[.*+?^${}()|[\]\\]/g, "\\$&");
  const re = new RegExp(`\\s*${startEsc}[\\s\\S]*?${endEsc}\\s*`, "g");
  return text.replace(re, "\n\n").trim();
}

export function hasApsisContextBlock(text: string): boolean {
  return text.includes(APSIS_PROMPT_CONTEXT_START) && text.includes(APSIS_PROMPT_CONTEXT_END);
}

interface ParsedFenceAttrs {
  readonly id?: string;
  readonly title?: string;
  readonly kind?: string;
  readonly note?: string;
}

function parseArtifactFenceAttrs(infoRest: string): ParsedFenceAttrs {
  const attrs: Record<string, string> = {};
  const regex = /([a-zA-Z_][a-zA-Z0-9_-]*)\s*=\s*(?:"([^"]*)"|'([^']*)'|([^\s]+))/g;
  let m: RegExpExecArray | null;
  while ((m = regex.exec(infoRest)) !== null) {
    const key = m[1]!.toLowerCase();
    const val = m[2] ?? m[3] ?? m[4] ?? "";
    attrs[key] = val.trim();
  }
  return {
    id: attrs.id || undefined,
    title: attrs.title || undefined,
    kind: attrs.kind || attrs.type || undefined,
    note: attrs.note || undefined,
  };
}

function inferTitleFromContent(kind: ArtifactKind, content: string): string {
  if (kind === "html") {
    const titleMatch = /<title[^>]*>([^<]{1,80})<\/title>/i.exec(content);
    if (titleMatch?.[1]?.trim()) return titleMatch[1].trim();
    const h1Match = /<h1[^>]*>([^<]{1,80})<\/h1>/i.exec(content);
    if (h1Match?.[1]?.trim()) return h1Match[1].trim();
    return "交互页面产物";
  }
  if (kind === "markdown") {
    const h1 = /^#\s+(.{1,80})$/m.exec(content);
    if (h1?.[1]?.trim()) return h1[1].trim();
    return "文档产物";
  }
  if (kind === "svg") return "SVG 矢量产物";
  return "Mermaid 图表产物";
}

export interface ExtractInlineArtifactsResult {
  readonly text: string;
  readonly artifacts: readonly ArtifactSummary[];
}

const ARTIFACT_FENCE_PATTERN = /(`{3,}|~{3,})[ \t]*apsis-artifact([^\n]*)\n([\s\S]*?)\n\1[ \t]*(?=\n|$)/g;
const ARTIFACT_MARKER_PATTERN = /<!--apsis-artifact:\s*(art_[a-zA-Z0-9_-]+)\s*-->/g;

function collectArtifactMarkerIds(src: string): string[] {
  const ids: string[] = [];
  const re = new RegExp(ARTIFACT_MARKER_PATTERN.source, "g");
  let m: RegExpExecArray | null;
  while ((m = re.exec(src)) !== null) {
    ids.push(m[1]!);
  }
  return ids;
}

/**
 * 扫描助手最终回复中的 ```apsis-artifact ... ``` 围栏，自动落库为版本化产物，
 * 并将冗长源码替换为紧凑的 `<!--apsis-artifact: art_xxx-->` 卡片标记。
 * 传入 `existingText` 时，会复用该消息先前已落库的围栏标记 ID，避免重投影/重启时重复创建产物。
 */
export function extractInlineArtifactsFromMessage(input: {
  readonly text: string;
  readonly db: KeyCodeDatabase;
  readonly bus?: DaemonEventBus;
  readonly threadId: string;
  readonly workspaceCwd: string | null;
  readonly existingText?: string | null;
}): ExtractInlineArtifactsResult {
  const { text, db, bus, threadId, workspaceCwd, existingText } = input;
  if (!text || !text.includes("apsis-artifact")) {
    return { text, artifacts: [] };
  }

  const reusableIds: string[] = [];
  if (existingText && existingText.includes("<!--apsis-artifact:")) {
    const textWithoutFences = text.replace(new RegExp(ARTIFACT_FENCE_PATTERN.source, "g"), "");
    const literalCounts = new Map<string, number>();
    for (const id of collectArtifactMarkerIds(textWithoutFences)) {
      literalCounts.set(id, (literalCounts.get(id) ?? 0) + 1);
    }
    for (const id of collectArtifactMarkerIds(existingText)) {
      const remain = literalCounts.get(id) ?? 0;
      if (remain > 0) {
        literalCounts.set(id, remain - 1);
      } else {
        reusableIds.push(id);
      }
    }
  }

  const fencePattern = new RegExp(ARTIFACT_FENCE_PATTERN.source, "g");
  const createdOrUpdated: ArtifactSummary[] = [];

  const replaced = text.replace(fencePattern, (fullMatch, _fence, attrRaw: string, body: string) => {
    const content = body.trim();
    if (!content || Buffer.byteLength(content, "utf8") > MAX_ARTIFACT_BYTES) {
      return fullMatch;
    }
    const reusedId = reusableIds.shift();
    if (reusedId) {
      return `<!--apsis-artifact: ${reusedId}-->`;
    }
    const attrs = parseArtifactFenceAttrs(attrRaw ?? "");
    const kind = normalizeArtifactKind(attrs.kind);
    const title = (attrs.title && attrs.title.slice(0, 120)) || inferTitleFromContent(kind, content);
    const note = attrs.note ? attrs.note.slice(0, 200) : null;

    try {
      let saved: ArtifactSummary;
      if (attrs.id && db.getArtifact(attrs.id)) {
        saved = db.updateArtifact(attrs.id, {
          title: attrs.title ? title : undefined,
          content,
          note: note ?? undefined,
        });
      } else {
        saved = db.createArtifact({
          title,
          kind,
          content,
          note,
          threadId,
          workspaceCwd,
        });
      }
      createdOrUpdated.push(saved);
      bus?.broadcastAll({
        type: "artifact.updated",
        payload: { artifact: saved, action: attrs.id ? "updated" : "created" },
      });
      return `<!--apsis-artifact: ${saved.id}-->`;
    } catch {
      return fullMatch;
    }
  });

  return { text: replaced, artifacts: createdOrUpdated };
}

const BRAIN_LINK_PATTERN =
  /\[([^\]]{1,160})\]\(file:\/\/(\/[^\s)#?]*?\.gemini\/antigravity-cli\/brain\/([A-Za-z0-9_-]{4,80})\/([^)\s#?]+\.(?:md|markdown|html|htm|svg|png|jpe?g|webp|gif)))(?:[#?][^)]*)?\)/gi;

const BRAIN_IMAGE_PATTERN = /!\[([^\]]*)\]\((\/[^)\s]+?\.(?:png|jpe?g|webp|gif))\)/gi;
const MAX_BRAIN_IMAGE_BYTES = 1.5 * 1024 * 1024;
const MAX_BRAIN_STANDALONE_IMAGE_BYTES = 3.5 * 1024 * 1024;
const BRAIN_IMAGE_EXTS = new Set([".png", ".jpg", ".jpeg", ".webp", ".gif"]);

function escapeHtml(raw: string): string {
  return raw
    .replace(/&/g, "&amp;")
    .replace(/</g, "&lt;")
    .replace(/>/g, "&gt;")
    .replace(/"/g, "&quot;");
}

function imageMimeForExt(ext: string): string {
  switch (ext.toLowerCase()) {
    case ".jpg":
    case ".jpeg":
      return "image/jpeg";
    case ".webp":
      return "image/webp";
    case ".gif":
      return "image/gif";
    default:
      return "image/png";
  }
}

function isSafePathInside(rootDir: string, targetPath: string): boolean {
  const rel = path.relative(path.resolve(rootDir), path.resolve(targetPath));
  return Boolean(rel) && !rel.startsWith("..") && !path.isAbsolute(rel);
}

function inlineBrainImagesInMarkdown(markdown: string, brainConvDir: string): {
  readonly markdown: string;
  readonly embeddedCount: number;
} {
  let embeddedCount = 0;
  let totalBytes = 0;
  const replaced = markdown.replace(BRAIN_IMAGE_PATTERN, (full, alt: string, imgPathRaw: string) => {
    let imgPath = imgPathRaw;
    try {
      imgPath = decodeURIComponent(imgPathRaw);
    } catch {
      // Keep original path if percent decoding fails
    }
    if (!isSafePathInside(brainConvDir, imgPath)) return full;
    try {
      const stat = fs.statSync(imgPath);
      if (!stat.isFile() || stat.size === 0 || stat.size > MAX_BRAIN_IMAGE_BYTES) return full;
      if (totalBytes + stat.size > MAX_ARTIFACT_BYTES * 0.7) return full;
      const b64 = fs.readFileSync(imgPath).toString("base64");
      totalBytes += stat.size;
      embeddedCount += 1;
      const mime = imageMimeForExt(path.extname(imgPath));
      return `![${alt}](data:${mime};base64,${b64})`;
    } catch {
      return full;
    }
  });
  return { markdown: replaced, embeddedCount };
}

function renderInlineMdToHtml(line: string): string {
  const escaped = escapeHtml(line);
  return escaped
    .replace(/!\[([^\]]*)\]\((data:image\/[a-zA-Z0-9.+-]+;base64,[A-Za-z0-9+/=]+)\)/g, '<figure><img src="$2" alt="$1" loading="lazy" onclick="openLb(this.src)" /><figcaption>$1</figcaption></figure>')
    .replace(/`([^`]+)`/g, "<code>$1</code>")
    .replace(/\*\*([^*]+)\*\*/g, "<strong>$1</strong>")
    .replace(/\[([^\]]+)\]\((https?:\/\/[^)\s]+)\)/g, '<a href="$2" target="_blank" rel="noopener">$1</a>');
}

function renderBrainMarkdownAsHtml(title: string, markdown: string): string {
  const lines = markdown.replace(/<!--\s*slide\s*-->/g, "").replace(/`{4}carousel/g, "").replace(/`{4}/g, "").split(/\r?\n/);
  const bodyParts: string[] = [];
  let inList = false;
  let inCode = false;
  let codeBuf: string[] = [];
  const flushList = () => {
    if (inList) {
      bodyParts.push("</ul>");
      inList = false;
    }
  };
  for (const rawLine of lines) {
    const trimmed = rawLine.trim();
    if (trimmed.startsWith("```")) {
      flushList();
      if (inCode) {
        bodyParts.push(`<pre><code>${escapeHtml(codeBuf.join("\n"))}</code></pre>`);
        codeBuf = [];
        inCode = false;
      } else {
        inCode = true;
      }
      continue;
    }
    if (inCode) {
      codeBuf.push(rawLine);
      continue;
    }
    if (!trimmed) {
      flushList();
      continue;
    }
    const h = /^(#{1,3})\s+(.+)$/.exec(trimmed);
    if (h) {
      flushList();
      const lvl = h[1]!.length;
      bodyParts.push(`<h${lvl}>${renderInlineMdToHtml(h[2]!)}</h${lvl}>`);
      continue;
    }
    if (trimmed.startsWith(">")) {
      flushList();
      bodyParts.push(`<blockquote>${renderInlineMdToHtml(trimmed.replace(/^>\s?/, ""))}</blockquote>`);
      continue;
    }
    const li = /^[-*]\s+(.+)$/.exec(trimmed);
    if (li) {
      if (!inList) {
        bodyParts.push("<ul>");
        inList = true;
      }
      bodyParts.push(`<li>${renderInlineMdToHtml(li[1]!)}</li>`);
      continue;
    }
    flushList();
    bodyParts.push(`<p>${renderInlineMdToHtml(trimmed)}</p>`);
  }
  flushList();
  if (inCode && codeBuf.length > 0) {
    bodyParts.push(`<pre><code>${escapeHtml(codeBuf.join("\n"))}</code></pre>`);
  }

  return `<!DOCTYPE html>
<html lang="zh-CN">
<head>
<meta charset="UTF-8" />
<meta name="viewport" content="width=device-width,initial-scale=1,viewport-fit=cover" />
<title>${escapeHtml(title)}</title>
<style>
  :root { --bg:#0f1014; --card:#171921; --text:#eef0f6; --muted:#949cb0; --border:rgba(255,255,255,.10); --accent:#7aa2ff; }
  @media (prefers-color-scheme: light) {
    :root { --bg:#f4f6fa; --card:#ffffff; --text:#16181f; --muted:#646b7d; --border:rgba(15,23,42,.10); --accent:#2f6bff; }
  }
  * { box-sizing:border-box; }
  body { margin:0; padding:16px; font-family:-apple-system,BlinkMacSystemFont,"Segoe UI",sans-serif; background:var(--bg); color:var(--text); line-height:1.6; }
  main { max-width:680px; margin:0 auto; display:flex; flex-direction:column; gap:10px; }
  h1 { font-size:20px; margin:4px 0 6px; }
  h2 { font-size:16px; margin:12px 0 4px; }
  h3 { font-size:14.5px; margin:10px 0 2px; }
  p, li, blockquote { font-size:13.5px; margin:2px 0; }
  ul { margin:4px 0; padding-left:20px; }
  blockquote { border-left:3px solid var(--accent); background:var(--card); padding:8px 12px; border-radius:0 10px 10px 0; color:var(--muted); }
  code { font-family:ui-monospace,SFMono-Regular,Menlo,monospace; font-size:12px; background:var(--card); border:1px solid var(--border); padding:1px 5px; border-radius:5px; }
  pre { background:var(--card); border:1px solid var(--border); border-radius:12px; padding:10px; overflow:auto; }
  pre code { border:none; padding:0; background:transparent; }
  figure { margin:8px 0; background:var(--card); border:1px solid var(--border); border-radius:14px; padding:8px; }
  figure img { width:100%; height:auto; display:block; border-radius:10px; cursor:zoom-in; }
  figcaption { font-size:11.5px; color:var(--muted); margin-top:6px; text-align:center; }
  a { color:var(--accent); }
  #lb { position:fixed; inset:0; background:rgba(0,0,0,.92); display:none; align-items:center; justify-content:center; padding:12px; z-index:99; }
  #lb img { max-width:100%; max-height:100%; border-radius:8px; }
</style>
</head>
<body>
<main>${bodyParts.join("\n")}</main>
<div id="lb" onclick="this.style.display='none'"><img id="lbi" alt="" /></div>
<script>function openLb(src){document.getElementById('lbi').src=src;document.getElementById('lb').style.display='flex';}</script>
</body>
</html>`;
}

function formatImageBytes(bytes: number): string {
  if (bytes >= 1024 * 1024) return `${(bytes / (1024 * 1024)).toFixed(2)} MB`;
  if (bytes >= 1024) return `${(bytes / 1024).toFixed(1)} KB`;
  return `${bytes} B`;
}

function renderBrainImageAsHtml(
  title: string,
  dataUri: string,
  mime: string,
  relPath: string,
  sizeBytes: number,
): string {
  const fileName = path.basename(relPath) || "image.png";
  const extBadge = (path.extname(fileName).replace(/^\./, "") || "IMG").toUpperCase();
  const safeFileJson = JSON.stringify(fileName);
  const safeMimeJson = JSON.stringify(mime);
  return `<!DOCTYPE html>
<html lang="zh-CN">
<head>
<meta charset="UTF-8" />
<meta name="viewport" content="width=device-width,initial-scale=1,viewport-fit=cover" />
<title>${escapeHtml(title)}</title>
<style>
  :root { --bg:#0b0d12; --card:#151822; --text:#eef1f8; --muted:#959db3; --border:rgba(255,255,255,.11); --accent:#7aa2ff; }
  @media (prefers-color-scheme: light) {
    :root { --bg:#f3f5fa; --card:#ffffff; --text:#161922; --muted:#636b80; --border:rgba(15,23,42,.10); --accent:#2f6bff; }
  }
  * { box-sizing:border-box; }
  html, body { margin:0; padding:0; min-height:100%; background:var(--bg); color:var(--text); font-family:-apple-system,BlinkMacSystemFont,"Segoe UI",sans-serif; }
  .bar { position:sticky; top:0; z-index:10; display:flex; align-items:center; justify-content:space-between; gap:10px; padding:10px 14px; background:var(--card); border-bottom:1px solid var(--border); }
  .meta { min-width:0; display:flex; flex-direction:column; gap:2px; }
  .title { font-size:13.5px; font-weight:600; white-space:nowrap; overflow:hidden; text-overflow:ellipsis; }
  .sub { font-size:11px; color:var(--muted); font-family:ui-monospace,SFMono-Regular,Menlo,monospace; white-space:nowrap; overflow:hidden; text-overflow:ellipsis; }
  .actions { display:flex; gap:6px; flex-shrink:0; }
  button { appearance:none; border:1px solid var(--border); background:transparent; color:var(--text); border-radius:999px; padding:6px 11px; font-size:12px; font-weight:600; cursor:pointer; }
  button.primary { background:var(--accent); border-color:transparent; color:#fff; }
  .stage { padding:12px; display:flex; justify-content:center; align-items:flex-start; overflow:auto; -webkit-overflow-scrolling:touch; }
  .stage img { display:block; max-width:100%; height:auto; border-radius:14px; border:1px solid var(--border); box-shadow:0 10px 30px rgba(0,0,0,.28); cursor:zoom-in; transition:transform .18s ease; }
  .stage.zoomed { justify-content:flex-start; }
  .stage.zoomed img { max-width:none; width:auto; cursor:zoom-out; }
</style>
</head>
<body>
<header class="bar">
  <div class="meta">
    <div class="title">${escapeHtml(title)}</div>
    <div class="sub">${escapeHtml(extBadge)} · ${escapeHtml(formatImageBytes(sizeBytes))} · <span id="dim">加载中…</span></div>
  </div>
  <div class="actions">
    <button type="button" id="zoomBtn" class="apsis-press" onclick="toggleZoom()">1:1 放大</button>
    <button type="button" class="primary apsis-press" onclick="saveImg()">保存</button>
  </div>
</header>
<main class="stage" id="stage" onclick="toggleZoom()">
  <img id="pic" src="${dataUri}" alt="${escapeHtml(title)}" />
</main>
<script>
  const pic = document.getElementById('pic');
  const stage = document.getElementById('stage');
  const zoomBtn = document.getElementById('zoomBtn');
  const dim = document.getElementById('dim');
  pic.addEventListener('load', () => { dim.textContent = pic.naturalWidth + ' × ' + pic.naturalHeight; });
  if (pic.complete && pic.naturalWidth) { dim.textContent = pic.naturalWidth + ' × ' + pic.naturalHeight; }
  function toggleZoom() {
    const z = stage.classList.toggle('zoomed');
    zoomBtn.textContent = z ? '适应屏幕' : '1:1 放大';
    if (window.apsis && window.apsis.haptic) window.apsis.haptic('light');
  }
  function saveImg() {
    const name = ${safeFileJson};
    const mime = ${safeMimeJson};
    if (window.apsis && window.apsis.downloadFile) {
      window.apsis.downloadFile(name, pic.src, mime);
      if (window.apsis.toast) window.apsis.toast('已保存 ' + name);
      return;
    }
    const a = document.createElement('a');
    a.href = pic.src;
    a.download = name;
    a.click();
  }
</script>
</body>
</html>`;
}

/**
 * 扫描助手回复中引用的 Antigravity `write_file` 本地脑目录产物链接（`file:///.../.gemini/antigravity-cli/brain/<id>/*.md|html|svg|png|jpg|webp|gif`），
 * 自动读取并入库为 Apsis 版本化产物（含内联本地截图 Base64 + HTML 渲染），
 * 并将链接改写为 `apsis://artifact/art_xxx`，同时通过 `[brain:<id>/<rel>]` 标记实现重放去重与内容变更升版。
 */
export function extractBrainArtifactsFromMessage(input: {
  readonly text: string;
  readonly db: KeyCodeDatabase;
  readonly bus?: DaemonEventBus;
  readonly threadId: string;
  readonly workspaceCwd: string | null;
}): ExtractInlineArtifactsResult {
  const { text, db, bus, threadId, workspaceCwd } = input;
  if (!text || !text.includes("/.gemini/antigravity-cli/brain/")) {
    return { text, artifacts: [] };
  }

  const savedArtifacts: ArtifactSummary[] = [];
  const existingForThread = db.listArtifacts({ threadId, limit: 100 });
  const existingBySourceTag = new Map<string, ArtifactSummary>();
  for (const item of existingForThread) {
    const tagMatch = /\[brain:([^\]]+)\]/.exec(item.latestNote ?? "");
    if (tagMatch?.[1]) {
      existingBySourceTag.set(tagMatch[1], item);
    }
  }

  const re = new RegExp(BRAIN_LINK_PATTERN.source, "gi");
  const replaced = text.replace(re, (fullMatch, label: string, absPathRaw: string, convId: string, relPathRaw: string) => {
    let absPath = absPathRaw;
    let relPath = relPathRaw;
    try {
      absPath = decodeURIComponent(absPathRaw);
      relPath = decodeURIComponent(relPathRaw);
    } catch {
      // keep raw
    }
    if (relPath.includes(".system_generated/") || relPath.includes("..")) {
      return fullMatch;
    }
    const brainRootIdx = absPath.indexOf(`/.gemini/antigravity-cli/brain/${convId}/`);
    if (brainRootIdx < 0) return fullMatch;
    const brainConvDir = absPath.slice(0, brainRootIdx + `/.gemini/antigravity-cli/brain/${convId}`.length);
    if (!isSafePathInside(brainConvDir, absPath)) return fullMatch;

    const ext = path.extname(absPath).toLowerCase();
    const isImage = BRAIN_IMAGE_EXTS.has(ext);
    let kind: ArtifactKind = "markdown";
    let title = (label.trim() || path.basename(absPath)).slice(0, 120);
    let content = "";

    try {
      const stat = fs.statSync(absPath);
      if (!stat.isFile() || stat.size === 0) return fullMatch;
      if (isImage) {
        if (stat.size > MAX_BRAIN_STANDALONE_IMAGE_BYTES) return fullMatch;
        const mime = imageMimeForExt(ext);
        const b64 = fs.readFileSync(absPath).toString("base64");
        kind = "html";
        content = renderBrainImageAsHtml(title, `data:${mime};base64,${b64}`, mime, relPath, stat.size);
      } else {
        if (stat.size > MAX_ARTIFACT_BYTES) return fullMatch;
        const rawContent = fs.readFileSync(absPath, "utf8");
        kind = ext === ".html" || ext === ".htm" ? "html" : ext === ".svg" ? "svg" : "markdown";
        const baseTitle = label.trim() || inferTitleFromContent(kind, rawContent) || path.basename(absPath);
        title = baseTitle.slice(0, 120);
        content = rawContent;

        if (kind === "markdown") {
          const inlined = inlineBrainImagesInMarkdown(rawContent, brainConvDir);
          if (inlined.embeddedCount > 0) {
            const html = renderBrainMarkdownAsHtml(title, inlined.markdown);
            if (Buffer.byteLength(html, "utf8") <= MAX_ARTIFACT_BYTES) {
              kind = "html";
              content = html;
            }
          }
        }
      }
    } catch {
      return fullMatch;
    }

    if (!content.trim() || Buffer.byteLength(content, "utf8") > MAX_ARTIFACT_BYTES) {
      return fullMatch;
    }

    const sourceKey = `${convId}/${relPath}`.slice(0, 160);
    const note = `来自 write_file [brain:${sourceKey}]`.slice(0, 200);
    const existing = existingBySourceTag.get(sourceKey);

    try {
      let saved: ArtifactSummary;
      if (existing) {
        const detail = db.getArtifact(existing.id);
        if (detail && detail.content === content) {
          return `[${label}](apsis://artifact/${existing.id})`;
        }
        saved = db.updateArtifact(existing.id, {
          title,
          content,
          note,
        });
      } else {
        saved = db.createArtifact({
          title,
          kind,
          content,
          note,
          threadId,
          workspaceCwd,
        });
        existingBySourceTag.set(sourceKey, saved);
      }
      savedArtifacts.push(saved);
      bus?.broadcastAll({
        type: "artifact.updated",
        payload: { artifact: saved, action: existing ? "updated" : "created" },
      });
      return `[${label}](apsis://artifact/${saved.id})`;
    } catch {
      return fullMatch;
    }
  });

  return { text: replaced, artifacts: savedArtifacts };
}

const ARTIFACT_CLI_SCRIPT = `#!/usr/bin/env node
"use strict";
const fs = require("node:fs");

const baseUrl = (process.env.APSIS_DAEMON_URL || "http://127.0.0.1:4173").replace(/\\/+$/, "");
const token = process.env.APSIS_ARTIFACT_TOKEN || "";
const defaultThreadId = process.env.APSIS_THREAD_ID || "";
const defaultCwd = process.env.APSIS_WORKSPACE_CWD || process.cwd();

function usage() {
  console.error([
    "Usage:",
    "  apsis-artifact create --title <title> [--kind html|markdown|svg|mermaid] [--note <note>] [--file <path>]",
    "  apsis-artifact update <art_id> [--title <title>] [--note <note>] [--base-version <n>] [--file <path>]",
    "  apsis-artifact list [--query <q>] [--all]",
    "  apsis-artifact read <art_id> [--version <n>]",
    "  apsis-artifact delete <art_id>",
  ].join("\\n"));
  process.exit(1);
}

function parseArgs(argv) {
  const pos = [];
  const flags = {};
  for (let i = 0; i < argv.length; i++) {
    const a = argv[i];
    if (a.startsWith("--")) {
      const k = a.slice(2);
      const next = argv[i + 1];
      if (!next || next.startsWith("--")) {
        flags[k] = true;
      } else {
        flags[k] = next;
        i++;
      }
    } else {
      pos.push(a);
    }
  }
  return { pos, flags };
}

function readContent(fileFlag) {
  if (typeof fileFlag === "string" && fileFlag.length > 0) {
    return fs.readFileSync(fileFlag, "utf8");
  }
  if (!process.stdin.isTTY) {
    return fs.readFileSync(0, "utf8");
  }
  return "";
}

async function req(method, urlPath, body) {
  const headers = { "Content-Type": "application/json" };
  if (token) headers.Authorization = "Bearer " + token;
  const res = await fetch(baseUrl + urlPath, {
    method,
    headers,
    body: body !== undefined ? JSON.stringify(body) : undefined,
  });
  const data = await res.json().catch(() => ({}));
  if (!res.ok) {
    console.error("apsis-artifact error (" + res.status + "):", data.error || res.statusText);
    process.exit(1);
  }
  return data;
}

(async () => {
  const { pos, flags } = parseArgs(process.argv.slice(2));
  const cmd = pos[0];
  if (!cmd) usage();

  if (cmd === "create") {
    const title = String(flags.title || "").trim();
    const content = readContent(flags.file);
    if (!title) {
      console.error("Missing --title");
      process.exit(1);
    }
    if (!content) {
      console.error("Missing content: provide --file <path> or pipe via stdin");
      process.exit(1);
    }
    const res = await req("POST", "/api/artifacts", {
      title,
      kind: flags.kind || "html",
      content,
      note: typeof flags.note === "string" ? flags.note : undefined,
      threadId: typeof flags.thread === "string" ? flags.thread : (defaultThreadId || undefined),
      workspaceCwd: typeof flags.cwd === "string" ? flags.cwd : (defaultCwd || undefined),
    });
    const a = res.artifact;
    console.log(JSON.stringify({
      id: a.id,
      title: a.title,
      kind: a.kind,
      version: a.currentVersion,
      link: "[" + a.title + "](apsis://artifact/" + a.id + ")",
      marker: "<!--apsis-artifact: " + a.id + "-->",
    }, null, 2));
    return;
  }

  if (cmd === "update") {
    const id = pos[1];
    if (!id) usage();
    const content = readContent(flags.file);
    const body = {};
    if (typeof flags.title === "string") body.title = flags.title;
    if (typeof flags.note === "string") body.note = flags.note;
    if (typeof flags["base-version"] === "string") body.baseVersion = Number(flags["base-version"]);
    if (content) body.content = content;
    const res = await req("PUT", "/api/artifacts/" + encodeURIComponent(id), body);
    const a = res.artifact;
    console.log(JSON.stringify({
      id: a.id,
      title: a.title,
      kind: a.kind,
      version: a.currentVersion,
      link: "[" + a.title + "](apsis://artifact/" + a.id + ")",
      marker: "<!--apsis-artifact: " + a.id + "-->",
    }, null, 2));
    return;
  }

  if (cmd === "list") {
    const params = new URLSearchParams();
    if (!flags.all && defaultCwd) params.set("cwd", defaultCwd);
    if (typeof flags.query === "string" && flags.query) params.set("q", flags.query);
    const res = await req("GET", "/api/artifacts?" + params.toString());
    console.log(JSON.stringify(res.artifacts || [], null, 2));
    return;
  }

  if (cmd === "read") {
    const id = pos[1];
    if (!id) usage();
    const q = typeof flags.version === "string" ? ("?version=" + encodeURIComponent(flags.version)) : "";
    const res = await req("GET", "/api/artifacts/" + encodeURIComponent(id) + q);
    console.log(JSON.stringify(res.artifact, null, 2));
    return;
  }

  if (cmd === "delete") {
    const id = pos[1];
    if (!id) usage();
    const res = await req("DELETE", "/api/artifacts/" + encodeURIComponent(id));
    console.log(JSON.stringify(res, null, 2));
    return;
  }

  usage();
})().catch((err) => {
  console.error("apsis-artifact failed:", err && err.message ? err.message : String(err));
  process.exit(1);
});
`;

/** 确保 `<dataDir>/bin/apsis-artifact` 存在且可执行，返回其所在 bin 目录路径。 */
export function ensureArtifactCliDir(dataDir: string): string {
  const binDir = path.join(dataDir, "bin");
  fs.mkdirSync(binDir, { recursive: true });
  const scriptPath = path.join(binDir, "apsis-artifact");
  let needsWrite = true;
  try {
    const existing = fs.readFileSync(scriptPath, "utf8");
    if (existing === ARTIFACT_CLI_SCRIPT) needsWrite = false;
  } catch {
    needsWrite = true;
  }
  if (needsWrite) {
    fs.writeFileSync(scriptPath, ARTIFACT_CLI_SCRIPT, { mode: 0o755 });
  } else {
    try {
      fs.chmodSync(scriptPath, 0o755);
    } catch {
      // ignore
    }
  }
  if (process.platform === "win32") {
    const cmdPath = path.join(binDir, "apsis-artifact.cmd");
    const nodeExe = process.execPath.replace(/"/g, "");
    const cmdScript = [
      "@echo off",
      `set "APSIS_NODE_EXE=${nodeExe}"`,
      'if exist "%APSIS_NODE_EXE%" (',
      '  "%APSIS_NODE_EXE%" "%~dp0apsis-artifact" %*',
      ") else (",
      '  node "%~dp0apsis-artifact" %*',
      ")",
      "",
    ].join("\r\n");
    let needsCmdWrite = true;
    try {
      if (fs.readFileSync(cmdPath, "utf8") === cmdScript) needsCmdWrite = false;
    } catch {
      needsCmdWrite = true;
    }
    if (needsCmdWrite) {
      fs.writeFileSync(cmdPath, cmdScript, "utf8");
    }
  }
  return binDir;
}

/** 为 Agent 子进程构造页面产物 CLI 所需的最小权限环境变量与 PATH 前缀。 */
export function buildArtifactProcessEnv(
  config: DaemonConfig,
  threadId: string,
  workspaceCwd: string,
  baseEnv?: Readonly<Record<string, string>>,
): Record<string, string> {
  const out: Record<string, string> = { ...(baseEnv ?? {}) };
  if (config.artifactToken) {
    out.APSIS_DAEMON_URL = `http://127.0.0.1:${config.port}`;
    out.APSIS_ARTIFACT_TOKEN = config.artifactToken;
    out.APSIS_THREAD_ID = threadId;
    out.APSIS_WORKSPACE_CWD = workspaceCwd;
  }
  if (config.artifactBinDir) {
    const existingPath = getEnvPath(out) || getEnvPath(process.env);
    const parts = existingPath.split(path.delimiter).filter(Boolean);
    if (!parts.includes(config.artifactBinDir)) {
      setEnvPath(out, [config.artifactBinDir, ...parts].join(path.delimiter));
    }
  }
  return out;
}
