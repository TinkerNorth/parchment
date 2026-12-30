import { all } from "./dom.js";
import { announce } from "../announce.js";
for (const button of all(".copy")) {
    button.hidden = false;
    button.onclick = async () => {
        const pre = button.closest(".block").querySelector("pre");
        try {
            await navigator.clipboard.writeText(pre.textContent);
            announce("Code copied");
        } catch {
            getSelection()?.selectAllChildren(pre);
            announce("Code selected. Copy it with your device controls.");
        }
    };
}
