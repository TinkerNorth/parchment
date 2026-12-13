const gallery = document.querySelector("#motion");
if (gallery) {
    const film = gallery.querySelector("video");
    const bar = gallery.querySelector(".playbar");
    const play = bar.querySelector("button");
    const seek = bar.querySelector("input");
    const time = bar.querySelector(".runtime");
    const reel = gallery.querySelector(".reel");
    const frame = gallery.querySelector(".player");
    const tabs = [...reel.querySelectorAll("a")];
    const panels = [...gallery.querySelectorAll("[data-film]")];
    const reduced = matchMedia("(prefers-reduced-motion: reduce)");
    const allowMotion = () => !reduced.matches && !navigator.connection?.saveData;
    let active = 0;
    let inView = false;
    let requested = allowMotion();

    function headerBottom() {
        const header = document.querySelector("header");
        return header ? Math.ceil(header.getBoundingClientRect().bottom) : 0;
    }

    function reveal(anchor = reel) {
        const topBound = headerBottom() + 4;
        const bottomBound = innerHeight - 4;
        const frameRect = frame.getBoundingClientRect();
        const frameMinDelta = frameRect.bottom - bottomBound;
        const frameMaxDelta = frameRect.top - topBound;
        let delta;
        if (frameMinDelta > frameMaxDelta) {
            delta = frameMaxDelta;
        } else {
            const anchorRect = anchor.getBoundingClientRect();
            const anchorMinDelta = anchorRect.bottom - bottomBound;
            const anchorMaxDelta = anchorRect.top - topBound;
            let desired = 0;
            if (anchorMaxDelta < 0) desired = anchorMaxDelta;
            else if (anchorMinDelta > 0) desired = anchorMinDelta;
            delta = Math.min(frameMaxDelta, Math.max(frameMinDelta, desired));
        }
        if (Math.abs(delta) >= 1) window.scrollBy(0, Math.round(delta));
    }

    function synchronize() {
        const playing = !film.paused;
        play.setAttribute("aria-label", playing ? "Pause demo" : "Play demo");
        play.classList.toggle("playing", playing);
    }

    function updatePlayback() {
        if (!requested || !inView || document.hidden) {
            film.pause();
        } else {
            if (!film.hasAttribute("src")) film.src = panels[active].dataset.film;
            film.play().catch(synchronize);
        }
    }
    function toggle() {
        requested = film.paused;
        if (requested) {
            reveal(frame);
            const rect = film.getBoundingClientRect();
            const visible = Math.min(innerHeight, rect.bottom) - Math.max(headerBottom(), rect.top);
            if (rect.height > 0 && visible >= rect.height * 0.25) {
                inView = true;
                observer.takeRecords();
                observer.unobserve(film);
                observer.observe(film);
            }
        }
        updatePlayback();
    }
    function elapsed(seconds) {
        return Math.floor(seconds / 60) + ":" + String(Math.floor(seconds % 60)).padStart(2, "0");
    }
    function progress() {
        const duration = film.duration;
        seek.disabled = !Number.isFinite(duration) || !duration;
        const total = seek.disabled ? 0 : duration;
        seek.value = total ? Math.round((1000 * film.currentTime) / total) : 0;
        time.textContent = elapsed(film.currentTime) + " / " + elapsed(total);
        seek.setAttribute("aria-valuetext", elapsed(film.currentTime) + " of " + elapsed(total));
    }
    seek.oninput = () => {
        if (!seek.disabled) film.currentTime = (film.duration * Number(seek.value)) / 1000;
    };
    film.ontimeupdate = film.ondurationchange = progress;
    film.onplay = film.onpause = synchronize;
    play.onclick = toggle;
    const fallback = gallery.querySelector(".media-fallback");
    film.onerror = () => {
        bar.hidden = true;
        fallback.hidden = false;
    };
    let drag;
    let swiped = false;
    film.onpointerdown = (event) => {
        swiped = false;
        if (!event.isPrimary || event.button !== 0) return;
        drag = { id: event.pointerId, x: event.clientX, y: event.clientY };
        film.setPointerCapture(event.pointerId);
    };
    film.onpointercancel = () => {
        drag = null;
    };
    film.onpointerup = (event) => {
        if (drag?.id !== event.pointerId) return;
        const dx = event.clientX - drag.x;
        const dy = event.clientY - drag.y;
        drag = null;
        swiped = Math.abs(dx) > 45 && Math.abs(dx) > Math.abs(dy) * 1.5;
        if (swiped) select(active + (dx < 0 ? 1 : -1), { anchor: frame });
    };
    film.onclick = () => {
        if (!swiped) toggle();
    };
    film.controls = false;
    film.tabIndex = -1;
    bar.hidden = false;
    progress();

    const observer = new IntersectionObserver(
        (entries) => {
            const entry = entries.at(-1);
            if (!entry) return;
            inView = entry.intersectionRatio >= 0.25;
            updatePlayback();
        },
        { threshold: 0.25 },
    );
    observer.observe(film);
    document.addEventListener("visibilitychange", updatePlayback);
    reduced.addEventListener("change", () => {
        requested = allowMotion();
        updatePlayback();
    });

    function select(index, { focus = false, anchor = null } = {}) {
        const previous = active;
        active = (index + tabs.length) % tabs.length;
        tabs.forEach((tab, i) => {
            tab.tabIndex = i === active ? 0 : -1;
            tab.setAttribute("aria-selected", String(i === active));
            panels[i].setAttribute("aria-hidden", String(i !== active));
        });
        const selected = tabs[active];
        if (focus) selected.focus({ preventScroll: true });
        const center = selected.offsetLeft + (selected.offsetWidth - reel.clientWidth) / 2;
        reel.scrollLeft = center;
        const panel = panels[active];
        gallery.querySelector("#position").textContent = String(active + 1).padStart(2, "0");
        const changed = previous !== active;
        if (changed) {
            film.pause();
            bar.hidden = false;
            fallback.hidden = true;
            film.poster = panel.dataset.poster;
            film.removeAttribute("src");
            film.load();
            film.setAttribute("aria-label", panel.querySelector("h3").textContent);
            film.setAttribute("aria-describedby", panel.id);
            progress();
        }
        if (anchor) reveal(anchor);
        if (changed) updatePlayback();
    }

    reel.tabIndex = -1;
    reel.setAttribute("role", "tablist");
    tabs.forEach((tab, i) => {
        tab.setAttribute("role", "tab");
        tab.setAttribute("aria-controls", panels[i].id);
        tab.removeAttribute("download");
        tab.removeAttribute("href");
        panels[i].setAttribute("role", "tabpanel");
        panels[i].setAttribute("aria-labelledby", tab.id);
        tab.onclick = () => select(i, { anchor: reel });
        tab.onkeydown = (event) => {
            const keys = {
                ArrowRight: i + 1,
                ArrowLeft: i - 1,
                Home: 0,
                End: tabs.length - 1,
                " ": i,
                Enter: i,
            };
            if (Object.hasOwn(keys, event.key)) {
                event.preventDefault();
                select(keys[event.key], { focus: true, anchor: reel });
            }
        };
    });
    gallery.querySelector(".show-nav").hidden = false;
    for (const button of gallery.querySelectorAll("[data-step]"))
        button.onclick = () => select(active + Number(button.dataset.step), { anchor: button });
    select(0);
}
