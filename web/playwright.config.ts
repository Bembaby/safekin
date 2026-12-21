import { defineConfig } from "@playwright/test";
export default defineConfig({
  testDir: "tests",
  forbidOnly: true,
  reporter: [["list"], ["junit", { outputFile: "build/verification/playwright.xml" }]],
  testMatch: "**/*.spec.ts",
  use: { channel: "chrome", baseURL: "http://127.0.0.1:4173" },
  workers: 1,
});
