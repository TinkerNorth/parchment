"""Check the actual Maven source and Javadoc artifacts without network access."""
import argparse
from contextlib import contextmanager
from html.parser import HTMLParser
import importlib.util
import io
import json
from pathlib import Path
import posixpath
import re
import sys
from urllib.parse import unquote, urlsplit
import xml.etree.ElementTree as ET
from zipfile import BadZipFile, ZipFile


def _bootstrap_parchment_verify():
    if "parchment_verify" in sys.modules:
        return
    try:
        import parchment_verify  # noqa: F401
        return
    except ModuleNotFoundError:
        pass
    pkg_dir = Path(__file__).resolve().parent / "parchment_verify"
    spec = importlib.util.spec_from_file_location(
        "parchment_verify",
        pkg_dir / "__init__.py",
        submodule_search_locations=[str(pkg_dir)],
    )
    if spec is None or spec.loader is None:
        raise RuntimeError(f"Unable to load parchment_verify from {pkg_dir}")
    mod = importlib.util.module_from_spec(spec)
    sys.modules["parchment_verify"] = mod
    spec.loader.exec_module(mod)


_bootstrap_parchment_verify()

from parchment_verify import manifest as _MANIFEST  # noqa: E402
from parchment_verify.archives import (  # noqa: E402
    ELFCLASS32,
    ELFCLASS64,
    check_elf_adpf_binary,
    open_verified_zip as _open_verified_zip,
    pom_child_text as _pom_text,
    sha256_file as _sha256_file,
    verify_central_portal_metadata as _check_central_portal_metadata,
)
from parchment_verify.classfile import (  # noqa: E402
    ACC_PUBLIC,
    ACC_SYNTHETIC,
    parse_class_structure as _parse_classfile,
)
from parchment_verify.gradle_runner import read_version_name as _read_version_name  # noqa: E402

_PLUGIN_SPEC = _MANIFEST.default_plugin_artifact()
_PLUGIN_MARKER = _PLUGIN_SPEC.marker

BOOKMARKS_MANIFEST = Path(__file__).resolve().parent / "dokka_2_4_0_bookmarks.json"
MAVEN_GROUP_ID = _MANIFEST.MAVEN_GROUP_ID
PRODUCT_NAMES = _MANIFEST.product_names()
AAR_MODULES = frozenset(spec.module for spec in _MANIFEST.ALL_ARTIFACTS if spec.packaging == "aar")
KOTLIN_MODULES = frozenset(spec.module for spec in _MANIFEST.ALL_ARTIFACTS if spec.source_lang == "kotlin")
LAYOUT_COMPILER_ARTIFACT_ID = _PLUGIN_SPEC.artifact_id
LAYOUT_COMPILER_PLUGIN_ID = _PLUGIN_MARKER.plugin_id
LAYOUT_COMPILER_DESCRIPTOR = _PLUGIN_MARKER.descriptor
LAYOUT_COMPILER_IMPL_CLASS = _PLUGIN_MARKER.implementation_class
LAYOUT_COMPILER_MARKER_GROUP = _PLUGIN_MARKER.group_id
LAYOUT_COMPILER_MARKER_ARTIFACT = _PLUGIN_MARKER.artifact_id
ADPF_EXPECTED_SOS = (
    "jni/arm64-v8a/libparchment_adpf.so",
    "jni/x86_64/libparchment_adpf.so",
    "jni/armeabi-v7a/libparchment_adpf.so",
    "jni/x86/libparchment_adpf.so",
)
ADPF_ELF64_SOS = (
    "jni/arm64-v8a/libparchment_adpf.so",
    "jni/x86_64/libparchment_adpf.so",
)
ADPF_ELF32_SOS = (
    "jni/armeabi-v7a/libparchment_adpf.so",
    "jni/x86/libparchment_adpf.so",
)
ADPF_ALLOWED_NEEDED = frozenset({"libc.so", "libdl.so"})
ADPF_EXPECTED_JNI_SYMBOLS = frozenset({
    "Java_mobi_parchment_adpf_AdpfNativeBridge_nativeIsSupported",
    "Java_mobi_parchment_adpf_AdpfNativeBridge_nativeCreateSessionForCurrentThread",
    "Java_mobi_parchment_adpf_AdpfNativeBridge_nativeNotifyWorkloadIncrease",
    "Java_mobi_parchment_adpf_AdpfNativeBridge_nativeCloseSession",
})


class Page(HTMLParser):
    def __init__(self, html):
        super().__init__()
        self.anchors = set()
        self.links = set()
        self.title = ""
        self.library_version = ""
        self.in_library_version = False
        self.in_title = False
        self.feed(html)
        self.close()

    def handle_starttag(self, tag, attrs):
        data = dict(attrs)
        if tag == "base":
            raise ValueError("A base URL can redirect offline links outside the JAR")
        if tag == "title":
            self.in_title = True
        if tag == "div" and data.get("id") == "library-version":
            self.in_library_version = True
        if data.get("id"):
            if data["id"] in self.anchors:
                raise ValueError(f"Duplicate id {data['id']}")
            self.anchors.add(data["id"])
        if tag == "a" and data.get("name"):
            self.anchors.add(data["name"])
        if tag in ("a", "area", "link") and "href" in data:
            self.links.add(data["href"] or "")
        if tag in ("script", "img", "iframe") and "src" in data:
            self.links.add(data["src"] or "")

    def handle_endtag(self, tag):
        if tag == "div":
            self.in_library_version = False
        if tag == "title":
            self.in_title = False

    def handle_data(self, data):
        if self.in_library_version:
            self.library_version += data
        if self.in_title:
            self.title += data


def _public_pages_from_classes_zip(classes_jar):
    class_flags = {}
    inner_info = {}
    for name in classes_jar.namelist():
        if not name.endswith(".class"):
            continue
        base_name = posixpath.basename(name)
        if base_name in ("package-info.class", "module-info.class"):
            continue
        internal_name, flags, inners = _parse_classfile(classes_jar.read(name))
        class_flags[internal_name] = flags
        for inner_cls, outer_cls, inner_name, inner_flags in inners:
            if inner_cls == internal_name:
                inner_info[internal_name] = (outer_cls, inner_name, inner_flags)

    def is_public_api_type(cls):
        if cls.endswith("/R") or "/R$" in cls or cls.endswith("/BuildConfig"):
            return False
        flags = class_flags.get(cls, 0)
        if flags & ACC_SYNTHETIC:
            return False
        if cls in inner_info:
            outer_cls, inner_name, inner_flags = inner_info[cls]
            if not outer_cls or not inner_name or (inner_flags & ACC_SYNTHETIC):
                return False
            if not (inner_flags & ACC_PUBLIC):
                return False
            return is_public_api_type(outer_cls)
        return bool(flags & ACC_PUBLIC)

    return {cls.replace("$", ".") + ".html" for cls in class_flags if is_public_api_type(cls)}


def public_pages_from_aar(aar_path):
    """Return expected Javadoc HTML paths for all publicly accessible top-level and nested types."""
    with ZipFile(aar_path) as aar:
        classes_bytes = aar.read("classes.jar")
    with ZipFile(io.BytesIO(classes_bytes)) as classes_jar:
        return _public_pages_from_classes_zip(classes_jar)


def public_pages_from_jar(jar_path):
    """Return expected Javadoc HTML paths for all publicly accessible top-level and nested types in a JAR."""
    with _open_verified_zip(jar_path) as jar:
        return _public_pages_from_classes_zip(jar)


def published_dokka_bookmarks(module):
    """Return all published 2.4.0 Dokka pages and member bookmarks for the module."""
    manifest = json.loads(BOOKMARKS_MANIFEST.read_text(encoding="utf-8"))
    modules = ("library", "recyclerview") if module == "recyclerview" else ("library",)
    bookmarks = []
    for name in modules:
        section = manifest[name]
        bookmarks.extend(section["pages"])
        bookmarks.extend(section["anchors"])
    return bookmarks


def check_link(files, pages, source, href):
    if not href or not href.strip():
        raise ValueError(f"{source} contains a blank href")
    url = urlsplit(href)
    if url.scheme or url.netloc:
        return
    path = source
    if url.path:
        path = posixpath.join(posixpath.dirname(source), unquote(url.path))
        path = posixpath.normpath(path + ("index.html" if path.endswith("/") else ""))
    if path not in files:
        raise ValueError(f"{source} links to missing file {href}")
    if path in pages and url.fragment and url.fragment.lower() != "top":
        anchors = pages[path].anchors
        if url.fragment not in anchors and unquote(url.fragment) not in anchors:
            raise ValueError(f"{source} links to missing anchor {href}")


def css_targets(css):
    for match in re.finditer(r"""url\(\s*['"]?([^)'"]+)""", css):
        href = match.group(1).strip()
        if not href.startswith("data:"):
            yield href


def search_targets(jar):
    # JDK 21 writes JSON assignments. Parse only the data, never execute the JavaScript.
    for kind in ("package", "type", "member", "tag"):
        script = jar.read(f"{kind}-search-index.js").decode("utf-8")
        entries, _ = json.JSONDecoder().raw_decode(script.partition("=")[2].lstrip())
        if not entries and kind != "tag":
            raise ValueError(f"Empty {kind} index")
        for entry in entries:
            label = entry["l"]
            if kind == "member":
                page = entry["p"].replace(".", "/") + "/" + entry["c"] + ".html"
                yield page + "#" + entry.get("u", label)
            elif "u" in entry:
                yield entry["u"]
            elif kind == "package":
                yield label.replace(".", "/") + "/package-summary.html"
            else:
                yield entry["p"].replace(".", "/") + "/" + label + ".html"


def check_sources(jar, root, *, source_lang="java"):
    extension = {"java": ".java", "kotlin": ".kt"}[source_lang]
    sources = {file.relative_to(root).as_posix(): file for file in root.rglob(f"*{extension}")}
    archived = {file for file in jar.namelist() if file.endswith((".java", ".kt"))}
    if not sources or archived != sources.keys():
        raise ValueError(f"Source file list mismatch {sorted(archived ^ sources.keys())}")
    public_pages = set()
    for name, file in sources.items():
        contents = file.read_bytes()
        if jar.read(name) != contents:
            raise ValueError(f"Stale source {name}")
        if source_lang == "java" and posixpath.basename(name) != "package-info.java" and re.search(rb"^public\s", contents, flags=re.MULTILINE):
            public_pages.add(name.removesuffix(".java") + ".html")
    return public_pages


def check_elf64_16kb_alignment(data, label):
    """Validate ELF64 16 KB alignment, NX, full RELRO, DT_NEEDED allowlist, JNI exports, and no build-ID."""
    check_elf_adpf_binary(
        data,
        label,
        expected_class=ELFCLASS64,
        allowed_needed=ADPF_ALLOWED_NEEDED,
        expected_jni_symbols=ADPF_EXPECTED_JNI_SYMBOLS,
    )


def check_elf32_binary(data, label):
    """Validate ELF32 layout, NX, full RELRO, DT_NEEDED allowlist, JNI exports, and no build-ID."""
    check_elf_adpf_binary(
        data,
        label,
        expected_class=ELFCLASS32,
        allowed_needed=ADPF_ALLOWED_NEEDED,
        expected_jni_symbols=ADPF_EXPECTED_JNI_SYMBOLS,
    )


def check_aar_proguard_rules(module, aar_path, repo_root=None):
    """Verify AAR proguard.txt exists, is non-empty, and matches module consumer-rules.pro when available."""
    if module not in AAR_MODULES:
        return
    with _open_verified_zip(aar_path) as aar:
        if "proguard.txt" not in aar.namelist():
            raise ValueError(f"{aar_path.name} is missing proguard.txt")
        raw_actual = aar.read("proguard.txt")
    try:
        actual_text = raw_actual.decode("utf-8")
    except UnicodeDecodeError as error:
        raise ValueError(f"{aar_path.name} proguard.txt is not valid UTF-8") from error
    normalized_actual = actual_text.replace("\r\n", "\n").strip()
    if not normalized_actual:
        raise ValueError(f"{aar_path.name} proguard.txt must not be empty")
    if repo_root is not None:
        expected_path = Path(repo_root) / module / "consumer-rules.pro"
        if not expected_path.is_file():
            raise ValueError(f"Missing consumer rules source {expected_path}")
        expected_text = expected_path.read_text(encoding="utf-8").replace("\r\n", "\n").strip()
        if normalized_actual != expected_text:
            raise ValueError(
                f"{aar_path.name} proguard.txt differs from {module}/consumer-rules.pro"
            )


def check_aar_native_libs(module, aar_path):
    """Enforce pure-Java (library/recyclerview) and ELF64 16 KB / ELF32 / no-stray-so (adpf) invariants."""
    with _open_verified_zip(aar_path) as aar:
        names = aar.namelist()
        if module in AAR_MODULES and module != "adpf":
            stray_sos = sorted(name for name in names if name.endswith(".so"))
            if stray_sos:
                raise ValueError(
                    f"{aar_path.name} must not contain native .so libraries: {stray_sos}"
                )
            return
        if module == "adpf":
            libcxx = sorted(
                name for name in names if posixpath.basename(name) == "libc++_shared.so"
            )
            if libcxx:
                raise ValueError(f"{aar_path.name} must not bundle libc++_shared.so: {libcxx}")
            expected_set = set(ADPF_EXPECTED_SOS)
            actual_sos = [name for name in names if name.endswith(".so")]
            unexpected = sorted(so for so in actual_sos if so not in expected_set)
            if unexpected:
                raise ValueError(
                    f"{aar_path.name} contains unexpected native libraries: {unexpected}"
                )
            name_set = set(names)
            missing = [expected for expected in ADPF_EXPECTED_SOS if expected not in name_set]
            if missing:
                raise ValueError(f"{aar_path.name} is missing native libraries: {missing}")
            for so_name in ADPF_ELF64_SOS:
                check_elf64_16kb_alignment(aar.read(so_name), f"{aar_path.name}:{so_name}")
            for so_name in ADPF_ELF32_SOS:
                check_elf32_binary(aar.read(so_name), f"{aar_path.name}:{so_name}")


def check_plugin_jar(jar_path):
    """Enforce Gradle plugin descriptor, pure-Java, zero-.so, and zero-Kotlin-stdlib invariants."""
    with _open_verified_zip(jar_path) as jar:
        names = jar.namelist()
        name_set = set(names)
        stray_sos = sorted(name for name in names if name.endswith(".so"))
        if stray_sos:
            raise ValueError(f"{jar_path.name} must not contain native .so libraries: {stray_sos}")
        kotlin_entries = sorted(
            name
            for name in names
            if (name.startswith("kotlin/") and name.endswith(".class"))
            or name.startswith("META-INF/kotlin-stdlib")
        )
        if kotlin_entries:
            raise ValueError(
                f"{jar_path.name} must not bundle Kotlin stdlib classes: {kotlin_entries[:5]}"
            )
        if LAYOUT_COMPILER_DESCRIPTOR not in name_set:
            raise ValueError(
                f"{jar_path.name} is missing plugin descriptor {LAYOUT_COMPILER_DESCRIPTOR}"
            )
        descriptor_text = jar.read(LAYOUT_COMPILER_DESCRIPTOR).decode("utf-8")
        props = {}
        for raw_line in descriptor_text.splitlines():
            line = raw_line.strip()
            if not line or line.startswith(("#", "!")):
                continue
            key, sep, value = line.partition("=")
            if not sep:
                raise ValueError(
                    f"Malformed property line in {LAYOUT_COMPILER_DESCRIPTOR}: {raw_line}"
                )
            props[key.strip()] = value.strip()
        impl = props.get("implementation-class")
        if impl != LAYOUT_COMPILER_IMPL_CLASS:
            raise ValueError(
                f"{jar_path.name} {LAYOUT_COMPILER_DESCRIPTOR} expected "
                f"implementation-class={LAYOUT_COMPILER_IMPL_CLASS}, got {impl!r}"
            )
        impl_entry = LAYOUT_COMPILER_IMPL_CLASS.replace(".", "/") + ".class"
        if impl_entry not in name_set:
            raise ValueError(f"{jar_path.name} is missing implementation class {impl_entry}")


def check_plugin_pom(pom_path, expected_version):
    label = pom_path.name
    root = ET.parse(pom_path).getroot()
    packaging_node = root.find("{*}packaging")
    packaging = packaging_node.text.strip() if packaging_node is not None and packaging_node.text else None
    if packaging not in (None, "jar"):
        raise ValueError(f"{label} expected jar packaging, got {packaging!r}")
    actual_coords = tuple(_pom_text(root, field, label) for field in ("groupId", "artifactId", "version"))
    expected_coords = (MAVEN_GROUP_ID, LAYOUT_COMPILER_ARTIFACT_ID, expected_version)
    if actual_coords != expected_coords:
        raise ValueError(f"{label} coordinates {actual_coords} do not match expected {expected_coords}")
    deps = root.findall("{*}dependencies/{*}dependency")
    if deps:
        raise ValueError(f"{label} must declare zero dependencies, found {len(deps)}")
    _check_central_portal_metadata(root, label)


def check_marker_pom(marker_pom_path, expected_version):
    label = marker_pom_path.name
    root = ET.parse(marker_pom_path).getroot()
    packaging = _pom_text(root, "packaging", label)
    if packaging != "pom":
        raise ValueError(f"{label} must use <packaging>pom</packaging>, got {packaging!r}")
    actual_coords = tuple(_pom_text(root, field, label) for field in ("groupId", "artifactId", "version"))
    expected_coords = (LAYOUT_COMPILER_MARKER_GROUP, LAYOUT_COMPILER_MARKER_ARTIFACT, expected_version)
    if actual_coords != expected_coords:
        raise ValueError(f"{label} coordinates {actual_coords} do not match expected {expected_coords}")
    deps = root.findall("{*}dependencies/{*}dependency")
    if len(deps) != 1:
        raise ValueError(f"{label} must declare exactly 1 dependency, found {len(deps)}")
    actual_dep = tuple(_pom_text(deps[0], field, label) for field in ("groupId", "artifactId", "version"))
    expected_dep = (MAVEN_GROUP_ID, LAYOUT_COMPILER_ARTIFACT_ID, expected_version)
    if actual_dep != expected_dep:
        raise ValueError(f"{label} dependency {actual_dep} does not match expected {expected_dep}")
    _check_central_portal_metadata(root, label)


def _resolved_local_targets(source, links):
    source_dir = posixpath.dirname(source)
    targets = set()
    for href in links:
        parsed = urlsplit(href)
        if not parsed.scheme and not parsed.netloc and parsed.path:
            targets.add(posixpath.normpath(posixpath.join(source_dir, unquote(parsed.path))))
    return targets


def _checked_html_pages(jar):
    files = set(jar.namelist())
    pages = {}
    for path in sorted(files):
        if path.endswith(".html"):
            try:
                pages[path] = Page(jar.read(path).decode("utf-8"))
            except ValueError as error:
                raise ValueError(f"{path} {error}") from error
    for path, page in pages.items():
        for href in sorted(page.links):
            check_link(files, pages, path, href)
    for path in sorted(files):
        if path.endswith(".css"):
            for href in css_targets(jar.read(path).decode("utf-8")):
                check_link(files, pages, path, href)
    return files, pages


def check_dokka_docs(jar, artifact_id, version):
    """Verify a self-contained Dokka HTML tree, including every indexed destination."""
    files, pages = _checked_html_pages(jar)
    required = {"index.html", "navigation.html", "scripts/pages.json"}
    if required - files:
        raise ValueError(f"Missing Dokka files {sorted(required - files)}")
    if pages["index.html"].title.strip() != artifact_id:
        raise ValueError(f"Expected Dokka title {artifact_id}")
    actual_version = pages["index.html"].library_version.strip()
    if actual_version != version:
        raise ValueError(f"Expected Dokka version {version}, found {actual_version!r}")
    entries = json.loads(jar.read("scripts/pages.json"))
    if not isinstance(entries, list) or not entries:
        raise ValueError("Empty or malformed Dokka search index")
    for entry in entries:
        location = entry.get("location") if isinstance(entry, dict) else None
        if not isinstance(location, str) or not entry.get("name"):
            raise ValueError(f"Malformed Dokka search index entry: {entry!r}")
        target = urlsplit(location)
        if target.scheme or target.netloc or unquote(target.path) not in pages:
            raise ValueError(f"Dokka index refers to a missing or external page: {location}")
        check_link(files, pages, "index.html", location)
    return len(pages)


def check_docs(jar, title, public_pages, bridge, extra_bookmarks=(), adpf=False, standalone=False):
    files, pages = _checked_html_pages(jar)
    if standalone:
        required = public_pages | {"index.html", "allclasses.html", "overview-tree.html", "index-files/index-1.html"}
        if "deprecated-list.html" in files:
            required.add("deprecated.html")
    else:
        required = public_pages | {"index.html", "allclasses.html", "deprecated.html"}
    if required - pages.keys():
        raise ValueError(f"Missing Javadoc pages {sorted(required - pages.keys())}")
    if title not in pages["index.html"].title:
        raise ValueError(f"Expected title containing {title}")
    search_origin = "index.html" if standalone else "search.html"
    for href in search_targets(jar):
        check_link(files, pages, search_origin, href)

    if standalone:
        index_targets = _resolved_local_targets("index.html", pages["index.html"].links)
        package_summaries = sorted(
            target for target in index_targets if posixpath.basename(target) == "package-summary.html"
        )
        if package_summaries:
            summary_page = package_summaries[0]
            summary_targets = _resolved_local_targets(summary_page, pages[summary_page].links)
            expected_tree = posixpath.join(posixpath.dirname(summary_page), "package-tree.html")
            expected_nav = {expected_tree, "index-files/index-1.html"}
            if expected_nav - summary_targets:
                raise ValueError(
                    f"Missing navigation on {summary_page} to {sorted(expected_nav - summary_targets)}"
                )
        else:
            expected_nav = {"overview-tree.html", "index-files/index-1.html"}
            if expected_nav - index_targets:
                raise ValueError(
                    f"Missing navigation on index.html to {sorted(expected_nav - index_targets)}"
                )
        return len(pages)

    base = "mobi/parchment/widget/adapterview/"
    grid = base + "justifiedgridview/JustifiedGridView.html"
    navigation = {
        "index.html": {"overview-tree.html", "index-files/index-1.html", "search.html"},
        grid: {"../AbstractAdapterView.html#setMultiSelectEnabled(boolean)"},
    }
    if bridge:
        navigation[base + "RecyclerParallaxView.html"] = {"ParallaxOptions.html"}
    for path, links in navigation.items():
        if links - pages[path].links:
            raise ValueError(f"Missing navigation on {path} to {sorted(links - pages[path].links)}")
    if adpf:
        adpf_page = "mobi/parchment/adpf/AdpfWorkloadHintSink.html"
        if adpf_page not in pages:
            raise ValueError(f"Missing Javadoc pages ['{adpf_page}']")
        target = base + "WorkloadHintSink.html"
        resolved_targets = _resolved_local_targets(adpf_page, pages[adpf_page].links)
        if target not in resolved_targets:
            raise ValueError(
                f"Missing navigation on {adpf_page} to ['../widget/adapterview/WorkloadHintSink.html']"
            )

    bookmarks = [
        grid + "#JustifiedGridView(android.content.Context)",
        base + "AsyncListAdapter.html#getStableId(Object)",
        base + "AsyncListAdapter.html#areContentsTheSame(Object,Object)",
        base + "AsyncListAdapter.html#getChangePayload(Object,Object)",
        base + "ItemContentAdapter.html#prepareItemContent(Object,android.os.CancellationSignal)",
        base + "ItemContentAdapter.html#bindPreparedItem(int,android.view.View,android.view.ViewGroup,Object)",
        base + "ParallaxOptions.Builder.html#ParallaxOptions.Builder()",
        base + "ParallaxSceneMap.html#ParallaxSceneMap(kotlin.Array,kotlin.Array)",
        base + "ParallaxSceneMap.html#byPosition(kotlin.Array)",
        base + "IncrementalAdapter.html#notifyItemRangeChanged(int,int,Object)",
        base + "IncrementalAdapter.html#getView(int,android.view.View,android.view.ViewGroup,Object)",
        base + "SectionAdapter.html#getView(int,android.view.View,android.view.ViewGroup,Object)",
        base + "ScrollItemState.html#equals(Object)",
        base + "ViewportState.html#equals(Object)",
        base + "SectionScrubber.Section.html#SectionScrubber.Section(long,java.lang.String,int)",
        base + "gridpatternview/GridPatternView.html#setPatternChapterStarts(kotlin.Array)",
        base + "gridpatternview/SectionLayout.html#mosaic(kotlin.Array)",
    ]
    if bridge:
        bookmarks.append(base + "gridpatternview/PatternLayoutManager.html#setPatternChapterStarts(kotlin.Array)")
    for href in bookmarks:
        check_link(files, pages, "index.html", href)
    for href in extra_bookmarks:
        check_link(files, pages, "index.html", href)
    return len(pages)


@contextmanager
def archive(prefix, variants, kind):
    path = Path(f"{prefix}-{kind}.jar")
    digest = _sha256_file(path)
    files = variants.get(kind, [])
    if not any(file["url"] == path.name and file["sha256"] == digest for file in files):
        raise ValueError(f"Missing or mismatched {kind} variant in Gradle metadata")
    with _open_verified_zip(path) as jar:
        yield jar


def check_resolved_archives(module, version, aar_path, sources_jar, javadoc_jar, repo_root=Path(".")):
    product = PRODUCT_NAMES[module]
    if module in KOTLIN_MODULES:
        check_aar_native_libs(module, aar_path)
        check_aar_proguard_rules(module, aar_path, repo_root=repo_root)
        with _open_verified_zip(sources_jar) as jar:
            check_sources(jar, repo_root / module / "src/main/java", source_lang="kotlin")
        with _open_verified_zip(javadoc_jar) as jar:
            return check_dokka_docs(jar, _MANIFEST.all_artifact_for_module(module).artifact_id, version)
    with _open_verified_zip(sources_jar) as jar:
        public_pages = check_sources(jar, repo_root / module / "src/main/java")
    if module == "layout-compiler":
        check_plugin_jar(aar_path)
        public_pages |= public_pages_from_jar(aar_path)
        with _open_verified_zip(javadoc_jar) as jar:
            return check_docs(jar, f"{product} {version} API", public_pages, False, standalone=True)
    bridge = module == "recyclerview"
    adpf = module == "adpf"
    check_aar_native_libs(module, aar_path)
    check_aar_proguard_rules(module, aar_path, repo_root=repo_root)
    public_pages |= public_pages_from_aar(aar_path)
    if module != "library":
        core_aar = aar_path.parent.parent.parent / "parchment" / version / f"parchment-{version}.aar"
        if not core_aar.is_file():
            raise ValueError(f"Missing core AAR {core_aar}")
        public_pages |= public_pages_from_aar(core_aar)
    with _open_verified_zip(javadoc_jar) as jar:
        return check_docs(
            jar,
            f"{product} {version} API",
            public_pages,
            bridge,
            extra_bookmarks=published_dokka_bookmarks(module),
            adpf=adpf,
        )


def check_publication(module, prefix, marker_pom=None, repo_root=Path(".")):
    metadata = json.loads(Path(f"{prefix}.module").read_text(encoding="utf-8"))
    variants = {variant["attributes"]["org.gradle.docstype"]: variant["files"]
                for variant in metadata["variants"] if "org.gradle.docstype" in variant["attributes"]}
    product = PRODUCT_NAMES[module]
    version = prefix.parent.name
    if module == "layout-compiler":
        if marker_pom is None:
            raise ValueError("layout-compiler publication verification requires --marker-pom")
        jar_path = Path(f"{prefix}.jar")
        pom_path = Path(f"{prefix}.pom")
        with archive(prefix, variants, "sources") as jar:
            public_pages = check_sources(jar, repo_root / module / "src/main/java")
        check_plugin_jar(jar_path)
        check_plugin_pom(pom_path, version)
        check_marker_pom(marker_pom, version)
        public_pages |= public_pages_from_jar(jar_path)
        with archive(prefix, variants, "javadoc") as jar:
            page_count = check_docs(jar, f"{product} {version} API", public_pages, False, standalone=True)
        print(f"Verified {prefix.name} sources and {page_count} Javadoc pages")
        return

    if marker_pom is not None:
        raise ValueError(f"--marker-pom is only supported for layout-compiler, not {module}")
    if module in KOTLIN_MODULES:
        spec = _MANIFEST.all_artifact_for_module(module)
        pom = ET.parse(f"{prefix}.pom").getroot()
        coords = tuple(_pom_text(pom, field, prefix.name) for field in ("groupId", "artifactId", "version", "packaging"))
        if coords != (spec.group_id, spec.artifact_id, version, spec.packaging):
            raise ValueError(f"Unexpected coordinates in {prefix}.pom: {coords}")
        _check_central_portal_metadata(pom, prefix.name, require_https_url=True)
        # Verify both Gradle-published documentation variants before checking their contents.
        for kind in ("sources", "javadoc"):
            with archive(prefix, variants, kind):
                pass
        count = check_resolved_archives(
            module, version, Path(f"{prefix}.aar"), Path(f"{prefix}-sources.jar"),
            Path(f"{prefix}-javadoc.jar"), repo_root,
        )
        print(f"Verified {prefix.name} sources and {count} Dokka pages")
        return
    bridge = module == "recyclerview"
    adpf = module == "adpf"
    aar_path = Path(f"{prefix}.aar")
    with archive(prefix, variants, "sources") as jar:
        public_pages = check_sources(jar, repo_root / module / "src/main/java")
    check_aar_native_libs(module, aar_path)
    check_aar_proguard_rules(module, aar_path, repo_root=repo_root)
    public_pages |= public_pages_from_aar(aar_path)
    if module != "library":
        core_aar = prefix.parent.parent.parent / "parchment" / version / f"parchment-{version}.aar"
        if not core_aar.is_file():
            raise ValueError(f"Missing core AAR {core_aar}")
        public_pages |= public_pages_from_aar(core_aar)
    with archive(prefix, variants, "javadoc") as jar:
        page_count = check_docs(
            jar,
            f"{product} {version} API",
            public_pages,
            bridge,
            extra_bookmarks=published_dokka_bookmarks(module),
            adpf=adpf,
        )
    print(f"Verified {prefix.name} sources and {page_count} Javadoc pages")


def check_built(module, repo_root=Path(".")):
    version = _read_version_name(Path(repo_root))
    product = PRODUCT_NAMES[module]
    if module in KOTLIN_MODULES:
        artifact = _MANIFEST.all_artifact_for_module(module).artifact_id
        build = repo_root / module / "build"
        count = check_resolved_archives(
            module, version, build / f"outputs/aar/{artifact}-release.aar",
            build / "intermediates/source_jar/release/release-sources.jar",
            build / f"libs/{artifact}-javadoc.jar", repo_root,
        )
        print(f"Verified built {module} {version} ({count} Dokka pages)")
        return
    if module == "layout-compiler":
        jar_path = repo_root / module / f"build/libs/{LAYOUT_COMPILER_ARTIFACT_ID}-{version}.jar"
        sources_path = repo_root / module / f"build/libs/{LAYOUT_COMPILER_ARTIFACT_ID}-{version}-sources.jar"
        javadoc_path = repo_root / module / f"build/libs/{LAYOUT_COMPILER_ARTIFACT_ID}-{version}-javadoc.jar"
        check_plugin_jar(jar_path)
        with _open_verified_zip(sources_path) as jar:
            public_pages = check_sources(jar, repo_root / module / "src/main/java")
        public_pages |= public_pages_from_jar(jar_path)
        with _open_verified_zip(javadoc_path) as jar:
            page_count = check_docs(jar, f"{product} {version} API", public_pages, False, standalone=True)
        print(f"Verified built {module} {version} ({len(public_pages)} public types, {page_count} Javadoc pages)")
        return

    bridge = module == "recyclerview"
    adpf = module == "adpf"
    aar_path = repo_root / module / f"build/outputs/aar/{module}-release.aar"
    javadoc_path = repo_root / module / f"build/libs/{module}-javadoc.jar"
    check_aar_native_libs(module, aar_path)
    check_aar_proguard_rules(module, aar_path, repo_root=repo_root)
    public_pages = public_pages_from_aar(aar_path)
    if module != "library":
        core_aar = repo_root / "library/build/outputs/aar/library-release.aar"
        if not core_aar.is_file():
            raise ValueError(f"Missing core AAR {core_aar}")
        public_pages |= public_pages_from_aar(core_aar)
    with _open_verified_zip(javadoc_path) as jar:
        page_count = check_docs(
            jar,
            f"{product} {version} API",
            public_pages,
            bridge,
            extra_bookmarks=published_dokka_bookmarks(module),
            adpf=adpf,
        )
    print(f"Verified built {module} {version} ({len(public_pages)} public types, {page_count} Javadoc pages)")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--built", action="store_true", help="Verify module build outputs directly")
    parser.add_argument("--marker-pom", type=Path, help="Staged Gradle plugin marker POM (layout-compiler)")
    parser.add_argument("module", choices=[spec.module for spec in _MANIFEST.ALL_ARTIFACTS if spec.packaging != "pom"])
    parser.add_argument("prefix", nargs="?", type=Path)
    args = parser.parse_args()
    try:
        if args.built:
            if args.marker_pom is not None:
                parser.error("--marker-pom cannot be used with --built")
            check_built(args.module)
        else:
            if args.prefix is None:
                parser.error("prefix is required unless --built is specified")
            check_publication(args.module, args.prefix, marker_pom=args.marker_pom)
    except (BadZipFile, ET.ParseError, KeyError, OSError, ValueError) as error:
        parser.exit(1, f"{args.module} archives failed verification. {error}\n")
