import catalog from "../data/search-aliases.json" with { type: "json" };
import { allPages, titleFor } from "../lib/content.mjs";
import { LAB_SECTIONS } from "../lib/lab.mjs";
import { memberAnchor, memberSignature } from "../lib/members.mjs";
import { demosForTrack } from "../lib/motion.mjs";

function pageAliases({ path, prefix, next }) {
    const key = path.slice(prefix.length);
    const aliases = catalog.pages[path] ?? catalog.pages[key];
    const additions = next && catalog.nextAdditions[key];
    if (!additions) return aliases;
    const { before = [], after = [] } = additions;
    return [...before, ...aliases, ...after];
}

function entries(page) {
    const { kind, title, path, prefix, group, terms, description, members, next } = page;
    const version = kind === "donate" ? "shared" : next ? "next" : "stable";
    if (!kind) {
        return demosForTrack(next).map((demo) => ({
            version,
            path: prefix + "#demo-" + demo.id,
            kind: "Demo",
            title: demo.label,
            group: demo.id === "stretch" ? "Native Android 12+ overscroll" : demo.title,
            aliases: [...(catalog.demos[demo.id] || []), ...catalog.allDemos],
            terms:
                "Android scrolling download animated GIF video motion " +
                demo.title +
                " " +
                demo.description,
        }));
    }
    const entry = {
        version,
        path,
        kind: titleFor(kind),
        title,
        group,
        aliases: pageAliases(page),
        // Body terms preserve the active track on a single-word search.
        terms: [!members && terms, description, catalog.extraTerms[path]].filter(Boolean).join(" "),
    };
    if (kind === "demos") {
        const sectionEntries = LAB_SECTIONS.filter((section) => next || !section.previewOnly).map(
            (section) => ({
                version,
                path: path + "#" + section.id,
                kind: "Lab",
                title: section.title,
                group: section.group,
                aliases: section.aliases,
                terms: section.terms,
            }),
        );
        return [entry, ...sectionEntries];
    }
    const sections = catalog.sections[path];
    if (sections) {
        const headings = sections.map(({ id, aliases, terms }) => {
            const heading = page.outline.find((heading) => heading.id === id);
            if (!heading) throw new Error("Unknown search heading " + path + "#" + id);
            return {
                version,
                path: path + "#" + id,
                kind: entry.kind,
                title: heading.name,
                group: title,
                aliases,
                terms,
            };
        });
        return [entry, ...headings];
    }
    if (!members) return [entry];
    return [
        entry,
        ...members.map((member) => {
            const anchor = memberAnchor(member);
            const target = path + "#" + anchor;
            return {
                version,
                path: target,
                kind: "Member",
                title: memberSignature(member),
                group: title,
                aliases: catalog.members[target.slice(prefix.length)],
                terms: page.methodDescriptions[member],
            };
        }),
        ...Object.entries(page.attributes || {}).map(([name, attribute]) => ({
            version,
            path: path + "#attr-" + name,
            kind: "XML",
            title: name,
            aliases: [
                "app:" + name,
                name.slice("parchment_".length),
                ...Object.keys(attribute.values).filter((value) => /[a-z][A-Z]/.test(value)),
            ],
            group: title,
            terms: [
                "XML",
                attribute.format,
                attribute.description,
                ...(page.attributeConsumers?.[name] || attribute.styleables),
                ...Object.keys(attribute.values),
            ].join(" "),
        })),
    ];
}

export function GET() {
    return Response.json(allPages().flatMap(entries));
}
