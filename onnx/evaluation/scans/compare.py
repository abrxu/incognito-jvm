"""Compare two complete PrintedSample reports. Show only changed rows, never the text."""
import argparse
import hashlib
from pathlib import Path
import re
from typing import NamedTuple

ROOT = Path(__file__).resolve().parent
HEADER = re.compile(r"revision=(\S+) java=(.+) arch=(\S+) manifestSha256=([a-f0-9]{64})")
MODEL = re.compile(r"(\w+) weights=([\w.]+) sha256=([a-f0-9]{64}) vocabSha256=([a-f0-9]{64})")
PAIR = re.compile(r"pair (\w+) (\w+) ([A-Z+]+) (\d+) ([A-Z_]+) covered=([01]) exact=([01]) "
                  r"exposed=(\d+) excess=(\d+) alarm=([01])")
PROFILES = ("PERFORMANCE", "BALANCED", "STRICT")
WEIGHTS = {"portuguese": "model_int8.onnx", "english": "model_quantized.onnx"}

class Sample(NamedTuple):
    root: Path
    manifest: str


FIRST = Sample(ROOT, "407717bfcd0d5b662f314c95b46a5c87dd4771a8909350f8cd50fd9c30fd125e")
RECHECK = Sample(ROOT / "recheck", "be94edea723b151476569eebea7727f00e700ebf803f9a56c52fd149e90f74b2")


class Result(NamedTuple):
    covered: int
    exact: int
    exposed: int
    excess: int
    alarm: int


def units(text):
    return len(text.encode("utf-16-le")) // 2


def expected(before_spanish, sample=FIRST):
    if hashlib.sha256((sample.root / "SHA256SUMS").read_bytes()).hexdigest() != sample.manifest:
        raise ValueError("Changed printed sample manifest")
    for name in ("SHA256SUMS", "SOURCE_SHA256SUMS"):
        for entry in (sample.root / name).read_text(encoding="utf-8").splitlines():
            digest, file = entry.split("  ", 1)
            if hashlib.sha256((sample.root / file).read_bytes()).hexdigest() != digest:
                raise ValueError(f"Changed printed sample file {file}")
    spanish = ("PERFORMANCE",) if before_spanish else ("PERFORMANCE", "PERFORMANCE+SPANISH")
    rows = {}
    for language in ("portuguese", "english", "spanish"):
        for condition in ("clean", "clear", "reduced"):
            clean = condition == "clean"
            path = sample.root / (language + ("" if clean else "-" + condition) + ".txt")
            label = re.compile(r"\[([A-Z_]+)\|([^][]+)]" if clean else r"⟦([A-Z_]+):([^⟦⟧]+)⟧")
            for i, line in enumerate(path.read_text(encoding="utf-8").splitlines(), 1):
                match = label.search(line)
                kind, value = match.groups() if match else ("CONTROL", "")
                for profile in spanish if language == "spanish" else PROFILES:
                    rows[language, condition, profile, i, kind] = units(value), units(label.sub("", line))
    return rows


def read(path, before_spanish=False, sample=FIRST):
    missing = expected(before_spanish, sample)
    prefix = sample.root.name + " "
    header, models, rows = None, {}, {}
    with path.open(encoding="utf-8") as report:
        for line in report:
            if not line.startswith(prefix):
                continue
            text = line[len(prefix):].strip()
            if text.startswith("revision="):
                match = HEADER.fullmatch(text)
                if header or not match or match[4] != sample.manifest or match[1] == "unrecorded":
                    raise ValueError(f"{path}: bad header or manifest")
                header = match.groups()
            elif " weights=" in text:
                match = MODEL.fullmatch(text)
                if not match or match[1] in models or WEIGHTS.get(match[1]) != match[2]:
                    raise ValueError(f"{path}: invalid model record")
                models[match[1]] = match[3], match[4]
            elif text.startswith("pair "):
                match = PAIR.fullmatch(text)
                if not match:
                    raise ValueError(f"{path}: malformed pair")
                key = match[1], match[2], match[3], int(match[4]), match[5]
                if key not in missing:
                    raise ValueError(f"{path}: unknown or duplicate row {key}")
                size, public = missing.pop(key)
                result = Result(*map(int, match.groups()[5:]))
                if (result.exposed > size or result.excess > public or result.exact > result.covered
                        or result.covered != int(size > 0 and not result.exposed)
                        or result.alarm != int(not size and result.excess > 0)):
                    raise ValueError(f"{path}: inconsistent counts for {key}")
                rows[key] = result
    if not header or models.keys() != WEIGHTS.keys() or missing:
        raise ValueError(f"{path}: incomplete metadata or missing rows ({len(missing)})")
    return header[0], (header[1:], models), rows


def compare(before, after, before_spanish=False, sample=FIRST):
    previous, metadata, old = read(before, before_spanish, sample)
    revision, current, new = read(after, sample=sample)
    if previous == revision or metadata != current:
        raise ValueError("Use different revisions with identical JVM, architecture, models and vocabularies")
    print(f"{previous} -> {revision}  paired={len(old)}  added={len(new) - len(old)}")
    for key, a in sorted(old.items()):
        b = new[key]
        if a != b:
            changes = [f"{field}={x}->{y}" for field, x, y in zip(Result._fields, a, b) if x != y]
            print(*key, *changes)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("before", type=Path)
    parser.add_argument("after", type=Path)
    parser.add_argument("--before-spanish", action="store_true", help="First core has no Spanish detector")
    parser.add_argument("--recheck", action="store_true", help="Compare the second printed sample")
    args = parser.parse_args()
    compare(args.before, args.after, args.before_spanish, RECHECK if args.recheck else FIRST)
