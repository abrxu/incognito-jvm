"""Compare two complete OcrHoldoutTests reports without printing the messages."""
import argparse
import re
from pathlib import Path

ROOT = Path(__file__).resolve().parent
LANGUAGES = ("portuguese", "english")
PROFILES = ("PERFORMANCE", "BALANCED", "STRICT")
PAIR = re.compile(r"(\w+) (\w+) (\d+) covered=([01]*) exposed=(\d+) excess=(\d+)")
LABEL = re.compile(r"\[[A-Z_]+\|([^][]+)]")


def units(value):
    return len(value.encode("utf-16-le")) // 2


def read(path):
    expected = {}
    for language in LANGUAGES:
        lines = (ROOT / f"{language}.txt").read_text(encoding="utf-8").splitlines()
        for profile in PROFILES:
            for number, line in enumerate(lines, 1):
                sizes = tuple(map(units, LABEL.findall(line)))
                expected[language, profile, number] = sizes, units(LABEL.sub("", line))
    inputs = {}
    pairs = {}
    revision = None
    with path.open(encoding="utf-8") as log:
        for line in log:
            if not line.startswith("ocr-holdout "):
                continue
            fields = line.removeprefix("ocr-holdout ").strip()
            if fields.startswith("pair "):
                match = PAIR.fullmatch(fields.removeprefix("pair "))
                if not match:
                    raise ValueError(f"{path}: invalid pair")
                language, profile, number, bits, exposed, excess = match.groups()
                key = language, profile, int(number)
                sizes, public = expected.pop(key, (None, None))
                if sizes is None or len(bits) != len(sizes):
                    raise ValueError(f"{path}: duplicate, unknown or incorrectly sized row {key}")
                uncovered = [size for bit, size in zip(bits, sizes) if bit == "0"]
                if not len(uncovered) <= int(exposed) <= sum(uncovered) or int(excess) > public:
                    raise ValueError(f"{path}: impossible unit counts for {key}")
                pairs[key] = bits, int(exposed), int(excess)
            elif " sha256=" in fields:
                key, digest = fields.split(" sha256=", 1)
                if key in inputs or not re.fullmatch("[a-f0-9]{64}", digest):
                    raise ValueError(f"{path}: invalid or duplicate input hash")
                inputs[key] = digest
            elif fields.startswith("revision="):
                match = re.fullmatch(r"revision=(\S+) java=(.+)", fields)
                if revision or not match:
                    raise ValueError(f"{path}: ambiguous runtime")
                revision, inputs["java"] = match.groups()
    if not revision or revision == "unrecorded":
        raise ValueError(f"{path}: missing revision")
    if expected:
        raise ValueError(f"{path}: missing {len(expected)} rows")
    for entry in (ROOT / "SHA256SUMS").read_text(encoding="utf-8").splitlines():
        digest, file = entry.split("  ")
        if inputs.get("input " + file) != digest:
            raise ValueError(f"{path}: wrong or absent digest for {file}")
    for key in ("java", "portuguese weights=model_int8.onnx", "english weights=model_quantized.onnx"):
        if not inputs.get(key):
            raise ValueError(f"{path}: missing {key}")
    return revision, inputs, pairs


def compare(before, after):
    previous, metadata, old = read(before)
    revision, current, new = read(after)
    if previous == revision:
        raise ValueError("Expected two different revisions")
    if metadata != current:
        raise ValueError("The two reports must use the same Java runtime, inputs and weights")
    for language in LANGUAGES:
        for profile in PROFILES:
            gained = lost = less_exposed = more_exposed = less_excess = more_excess = 0
            for key, (bits, exposed, excess) in old.items():
                if key[:2] != (language, profile):
                    continue
                now, exposure, extra = new[key]
                gained += sum(a < b for a, b in zip(bits, now))
                lost += sum(a > b for a, b in zip(bits, now))
                less_exposed += exposure < exposed
                more_exposed += exposure > exposed
                less_excess += extra < excess
                more_excess += extra > excess
            print(f"{language} {profile} gained={gained} lost={lost} "
                  f"lessExposed={less_exposed} moreExposed={more_exposed} "
                  f"lessExcess={less_excess} moreExcess={more_excess}")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("before", type=Path)
    parser.add_argument("after", type=Path)
    args = parser.parse_args()
    compare(args.before, args.after)
