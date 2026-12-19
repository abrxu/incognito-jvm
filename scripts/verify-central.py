"""Check the locally built Central bundle before handing it to Sonatype."""
import argparse
import hashlib
import io
from pathlib import Path
import re
import subprocess
import tempfile
import xml.etree.ElementTree as ET
from zipfile import ZipFile

ROOT = Path(__file__).resolve().parents[1]
LICENSE = (ROOT / "LICENSE").read_bytes()
LIBRARIES = ("core", "micrometer", "model-setup", "onnx", "spring-ai",
             "spring-boot-starter", "quarkus", "quarkus-deployment")
PARENTS = ("parent", "quarkus-parent")
CHECKSUMS = ("md5", "sha1", "sha256", "sha512")


def expected_files(version):
    for module in PARENTS + LIBRARIES:
        artifact = "incognito-" + module
        base = f"io/github/abrxu/{artifact}/{version}/{artifact}-{version}"
        yield base + ".pom"
        if module in LIBRARIES:
            for suffix in (".jar", "-sources.jar", "-javadoc.jar"):
                yield base + suffix


def check_jar(name, data):
    with ZipFile(io.BytesIO(data)) as jar:
        files = jar.namelist()
        excluded = (".onnx", ".safetensors", "tokenizer.json", "vocab.txt",
                    ".so", ".dll", ".dylib", ".jar")
        if any(f.lower().endswith(excluded) for f in files):
            raise SystemExit(f"Unexpected model, native library or nested JAR in {name}")
        if "META-INF/LICENSE" not in files or jar.read("META-INF/LICENSE") != LICENSE:
            raise SystemExit(f"Missing or incorrect project license in {name}")
        if name.endswith("-javadoc.jar"):
            if "index.html" not in files:
                raise SystemExit(f"Missing Javadoc index in {name}")
        else:
            suffix = ".java" if name.endswith("-sources.jar") else ".class"
            if not any(f.endswith(suffix) for f in files):
                raise SystemExit(f"Missing {suffix} files in {name}")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("bundle", type=Path)
    mode = parser.add_mutually_exclusive_group(required=True)
    mode.add_argument("--signed", action="store_true")
    mode.add_argument("--unsigned", action="store_true")
    parser.add_argument("--tag", help="Require the release tag to match the root POM")
    args = parser.parse_args()
    version = ET.parse(ROOT / "pom.xml").findtext("{*}version", "")
    if not re.fullmatch(r"[0-9]+\.[0-9]+\.[0-9]+", version):
        raise SystemExit(f"Expected a final release version, got {version!r}")
    if args.tag is not None and args.tag != "v" + version:
        raise SystemExit(f"Expected tag v{version}")

    payloads = list(expected_files(version))
    suffixes = ["", *("." + algorithm for algorithm in CHECKSUMS)]
    if args.signed:
        suffixes.append(".asc")
    expected = {name + suffix for name in payloads for suffix in suffixes}
    with ZipFile(args.bundle) as bundle, tempfile.TemporaryDirectory() as directory:
        names = [f.filename for f in bundle.infolist() if not f.is_dir()]
        if len(names) != len(set(names)):
            raise SystemExit("Duplicate files in bundle")
        if expected != set(names):
            raise SystemExit(f"Missing {sorted(expected - set(names))}, "
                             f"unexpected {sorted(set(names) - expected)}")
        signature = Path(directory) / "signature.asc"
        for name in payloads:
            data = bundle.read(name)
            for algorithm in CHECKSUMS:
                digest = hashlib.new(algorithm, data, usedforsecurity=False).hexdigest()
                if bundle.read(name + "." + algorithm).decode("ascii").strip() != digest:
                    raise SystemExit(f"Incorrect {algorithm} checksum for {name}")
            if name.endswith(".jar"):
                check_jar(name, data)
            if args.signed:
                signature.write_bytes(bundle.read(name + ".asc"))
                subprocess.run(["gpg", "--batch", "--quiet", "--verify", signature, "-"],
                               input=data, check=True)
    print(f"Verified {len(payloads)} artifacts for {version}, signed={args.signed}")


if __name__ == "__main__":
    main()
