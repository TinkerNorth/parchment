"""Build the two-channel API reference from local AARs and matching Java sources.

See reference.md for artifact names, the public API selection policy and refresh steps.
"""
import argparse
from functools import lru_cache
import io
import json
import re
import subprocess
import tempfile
from pathlib import Path
from zipfile import ZipFile
from xml.etree import ElementTree

from reference_catalog import (
    ADPF,
    BRIDGE,
    CATALOG,
    INHERITED_STYLEABLES,
    NEXT_XML_CONTRACTS,
    XML_CONTRACTS,
)


WEBSITE = Path(__file__).resolve().parents[1]
SITE = WEBSITE
VERSIONS = json.loads((WEBSITE / "versions.json").read_text(encoding="utf-8"))
STABLE = VERSIONS["stable"]["version"]
STABLE_COMMIT = VERSIONS["stable"]["commit"]
NEXT = VERSIONS["next"]["commit"]
OUTPUT = WEBSITE / "src" / "data" / "api.json"
BLOB = "https://github.com/TinkerNorth/parchment/blob"
ARTIFACT_GROUP = VERSIONS["artifacts"]["group"]
MODULES = (
    ("library", VERSIONS["artifacts"]["core"]),
    ("recyclerview", VERSIONS["artifacts"]["bridge"]),
    ("adpf", VERSIONS["artifacts"]["adpf"]),
)
NEXT_ONLY_MODULES = ()
CLASS = re.compile(r"^public .*?\b(?:class|interface) ([^<\s]+)([^\n]*)", re.MULTILINE)
MEMBER = re.compile(
    r"^  ((?:public|protected) [^\n]+;)\n    descriptor: [^\n]+\n    flags: ([^\n]+)", re.MULTILINE
)
PARCHMENT_TYPE = re.compile(r"\bmobi\.parchment\.(?:[\w$]+\.)*[\w$]+")


def title(declaration):
    """Use simple names, including Java's dotted notation for nested types."""
    short = re.sub(r"\b(?:[a-z][A-Za-z0-9_]*\.)+(?=[A-Z])", "", declaration)
    return short.replace("$", ".").rstrip(";")


def strip_generics(text):
    """Remove balanced generic angle-bracket clauses so only raw supertype names remain."""
    out = []
    depth = 0
    for ch in text:
        if ch == "<":
            depth += 1
        elif ch == ">":
            depth = max(0, depth - 1)
        elif depth == 0:
            out.append(ch)
    return "".join(out)


def extract_supertypes(name, clause):
    """Return ordered unique direct Parchment supertypes from a javap class/interface header."""
    raw = strip_generics(clause)
    seen = []
    for target in PARCHMENT_TYPE.findall(raw):
        if target != name and target not in seen:
            seen.append(target)
    return seen


def declarations(output, references=None, supertypes=None):
    """Read javap declarations, supertypes, and JVM flags together, preserving overloads."""
    classes = {}
    for block in re.split(r"^Classfile ", output, flags=re.MULTILINE)[1:]:
        match = CLASS.search(block)
        if not match:
            raise ValueError("Expected a public class or interface in " + block.splitlines()[0])
        name = match[1]
        direct_supertypes = extract_supertypes(name, match[2])
        if supertypes is not None:
            supertypes[name] = direct_supertypes
        constructor = name.split(".")[-1].split("$")[-1]
        methods = []
        for declaration, flags in MEMBER.findall(block):
            if "ACC_SYNTHETIC" in flags or "ACC_BRIDGE" in flags:
                continue
            signature = title(declaration.replace(name + "(", constructor + "("))
            methods.append(signature)
            if references is not None:
                types = set(PARCHMENT_TYPE.findall(declaration))
                references[name, signature] = types - {name}
        if not methods and not direct_supertypes:
            raise ValueError(f"No public or protected declarations found for {name}. Verify the JDK version.")
        classes[name] = methods
    if not classes:
        raise ValueError("No class headers found in javap output. Verify the JDK version.")
    return classes


def short_name(qualified):
    return qualified.rsplit(".", 1)[1].replace("$", ".")


def inspect_aar(aar, module, references, supertypes, *, include_preview=True):
    with ZipFile(aar) as archive:
        classes = archive.read("classes.jar")
    with ZipFile(io.BytesIO(classes)) as binaries:
        candidates = [
            name[:-6].replace("/", ".") for name in binaries.namelist()
            if name.startswith("mobi/parchment/") and name.endswith(".class")
        ]
    wanted = sorted(
        name
        for name in candidates
        if (spec := CATALOG.get(short_name(name))) is not None and (include_preview or spec.stable)
    )
    if not wanted:
        raise ValueError(f"Missing Parchment classes in {aar}")
    for name in wanted:
        group = CATALOG[short_name(name)].group
        expected_module = "recyclerview" if group == BRIDGE else "adpf" if group == ADPF else "library"
        if module != expected_module:
            raise ValueError(f"Unexpected module for {name} in {aar}")
    with tempfile.TemporaryDirectory() as scratch:
        jar = Path(scratch) / "classes.jar"
        jar.write_bytes(classes)
        result = subprocess.run(
            ["javap", "-J-Duser.language=en", "-classpath", str(jar), "-protected", "-verbose", *wanted],
            check=True, capture_output=True, text=True, encoding="utf-8",
        )
    entries = declarations(result.stdout, references, supertypes)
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
    contracts = {**spec.contracts, **spec.next_contracts} if revision == NEXT else spec.contracts
    members = []
    docs = {}
    for signature in fields:
        prefix, separator, args = signature.partition("(")
        member = prefix.split()[-1]
        exact = member + separator + args
        if signature.startswith("protected "):
            key = signature
        else:
            key = exact if exact in contracts else member
        if key not in contracts:
            continue
        if signature in members:
            raise ValueError(f"Ambiguous short signature in {label}: {signature}")
        used.add((label, key))
        members.append(signature)
        contract = contracts[key]
        if contract:
            docs[signature] = contract
    if not members and contracts:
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


@lru_cache(maxsize=None)
def pinned_file(revision, path):
    commit = STABLE_COMMIT if revision == STABLE else revision
    return subprocess.check_output(["git", "show", f"{commit}:{path}"], cwd=SITE)


def verify_pinned(text, revision, path):
    if text != pinned_file(revision, path):
        raise ValueError(f"Source differs from {revision}: {path}")
    return text


def infer_xml_format(attr):
    if "format" in attr.attrib:
        return attr.attrib["format"]
    tags = {child.tag for child in attr}
    if tags == {"flag"}:
        return "flags"
    if tags == {"enum"}:
        return "enum"
    raise ValueError(f"Cannot infer XML attribute format for {attr.attrib['name']}: {sorted(tags)}")


def xml_attributes(raw):
    declarations = {}
    styleables = {}
    for group in ElementTree.fromstring(raw).findall("declare-styleable"):
        for attr in group.findall("attr"):
            name = attr.attrib["name"]
            if not name.startswith("parchment_"):
                continue
            owner = group.attrib["name"]
            styleables.setdefault(name, []).append(owner)
            if "format" not in attr.attrib and not len(attr):
                continue
            if name in declarations:
                raise ValueError(f"Duplicate attribute definition: {name}")
            declarations[name] = {
                "owner": owner,
                "format": infer_xml_format(attr),
                "values": {option.attrib["name"]: option.attrib["value"] for option in attr},
            }
    if declarations.keys() != styleables.keys():
        raise ValueError("Missing XML attribute declaration")
    for name, owners in styleables.items():
        declarations[name]["styleables"] = sorted(owners)
    return declarations


def verify_xml(aar, revision):
    with ZipFile(aar) as archive:
        packaged = xml_attributes(archive.read("res/values/values.xml"))
        symbols = set(re.findall(r"^int attr (parchment_\w+) ", archive.read("R.txt").decode(), re.M))
    source = xml_attributes(pinned_file(revision, "library/src/main/res/values/attrs.xml"))
    if packaged != source or symbols != source.keys():
        raise ValueError(f"Packaged XML attributes differ from {revision}")
    if revision == NEXT and (
        symbols != {"parchment_" + name for name in XML_CONTRACTS}
        or not set(NEXT_XML_CONTRACTS) <= set(XML_CONTRACTS)
    ):
        raise ValueError(f"Update XML contracts for {revision}")
    return packaged


def connect_types(entries, qualified, references, supertypes=None):
    known = set(qualified.values())
    for label, entry in entries.items():
        related = {}
        for member in entry["members"]:
            targets = references[qualified[label], member]
            missing = targets - known
            if missing:
                raise ValueError(f"Undocumented types in {label}.{member}: {sorted(missing)}")
            if targets:
                related[member] = sorted(map(short_name, targets))
        if related:
            entry["memberTypes"] = related
        if supertypes is not None:
            parents = [
                short_name(parent)
                for parent in supertypes.get(qualified[label], ())
                if parent in known
            ]
            if parents:
                entry["supertypes"] = parents
            elif not entry["members"]:
                raise ValueError(f"No selected members or cataloged supertypes for {label}")


def attach_xml_attributes(entries, attributes, *, revision=None):
    for name, attr in sorted(attributes.items()):
        key = name.removeprefix("parchment_")
        contract = (NEXT_XML_CONTRACTS.get(key) if revision == NEXT else None) or XML_CONTRACTS[key]
        owner_name = attr["owner"]
        owner = entries[owner_name]
        owner.setdefault("attributes", {})[name] = {**attr, "description": contract}
        for consumer in attr["styleables"]:
            if consumer == owner_name:
                continue
            if consumer not in entries:
                raise ValueError(f"Undocumented styleable consumer {consumer} for {name}")
            entries[consumer].setdefault("sharedAttributes", {})[name] = owner_name
    for consumer, parents in INHERITED_STYLEABLES.items():
        if consumer not in entries:
            continue
        shared = {}
        for parent in parents:
            if parent not in entries:
                continue
            for name in entries[parent].get("attributes", {}):
                if name not in entries[consumer].get("attributes", {}):
                    shared[name] = parent
        if shared:
            combined = {**entries[consumer].get("sharedAttributes", {}), **shared}
            entries[consumer]["sharedAttributes"] = dict(sorted(combined.items()))


def catalog(args, revision):
    entries = {}
    qualified = {}
    references = {}
    supertypes = {}
    used = set()
    attributes = {}
    next_aars = {
        "library": args.next_core,
        "recyclerview": args.next_bridge,
        "adpf": args.next_adpf,
    }
    modules = MODULES if revision == STABLE else (*MODULES, *NEXT_ONLY_MODULES)
    for module, artifact in modules:
        if revision == STABLE:
            root = args.stable / f"{artifact}-{revision}"
            aar = Path(f"{root}.aar")
            with ZipFile(f"{root}-sources.jar") as sources:
                records = inspect_aar(aar, module, references, supertypes, include_preview=False)

                def read_java(path):
                    return verify_pinned(sources.read(path), revision, module + "/src/main/java/" + path)

                links = {name: verified_source(name, module, revision, read_java) for name in records}
        else:
            aar = next_aars[module]
            records = inspect_aar(aar, module, references, supertypes, include_preview=True)

            def read_java(path):
                filename = module + "/src/main/java/" + path
                return verify_pinned((args.next_source / filename).read_bytes(), revision, filename)

            links = {name: verified_source(name, module, revision, read_java) for name in records}
        if module == "library":
            attributes = verify_xml(aar, revision)
        for name, fields in records.items():
            label = short_name(name)
            if label in entries:
                raise ValueError(f"Duplicate reference title {label}")
            qualified[label] = name
            entries[label] = card(name, fields, links[name], revision, used)
    connect_types(entries, qualified, references, supertypes)
    attach_xml_attributes(entries, attributes, revision=revision)
    expected = {label for label, spec in CATALOG.items() if revision == NEXT or spec.stable}
    if expected != entries.keys():
        mismatch = sorted(expected ^ entries.keys())
        raise ValueError(f"Check artifact versions. Unexpected class set at {revision}: {mismatch}")
    if revision == NEXT:
        selectors = {
            (name, key)
            for name, spec in CATALOG.items()
            for key in (*spec.contracts, *spec.next_contracts)
        }
        if selectors - used:
            raise ValueError(f"Stale member contracts: {sorted(selectors - used)}")
    return [entries[key] for key in CATALOG if key in entries]


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--stable", required=True, type=Path, help="Directory of release AARs and sources JARs")
    parser.add_argument("--next-core", required=True, type=Path, help="Core release AAR from the pinned commit")
    parser.add_argument("--next-bridge", required=True, type=Path, help="Bridge release AAR from the pinned commit")
    parser.add_argument("--next-adpf", required=True, type=Path, help="Optional ADPF companion release AAR from the pinned commit")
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
