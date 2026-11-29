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

- The `library` module and its consumer ProGuard rules.
- The build and CI configuration in this repository (a compromised build
  is a compromised artifact).

Out of scope:

- The `sample` app. It is a demo, ships nowhere, and loads images from a
  third-party host over HTTPS purely for illustration.
- Bugs that need a malicious adapter in the host app. The library trusts
  its adapter the way `ListView` does.

---

## Supported versions

| Version | Supported |
|---|---|
| 2.x releases of `mobi.parchment:parchment` | Yes. Include the affected version in your report. |
| `1.6.x` (2014) | No. Unmaintained; upgrade to the current 2.x release |

---

## How CI prevents vulnerable code from shipping

**On every PR** (blocking):

- External GitHub Actions and reusable workflows are pinned to 40-character commit SHAs.
- Allowlist entries in `.security/allowlist.yaml` require a reason, owner and an expiry within 90 days.
- Dependency review: GitHub advisory DB (PR-only).
- OSV-Scanner checks the resolved Maven coordinates in the runtime lockfiles.
- Gitleaks: secret scanning over the full history.
- CodeQL: `java-kotlin`, security-extended + security-and-quality packs.
- Gradle wrapper validation (checksums of `gradle-wrapper.jar` and the
  pinned distribution).

Dependabot opens weekly PRs for Gradle dependencies and GitHub Actions.

---

## Release verification

Maven Central carries the signed AAR, sources, Javadocs, and POM. The GitHub
releases through 2.2.0 carry the AAR. The workflow prepared for 2.3.0 also
attaches the POM, SHA-256 checksums, SPDX and CycloneDX inventories, Sigstore
bundles, and SLSA provenance. Each pull request rehearses the signing process
with a temporary key. The release run signs on the version tag and checks the
staged files against the Maven publication. Published versions are listed in
[Maven Central metadata](https://repo.maven.apache.org/maven2/mobi/parchment/parchment/maven-metadata.xml).

For a release that includes Sigstore bundles, download the AAR and its
matching `.sigstore.json` from the GitHub release. Set `tag` to the bare
release version and run the following command from their directory.

```sh
aar="parchment-${tag}.aar"
cosign verify-blob \
  --bundle "${aar}.sigstore.json" \
  --certificate-identity "https://github.com/TinkerNorth/parchment/.github/workflows/_release_harden.yml@refs/tags/${tag}" \
  --certificate-oidc-issuer https://token.actions.githubusercontent.com \
  "$aar"
```

Gradle dependency verification metadata is generated locally. See
[the contributor guide](CONTRIBUTING.md#gradle-dependency-verification-gradleverification-metadataxml)
for the regeneration command.
