import { defineConfig } from "astro/config";
const url = new URL(process.env.SITE_URL || "https://parchment.tinkernorth.com/");
export default defineConfig({
    site: url.origin,
    base: url.pathname,
    trailingSlash: "always",
    output: "static",
    build: { inlineStylesheets: "never" },
    devToolbar: { enabled: false },
});
