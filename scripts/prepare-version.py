"""Update current Incognito coordinates for review. Never create or push a tag."""
import re
import sys

from release import ROOT, VERSION, bump, project_version


def prepare(version):
    old = project_version()
    if not VERSION.fullmatch(version) or bump(old, version) == "unchanged":
        raise SystemExit(f"Expected a final version newer than {old}")

    # Keep historical measurements, policy examples and third-party versions intact.
    files = [ROOT / "pom.xml", *ROOT.glob("*/pom.xml"), *ROOT.glob("quarkus/*/pom.xml"),
             *ROOT.glob("examples/*/pom.xml")]
    files.extend(ROOT / path for path in (
        "README.md", "QUICKSTART.md", "STARTER.md", "QUARKUS.md", "ONNX.md",
        "examples/README.md", "examples/verify.sh", "examples/gradle/README.md",
        "examples/gradle/build.gradle.kts", "examples/reference/README.md",
        "examples/reference/MIXED.md", "examples/reference/run_load.py"))
    literal = re.escape(old)
    # Child POMs reference the parent, and the reference app has its own JAR version.
    coordinate = re.compile(
        rf"(<artifactId>incognito-[^<]+</artifactId>\s*<version>|<incognito.version>){literal}(?=<)")
    for file in files:
        text = file.read_text()
        if file.suffix == ".xml":
            updated = coordinate.sub(rf"\g<1>{version}", text)
        else:
            updated = re.sub(rf"(?<![\d.]){literal}(?!\d|\.\d)", version, text)
        if updated != text:
            file.write_text(updated)
            print(file.relative_to(ROOT))
    print(f"Review {old} -> {version} with git diff and run the release preview.")


if __name__ == "__main__":
    if len(sys.argv) != 2:
        sys.exit("Usage: python3 scripts/prepare-version.py X.Y.Z")
    prepare(sys.argv[1])
