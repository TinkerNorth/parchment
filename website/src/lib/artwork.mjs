import catalog from "../../.astro/artwork.json" with { type: "json" };
import { to } from "./paths.mjs";

export const prints = Object.keys(catalog);

const half = "(max-width: 740px) calc(45vw - 3px), min(22vw, 277px)";
const third = "(max-width: 740px) calc(30vw - 4px), min(15vw, 182px)";
const sizes = {
    portrait: half,
    landscape: half,
    grid: third,
    strip: third,
    adaptive: "auto, (max-width: 740px) 16vw, 128px",
};

export function artwork(name, mode, index) {
    const shape = mode === "mosaic" ? (index === 0 ? "portrait" : "landscape") : mode;
    const variants = catalog[name][shape];
    const fallback = variants[Math.min(1, variants.length - 1)];
    const url = ([width, , version]) =>
        to("assets/" + name + "-" + shape + "-" + width + "-" + version + ".webp");
    return {
        width: fallback[0],
        height: fallback[1],
        sizes: sizes[shape],
        srcset: variants.map((item) => url(item) + " " + item[0] + "w").join(", "),
        src: url(fallback),
    };
}
