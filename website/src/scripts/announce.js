const insertDelayMs = 50;
const clearDelayMs = 2200;

let insertTimer;
let clearTimer;

export function announce(message) {
    const toast = document.querySelector("#toast");
    if (!toast) return;
    clearTimeout(insertTimer);
    clearTimeout(clearTimer);
    toast.replaceChildren();
    if (!message) return;
    insertTimer = setTimeout(() => {
        toast.textContent = message;
        clearTimer = setTimeout(() => {
            toast.replaceChildren();
        }, clearDelayMs);
    }, insertDelayMs);
}
