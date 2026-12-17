import { fileURLToPath, URL } from "node:url";
import tailwindcss from "@tailwindcss/vite";
import react from "@vitejs/plugin-react";
import { defineConfig, type ProxyOptions } from "vite";
import { VitePWA } from "vite-plugin-pwa";

const apiProxy: ProxyOptions = {
  target: "http://127.0.0.1:8080",
  changeOrigin: true,
  configure: (proxy) => {
    proxy.on("proxyReq", (proxyReq, req) => {
      const realOrigin = req.headers.origin;
      const fwdProto = (req.headers["x-forwarded-proto"] as string | undefined)?.split(",")[0]?.trim();
      const fwdHost =
        (req.headers["x-forwarded-host"] as string | undefined)?.split(",")[0]?.trim() ||
        req.headers.host;
      if (typeof realOrigin === "string" && realOrigin.length > 0) {
        proxyReq.setHeader("x-forwarded-origin", realOrigin);
      } else if (fwdHost) {
        const proto = fwdProto || (fwdHost.includes("trycloudflare.com") ? "https" : "http");
        proxyReq.setHeader("x-forwarded-origin", `${proto}://${fwdHost}`);
      }
      if (realOrigin) {
        proxyReq.setHeader("origin", "http://127.0.0.1:5173");
      }
    });
  },
};

export default defineConfig({
  server: {
    host: "127.0.0.1",
    allowedHosts: true,
    proxy: { "/api": apiProxy },
  },
  preview: {
    host: "127.0.0.1",
    port: 5173,
    allowedHosts: true,
    proxy: { "/api": apiProxy },
  },
  plugins: [
    react(),
    tailwindcss(),
    {
      name: "dev-unregister-stale-sw",
      configureServer(server) {
        server.middlewares.use("/sw.js", (_req, res) => {
          res.setHeader("Content-Type", "application/javascript; charset=utf-8");
          res.setHeader("Cache-Control", "no-store");
          res.end(
            'self.addEventListener("install",()=>self.skipWaiting());' +
              'self.addEventListener("activate",e=>e.waitUntil((async()=>{const ks=await caches.keys();await Promise.all(ks.map(k=>caches.delete(k)));await self.registration.unregister();const cs=await self.clients.matchAll();for(const c of cs)c.navigate(c.url);})()));',
          );
        });
      },
    },
    VitePWA({
      registerType: "autoUpdate",
      includeAssets: ["favicon.svg", "icons.svg", "pwa-icon-192.png", "pwa-icon-512.png"],
      manifest: {
        id: "/",
        name: "Atelier · Employee PWA",
        short_name: "Atelier",
        description: "Employee attendance check-in with live facial liveness & GPS geofencing.",
        theme_color: "#0f766e",
        background_color: "#f4f8f6",
        display: "standalone",
        orientation: "portrait",
        scope: "/",
        start_url: "/#attendance",
        icons: [
          { src: "/pwa-icon-192.png", sizes: "192x192", type: "image/png", purpose: "any maskable" },
          { src: "/pwa-icon-512.png", sizes: "512x512", type: "image/png", purpose: "any maskable" },
          { src: "/favicon.svg", sizes: "any", type: "image/svg+xml" },
        ],
      },
      workbox: {
        cleanupOutdatedCaches: true,
        skipWaiting: true,
        clientsClaim: true,
        maximumFileSizeToCacheInBytes: 10 * 1024 * 1024,
        globPatterns: ["**/*.{js,css,ico,png,svg,woff2,json,bin}"],
        navigateFallback: null,
        runtimeCaching: [
          {
            urlPattern: ({ request }) => request.mode === "navigate",
            handler: "NetworkFirst",
            options: {
              cacheName: "html-pages",
              networkTimeoutSeconds: 3,
            },
          },
          {
            urlPattern: /^\/api\//,
            handler: "NetworkOnly",
          },
        ],
      },
    }),
  ],
  resolve: {
    alias: {
      "@": fileURLToPath(new URL("./src", import.meta.url)),
    },
  },
});
