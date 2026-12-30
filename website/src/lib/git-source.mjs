import { execFileSync } from "node:child_process";

// Only materialize revisions requested by the current track. Many Markdown
// links point to the same README, sometimes with different section fragments.
const sources = new Map();
const trees = new Map();

export function source(ref, path) {
    const key = ref + ":" + path;
    if (!sources.has(key)) {
        sources.set(key, execFileSync("git", ["show", key], { encoding: "utf8" }));
    }
    return sources.get(key);
}

function tree(ref) {
    if (!trees.has(ref)) {
        const output = execFileSync("git", ["ls-tree", "--full-tree", "-rtz", ref], {
            encoding: "utf8",
            maxBuffer: 16 * 1024 * 1024,
        });
        // -t includes directories, -z preserves literal pathnames. A single
        // tree walk replaces one cat-file subprocess per link.
        const entries = new Map();
        for (const record of output.split("\0")) {
            if (!record) continue;
            const tab = record.indexOf("\t");
            const [, type] = record.slice(0, tab).split(" ");
            entries.set(record.slice(tab + 1), type);
        }
        trees.set(ref, entries);
    }
    return trees.get(ref);
}

export function hasSource(ref, path) {
    return tree(ref).get(path) === "blob";
}

export function uniqueSource(ref, directory, filename) {
    const files = [];
    for (const [path, type] of tree(ref)) {
        if (type === "blob" && path.startsWith(directory) && path.endsWith("/" + filename))
            files.push(path);
    }
    if (files.length !== 1)
        throw Error("Expected one " + filename + " under " + ref + ":" + directory);
    return files[0];
}

export function gitType(ref, path) {
    const type = tree(ref).get(path.replace(/\/$/, ""));
    if (!type) throw Error("Missing source " + ref + ":" + path);
    return type;
}
