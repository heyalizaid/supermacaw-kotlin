"""Offline tests for release controls. Synthetic archives never leave memory."""

import base64
import contextlib
import hashlib
import io
import json
import unittest
import uuid
import zipfile

import central


VERSION = "0.1.1"
SHA = "a" * 40
ENV = {
    "GITHUB_EVENT_NAME": "workflow_dispatch", "GITHUB_ACTOR": "heyalizaid",
    "GITHUB_TRIGGERING_ACTOR": "heyalizaid", "GITHUB_REPOSITORY": "heyalizaid/supermacaw-kotlin",
    "GITHUB_REF": "refs/heads/main", "GITHUB_SHA": SHA, "APPROVED_COMMIT": SHA,
    "RELEASE_VERSION": VERSION, "RELEASE_CONFIRMATION": "PUBLISH " + central.coordinate(VERSION),
}


def archive(entries):
    stream = io.BytesIO()
    with zipfile.ZipFile(stream, "w") as output:
        for name, content in entries.items():
            output.writestr(name, content)
    return stream.getvalue()


def fixture():
    pom = (f'<project xmlns="http://maven.apache.org/POM/4.0.0"><groupId>{central.GROUP}</groupId>'
           f'<artifactId>{central.ARTIFACT}</artifactId><version>{VERSION}</version><packaging>aar</packaging>'
           '<licenses><license><name>SuperMacaw SDK License</name></license></licenses></project>').encode()
    prefix = central.folder(VERSION) + central.ARTIFACT + "-" + VERSION
    artifacts = {
        ".pom": pom, ".module": b"{}",
        ".aar": archive({"classes.jar": b"classes", "AndroidManifest.xml": b"manifest"}),
        "-sources.jar": archive({"com/supermacaw/sdk/SuperMacaw.kt": b"sdk"}),
        "-javadoc.jar": archive({"index.html": b"docs"}),
    }
    files = {}
    for ending, content in artifacts.items():
        name = prefix + ending
        files[name] = content
        files[name + ".asc"] = b"-----BEGIN PGP SIGNATURE-----\nfixture only"
        for algorithm in ("sha1", "md5", "sha256", "sha512"):
            files[name + "." + algorithm] = hashlib.new(algorithm, content, usedforsecurity=False).hexdigest()
    return files


class ReleaseChecks(unittest.TestCase):
    def test_requires_owner_main_exact_commit_and_tag(self):
        self.assertEqual(central.authorize(ENV, lambda _: SHA), VERSION)
        for field, value in {
            "GITHUB_EVENT_NAME": "push", "GITHUB_REPOSITORY": "fork/project", "GITHUB_ACTOR": "other",
            "GITHUB_TRIGGERING_ACTOR": "other", "APPROVED_COMMIT": "", "GITHUB_SHA": "b" * 40,
            "GITHUB_REF": "refs/heads/feature", "RELEASE_VERSION": "../0.1.1", "RELEASE_CONFIRMATION": "",
        }.items():
            with self.subTest(field=field), self.assertRaises(central.ReleaseError):
                central.authorize({**ENV, field: value}, lambda _: SHA)
        with self.assertRaises(central.ReleaseError):
            central.authorize(ENV, lambda ref: "b" * 40 if "tags/" in ref else SHA)

    def test_release_versions_agree(self):
        for file in ("README.md", "AI_SETUP.md", "llms.txt", "CHANGELOG.md", ".github/workflows/android.yml",
                     "example/build.gradle.kts", "sdk/build.gradle.kts"):
            self.assertIn(VERSION, (central.ROOT / file).read_text(encoding="utf-8"), file)

    def test_no_foreign_content_or_missing_signatures(self):
        files = fixture()
        central.inspect_bundle(archive(files), VERSION)
        for suffix in (".aar.asc", ".pom.sha1", "-javadoc.jar.md5", ".module.asc", "-sources.jar"):
            incomplete = {k: v for k, v in files.items() if not k.endswith(suffix)}
            with self.subTest(suffix=suffix), self.assertRaises(central.ReleaseError):
                central.inspect_bundle(archive(incomplete), VERSION)
        with self.assertRaises(central.ReleaseError):
            central.inspect_bundle(archive({**files, "../extra": b"unexpected"}), VERSION)
        with self.assertRaises(central.ReleaseError):
            central.inspect_bundle(archive(files), "0.1.2")
        with self.assertRaises(central.ReleaseError):
            central.check_archive(archive({"index.html": b"ok", "dokka-configuration.json": b"{}"}), ["index.html"])

    def test_missing_credentials_and_duplicate_coordinate(self):
        with self.assertRaises(central.ReleaseError):
            central.upload(b"fixture", VERSION, {}, lambda *_: self.fail("Network attempted"))
        for status in (200, 301, 403, 429, 503):
            with self.subTest(status=status), self.assertRaises(central.ReleaseError):
                central.ensure_unused(VERSION, lambda *_: (status, b""))

    def test_single_upload_and_sanitized_failure(self):
        deployment = str(uuid.uuid4())
        user, password = str(uuid.uuid4()), str(uuid.uuid4())
        env = {"CENTRAL_TOKEN_USERNAME": user, "CENTRAL_TOKEN_PASSWORD": password}
        encoded = base64.b64encode(f"{user}:{password}".encode()).decode()
        uploads = []

        def send(host, method, path, headers=None, data=None):
            if host == "repo.maven.apache.org":
                self.assertEqual((method, headers), ("HEAD", None))
                return 404, b""
            self.assertEqual((host, method), (central.PORTAL, "POST"))
            self.assertEqual(headers["Authorization"], "Bearer " + encoded)
            if "/upload?" in path:
                self.assertIn("publishingType=AUTOMATIC", path)
                self.assertIn(b'name="bundle"', data)
                uploads.append(data)
                return 201, deployment.encode()
            self.assertTrue(path.endswith("/status?id=" + deployment))
            state = next(states)
            return 200, json.dumps({"deploymentId": deployment, "deploymentState": state, "errors": [password]}).encode()

        logs = io.StringIO()
        with contextlib.redirect_stdout(logs):
            states = iter(["PENDING", "VALIDATING", "PUBLISHING", "PUBLISHED"])
            central.upload(b"fixture", VERSION, env, send, lambda _: None)
            self.assertEqual(len(uploads), 1)
            states = iter(["FAILED"])
            with self.assertRaises(central.ReleaseError) as failure:
                central.upload(b"fixture", VERSION, env, send, lambda _: None)
            self.assertEqual(len(uploads), 2)
        for secret in (user, password, encoded):
            self.assertNotIn(secret, logs.getvalue() + str(failure.exception))


if __name__ == "__main__":
    unittest.main()
