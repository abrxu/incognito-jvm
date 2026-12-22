"""Render frozen extracts and run Tesseract locally. Never overwrite the reviewed records."""
import argparse
import os
from pathlib import Path
import re
import subprocess
import tempfile

ROOT = Path(__file__).resolve().parent
LANGUAGES = {"portuguese": "por", "english": "eng", "spanish": "spa"}
MARK = re.compile(r"\[([A-Z_]+)\|([^\[\]]+)\]")
REVIEWED = re.compile(r"⟦([A-Z_]+):([^⟦⟧]+)⟧")


def align(printed, observed):
    """Return edit distance and one minimal alignment, ignoring no characters."""
    costs = [list(range(len(observed) + 1))]
    for i, left in enumerate(printed, 1):
        row = [i]
        for j, right in enumerate(observed, 1):
            row.append(min(costs[-1][j - 1] + int(left != right), row[-1] + 1, costs[-1][j] + 1))
        costs.append(row)
    i, j = len(printed), len(observed)
    pairs = []
    while i or j:
        if i and j and costs[i][j] == costs[i - 1][j - 1] + int(printed[i - 1] != observed[j - 1]):
            i -= 1
            j -= 1
            pairs.append((i, j))
        elif i and costs[i][j] == costs[i - 1][j] + 1:
            i -= 1
        else:
            j -= 1
    return costs[-1][-1], pairs


def propose(marked, observed, pairs):
    match = MARK.search(marked)
    if not match:
        return observed
    first = match.start()
    span = [j for i, j in pairs if first <= i < first + len(match[2]) and not observed[j].isspace()]
    if not span:
        raise ValueError("Value erased by OCR. Document and account for this row separately.")
    start, end = min(span), max(span) + 1
    return observed[:start] + f"⟦{match[1]}:{observed[start:end]}⟧" + observed[end:]


def recognize(image, language):
    result = subprocess.run(
        ["tesseract", str(image), "stdout", "-l", language, "--psm", "7", "--dpi", "160"],
        env={**os.environ, "OMP_THREAD_LIMIT": "1"}, check=True, timeout=20, stdout=subprocess.PIPE)
    line = result.stdout.decode("utf-8").removesuffix("\n")
    if not line.strip() or any(c in line for c in "\r\n⟦⟧"):
        raise ValueError(f"Missing or unexpected OCR output for {image.name}")
    return line


def evaluate(args, name, language, tmp):
    marked = (ROOT / f"{name}.txt").read_text(encoding="utf-8").splitlines()
    printed = [MARK.sub(r"\2", row) for row in marked]
    expected = (36, 20) if args.transfer else (48, 32)
    if (len(marked), sum(bool(MARK.search(row)) for row in marked)) != expected:
        raise ValueError(f"Unexpected sample for {name}")
    (tmp / "input").write_text("\n".join(printed) + "\n", encoding="utf-8")
    subprocess.run(["java", "-Djava.awt.headless=true", str(ROOT / "RenderLines.java"), str(args.font),
                    str(tmp), str(tmp / "input")], timeout=60, check=True)
    for condition in ("clear", "reduced"):
        filename = f"{name}-{condition}.txt"
        edits = changes = 0
        output = []
        for i, original in enumerate(printed):
            observed = recognize(tmp / f"{condition}-{i}.png", language)
            distance, pairs = align(original, observed)
            edits += distance
            changes += distance > 0
            output.append(propose(marked[i], observed, pairs) if args.draft else observed)
        if args.draft:
            with (args.draft / filename).open("x", encoding="utf-8", newline="\n") as out:
                out.write("\n".join(output) + "\n")
        else:
            reviewed = (ROOT / filename).read_text(encoding="utf-8").splitlines()
            if [REVIEWED.sub(r"\2", row) for row in reviewed] != output:
                raise ValueError(f"OCR text differs from the frozen transcription in {filename}")
        print(f"{name} {condition} changed={changes}/{len(output)} edits={edits}/{sum(map(len, printed))}")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("font", type=Path)
    parser.add_argument("--transfer", action="store_true", help="Use the 36-line transfer set")
    parser.add_argument("--draft", type=Path, help="Create a new directory of provisional labels for blind review")
    options = parser.parse_args()
    if options.draft:
        options.draft.mkdir()
    with tempfile.TemporaryDirectory() as directory:
        for sample, code in LANGUAGES.items():
            evaluate(options, sample, code, Path(directory))
