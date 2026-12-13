export function memberSignature(declaration) {
    return declaration.match(/[\w$]+(?:\([^)]*\))?$/)[0];
}

export function memberAnchor(declaration) {
    return (
        "member-" +
        memberSignature(declaration)
            .replace(/\[\]|\.\.\./g, "-array")
            .replace(/[^\w$]+/g, "-")
            .replace(/-$/, "")
    );
}
