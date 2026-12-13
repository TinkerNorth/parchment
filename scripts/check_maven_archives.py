"""Check the actual Maven source and Javadoc artifacts without network access."""
import argparse
from contextlib import contextmanager
import hashlib
from html.parser import HTMLParser
import io
import json
from pathlib import Path
import posixpath
import re
import struct
from urllib.parse import unquote, urlsplit
from zipfile import BadZipFile, ZipFile

ACC_PUBLIC = 0x0001
ACC_SYNTHETIC = 0x1000
BOOKMARKS_MANIFEST = Path(__file__).resolve().parent / "dokka_2_4_0_bookmarks.json"


class Page(HTMLParser):
    def __init__(self, html):
        super().__init__()
        self.anchors = set()
        self.links = set()
        self.title = ""
        self.in_title = False
        self.feed(html)
        self.close()

    def handle_starttag(self, tag, attrs):
        data = dict(attrs)
        if tag == "base":
            raise ValueError("A base URL can redirect offline links outside the JAR")
        if tag == "title":
            self.in_title = True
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
        if tag == "title":
            self.in_title = False

    def handle_data(self, data):
        if self.in_title:
            self.title += data


def _parse_classfile(data):
    """Extract (internal_name, access_flags, inner_classes) from JVMS classfile bytes."""
    magic, _, _, cp_count = struct.unpack_from(">IHHH", data, 0)
    if magic != 0xCAFEBABE:
        raise ValueError("Invalid Java classfile header")
    pos = 10
    cp = [None] * cp_count
    index = 1
    while index < cp_count:
        tag = data[pos]
        pos += 1
        if tag == 1:  # CONSTANT_Utf8
            length, = struct.unpack_from(">H", data, pos)
            pos += 2
            cp[index] = ("Utf8", data[pos:pos + length].decode("utf-8", "replace"))
            pos += length
        elif tag in (3, 4):  # Integer, Float
            pos += 4
        elif tag in (5, 6):  # Long, Double (occupy two constant pool slots)
            pos += 8
            index += 1
        elif tag in (7, 8, 16, 19, 20):  # Class, String, MethodType, Module, Package
            ref, = struct.unpack_from(">H", data, pos)
            pos += 2
            cp[index] = (tag, ref)
        elif tag in (9, 10, 11, 12, 17, 18):  # Fieldref..InvokeDynamic
            pos += 4
        elif tag == 15:  # MethodHandle
            pos += 3
        else:
            raise ValueError(f"Unsupported constant pool tag {tag}")
        index += 1

    access_flags, this_class, _, iface_count = struct.unpack_from(">HHHH", data, pos)
    pos += 8 + 2 * iface_count
    for _ in range(2):  # fields, then methods
        member_count, = struct.unpack_from(">H", data, pos)
        pos += 2
        for _ in range(member_count):
            _, _, _, attr_count = struct.unpack_from(">HHHH", data, pos)
            pos += 8
            for _ in range(attr_count):
                _, attr_len = struct.unpack_from(">HI", data, pos)
                pos += 6 + attr_len

    attr_count, = struct.unpack_from(">H", data, pos)
    pos += 2
    inner_classes = []
    for _ in range(attr_count):
        name_idx, attr_len = struct.unpack_from(">HI", data, pos)
        pos += 6
        if cp[name_idx][1] == "InnerClasses":
            num, = struct.unpack_from(">H", data, pos)
            cursor = pos + 2
            for _ in range(num):
                inner_idx, outer_idx, inner_name_idx, inner_flags = struct.unpack_from(">HHHH", data, cursor)
                cursor += 8
                inner_cls = cp[cp[inner_idx][1]][1] if inner_idx else None
                outer_cls = cp[cp[outer_idx][1]][1] if outer_idx else None
                inner_name = cp[inner_name_idx][1] if inner_name_idx else None
                inner_classes.append((inner_cls, outer_cls, inner_name, inner_flags))
        pos += attr_len
    return cp[cp[this_class][1]][1], access_flags, inner_classes


def public_pages_from_aar(aar_path):
    """Return expected Javadoc HTML paths for all publicly accessible top-level and nested types."""
    with ZipFile(aar_path) as aar:
        classes_bytes = aar.read("classes.jar")
    class_flags = {}
    inner_info = {}
    with ZipFile(io.BytesIO(classes_bytes)) as classes_jar:
        for name in classes_jar.namelist():
            if not name.endswith(".class"):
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


def check_sources(jar, root):
    sources = {file.relative_to(root).as_posix(): file for file in root.rglob("*.java")}
    archived = {file for file in jar.namelist() if file.endswith(".java")}
    if not sources or archived != sources.keys():
        raise ValueError(f"Source file list mismatch {sorted(archived ^ sources.keys())}")
    public_pages = set()
    for name, file in sources.items():
        contents = file.read_bytes()
        if jar.read(name) != contents:
            raise ValueError(f"Stale source {name}")
        if re.search(rb"^public\s", contents, flags=re.MULTILINE):
            public_pages.add(name.removesuffix(".java") + ".html")
    return public_pages


def _open_verified_zip(path):
    jar = ZipFile(path)
    try:
        if len(set(jar.namelist())) != len(jar.namelist()) or jar.testzip() is not None:
            raise ValueError(f"Duplicate or corrupt entries in {path.name}")
    except Exception:
        jar.close()
        raise
    return jar


def check_docs(jar, title, public_pages, bridge, extra_bookmarks=()):
    files = set(jar.namelist())
    pages = {}
    for path in sorted(files):
        if path.endswith(".html"):
            try:
                pages[path] = Page(jar.read(path).decode("utf-8"))
            except ValueError as error:
                raise ValueError(f"{path} {error}") from error
    required = public_pages | {"index.html", "allclasses.html", "deprecated.html"}
    if required - pages.keys():
        raise ValueError(f"Missing Javadoc pages {sorted(required - pages.keys())}")
    if title not in pages["index.html"].title:
        raise ValueError(f"Expected title containing {title}")
    for path, page in pages.items():
        for href in sorted(page.links):
            check_link(files, pages, path, href)
    for path in sorted(files):
        if path.endswith(".css"):
            for href in css_targets(jar.read(path).decode("utf-8")):
                check_link(files, pages, path, href)
    for href in search_targets(jar):
        check_link(files, pages, "search.html", href)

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
    digest = hashlib.sha256(path.read_bytes()).hexdigest()
    files = variants.get(kind, [])
    if not any(file["url"] == path.name and file["sha256"] == digest for file in files):
        raise ValueError(f"Missing or mismatched {kind} variant in Gradle metadata")
    with _open_verified_zip(path) as jar:
        yield jar


def check_resolved_archives(module, version, aar_path, sources_jar, javadoc_jar, repo_root=Path(".")):
    bridge = module == "recyclerview"
    product = "Parchment RecyclerView" if bridge else "Parchment"
    with _open_verified_zip(sources_jar) as jar:
        public_pages = check_sources(jar, repo_root / module / "src/main/java")
    public_pages |= public_pages_from_aar(aar_path)
    if bridge:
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
        )


def check_publication(module, prefix):
    metadata = json.loads(Path(f"{prefix}.module").read_text(encoding="utf-8"))
    variants = {variant["attributes"]["org.gradle.docstype"]: variant["files"]
                for variant in metadata["variants"] if "org.gradle.docstype" in variant["attributes"]}
    bridge = module == "recyclerview"
    product = "Parchment RecyclerView" if bridge else "Parchment"
    version = prefix.parent.name
    with archive(prefix, variants, "sources") as jar:
        public_pages = check_sources(jar, Path(module) / "src/main/java")
    public_pages |= public_pages_from_aar(Path(f"{prefix}.aar"))
    if bridge:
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
        )
    print(f"Verified {prefix.name} sources and {page_count} Javadoc pages")


def check_built(module, repo_root=Path(".")):
    version = next(
        line.split("=", 1)[1].strip()
        for line in (repo_root / "gradle.properties").read_text(encoding="utf-8").splitlines()
        if line.startswith("VERSION_NAME=")
    )
    bridge = module == "recyclerview"
    product = "Parchment RecyclerView" if bridge else "Parchment"
    aar_path = repo_root / module / f"build/outputs/aar/{module}-release.aar"
    javadoc_path = repo_root / module / f"build/libs/{module}-javadoc.jar"
    public_pages = public_pages_from_aar(aar_path)
    if bridge:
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
        )
    print(f"Verified built {module} {version} ({len(public_pages)} public types, {page_count} Javadoc pages)")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--built", action="store_true", help="Verify module build outputs directly")
    parser.add_argument("module", choices=["library", "recyclerview"])
    parser.add_argument("prefix", nargs="?", type=Path)
    args = parser.parse_args()
    try:
        if args.built:
            check_built(args.module)
        else:
            if args.prefix is None:
                parser.error("prefix is required unless --built is specified")
            check_publication(args.module, args.prefix)
    except (BadZipFile, KeyError, OSError, ValueError) as error:
        parser.exit(1, f"{args.module} archives failed verification. {error}\n")
