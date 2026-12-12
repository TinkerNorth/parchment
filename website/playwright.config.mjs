import { defineConfig } from "@playwright/test";
const port = 4391;
export default defineConfig({
    testDir: "tests",
    testMatch: "**/*.spec.mjs",
    use: { baseURL: "http://127.0.0.1:" + port },
    webServer: {
        command: "python3 -m http.server --bind 127.0.0.1 --directory dist " + port,
        port,
        timeout: 30000,
    },
    timeout: 30000,
    workers: 2,
    reporter: "list",
});
