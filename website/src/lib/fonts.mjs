import assets from "../../.astro/assets.json";
import { to } from "./paths.mjs";

export const fontStyles = [
    `@font-face{font-family:Inter;src:url("${to("assets/" + assets.fonts.inter_regular.file)}") format("woff2");font-display:swap}`,
    `@font-face{font-family:Inter;src:url("${to("assets/" + assets.fonts.inter_semibold.file)}") format("woff2");font-display:swap;font-weight:600 900}`,
    `@font-face{font-family:Mono;src:url("${to("assets/" + assets.fonts.roboto_mono_semibold.file)}") format("woff2");font-display:swap}`,
].join("");
