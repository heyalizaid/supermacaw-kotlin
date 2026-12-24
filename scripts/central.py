"""Owner-triggered Maven Central release. No non-standard Python dependencies."""

import base64
import hashlib
import http.client
import io
import json
import os
import re
import subprocess
import sys
import time
import uuid
import xml.etree.ElementTree as ET
import zipfile
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
GROUP = "io.github.heyalizaid"
ARTIFACT = "supermacaw-android"
PORTAL = "central.sonatype.com"
API = "/api/v1/publisher"
MAX_BYTES = 64 * 1024 * 1024


class ReleaseError(Exception):
    """Only static, credential-free messages may be shown in Actions."""


def require(condition, message):
    if not condition:
        raise ReleaseError(message)


def coordinate(version):
    return f"{GROUP}:{ARTIFACT}:{version}"


def folder(version):
    return GROUP.replace(".", "/") + f"/{ARTIFACT}/{version}/"


def revision(ref):
    return subprocess.check_output(
        ["git", "rev-parse", "--verify", ref + "^{commit}"], cwd=ROOT, stderr=subprocess.DEVNULL, text=True
    ).strip()


def authorize(env, resolve=revision):
    version = env.get("RELEASE_VERSION", "")
    require(re.fullmatch(r"(?:0|[1-9][0-9]{0,8})(?:\.(?:0|[1-9][0-9]{0,8})){2}", version),
            "Expected a numeric x.y.z release tag.")
    require(env.get("GITHUB_EVENT_NAME") == "workflow_dispatch" and
            env.get("GITHUB_REPOSITORY") == "heyalizaid/supermacaw-kotlin" and
            env.get("GITHUB_ACTOR") == env.get("GITHUB_TRIGGERING_ACTOR") == "heyalizaid" and
            env.get("GITHUB_REF") == "refs/heads/main", "Use an owner dispatch from main.")
    require(env.get("RELEASE_CONFIRMATION") == "PUBLISH " + coordinate(version),
            "Confirm the exact Maven coordinate.")
    approved = env.get("APPROVED_COMMIT", "")
    require(re.fullmatch("[0-9a-f]{40}", approved) and approved == env.get("GITHUB_SHA") and
            all(resolve(ref) == approved for ref in ("HEAD", "refs/remotes/origin/main", "refs/tags/" + version)),
            "The approved commit, checkout, main and tag must match.")
    build = (ROOT / "sdk/build.gradle.kts").read_text(encoding="utf-8")
    require(f'version = "{version}"' in build.splitlines(), "Tag and SDK version differ.")
    return version


def check_archive(content, required):
    with zipfile.ZipFile(io.BytesIO(content)) as archive:
        names = archive.namelist()
        require(all(any(path.split("/")[-1] == name for path in names) for name in required),
                "Missing Android library, source or documentation content.")
        require(not any(path.endswith(("dokka-configuration.json", ".keystore", ".pem", ".gpg")) for path in names),
                "Build metadata or private files in the publication.")


def inspect_bundle(data, version):
    require(0 < len(data) <= MAX_BYTES, "Invalid release bundle size.")
    prefix, name = folder(version), ARTIFACT + "-" + version
    with zipfile.ZipFile(io.BytesIO(data)) as archive:
        files = {}
        require(sum(entry.file_size for entry in archive.infolist()) <= MAX_BYTES, "Invalid expanded bundle size.")
        for entry in archive.infolist():
            if entry.is_dir() and prefix.startswith(entry.filename):
                continue
            local = entry.filename.removeprefix(prefix)
            require(local != entry.filename and "/" not in local and local not in files and entry.file_size > 0,
                    "Bundle must contain exactly one release coordinate.")
            files[local] = archive.read(entry)
    artifacts = [name + ending for ending in (".pom", ".aar", "-sources.jar", "-javadoc.jar")]
    if name + ".module" in files:
        artifacts.append(name + ".module")
    expected = set()
    for artifact in artifacts:
        signature = artifact + ".asc"
        require(artifact in files and files.get(signature, b"").startswith(b"-----BEGIN PGP SIGNATURE-----"),
                "Missing release artifact or detached signature.")
        for part in (artifact, signature):
            expected.add(part)
            for algorithm in ("md5", "sha1", "sha256", "sha512"):
                checksum = part + "." + algorithm
                if checksum not in files and (part == signature or algorithm in ("sha256", "sha512")):
                    continue
                # Central mandates the two legacy checksum files for transport compatibility.
                digest = hashlib.new(algorithm, files[part], usedforsecurity=False).hexdigest().encode()
                require(files.get(checksum, b"").strip() == digest, "Missing or inconsistent Maven checksum.")
                expected.add(checksum)
    require(set(files) == expected, "Unexpected bundle entries.")
    pom = ET.fromstring(files[name + ".pom"])
    for field, value in (("groupId", GROUP), ("artifactId", ARTIFACT), ("version", version), ("packaging", "aar")):
        require(pom.findtext("{*}" + field) == value, "Unexpected POM coordinates.")
    require(pom.findtext("{*}licenses/{*}license/{*}name") == "SuperMacaw SDK License", "Check the POM license.")
    check_archive(files[name + ".aar"], ["AndroidManifest.xml", "classes.jar"])
    check_archive(files[name + "-sources.jar"], ["SuperMacaw.kt"])
    check_archive(files[name + "-javadoc.jar"], ["index.html"])


def request(host, method, path, headers=None, data=None):
    # HTTPSConnection does not follow redirects. Never proxy token-bearing requests.
    connection = http.client.HTTPSConnection(host, timeout=60)
    try:
        connection.request(method, path, body=data, headers=headers or {})
        response = connection.getresponse()
        return response.status, response.read(128 * 1024)
    finally:
        connection.close()


def ensure_unused(version, send=request):
    status, _ = send("repo.maven.apache.org", "HEAD", f"/maven2/{folder(version)}{ARTIFACT}-{version}.pom")
    require(status == 404, "The coordinate exists or Central availability could not be confirmed.")


def upload(data, version, env, send=request, wait=time.sleep):
    username = env.get("CENTRAL_TOKEN_USERNAME", "")
    password = env.get("CENTRAL_TOKEN_PASSWORD", "")
    require(username.strip() and password.strip(), "Missing Central Portal token credentials.")
    ensure_unused(version, send)
    token = base64.b64encode(f"{username}:{password}".encode()).decode("ascii")
    headers = {"Authorization": "Bearer " + token}
    boundary = uuid.uuid4().hex
    filename = f"{ARTIFACT}-{version}.zip"
    body = (f'--{boundary}\r\nContent-Disposition: form-data; name="bundle"; filename="{filename}"\r\n'
            'Content-Type: application/octet-stream\r\n\r\n').encode() + data + f"\r\n--{boundary}--\r\n".encode()
    # One upload only. A lost response may still mean the deployment was accepted.
    status, raw = send(PORTAL, "POST", f"{API}/upload?publishingType=AUTOMATIC&name={filename}",
                       {**headers, "Content-Type": f"multipart/form-data; boundary={boundary}"}, body)
    require(status == 201, "Upload was not confirmed. Check Central Portal before retrying.")
    deployment = str(uuid.UUID(raw.decode("ascii").strip()))
    print(f"Central deployment {deployment}", flush=True)
    for _ in range(90):
        wait(10)
        status, raw = send(PORTAL, "POST", f"{API}/status?id={deployment}", headers)
        if status == 429 or 500 <= status <= 599:
            continue
        require(status == 200, "Check deployment status in Central Portal.")
        response = json.loads(raw)
        require(response.get("deploymentId") == deployment, "Unexpected deployment response.")
        state = response.get("deploymentState")
        if state == "PUBLISHED":
            print("Central confirmed publication of " + coordinate(version))
            return
        require(state in ("PENDING", "VALIDATING", "VALIDATED", "PUBLISHING"),
                "Central did not confirm publication. Inspect the deployment privately.")
    raise ReleaseError("Status polling expired. Check the original deployment before rerunning.")


def main():
    require(len(sys.argv) == 2 and sys.argv[1] in ("check", "inspect", "publish"), "Unknown release step.")
    version = authorize(os.environ)
    if sys.argv[1] == "check":
        ensure_unused(version)
        return
    bundle = ROOT / "sdk/build/distributions" / f"{ARTIFACT}-{version}-central.zip"
    data = bundle.read_bytes()
    inspect_bundle(data, version)
    if sys.argv[1] == "publish":
        upload(data, version, os.environ)


if __name__ == "__main__":
    try:
        main()
    except ReleaseError as error:
        sys.exit(str(error))
    except Exception:
        sys.exit("Release checks or transport failed. Review the tag, artifacts and Central Portal privately.")
