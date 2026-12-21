import { defineConfig, loadEnv } from "vite";
import react from "@vitejs/plugin-react";
import { restrictCredentials, runtimeLogger } from "./local-gateway.ts";
import { origins } from "./src/core/api/origins.ts";

const local = {
  host: "127.0.0.1",
  port: 4173,
  strictPort: true,
  cors: false,
  proxy: {
    "^/lab/v1/": { target: "http://127.0.0.1:18765", changeOrigin: false },
    "^/dashboard/api/v1/": { target: "http://127.0.0.1:18766", changeOrigin: false },
    "^/dashboard/oidc/(authorization/keycloak|callback)(\\?|$)": {
      target: "http://127.0.0.1:18766",
      changeOrigin: false,
    },
  },
  headers: {
    "Cache-Control": "no-store",
    "X-Content-Type-Options": "nosniff",
    "Referrer-Policy": "no-referrer",
    "Permissions-Policy": "camera=(), microphone=(), geolocation=(), payment=(), usb=()",
    "Content-Security-Policy":
      "default-src 'self'; frame-ancestors 'none'; object-src 'none'; base-uri 'none'; form-action 'none'; worker-src 'self'",
  },
};
export default defineConfig(({ command, mode }) => {
  // A build that names one origin, or a wrong shape, stops here instead of failing in a browser.
  const named = loadEnv(mode, process.cwd(), "VITE_SAFEKIN_");
  origins(named.VITE_SAFEKIN_WEB_ORIGIN, named.VITE_SAFEKIN_PUBLISHER_ORIGIN);
  const demo = mode === "demo";
  const staging = named.VITE_SAFEKIN_WEB_ORIGIN !== undefined;
  if (demo && (staging || command !== "build")) {
    throw new Error("Build the public demo without dashboard or publisher settings");
  }
  const input: Record<string, string> = {};
  if (!staging) input.demo = "index.html";
  if (!demo) input.family = "family.html";
  // Google Play links to this page. It ships only with the public static site.
  if (demo) input.privacy = "privacy.html";
  return {
    plugins: [
      react(),
      {
        name: "safekin-loopback",
        configureServer(server) {
          server.middlewares.use(restrictCredentials);
        },
        configurePreviewServer(server) {
          server.middlewares.use(restrictCredentials);
        },
      },
    ],
    customLogger: command === "serve" ? runtimeLogger() : undefined,
    build: {
      outDir: demo ? "build/demo" : "dist",
      rolldownOptions: { input },
    },
    worker: { format: "es" },
    // HMR injects style elements in the development server only.
    server: {
      ...local,
      headers: {
        ...local.headers,
        "Content-Security-Policy":
          local.headers["Content-Security-Policy"] + "; style-src 'self' 'unsafe-inline'",
      },
    },
    preview: local,
  };
});
