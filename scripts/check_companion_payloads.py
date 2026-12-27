"""Check the contents of the two private Kotlin release AARs."""

import io
from pathlib import Path
import re
import xml.etree.ElementTree as ET
from zipfile import BadZipFile

from check_aar_extras import (
    _wildcard_to_regex,
    extract_jar_class_methods,
    parse_hrf_profile,
    verify_profile_rules_against_bytecode,
)
from check_maven_archives import _open_verified_zip, _parse_classfile


ROOT = Path(__file__).resolve().parents[1]
ANDROID = "{http://schemas.android.com/apk/res/android}"
AAR_METADATA = "META-INF/com/android/build/gradle/aar-metadata.properties"
OPTIONAL_AAR_ENTRIES = frozenset({"proguard.txt", "baseline-prof.txt", "startup-prof.txt", "lint.jar"})
ISSUE_REGISTRY_SERVICE = "META-INF/services/com.android.tools.lint.client.api.IssueRegistry"
FORBIDDEN_LINT_PREFIXES = (
    "kotlin/",
    "kotlinx/",
    "com/android/tools/lint/",
    "org/jetbrains/uast/",
    "com/intellij/",
)
_FQCN_RE = re.compile(r"^[A-Za-z_$][A-Za-z0-9_$]*(?:\.[A-Za-z_$][A-Za-z0-9_$]*)*$")
SETTINGS = {
    "compose": ("mobi.parchment.compose.library", "24", 1),
    "coroutines": ("mobi.parchment.coroutines", "21", 0),
}
HOST_LAYOUTS = {
    "ParchmentShelf": "compose_shelf",
    "ParchmentList": "parchment_compose_list",
    "ParchmentGrid": "parchment_compose_grid",
    "ParchmentPatternGrid": "parchment_compose_pattern_grid",
    "ParchmentMasonryGrid": None,
    "ParchmentJustifiedGrid": None,
    "ParchmentCarousel": None,
    "ParchmentParallax": "parchment_compose_pair",
}


def verify_entries(archive, expected, optional=()):
    allowed = set(expected) | set(optional)
    files = set()
    for item in archive.infolist():
        if item.is_dir() and not item.file_size and any(name.startswith(item.filename) for name in allowed):
            continue
        files.add(item.filename)
    missing = set(expected) - files
    unexpected = files - allowed
    if missing or unexpected:
        raise ValueError(f"Unexpected or missing files in {archive.filename}: {sorted(missing | unexpected)}")
    return files & set(optional)


def verify_manifest(data, module, package, minimum):
    root = ET.fromstring(data)
    if root.tag != "manifest" or root.attrib != {"package": package}:
        raise ValueError(f"Unexpected {module} manifest attributes")
    if len(root) != 1 or root[0].tag != "uses-sdk" or len(root[0]):
        raise ValueError(f"Unexpected {module} manifest contents")
    if any(text.strip() for text in root.itertext()):
        raise ValueError(f"Unexpected {module} manifest text")
    if root[0].attrib != {ANDROID + "minSdkVersion": minimum}:
        raise ValueError(f"Unexpected {module} SDK requirements")


def verify_classes(data, module):
    inventory = ROOT / "checks/consumers" / f"{module}-classes.txt"
    classes = inventory.read_text(encoding="utf-8").splitlines()
    metadata = f"META-INF/parchment-{module}.kotlin_module"
    stream = io.BytesIO(data)
    stream.name = f"parchment-{module}.aar!/classes.jar"
    with _open_verified_zip(stream) as jar:
        verify_entries(jar, {*classes, metadata})
        if not jar.read(metadata):
            raise ValueError(f"Empty Kotlin metadata for {module}")
        for name in classes:
            owner, _, _ = _parse_classfile(jar.read(name))
            if f"{owner}.class" != name:
                raise ValueError(f"Wrong class in {name}: {owner}")
    return frozenset(name.removesuffix(".class") for name in classes if name.endswith(".class"))


def verify_proguard(data, module):
    if b"\x00" in data:
        raise ValueError(f"{module} proguard.txt contains NUL bytes")
    try:
        text = data.decode("utf-8")
    except UnicodeDecodeError as error:
        raise ValueError(f"{module} proguard.txt is not valid UTF-8") from error
    directives = [
        line.strip()
        for line in text.splitlines()
        if line.strip() and not line.strip().startswith("#")
    ]
    if not directives:
        raise ValueError(f"{module} proguard.txt contains no active ProGuard/R8 rules")
    if not directives[0].startswith("-"):
        raise ValueError(f"{module} proguard.txt does not start with a ProGuard option: {directives[0]!r}")
    checkout_rules = ROOT / module / "consumer-rules.pro"
    if checkout_rules.is_file() and data != checkout_rules.read_bytes():
        raise ValueError(f"Staged {module} consumer ProGuard rules differ from checkout")


def verify_profile(data, filename, module, known_classes, *, class_methods=None, classes_jar_bytes=None):
    try:
        text = data.decode("utf-8")
    except UnicodeDecodeError as error:
        raise ValueError(f"{module} {filename} is not valid UTF-8") from error
    rules = parse_hrf_profile(text, source_file=f"{module} {filename}")
    classes_label = f"parchment-{module}.aar!/classes.jar"
    if class_methods is None and classes_jar_bytes is not None:
        class_methods = extract_jar_class_methods(classes_jar_bytes, classes_label)
    if class_methods is not None:
        verify_profile_rules_against_bytecode(
            rules,
            class_methods,
            classes_label=classes_label,
        )
        return
    for rule in rules:
        if not rule.class_descriptor.startswith("Lmobi/parchment/"):
            raise ValueError(
                f"{rule.source_file}:{rule.line_number}: Profile rule targets disallowed package "
                f"{rule.class_descriptor!r}"
            )
        if rule.is_wildcard:
            pattern = _wildcard_to_regex(rule.internal_name)
            if not any(pattern.fullmatch(cls_name) for cls_name in known_classes):
                raise ValueError(
                    f"{rule.source_file}:{rule.line_number}: Wildcard rule "
                    f"{rule.class_descriptor!r} matched zero classes in {classes_label}"
                )
        elif rule.internal_name not in known_classes:
            raise ValueError(
                f"{rule.source_file}:{rule.line_number}: Stale profile rule references missing "
                f"class {rule.internal_name!r}"
            )


def verify_lint_jar(data, module):
    stream = io.BytesIO(data)
    stream.name = f"parchment-{module}.aar!/lint.jar"
    try:
        jar = _open_verified_zip(stream)
    except BadZipFile as error:
        raise ValueError(f"{module} lint.jar is not a valid ZIP archive") from error
    with jar:
        names = set(jar.namelist())
        if ISSUE_REGISTRY_SERVICE not in names:
            raise ValueError(f"{module} lint.jar is missing {ISSUE_REGISTRY_SERVICE}")
        try:
            service_text = jar.read(ISSUE_REGISTRY_SERVICE).decode("utf-8")
        except UnicodeDecodeError as error:
            raise ValueError(f"{module} lint.jar IssueRegistry service is not valid UTF-8") from error
        registries = [
            line.strip()
            for line in service_text.splitlines()
            if line.strip() and not line.strip().startswith("#")
        ]
        if not registries:
            raise ValueError(f"{module} lint.jar IssueRegistry service file is empty")
        for fqcn in registries:
            if not _FQCN_RE.fullmatch(fqcn):
                raise ValueError(f"{module} lint.jar declares invalid IssueRegistry class {fqcn!r}")
            class_entry = f"{fqcn.replace('.', '/')}.class"
            if class_entry not in names:
                raise ValueError(f"{module} lint.jar is missing declared IssueRegistry class {class_entry!r}")
        for entry in names:
            if any(entry.startswith(prefix) for prefix in FORBIDDEN_LINT_PREFIXES):
                raise ValueError(f"{module} lint.jar must not bundle shaded dependency {entry!r}")
            if entry.endswith(".class"):
                if not jar.read(entry).startswith(b"\xca\xfe\xba\xbe"):
                    raise ValueError(f"{module} lint.jar class entry {entry!r} lacks 0xCAFEBABE magic")


def verify_resources(archive, module, layouts):
    symbols = set()
    for name in layouts:
        source = ROOT / module / "src/main" / name
        data = archive.read(name)
        if data != source.read_bytes():
            raise ValueError(f"Staged layout differs from checkout: {name}")
        symbols.add(f"int layout {source.stem} 0x0")
        for element in ET.fromstring(data).iter():
            identifier = element.get(ANDROID + "id", "")
            if identifier.startswith("@+id/"):
                symbols.add(f"int id {identifier.removeprefix('@+id/')} 0x0")
    if sorted(archive.read("R.txt").decode().splitlines()) != sorted(symbols):
        raise ValueError(f"Unexpected {module} resource symbols")


def verify_payload(library, module):
    if module not in SETTINGS:
        raise ValueError(f"Unknown companion: {module}")
    layouts = {f"res/layout/{name}.xml" for name in HOST_LAYOUTS.values() if name and module == "compose"}
    with _open_verified_zip(library) as archive:
        required_entries = {"AndroidManifest.xml", "classes.jar", "R.txt", AAR_METADATA, *layouts}
        if (ROOT / module / "consumer-rules.pro").is_file():
            required_entries.add("proguard.txt")
        optional_present = verify_entries(
            archive,
            required_entries,
            optional=OPTIONAL_AAR_ENTRIES - required_entries,
        )
        package, minimum, minor = SETTINGS[module]
        verify_manifest(archive.read("AndroidManifest.xml"), module, package, minimum)
        expected = (
            "aarFormatVersion=1.0", "aarMetadataVersion=1.0", "minCompileSdk=37", f"minCompileMinorSdk={minor}",
            "minCompileSdkExtension=0", "minAndroidGradlePluginVersion=1.0.0", "coreLibraryDesugaringEnabled=false",
        )
        if sorted(archive.read(AAR_METADATA).decode().splitlines()) != sorted(expected):
            raise ValueError(f"Unexpected {module} AAR metadata")
        verify_resources(archive, module, layouts)
        classes_bytes = archive.read("classes.jar")
        known_classes = verify_classes(classes_bytes, module)
        if "proguard.txt" in required_entries or "proguard.txt" in optional_present:
            verify_proguard(archive.read("proguard.txt"), module)
        class_methods = (
            extract_jar_class_methods(classes_bytes, f"parchment-{module}.aar!/classes.jar")
            if any(name in optional_present for name in ("baseline-prof.txt", "startup-prof.txt"))
            else None
        )
        for profile_name in ("baseline-prof.txt", "startup-prof.txt"):
            if profile_name in optional_present:
                verify_profile(
                    archive.read(profile_name),
                    profile_name,
                    module,
                    known_classes,
                    class_methods=class_methods,
                )
        if "lint.jar" in optional_present:
            verify_lint_jar(archive.read("lint.jar"), module)
