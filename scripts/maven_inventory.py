"""Write the Maven components inside the release for the fleet's SBOM cataloger."""
import argparse
import hashlib
import json
from pathlib import Path
from urllib.parse import quote
import xml.etree.ElementTree as ET


def component(group, artifact, version):
    return {
        "type": "library",
        "group": group,
        "name": artifact,
        "version": version,
        "purl": f"pkg:maven/{quote(group, safe='')}/{quote(artifact, safe='')}@{quote(version, safe='')}",
    }


def inventory(pom_path, aar_path, lock_path):
    pom = ET.parse(pom_path).getroot()
    library = component(*(pom.find(f"{{*}}{field}").text for field in ("groupId", "artifactId", "version")))
    library["purl"] += "?type=aar"
    library["hashes"] = [{"alg": "SHA-256", "content": hashlib.sha256(aar_path.read_bytes()).hexdigest()}]
    library["licenses"] = [
        {"license": {"name": name.text}} for name in pom.findall("{*}licenses/{*}license/{*}name")
    ]
    packages = [library]
    for line in lock_path.read_text(encoding="utf-8").splitlines():
        if not line or line.startswith(("#", "empty=")):
            continue
        coordinate, configurations = line.split("=", 1)
        if "releaseRuntimeClasspath" in configurations.split(","):
            packages.append(component(*coordinate.split(":")))
    return {"bomFormat": "CycloneDX", "specVersion": "1.6", "version": 1, "components": packages}


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("pom", type=Path)
    parser.add_argument("aar", type=Path)
    parser.add_argument("lockfile", type=Path)
    args = parser.parse_args()
    print(json.dumps(inventory(args.pom, args.aar, args.lockfile), indent=2))
