# SPDX-License-Identifier: Apache-2.0
# Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.
"""Single source of truth for Parchment's published Maven artifacts (compat re-export)."""
from __future__ import annotations

import importlib.util
from pathlib import Path
import sys


def _bootstrap_parchment_verify() -> None:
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

from parchment_verify.manifest import (  # noqa: E402, F401
    ALL_ARTIFACTS,
    BOM_ARTIFACT,
    BOM_CONSTRAINT_ARTIFACTS,
    COMPANION_ARTIFACTS,
    DEFAULT_COMPANION_SUFFIXES,
    LAYOUT_COMPILER_MARKER,
    MAVEN_GROUP_ID,
    NO_MARKER_SENTINEL,
    PUBLISHED_ARTIFACTS,
    ArtifactSpec,
    PluginMarkerSpec,
    all_artifact_for_id,
    all_artifact_for_module,
    artifact_for_id,
    artifact_for_module,
    default_plugin_artifact,
    local_publish_tasks_by_build,
    main,
    module_names,
    packaging_rules_by_suffix,
    product_names,
    stage_cleanup_globs,
    stage_rows,
    validate_manifest,
)

if __name__ == "__main__":
    raise SystemExit(main())
