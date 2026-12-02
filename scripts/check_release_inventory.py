"""Check that the signed inventories retain each Maven component from staging."""
import argparse
import json
from pathlib import Path


def check_components(seed, spdx, cyclonedx):
    expected = {component["purl"] for component in seed["components"]}
    if not expected:
        raise ValueError("Staging listed no Maven components")
    spdx_urls = {
        ref["referenceLocator"] for package in spdx["packages"]
        for ref in package.get("externalRefs", []) if ref["referenceType"] == "purl"
    }
    cdx_urls = {component.get("purl") for component in cyclonedx.get("components", [])}
    for name, found in (("SPDX", spdx_urls), ("CycloneDX", cdx_urls)):
        missing = expected - found
        if missing:
            raise ValueError(f"{name} omits {', '.join(sorted(missing))}")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("bundle", type=Path)
    args = parser.parse_args()

    def read(name):
        return json.loads((args.bundle / name).read_text(encoding="utf-8"))

    try:
        spdx = read("parchment.sbom.spdx.json")
        cdx = read("parchment.sbom.cdx.json")
        for artifact in ("parchment", "parchment-recyclerview"):
            check_components(read(f"{artifact}-components.cdx.json"), spdx, cdx)
    except ValueError as error:
        parser.exit(1, f"{error}\n")
