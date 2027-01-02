"""Check the build version, release notes, documentation manifest, and consumer installation examples."""

from __future__ import annotations

import argparse
import importlib.util
from pathlib import Path
import sys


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

from parchment_verify.manifest import BOM_CONSTRAINT_ARTIFACTS  # noqa: E402, F401
from parchment_verify.source_lex import (  # noqa: E402, F401
    split_top_level_commas,
    strip_comments_and_strings,
    strip_kotlin_comments,
)
from parchment_verify.version_builds import (  # noqa: E402, F401
    ARTIFACT_ID_ARG,
    BOM_CONSTRAINT_API,
    BOM_EXPECTED_ARTIFACTS,
    BOM_GRADLE_PROPERTY,
    COORDINATE_PART,
    HEADING,
    LAYOUT_COMPILER_ARCHIVES_NAME,
    LAYOUT_COMPILER_GROUP_ASSIGNMENT,
    LAYOUT_COMPILER_HARDCODED_GROUP,
    LAYOUT_COMPILER_HARDCODED_VERSION,
    LAYOUT_COMPILER_PLUGIN_ID,
    LAYOUT_COMPILER_VERSION_ASSIGNMENT,
    LINT_REGISTRY_ATTR,
    PUBLISHED_RELEASE,
    SAMPLE_VERSION_ASSIGNMENT,
    SAMPLE_VERSION_PROPERTY,
    VERSION,
    check_bom_build,
    check_documentation,
    check_layout_compiler_build,
    check_lint_build,
    check_readme_coordinates,
    check_sample_version,
    check_versions,
    check_website,
    extract_coordinates_calls,
    parse_artifacts,
    parse_module_artifact_id,
    parse_property,
    resolve_tag_commit,
    semver,
    split_kotlin_args,
    split_named_kotlin_arg,
)
from parchment_verify.version_catalog import (  # noqa: E402, F401
    CATALOG_ACCESSOR_PROPERTIES,
    CATALOG_FIND_BUNDLE_RE,
    CATALOG_FIND_LIBRARY_RE,
    CATALOG_FIND_PLUGIN_RE,
    CATALOG_FIND_VERSION_RE,
    CATALOG_LIBS_CHAIN_RE,
    CATALOG_SEGMENT_RE,
    CATALOG_SKIP_DIRS,
    _catalog_alias_segments,
    _match_catalog_chain,
    check_catalog_usage,
    check_version_catalog_usage,
    collect_gradle_catalog_sources,
)
from parchment_verify.version_dependabot import (  # noqa: E402, F401
    DEPENDABOT_REQUIRED_GRADLE_DIRS,
    _catalog_version_ref_groups,
    _format_ignore_rule,
    _parse_yaml_inline_list,
    _split_yaml_key_value,
    _strip_yaml_comment,
    _unquote_yaml_scalar,
    check_dependabot_config,
    check_dependabot_gradle_ignores,
    parse_dependabot_updates,
)


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("tag", nargs="?")
    root = Path(__file__).resolve().parents[1]
    try:
        published, release_date, artifacts = check_versions(
            (root / "gradle.properties").read_text(encoding="utf-8"),
            (root / "CHANGELOG.md").read_text(encoding="utf-8"),
            (root / "README.md").read_text(encoding="utf-8"),
            (root / "recyclerview/build.gradle.kts").read_text(encoding="utf-8"),
            (root / "recyclerview/README.md").read_text(encoding="utf-8"),
            (root / "adpf/build.gradle.kts").read_text(encoding="utf-8"),
            parser.parse_args(argv).tag,
            adpf_readme=(root / "adpf/README.md").read_text(encoding="utf-8"),
            layout_compiler_readme=(root / "layout-compiler/README.md").read_text(encoding="utf-8"),
        )
        check_sample_version((root / "sample/build.gradle.kts").read_text(encoding="utf-8"))
        check_layout_compiler_build((root / "layout-compiler/build.gradle.kts").read_text(encoding="utf-8"))
        check_bom_build((root / "bom/build.gradle.kts").read_text(encoding="utf-8"))
        check_lint_build((root / "lint/build.gradle.kts").read_text(encoding="utf-8"))
        check_website(root, (published, release_date), artifacts)
        check_version_catalog_usage(root)
        check_dependabot_gradle_ignores(root)
    except (ValueError, TypeError, KeyError, OSError) as error:
        parser.exit(1, f"{error}\n")


if __name__ == "__main__":
    main()
