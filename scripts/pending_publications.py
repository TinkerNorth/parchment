"""Find missing Maven Central publications and compare existing files with the signed bundle."""
import argparse
import filecmp
from pathlib import Path
import subprocess
import tempfile


def fetch_file(url, destination):
    status = subprocess.run(
        ["curl", "--retry", "3", "--silent", "--show-error", "--output", str(destination),
         "--write-out", "%{http_code}", url],
        check=True, stdout=subprocess.PIPE, text=True,
    )
    return int(status.stdout)


def pending_tasks(bundle, version, fetch):
    pending = []
    with tempfile.TemporaryDirectory() as temporary:
        destination = Path(temporary) / "download"
        for project, artifact in (("library", "parchment"), ("recyclerview", "parchment-recyclerview")):
            base = f"https://repo.maven.apache.org/maven2/mobi/parchment/{artifact}/{version}"
            for suffix in (".aar", ".pom", "-sources.jar", "-javadoc.jar"):
                name = f"{artifact}-{version}{suffix}"
                status = fetch(f"{base}/{name}", destination)
                if suffix == ".aar" and status == 404:
                    pending.append(f":{project}:publishAndReleaseToMavenCentral")
                    break
                if status != 200:
                    raise ValueError(f"Maven Central returned HTTP {status} for {name}")
                if not filecmp.cmp(bundle / name, destination, shallow=False):
                    raise ValueError(f"Maven Central {name} differs from the verified bundle")
    return pending


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("bundle", type=Path)
    parser.add_argument("version")
    args = parser.parse_args()
    try:
        print(" ".join(pending_tasks(args.bundle, args.version, fetch_file)))
    except ValueError as error:
        parser.exit(1, f"{error}\n")
