# Security policy: Parchment

Parchment is an Android UI library with no network, storage, or permission
surface of its own. CI builds each release from the approved version tag
and scans the runtime dependencies on every pull request.

---

## Reporting a vulnerability

Report suspected vulnerabilities privately by email to `security@tinkernorth.com`.
Include the affected release tag or commit, reproduction steps, and impact.
A PGP key is available on request.

### Response SLA

| Severity | Triage acknowledgement | Initial assessment | Fix target |
|---|---|---|---|
| Critical (CVSS >= 9.0) | 1 business day | 3 business days | 14 days, coordinated disclosure |
| High (CVSS 7.0-8.9)    | 2 business days | 5 business days | 30 days |
| Medium / Low           | 5 business days | 10 business days | next minor release |

If we miss the SLA, you may publish 90 days after the original report
date regardless. We'd rather know than not know.

### Scope

In scope:

- The core `library` module (`mobi.parchment:parchment`), its consumer ProGuard
  rules, bundled ART baseline profiles, and the embedded `:lint` Android Lint
  detectors (`lint/`, shipped in AARs via `lintPublish`).
- The published optional companion artifacts:
  - `:recyclerview` (`mobi.parchment:parchment-recyclerview`).
  - `:adpf` (`mobi.parchment:parchment-adpf`), including its pure-C11 JNI bridge
    (`libparchment_adpf.so`) and dynamic `dlsym` ADPF session binding.
  - `:layout-compiler` (`mobi.parchment:parchment-layout-compiler`, Gradle
    plugin `mobi.parchment.layout-compiler`), including its XXE-hardened SAX XML
    parser (`DOCTYPE` / external-entity rejection) and build-time code generator.
- Source-staged pre-release modules in this repository (`:parchment-compose`,
  `:parchment-compose-native`, `:parchment-coroutines`, and `:bom`). Report
  suspected issues privately before Maven Central promotion.
- The build, signing, and CI configuration in this repository (a compromised
  build is a compromised artifact).

Out of scope:

- The `:sample` and `examples/compose/showcase` demo apps and test fixtures.
  They bundle artwork by default. The optional
  [USB artwork mode](docs/USAGE.md#serving-sample-artwork-over-usb) loads images
  from a developer-controlled loopback server in debug builds.
- Bugs that need a malicious adapter in the host app. The library trusts
  its adapter the way `ListView` does.

---

## Supported versions

| Version | Supported |
|---|---|
| 3.x releases of `mobi.parchment:parchment` | Yes. Include the affected version in your report. |
| `2.x` and `1.6.x` (2014) | No. Upgrade to the current 3.x release. |

For a suspected vulnerability involving the optional companion artifacts
(`mobi.parchment:parchment-recyclerview`, `mobi.parchment:parchment-adpf`, or
`mobi.parchment:parchment-layout-compiler`), the embedded `:lint` checks, or
the source-staged pre-release modules (`:parchment-compose`,
`:parchment-compose-native`, `:parchment-coroutines`, `:bom`), use the same
private reporting channel and include the module, core, and relevant AndroidX,
NDK, Kotlin, or Gradle versions. The support commitment above covers the core
artifact. The optional companion and source-staged pre-release modules have no
separate maintenance commitment in this policy.

---

## How CI prevents vulnerable code from shipping

**On every PR** (blocking):

- External GitHub Actions and reusable workflows are pinned to 40-character commit SHAs.
- Allowlist entries in `.security/allowlist.yaml` require a reason, owner and an expiry within 90 days.
- Dependency review: GitHub advisory DB (PR-only).
- OSV-Scanner scans the repository recursively (`osv_scan_paths: .`), checking
  the resolved Maven coordinates in the runtime lockfiles alongside
  `website/package-lock.json`.
- Gitleaks: secret scanning over the full history.
- CodeQL: `java-kotlin`, security-extended + security-and-quality packs.
- Gradle wrapper validation (checksums of `gradle-wrapper.jar` and the
  pinned distribution).

Dependabot opens weekly PRs for Gradle dependencies, GitHub Actions, and `npm`
dependencies under `/website`.

---

## Release verification

Maven Central carries the signed primary archive (`.aar`/`.jar`), `-sources.jar`,
`-javadoc.jar`, and `.pom` for `mobi.parchment:parchment` (starting with 2.4.0,
also `mobi.parchment:parchment-recyclerview`; and starting with 3.1.0, also
`mobi.parchment:parchment-adpf` and `mobi.parchment:parchment-layout-compiler`,
plus the Gradle plugin marker POM
`mobi.parchment.layout-compiler:mobi.parchment.layout-compiler.gradle.plugin`).
On GitHub Releases, releases through 2.2.0 carry the core AAR; 2.3.0 added the
POM, `SHA256SUMS`, SPDX and CycloneDX inventories, Sigstore bundles
(`.sigstore.json`), and SLSA provenance (`parchment.intoto.jsonl`); 2.4.0
attached the AAR, POM, component inventory, checksums, and per-file
`.sigstore.json` Sigstore bundles for both `parchment` and
`parchment-recyclerview`; 3.0.0 added `-sources.jar` and `-javadoc.jar` (and
their `.sigstore.json` bundles) for both modules; and 3.1.0 attached the
primary `.aar`/`.jar`, `-sources.jar`, `-javadoc.jar`, `.pom`, component inventory,
checksums, and per-file `.sigstore.json` Sigstore bundles across all four
modules (`parchment`, `parchment-recyclerview`, `parchment-adpf`, and
`parchment-layout-compiler`) plus the
`mobi.parchment.layout-compiler.gradle.plugin` marker POM (and its
`.sigstore.json` bundle) alongside the combined SPDX/CycloneDX SBOMs and SLSA
provenance.

The 3.2.0 rehearsal adds the Compose bridge, native Compose, coroutines and BOM
to those four modules. It includes Gradle module metadata for all eight modules
and the plugin marker POM. Pull requests that run the full Android workflow
rehearse signing with a temporary key. Documentation-only checks skip this step.

On a version tag, the release workflow signs the files, verifies `SHA256SUMS`
and the component inventories, and compares rebuilt Maven files byte for byte
before publication. It checks the published files on Maven Central before
completing the GitHub release.
Published versions are listed in
[core Maven Central metadata](https://repo.maven.apache.org/maven2/mobi/parchment/parchment/maven-metadata.xml),
[bridge Maven Central metadata](https://repo.maven.apache.org/maven2/mobi/parchment/parchment-recyclerview/maven-metadata.xml),
[ADPF Maven Central metadata](https://repo.maven.apache.org/maven2/mobi/parchment/parchment-adpf/maven-metadata.xml),
[layout compiler Maven Central metadata](https://repo.maven.apache.org/maven2/mobi/parchment/parchment-layout-compiler/maven-metadata.xml),
and [layout compiler plugin marker metadata](https://repo.maven.apache.org/maven2/mobi/parchment/layout-compiler/mobi.parchment.layout-compiler.gradle.plugin/maven-metadata.xml).

For a release that includes Sigstore bundles (2.3.0 and later), download the
artifact (for example `parchment-${tag}.aar`, `parchment-recyclerview-${tag}.aar`,
`parchment-adpf-${tag}.aar`, `parchment-layout-compiler-${tag}.jar`,
`mobi.parchment.layout-compiler.gradle.plugin-${tag}.pom`, or `SHA256SUMS`) and
its matching `.sigstore.json` from the GitHub release. Set `tag` to the bare
release version and run the following command from their directory.

```sh
file="parchment-${tag}.aar" # or "parchment-recyclerview-${tag}.aar", "parchment-adpf-${tag}.aar", "parchment-layout-compiler-${tag}.jar", "mobi.parchment.layout-compiler.gradle.plugin-${tag}.pom", or "SHA256SUMS"
cosign verify-blob \
  --bundle "${file}.sigstore.json" \
  --certificate-identity "https://github.com/TinkerNorth/parchment/.github/workflows/_release_harden.yml@refs/tags/${tag}" \
  --certificate-oidc-issuer https://token.actions.githubusercontent.com \
  "$file"
```

Gradle dependency verification metadata is generated locally. See
[the contributor guide](CONTRIBUTING.md#gradle-dependency-verification-gradleverification-metadataxml)
for the regeneration command.
