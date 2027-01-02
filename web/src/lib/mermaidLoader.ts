import DOMPurify from "dompurify";
import { scopeSvgIds } from "./markdownHelpers";

interface MermaidGlobal {
  initialize: (config: Record<string, unknown>) => void;
  render: (id: string, text: string) => Promise<{ svg: string }>;
}

declare global {
  interface Window {
    mermaid?: MermaidGlobal;
  }
}

let loadPromise: Promise<MermaidGlobal> | null = null;
let renderQueue: Promise<unknown> = Promise.resolve();
let lastThemeMode: "dark" | "light" | null = null;
let renderCounter = 0;

function loadMermaidRuntime(): Promise<MermaidGlobal> {
  if (typeof window === "undefined") {
    return Promise.reject(new Error("Mermaid 仅在浏览器环境可用"));
  }
  if (window.mermaid) return Promise.resolve(window.mermaid);
  if (loadPromise) return loadPromise;

  loadPromise = new Promise<MermaidGlobal>((resolve, reject) => {
    const script = document.createElement("script");
    script.src = "/render/mermaid.min.js";
    script.async = true;
    script.onload = () => {
      if (window.mermaid) {
        resolve(window.mermaid);
      } else {
        loadPromise = null;
        reject(new Error("离线 Mermaid 运行时加载后未注册全局对象"));
      }
    };
    script.onerror = () => {
      loadPromise = null;
      reject(new Error("无法加载离线 Mermaid 运行时 (/render/mermaid.min.js)"));
    };
    document.head.appendChild(script);
  });
  return loadPromise;
}

function getThemeVariables(theme: "dark" | "light"): Record<string, string> {
  if (theme === "light") {
    return {
      darkMode: "false",
      background: "#faf8f4",
      primaryColor: "#f2e7dc",
      primaryTextColor: "#171614",
      primaryBorderColor: "#b84e1d",
      secondaryColor: "#ebe6dc",
      secondaryTextColor: "#292524",
      secondaryBorderColor: "#a8a29e",
      tertiaryColor: "#f5f2eb",
      tertiaryTextColor: "#171614",
      lineColor: "#78716c",
      textColor: "#171614",
      mainBkg: "#f5efe6",
      nodeBorder: "#b84e1d",
      clusterBkg: "#f0ede6",
      clusterBorder: "#d6d0c4",
      edgeLabelBackground: "#faf8f4",
      fontFamily: "Inter, PingFang SC, Noto Sans SC, sans-serif",
    };
  }
  return {
    darkMode: "true",
    background: "#12141b",
    primaryColor: "#242836",
    primaryTextColor: "#eeece8",
    primaryBorderColor: "#e07d4b",
    secondaryColor: "#1d2029",
    secondaryTextColor: "#d6d3cd",
    secondaryBorderColor: "#4b5563",
    tertiaryColor: "#171920",
    tertiaryTextColor: "#eeece8",
    lineColor: "#9ca3af",
    textColor: "#eeece8",
    mainBkg: "#1e2230",
    nodeBorder: "#e07d4b",
    clusterBkg: "#171a24",
    clusterBorder: "#374151",
    edgeLabelBackground: "#171920",
    fontFamily: "Inter, PingFang SC, Noto Sans SC, sans-serif",
  };
}

export function renderMermaidSvg(code: string, theme: "dark" | "light"): Promise<string> {
  const job = async (): Promise<string> => {
    const mermaid = await loadMermaidRuntime();
    if (lastThemeMode !== theme) {
      lastThemeMode = theme;
      mermaid.initialize({
        startOnLoad: false,
        securityLevel: "strict",
        suppressErrorRendering: true,
        htmlLabels: false,
        theme: "base",
        themeVariables: getThemeVariables(theme),
        themeCSS:
          ".node rect, .node polygon { rx: 8px; ry: 8px; stroke-width: 1.5px; } " +
          ".cluster rect { rx: 10px; ry: 10px; stroke-dasharray: 4 3; } " +
          ".edgeLabel { font-size: 12px; } " +
          ".edgeLabel rect { rx: 5px; opacity: 0.94; } " +
          ".flowchart-link, .edgePath .path { stroke-width: 1.6px; } " +
          "text { text-rendering: geometricPrecision; }",
        flowchart: { htmlLabels: false, padding: 14, curve: "basis", nodeSpacing: 40, rankSpacing: 46 },
        sequence: { useMaxWidth: true, actorMargin: 40, boxMargin: 10, messageMargin: 32, mirrorActors: false },
      });
    }
    const seq = ++renderCounter;
    const id = `apsis_mmd_${seq}`;
    const rendered = await mermaid.render(id, code.trim());
    const clean = DOMPurify.sanitize(rendered.svg, {
      USE_PROFILES: { svg: true, svgFilters: true },
    });
    if (!clean.trim() || !/<svg[\s>]/i.test(clean)) {
      throw new Error("Mermaid 未生成有效 SVG");
    }
    return scopeSvgIds(clean, `mmd${seq}`);
  };

  const next = renderQueue.then(job, job);
  renderQueue = next.catch(() => {});
  return next;
}
