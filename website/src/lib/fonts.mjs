import assets from "../../.astro/assets.json" with { type: "json" };
import { to } from "./paths.mjs";

const interRegular = to("assets/" + assets.fonts.inter_regular.file);
const interSemibold = to("assets/" + assets.fonts.inter_semibold.file);
const robotoMono = to("assets/" + assets.fonts.roboto_mono_semibold.file);

export const fontStyles = [
    `@font-face{font-family:Inter;src:url("${interRegular}") format("woff2");font-display:optional}`,
    `@font-face{font-family:Inter;src:url("${interSemibold}") format("woff2");font-display:optional;font-weight:600 900}`,
    `@font-face{font-family:Mono;src:url("${robotoMono}") format("woff2");font-display:optional}`,
    `@font-face{font-family:"Inter Fallback";src:local("Arial"),local("Liberation Sans"),local("Roboto"),local("Helvetica Neue");font-weight:400;size-adjust:106.46%;ascent-override:91.00%;descent-override:22.66%;line-gap-override:0%}`,
    `@font-face{font-family:"Inter Fallback";src:local("Arial Bold"),local("Liberation Sans Bold"),local("Roboto Bold"),local("Helvetica Neue Bold");font-weight:600 900;size-adjust:100.95%;ascent-override:95.96%;descent-override:23.89%;line-gap-override:0%}`,
    `@font-face{font-family:"Inter Fallback DejaVu";src:local("DejaVu Sans");font-weight:400;size-adjust:93.6%;ascent-override:103.5%;descent-override:25.8%;line-gap-override:0%}`,
    `@font-face{font-family:"Inter Fallback DejaVu";src:local("DejaVu Sans Bold");font-weight:600 900;size-adjust:87.6%;ascent-override:110.6%;descent-override:27.5%;line-gap-override:0%}`,
    `@font-face{font-family:"Mono Fallback";src:local("Liberation Mono"),local("Courier New"),local("DejaVu Sans Mono");size-adjust:100%;ascent-override:104.79%;descent-override:27.10%;line-gap-override:0%}`,
].join("");
