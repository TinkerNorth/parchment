import { all } from "./dom.js";
import { announce } from "../announce.js";
const compactMedia = matchMedia("(max-width: 480px), (max-height: 480px)");
for (const figure of all(".sample-film")) {
    const video = figure.querySelector("video[data-film]");
    const play = figure.querySelector(".sample-play");
    if (!video || !play) continue;
    video.controls = false;
    video.querySelector("source")?.remove();
    if (video.hasAttribute("src")) {
        video.removeAttribute("src");
        video.load();
    }
    video.tabIndex = -1;
    play.hidden = false;
    let activated = false;
    let failed = false;
    let playGeneration = 0;

    function recover() {
        if (!activated) return;
        activated = false;
        failed = true;
        playGeneration += 1;
        const restoreFocus = document.activeElement === video;
        video.pause();
        video.removeAttribute("src");
        video.load();
        video.controls = false;
        video.tabIndex = -1;
        video.onclick = activate;
        play.hidden = false;
        if (restoreFocus) play.focus({ preventScroll: true });
        announce("Video unavailable. Try again or download the GIF.");
    }

    function activate() {
        if (activated) return;
        activated = true;
        if (failed) {
            failed = false;
            announce("");
        }
        const generation = ++playGeneration;
        const source =
            compactMedia.matches && video.dataset.compact
                ? video.dataset.compact
                : video.dataset.film;
        const returnFocus = document.activeElement === play;
        video.onclick = null;
        video.querySelector("source")?.remove();
        video.src = source;
        video.controls = true;
        video.removeAttribute("tabindex");
        play.hidden = true;
        if (returnFocus) video.focus({ preventScroll: true });
        video.play().catch((error) => {
            if (generation !== playGeneration) return;
            if (
                video.hasAttribute("src") &&
                (error?.name === "NotSupportedError" || Boolean(video.error))
            ) {
                recover();
            }
        });
    }

    video.onerror = () => {
        if (!video.error || !video.hasAttribute("src")) return;
        recover();
    };
    play.onclick = activate;
    video.onclick = activate;
}
