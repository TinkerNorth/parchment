import { fileURLToPath } from "node:url";
import { checkWorkingTree } from "../src/lib/guides.mjs";

const root = fileURLToPath(new URL("../../", import.meta.url));
const summary = checkWorkingTree(root);
console.log(
    `Working-tree guide drift check passed (${summary.usageHeadings} usage headings, ${summary.docs} linked docs, ${summary.tutorials} setup tutorials).`,
);
