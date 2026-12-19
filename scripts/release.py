"""Compare this release with the public Incognito JVM artifacts on Maven Central."""
import argparse
import hashlib
from pathlib import Path
import re
import subprocess
import tempfile
from urllib.error import HTTPError
from urllib.request import urlopen
import xml.etree.ElementTree as ET
from zipfile import ZipFile

ROOT = Path(__file__).resolve().parents[1]
LIBRARIES = ("core", "micrometer", "model-setup", "onnx", "spring-ai",
             "spring-boot-starter", "quarkus", "quarkus-deployment")
CENTRAL = "https://repo.maven.apache.org/maven2/"
GROUP = "io/github/abrxu/"
JAPICMP = "com/github/siom79/japicmp/japicmp/0.25.7/japicmp-0.25.7-jar-with-dependencies.jar"
JAPICMP_SHA256 = "8f3613d8796c2d8cdbd09c6c81a5941799be1621532656d2dd00d77da89880fc"
NUMBER = r"(?:0|[1-9][0-9]*)"
VERSION = re.compile(rf"{NUMBER}\.{NUMBER}\.{NUMBER}")


def project_version():
    value = ET.parse(ROOT / "pom.xml").findtext("{*}version", "")
    if not VERSION.fullmatch(value):
        raise SystemExit(f"Expected a final release version, got {value!r}")
    return value


def version_key(value):
    return tuple(map(int, value.split(".")))


def bump(old, new):
    previous, candidate = version_key(old), version_key(new)
    if candidate < previous:
        raise SystemExit(f"Candidate {new} predates published version {old}")
    for index, kind in enumerate(("major", "minor", "patch")):
        if candidate[index] != previous[index]:
            return kind
    return "unchanged"


def download(path):
    with urlopen(CENTRAL + path, timeout=30) as response:
        return response.read()


def published_version(candidate):
    try:
        metadata = download(GROUP + "incognito-parent/maven-metadata.xml")
    except HTTPError as exc:
        if exc.code == 404 and candidate == "0.1.0":
            return None
        raise
    versions = [v.text for v in ET.fromstring(metadata).findall("./versioning/versions/version")
                if VERSION.fullmatch(v.text or "")]
    if not versions:
        raise SystemExit("Central returned no usable stable baseline")
    return max(versions, key=version_key)


def check_tag(tag, candidate):
    if tag != "v" + candidate:
        raise SystemExit(f"Expected tag v{candidate}")
    head = subprocess.check_output(["git", "rev-parse", "HEAD"], text=True).strip()
    target = subprocess.check_output(["git", "rev-parse", f"refs/tags/{tag}^{{commit}}"], text=True).strip()
    if target != head:
        raise SystemExit("Tag does not identify this checkout")
    subprocess.run(["git", "merge-base", "--is-ancestor", "HEAD", "origin/main"], check=True)


def compare(tool, old, new, kind):
    args = ["java", "-jar", str(tool), "--old", str(old), "--new", str(new),
            "--only-modified", "-a", "protected", "--ignore-missing-classes"]
    if kind != "major":
        args += ["--error-on-binary-incompatibility", "--error-on-source-incompatibility"]
    if kind == "patch":
        args.append("--error-on-modifications")
    subprocess.run(args, check=True)


def jar_path(module, version):
    name = "incognito-" + module
    return f"{GROUP}{name}/{version}/{name}-{version}.jar"


def check_api(bundle, baseline, candidate, kind):
    with tempfile.TemporaryDirectory() as directory, ZipFile(bundle) as archive:
        tool = Path(directory) / "japicmp.jar"
        binary = download(JAPICMP)
        if hashlib.sha256(binary).hexdigest() != JAPICMP_SHA256:
            raise SystemExit("Unexpected japicmp checksum")
        tool.write_bytes(binary)
        for module in LIBRARIES:
            print(f"Checking incognito-{module}", flush=True)
            previous = Path(directory) / f"incognito-{module}-old.jar"
            current = Path(directory) / f"incognito-{module}-new.jar"
            previous.write_bytes(download(jar_path(module, baseline)))
            current.write_bytes(archive.read(jar_path(module, candidate)))
            compare(tool, previous, current, kind)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("bundle")
    parser.add_argument("--tag", help="Enforce the release tag, main ancestry and a new version")
    args = parser.parse_args()
    candidate = project_version()
    if args.tag:
        check_tag(args.tag, candidate)
    baseline = published_version(candidate)
    if baseline is None:
        print("Initial 0.1.0 build. No published parent POM to compare yet.")
        return
    kind = bump(baseline, candidate)
    print(f"Last published version {baseline}, candidate {candidate} ({kind})", flush=True)
    if args.tag:
        if kind == "unchanged":
            raise SystemExit(f"Version {candidate} is already published")
        subprocess.run(["git", "merge-base", "--is-ancestor", f"refs/tags/v{baseline}", "HEAD"],
                       check=True)
    check_api(args.bundle, baseline, candidate, kind)


if __name__ == "__main__":
    main()
