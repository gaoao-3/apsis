import tailwindcss from "@tailwindcss/vite";
import react from "@vitejs/plugin-react";
import { defineConfig } from "vite";

const daemonTarget = process.env.APSIS_DAEMON_URL || "http://127.0.0.1:3888";

export default defineConfig({
  plugins: [react(), tailwindcss()],
  server: {
    port: 5173,
    host: "0.0.0.0",
    proxy: {
      "/api": {
        target: daemonTarget,
        changeOrigin: true,
        ws: true,
      },
      "/health": {
        target: daemonTarget,
        changeOrigin: true,
      },
      "/ws": {
        target: daemonTarget,
        changeOrigin: true,
        ws: true,
      },
    },
  },
  build: {
    outDir: "dist",
    sourcemap: false,
    rollupOptions: {
      output: {
        manualChunks(id) {
          if (!id.includes("node_modules")) return undefined;
          if (
            id.includes("node_modules/react/") ||
            id.includes("node_modules/react-dom/") ||
            id.includes("node_modules/scheduler/")
          ) {
            return "react";
          }
          if (id.includes("node_modules/@xterm/")) {
            return "terminal";
          }
          if (id.includes("node_modules/highlight.js/")) {
            return "hljs";
          }
          if (id.includes("node_modules/marked/") || id.includes("node_modules/dompurify/")) {
            return "markdown";
          }
          if (id.includes("node_modules/lucide-react/")) {
            return "icons";
          }
          return undefined;
        },
      },
    },
  },
});
