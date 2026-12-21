# Refresh the Java reference

The site reads [api.json](../src/data/api.json) directly. Editing a guide or building the site does not require the Android SDK. Refresh this snapshot when the public API, release tag, source revision or reference text changes.

[reference.py](reference.py) reads the compiled classes inside each AAR. It runs the JDK’s `javap` to keep overloads, generic types, and cataloged Parchment supertypes, ignores synthetic and bridge methods, and checks the declaring package and type against Java sources. [reference_catalog.py](reference_catalog.py) selects developer-facing APIs and supplies version-aware introductions and short contracts. The full declaration is the key for each description, so overloads can have different guidance.

## Contract boundary

The reference lists supported application entry points. Each card describes the declarations selected in its own release, including protected subclass hooks where listed. Follow type links under a signature to inspect Parchment arguments, callbacks and return values. Types that extend or implement another cataloged Parchment type render an **Inherited API** section derived directly from `javap` supertypes (including marker subinterfaces such as `MasonryItemAspectRatios extends ItemAspectRatios`, which surface their inherited methods directly). Consuming views render a **Shared XML attributes** section linking to each attribute’s canonical `#attr-parchment_*` anchor on its declaring styleable. The complete Java-visible surface also contains historical implementation details; keep those in the separate compatibility review.

The generator fails closed on an undocumented Parchment type in a selected signature. It compares each selected type’s Java file with the pinned commit in [versions.json](../versions.json). It also compares the packaged `R.txt` and resource declarations (`res/values/values.xml`) with `attrs.xml`, including shared styleables, flags, and enum values. Search indexes method overloads (`#member-*`), fields (`#field-*`), and XML attributes (`#attr-parchment_*`) in disjoint anchor namespaces.

## Reproduce the CI check

Run from the repository root with Node 26, Python 3.11+, JDK 21 and the Android SDK available.

```sh
node website/scripts/sources.mjs
python3 -B website/scripts/check_reference.py
```

The check downloads the three published AARs (`parchment`, `parchment-recyclerview`, and `parchment-adpf`) and their source archives from Maven Central (with bounded retry/backoff on HTTP 429 and 5xx), verifies the pinned SHA-256 digests, builds the preview AARs from an isolated `git archive` of the exact `next.commit` using `scripts/gradle-with-maven-retry.sh --no-daemon`, and runs `reference.py --check`. It leaves the working tree and local Maven repository untouched. Pass `--write` to refresh `website/src/data/api.json`. With the published files and Gradle dependencies already cached, use `python3 -B website/scripts/check_reference.py --offline --stable "$STABLE_DIR"`.

The reference job keys its cache on [the six published filenames and SHA-256 pins](reference-sha256.json). A successful push check on `main` can create a cache on a miss. Pull requests and manual runs only read it. Each run still builds the preview and checks the reference.

To reuse published files locally, pass `--seed-release-cache DIR` once with a new directory outside the checkout. The script creates it after the check succeeds. On subsequent runs, pass `--release-cache DIR` to recheck each file against the current pins and fetch missing or invalid files from Central without modifying the cache. For a fully offline run, use `--offline --stable DIR`.

## Inputs for a manual refresh

Use Python 3.11 or later and put a JDK with `javap` on your path. No Python packages are required. The generator reads local artifacts and runs offline.

1. Set `STABLE_DIR` to a directory containing the published core, bridge, and ADPF AARs and matching sources JARs for `stable.version` in [versions.json](../versions.json). Keep Maven Central’s `<artifact>-<version>.aar` and `<artifact>-<version>-sources.jar` filenames matching `artifacts.core`, `artifacts.bridge`, and `artifacts.adpf` (for example, `parchment-3.1.0.aar`, `parchment-recyclerview-3.1.0.aar`, and `parchment-adpf-3.1.0.aar`).
2. Set `NEXT_DIR` to a checkout of the full commit in `next.commit` from [versions.json](../versions.json). Build its three preview release AARs (`:library`, `:recyclerview`, and `:adpf`) or use matching CI outputs. Verify the revision before generating links. Source links for a nested type point to the file containing the outer declaration.

## Generate and verify

Run from the repository root with both directory variables set. Skip the build step if the three preview AARs already exist at the paths shown.

```sh
(cd "$NEXT_DIR" && ./gradlew --no-daemon :library:assembleRelease :recyclerview:assembleRelease :adpf:assembleRelease)
python3 -B website/scripts/reference.py \
    --stable "$STABLE_DIR" \
    --next-core "$NEXT_DIR/library/build/outputs/aar/library-release.aar" \
    --next-bridge "$NEXT_DIR/recyclerview/build/outputs/aar/recyclerview-release.aar" \
    --next-adpf "$NEXT_DIR/adpf/build/outputs/aar/adpf-release.aar" \
    --next-source "$NEXT_DIR"
python3 -B -m unittest discover -s website/scripts -p '*_test.py' -v
```

Use `--check` on the generator command to detect differences without writing. Use `--output PATH` for a separate review copy. Review the generated diff and the stable and next pages together.

## Maintain the catalog

- Update `stable` in [versions.json](../versions.json) and publication checksums in [reference-sha256.json](reference-sha256.json) only after all published Maven artifacts ship. Pin `next.commit` in [versions.json](../versions.json) to a full commit hash before generating the next reference. Run `python3 -B scripts/check_version_consistency.py` and `python3 -B website/scripts/samples.py --check` to verify that the site labels, installation examples and both catalogs stay in sync.
- Add each intended type to `CATALOG`. Set `stable=True` when it ships. The generator checks the expected types separately in each artifact set and selects only members present in that version.
- Use a name for a shared public method contract and a short signature for overload-specific guidance. Subclass hooks require the full signature including `protected`, so unrelated implementation hooks stay out of the reference. A selector with `None` includes a self-explanatory declaration without a filler description. For a new contract, check the source, units, threading, callback order, default behavior, failure behavior and a relevant test.
- Add an example route for every new type in [api.mjs](../src/lib/api.mjs). Keep links on the same release and verify fragment targets exist in the built HTML. Document new custom attributes in `XML_CONTRACTS` and check the value format and shared consumers in the AAR.
- Keep [member-aliases.json](../src/data/member-aliases.json) fixed. It records the original `member-N` targets from before the move to named links. Reordering the generated declarations must keep each numbered link on its original overload or field.
- Update the version-bound tests when a feature reaches stable. Keep a regression case for a feature available only on the development branch. The reference covers selected developer entry points. A separate compatibility review should inspect the complete binary surface.
