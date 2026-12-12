import { pages } from "../lib/content.mjs";
import { to } from "../lib/paths.mjs";
export function GET({ site }) {
    const urls = pages
        .filter((p) => !p.next)
        .map((p) => "<url><loc>" + new URL(to(p.path), site) + "</loc></url>");
    return new Response(
        '<?xml version="1.0" encoding="UTF-8"?><urlset xmlns="http://www.sitemaps.org/schemas/sitemap/0.9">' +
            urls.join("") +
            "</urlset>",
        { headers: { "Content-Type": "application/xml" } },
    );
}
