import { to } from "../lib/paths.mjs";
export function GET({ site }) {
    return new Response(
        "User-agent: *\nAllow: /\nSitemap: " + new URL(to("sitemap.xml"), site) + "\n",
    );
}
