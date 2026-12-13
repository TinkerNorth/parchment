function normalize(value) {
    return value
        .toLowerCase()
        .replace(/[^a-z0-9]+/g, " ")
        .trim();
}

export function words(value) {
    const expanded = value
        .replace(/([A-Za-z0-9][a-z0-9])(?=[A-Z])/g, "$1 ")
        .replace(/([A-Z])(?=[A-Z][a-z])/g, "$1 ");
    return [
        ...new Set(
            normalize(value + " " + expanded)
                .split(" ")
                .filter(Boolean),
        ),
    ];
}

export function createSearchIndex(entries) {
    return entries.map((entry) => {
        const { title, group = "", aliases = [], terms = "", kind } = entry;
        const member = kind === "Member";
        const name = title.split("(")[0];
        const owner = group.split(".").at(-1);
        const constructor = member && name === owner;
        const names = member && !constructor ? [name, group + "." + name] : [];
        const titles = !member
            ? [title]
            : constructor
              ? title === name + "()"
                  ? [group + "()"]
                  : [title, group + title.slice(name.length)]
              : [title, group + "." + title, ...names];
        return {
            entry,
            titles: titles.map(normalize),
            aliases: aliases.map(normalize),
            labels: words([...titles, ...aliases].join(" ")),
            body: words(group + " " + terms),
        };
    });
}

function score(record, term, tokens) {
    if (record.aliases.includes(term)) return 5;
    if (record.titles.includes(term)) return 4;
    const matches = (list, token) => list.some((word) => word.startsWith(token));
    const remaining = tokens.filter((token) => !matches(record.labels, token));
    if (!remaining.length) return 3;
    if (!remaining.every((token) => matches(record.body, token))) return 0;
    return remaining.length < tokens.length ? 2 : 1;
}

export function searchGroups(index, query, current) {
    const term = normalize(query);
    const tokens = term ? term.split(" ") : [];
    const suggestions = !query.trim();
    const groups = [];
    for (const version of ["shared", "stable", "next"]) {
        if (suggestions && version !== current) continue;
        const hits = [];
        for (const record of index) {
            const { entry } = record;
            if (entry.version !== version) continue;
            const rank = suggestions
                ? Number(/guides\/(start|grid|bridge|adaptive|adapters)\/$/.test(entry.path))
                : term && score(record, term, tokens);
            if (rank) hits.push({ entry, rank });
        }
        if (hits.length) {
            hits.sort((a, b) => b.rank - a.rank);
            groups.push({ version, rank: hits[0].rank, items: hits.map((hit) => hit.entry) });
        }
    }
    const priority = (group) =>
        group.version === current ? 0 : group.version === "shared" ? 1 : 2;
    return groups.sort((a, b) => b.rank - a.rank || priority(a) - priority(b));
}
