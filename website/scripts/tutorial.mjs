import { readFileSync, realpathSync } from "node:fs";
import { fileURLToPath } from "node:url";
import { renderTutorial } from "../src/lib/tutorials.mjs";

export function tutorial(track, name) {
    const file = new URL("../src/content/" + track + "/" + name + ".md", import.meta.url);
    return renderTutorial(readFileSync(file, "utf8"));
}

if (
    process.argv[1] &&
    realpathSync(process.argv[1]) === realpathSync(fileURLToPath(import.meta.url))
) {
    const [, , track, name] = process.argv;
    if (!track || !name) {
        console.error("Usage: node website/scripts/tutorial.mjs <track> <name>");
        process.exit(2);
    }
    process.stdout.write(tutorial(track, name));
}
