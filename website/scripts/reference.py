"""Build the two-channel API reference from local AARs and matching Java sources.

See reference.md for artifact names, the public API selection policy and refresh steps.
"""
import argparse
import io
import json
import re
import subprocess
import tempfile
from pathlib import Path
from zipfile import ZipFile

from reference_catalog import BRIDGE, CATALOG


WEBSITE = Path(__file__).resolve().parents[1]
VERSIONS = json.loads((WEBSITE / "versions.json").read_text(encoding="utf-8"))
STABLE = VERSIONS["stable"]["version"]
NEXT = VERSIONS["next"]["commit"]
OUTPUT = WEBSITE / "src" / "data" / "api.json"
BLOB = "https://github.com/TinkerNorth/parchment/blob"
MODULES = (
    ("library", VERSIONS["artifacts"]["core"]),
    ("recyclerview", VERSIONS["artifacts"]["bridge"]),
)
CLASS = re.compile(r"^public .*?\b(?:class|interface) ([^<\s]+)", re.MULTILINE)
MEMBER = re.compile(
    r"^  ((?:public|protected) [^\n]+;)\n    descriptor: [^\n]+\n    flags: ([^\n]+)", re.MULTILINE
)


def title(declaration):
    """Use simple names, including Java's dotted notation for nested types."""
    short = re.sub(r"\b(?:[a-z][A-Za-z0-9_]*\.)+(?=[A-Z])", "", declaration)
    return short.replace("$", ".").rstrip(";")


def declarations(output):
    """Read javap declarations and their JVM flags together, preserving overloads."""
    classes = {}
    for block in re.split(r"^Classfile ", output, flags=re.MULTILINE)[1:]:
        match = CLASS.search(block)
        if not match:
            raise ValueError("Expected a public class or interface in " + block.splitlines()[0])
        name = match[1]
        constructor = name.split(".")[-1].split("$")[-1]
        methods = []
        for declaration, flags in MEMBER.findall(block):
            if "ACC_SYNTHETIC" in flags or "ACC_BRIDGE" in flags:
                continue
            methods.append(title(declaration.replace(name + "(", constructor + "(")))
        if not methods:
            raise ValueError(f"No public or protected declarations found for {name}. Verify the JDK version.")
        classes[name] = methods
    if not classes:
        raise ValueError("No class headers found in javap output. Verify the JDK version.")
    return classes


def short_name(qualified):
    return qualified.rsplit(".", 1)[1].replace("$", ".")


def inspect_aar(aar, module):
    with ZipFile(aar) as archive:
        classes = archive.read("classes.jar")
    with ZipFile(io.BytesIO(classes)) as binaries:
        candidates = [
            name[:-6].replace("/", ".") for name in binaries.namelist()
            if name.startswith("mobi/parchment/") and name.endswith(".class")
        ]
    wanted = sorted(name for name in candidates if short_name(name) in CATALOG)
    if not wanted:
        raise ValueError(f"Missing Parchment classes in {aar}")
    for name in wanted:
        if (CATALOG[short_name(name)].group == BRIDGE) != (module == "recyclerview"):
            raise ValueError(f"Unexpected module for {name} in {aar}")
    with tempfile.TemporaryDirectory() as scratch:
        jar = Path(scratch) / "classes.jar"
        jar.write_bytes(classes)
        result = subprocess.run(
            ["javap", "-J-Duser.language=en", "-classpath", str(jar), "-protected", "-verbose", *wanted],
            check=True, capture_output=True, text=True, encoding="utf-8",
        )
    entries = declarations(result.stdout)
    if set(wanted) != entries.keys():
        raise ValueError(f"Unexpected javap output for {aar}")
    return entries


def verified_source(name, module, revision, read_source):
    package, classname = name.rsplit(".", 1)
    path = package.replace(".", "/") + "/" + classname.split("$")[0] + ".java"
    text = read_source(path).decode("utf-8")
    if f"package {package};" not in text:
        raise ValueError(f"Source package mismatch for {name}")
    for part in classname.split("$"):
        if not re.search(r"\b(?:interface|class|enum)\s+" + re.escape(part) + r"\b", text):
            raise ValueError(f"Missing declaration for {part} in {path}")
    return f"{BLOB}/{revision}/{module}/src/main/java/{path}"


def card(name, fields, source, revision, used):
    label = short_name(name)
    spec = CATALOG[label]
    members = []
    docs = {}
    for signature in fields:
        prefix, separator, args = signature.partition("(")
        member = prefix.split()[-1]
        exact = member + separator + args
        if signature.startswith("protected "):
            key = signature
        else:
            key = exact if exact in spec.contracts else member
        if key not in spec.contracts:
            continue
        if signature in members:
            raise ValueError(f"Ambiguous short signature in {label}: {signature}")
        used.add((label, key))
        members.append(signature)
        contract = spec.contracts[key]
        if contract:
            docs[signature] = contract
    if not members:
        raise ValueError(f"No selected members for {label} at {revision}")
    return {
        "name": label,
        "group": spec.group,
        "package": name.rsplit(".", 1)[0],
        "blurb": spec.next_blurb if revision == NEXT and spec.next_blurb else spec.blurb,
        "source": source,
        "members": members,
        "methodDescriptions": docs,
    }


def catalog(args, revision):
    entries = {}
    used = set()
    for module, artifact in MODULES:
        if revision == STABLE:
            root = args.stable / f"{artifact}-{revision}"
            aar = Path(f"{root}.aar")
            with ZipFile(f"{root}-sources.jar") as sources:
                records = inspect_aar(aar, module)
                links = {name: verified_source(name, module, revision, sources.read) for name in records}
        else:
            aar = args.next_core if module == "library" else args.next_bridge
            java = args.next_source / module / "src" / "main" / "java"
            records = inspect_aar(aar, module)

            def read_java(path):
                return (java / path).read_bytes()

            links = {name: verified_source(name, module, revision, read_java) for name in records}
        for name, fields in records.items():
            label = short_name(name)
            if label in entries:
                raise ValueError(f"Duplicate reference title {label}")
            entries[label] = card(name, fields, links[name], revision, used)
    expected = {label for label, spec in CATALOG.items() if revision == NEXT or spec.stable}
    if expected != entries.keys():
        mismatch = sorted(expected ^ entries.keys())
        raise ValueError(f"Check artifact versions. Unexpected class set at {revision}: {mismatch}")
    if revision == NEXT:
        selectors = {(name, key) for name, spec in CATALOG.items() for key in spec.contracts}
        if selectors - used:
            raise ValueError(f"Stale member contracts: {sorted(selectors - used)}")
    return [entries[key] for key in CATALOG if key in entries]


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--stable", required=True, type=Path, help="Directory of release AARs and sources JARs")
    parser.add_argument("--next-core", required=True, type=Path, help="Core release AAR from the pinned commit")
    parser.add_argument("--next-bridge", required=True, type=Path, help="Bridge release AAR from the pinned commit")
    parser.add_argument("--next-source", required=True, type=Path, help="Pinned repository checkout")
    parser.add_argument("--output", type=Path, default=OUTPUT)
    parser.add_argument("--check", action="store_true", help="Compare the existing JSON without writing")
    args = parser.parse_args()
    data = {"stable": catalog(args, STABLE), "next": catalog(args, NEXT)}
    rendered = json.dumps(data, ensure_ascii=False, indent=4) + "\n"
    if args.check:
        if args.output.read_text(encoding="utf-8") != rendered:
            raise SystemExit(f"API data is stale. Refresh {args.output}.")
    else:
        args.output.write_text(rendered, encoding="utf-8")
    for key, entries in data.items():
        count = sum(len(entry["members"]) for entry in entries)
        print(f"{key}: {len(entries)} types, {count} declarations")


if __name__ == "__main__":
    main()
