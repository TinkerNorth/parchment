const settleMs = 180;
const fallbackAnnounceMs = 50;
const fallbackMessage = "Video unavailable. Try again or download the GIF.";

export function headerBottom(header = document.querySelector("header")) {
    return header ? Math.max(0, Math.ceil(header.getBoundingClientRect().bottom)) : 0;
}

function elapsed(seconds) {
    return Math.floor(seconds / 60) + ":" + String(Math.floor(seconds % 60)).padStart(2, "0");
}

function spoken(seconds) {
    const value = Math.round(seconds * 10) / 10;
    return value + (value === 1 ? " second" : " seconds");
}

function connectTimeline(film, bar) {
    const seek = bar.querySelector("input");
    const time = bar.querySelector(".runtime");
    let duration = 0;

    function progress(position) {
        const loaded = Number.isFinite(film.duration) && film.duration > 0;
        const total = loaded ? film.duration : duration;
        seek.disabled = !loaded;
        if (!(total > 0)) {
            seek.value = "0";
            time.textContent = "";
            seek.removeAttribute("aria-valuetext");
            return;
        }
        const raw = typeof position === "number" ? position : film.currentTime;
        const current = loaded ? Math.max(0, Math.min(total, raw)) : 0;
        seek.value = String(Math.round((Number(seek.max) * current) / total));
        time.textContent = elapsed(current) + " / " + elapsed(total);
        seek.setAttribute("aria-valuetext", spoken(current) + " of " + spoken(total));
    }

    function scrub(seconds) {
        if (seek.disabled || !(Number.isFinite(film.duration) && film.duration > 0)) return;
        // Seeking to the duration of a looping clip wraps to the first frame in WebKit.
        const lastFrame = Math.max(0, film.duration - 1 / 30);
        const target = Math.max(0, Math.min(lastFrame, seconds));
        film.currentTime = target;
        progress(target);
    }

    seek.oninput = () => {
        if (!seek.disabled) scrub((film.duration * Number(seek.value)) / Number(seek.max));
    };
    seek.onkeydown = (event) => {
        if (seek.disabled || event.altKey || event.ctrlKey || event.metaKey) return;
        const targets = {
            ArrowUp: film.currentTime + 1,
            ArrowRight: film.currentTime + 1,
            ArrowDown: film.currentTime - 1,
            ArrowLeft: film.currentTime - 1,
            PageUp: film.currentTime + 2,
            PageDown: film.currentTime - 2,
            Home: 0,
            End: film.duration,
        };
        if (!Object.hasOwn(targets, event.key)) return;
        event.preventDefault();
        scrub(targets[event.key]);
    };
    film.ontimeupdate = film.ondurationchange = film.onloadedmetadata = film.onseeked = progress;
    return {
        set(seconds) {
            duration = Number.isFinite(seconds) && seconds > 0 ? seconds : 0;
            progress();
        },
        sync: progress,
    };
}

export function connectPlayer(gallery, { onReveal, onPauseChange } = {}) {
    const film = gallery.querySelector("video");
    // Select the rendition once so rotating a phone never replaces a playing clip.
    const compact = matchMedia("(max-width: 480px), (max-height: 480px)").matches;
    const bar = gallery.querySelector(".playbar");
    const play = bar.querySelector("button");
    const fallback = gallery.querySelector(".media-fallback");
    const fallbackStatus = fallback.querySelector('[role="status"]');
    const retry = fallback.querySelector("button");
    const header = document.querySelector("header");
    const finder = document.querySelector("#finder");
    const menu = document.querySelector("#menu");
    const nav = document.querySelector("#main-nav");
    const versions = document.querySelector(".version");
    const reduced = matchMedia("(prefers-reduced-motion: reduce)");

    film.controls = false;
    film.querySelector("source")?.remove();
    if (film.hasAttribute("src")) {
        film.removeAttribute("src");
        film.load();
    }
    film.tabIndex = -1;

    const timeline = connectTimeline(film, bar);

    let source;
    let paused = false;
    let explicit = false;
    let pending;
    let fallbackAnnounce;
    let playGeneration = 0;

    function visible() {
        if (
            document.hidden ||
            finder?.open ||
            versions?.open ||
            nav?.classList.contains("show") ||
            menu?.getAttribute("aria-expanded") === "true"
        )
            return false;
        const rect = film.getBoundingClientRect();
        if (!(rect.width > 0 && rect.height > 0)) return false;
        const left = Math.max(0, rect.left);
        const right = Math.min(innerWidth, rect.right);
        const top = Math.max(headerBottom(header), rect.top);
        const bottom = Math.min(innerHeight, rect.bottom);
        const visibleArea = Math.max(0, right - left) * Math.max(0, bottom - top);
        return visibleArea >= (rect.width * rect.height) / 2;
    }

    function synchronize() {
        const playing = !film.paused;
        play.setAttribute("aria-label", playing ? "Pause demo" : "Play demo");
        play.classList.toggle("playing", playing);
    }

    function allowed() {
        return !paused && (explicit || (!reduced.matches && !navigator.connection?.saveData));
    }

    function hideFallback() {
        clearTimeout(fallbackAnnounce);
        fallbackStatus.textContent = "";
        fallback.hidden = true;
    }

    function showFallback() {
        if (!fallback.hidden) return;
        clearTimeout(pending);
        film.pause();
        synchronize();
        const focused = bar.contains(document.activeElement);
        bar.hidden = true;
        fallbackStatus.textContent = "";
        fallback.hidden = false;
        clearTimeout(fallbackAnnounce);
        fallbackAnnounce = setTimeout(() => {
            if (!fallback.hidden) fallbackStatus.textContent = fallbackMessage;
        }, fallbackAnnounceMs);
        if (focused) retry.focus({ preventScroll: true });
    }

    function start() {
        if (!allowed() || !visible() || !fallback.hidden) return;
        const generation = ++playGeneration;
        if (!film.hasAttribute("src")) film.src = source;
        film.play().catch((error) => {
            if (generation !== playGeneration) return;
            synchronize();
            if (error?.name === "NotSupportedError" && film.hasAttribute("src") && fallback.hidden)
                showFallback();
        });
    }

    function update() {
        clearTimeout(pending);
        if (!allowed() || !visible() || !fallback.hidden) film.pause();
        else if (film.paused) {
            if (explicit) start();
            else pending = setTimeout(start, settleMs);
        }
    }

    let observer;
    let observedMargin;
    function observeFilm() {
        const margin = headerBottom(header);
        if (observer && observedMargin === margin) return;
        observedMargin = margin;
        observer?.disconnect();
        observer = new IntersectionObserver(update, {
            rootMargin: "-" + margin + "px 0px 0px 0px",
            threshold: [0, 0.25, 0.49, 0.5, 0.51, 0.75, 1],
        });
        observer.observe(film);
    }

    function rearmObserver() {
        if (!observer) {
            observeFilm();
            return;
        }
        observer.unobserve(film);
        observer.observe(film);
    }

    function toggle() {
        if (!fallback.hidden) return;
        paused = !film.paused;
        explicit = !paused;
        onPauseChange?.(paused);
        if (explicit) {
            onReveal?.();
            rearmObserver();
        }
        update();
    }

    film.onplay = film.onpause = synchronize;
    film.onerror = () => {
        if (!film.error || !film.hasAttribute("src")) return;
        showFallback();
    };
    retry.onclick = () => {
        playGeneration += 1;
        hideFallback();
        bar.hidden = false;
        film.removeAttribute("src");
        film.load();
        timeline.sync();
        paused = false;
        explicit = true;
        onPauseChange?.(paused);
        play.focus({ preventScroll: true });
        onReveal?.();
        rearmObserver();
        update();
    };
    play.onclick = toggle;
    bar.hidden = false;

    observeFilm();
    function handleResize() {
        observeFilm();
        update();
    }
    if (header) new ResizeObserver(handleResize).observe(header);
    window.addEventListener("resize", handleResize);

    const overlays = new MutationObserver(update);
    if (finder) overlays.observe(finder, { attributeFilter: ["open"] });
    if (versions) overlays.observe(versions, { attributeFilter: ["open"] });
    if (menu) overlays.observe(menu, { attributeFilter: ["aria-expanded"] });
    if (nav) overlays.observe(nav, { attributeFilter: ["class"] });

    document.addEventListener("visibilitychange", update);
    window.addEventListener("pageshow", update);

    reduced.addEventListener("change", () => {
        if (reduced.matches) explicit = false;
        update();
    });
    let saveData = Boolean(navigator.connection?.saveData);
    navigator.connection?.addEventListener?.("change", () => {
        const nextSaveData = Boolean(navigator.connection?.saveData);
        if (saveData !== nextSaveData) {
            saveData = nextSaveData;
            if (saveData) explicit = false;
            update();
        }
    });

    function show(panel, manualPause, { preservePreview = false } = {}) {
        if (typeof manualPause === "boolean") {
            paused = manualPause;
            if (paused) explicit = false;
        }
        const movie = compact && panel.dataset.compact ? panel.dataset.compact : panel.dataset.film;
        if (source !== movie) {
            const initial = source === undefined;
            playGeneration += 1;
            source = movie;
            explicit = false;
            film.pause();
            const restoreFocus = fallback.contains(document.activeElement);
            bar.hidden = false;
            hideFallback();
            if (restoreFocus) play.focus({ preventScroll: true });
            film.querySelector("source")?.remove();
            if (film.hasAttribute("src")) {
                film.removeAttribute("src");
                film.load();
            }
            if (
                !(preservePreview && initial) &&
                film.getAttribute("poster") !== panel.dataset.poster
            )
                film.poster = panel.dataset.poster;
            film.setAttribute("aria-label", panel.querySelector("h3").textContent);
            film.setAttribute("aria-describedby", panel.id);
            timeline.set(Number(panel.dataset.duration));
            synchronize();
        } else if (!preservePreview && film.getAttribute("poster") !== panel.dataset.poster) {
            film.poster = panel.dataset.poster;
        }
        update();
    }

    return { show, toggle, isPaused: () => paused };
}
