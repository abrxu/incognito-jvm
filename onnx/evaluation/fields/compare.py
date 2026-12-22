"""Compare complete FieldSampleTests reports without printing the examples."""
import argparse
import hashlib
import re
from pathlib import Path
from typing import NamedTuple

ROOT = Path(__file__).resolve().parent
MODELS = {"portuguese": "model_int8.onnx", "english": "model_quantized.onnx"}
PROFILES = ("PERFORMANCE", "BALANCED", "STRICT")
SAMPLES = {
    "portuguese": ("phones/portuguese-phones.txt", PROFILES),
    "english": ("phones/english-phones.txt", PROFILES),
    "spanish": ("spanish/spanish-forms.txt", ("PERFORMANCE", "PERFORMANCE+SPANISH")),
}
LABEL = re.compile(r"\[[A-Z_]+\|([^][]+)]")
PAIR = re.compile(r"pair (\w+) ([A-Z+]+) (\d+) covered=([01]*) exposed=(\d+) excess=(\d+) alarm=([01]) exact=([01]*)")
MODEL = re.compile(r"(\w+) weights=([\w.]+) sha256=([a-f0-9]{64}) vocabSha256=([a-f0-9]{64})")
HEADER = re.compile(r"revision=(\S+) java=(.+) arch=(\S+) manifestSha256=([a-f0-9]{64})")


class Row(NamedTuple):
    covered: str
    exposed: int
    excess: int
    alarm: int
    exact: str


def units(text):
    return len(text.encode("utf-16-le")) // 2


def sha256(path):
    return hashlib.sha256(path.read_bytes()).hexdigest()


def read(path):
    manifest = ROOT / "SHA256SUMS"
    for entry in manifest.read_text(encoding="utf-8").splitlines():
        digest, name = entry.split("  ", 1)
        if digest != sha256(ROOT / name):
            raise ValueError(f"Changed input: {name}")
    expected = {}
    for language, (name, profiles) in SAMPLES.items():
        for i, line in enumerate((ROOT / name).read_text(encoding="utf-8").splitlines(), 1):
            sizes = list(map(units, LABEL.findall(line)))
            for profile in profiles:
                expected[language, profile, i] = sizes, units(LABEL.sub("", line))
    metadata = {}
    rows = {}
    revision = None
    with path.open(encoding="utf-8") as report:
        for line in report:
            if not line.startswith("fields "):
                continue
            data = line.removeprefix("fields ").strip()
            if data.startswith("revision="):
                match = HEADER.fullmatch(data)
                if revision or not match or match[4] != sha256(manifest):
                    raise ValueError(f"{path}: invalid header or manifest")
                revision, metadata["java"], metadata["arch"], _ = match.groups()
            elif " weights=" in data:
                match = MODEL.fullmatch(data)
                if not match or match[1] in metadata or MODELS.get(match[1]) != match[2]:
                    raise ValueError(f"{path}: unexpected model record")
                metadata[match[1]] = match[3], match[4]
            elif data.startswith("pair "):
                match = PAIR.fullmatch(data)
                if not match:
                    raise ValueError(f"{path}: malformed pair")
                language, profile, number, bits, exposed, excess, alarm, exact = match.groups()
                key = language, profile, int(number)
                sizes, public = expected.pop(key, (None, None))
                if sizes is None or len(bits) != len(sizes) or len(exact) != len(sizes):
                    raise ValueError(f"{path}: duplicate, unknown or incorrectly sized row {key}")
                missing = [size for size, bit in zip(sizes, bits) if bit == "0"]
                row = Row(bits, int(exposed), int(excess), int(alarm), exact)
                if (not len(missing) <= row.exposed <= sum(missing) or row.excess > public
                        or row.alarm != int(not sizes and row.excess > 0)
                        or any(a > b for a, b in zip(exact, bits))):
                    raise ValueError(f"{path}: impossible counts for {key}")
                rows[key] = row
    if not revision or revision == "unrecorded" or not MODELS.keys() <= metadata.keys() or expected:
        raise ValueError(f"{path}: incomplete metadata or missing rows ({len(expected)})")
    return revision, metadata, rows


def compare(before, after):
    previous, metadata, old = read(before)
    revision, current, new = read(after)
    if previous == revision or metadata != current:
        raise ValueError("Use different revisions with the same JVM, architecture, weights and vocabularies")
    for language, (_, profiles) in SAMPLES.items():
        for profile in profiles:
            pairs = [(row, new[key]) for key, row in old.items() if key[:2] == (language, profile)]
            print(language, profile, end=" ")
            for field in ("covered", "exact"):
                bits = [(x, y) for a, b in pairs for x, y in zip(getattr(a, field), getattr(b, field))]
                print(f"{field}Gained={sum(x < y for x, y in bits)} {field}Lost={sum(x > y for x, y in bits)}", end=" ")
            for field in ("exposed", "excess", "alarm"):
                changes = [getattr(b, field) - getattr(a, field) for a, b in pairs]
                print(f"{field}Up={sum(n > 0 for n in changes)} {field}Down={sum(n < 0 for n in changes)}", end=" ")
            print(f"rows={len(pairs)}")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("before", type=Path)
    parser.add_argument("after", type=Path)
    args = parser.parse_args()
    compare(args.before, args.after)
