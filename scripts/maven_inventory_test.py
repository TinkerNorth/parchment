import hashlib
from pathlib import Path
import tempfile
import unittest

from maven_inventory import inventory


class MavenInventoryTest(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.addCleanup(self.temp.cleanup)
        self.pom = Path(self.temp.name) / "library.pom"
        self.pom.write_text(
            '<project xmlns="http://maven.apache.org/POM/4.0.0">'
            '<groupId>mobi.parchment</groupId><artifactId>parchment</artifactId>'
            '<version>2.3.0</version><packaging>aar</packaging>'
            '<licenses><license><name>Apache License 2.0</name></license></licenses></project>',
            encoding="utf-8",
        )
        self.aar = Path(self.temp.name) / "library.aar"
        self.aar.write_bytes(b"contents")
        self.lock = Path(self.temp.name) / "gradle.lockfile"
        self.lock.write_text("# Generated\nempty=releaseRuntimeClasspath\n", encoding="utf-8")

    def test_names_and_hashes_the_maven_component_even_with_no_runtime_dependencies(self):
        components = inventory(self.pom, self.aar, self.lock)["components"]
        self.assertEqual(len(components), 1)
        library = components[0]
        self.assertEqual(library["purl"], "pkg:maven/mobi.parchment/parchment@2.3.0?type=aar")
        self.assertEqual(library["hashes"][0]["content"], hashlib.sha256(b"contents").hexdigest())
        self.assertEqual(library["licenses"][0]["license"]["name"], "Apache License 2.0")

    def test_adds_only_packages_in_the_published_runtime_classpath(self):
        self.lock.write_text(
            "one:shipped:1=debugRuntimeClasspath,releaseRuntimeClasspath\n"
            "two:debug-only:2=debugRuntimeClasspath\nempty=\n", encoding="utf-8"
        )
        packages = inventory(self.pom, self.aar, self.lock)["components"]
        self.assertEqual([item["purl"] for item in packages[1:]], ["pkg:maven/one/shipped@1"])
