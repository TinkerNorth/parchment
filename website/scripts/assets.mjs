import { copyFileSync, mkdirSync } from "node:fs";
import { fileURLToPath } from "node:url";
const assets = fileURLToPath(new URL("../public/assets/", import.meta.url));
const app = fileURLToPath(new URL("../../sample/src/main/", import.meta.url));
mkdirSync(assets, { recursive: true });
for (const name of ["arch", "light", "pool", "spruce", "stacks", "wharf"])
    copyFileSync(app + "res/drawable-nodpi/atlas_" + name + ".webp", assets + name + ".webp");
for (const name of ["inter_regular", "inter_semibold", "roboto_mono_semibold"])
    copyFileSync(app + "res/font/" + name + ".ttf", assets + name + ".ttf");
for (const name of ["Inter-OFL.txt", "RobotoMono-OFL.txt"])
    copyFileSync(app + "assets/licenses/" + name, assets + name);
copyFileSync("../LICENSE", assets + "Parchment-LICENSE.txt");
