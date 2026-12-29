"""Check resolved components, direct dependencies and artifacts independently."""

from pathlib import Path
import tempfile
import tomllib
import unittest

from verify_compose_consumer import BUNDLED_DIRECT_STDLIB, VERSION, expected_graph, verify_graph


CATALOG = Path(__file__).resolve().parents[1] / "examples/compose/gradle/libs.versions.toml"
VERSIONS = tomllib.loads(CATALOG.read_text(encoding="utf-8"))["versions"]
SCOPES = ("releaseCompileClasspath", "releaseRuntimeClasspath")


def coroutines_tables(compiler):
    stdlib = VERSIONS["coroutinesStdlib" if compiler == "bundled" else "kotlin"]
    direct_stdlib = BUNDLED_DIRECT_STDLIB if compiler == "bundled" else stdlib
    coroutines = VERSIONS["coroutines"]
    common = (
        ("mobi.parchment", "parchment", VERSION, "aar"),
        ("mobi.parchment", "parchment-coroutines", VERSION, "aar"),
        ("org.jetbrains", "annotations", "23.0.0", "jar"),
        ("org.jetbrains.kotlin", "kotlin-stdlib", stdlib, "jar"),
        ("org.jetbrains.kotlinx", "kotlinx-coroutines-bom", coroutines, None),
        ("org.jetbrains.kotlinx", "kotlinx-coroutines-core", coroutines, None),
        ("org.jetbrains.kotlinx", "kotlinx-coroutines-core-jvm", coroutines, "jar"),
    )
    dispatcher = ("org.jetbrains.kotlinx", "kotlinx-coroutines-android", coroutines, "jar")
    tables = {"components": [], "direct": [], "inputs": []}
    for scope in SCOPES:
        dependencies = common if scope == "releaseCompileClasspath" else (*common, dispatcher)
        for group, module, version, extension in sorted(dependencies):
            row = "\t".join((scope, group, module, version))
            tables["components"].append(row)
            if module == "parchment-coroutines":
                tables["direct"].append(row)
            elif module == "kotlin-stdlib":
                tables["direct"].append("\t".join((scope, group, module, direct_stdlib)))
            if extension:
                tables["inputs"].append(f"{row}\t/cache/{module}-{version}.{extension}")
    return tables


class ConsumerGraphTest(unittest.TestCase):
    def setUp(self):
        self.build = Path(self.enterContext(tempfile.TemporaryDirectory()))
        self.tables = coroutines_tables("bundled")

    def write(self, tables):
        for name, lines in tables.items():
            (self.build / f"{name}.tsv").write_text("\n".join(lines) + "\n", encoding="utf-8")

    def reject(self, name, lines):
        self.write(self.tables | {name: lines})
        with self.assertRaises(ValueError):
            verify_graph(self.build, "metadata", "bundled")

    def test_real_coroutines_graph_for_each_compiler_and_format(self):
        for compiler in ("bundled", "current"):
            self.write(coroutines_tables(compiler))
            for mode in ("metadata", "pom"):
                with self.subTest(compiler=compiler, mode=mode):
                    verify_graph(self.build, mode, compiler)

    def test_compose_formats_differ_only_in_the_bom_component(self):
        module = expected_graph("metadata", None)
        pom = expected_graph("pom", None)
        self.assertEqual(module["inputs"], pom["inputs"])
        self.assertEqual(module["direct"], pom["direct"])
        platform = [(scope, "androidx.compose", "compose-bom", VERSIONS["composeBom"]) for scope in SCOPES]
        self.assertCountEqual(module["components"], pom["components"] + platform)
        self.assertEqual([49, 82], [sum(row[0] == scope for row in module["components"]) for scope in SCOPES])
        self.assertEqual([27, 56], [sum(row[0] == scope for row in module["inputs"]) for scope in SCOPES])
        self.write({name: ["\t".join(row) for row in rows] for name, rows in module.items()})
        verify_graph(self.build, "metadata")
        with self.assertRaisesRegex(ValueError, "components"):
            verify_graph(self.build, "pom")

    def test_compose_checks_versions_scope_and_multiplicity_even_for_transitive_artifacts(self):
        tables = {name: ["\t".join(row) for row in rows] for name, rows in expected_graph("pom", None).items()}
        inputs = tables["inputs"]
        androidx_core = VERSIONS["androidxCore"]
        core = f"releaseRuntimeClasspath\tandroidx.core\tcore\t{androidx_core}\tcore-{androidx_core}.aar"
        self.assertEqual(2, inputs.count(core))
        for original, replacement in (
            (core, []), (core, [core, core]),
            (next(row for row in inputs if "\tsavedstate-android\t" in row), []),
            (core, [core.replace(androidx_core, "stale", 1)]),
            (core, [core.replace("Runtime", "Compile")]),
        ):
            index = inputs.index(original)
            changed = inputs[:index] + replacement + inputs[index + 1:]
            self.write(tables | {"inputs": changed})
            with self.subTest(replacement=replacement), self.assertRaisesRegex(ValueError, "inputs"):
                verify_graph(self.build, "pom")

    def test_unknown_mode_or_wrong_consumer_fails(self):
        self.write(self.tables)
        for mode, compiler in (("other", "bundled"), ("metadata", "other"), ("pom", "current"), ("pom", None)):
            with self.subTest(mode=mode, compiler=compiler), self.assertRaises(ValueError):
                verify_graph(self.build, mode, compiler)

    def test_missing_or_extra_bom_fails_even_when_every_artifact_is_present(self):
        components = self.tables["components"]
        for scope in SCOPES:
            with self.subTest(missing=scope):
                keep = [row for row in components if not (row.startswith(scope) and "-bom\t" in row)]
                self.reject("components", keep)
            with self.subTest(extra=scope):
                self.reject("components", sorted([*components, f"{scope}\tother\textra-bom\t1"]))

    def test_direct_core_dependency_cannot_mask_a_transitive_dependency(self):
        for scope in SCOPES:
            core = f"{scope}\tmobi.parchment\tparchment\t{VERSION}"
            with self.subTest(scope=scope):
                self.reject("direct", sorted([*self.tables["direct"], core]))

    def test_substituted_artifact_fails_at_unchanged_coordinates(self):
        lines = self.tables["inputs"]
        for index, row in enumerate(lines):
            with self.subTest(row=row):
                changed = row.replace("/cache/", "/cache/substitute-")
                self.reject("inputs", lines[:index] + [changed] + lines[index + 1:])

    def test_each_table_rejects_missing_duplicate_malformed_or_changed_rows(self):
        for name, lines in self.tables.items():
            first = lines[0]
            for replacement in (
                [], [first, first], [first.rsplit("\t", 1)[0]], [first + "\textra"],
                [first.replace("releaseCompileClasspath", "debugCompileClasspath")],
                [first.replace(VERSION, "stale", 1)],
            ):
                with self.subTest(table=name, replacement=replacement):
                    self.reject(name, replacement + lines[1:])
