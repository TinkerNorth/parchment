"""Regression checks for the committed API reference and binary extraction."""
from datetime import datetime, UTC
from email.message import Message
from hashlib import sha256
import http.client
import io
import json
from pathlib import Path
import sys
from tempfile import TemporaryDirectory
import unittest
from unittest.mock import patch
from urllib.error import HTTPError, URLError
from urllib.request import Request
from zipfile import ZipFile

_SCRIPT_DIR = str(Path(__file__).resolve().parent)
if _SCRIPT_DIR not in sys.path:
    sys.path.insert(0, _SCRIPT_DIR)

import check_reference
from check_reference import (
    BASE_RETRY_SECONDS,
    GRADLE_RETRY,
    MAX_BACKOFF_SECONDS,
    MAX_DOWNLOAD_ATTEMPTS,
    USER_AGENT,
    assemble_preview,
    download_with_retry,
    verify_release,
)
from reference import (
    MODULES,
    NEXT,
    NEXT_ONLY_MODULES,
    OUTPUT,
    STABLE,
    WEBSITE,
    attach_xml_attributes,
    card,
    connect_types,
    declarations,
    inspect_aar,
    title,
    verified_source,
    verify_pinned,
    verify_xml,
    xml_attributes,
)
from reference_catalog import ADPF, CATALOG, Entry, NEXT_XML_CONTRACTS, XML_CONTRACTS


class _BytesResponse:
    def __init__(self, payload):
        self.payload = payload

    def __enter__(self):
        return self

    def __exit__(self, *args):
        return False

    def read(self):
        return self.payload


def _http_error(code, retry_after=None, fp=None):
    headers = Message()
    if retry_after is not None:
        headers["Retry-After"] = str(retry_after)
    return HTTPError("https://repo.maven.apache.org/maven2/test", code, f"HTTP {code}", headers, fp)


def _write_aar(path, values_xml, r_txt):
    with ZipFile(path, "w") as archive:
        archive.writestr("res/values/values.xml", values_xml)
        archive.writestr("R.txt", r_txt)


class BinaryTest(unittest.TestCase):
    def test_jvm_bridge_and_synthetic_methods_are_not_documented(self):
        output = """Classfile jar:file:/fixtures/test.jar!/test/View.class
public class test.View
  flags: (0x0021) ACC_PUBLIC, ACC_SUPER
{
  public test.View();
    descriptor: ()V
    flags: (0x0001) ACC_PUBLIC
  public java.lang.String get();
    descriptor: ()Ljava/lang/String;
    flags: (0x0001) ACC_PUBLIC
  public java.lang.Object get();
    descriptor: ()Ljava/lang/Object;
    flags: (0x1041) ACC_PUBLIC, ACC_BRIDGE, ACC_SYNTHETIC
  public void access$100();
    descriptor: ()V
    flags: (0x1001) ACC_PUBLIC, ACC_SYNTHETIC
}
"""
        self.assertEqual(declarations(output), {"test.View": ["public View()", "public String get()"]})

    def test_nested_type_names_and_generic_arguments_survive(self):
        self.assertEqual(
            title("public void set(java.util.List<? super test.Section$Item>);"),
            "public void set(List<? super Section.Item>)",
        )

    def test_an_unrecognized_binary_is_not_silently_omitted(self):
        with self.assertRaises(ValueError):
            declarations("unexpected javap output")

    def test_a_cataloged_type_losing_public_visibility_is_an_error(self):
        output = """Classfile jar:file:/fixtures/test.jar!/mobi/parchment/widget/adapterview/CheckedItems.class
final class mobi.parchment.widget.adapterview.CheckedItems
  flags: (0x0030) ACC_FINAL, ACC_SUPER
{
  public int getCheckedCount();
    descriptor: ()I
    flags: (0x0001) ACC_PUBLIC
}
"""
        with self.assertRaisesRegex(ValueError, "Expected a public class or interface"):
            declarations(output)

    def test_ambiguous_signatures_are_rejected(self):
        member = "public void setMinLaneSize(int)"
        with self.assertRaises(ValueError):
            card("mobi.parchment.widget.adapterview.gridview.GridView", [member, member], "", NEXT, set())

    def test_source_link_is_to_the_declaring_file_of_a_nested_type(self):
        def load(path):
            self.assertEqual(path, "test/Section.java")
            return b"package test; public class Section { public enum Mode {} }"

        self.assertTrue(verified_source("test.Section$Mode", "library", STABLE, load)
                        .endswith("/src/main/java/test/Section.java"))
        with self.assertRaises(ValueError):
            verified_source("test.Section$Missing", "library", STABLE, load)

    def test_unknown_types_in_a_selected_signature_are_rejected(self):
        member = "public void accept(List<Widget.Mode>)"
        entries = {"Widget": {"members": [member]}}
        names = {"Widget": "mobi.parchment.Widget"}
        refs = {("mobi.parchment.Widget", member): {"mobi.parchment.Widget$Mode"}}
        with self.assertRaisesRegex(ValueError, "Undocumented types"):
            connect_types(entries, names, refs)
        names["Widget.Mode"] = "mobi.parchment.Widget$Mode"
        connect_types(entries, names, refs)
        self.assertEqual(entries["Widget"]["memberTypes"][member], ["Widget.Mode"])

    def test_inherited_only_subinterface_and_generic_supertypes(self):
        javap_output = """Classfile jar:file:/fixtures/test.jar!/mobi/parchment/widget/adapterview/masonrygridview/MasonryItemAspectRatios.class
public interface mobi.parchment.widget.adapterview.masonrygridview.MasonryItemAspectRatios extends mobi.parchment.widget.adapterview.ItemAspectRatios
  flags: (0x0601) ACC_PUBLIC, ACC_INTERFACE, ACC_ABSTRACT
{
}
Classfile jar:file:/fixtures/test.jar!/mobi/parchment/widget/adapterview/AsyncListAdapter.class
public abstract class mobi.parchment.widget.adapterview.AsyncListAdapter<T extends mobi.parchment.widget.adapterview.TileExposure> extends mobi.parchment.widget.adapterview.IncrementalAdapter implements mobi.parchment.widget.adapterview.StableIdLookup
  flags: (0x0421) ACC_PUBLIC, ACC_SUPER, ACC_ABSTRACT
{
  public int getCount();
    descriptor: ()I
    flags: (0x0001) ACC_PUBLIC
}
"""
        supertypes = {}
        parsed = declarations(javap_output, supertypes=supertypes)
        masonry = "mobi.parchment.widget.adapterview.masonrygridview.MasonryItemAspectRatios"
        adapter = "mobi.parchment.widget.adapterview.AsyncListAdapter"
        self.assertEqual(parsed[masonry], [])
        self.assertEqual(supertypes[masonry], ["mobi.parchment.widget.adapterview.ItemAspectRatios"])
        self.assertEqual(
            supertypes[adapter],
            [
                "mobi.parchment.widget.adapterview.IncrementalAdapter",
                "mobi.parchment.widget.adapterview.StableIdLookup",
            ],
        )

        # Empty class with neither members nor Parchment supertypes still fails closed.
        empty_class = """Classfile jar:file:/fixtures/test.jar!/mobi/parchment/Empty.class
public class mobi.parchment.Empty extends java.lang.Object
  flags: (0x0021) ACC_PUBLIC, ACC_SUPER
{
}
"""
        with self.assertRaisesRegex(ValueError, "No public or protected declarations"):
            declarations(empty_class, supertypes={})

        # Inherited-only entry requires at least one cataloged Parchment supertype.
        entries = {
            "MasonryItemAspectRatios": {"members": []},
            "ItemAspectRatios": {"members": ["public abstract float getItemAspectRatio(int)"]},
        }
        qualified = {
            "MasonryItemAspectRatios": masonry,
            "ItemAspectRatios": "mobi.parchment.widget.adapterview.ItemAspectRatios",
        }
        refs = {("mobi.parchment.widget.adapterview.ItemAspectRatios", "public abstract float getItemAspectRatio(int)"): set()}
        connect_types(entries, qualified, refs, supertypes)
        self.assertEqual(entries["MasonryItemAspectRatios"]["supertypes"], ["ItemAspectRatios"])

        orphan_entries = {"MasonryItemAspectRatios": {"members": []}}
        with self.assertRaisesRegex(ValueError, "No selected members or cataloged supertypes"):
            connect_types(orphan_entries, {"MasonryItemAspectRatios": masonry}, {}, supertypes)

    def test_xml_flags_and_shared_attributes_keep_their_declaring_owner(self):
        parsed = xml_attributes("""
            <resources>
              <declare-styleable name="Other"><attr name="parchment_gravity"/></declare-styleable>
              <declare-styleable name="Grid">
                <attr name="android:focusable"/>
                <attr name="parchment_gravity"><flag name="left" value="0x02"/></attr>
                <attr name="parchment_mode"><enum name="single" value="0"/></attr>
              </declare-styleable>
            </resources>
        """)
        self.assertEqual(
            parsed,
            {
                "parchment_gravity": {
                    "owner": "Grid",
                    "format": "flags",
                    "values": {"left": "0x02"},
                    "styleables": ["Grid", "Other"],
                },
                "parchment_mode": {
                    "owner": "Grid",
                    "format": "enum",
                    "values": {"single": "0"},
                    "styleables": ["Grid"],
                },
            },
        )
        with self.assertRaisesRegex(ValueError, "Missing XML"):
            xml_attributes('<resources><declare-styleable name="A"><attr name="parchment_missing"/></declare-styleable></resources>')
        with self.assertRaisesRegex(ValueError, "Cannot infer XML attribute format"):
            xml_attributes(
                '<resources><declare-styleable name="A"><attr name="parchment_mixed">'
                '<flag name="a" value="1"/><enum name="b" value="2"/></attr></declare-styleable></resources>'
            )
        with self.assertRaisesRegex(ValueError, "Duplicate attribute definition"):
            xml_attributes("""
                <resources>
                  <declare-styleable name="A"><attr name="parchment_gap" format="dimension"/></declare-styleable>
                  <declare-styleable name="B"><attr name="parchment_gap" format="dimension"/></declare-styleable>
                </resources>
            """)

    def test_verify_xml_rejects_r_txt_values_xml_attrs_xml_and_contract_mismatches(self):
        attrs_xml = b"""<resources>
            <declare-styleable name="ListView">
                <attr name="parchment_cellSpacing" format="dimension"/>
            </declare-styleable>
        </resources>"""
        r_txt = "int attr parchment_cellSpacing 0x7f010001\n"

        with TemporaryDirectory() as folder:
            root = Path(folder)
            good = root / "good.aar"
            _write_aar(good, attrs_xml, r_txt)
            with patch("reference.pinned_file", return_value=attrs_xml):
                self.assertEqual(
                    verify_xml(good, STABLE),
                    {
                        "parchment_cellSpacing": {
                            "owner": "ListView",
                            "format": "dimension",
                            "values": {},
                            "styleables": ["ListView"],
                        }
                    },
                )

            # R.txt missing a symbol declared in attrs.xml -> fail closed.
            missing_r = root / "missing_r.aar"
            _write_aar(missing_r, attrs_xml, "")
            with patch("reference.pinned_file", return_value=attrs_xml):
                with self.assertRaisesRegex(ValueError, "Packaged XML attributes differ"):
                    verify_xml(missing_r, STABLE)

            # values.xml differs from source attrs.xml -> fail closed.
            drifted_values = root / "drifted.aar"
            _write_aar(
                drifted_values,
                b"""<resources>
                    <declare-styleable name="ListView">
                        <attr name="parchment_cellSpacing" format="integer"/>
                    </declare-styleable>
                </resources>""",
                r_txt,
            )
            with patch("reference.pinned_file", return_value=attrs_xml):
                with self.assertRaisesRegex(ValueError, "Packaged XML attributes differ"):
                    verify_xml(drifted_values, STABLE)

            # Next channel with XML_CONTRACTS out of sync -> fail closed.
            with patch("reference.pinned_file", return_value=attrs_xml):
                with self.assertRaisesRegex(ValueError, "Update XML contracts"):
                    verify_xml(good, NEXT)

    def test_attach_xml_attributes_populates_shared_styleables_and_rejects_unknown_consumer(self):
        entries = {
            "AbstractAdapterView": {"name": "AbstractAdapterView"},
            "ListView": {"name": "ListView"},
            "GridView": {"name": "GridView"},
            "MasonryGridView": {"name": "MasonryGridView"},
        }
        attrs = {
            "parchment_reverseLayout": {
                "owner": "AbstractAdapterView",
                "format": "boolean",
                "values": {},
                "styleables": ["AbstractAdapterView"],
            },
            "parchment_cellSpacing": {
                "owner": "ListView",
                "format": "dimension",
                "values": {},
                "styleables": ["ListView", "MasonryGridView"],
            },
            "parchment_numberOfViewsPerCell": {
                "owner": "GridView",
                "format": "integer",
                "values": {},
                "styleables": ["GridView", "MasonryGridView"],
            },
        }
        attach_xml_attributes(entries, attrs)
        self.assertEqual(
            entries["MasonryGridView"]["sharedAttributes"],
            {"parchment_cellSpacing": "ListView", "parchment_numberOfViewsPerCell": "GridView"},
        )
        self.assertEqual(
            entries["ListView"]["sharedAttributes"],
            {"parchment_reverseLayout": "AbstractAdapterView"},
        )
        self.assertEqual(
            entries["GridView"]["sharedAttributes"],
            {"parchment_cellSpacing": "ListView", "parchment_reverseLayout": "AbstractAdapterView"},
        )

        bad_attrs = {
            "parchment_cellSpacing": {
                "owner": "ListView",
                "format": "dimension",
                "values": {},
                "styleables": ["ListView", "UnknownView"],
            }
        }
        with self.assertRaisesRegex(ValueError, "Undocumented styleable consumer UnknownView"):
            attach_xml_attributes({"ListView": {"name": "ListView"}}, bad_attrs)

        carousel_entries_stable = {"MaskedCarouselView": {"name": "MaskedCarouselView"}}
        carousel_entries_next = {"MaskedCarouselView": {"name": "MaskedCarouselView"}}
        carousel_attr = {
            "parchment_carouselPreset": {
                "owner": "MaskedCarouselView",
                "format": "enum",
                "values": {"hero": "0", "multiBrowse": "1"},
                "styleables": ["MaskedCarouselView"],
            }
        }
        attach_xml_attributes(carousel_entries_stable, carousel_attr, revision=STABLE)
        attach_xml_attributes(carousel_entries_next, carousel_attr, revision=NEXT)
        self.assertEqual(
            carousel_entries_stable["MaskedCarouselView"]["attributes"]["parchment_carouselPreset"]["description"],
            XML_CONTRACTS["carouselPreset"],
        )
        self.assertEqual(
            carousel_entries_next["MaskedCarouselView"]["attributes"]["parchment_carouselPreset"]["description"],
            NEXT_XML_CONTRACTS["carouselPreset"],
        )

    def test_a_source_or_release_mismatch_fails_closed(self):
        with patch("reference.pinned_file", return_value=b"original"):
            with self.assertRaisesRegex(ValueError, "Source differs"):
                verify_pinned(b"edited", NEXT, "Widget.java")
        with TemporaryDirectory() as folder:
            root = Path(folder)
            (root / f"parchment-{STABLE}.aar").write_bytes(b"unexpected payload")
            with self.assertRaisesRegex(ValueError, "Unverified published artifact"):
                verify_release(root, download=False)

    def test_inspect_aar_enforces_three_way_module_ownership(self):
        with TemporaryDirectory() as folder:
            root = Path(folder)
            jar_buf = io.BytesIO()
            with ZipFile(jar_buf, "w") as jar:
                jar.writestr("mobi/parchment/adpf/AdpfWorkloadHintSink.class", b"")
            aar = root / "adpf-release.aar"
            with ZipFile(aar, "w") as archive:
                archive.writestr("classes.jar", jar_buf.getvalue())
            for wrong_module in ("library", "recyclerview"):
                with self.assertRaisesRegex(ValueError, "Unexpected module"):
                    inspect_aar(aar, wrong_module, {}, {})

    def test_inspect_aar_skips_preview_only_classes_on_stable(self):
        with TemporaryDirectory() as folder:
            root = Path(folder)
            jar_buf = io.BytesIO()
            with ZipFile(jar_buf, "w") as jar:
                jar.writestr("mobi/parchment/widget/adapterview/DragRangeSelectController.class", b"")
                jar.writestr("mobi/parchment/widget/adapterview/ScrollAnimator.class", b"")
            aar = root / "library-3.1.0.aar"
            with ZipFile(aar, "w") as archive:
                archive.writestr("classes.jar", jar_buf.getvalue())
            with self.assertRaisesRegex(ValueError, "Missing Parchment classes"):
                inspect_aar(aar, "library", {}, {}, include_preview=False)


class ReferenceWorkflowTest(unittest.TestCase):
    def test_cache_key_covers_only_the_six_pinned_inputs(self):
        expected = {f"{name}-{STABLE}{suffix}" for _, name in MODULES for suffix in (".aar", "-sources.jar")}
        pins = json.loads((WEBSITE / "scripts/reference-sha256.json").read_text(encoding="utf-8"))
        self.assertEqual(pins, check_reference.CHECKSUMS)
        self.assertEqual(set(pins), expected)
        for digest in pins.values():
            self.assertRegex(digest, r"^[0-9a-f]{64}$")

    def test_reference_cache_is_isolated_and_only_successful_main_pushes_can_save_misses(self):
        workflow = (WEBSITE.parent / ".github/workflows/website.yml").read_text(encoding="utf-8")
        job = workflow.split("\n  reference:\n")[1].split("\n  examples:\n")[0]
        self.assertEqual(job.count("uses: actions/cache/"), 2)
        self.assertNotIn("restore-keys:", job)
        self.assertEqual(workflow.count("path: ${{ runner.temp }}/parchment-reference\n"), 2)
        restore, check = job.split("uses: actions/cache/restore@")
        check, save = check.split("uses: actions/cache/save@")
        self.assertIn("id: release", restore)
        self.assertIn("key: parchment-reference-v1-${{ hashFiles('website/scripts/reference-sha256.json') }}", check)
        self.assertIn("CACHE_HIT: ${{ steps.release.outputs.cache-hit }}", check)
        self.assertIn(
            "CACHE_MISS: ${{ steps.release.outputs.cache-primary-key != '' && steps.release.outputs.cache-matched-key == '' }}",
            check,
        )
        self.assertIn("node website/scripts/sources.mjs", check)
        self.assertIn('if [[ "$CACHE_HIT" == true ]]; then', check)
        self.assertIn('set -- --release-cache "$RUNNER_TEMP/parchment-reference"', check)
        self.assertIn(
            'elif [[ "$GITHUB_EVENT_NAME" == push && "$GITHUB_REF" == refs/heads/main && "$CACHE_MISS" == true ]]; then',
            check,
        )
        self.assertIn('set -- --seed-release-cache "$RUNNER_TEMP/parchment-reference"', check)
        self.assertIn('fi\n          python3 -B website/scripts/check_reference.py "$@"', check)
        self.assertIn(
            "if: >-\n"
            "          success() && github.event_name == 'push' && github.ref == 'refs/heads/main' &&\n"
            "          steps.release.outputs.cache-hit != 'true' && steps.release.outputs.cache-matched-key == '' &&\n"
            "          steps.release.outputs.cache-primary-key != ''\n",
            check,
        )
        self.assertIn("key: ${{ steps.release.outputs.cache-primary-key }}", save)


class ReleaseCacheTest(unittest.TestCase):
    def setUp(self):
        tmp = TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        self.cache = Path(tmp.name) / "cache"
        self.release = Path(tmp.name) / "release"
        self.release.mkdir()
        self.files = {name: name.encode() for name in check_reference.CHECKSUMS}
        pins = {name: sha256(data).hexdigest() for name, data in self.files.items()}
        patcher = patch.object(check_reference, "CHECKSUMS", pins)
        patcher.start()
        self.addCleanup(patcher.stop)
        self.requests = []

    def open(self, request, timeout):
        name = request.full_url.rsplit("/", 1)[1]
        self.assertTrue(request.full_url.startswith("https://repo.maven.apache.org/maven2/mobi/parchment/"))
        self.requests.append(name)
        return _BytesResponse(self.files[name])

    def fetch(self, **kwargs):
        verify_release(self.release, download=True, opener=self.open, sleep=self.fail, **kwargs)

    def seed(self, run=None):
        def download(url, **kwargs):
            return download_with_retry(url, opener=self.open, sleep=self.fail)

        with (
            patch("check_reference.download_with_retry", side_effect=download),
            patch("check_reference.assemble_preview"),
            patch("check_reference.subprocess.run", side_effect=run),
        ):
            check_reference.main(["--seed-release-cache", str(self.cache)])

    def test_failed_reference_check_cannot_leave_a_seed(self):
        def fail_check(command, **kwargs):
            if "--check" in command:
                raise RuntimeError("reference mismatch")

        with self.assertRaisesRegex(RuntimeError, "reference mismatch"):
            self.seed(fail_check)
        self.assertFalse(self.cache.exists())

    def test_warm_cache_supplies_only_verified_bytes_to_a_fresh_release(self):
        self.seed()
        self.assertCountEqual(self.requests, self.files)
        self.assertCountEqual((entry.name for entry in self.cache.iterdir()), self.files)
        with TemporaryDirectory() as folder:
            verify_release(Path(folder), download=True, cache=self.cache, opener=self.fail)
            for name, data in self.files.items():
                (self.cache / name).write_bytes(b"changed after verification")
                self.assertEqual((Path(folder) / name).read_bytes(), data)

    def test_cache_hit_still_builds_preview_and_checks_the_reference(self):
        self.seed()
        with (
            patch("check_reference.download_with_retry", side_effect=AssertionError("unexpected download")),
            patch("check_reference.assemble_preview") as assemble,
            patch("check_reference.subprocess.run") as run,
        ):
            check_reference.main(["--release-cache", str(self.cache)])
        assemble.assert_called_once()
        command = run.call_args.args[0]
        self.assertIn("--check", command)
        self.assertNotEqual(command[command.index("--stable") + 1], str(self.cache))

    def test_only_missing_corrupt_or_repinned_files_are_fetched_and_cache_is_read_only(self):
        self.seed()
        missing, corrupt, changed = self.requests[:3]
        (self.cache / missing).unlink()
        (self.cache / corrupt).write_bytes(b"wrong")
        self.files[changed] = b"repinned"
        check_reference.CHECKSUMS[changed] = sha256(self.files[changed]).hexdigest()
        self.requests.clear()
        self.fetch(cache=self.cache)
        self.assertCountEqual(self.requests, [missing, corrupt, changed])
        for name in (missing, corrupt, changed):
            self.assertEqual((self.release / name).read_bytes(), self.files[name])
        self.assertFalse((self.cache / missing).exists())
        self.assertEqual((self.cache / corrupt).read_bytes(), b"wrong")

    def test_skip_cache_links_even_to_valid_bytes(self):
        self.seed()
        linked = self.requests[0]
        target = self.cache / linked
        target.unlink()
        (self.release / linked).write_bytes(self.files[linked])
        try:
            target.symlink_to(self.release / linked)
        except OSError as error:
            if sys.platform != "win32":
                raise
            self.skipTest(str(error))
        self.requests.clear()
        self.fetch(cache=self.cache)
        self.assertEqual(self.requests, [linked])

    def test_corrupt_cache_never_substitutes_for_failed_download(self):
        self.seed()
        name = self.requests[0]
        (self.cache / name).write_bytes(b"unknown")
        with patch("check_reference.download_with_retry", side_effect=URLError("down")):
            with self.assertRaises(URLError):
                self.fetch(cache=self.cache)

    def test_bad_last_download_leaves_no_seed(self):
        self.fetch()
        self.files[self.requests[-1]] = b"tampered"
        with self.assertRaisesRegex(ValueError, "Unverified published artifact"):
            self.seed()
        self.assertFalse(self.cache.exists())

    def test_existing_directory_cannot_be_seeded(self):
        self.cache.mkdir()
        (self.cache / "unrelated").touch()
        with self.assertRaises(FileExistsError):
            self.seed()
        self.assertEqual(list(self.cache.iterdir()), [self.cache / "unrelated"])

    def test_unknown_pin_fails_before_fetch_or_cache_access(self):
        check_reference.CHECKSUMS.pop(f"parchment-{STABLE}.aar")
        with self.assertRaisesRegex(ValueError, "Unverified published artifact"):
            self.fetch(cache=self.cache)
        self.assertFalse(self.requests)

    def test_cache_modes_cannot_bypass_local_or_offline_checks(self):
        for mode in ("--release-cache", "--seed-release-cache"):
            for args in (["--offline"], ["--stable", str(self.release)]):
                with self.subTest(mode=mode, args=args), patch("sys.stderr", new=io.StringIO()):
                    with self.assertRaises(SystemExit) as error:
                        check_reference.main([mode, str(self.cache), *args])
                    self.assertEqual(error.exception.code, 2)


class CheckReferenceTest(unittest.TestCase):
    def test_offline_requires_stable_directory(self):
        with self.assertRaises(SystemExit) as ctx:
            with patch("sys.stderr", new=io.StringIO()):
                check_reference.main(["--offline"])
        self.assertEqual(ctx.exception.code, 2)

    def test_verify_release_rejects_missing_artifact(self):
        with TemporaryDirectory() as folder:
            with self.assertRaisesRegex(ValueError, "Missing published artifact"):
                verify_release(Path(folder), download=False)

    def test_download_with_retry_handles_429_5xx_and_fails_fast_on_404(self):
        self.assertEqual(MAX_DOWNLOAD_ATTEMPTS, 6)
        self.assertEqual(BASE_RETRY_SECONDS, 5.0)
        self.assertEqual(MAX_BACKOFF_SECONDS, 60.0)
        self.assertTrue(USER_AGENT.startswith("Parchment-Docs-Reference/"))

        sleeps = []
        seen_requests = []
        retried_fp = io.BytesIO(b"rate limited")
        outcomes = [_http_error(429, retry_after="7", fp=retried_fp), _http_error(503), _BytesResponse(b"ok")]

        def fake_open(request, timeout=60):
            self.assertIsInstance(request, Request)
            self.assertEqual(request.full_url, "https://repo.maven.apache.org/maven2/test")
            self.assertEqual(request.get_header("User-agent"), USER_AGENT)
            self.assertEqual(timeout, 60)
            seen_requests.append(request)
            outcome = outcomes.pop(0)
            if isinstance(outcome, Exception):
                raise outcome
            return outcome

        with patch("sys.stderr", new=io.StringIO()):
            payload = download_with_retry(
                "https://repo.maven.apache.org/maven2/test",
                opener=fake_open,
                sleep=sleeps.append,
                max_attempts=4,
                base_delay=3.0,
            )
        self.assertEqual(payload, b"ok")
        self.assertEqual(sleeps, [7.0, 6.0])
        self.assertEqual(len(seen_requests), 3)
        self.assertTrue(retried_fp.closed)

        # Clamp excessive Retry-After values.
        clamped_sleeps = []
        clamped = [_http_error(429, retry_after="999"), _BytesResponse(b"bounded")]
        with patch("sys.stderr", new=io.StringIO()):
            payload = download_with_retry(
                "https://repo.maven.apache.org/maven2/test",
                opener=lambda req, timeout=60: (_ for _ in ()).throw(clamped.pop(0))
                if isinstance(clamped[0], Exception)
                else clamped.pop(0),
                sleep=clamped_sleeps.append,
                max_attempts=2,
            )
        self.assertEqual(payload, b"bounded")
        self.assertEqual(clamped_sleeps, [120.0])

        # Permanent 404 fails immediately without sleeping.
        not_found_sleeps = []
        with self.assertRaises(HTTPError) as not_found:
            download_with_retry(
                "https://repo.maven.apache.org/maven2/missing",
                opener=lambda req, timeout=60: (_ for _ in ()).throw(_http_error(404)),
                sleep=not_found_sleeps.append,
                max_attempts=4,
            )
        not_found.exception.close()
        self.assertEqual(not_found_sleeps, [])

        # Default retry policy uses 6 attempts with bounded exponential backoff [5, 10, 20, 40, 60].
        exhausted_sleeps = []
        exhausted_requests = []

        def busy_open(request, timeout=60):
            self.assertIsInstance(request, Request)
            self.assertEqual(request.full_url, "https://repo.maven.apache.org/maven2/busy")
            self.assertEqual(request.get_header("User-agent"), USER_AGENT)
            self.assertEqual(timeout, 60)
            exhausted_requests.append(request)
            raise _http_error(429)

        with self.assertRaises(HTTPError) as exhausted:
            with patch("sys.stderr", new=io.StringIO()):
                download_with_retry(
                    "https://repo.maven.apache.org/maven2/busy",
                    opener=busy_open,
                    sleep=exhausted_sleeps.append,
                )
        exhausted.exception.close()
        self.assertEqual(len(exhausted_requests), 6)
        self.assertEqual(exhausted_sleeps, [5.0, 10.0, 20.0, 40.0, 60.0])

    def test_download_with_retry_parses_http_date_invalid_headers_and_midstream_errors(self):
        fixed_now = datetime(2026, 12, 13, 21, 0, 0, tzinfo=UTC)

        # Future HTTP-date Retry-After uses exact delta, and far-future is clamped to 120s.
        date_sleeps = []
        date_outcomes = [
            _http_error(429, retry_after="Sun, 13 Dec 2026 21:00:15 GMT"),
            _http_error(429, retry_after="Sun, 13 Dec 2026 21:10:00 GMT"),
            _BytesResponse(b"dated"),
        ]

        def date_open(req, timeout=60):
            self.assertIsInstance(req, Request)
            self.assertEqual(req.get_header("User-agent"), USER_AGENT)
            outcome = date_outcomes.pop(0)
            if isinstance(outcome, Exception):
                raise outcome
            return outcome

        with patch("sys.stderr", new=io.StringIO()):
            payload = download_with_retry(
                "https://repo.maven.apache.org/maven2/test",
                opener=date_open,
                sleep=date_sleeps.append,
                max_attempts=4,
                base_delay=4.0,
                now=fixed_now,
            )
        self.assertEqual(payload, b"dated")
        self.assertEqual(date_sleeps, [15.0, 120.0])

        # Past HTTP-date, negative number, and invalid Retry-After fall back to bounded exponential backoff.
        fallback_sleeps = []
        fallback_outcomes = [
            _http_error(429, retry_after="Sun, 13 Dec 2026 20:59:00 GMT"),
            _http_error(429, retry_after="-5"),
            _http_error(429, retry_after="not-a-date"),
            _BytesResponse(b"fallback"),
        ]
        with patch("sys.stderr", new=io.StringIO()):
            payload = download_with_retry(
                "https://repo.maven.apache.org/maven2/test",
                opener=lambda req, timeout=60: (_ for _ in ()).throw(fallback_outcomes.pop(0))
                if isinstance(fallback_outcomes[0], Exception)
                else fallback_outcomes.pop(0),
                sleep=fallback_sleeps.append,
                max_attempts=4,
                base_delay=3.0,
                now=fixed_now,
            )
        self.assertEqual(payload, b"fallback")
        self.assertEqual(fallback_sleeps, [3.0, 6.0, 12.0])

        # Transient URLError, TimeoutError, ConnectionError, and mid-stream IncompleteRead all retry.
        class _BrokenStreamResponse(_BytesResponse):
            def read(self):
                raise http.client.IncompleteRead(b"partial")

        stream_sleeps = []
        stream_outcomes = [
            URLError("dns glitch"),
            TimeoutError("timed out"),
            ConnectionResetError("reset by peer"),
            _BrokenStreamResponse(b""),
            _BytesResponse(b"recovered"),
        ]

        def stream_open(request, timeout=60):
            self.assertIsInstance(request, Request)
            self.assertEqual(request.get_header("User-agent"), USER_AGENT)
            outcome = stream_outcomes.pop(0)
            if isinstance(outcome, Exception):
                raise outcome
            return outcome

        with patch("sys.stderr", new=io.StringIO()):
            payload = download_with_retry(
                "https://repo.maven.apache.org/maven2/test",
                opener=stream_open,
                sleep=stream_sleeps.append,
                max_attempts=5,
                base_delay=1.0,
            )
        self.assertEqual(payload, b"recovered")
        self.assertEqual(stream_sleeps, [1.0, 2.0, 4.0, 8.0])

    def test_assemble_preview_uses_retry_wrapper_with_no_daemon_and_windows_branch(self):
        calls = []

        def fake_run(cmd, *, cwd, check):
            calls.append((cmd, cwd, check))

        preview = Path("/tmp/preview")
        assemble_preview(preview, offline=False, runner=fake_run, os_name="posix")
        assemble_preview(preview, offline=True, runner=fake_run, os_name="posix")
        assemble_preview(preview, offline=True, runner=fake_run, os_name="nt")

        self.assertEqual(
            calls[0],
            (
                [
                    "bash",
                    str(GRADLE_RETRY),
                    "--no-daemon",
                    "--max-workers=2",
                    ":library:assembleRelease",
                    ":recyclerview:assembleRelease",
                    ":adpf:assembleRelease",
                ],
                preview,
                True,
            ),
        )
        self.assertIn("--offline", calls[1][0])
        self.assertIn("--no-daemon", calls[1][0])
        self.assertEqual(
            calls[2],
            (
                [
                    "cmd.exe",
                    "/d",
                    "/s",
                    "/c",
                    "gradlew.bat",
                    "--no-daemon",
                    "--max-workers=2",
                    "--offline",
                    ":library:assembleRelease",
                    ":recyclerview:assembleRelease",
                    ":adpf:assembleRelease",
                ],
                preview,
                True,
            ),
        )


class PublishedDataTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.api = json.loads(OUTPUT.read_text(encoding="utf-8"))

    def test_curated_members_are_unique_and_every_contract_has_a_target(self):
        for channel, cards in self.api.items():
            names = [entry["name"] for entry in cards]
            types = {entry["name"]: entry for entry in cards}
            self.assertEqual(len(names), len(set(names)), channel)
            for entry in cards:
                with self.subTest(channel=channel, name=entry["name"]):
                    methods = entry["members"]
                    supertypes = entry.get("supertypes", [])
                    if methods:
                        self.assertTrue(entry["methodDescriptions"])
                    else:
                        self.assertTrue(supertypes)
                        self.assertTrue(any(types[parent]["members"] for parent in supertypes))
                    self.assertEqual(len(methods), len(set(methods)))
                    self.assertTrue(all(m.startswith(("public ", "protected ")) and "$" not in m for m in methods))
                    for method, description in entry["methodDescriptions"].items():
                        self.assertIn(method, methods)
                        self.assertTrue(description.strip())
                    path = entry["package"].replace(".", "/") + "/" + entry["name"].split(".")[0]
                    version = STABLE if channel == "stable" else NEXT
                    self.assertIn(f"/blob/{version}/", entry["source"])
                    self.assertTrue(entry["source"].endswith("/src/main/java/" + path + ".java"))
                    prefix = "Parchment Next preview. " if channel == "next" else ""
                    first_sentence = entry["blurb"].split(". ", 1)[0]
                    if not first_sentence.endswith((".", "!", "?")):
                        first_sentence += "."
                    meta = prefix + first_sentence
                    self.assertGreaterEqual(len(meta), 30, (channel, entry["name"], meta))
                    self.assertLessEqual(len(meta), 160, (channel, entry["name"], meta))
                    self.assertNotIn("…", entry["blurb"], (channel, entry["name"]))

    def test_both_versions_document_exactly_the_supported_async_subclass_hooks(self):
        expected = {
            "protected AsyncListAdapter(Executor)",
            "protected abstract long getStableId(T)",
            "protected abstract boolean areContentsTheSame(T, T)",
            "protected Object getChangePayload(T, T)",
        }
        for channel, entries in self.api.items():
            with self.subTest(channel=channel):
                hooks = {(entry["name"], method) for entry in entries for method in entry["members"]
                         if method.startswith("protected ")}
                self.assertEqual(hooks, {("AsyncListAdapter", method) for method in expected})
                adapter = next(entry for entry in entries if entry["name"] == "AsyncListAdapter")
                for method in expected:
                    self.assertTrue(adapter["methodDescriptions"][method].strip())

    def test_each_referenced_type_has_a_published_page_in_the_same_track(self):
        for channel, cards in self.api.items():
            types = {entry["name"]: entry for entry in cards}
            self.assertTrue(set(types["NestedFlingConnection"]["members"]) >= {
                "public abstract boolean start(int)", "public abstract int preScroll(int)",
                "public abstract int scroll(int, int)", "public abstract void stop()",
            })
            used = types["ParallaxOptions.Builder"]["memberTypes"]
            enums = {key for names in used.values() for key in names if key.startswith("ParallaxOptions.")}
            self.assertEqual(enums, {"ParallaxOptions." + name for name in (
                "Presentation", "Alignment", "Edges", "Gravity", "Fallback", "Seam", "Interior", "Curve",
            )})
            for item in cards:
                for member, targets in item.get("memberTypes", {}).items():
                    self.assertIn(member, item["members"])
                    self.assertFalse(set(targets) - set(types), (channel, member))
                    for name in targets:
                        self.assertIn(name, member)
                for parent in item.get("supertypes", ()):
                    self.assertIn(parent, types, (channel, item["name"], parent))

    def test_dynamic_supertypes_cover_adapters_views_and_subinterfaces(self):
        for channel in ("stable", "next"):
            types = {entry["name"]: entry for entry in self.api[channel]}
            with self.subTest(channel=channel):
                self.assertEqual(types["AsyncListAdapter"]["supertypes"], ["IncrementalAdapter", "StableIdLookup"])
                self.assertEqual(
                    types["SectionAdapter"]["supertypes"],
                    ["IncrementalAdapter", "StableIdLookup", "FixedItemExtentProvider", "ItemExtentProvider"],
                )
                self.assertEqual(types["PooledRowLayout"]["supertypes"], ["RowLifecycle"])
                connections = ["NestedFlingConnection"]
                if channel == "next":
                    connections.append("NestedTouchConnection")
                self.assertEqual(types["AndroidXNestedFling"]["supertypes"], connections)
                self.assertEqual(types["MasonryItemAspectRatios"]["members"], [])
                self.assertEqual(types["MasonryItemAspectRatios"]["supertypes"], ["ItemAspectRatios"])
                for view in (
                    "ListView",
                    "GridView",
                    "GridPatternView",
                    "MasonryGridView",
                    "JustifiedGridView",
                    "MaskedCarouselView",
                ):
                    self.assertEqual(types[view]["supertypes"], ["AbstractAdapterView"])
                self.assertEqual(types["StagedAdapter"]["supertypes"], ["TypedViewFactory"])
                self.assertEqual(types["AdpfWorkloadHintSink"]["supertypes"], ["WorkloadHintSink"])
                if channel == "next":
                    self.assertEqual(types["SpatialMotionPolicy"]["supertypes"], ["ItemMotionPolicy"])

    def test_attributes_and_shared_attributes_match_the_channel(self):
        all_xml_names = {"parchment_" + key for key in XML_CONTRACTS}
        next_only_xml_names = {
            "parchment_indicatorStyle",
            "parchment_indicatorActiveColor",
            "parchment_indicatorInactiveColor",
            "parchment_indicatorDotSize",
            "parchment_indicatorDotSpacing",
            "parchment_indicatorPillWidthMultiplier",
            "parchment_indicatorMaxVisibleDots",
            "parchment_indicatorCircular",
        }
        for channel, cards in self.api.items():
            types = {entry["name"]: entry for entry in cards}
            attributes = {}
            for card_entry in cards:
                for name, attribute in card_entry.get("attributes", {}).items():
                    self.assertEqual(attribute["owner"], card_entry["name"])
                    self.assertNotIn(name, attributes)
                    self.assertTrue(set(attribute["styleables"]) <= set(types))
                    self.assertTrue(attribute["description"])
                    attributes[name] = attribute
            for card_entry in cards:
                for name, owner in card_entry.get("sharedAttributes", {}).items():
                    self.assertIn(name, attributes)
                    self.assertEqual(attributes[name]["owner"], owner)
                    self.assertNotEqual(owner, card_entry["name"])
                    self.assertNotIn(name, card_entry.get("attributes", {}))
            if channel == "stable":
                self.assertEqual(len(attributes), 24, channel)
                self.assertEqual(set(attributes), all_xml_names - next_only_xml_names, channel)
            else:
                self.assertEqual(len(attributes), 32, channel)
                self.assertEqual(set(attributes), all_xml_names, channel)
                indicator_attrs = types["CarouselIndicatorView"]["attributes"]
                self.assertEqual(set(indicator_attrs), next_only_xml_names)
                self.assertEqual(
                    indicator_attrs["parchment_indicatorStyle"]["values"],
                    {
                        "worm": "0",
                        "expandingPill": "1",
                        "scrollingDots": "2",
                        "segmentedBar": "3",
                    },
                )
            corner = types["MaskedCarouselView"]["attributes"]["parchment_cardCornerRadius"]
            self.assertEqual(corner["owner"], "MaskedCarouselView")
            self.assertEqual(corner["format"], "dimension")
            preset = types["MaskedCarouselView"]["attributes"]["parchment_carouselPreset"]
            self.assertEqual(preset["owner"], "MaskedCarouselView")
            self.assertEqual(preset["format"], "enum")
            if channel == "stable":
                self.assertEqual(preset["values"], {"hero": "0", "multiBrowse": "1"})
                self.assertEqual(preset["description"], XML_CONTRACTS["carouselPreset"])
            else:
                self.assertEqual(
                    preset["values"],
                    {
                        "hero": "0",
                        "multiBrowse": "1",
                        "centeredHero": "2",
                        "uncontained": "3",
                        "fullScreen": "4",
                    },
                )
                self.assertEqual(preset["description"], NEXT_XML_CONTRACTS["carouselPreset"])
            self.assertEqual(
                types["MasonryGridView"]["sharedAttributes"],
                {
                    "parchment_cellSpacing": "ListView",
                    "parchment_numberOfViewsPerCell": "GridView",
                },
            )
            self.assertEqual(
                types["JustifiedGridView"]["sharedAttributes"],
                {"parchment_cellSpacing": "ListView"},
            )
            self.assertEqual(
                types["MaskedCarouselView"]["sharedAttributes"],
                {"parchment_cellSpacing": "ListView"},
            )
            self.assertEqual(len(types["ListView"]["sharedAttributes"]), 4)
            self.assertEqual(len(types["GridView"]["sharedAttributes"]), 16)
            self.assertEqual(len(types["GridPatternView"]["sharedAttributes"]), 16)

    def test_edge_case_exception_default_and_threading_contracts(self):
        for channel in ("stable", "next"):
            types = {entry["name"]: entry for entry in self.api[channel]}
            with self.subTest(channel=channel):
                follow = types["ListView"]["methodDescriptions"]["public void setFollowTailThreshold(int)"]
                self.assertIn("IllegalArgumentException", follow)
                self.assertIn("pixels", follow)

                min_lane = types["GridView"]["methodDescriptions"]["public void setMinLaneSize(int)"]
                self.assertIn("IllegalArgumentException", min_lane)
                self.assertIn("<= 0", min_lane)

                fixed_lane = types["GridView"]["methodDescriptions"]["public void setFixedLaneCount(int)"]
                self.assertIn("IllegalArgumentException", fixed_lane)
                self.assertIn("<= 0", fixed_lane)

                friction = types["AbstractAdapterView"]["methodDescriptions"]["public void setFlingFriction(float)"]
                self.assertIn("ViewConfiguration.getScrollFriction()", friction)
                self.assertIn("IllegalArgumentException", friction)

                restore_required = types["AbstractAdapterView"]["methodDescriptions"][
                    "public boolean isCheckedItemRestoreRequired()"
                ]
                self.assertIn("main thread", restore_required)

                restore_ids = types["AbstractAdapterView"]["methodDescriptions"][
                    "public void restoreCheckedItemIds(long[])"
                ]
                self.assertIn("main thread", restore_ids)
                self.assertIn("IllegalArgumentException", restore_ids)

                scrolled = types["OnScrollListener"]["methodDescriptions"][
                    "public abstract void onScrolled(AbstractAdapterView<?, ?>, int)"
                ]
                self.assertIn("UI thread", scrolled)
                self.assertIn("ScrollState.idle", scrolled)

                state_changed = types["OnScrollListener"]["methodDescriptions"][
                    "public abstract void onScrollStateChanged(AbstractAdapterView<?, ?>, ScrollState)"
                ]
                self.assertIn("UI thread", state_changed)
                self.assertIn("displacement", state_changed)

                pool = types["SharedRowPool"]["methodDescriptions"]["public SharedRowPool(int)"]
                self.assertIn("IllegalArgumentException", pool)

                span = types["GridSpanSizeLookup"]["methodDescriptions"][
                    "public abstract int getSpanSize(int, int)"
                ]
                self.assertIn("IllegalArgumentException", span)

                warmer_docs = types["AsyncPoolWarmer"]["methodDescriptions"]
                ctor_theme = warmer_docs["public AsyncPoolWarmer(Context, int, Executor)"]
                self.assertIn("NullPointerException", ctor_theme)
                self.assertIn("null for executor", ctor_theme)
                for signature in (
                    "public void warm(SharedRowPool, TypedViewFactory, int, int)",
                    "public void warm(AbstractAdapterView<?, ?>, TypedViewFactory, int, int)",
                    "public void warm(AbstractAdapterView<?, ?>, int, int)",
                ):
                    doc = warmer_docs[signature]
                    self.assertIn("Call on the main thread", doc, signature)
                    self.assertIn("off the main thread", doc, signature)
                    self.assertIn("on the main thread", doc, signature)
                    self.assertNotIn("unbound views for viewType on the main thread", doc, signature)
                    self.assertIn("NullPointerException", doc, signature)
                    self.assertIn("IllegalArgumentException", doc, signature)
                self.assertIn(
                    "IllegalStateException",
                    warmer_docs["public void warm(AbstractAdapterView<?, ?>, int, int)"],
                )

                matches_doc = types["WorkingRangeSnapshot"]["methodDescriptions"][
                    "public boolean matches(int, int, int, int, int, int, int, int, int, int, int)"
                ]
                self.assertIn(
                    "visible, display, preload, trailing and landing ranges followed by scrollDirection",
                    matches_doc,
                )

                # Phase 14 contracts: corner radius, AGSL masking, HWC parallax threading, blur, and ADPF.
                carousel_docs = types["MaskedCarouselView"]["methodDescriptions"]
                self.assertIn("IllegalArgumentException", carousel_docs["public void setCardCornerRadius(float)"])
                self.assertIn("API 33+", carousel_docs["public boolean isHardwareShaderMaskingActive()"])
                shader = carousel_docs["public boolean isHardwareShaderMaskingEnabled()"]
                if channel == "stable":
                    self.assertIn("Defaults to true", shader)
                else:
                    self.assertNotIn("Defaults to true", shader)
                    for term in ("outlines", "TVs", "low-RAM", "thermal throttling", "setHardwareShaderMaskingEnabled"):
                        self.assertIn(term, shader)

                recycler_parallax_docs = types["RecyclerParallaxView"]["methodDescriptions"]
                for signature in (
                    "public void setHardwareBackgroundPlaneEnabled(boolean)",
                    "public boolean isHardwareBackgroundPlaneEnabled()",
                    "public boolean isHardwareBackgroundPlaneActive()",
                ):
                    doc = recycler_parallax_docs[signature]
                    self.assertIn("UI thread", doc, signature)
                    self.assertIn("IllegalStateException", doc, signature)

                blur_docs = types["BlurEffects"]["methodDescriptions"]
                self.assertIn("NullPointerException", blur_docs["public static boolean apply(View, float)"])
                self.assertIn("IllegalArgumentException", blur_docs["public static boolean apply(View, float)"])
                self.assertIn("NullPointerException", blur_docs["public static void clear(View)"])

                downsampled_docs = types["BlurEffects.DownsampledBlur"]["methodDescriptions"]
                self.assertIn("IllegalArgumentException", downsampled_docs["public DownsampledBlur(float)"])
                draw_doc = downsampled_docs["public boolean draw(Canvas, View, float)"]
                self.assertIn("NullPointerException", draw_doc)
                self.assertIn("IllegalArgumentException", draw_doc)
                self.assertIn("RenderThread", draw_doc)
                self.assertIn("same draw pass", downsampled_docs["public void discard()"])
                self.assertIn("same draw pass", downsampled_docs["public void close()"])

                adpf = types["AdpfWorkloadHintSink"]
                self.assertEqual(adpf["group"], ADPF)
                self.assertIn("/adpf/src/main/java/mobi/parchment/adpf/AdpfWorkloadHintSink.java", adpf["source"])
                adpf_docs = adpf["methodDescriptions"]
                self.assertIn("API 36", adpf_docs["public static boolean isAvailable()"])
                self.assertIn("UI thread", adpf_docs["public static AdpfWorkloadHintSink create()"])
                self.assertIn(
                    "NullPointerException",
                    adpf_docs["public void notifyWorkloadIncrease(boolean, boolean, WorkloadHintSink.Reason)"],
                )
                self.assertEqual(
                    adpf["memberTypes"]["public void notifyWorkloadIncrease(boolean, boolean, WorkloadHintSink.Reason)"],
                    ["WorkloadHintSink.Reason"],
                )
                self.assertEqual(
                    types["AbstractAdapterView"]["memberTypes"]["public void setWorkloadHintSink(WorkloadHintSink)"],
                    ["WorkloadHintSink"],
                )
                self.assertEqual(
                    types["AbstractAdapterView"]["memberTypes"]["public WorkloadHintSink getWorkloadHintSink()"],
                    ["WorkloadHintSink"],
                )

    def test_next_gesture_controllers_use_the_collection_host(self):
        types = {entry["name"]: entry for entry in self.api["next"]}
        self.assertNotIn("CheckedItems", types)
        self.assertNotIn("CheckedItems", CATALOG)
        self.assertNotIn("public final CheckedItems getCheckedItems()", types["AbstractAdapterView"]["members"])
        self.assertNotIn("public static final float BASE_CAMERA_DISTANCE_DP", types["MotionTransform3D"]["members"])
        for name, extra, listener, requirement in (
            ("DragRangeSelectController", "", "OnRangeSelectListener", "stable IDs"),
            ("GridPinchZoomController", "int[], ", "OnColumnTierChangedListener", "adjustable lanes"),
        ):
            with self.subTest(name=name):
                callback = f"{name}.{listener}"
                signature = f"public static {name} attach(AbstractAdapterView<?, ?>, {extra}{callback})"
                controller = types[name]
                self.assertEqual([m for m in controller["members"] if " attach(" in m], [signature])
                self.assertEqual(controller["memberTypes"][signature], ["AbstractAdapterView", callback])
                doc = controller["methodDescriptions"][signature]
                for phrase in (requirement, "optional", "NullPointerException", "IllegalArgumentException"):
                    self.assertIn(phrase, doc)
                self.assertNotIn("CheckedItems", doc)
        for name in ("CardDeckTouchController", "CarouselAutoPlayController"):
            self.assertIn("detach()", types[name]["methodDescriptions"]["public void close()"])
        self.assertIn("OnCardDismissedListener", types["CardDeckTouchController"]["methodDescriptions"][
            "public void cancelActiveInteraction()"
        ])

    def test_next_programmatic_view_constructors_link_their_exact_enum_values(self):
        types = {entry["name"]: entry for entry in self.api["next"]}
        for name, values in (("Orientation", ("horizontal", "vertical")),
                             ("SnapPosition", ("center", "start", "end", "onScreen"))):
            self.assertEqual(types[name]["members"], [f"public static final {name} {v}" for v in values])
        for view in ("ListView", "GridView", "GridPatternView"):
            signature = f"public {view}(Context, Orientation, SnapPosition)"
            self.assertEqual(types[view]["memberTypes"][signature], ["Orientation", "SnapPosition"])
            self.assertIn("NullPointerException", types[view]["methodDescriptions"][signature])

    def test_next_touch_scroll_and_overload_contracts(self):
        types = {entry["name"]: entry for entry in self.api["next"]}
        self.assertEqual(types["NestedTouchConnection"]["members"], [
            "public abstract boolean dispatchNestedTouchScroll(int, int, int, int, int[], int[])"
        ])
        self.assertEqual(types["AbstractAdapterView"]["memberTypes"][
            "public void setNestedTouchConnection(NestedTouchConnection)"
        ], ["NestedTouchConnection"])
        self.assertIn("touch", types["AndroidXNestedFling"]["methodDescriptions"][
            "public static void install(AbstractAdapterView<?, ?>)"
        ])
        section = types["SectionAdapter"]["methodDescriptions"]
        self.assertIn("1024", section["public static final int DEFAULT_MAX_SAVED_COLLAPSED_KEYS"])
        self.assertIn("DEFAULT_MAX_SAVED_COLLAPSED_KEYS", section["public Bundle saveExpandedState()"])
        self.assertIn("IllegalArgumentException", section["public Bundle saveExpandedState(int)"])
        for owner, prefix, args in (
            ("AbstractAdapterView", "public void", "long"),
            ("WorkloadHintSink", "public default void", "boolean, long"),
        ):
            docs = types[owner]["methodDescriptions"]
            short = docs[f"{prefix} notifyGpuWorkloadIncrease()"]
            self.assertIn("unspecified", short)
            self.assertNotIn("IllegalArgumentException", short)
            self.assertIn("IllegalArgumentException", docs[f"{prefix} notifyGpuWorkloadIncrease({args})"])
        adpf = types["AdpfWorkloadHintSink"]["methodDescriptions"]
        self.assertIn("EPERM", adpf["public static final int RESULT_PERMISSION_DENIED"])
        self.assertIn("CPU", adpf["public static final int RESULT_NOT_SUPPORTED"])

    def test_shipped_3_1_0_features_and_unreleased_channel_boundary(self):
        def index(channel):
            return {item["name"]: item for item in self.api[channel]}

        stable, candidate = index("stable"), index("next")
        self.assertRegex(NEXT, r"^[a-f0-9]{40}$")
        self.assertRegex(STABLE, r"^\d+\.\d+\.\d+$")
        self.assertEqual(len(self.api["stable"]), 84)
        self.assertEqual(sum(len(item["members"]) for item in self.api["stable"]), 457)
        self.assertEqual(len(self.api["next"]), 134)
        self.assertEqual(sum(len(item["members"]) for item in self.api["next"]), 893)
        expected_next_only_types = {
            "Orientation",
            "SnapPosition",
            "NestedTouchConnection",
            "ItemMotionPolicy",
            "ItemMotionPose",
            "SpatialMotionPolicy",
            "MotionTransform3D",
            "CardTransformPresets",
            "ImageCropParallax",
            "DepthBackdropLayer",
            "DepthBackdropRenderer",
            "CardDeckTouchController",
            "CardDeckTouchController.SwipeDirection",
            "CardDeckTouchController.DismissedCard",
            "CardDeckTouchController.OnSwipeProgressListener",
            "CardDeckTouchController.OnCardDismissedListener",
            "CardDeckTouchController.OnCardUndoListener",
            "CardDeckTouchController.OnCardFocusListener",
            "MaskedCarouselView.OnCarouselItemMaskListener",
            "CarouselMaskAware",
            "CarouselIndicatorView",
            "CarouselIndicatorView.Style",
            "CarouselAutoPlayController",
            "CarouselAutoPlayController.LoopMode",
            "CarouselAutoPlayController.OnAutoPlayProgressListener",
            "MagneticSnapPolicy",
            "ScrollAnimator",
            "GridPinchZoomController",
            "GridPinchZoomController.OnColumnTierChangedListener",
            "GridPinchZoomController.OnPinchProgressListener",
            "DragRangeSelectController",
            "DragRangeSelectController.OnRangeSelectListener",
            "AsyncListAdapter.SubmitOutcome",
            "AsyncListAdapter.OnListSubmittedListener",
            "SectionAdapter.CollapseMode",
            "CollapsingChromeTracker",
            "CollapsingChromeTracker.OnChromeStateChangedListener",
            "FoldHingeBounds",
            "HingeSpanPolicy",
            "HapticDetentType",
            "HapticDetentConfig",
            "HapticDetentConfig.Builder",
            "HapticDetentController",
            "PrependAnchorPolicy",
            "OnPrependAnchorListener",
            "PlaybackFocusConfig",
            "PlaybackFocusConfig.Builder",
            "OnActivePlaybackItemListener",
            "PlaybackEligibilityPredicate",
            "ActivePlaybackFocusController",
        }
        self.assertEqual(len(expected_next_only_types), 50)
        self.assertEqual(set(candidate) - set(stable), expected_next_only_types)
        self.assertEqual(set(stable) - set(candidate), set())

        next_only_members = (
            ("ListView", "public ListView(Context, Orientation, SnapPosition)"),
            ("GridView", "public GridView(Context, Orientation, SnapPosition)"),
            ("GridPatternView", "public GridPatternView(Context, Orientation, SnapPosition)"),
            ("AbstractAdapterView", "public void clearRecycledViews()"),
            ("AbstractAdapterView", "public void setNestedTouchConnection(NestedTouchConnection)"),
            ("AbstractAdapterView", "public void setItemMotionPolicy(ItemMotionPolicy)"),
            ("AbstractAdapterView", "public ItemMotionPolicy getItemMotionPolicy()"),
            ("AbstractAdapterView", "public void refreshItemMotion()"),
            ("AbstractAdapterView", "public void setMagneticSnapPolicy(MagneticSnapPolicy)"),
            ("AbstractAdapterView", "public MagneticSnapPolicy getMagneticSnapPolicy()"),
            ("AbstractAdapterView", "public final void setMaxFlingItems(int)"),
            ("AbstractAdapterView", "public final int getMaxFlingItems()"),
            ("AbstractAdapterView", "public final void setTapToSnapEnabled(boolean)"),
            ("AbstractAdapterView", "public final boolean isTapToSnapEnabled()"),
            ("AbstractAdapterView", "public void setMaxSnapDurationMillis(int)"),
            ("AbstractAdapterView", "public int getMaxSnapDurationMillis()"),
            ("AbstractAdapterView", "public float getFlingFriction()"),
            (
                "AbstractAdapterView",
                "public void addOnCheckedItemsChangedListener(AbstractAdapterView.OnCheckedItemsChangedListener)",
            ),
            (
                "AbstractAdapterView",
                "public void removeOnCheckedItemsChangedListener(AbstractAdapterView.OnCheckedItemsChangedListener)",
            ),
            (
                "AsyncListAdapter",
                "public final void submitList(List<? extends T>, AsyncListAdapter.OnListSubmittedListener)",
            ),
            ("AbstractAdapterView", "public final void setFoldHingeBounds(FoldHingeBounds)"),
            ("AbstractAdapterView", "public final FoldHingeBounds getFoldHingeBounds()"),
            ("AbstractAdapterView", "public final void setHapticDetentConfig(HapticDetentConfig)"),
            ("AbstractAdapterView", "public final HapticDetentConfig getHapticDetentConfig()"),
            ("AbstractAdapterView", "public final void setPrependAnchorPolicy(PrependAnchorPolicy)"),
            ("AbstractAdapterView", "public final PrependAnchorPolicy getPrependAnchorPolicy()"),
            ("AbstractAdapterView", "public final void setOnPrependAnchorListener(OnPrependAnchorListener)"),
            (
                "AbstractAdapterView",
                "public ActivePlaybackFocusController observePlaybackFocus(PlaybackFocusConfig, OnActivePlaybackItemListener)",
            ),
            (
                "AbstractAdapterView",
                "public ActivePlaybackFocusController observePlaybackFocus(PlaybackFocusConfig, PlaybackEligibilityPredicate, OnActivePlaybackItemListener)",
            ),
            ("AbstractAdapterView", "public void setGpuWorkloadHintsEnabled(boolean)"),
            ("AbstractAdapterView", "public boolean isGpuWorkloadHintsEnabled()"),
            ("AbstractAdapterView", "public void notifyGpuWorkloadIncrease()"),
            ("AbstractAdapterView", "public void notifyGpuWorkloadIncrease(long)"),
            ("MaskedCarouselView", "public boolean isVertical()"),
            ("MaskedCarouselView", "public void setVertical(boolean)"),
            ("MaskedCarouselView", "public boolean isCircularScroll()"),
            ("MaskedCarouselView", "public void setCircularScroll(boolean)"),
            ("MaskedCarouselView", "public float getItemMaskParallaxFactor()"),
            ("MaskedCarouselView", "public void setItemMaskParallaxFactor(float)"),
            ("MaskedCarouselView", "public boolean isTapToFocusEnabled()"),
            ("MaskedCarouselView", "public void setTapToFocusEnabled(boolean)"),
            ("MaskedCarouselView", "public long focalOffsetForPosition(int)"),
            ("MaskedCarouselView", "public int getCurrentFocalPosition()"),
            ("MaskedCarouselView", "public MaskedCarouselView.OnCarouselItemMaskListener getOnCarouselItemMaskListener()"),
            ("MaskedCarouselView", "public void setOnCarouselItemMaskListener(MaskedCarouselView.OnCarouselItemMaskListener)"),
            ("MaskedCarouselView", "public boolean isFocalSnapEnabled()"),
            ("MaskedCarouselView", "public void setFocalSnapEnabled(boolean)"),
            ("MaskedCarouselView.Preset", "public static final MaskedCarouselView.Preset CENTERED_HERO"),
            ("MaskedCarouselView.Preset", "public static final MaskedCarouselView.Preset UNCONTAINED"),
            ("MaskedCarouselView.Preset", "public static final MaskedCarouselView.Preset FULL_SCREEN"),
            ("SectionAdapter", "public void setSectionExpanded(int, boolean)"),
            ("SectionAdapter", "public boolean isSectionExpanded(int)"),
            ("SectionAdapter", "public void setSectionCollapseMode(int, SectionAdapter.CollapseMode)"),
            ("SectionAdapter", "public SectionAdapter.CollapseMode getSectionCollapseMode(int)"),
            ("SectionAdapter", "public static final int DEFAULT_MAX_SAVED_COLLAPSED_KEYS"),
            ("SectionAdapter", "public Bundle saveExpandedState()"),
            ("SectionAdapter", "public Bundle saveExpandedState(int)"),
            ("SectionAdapter", "public void restoreExpandedState(Bundle)"),
            ("SectionScrubber", "public void setHapticDetentConfig(HapticDetentConfig)"),
            ("SectionScrubber", "public HapticDetentConfig getHapticDetentConfig()"),
            ("SectionScrubber", "public void setHapticHost(AbstractAdapterView<?, ?>)"),
            ("ShelfStateStore", "public static final int DEFAULT_MAX_SAVED_ENTRIES"),
            ("ShelfStateStore", "public ShelfStateStore(int)"),
            ("ShelfStateStore", "public int getMaxSavedEntries()"),
            ("SnapAlignment", "public static final SnapAlignment START"),
            ("SnapAlignment", "public static final SnapAlignment CENTER"),
            ("SnapAlignment", "public static final SnapAlignment END"),
            ("SnapAlignment", "public static SnapAlignment keyline(double, int)"),
            ("SnapAlignment", "public static SnapAlignment forHinge(FoldHingeBounds, int, int)"),
            ("SnapAlignment", "public double getViewportFraction()"),
            ("SnapAlignment", "public double getCellFraction()"),
            ("SnapAlignment", "public int getOffsetPx()"),
            ("WorkloadHintSink", "public default void notifyGpuWorkloadIncrease()"),
            ("WorkloadHintSink", "public default void notifyGpuWorkloadIncrease(boolean, long)"),
            ("AdpfWorkloadHintSink", "public static final int RESULT_PERMISSION_DENIED"),
            ("AdpfWorkloadHintSink", "public void notifyGpuWorkloadIncrease(boolean, long)"),
            ("AdpfWorkloadHintSink", "public int getGpuDispatchedHintCount()"),
            ("AdpfWorkloadHintSink", "public int getGpuAcceptedHintCount()"),
            ("AbstractAdapterView", "public boolean moveItem(int, int)"),
            ("PatternLayoutManager", "public boolean supportsPredictiveItemAnimations()"),
        )
        for owner, member in next_only_members:
            self.assertNotIn(member, stable[owner]["members"], ("stable", owner, member))
            self.assertIn(member, candidate[owner]["members"], ("next", owner, member))
            self.assertTrue(candidate[owner]["methodDescriptions"][member].strip(), ("next", owner, member))

        self.assertEqual(
            candidate["AsyncListAdapter.SubmitOutcome"]["members"],
            [
                "public static final AsyncListAdapter.SubmitOutcome COMMITTED",
                "public static final AsyncListAdapter.SubmitOutcome SUPERSEDED",
                "public static final AsyncListAdapter.SubmitOutcome REJECTED",
            ],
        )
        self.assertEqual(
            candidate["AsyncListAdapter.OnListSubmittedListener"]["members"],
            ["public abstract void onListSubmitted(AsyncListAdapter.SubmitOutcome)"],
        )
        self.assertIn("public Bundle saveState()", candidate["CardDeckTouchController"]["members"])
        self.assertIn("public void restoreState(Bundle)", candidate["CardDeckTouchController"]["members"])
        self.assertIn("public void setKeyboardControlEnabled(boolean)", candidate["CardDeckTouchController"]["members"])
        self.assertIn("public boolean isKeyboardControlEnabled()", candidate["CardDeckTouchController"]["members"])
        self.assertIn("public void setPauseOnFocus(boolean)", candidate["CarouselAutoPlayController"]["members"])
        self.assertIn("public boolean isPauseOnFocus()", candidate["CarouselAutoPlayController"]["members"])
        for type_name, expected_package in (
            ("DepthBackdropLayer", "mobi.parchment.widget.adapterview.backdrop"),
            ("DepthBackdropRenderer", "mobi.parchment.widget.adapterview.backdrop"),
            ("FoldHingeBounds", "mobi.parchment.widget.foldable"),
            ("HingeSpanPolicy", "mobi.parchment.widget.foldable"),
            ("HapticDetentType", "mobi.parchment.widget.haptics"),
            ("HapticDetentConfig", "mobi.parchment.widget.haptics"),
            ("HapticDetentConfig.Builder", "mobi.parchment.widget.haptics"),
            ("HapticDetentController", "mobi.parchment.widget.haptics"),
        ):
            self.assertEqual(candidate[type_name]["package"], expected_package, type_name)
        self.assertNotIn(
            "public static SnapAlignment snapAlignmentForHinge(FoldHingeBounds, int, int)",
            candidate["FoldHingeBounds"]["members"],
        )
        self.assertIn(
            "public static final boolean DEFAULT_PREFER_FOCUSED_ITEM",
            candidate["PlaybackFocusConfig"]["members"],
        )
        self.assertIn("public boolean isPreferFocusedItem()", candidate["PlaybackFocusConfig"]["members"])
        self.assertIn(
            "public PlaybackFocusConfig.Builder preferFocusedItem(boolean)",
            candidate["PlaybackFocusConfig.Builder"]["members"],
        )
        self.assertIn("public Bundle saveState()", candidate["GridPinchZoomController"]["members"])
        self.assertIn("public void restoreState(Bundle)", candidate["GridPinchZoomController"]["members"])
        self.assertIn("public void cancelSelection()", candidate["DragRangeSelectController"]["members"])
        self.assertEqual(
            candidate["ScrollAnimator"]["members"],
            [
                "public static final float MIN_FLING_FRICTION",
                "public static final float MAX_FLING_FRICTION",
                "public static final int MIN_SETTLE_DURATION_MS",
                "public static final int MAX_SETTLE_DURATION_MS",
                "public static final int DEFAULT_MAX_SNAP_DURATION_MS",
            ],
        )
        self.assertEqual(
            candidate["MaskedCarouselView.Preset"]["members"],
            [
                "public static final MaskedCarouselView.Preset HERO",
                "public static final MaskedCarouselView.Preset MULTI_BROWSE",
                "public static final MaskedCarouselView.Preset CENTERED_HERO",
                "public static final MaskedCarouselView.Preset UNCONTAINED",
                "public static final MaskedCarouselView.Preset FULL_SCREEN",
            ],
        )
        self.assertEqual(
            stable["MaskedCarouselView.Preset"]["members"],
            [
                "public static final MaskedCarouselView.Preset HERO",
                "public static final MaskedCarouselView.Preset MULTI_BROWSE",
            ],
        )
        self.assertIn("IllegalArgumentException", candidate["ShelfStateStore"]["methodDescriptions"]["public ShelfStateStore(int)"])
        self.assertIn("IllegalArgumentException", candidate["MagneticSnapPolicy"]["methodDescriptions"]["public MagneticSnapPolicy(int, float)"])
        self.assertIn("IllegalArgumentException", candidate["WorkloadHintSink"]["methodDescriptions"]["public default void notifyGpuWorkloadIncrease(boolean, long)"])
        self.assertIn("IllegalArgumentException", candidate["AdpfWorkloadHintSink"]["methodDescriptions"]["public void notifyGpuWorkloadIncrease(boolean, long)"])
        self.assertIn("NullPointerException", candidate["AbstractAdapterView"]["methodDescriptions"]["public final void setPrependAnchorPolicy(PrependAnchorPolicy)"])
        self.assertIn("NullPointerException", candidate["CardDeckTouchController"]["methodDescriptions"]["public void attach(AbstractAdapterView<?, ?>)"])
        self.assertIn("NullPointerException", candidate["CollapsingChromeTracker"]["methodDescriptions"][
            "public static CollapsingChromeTracker attach(AbstractAdapterView<?, ?>, float, float, float, CollapsingChromeTracker.OnChromeStateChangedListener)"
        ])

        promoted_3_1_0_types = {
            "TypedViewFactory",
            "StagedAdapter",
            "AsyncPoolWarmer",
            "WorkingRangeTier",
            "WorkingRangeSpec",
            "WorkingRangeSpec.Builder",
            "WorkingRangeSnapshot",
            "OnWorkingRangeListener",
            "WorkingRangeSubscription",
            "WorkloadHintSink",
            "WorkloadHintSink.Reason",
            "BlurEffects",
            "BlurEffects.DownsampledBlur",
            "AdpfWorkloadHintSink",
        }
        promoted_3_1_0_members = (
            ("AbstractAdapterView", "public void swapAdapter(ADAPTER, boolean)"),
            ("AbstractAdapterView", "public void setWorkingRangeSpec(WorkingRangeSpec)"),
            ("AbstractAdapterView", "public WorkingRangeSpec getWorkingRangeSpec()"),
            ("AbstractAdapterView", "public WorkingRangeSubscription observeWorkingRange(OnWorkingRangeListener)"),
            ("AbstractAdapterView", "public void setTouchPredictionEnabled(boolean)"),
            ("AbstractAdapterView", "public boolean isTouchPredictionEnabled()"),
            ("AbstractAdapterView", "public float getVisualDragPredictionOffsetPx()"),
            ("AbstractAdapterView", "public void setFlingLayerCachingEnabled(boolean)"),
            ("AbstractAdapterView", "public boolean isFlingLayerCachingEnabled()"),
            ("AbstractAdapterView", "public int getCachedFlingLayerCount()"),
            ("AbstractAdapterView", "public void setWorkloadHintSink(WorkloadHintSink)"),
            ("AbstractAdapterView", "public WorkloadHintSink getWorkloadHintSink()"),
            ("MaskedCarouselView", "public float getCardCornerRadius()"),
            ("MaskedCarouselView", "public void setCardCornerRadius(float)"),
            ("MaskedCarouselView", "public boolean isHardwareShaderMaskingEnabled()"),
            ("MaskedCarouselView", "public void setHardwareShaderMaskingEnabled(boolean)"),
            ("MaskedCarouselView", "public boolean isHardwareShaderMaskingActive()"),
            ("ParallaxView", "public void setHardwareBackgroundPlaneEnabled(boolean)"),
            ("ParallaxView", "public boolean isHardwareBackgroundPlaneEnabled()"),
            ("ParallaxView", "public boolean isHardwareBackgroundPlaneActive()"),
            ("RecyclerParallaxView", "public void setHardwareBackgroundPlaneEnabled(boolean)"),
            ("RecyclerParallaxView", "public boolean isHardwareBackgroundPlaneEnabled()"),
            ("RecyclerParallaxView", "public boolean isHardwareBackgroundPlaneActive()"),
            ("ShelfStateStore", "public <A extends Adapter> void bind(long, AbstractAdapterView<A, ?>, A, boolean)"),
        )
        bind_three = "public <A extends Adapter> void bind(long, AbstractAdapterView<A, ?>, A)"
        bind_four = "public <A extends Adapter> void bind(long, AbstractAdapterView<A, ?>, A, boolean)"

        for channel, types in (("stable", stable), ("next", candidate)):
            with self.subTest(channel=channel):
                self.assertIn("ParallaxView", types)
                self.assertIn("RecyclerParallaxView", types)
                adaptive = "public void setMinLaneSize(int)"
                self.assertIn(adaptive, types["GridView"]["members"])
                self.assertIn("pixel", types["GridView"]["methodDescriptions"][adaptive])
                self.assertIn(
                    "public boolean isCheckedItemRestoreRequired()",
                    types["AbstractAdapterView"]["members"],
                )
                self.assertIn(
                    "public void restoreCheckedItemIds(long[])",
                    types["AbstractAdapterView"]["members"],
                )
                self.assertNotIn("LayoutManager", types)
                self.assertNotIn("PatternLayoutManager.CommittedScenes", types)

                self.assertTrue(promoted_3_1_0_types <= set(types))
                self.assertEqual(types["StagedAdapter"]["supertypes"], ["TypedViewFactory"])
                self.assertEqual(types["AdpfWorkloadHintSink"]["supertypes"], ["WorkloadHintSink"])
                if channel == "next":
                    self.assertEqual(types["SpatialMotionPolicy"]["supertypes"], ["ItemMotionPolicy"])
                for owner, member in promoted_3_1_0_members:
                    self.assertIn(member, types[owner]["members"], (channel, owner, member))
                    self.assertTrue(types[owner]["methodDescriptions"][member].strip(), (channel, owner, member))
                self.assertIn(bind_three, types["ShelfStateStore"]["members"])
                self.assertNotEqual(
                    types["ShelfStateStore"]["methodDescriptions"][bind_three],
                    types["ShelfStateStore"]["methodDescriptions"][bind_four],
                )

        # Regression boundary: a feature added with stable=False is only expected on Next.
        preview_catalog = {
            **CATALOG,
            "FutureWidget": Entry("Layouts", "Preview-only type.", {}, stable=False),
        }
        stable_expected = {label for label, spec in preview_catalog.items() if spec.stable}
        next_expected = set(preview_catalog)
        self.assertNotIn("FutureWidget", stable_expected)
        self.assertIn("FutureWidget", next_expected)

    def test_snap_alignment_overloads_have_distinct_parameter_contracts(self):
        for channel in ("stable", "next"):
            snap = next(e for e in self.api[channel] if e["name"] == "SnapAlignment")
            docs = snap["methodDescriptions"]
            self.assertIn("viewport", docs["public SnapAlignment(double, double)"])
            self.assertIn("offset", docs["public SnapAlignment(double, double, int)"])

    def test_versions_and_artifacts_come_from_the_unified_manifest(self):
        manifest = json.loads((WEBSITE / "versions.json").read_text(encoding="utf-8"))
        self.assertEqual(STABLE, manifest["stable"]["version"])
        self.assertEqual(NEXT, manifest["next"]["commit"])
        self.assertEqual(
            MODULES,
            (
                ("library", manifest["artifacts"]["core"]),
                ("recyclerview", manifest["artifacts"]["bridge"]),
                ("adpf", manifest["artifacts"]["adpf"]),
            ),
        )
        self.assertEqual(NEXT_ONLY_MODULES, ())


if __name__ == "__main__":
    unittest.main()
