"""Check the contents of the two private Kotlin release AARs."""

import io
from pathlib import Path
import xml.etree.ElementTree as ET

from check_maven_archives import _open_verified_zip, _parse_classfile


ROOT = Path(__file__).resolve().parents[1]
ANDROID = "{http://schemas.android.com/apk/res/android}"
AAR_METADATA = "META-INF/com/android/build/gradle/aar-metadata.properties"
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


def verify_entries(archive, expected):
    files = set()
    for item in archive.infolist():
        if item.is_dir() and not item.file_size and any(name.startswith(item.filename) for name in expected):
            continue
        files.add(item.filename)
    if files != expected:
        raise ValueError(f"Unexpected or missing files in {archive.filename}: {sorted(files ^ expected)}")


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
        verify_entries(archive, {"AndroidManifest.xml", "classes.jar", "R.txt", AAR_METADATA, *layouts})
        package, minimum, minor = SETTINGS[module]
        verify_manifest(archive.read("AndroidManifest.xml"), module, package, minimum)
        expected = (
            "aarFormatVersion=1.0", "aarMetadataVersion=1.0", "minCompileSdk=37", f"minCompileMinorSdk={minor}",
            "minCompileSdkExtension=0", "minAndroidGradlePluginVersion=1.0.0", "coreLibraryDesugaringEnabled=false",
        )
        if sorted(archive.read(AAR_METADATA).decode().splitlines()) != sorted(expected):
            raise ValueError(f"Unexpected {module} AAR metadata")
        verify_resources(archive, module, layouts)
        verify_classes(archive.read("classes.jar"), module)
