import { defineConfig } from "vitest/config";
import react from "@vitejs/plugin-react";
export default defineConfig({
  plugins: [
    react(),
    {
      name: "mock-virtual-pwa-register",
      resolveId(id) {
        if (id === "virtual:pwa-register") return "\0virtual:pwa-register";
      },
      load(id) {
        if (id === "\0virtual:pwa-register") {
          return "export function registerSW() { return () => Promise.resolve(); }";
        }
      },
    },
  ],
  test: {
    environment: "jsdom",
    setupFiles: ["./src/__tests__/setup.ts"],
    environmentOptions: { jsdom: { url: "http://localhost/" } },
  },
});
