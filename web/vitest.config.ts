import { defineConfig } from "vitest/config";
import react from "@vitejs/plugin-react";

export default defineConfig({
  plugins: [react()],
  test: {
    allowOnly: false,
    reporters: ["default", "junit"],
    outputFile: { junit: "build/verification/vitest.xml" },
    include: ["src/**/*.test.{ts,tsx}", "tests/**/*.test.ts"],
    restoreMocks: true,
    clearMocks: true,
    coverage: {
      provider: "v8",
      include: ["src/**/*.{ts,tsx}"],
      exclude: ["src/**/*.test.{ts,tsx}", "src/**/generated.ts", "src/testing/**"],
      reporter: ["text", "html", "json-summary"],
      thresholds: { lines: 80 },
    },
  },
});
