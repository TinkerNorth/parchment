import tempfile
import unittest
from pathlib import Path

from pending_publications import pending_tasks


class PublicationRetryTest(unittest.TestCase):
    def setUp(self):
        self.temporary = tempfile.TemporaryDirectory()
        self.addCleanup(self.temporary.cleanup)
        self.bundle = Path(self.temporary.name)
        self.central = {}
        for artifact in ("parchment", "parchment-recyclerview"):
            for suffix in (".aar", ".pom", "-sources.jar", "-javadoc.jar"):
                name = f"{artifact}-3.0.0{suffix}"
                (self.bundle / name).write_bytes(name.encode())

    def publish(self, artifact):
        for suffix in (".aar", ".pom", "-sources.jar", "-javadoc.jar"):
            name = f"{artifact}-3.0.0{suffix}"
            self.central[name] = (self.bundle / name).read_bytes()

    def fetch(self, url, destination):
        name = url.split("/")[-1]
        if name not in self.central:
            return 404
        destination.write_bytes(self.central[name])
        return 200

    def tasks(self):
        return pending_tasks(self.bundle, "3.0.0", self.fetch)

    def test_new_tag_publishes_both_modules(self):
        self.assertEqual(self.tasks(), [
            ":library:publishAndReleaseToMavenCentral",
            ":recyclerview:publishAndReleaseToMavenCentral",
        ])

    def test_retry_publishes_only_the_missing_coordinate(self):
        self.publish("parchment")
        self.assertEqual(self.tasks(), [":recyclerview:publishAndReleaseToMavenCentral"])
        self.publish("parchment-recyclerview")
        self.assertEqual(self.tasks(), [])
        del self.central["parchment-3.0.0.aar"]
        self.assertEqual(self.tasks(), [":library:publishAndReleaseToMavenCentral"])

    def test_retry_rejects_different_or_missing_optional_publication_files(self):
        self.publish("parchment")
        self.publish("parchment-recyclerview")
        self.central["parchment-recyclerview-3.0.0.aar"] = b"different"
        with self.assertRaisesRegex(ValueError, ".aar"):
            self.tasks()
        self.publish("parchment-recyclerview")
        del self.central["parchment-recyclerview-3.0.0.pom"]
        with self.assertRaisesRegex(ValueError, ".pom"):
            self.tasks()

    def test_retry_checks_both_companion_archives_before_skipping_a_module(self):
        for artifact in ("parchment", "parchment-recyclerview"):
            for kind in ("sources", "javadoc"):
                with self.subTest(artifact=artifact, kind=kind):
                    self.publish(artifact)
                    name = f"{artifact}-3.0.0-{kind}.jar"
                    self.central[name] = b"stale"
                    with self.assertRaisesRegex(ValueError, name):
                        self.tasks()
                    del self.central[name]
                    with self.assertRaisesRegex(ValueError, name):
                        self.tasks()
                    self.publish(artifact)

    def test_temporary_central_error_is_not_a_missing_artifact(self):
        def unavailable(url, destination):
            return 503
        with self.assertRaisesRegex(ValueError, "503"):
            pending_tasks(self.bundle, "3.0.0", unavailable)
