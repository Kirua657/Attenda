import { defineConfig } from "@playwright/test";
export default defineConfig({
  globalSetup: "./tests/e2e/global-setup.ts",
  testDir: "./tests/e2e", fullyParallel: false, workers: 1, timeout: 45_000,
  reporter: "list",
  use: { baseURL: process.env.PLAYWRIGHT_BASE_URL ?? "http://localhost:3000", channel: process.env.PLAYWRIGHT_CHANNEL,
    viewport: { width: 1440, height: 1000 }, trace: "off", screenshot: "only-on-failure" },
});
