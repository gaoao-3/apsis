const { app, BrowserWindow, ipcMain, Menu, Notification, Tray, nativeImage, shell } = require("electron");
const path = require("node:path");
const fs = require("node:fs");

const isDev = Boolean(process.env.VITE_DEV_SERVER_URL);
const ICON_PATH = path.join(__dirname, "..", "resources", "icon.png");

let mainWindow = null;
let tray = null;
let isQuitting = false;
let pendingDeepLink = null;

function extractDeepLink(argv) {
  return argv.find((arg) => typeof arg === "string" && arg.startsWith("keycode://")) || null;
}

const gotSingleInstanceLock = app.requestSingleInstanceLock();
if (!gotSingleInstanceLock) {
  app.quit();
} else {
  pendingDeepLink = extractDeepLink(process.argv);

  app.on("second-instance", (_event, argv) => {
    const link = extractDeepLink(argv);
    if (link) {
      pendingDeepLink = link;
      if (mainWindow && !mainWindow.isDestroyed()) {
        mainWindow.webContents.send("apsis:deep-link", link);
      }
    }
    if (mainWindow) {
      if (mainWindow.isMinimized()) mainWindow.restore();
      mainWindow.show();
      mainWindow.focus();
    }
  });
}

if (process.defaultApp) {
  if (process.argv.length >= 2) {
    app.setAsDefaultProtocolClient("keycode", process.execPath, [path.resolve(process.argv[1])]);
  }
} else {
  app.setAsDefaultProtocolClient("keycode");
}

function getIconImage() {
  if (fs.existsSync(ICON_PATH)) {
    return nativeImage.createFromPath(ICON_PATH);
  }
  return nativeImage.createEmpty();
}

function createWindow() {
  const icon = getIconImage();
  const isWin = process.platform === "win32";

  mainWindow = new BrowserWindow({
    width: 1380,
    height: 860,
    minWidth: 960,
    minHeight: 620,
    title: "Apsis",
    icon,
    backgroundColor: "#0c1018",
    show: false,
    autoHideMenuBar: true,
    ...(isWin
      ? {
          titleBarStyle: "hidden",
          titleBarOverlay: {
            color: "#0c1018",
            symbolColor: "#cbd5e1",
            height: 38,
          },
        }
      : {}),
    webPreferences: {
      preload: path.join(__dirname, "preload.cjs"),
      contextIsolation: true,
      nodeIntegration: false,
      sandbox: true,
      spellcheck: false,
    },
  });

  mainWindow.once("ready-to-show", () => {
    mainWindow?.show();
    if (pendingDeepLink) {
      mainWindow?.webContents.send("apsis:deep-link", pendingDeepLink);
      pendingDeepLink = null;
    }
  });

  mainWindow.webContents.setWindowOpenHandler(({ url }) => {
    if (/^https?:\/\//i.test(url)) {
      void shell.openExternal(url);
    }
    return { action: "deny" };
  });

  mainWindow.on("close", (event) => {
    if (!isQuitting && tray) {
      event.preventDefault();
      mainWindow?.hide();
    }
  });

  mainWindow.on("closed", () => {
    mainWindow = null;
  });

  if (isDev) {
    void mainWindow.loadURL(process.env.VITE_DEV_SERVER_URL);
  } else {
    void mainWindow.loadFile(path.join(__dirname, "..", "dist", "index.html"));
  }
}

function createTray() {
  const icon = getIconImage();
  if (icon.isEmpty()) return;
  tray = new Tray(icon.resize({ width: 16, height: 16 }));
  tray.setToolTip("Apsis Desktop");
  const menu = Menu.buildFromTemplate([
    {
      label: "显示 Apsis 窗口",
      click: () => {
        if (!mainWindow) createWindow();
        mainWindow?.show();
        mainWindow?.focus();
      },
    },
    { type: "separator" },
    {
      label: "退出 Apsis",
      click: () => {
        isQuitting = true;
        app.quit();
      },
    },
  ]);
  tray.setContextMenu(menu);
  tray.on("click", () => {
    if (!mainWindow) {
      createWindow();
      return;
    }
    if (mainWindow.isVisible()) {
      mainWindow.focus();
    } else {
      mainWindow.show();
      mainWindow.focus();
    }
  });
}

// --- IPC Handlers ---

ipcMain.handle("apsis:http", async (_event, req) => {
  const {
    url,
    method = "GET",
    headers = {},
    body,
    timeoutMs = 20000,
    upload,
  } = req || {};

  if (typeof url !== "string" || !/^https?:\/\//i.test(url)) {
    return { ok: false, status: 0, error: "无效的请求地址（仅支持 http/https）" };
  }

  const controller = new AbortController();
  const timer = setTimeout(() => controller.abort(), Math.max(1500, Math.min(timeoutMs, 120000)));
  try {
    const fetchHeaders = { ...headers };
    let fetchBody = undefined;

    if (upload && typeof upload.base64 === "string") {
      const form = new FormData();
      const buf = Buffer.from(upload.base64, "base64");
      const blob = new Blob([buf], { type: upload.mimeType || "application/octet-stream" });
      form.append(upload.fieldName || "file", blob, upload.filename || "attachment.bin");
      fetchBody = form;
      delete fetchHeaders["Content-Type"];
      delete fetchHeaders["content-type"];
    } else if (body !== undefined && body !== null && method !== "GET" && method !== "HEAD") {
      if (typeof body === "string") {
        fetchBody = body;
      } else {
        fetchBody = JSON.stringify(body);
        if (!fetchHeaders["Content-Type"] && !fetchHeaders["content-type"]) {
          fetchHeaders["Content-Type"] = "application/json";
        }
      }
    }

    const res = await fetch(url, {
      method,
      headers: fetchHeaders,
      body: fetchBody,
      signal: controller.signal,
    });

    const contentType = res.headers.get("content-type") || "";
    const text = await res.text();
    let json = null;
    if (contentType.includes("application/json") || text.trim().startsWith("{") || text.trim().startsWith("[")) {
      try {
        json = JSON.parse(text);
      } catch {
        json = null;
      }
    }

    return {
      ok: res.ok,
      status: res.status,
      contentType,
      text,
      json,
    };
  } catch (err) {
    const message =
      err && err.name === "AbortError"
        ? `请求超时 (${timeoutMs}ms)`
        : err instanceof Error
          ? err.message
          : String(err);
    return { ok: false, status: 0, error: message };
  } finally {
    clearTimeout(timer);
  }
});

ipcMain.handle("apsis:notify", (_event, payload) => {
  if (!Notification.isSupported()) return false;
  const title = typeof payload?.title === "string" ? payload.title : "Apsis";
  const body = typeof payload?.body === "string" ? payload.body : "";
  const threadId = typeof payload?.threadId === "string" ? payload.threadId : null;
  const n = new Notification({
    title,
    body,
    icon: getIconImage(),
  });
  n.on("click", () => {
    if (mainWindow) {
      if (mainWindow.isMinimized()) mainWindow.restore();
      mainWindow.show();
      mainWindow.focus();
      if (threadId) {
        mainWindow.webContents.send("apsis:open-thread", threadId);
      }
    }
  });
  n.show();
  return true;
});

ipcMain.handle("apsis:set-titlebar-theme", (_event, theme) => {
  if (process.platform !== "win32" || !mainWindow || mainWindow.isDestroyed()) return false;
  try {
    mainWindow.setTitleBarOverlay({
      color: typeof theme?.color === "string" ? theme.color : "#0c1018",
      symbolColor: typeof theme?.symbolColor === "string" ? theme.symbolColor : "#cbd5e1",
      height: 38,
    });
    return true;
  } catch {
    return false;
  }
});

ipcMain.handle("apsis:open-external", (_event, url) => {
  if (typeof url === "string" && /^https?:\/\//i.test(url)) {
    void shell.openExternal(url);
    return true;
  }
  return false;
});

ipcMain.handle("apsis:app-info", () => ({
  version: app.getVersion(),
  platform: process.platform,
  arch: process.arch,
  electron: process.versions.electron,
}));

app.whenReady().then(() => {
  if (process.platform === "win32") {
    app.setAppUserModelId("dev.apsis.desktop");
  }
  Menu.setApplicationMenu(null);
  createWindow();
  createTray();

  app.on("activate", () => {
    if (BrowserWindow.getAllWindows().length === 0) {
      createWindow();
    } else {
      mainWindow?.show();
    }
  });
});

app.on("before-quit", () => {
  isQuitting = true;
});

app.on("window-all-closed", () => {
  if (process.platform !== "darwin") {
    app.quit();
  }
});
