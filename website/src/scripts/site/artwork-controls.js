import { $, all } from "./dom.js";
import { artwork, prints } from "../../lib/artwork.mjs";
function print(name, mode, index) {
    const img = new Image();
    img.className = "p-" + name;
    if (mode === "adaptive") img.loading = "lazy";
    Object.assign(img, artwork(name, mode, index));
    img.alt = "";
    return img;
}
const scene = $("#scene");
if (scene) {
    $(".controller").hidden = false;
    let mode = "mosaic",
        offset = 0;
    function draw() {
        scene.className = "scene " + mode;
        scene.setAttribute("aria-label", "Coastal illustrations in a " + mode);
        scene.replaceChildren(
            ...Array.from({ length: mode === "grid" ? 6 : 3 }, (_, i) =>
                print(prints[(i + offset) % prints.length], mode, i),
            ),
        );
        for (const b of all("[data-mode]")) b.setAttribute("aria-pressed", b.dataset.mode === mode);
    }
    for (const b of all("[data-mode]"))
        b.onclick = () => {
            mode = b.dataset.mode;
            draw();
        };
    for (const b of all("[data-shift]"))
        b.onclick = () => {
            offset = (offset + Number(b.dataset.shift) + prints.length) % prints.length;
            draw();
        };
}
const width = $("#width");
if (width) {
    $(".lab").hidden = false;
    const tiles = $("#tiles");
    tiles.replaceChildren(...prints.map((name) => print(name, "adaptive")));
    function resize() {
        const w = Number(width.value);
        const n = Math.max(1, Math.floor((w - 2 * 16 + 12) / (120 + 12)));
        const colW = ((w - 2 * 16 - (n - 1) * 12) / n).toFixed(1);
        $("#size").textContent = w + " dp";
        $("#count").textContent = n === 1 ? "1 column" : n + " columns";
        const colWidthEl = $("#col-width");
        if (colWidthEl) colWidthEl.textContent = colW + " dp per column";
        tiles.style.width = (100 * w) / 700 + "%";
        tiles.style.gridTemplateColumns = "repeat(" + n + ",minmax(0,1fr))";
        for (const b of all("[data-width]"))
            b.setAttribute("aria-pressed", Number(b.dataset.width) === w);
    }
    width.oninput = resize;
    for (const b of all("[data-width]"))
        b.onclick = () => {
            width.value = b.dataset.width;
            resize();
        };
    resize();
}
