"""Check the contents of the two private Kotlin release AARs."""

import io
from pathlib import Path
import re
import xml.etree.ElementTree as ET
from zipfile import BadZipFile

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
_HRF_LINE_RE = re.compile(r"^(?P<flags>[A-Za-z]*)(?P<class_desc>L[^;\s]+;)(?:->(?P<member>.+))?$")
_CLASS_INTERNAL_RE = re.compile(r"^[A-Za-z0-9_$*-]+(?:/[A-Za-z0-9_$*-]+)*$")
_METHOD_NAME_RE = re.compile(r"^(?:<init>|<clinit>|\*{1,2}|[A-Za-z0-9_$*-]+)$")
_FQCN_RE = re.compile(r"^[A-Za-z_$][A-Za-z0-9_$]*(?:\.[A-Za-z_$][A-Za-z0-9_$]*)*$")
_PRIMITIVE_TYPES = frozenset(("Z", "B", "C", "S", "I", "J", "F", "D"))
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


def _consume_hrf_type(text, pos, *, allow_void):
    if pos >= len(text):
        raise ValueError("Truncated HRF type descriptor")
    if text.startswith("**", pos):
        return pos + 2
    ch = text[pos]
    if ch == "*" or ch in _PRIMITIVE_TYPES or (allow_void and ch == "V"):
        return pos + 1
    if ch == "[":
        return _consume_hrf_type(text, pos + 1, allow_void=False)
    if ch == "L":
        semi = text.find(";", pos + 1)
        if semi == -1:
            raise ValueError(f"Unterminated HRF object descriptor in {text!r}")
        internal = text[pos + 1 : semi]
        if not internal or "." in internal or not _CLASS_INTERNAL_RE.fullmatch(internal):
            raise ValueError(f"Malformed HRF object descriptor L{internal};")
        return semi + 1
    raise ValueError(f"Unexpected HRF type character {ch!r} in {text!r}")


def _validate_hrf_member(member):
    paren_open = member.find("(")
    if paren_open <= 0:
        raise ValueError(f"Malformed HRF method rule {member!r}")
    method_name = member[:paren_open]
    if not _METHOD_NAME_RE.fullmatch(method_name):
        raise ValueError(f"Invalid HRF method name {method_name!r}")
    paren_close = member.find(")", paren_open + 1)
    if paren_close == -1:
        raise ValueError(f"Unclosed parameter list in HRF method rule {member!r}")
    params = member[paren_open + 1 : paren_close]
    pos = 0
    while pos < len(params):
        pos = _consume_hrf_type(params, pos, allow_void=False)
    ret = member[paren_close + 1 :]
    if not ret or _consume_hrf_type(ret, 0, allow_void=True) != len(ret):
        raise ValueError(f"Invalid HRF return type in {member!r}")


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


def verify_profile(data, filename, module, known_classes):
    try:
        text = data.decode("utf-8")
    except UnicodeDecodeError as error:
        raise ValueError(f"{module} {filename} is not valid UTF-8") from error
    rule_count = 0
    for line_no, raw_line in enumerate(text.splitlines(), start=1):
        line = raw_line.strip()
        if not line or line.startswith("#"):
            continue
        match = _HRF_LINE_RE.fullmatch(line)
        if match is None:
            raise ValueError(f"{module} {filename}:{line_no}: Invalid HRF rule syntax {line!r}")
        flags = match.group("flags")
        class_desc = match.group("class_desc")
        member = match.group("member")
        internal = class_desc[1:-1]
        if "." in internal or not _CLASS_INTERNAL_RE.fullmatch(internal):
            raise ValueError(f"{module} {filename}:{line_no}: Invalid class descriptor {class_desc!r}")
        if not class_desc.startswith("Lmobi/parchment/"):
            raise ValueError(
                f"{module} {filename}:{line_no}: Profile rule targets disallowed package {class_desc!r}"
            )
        if member is None:
            if flags:
                raise ValueError(f"{module} {filename}:{line_no}: Class rule must not carry flags {flags!r}")
        else:
            if not flags or any(ch not in "HSP" for ch in flags) or len(set(flags)) != len(flags):
                raise ValueError(f"{module} {filename}:{line_no}: Invalid HRF method flags {flags!r}")
            _validate_hrf_member(member)
        if "*" not in internal and internal not in known_classes:
            raise ValueError(
                f"{module} {filename}:{line_no}: Stale profile rule references missing class {internal!r}"
            )
        rule_count += 1
    if rule_count == 0:
        raise ValueError(f"{module} {filename} contains zero HRF rules")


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
        known_classes = verify_classes(archive.read("classes.jar"), module)
        if "proguard.txt" in required_entries or "proguard.txt" in optional_present:
            verify_proguard(archive.read("proguard.txt"), module)
        for profile_name in ("baseline-prof.txt", "startup-prof.txt"):
            if profile_name in optional_present:
                verify_profile(archive.read(profile_name), profile_name, module, known_classes)
        if "lint.jar" in optional_present:
            verify_lint_jar(archive.read("lint.jar"), module)
