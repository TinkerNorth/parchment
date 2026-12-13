# Refresh the Java reference

The site reads [api.json](../src/data/api.json) directly. Editing a guide or building the site does not require the Android SDK. Refresh this snapshot when the public API, release tag, source revision or reference text changes.

[reference.py](reference.py) reads the compiled classes inside each AAR. It runs the JDK’s `javap` to keep overloads and generic types, ignores synthetic and bridge methods and checks the declaring package and type against Java sources. [reference_catalog.py](reference_catalog.py) selects developer-facing APIs and supplies version-aware introductions and short contracts. The full declaration is the key for each description, so overloads can have different guidance.

## Inputs

Use Python 3.9 or later and put a JDK with `javap` on your path. No Python packages are required. The generator reads local artifacts and runs offline.

1. Set `STABLE_DIR` to a directory containing the published core and bridge AARs and matching sources JARs for `stable.version` in [versions.json](../versions.json). Keep Maven Central’s `<artifact>-<version>.aar` and `<artifact>-<version>-sources.jar` filenames matching `artifacts.core` and `artifacts.bridge` (for example, `parchment-2.4.0.aar` and `parchment-recyclerview-2.4.0.aar`).
2. Set `NEXT_DIR` to a checkout of the full commit in `next.commit` from [versions.json](../versions.json). Build its two release AARs or use matching CI outputs. Verify the revision before generating links. Source links for a nested type point to the file containing the outer declaration.

## Generate and verify

Run from the repository root with both directory variables set. Skip the build step if the two AARs already exist at the paths shown.

```sh
(cd "$NEXT_DIR" && ./gradlew :library:assembleRelease :recyclerview:assembleRelease)
python3 -B website/scripts/reference.py \
    --stable "$STABLE_DIR" \
    --next-core "$NEXT_DIR/library/build/outputs/aar/library-release.aar" \
    --next-bridge "$NEXT_DIR/recyclerview/build/outputs/aar/recyclerview-release.aar" \
    --next-source "$NEXT_DIR"
python3 -B website/scripts/reference_test.py
```

Use `--check` on the generator command to detect differences without writing. Use `--output PATH` for a separate review copy. Review the generated diff and the stable and next pages together.

## Maintain the catalog

- Update `stable` in [versions.json](../versions.json) only after both Maven artifacts ship. Pin `next.commit` in [versions.json](../versions.json) to a full commit hash before generating the next reference. Run `python3 -B scripts/check_version_consistency.py` and `python3 -B website/scripts/samples.py --check` to verify that the site labels, installation examples and both catalogs stay in sync.
- Add each intended type to `CATALOG`. Set `stable=True` when it ships. The generator checks the expected types separately in each artifact set and selects only members present in that version.
- Use a name for a shared public method contract and a short signature for overload-specific guidance. Subclass hooks require the full signature including `protected`, so unrelated implementation hooks stay out of the reference. A selector with `None` includes a self-explanatory declaration without a filler description. For a new contract, check the source, units, failure behavior and a relevant test.
- Update the version-bound tests when a feature reaches stable. Keep a regression case for a feature available only on the development branch. The reference covers selected developer entry points. A separate compatibility review should inspect the complete binary surface.
