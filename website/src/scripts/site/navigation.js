import { $ } from "./dom.js";
const page = document.documentElement;
const menu = $("#menu");
const nav = $("#main-nav");
const inNav = (node) => node !== nav && nav.contains(node);
const versions = $(".version");
const compact = matchMedia("(max-width: 869px)");
let navFocused = false;
let menuFocused = false;
function menuOpen(open) {
    nav.classList.toggle("show", open);
    menu.setAttribute("aria-expanded", String(open));
    if (!open && compact.matches) navFocused = false;
}
function placeMenu() {
    const active = document.activeElement;
    const inside = inNav(active) || (navFocused && active === document.body);
    const onMenu = menu.contains(active) || (menuFocused && active === document.body);
    menuOpen(false);
    if (compact.matches) {
        nav.tabIndex = -1;
        if (menu.nextElementSibling !== nav) menu.after(nav);
        if (inside) menu.focus();
    } else {
        nav.removeAttribute("tabindex");
        const searchTrigger = $("#find");
        if (nav.nextElementSibling !== searchTrigger) searchTrigger.before(nav);
        if (inside && active instanceof HTMLElement && inNav(active)) {
            active.focus();
        } else if (!inside && onMenu) {
            nav.querySelector("a")?.focus();
        }
    }
    const current = document.activeElement;
    navFocused = inNav(current);
    menuFocused = menu.contains(current);
}
function closeOutside({ target }) {
    if (versions?.open && !versions.contains(target)) versions.open = false;
    if (nav.classList.contains("show") && !menu.contains(target) && !nav.contains(target))
        menuOpen(false);
}
menu.hidden = false;
menu.onclick = () => menuOpen(!nav.classList.contains("show"));
compact.addEventListener("change", placeMenu);
placeMenu();
document.addEventListener("click", (ev) => {
    if (!inNav(ev.target)) navFocused = false;
    if (!menu.contains(ev.target)) menuFocused = false;
    closeOutside(ev);
});
document.addEventListener("focusin", (ev) => {
    navFocused = inNav(ev.target);
    menuFocused = menu.contains(ev.target);
    closeOutside(ev);
});
nav.addEventListener("focusout", (ev) => {
    if (!compact.matches && !inNav(ev.relatedTarget)) navFocused = false;
});
menu.addEventListener("focusout", (ev) => {
    if (compact.matches && !menu.contains(ev.relatedTarget)) menuFocused = false;
});
const theme = $("#theme");
theme.hidden = false;
theme.onclick = () => {
    const dark = page.classList.toggle("night");
    try {
        localStorage.setItem("theme", dark ? "dark" : "light");
    } catch {}
};
const topics = $("aside details");
if (topics) {
    const wide = matchMedia("(min-width:870px)");
    function position() {
        topics.open = wide.matches;
        const a = $("aside a[aria-current]");
        if (a && wide.matches) $("aside").scrollTop = Math.max(0, a.offsetTop - 230);
    }
    wide.addEventListener("change", position);
    position();
}
document.addEventListener("keydown", (ev) => {
    if (ev.key === "Escape") {
        if (versions?.open) {
            versions.open = false;
            versions.querySelector("summary").focus();
        }
        if (nav.classList.contains("show")) {
            menuOpen(false);
            menu.focus();
        }
    }
});
export function closeMenuForDialog() {
    if (compact.matches && nav.contains(document.activeElement)) menu.focus();
    menuOpen(false);
}
