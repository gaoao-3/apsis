const { contextBridge, ipcRenderer } = require("electron");

contextBridge.exposeInMainWorld("apsisDesktop", {
  platform: process.platform,
  request: (payload) => ipcRenderer.invoke("apsis:http", payload),
  notify: (payload) => ipcRenderer.invoke("apsis:notify", payload),
  setTitleBarTheme: (theme) => ipcRenderer.invoke("apsis:set-titlebar-theme", theme),
  openExternal: (url) => ipcRenderer.invoke("apsis:open-external", url),
  getAppInfo: () => ipcRenderer.invoke("apsis:app-info"),
  onDeepLink: (callback) => {
    const listener = (_event, url) => callback(url);
    ipcRenderer.on("apsis:deep-link", listener);
    return () => ipcRenderer.removeListener("apsis:deep-link", listener);
  },
  onOpenThread: (callback) => {
    const listener = (_event, threadId) => callback(threadId);
    ipcRenderer.on("apsis:open-thread", listener);
    return () => ipcRenderer.removeListener("apsis:open-thread", listener);
  },
});
