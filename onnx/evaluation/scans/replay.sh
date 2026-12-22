#!/usr/bin/env bash
# Replay the first paired evaluation without changing the checkout or the input files.
set -euo pipefail
if [ "$#" -ne 3 ]; then
    echo "Usage: bash replay.sh PT_DIRECTORY EN_DIRECTORY NEW_REPORT_DIRECTORY" >&2
    exit 2
fi
pt=$(cd "$1" && pwd)
en=$(cd "$2" && pwd)
mkdir "$3"
out=$(cd "$3" && pwd)
cd "$(dirname "$0")/../../.."

repo=$HOME/.m2/repository
runtime="$repo/com/microsoft/onnxruntime/onnxruntime/1.22.0/onnxruntime-1.22.0.jar"
test -s "$runtime" || { echo "Missing $runtime" >&2; exit 1; }
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
git archive 97a5b7442ee4b02865f5ea7ba61c4d0664cf2ac1 | tar -xf - -C "$work"
(cd "$work" && ./mvnw -B -ntp -o -pl onnx -am test-compile) >"$out/build.log" 2>&1 || {
    tail -n 12 "$out/build.log" >&2
    exit 1
}

for revision in c43b6f8 d2f3a17 3957e14 93ada20; do
    source_dir=$work/$revision
    mkdir -p "$source_dir/classes"
    git archive "$revision" core/src/main/java | tar -xf - -C "$source_dir"
    (
        cd "$source_dir"
        find core/src/main/java -name '*.java' -print > sources
        javac --release 21 -encoding UTF-8 -d classes @sources
    )
    set --
    if [ "$revision" = c43b6f8 ]; then
        set -- --before-spanish
    fi
    (
        cd "$work/onnx"
        java -Dincognito.ocr.pairs=true -Dincognito.revision="$revision" \
            -cp "$source_dir/classes:target/classes:target/test-classes:$runtime" \
            incognito.onnx.PrintedSample "$pt" "$en" "$@"
    ) >"$out/$revision.log"
done

compare=onnx/evaluation/scans/compare.py
python3 "$compare" --before-spanish "$out/c43b6f8.log" "$out/d2f3a17.log"
python3 "$compare" "$out/d2f3a17.log" "$out/3957e14.log"
python3 "$compare" "$out/3957e14.log" "$out/93ada20.log"
