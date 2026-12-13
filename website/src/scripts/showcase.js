import { connectPlayer, headerBottom } from "./demo-player.js";

const changeClearMs = 1500;

function connectSwipe(film, toggle, step) {
    let drag;
    let moved = false;
    film.onpointerdown = (event) => {
        moved = false;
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
        moved = Math.hypot(dx, dy) > 8;
        const swiped = Math.abs(dx) > 45 && Math.abs(dx) > Math.abs(dy) * 1.5;
        if (swiped) step(dx < 0 ? 1 : -1);
    };
    film.onclick = () => {
        const wasMoved = moved;
        moved = false;
        if (!wasMoved) toggle();
    };
}

const gallery = document.querySelector("#motion");
if (gallery) {
    const film = gallery.querySelector("video");
    const reel = gallery.querySelector(".reel");
    const frame = gallery.querySelector(".player");
    const tabs = [...reel.querySelectorAll("a")];
    const panels = [...gallery.querySelectorAll("[data-film]")];
    const counter = gallery.querySelector("#position");
    const change = gallery.querySelector(".demo-change");
    let active;
    let changeTimer;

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

    function announceDemo(title) {
        clearTimeout(changeTimer);
        change.textContent = title;
        changeTimer = setTimeout(() => {
            change.textContent = "";
        }, changeClearMs);
    }

    const player = connectPlayer(gallery, { onReveal: () => reveal(frame) });

    function select(index, { focus = false, anchor = null } = {}) {
        const previous = active;
        active = (index + tabs.length) % tabs.length;
        const selected = tabs[active];
        const panel = panels[active];
        tabs.forEach((tab, i) => {
            tab.tabIndex = i === active ? 0 : -1;
            tab.setAttribute("aria-selected", String(i === active));
            panels[i].setAttribute("aria-hidden", String(i !== active));
        });
        if (focus) selected.focus({ preventScroll: true });
        const center = selected.offsetLeft + (selected.offsetWidth - reel.clientWidth) / 2;
        reel.scrollLeft = center;
        counter.textContent = String(active + 1).padStart(2, "0");
        if (anchor) reveal(anchor);
        if (previous !== undefined && previous !== active)
            announceDemo(panel.querySelector("h3").textContent);
        player.show(panel);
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
    connectSwipe(film, player.toggle, (offset) => select(active + offset, { anchor: frame }));
    select(0);
}
