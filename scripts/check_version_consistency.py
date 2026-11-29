"""Check the build version, release notes, and consumer installation examples."""

import argparse
import re
from datetime import date
from pathlib import Path


VERSION = r"(?:0|[1-9][0-9]*)(?:\.(?:0|[1-9][0-9]*)){2}"
HEADING = re.compile(rf"## \[({VERSION})\] - (In preparation|\d{{4}}-\d{{2}}-\d{{2}})")
DIRECT = re.compile(r'implementation\("mobi\.parchment:parchment:([^"]+)"\)')
CATALOG = re.compile(r'parchment = \{ group = "mobi\.parchment", name = "parchment", version = "([^"]+)" \}')

SAMPLE_VERSION_ASSIGNMENT = re.compile(r'^\s*versionName[ \t]*=[ \t]*(.*)$', re.MULTILINE)
SAMPLE_VERSION_PROPERTY = re.compile(
    r'providers\s*\.\s*gradleProperty\s*\(\s*"VERSION_NAME"\s*\)\s*\.\s*get\s*\(\s*\)\s*;?\s*'
)


def check_sample_version(build_script):
    versions = SAMPLE_VERSION_ASSIGNMENT.findall(build_script)
    if len(versions) != 1 or not SAMPLE_VERSION_PROPERTY.fullmatch(versions[0].partition("//")[0]):
        raise ValueError("sample/build.gradle.kts must set versionName once from the VERSION_NAME Gradle property")


def check_versions(properties, changelog, readme, tag=None):
    versions = re.findall(r"^VERSION_NAME=(.*)$", properties, re.MULTILINE)
    if len(versions) != 1 or not re.fullmatch(VERSION, versions[0]):
        raise ValueError("gradle.properties needs one X.Y.Z VERSION_NAME")
    build_version = versions[0]
    if tag is not None and tag != build_version:
        raise ValueError(f"tag {tag} differs from VERSION_NAME {build_version}")

    lines = [line for line in changelog.splitlines() if line.startswith("## [")]
    if lines[:1] == ["## [Unreleased]"]:
        lines = lines[1:]
    headings = [HEADING.fullmatch(line) for line in lines]
    if not headings or not all(headings):
        raise ValueError("Each CHANGELOG version heading needs a version and a date or 'In preparation'")
    for heading in headings:
        if heading[2] != "In preparation":
            try:
                date.fromisoformat(heading[2])
            except ValueError as error:
                raise ValueError(f"Invalid release date {heading[2]} for {heading[1]}") from error
    if headings[0][1] != build_version:
        raise ValueError("The newest CHANGELOG version must match VERSION_NAME")
    numbers = [tuple(map(int, heading[1].split("."))) for heading in headings]
    if numbers != sorted(set(numbers), reverse=True):
        raise ValueError("CHANGELOG versions must be unique and newest first")
    if any(heading[2] == "In preparation" for heading in headings[1:]):
        raise ValueError("Only the newest CHANGELOG version may be in preparation")
    published = next((heading[1] for heading in headings if heading[2] != "In preparation"), None)
    if published is None:
        raise ValueError("The installation guide needs a published version")
    for example in (DIRECT, CATALOG):
        if example.findall(readme) != [published]:
            raise ValueError(f"README installation examples must each reference {published} once")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("tag", nargs="?")
    root = Path(__file__).resolve().parents[1]
    try:
        check_versions(
            (root / "gradle.properties").read_text(encoding="utf-8"),
            (root / "CHANGELOG.md").read_text(encoding="utf-8"),
            (root / "README.md").read_text(encoding="utf-8"),
            parser.parse_args().tag,
        )
        check_sample_version((root / "sample/build.gradle.kts").read_text(encoding="utf-8"))
    except ValueError as error:
        parser.exit(1, f"{error}\n")
