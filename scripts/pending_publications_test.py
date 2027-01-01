from contextlib import redirect_stderr, redirect_stdout
from datetime import datetime, timedelta, UTC
from email.message import Message
from email.utils import format_datetime
import gc
import http.client
import io
from pathlib import Path
import tempfile
import unittest
from unittest.mock import patch
from urllib.error import HTTPError, URLError
import warnings

import pending_publications
from pending_publications import USER_AGENT, fetch_file, pending_tasks


class _FakeResponse:
    def __init__(self, body=b"", *, status=200, headers=None, read_error=None):
        self._body = body
        self.status = status
        self.headers = headers
        self._read_error = read_error
        self.closed = False

    def __enter__(self):
        return self

    def __exit__(self, exc_type, exc, tb):
        self.close()
        return False

    def read(self):
        if self._read_error is not None:
            raise self._read_error
        return self._body

    def close(self):
        self.closed = True


def _http_error(url, code, *, headers=None, body=b"error"):
    msg = Message()
    for key, value in (headers or {}).items():
        msg[key] = value
    return HTTPError(url, code, f"HTTP {code}", msg, io.BytesIO(body))


class PublicationRetryTest(unittest.TestCase):
    MAVEN_ROOT = "https://repo.maven.apache.org/maven2"
    MODULE_FILES = {
        "parchment": [
            (f"mobi/parchment/parchment/3.0.0/parchment-3.0.0{s}", f"parchment-3.0.0{s}")
            for s in (".aar", ".pom", ".module", "-sources.jar", "-javadoc.jar")
        ],
        "parchment-recyclerview": [
            (
                f"mobi/parchment/parchment-recyclerview/3.0.0/parchment-recyclerview-3.0.0{s}",
                f"parchment-recyclerview-3.0.0{s}",
            )
            for s in (".aar", ".pom", ".module", "-sources.jar", "-javadoc.jar")
        ],
        "parchment-adpf": [
            (f"mobi/parchment/parchment-adpf/3.0.0/parchment-adpf-3.0.0{s}", f"parchment-adpf-3.0.0{s}")
            for s in (".aar", ".pom", ".module", "-sources.jar", "-javadoc.jar")
        ],
        **{
            artifact: [
                (f"mobi/parchment/{artifact}/3.0.0/{artifact}-3.0.0{s}", f"{artifact}-3.0.0{s}")
                for s in (".aar", ".pom", ".module", "-sources.jar", "-javadoc.jar")
            ]
            for artifact in ("parchment-compose", "parchment-compose-native", "parchment-coroutines")
        },
        "parchment-bom": [
            (f"mobi/parchment/parchment-bom/3.0.0/parchment-bom-3.0.0{s}", f"parchment-bom-3.0.0{s}")
            for s in (".pom", ".module")
        ],
        "parchment-layout-compiler": [
            (
                f"mobi/parchment/parchment-layout-compiler/3.0.0/parchment-layout-compiler-3.0.0{s}",
                f"parchment-layout-compiler-3.0.0{s}",
            )
            for s in (".jar", ".pom", ".module", "-sources.jar", "-javadoc.jar")
        ]
        + [
            (
                "mobi/parchment/layout-compiler/mobi.parchment.layout-compiler.gradle.plugin/3.0.0/"
                "mobi.parchment.layout-compiler.gradle.plugin-3.0.0.pom",
                "mobi.parchment.layout-compiler.gradle.plugin-3.0.0.pom",
            ),
        ],
    }

    def setUp(self):
        self.temporary = tempfile.TemporaryDirectory()
        self.addCleanup(self.temporary.cleanup)
        self.bundle = Path(self.temporary.name)
        self.central = {}
        self.url_by_name = {}
        for entries in self.MODULE_FILES.values():
            for rel_url, name in entries:
                (self.bundle / name).write_bytes(name.encode())
                self.url_by_name[name] = f"{self.MAVEN_ROOT}/{rel_url}"

    def publish(self, artifact):
        for rel_url, name in self.MODULE_FILES[artifact]:
            self.central[f"{self.MAVEN_ROOT}/{rel_url}"] = (self.bundle / name).read_bytes()

    def unpublish(self, artifact):
        for rel_url, _ in self.MODULE_FILES[artifact]:
            self.central.pop(f"{self.MAVEN_ROOT}/{rel_url}", None)

    def fetch(self, url, destination):
        if url not in self.central:
            return 404
        destination.write_bytes(self.central[url])
        return 200

    def tasks(self):
        return pending_tasks(self.bundle, "3.0.0", self.fetch)

    def test_post_upload_rereads_every_file_without_emitting_publish_tasks(self):
        for artifact in self.MODULE_FILES:
            self.publish(artifact)
        self.assertEqual(self.tasks(), [])
        stdout = io.StringIO()
        with patch.object(pending_publications, "fetch_file", side_effect=self.fetch) as fetch:
            with redirect_stdout(stdout):
                pending_publications.main([str(self.bundle), "3.0.0", "--require-published"])
        self.assertCountEqual([call.args[0] for call in fetch.call_args_list], self.url_by_name.values())
        self.assertEqual(stdout.getvalue(), "")

    def test_post_upload_waits_for_partial_and_missing_publications_together(self):
        for artifact in self.MODULE_FILES:
            self.publish(artifact)
        self.unpublish("parchment-bom")
        marker = "mobi.parchment.layout-compiler.gradle.plugin-3.0.0.pom"
        del self.central[self.url_by_name[marker]]
        sleeps = []
        urls = []

        def fetch(url, destination):
            urls.append(url)
            return self.fetch(url, destination)

        def propagate(delay):
            sleeps.append(delay)
            self.publish("parchment-bom" if len(sleeps) == 1 else "parchment-layout-compiler")

        with redirect_stderr(io.StringIO()):
            pending_publications.verify_publications(self.bundle, "3.0.0", fetch, sleep=propagate)
        retries = [
            self.url_by_name["parchment-bom-3.0.0.pom"],
            self.url_by_name["parchment-bom-3.0.0.module"],
            self.url_by_name[marker],
            self.url_by_name[marker],
        ]
        self.assertCountEqual(urls, [*self.url_by_name.values(), *retries])
        self.assertEqual(sleeps, [5, 10])

    def test_post_upload_permanent_404_has_one_bounded_retry_budget(self):
        sleeps = []
        with redirect_stderr(io.StringIO()), self.assertRaisesRegex(ValueError, "parchment-bom-3.0.0.module"):
            pending_publications.verify_publications(
                self.bundle, "3.0.0", self.fetch, sleep=sleeps.append, max_attempts=4,
            )
        self.assertEqual(sleeps, [5, 10, 20])
        with self.assertRaisesRegex(ValueError, "max_attempts"):
            pending_publications.verify_publications(self.bundle, "3.0.0", self.fetch, max_attempts=0)

    def test_post_upload_rejects_mismatches_even_while_other_files_are_missing(self):
        name = "parchment-compose-native-3.0.0.module"
        self.central[self.url_by_name[name]] = b"x" * len(name)
        sleeps = []
        with self.assertRaisesRegex(ValueError, f"{name} differs"):
            pending_publications.verify_publications(self.bundle, "3.0.0", self.fetch, sleep=sleeps.append)
        with self.assertRaisesRegex(ValueError, "HTTP 503"):
            pending_publications.verify_publications(self.bundle, "3.0.0", lambda *_: 503, sleep=sleeps.append)
        self.assertEqual(sleeps, [])

    def test_missing_local_file_blocks_both_upload_and_verification(self):
        name = "parchment-3.0.0.aar"
        (self.bundle / name).unlink()
        with self.assertRaisesRegex(ValueError, f"bundle is missing {name}"):
            self.tasks()
        with self.assertRaisesRegex(ValueError, f"bundle is missing {name}"):
            pending_publications.verify_publications(self.bundle, "3.0.0", self.fetch)

    def test_post_upload_cli_fails_closed_and_cannot_plan_another_upload(self):
        argv = [str(self.bundle), "3.0.0", "--require-published"]
        stdout = io.StringIO()
        with patch.object(pending_publications, "fetch_file", return_value=403) as fetch:
            with redirect_stderr(io.StringIO()), redirect_stdout(stdout):
                with self.assertRaises(SystemExit) as error:
                    pending_publications.main(argv)
                self.assertEqual(error.exception.code, 1)
                with self.assertRaises(SystemExit) as error:
                    pending_publications.main([*argv, "--github-output"])
                self.assertEqual(error.exception.code, 2)
        fetch.assert_called_once()
        self.assertEqual(stdout.getvalue(), "")

    def test_partial_retry_routes_each_project_to_its_build(self):
        from pending_publications import publication_groups

        for artifact in self.MODULE_FILES:
            self.publish(artifact)
        self.unpublish("parchment-compose-native")
        self.unpublish("parchment-bom")
        self.assertEqual(publication_groups(self.tasks()), {
            "root": [":bom:publishAndReleaseToMavenCentral"],
            "compose": [":parchment-compose-native:publishAndReleaseToMavenCentral"],
        })
        with self.assertRaisesRegex(ValueError, "Unknown publication task"):
            publication_groups([":unknown:publishAndReleaseToMavenCentral"])

    def test_new_tag_publishes_all_modules(self):
        self.assertEqual(self.tasks(), [
            ":library:publishAndReleaseToMavenCentral",
            ":recyclerview:publishAndReleaseToMavenCentral",
            ":adpf:publishAndReleaseToMavenCentral",
            ":layout-compiler:publishAndReleaseToMavenCentral",
            ":parchment-compose:publishAndReleaseToMavenCentral",
            ":parchment-compose-native:publishAndReleaseToMavenCentral",
            ":parchment-coroutines:publishAndReleaseToMavenCentral",
            ":bom:publishAndReleaseToMavenCentral",
        ])

    def test_partial_bom_blocks_both_github_task_lists_until_repaired(self):
        self.publish("parchment-bom")
        missing = "parchment-bom-3.0.0.module"
        del self.central[self.url_by_name[missing]]
        args = [str(self.bundle), "3.0.0", "--github-output"]
        stdout, stderr = io.StringIO(), io.StringIO()
        with patch.object(pending_publications, "fetch_file", side_effect=self.fetch), redirect_stdout(stdout):
            with redirect_stderr(stderr), self.assertRaises(SystemExit) as error:
                pending_publications.main(args)
            self.assertEqual(error.exception.code, 1)
            self.assertIn(missing, stderr.getvalue())
            self.assertEqual(stdout.getvalue(), "")
            self.publish("parchment-bom")
            pending_publications.main(args)
        self.assertEqual(stdout.getvalue().splitlines(), [
            "root_tasks=" + " ".join(f":{name}:publishAndReleaseToMavenCentral"
                                     for name in ("library", "recyclerview", "adpf", "layout-compiler")),
            "compose_tasks=" + " ".join(f":parchment-{name}:publishAndReleaseToMavenCentral"
                                        for name in ("compose", "compose-native", "coroutines")),
        ])

    def test_retry_requires_matching_gradle_metadata_for_all_artifacts(self):
        for artifact in self.MODULE_FILES:
            self.publish(artifact)
            name = f"{artifact}-3.0.0.module"
            self.central[self.url_by_name[name]] = b"stale"
            with self.assertRaisesRegex(ValueError, name):
                self.tasks()
            del self.central[self.url_by_name[name]]
            with self.assertRaisesRegex(ValueError, name):
                self.tasks()
            self.publish(artifact)

    def test_retry_publishes_only_the_missing_coordinate(self):
        for artifact in ("parchment-compose", "parchment-compose-native", "parchment-coroutines", "parchment-bom"):
            self.publish(artifact)
        self.publish("parchment")
        self.assertEqual(self.tasks(), [
            ":recyclerview:publishAndReleaseToMavenCentral",
            ":adpf:publishAndReleaseToMavenCentral",
            ":layout-compiler:publishAndReleaseToMavenCentral",
        ])
        self.publish("parchment-recyclerview")
        self.assertEqual(self.tasks(), [
            ":adpf:publishAndReleaseToMavenCentral",
            ":layout-compiler:publishAndReleaseToMavenCentral",
        ])
        self.publish("parchment-adpf")
        self.assertEqual(self.tasks(), [":layout-compiler:publishAndReleaseToMavenCentral"])
        self.publish("parchment-layout-compiler")
        self.assertEqual(self.tasks(), [])
        self.unpublish("parchment")
        self.assertEqual(self.tasks(), [":library:publishAndReleaseToMavenCentral"])

    def test_retry_rejects_different_or_missing_optional_publication_files(self):
        for artifact in self.MODULE_FILES:
            self.publish(artifact)
        self.central[self.url_by_name["parchment-recyclerview-3.0.0.aar"]] = b"different"
        with self.assertRaisesRegex(ValueError, ".aar"):
            self.tasks()
        self.publish("parchment-recyclerview")
        del self.central[self.url_by_name["parchment-adpf-3.0.0.pom"]]
        with self.assertRaisesRegex(ValueError, ".pom"):
            self.tasks()
        self.publish("parchment-adpf")
        del self.central[self.url_by_name["parchment-3.0.0.aar"]]
        with self.assertRaisesRegex(ValueError, "partial publication.*parchment-3.0.0.aar"):
            self.tasks()

    def test_retry_checks_both_companion_archives_before_skipping_a_module(self):
        for artifact in (
            "parchment",
            "parchment-recyclerview",
            "parchment-adpf",
            "parchment-layout-compiler",
        ):
            for kind in ("sources", "javadoc"):
                with self.subTest(artifact=artifact, kind=kind):
                    self.publish(artifact)
                    name = f"{artifact}-3.0.0-{kind}.jar"
                    self.central[self.url_by_name[name]] = b"stale"
                    with self.assertRaisesRegex(ValueError, name):
                        self.tasks()
                    del self.central[self.url_by_name[name]]
                    with self.assertRaisesRegex(ValueError, name):
                        self.tasks()
                    self.publish(artifact)

    def test_layout_compiler_rejects_partial_plugin_marker_states_and_byte_mismatches(self):
        for artifact in ("parchment", "parchment-recyclerview", "parchment-adpf"):
            self.publish(artifact)
        marker_name = "mobi.parchment.layout-compiler.gradle.plugin-3.0.0.pom"
        plugin_jar = "parchment-layout-compiler-3.0.0.jar"

        # Plugin files published (200) while marker POM is 404 -> partial publication error.
        self.publish("parchment-layout-compiler")
        del self.central[self.url_by_name[marker_name]]
        with self.assertRaisesRegex(ValueError, f"partial publication.*{marker_name}"):
            self.tasks()

        # Marker POM published (200) while plugin files are 404 -> partial publication error.
        self.unpublish("parchment-layout-compiler")
        self.central[self.url_by_name[marker_name]] = (self.bundle / marker_name).read_bytes()
        with self.assertRaisesRegex(ValueError, f"partial publication.*{plugin_jar}"):
            self.tasks()

        # Byte mismatch on plugin JAR or marker POM -> error.
        for name in (plugin_jar, "parchment-layout-compiler-3.0.0.pom", marker_name):
            with self.subTest(tampered=name):
                self.publish("parchment-layout-compiler")
                self.central[self.url_by_name[name]] = b"tampered"
                with self.assertRaisesRegex(ValueError, name):
                    self.tasks()

    def test_temporary_central_error_is_not_a_missing_artifact(self):
        for status in (429, 503):
            with self.subTest(status=status):
                def unavailable(url, destination, code=status):
                    return code
                with self.assertRaisesRegex(ValueError, str(status)):
                    pending_tasks(self.bundle, "3.0.0", unavailable)

    def test_pending_tasks_with_exhausted_fetch_file_raises_value_error(self):
        url_seen = []
        sleeps = []

        def always_429(request, timeout=None):
            url_seen.append(request.full_url)
            raise _http_error(request.full_url, 429)

        def fetch(url, destination):
            return fetch_file(url, destination, opener=always_429, sleep=sleeps.append)

        stdout = io.StringIO()
        stderr = io.StringIO()
        with redirect_stdout(stdout), redirect_stderr(stderr):
            with self.assertRaisesRegex(ValueError, "HTTP 429"):
                pending_tasks(self.bundle, "3.0.0", fetch)
        self.assertEqual(stdout.getvalue(), "")
        self.assertIn("HTTP 429", stderr.getvalue())
        self.assertEqual(len(url_seen), 6)
        self.assertEqual(sleeps, [5.0, 10.0, 20.0, 40.0, 60.0])


class FetchFileHardeningTest(unittest.TestCase):
    URL = "https://repo.maven.apache.org/maven2/mobi/parchment/parchment/3.0.0/parchment-3.0.0.aar"

    def setUp(self):
        self.temporary = tempfile.TemporaryDirectory()
        self.addCleanup(self.temporary.cleanup)
        self.destination = Path(self.temporary.name) / "download"

    def test_sends_user_agent_writes_200_body_and_closes_response_without_sleeping(self):
        seen_requests = []
        seen_timeouts = []
        sleeps = []
        response = _FakeResponse(b"aar-payload")

        def opener(request, timeout=None):
            seen_requests.append(request)
            seen_timeouts.append(timeout)
            return response

        stdout = io.StringIO()
        stderr = io.StringIO()
        with redirect_stdout(stdout), redirect_stderr(stderr):
            status = fetch_file(self.URL, self.destination, opener=opener, sleep=sleeps.append, timeout=45)
        self.assertEqual(status, 200)
        self.assertEqual(self.destination.read_bytes(), b"aar-payload")
        self.assertTrue(response.closed)
        self.assertEqual(sleeps, [])
        self.assertEqual(seen_timeouts, [45])
        self.assertEqual(seen_requests[0].get_header("User-agent"), USER_AGENT)
        self.assertEqual(stdout.getvalue(), "")
        self.assertEqual(stderr.getvalue(), "")

    def test_fail_fast_on_404_and_non_429_4xx_with_zero_sleeps_and_clean_close(self):
        for code in (400, 401, 403, 404, 410):
            with self.subTest(code=code):
                sleeps = []
                err = _http_error(self.URL, code, headers={"Retry-After": "10"})

                def opener(request, timeout=None, error=err):
                    raise error

                stdout = io.StringIO()
                stderr = io.StringIO()
                with warnings.catch_warnings(record=True) as recorded:
                    warnings.simplefilter("always", ResourceWarning)
                    with redirect_stdout(stdout), redirect_stderr(stderr):
                        status = fetch_file(self.URL, self.destination, opener=opener, sleep=sleeps.append)
                    gc.collect()
                self.assertEqual(status, code)
                self.assertEqual(sleeps, [])
                self.assertTrue(err.fp.closed)
                self.assertFalse(self.destination.exists())
                self.assertEqual(stdout.getvalue(), "")
                self.assertEqual(stderr.getvalue(), "")
                self.assertEqual(recorded, [])

    def test_429_numeric_retry_after_zero_clamped_and_valid(self):
        sleeps = []
        errors = [
            _http_error(self.URL, 429, headers={"Retry-After": "0"}),
            _http_error(self.URL, 429, headers={"Retry-After": "17"}),
            _http_error(self.URL, 429, headers={"Retry-After": "999"}),
        ]
        outcomes = [*errors, _FakeResponse(b"ok")]
        calls = iter(outcomes)

        def opener(request, timeout=None):
            item = next(calls)
            if isinstance(item, Exception):
                raise item
            return item

        stdout = io.StringIO()
        stderr = io.StringIO()
        with redirect_stdout(stdout), redirect_stderr(stderr):
            status = fetch_file(self.URL, self.destination, opener=opener, sleep=sleeps.append)
        self.assertEqual(status, 200)
        self.assertEqual(self.destination.read_bytes(), b"ok")
        self.assertEqual(sleeps, [0.0, 17.0, 120.0])
        self.assertTrue(all(error.fp.closed for error in errors))
        self.assertEqual(stdout.getvalue(), "")
        self.assertIn("HTTP 429", stderr.getvalue())

    def test_429_http_date_retry_after_future_clamped_and_past_fallback(self):
        fixed_now = datetime(2026, 12, 19, 5, 0, 0, tzinfo=UTC)
        future_30s = format_datetime(fixed_now + timedelta(seconds=30), usegmt=True)
        future_500s = format_datetime(fixed_now + timedelta(seconds=500), usegmt=True)
        past_10s = format_datetime(fixed_now - timedelta(seconds=10), usegmt=True)

        sleeps = []
        outcomes = iter([
            _http_error(self.URL, 429, headers={"Retry-After": future_30s}),
            _http_error(self.URL, 429, headers={"Retry-After": future_500s}),
            _http_error(self.URL, 429, headers={"Retry-After": past_10s}),
            _FakeResponse(b"recovered"),
        ])

        def opener(request, timeout=None):
            item = next(outcomes)
            if isinstance(item, Exception):
                raise item
            return item

        stdout = io.StringIO()
        stderr = io.StringIO()
        with redirect_stdout(stdout), redirect_stderr(stderr):
            status = fetch_file(
                self.URL,
                self.destination,
                opener=opener,
                sleep=sleeps.append,
                now=lambda: fixed_now,
            )
        self.assertEqual(status, 200)
        self.assertEqual(self.destination.read_bytes(), b"recovered")
        # Attempt 3 past HTTP-date falls back to base_delay * 2^(3-1) = 20.0
        self.assertEqual(sleeps, [30.0, 120.0, 20.0])
        self.assertEqual(stdout.getvalue(), "")
        self.assertIn("attempt 4/6", stderr.getvalue())

    def test_429_invalid_retry_after_values_fall_back_to_exponential_backoff(self):
        invalid_headers = ("-5", "NaN", "inf", "-inf", "1_000", "", "   ", "not-a-date")
        for header in invalid_headers:
            with self.subTest(header=header):
                sleeps = []
                outcomes = iter([
                    _http_error(self.URL, 429, headers={"Retry-After": header}),
                    _FakeResponse(b"ok"),
                ])

                def opener(request, timeout=None, outcomes=outcomes):
                    item = next(outcomes)
                    if isinstance(item, Exception):
                        raise item
                    return item

                with redirect_stdout(io.StringIO()), redirect_stderr(io.StringIO()):
                    status = fetch_file(self.URL, self.destination, opener=opener, sleep=sleeps.append)
                self.assertEqual(status, 200)
                self.assertEqual(sleeps, [5.0])

    def test_bounded_exponential_backoff_schedule_and_exhausted_429_and_503(self):
        for code in (429, 503):
            with self.subTest(code=code):
                sleeps = []
                created_errors = []

                def opener(request, timeout=None, status_code=code, created_errors=created_errors):
                    error = _http_error(request.full_url, status_code)
                    created_errors.append(error)
                    raise error

                stdout = io.StringIO()
                stderr = io.StringIO()
                with warnings.catch_warnings(record=True) as recorded:
                    warnings.simplefilter("always", ResourceWarning)
                    with redirect_stdout(stdout), redirect_stderr(stderr):
                        status = fetch_file(self.URL, self.destination, opener=opener, sleep=sleeps.append)
                    gc.collect()
                self.assertEqual(status, code)
                self.assertEqual(len(created_errors), 6)
                self.assertEqual(sleeps, [5.0, 10.0, 20.0, 40.0, 60.0])
                self.assertEqual(sum(sleeps), 135.0)
                self.assertTrue(all(error.fp.closed for error in created_errors))
                self.assertFalse(self.destination.exists())
                self.assertEqual(stdout.getvalue(), "")
                self.assertIn(f"HTTP {code}", stderr.getvalue())
                self.assertEqual(recorded, [])

    def test_5xx_retries_and_honors_retry_after_on_recovery(self):
        sleeps = []
        outcomes = iter([
            _http_error(self.URL, 500),
            _http_error(self.URL, 502),
            _http_error(self.URL, 503, headers={"Retry-After": "12"}),
            _http_error(self.URL, 504),
            _FakeResponse(b"after-5xx"),
        ])

        def opener(request, timeout=None):
            item = next(outcomes)
            if isinstance(item, Exception):
                raise item
            return item

        stdout = io.StringIO()
        stderr = io.StringIO()
        with redirect_stdout(stdout), redirect_stderr(stderr):
            status = fetch_file(self.URL, self.destination, opener=opener, sleep=sleeps.append)
        self.assertEqual(status, 200)
        self.assertEqual(self.destination.read_bytes(), b"after-5xx")
        self.assertEqual(sleeps, [5.0, 10.0, 12.0, 40.0])
        self.assertEqual(stdout.getvalue(), "")

    def test_transport_and_mid_stream_errors_recover_without_leaving_partial_file(self):
        sleeps = []
        incomplete_response = _FakeResponse(
            read_error=http.client.IncompleteRead(b"partial-bytes", expected=64)
        )
        reset_response = _FakeResponse(read_error=ConnectionResetError("peer reset"))
        final_response = _FakeResponse(b"complete-bytes")
        outcomes = iter([
            URLError("temporary DNS failure"),
            TimeoutError("read timed out"),
            incomplete_response,
            reset_response,
            final_response,
        ])
        saw_destination_during_retry = []

        def opener(request, timeout=None):
            saw_destination_during_retry.append(self.destination.exists())
            item = next(outcomes)
            if isinstance(item, Exception):
                raise item
            return item

        stdout = io.StringIO()
        stderr = io.StringIO()
        with redirect_stdout(stdout), redirect_stderr(stderr):
            status = fetch_file(self.URL, self.destination, opener=opener, sleep=sleeps.append)
        self.assertEqual(status, 200)
        self.assertEqual(saw_destination_during_retry, [False, False, False, False, False])
        self.assertEqual(self.destination.read_bytes(), b"complete-bytes")
        self.assertTrue(incomplete_response.closed)
        self.assertTrue(reset_response.closed)
        self.assertTrue(final_response.closed)
        self.assertEqual(sleeps, [5.0, 10.0, 20.0, 40.0])
        self.assertEqual(stdout.getvalue(), "")
        self.assertIn("retrying", stderr.getvalue())

    def test_exhausted_transport_errors_raise_value_error_without_partial_file(self):
        sleeps = []

        def opener(request, timeout=None):
            return _FakeResponse(read_error=http.client.IncompleteRead(b"half", expected=100))

        stdout = io.StringIO()
        stderr = io.StringIO()
        with redirect_stdout(stdout), redirect_stderr(stderr):
            with self.assertRaisesRegex(ValueError, "Failed to fetch"):
                fetch_file(self.URL, self.destination, opener=opener, sleep=sleeps.append)
        self.assertEqual(sleeps, [5.0, 10.0, 20.0, 40.0, 60.0])
        self.assertFalse(self.destination.exists())
        self.assertEqual(stdout.getvalue(), "")
        self.assertIn("retrying", stderr.getvalue())

    def test_rejects_non_positive_max_attempts(self):
        with self.assertRaisesRegex(ValueError, "max_attempts"):
            fetch_file(self.URL, self.destination, max_attempts=0)
