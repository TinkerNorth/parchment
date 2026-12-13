export function memberSignature(declaration) {
    return declaration.match(/[\w$]+(?:\([^)]*\))?$/)[0];
}

export function memberAnchor(declaration) {
    const signature = memberSignature(declaration);
    const kind = signature.includes("(") ? "member-" : "field-";
    return (
        kind +
        signature
            .replace(/\[\]|\.\.\./g, "-array")
            .replace(/[^\w$]+/g, "-")
            .replace(/-$/, "")
    );
}

export function legacyMemberId(aliases, declaration) {
    const index = aliases.indexOf(memberAnchor(declaration));
    return index < 0 ? undefined : "member-" + index;
}
