import hashlib
import json
from pathlib import Path
import subprocess
import sys
import tempfile

models = {
    "pii-br": (
        "brennocm/PII-BR",
        "42f9202e1431c0daf8f1a8e7ab98db9097a3c280",
        "model_int8.onnx",
        "70ddf90720a1275fe66be7c9122ec5fc6163e769d3335e08b28e5af0abf71b63",
        "tokenizer.json",
        "ae94988a28fa11fafe67a906e4fb193773779b009aa383c4d218ca649819a0c9",
        "69c28584c67a0e5018f85ca734aa272cc38e26b5dd0d33fffa28059299f21707",
    ),
    "pii-distilbert-en": (
        "ChadTollison/pii-distilbert-v5",
        "65dff25ab51fd09349796ef93223d0f88e9a8951",
        "model_quantized.onnx",
        "d4b83e05c192ef949fb84889afbbf9b321d0ca580e9b82f509c913867f3755ac",
        "vocab.txt",
        "eeaa9875b23b04b4c54ef759d03db9d1ba1554838f8fb26c5d96fa551df93d02",
        "eeaa9875b23b04b4c54ef759d03db9d1ba1554838f8fb26c5d96fa551df93d02",
    ),
}


def verify(path, digest):
    with path.open("rb") as data:
        sha = hashlib.sha256()
        for chunk in iter(lambda: data.read(65536), b""):
            sha.update(chunk)
        actual = sha.hexdigest()
    if actual != digest:
        raise ValueError(f"Unexpected artifact: {path.name}")


def install(directory, key="pii-br"):
    project, revision, model_name, model_hash, source, source_hash, vocab_hash = models[key]
    url = f"https://huggingface.co/{project}/resolve/{revision}"
    directory.mkdir(parents=True, exist_ok=True)
    if any(directory.iterdir()):
        raise FileExistsError("Choose an empty model directory")
    with tempfile.TemporaryDirectory(dir=directory) as temp:
        model = Path(temp, model_name)
        tokenizer = Path(temp, source)
        vocab = Path(temp, "vocab.txt")
        for path, name, digest in [
            (model, f"onnx/{model_name}", model_hash),
            (tokenizer, source, source_hash),
        ]:
            subprocess.run(["curl", "-fsSL", "--proto", "=https", "--retry", "2", "-o", path, f"{url}/{name}"], check=True)
            verify(path, digest)
        if source == "tokenizer.json":
            words = json.loads(tokenizer.read_text(encoding="utf-8"))["model"]["vocab"]
            vocab.write_bytes(("\n".join(sorted(words, key=words.get)) + "\n").encode())
            verify(vocab, vocab_hash)
        for item in (vocab, model):
            item.replace(directory / item.name)


if __name__ == "__main__":
    if len(sys.argv) not in (2, 3) or len(sys.argv) == 3 and sys.argv[2] not in models:
        raise SystemExit("Usage: python3 onnx/setup.py DIRECTORY [pii-br|pii-distilbert-en]")
    install(Path(sys.argv[1]), *sys.argv[2:])
