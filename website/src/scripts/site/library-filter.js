import { $, all } from "./dom.js";
const match = (value, term) =>
    term
        .trim()
        .toLowerCase()
        .split(/[\s-]+/)
        .every((word) => value.toLowerCase().includes(word));
const filter = $("#filter");
if (filter) {
    $(".filters").hidden = false;
    const topic = $("#topic");
    function update() {
        let count = 0;
        for (const group of all("[data-group]")) {
            const visible = !topic.value || topic.value === group.dataset.group;
            let matches = 0;
            for (const a of group.querySelectorAll("[data-filter]")) {
                a.hidden =
                    !visible ||
                    !match(
                        a.textContent + " " + a.dataset.filter + " " + group.dataset.group,
                        filter.value,
                    );
                if (!a.hidden) matches++;
            }
            group.hidden = !matches;
            count += matches;
        }
        $("#results").textContent = count === 1 ? "1 result" : count + " results";
    }
    filter.oninput = update;
    topic.onchange = update;
    update();
}
