import { defineConfig } from "@playwright/test";
import local from "./playwright.config.mjs";

const published = process.env.PUBLISHED === "1";
const smokeUrl = process.env.SMOKE_URL;
const smokePort = Number(process.env.SMOKE_PORT || 4391);
const baseURL =
    smokeUrl || (published ? "https://parchment.tinkernorth.com" : "http://127.0.0.1:" + smokePort);

export default defineConfig({
    ...local,
    testMatch: "**/*.smoke.mjs",
    webServer:
        published || smokeUrl
            ? undefined
            : {
                  command: "vite preview --host 127.0.0.1 --strictPort --port " + smokePort,
                  port: smokePort,
                  timeout: 30000,
              },
    use: { baseURL },
    timeout: 150_000,
    workers: 1,
});
