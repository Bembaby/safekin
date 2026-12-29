import { defineConfig } from "vite";
import react from "@vitejs/plugin-react";

// A build-only entry with no family proxy, environment files, workers or public assets.
export default defineConfig({
  plugins: [react()],
  envDir: false,
  publicDir: false,
  build: {
    outDir: "build/reporting",
    rolldownOptions: { input: "reporting.html" },
  },
});
