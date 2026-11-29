"""Write the selected changelog section for a GitHub release."""
import argparse
from pathlib import Path
import re


def release_notes(changelog, version):
    text = changelog.read_text(encoding="utf-8")
    heading = re.search(r"^## \[" + re.escape(version) + r"\][^\n]*$", text, re.MULTILINE)
    if heading:
        body = re.split(r"^## \[", text[heading.end():], maxsplit=1, flags=re.MULTILINE)[0].strip()
        if body:
            return body
    raise ValueError(f"{changelog} has no release notes for {version}")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("version")
    args = parser.parse_args()
    try:
        print(release_notes(Path("CHANGELOG.md"), args.version))
    except ValueError as error:
        parser.exit(1, f"{error}\n")
