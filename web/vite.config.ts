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
        manualChunks: {
          react: ["react", "react-dom"],
          markdown: ["marked", "dompurify", "highlight.js"],
          terminal: ["@xterm/xterm", "@xterm/addon-fit"],
        },
      },
    },
  },
});
