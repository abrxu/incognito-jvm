#!/usr/bin/env bash
# Replay either paired evaluation without changing the checkout or the input files.
set -euo pipefail
if [ "$#" -ne 3 ] && { [ "$#" -ne 4 ] || [ "$4" != --recheck ]; }; then
    echo "Usage: bash replay.sh PT_DIRECTORY EN_DIRECTORY NEW_REPORT_DIRECTORY [--recheck]" >&2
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
compare=(python3 onnx/evaluation/scans/compare.py)
if [ "$#" -eq 4 ]; then
    harness=b9f4c27a11458c3c5123e4a3d495f335de3ba138
    revisions=(c43b6f8 93ada20 a790394 ea80c6c)
    recheck=true
    compare+=(--recheck)
else
    harness=97a5b7442ee4b02865f5ea7ba61c4d0664cf2ac1
    revisions=(c43b6f8 d2f3a17 3957e14 93ada20)
    recheck=false
fi
git archive "$harness" | tar -xf - -C "$work"
(cd "$work" && ./mvnw -B -ntp -o -pl onnx -am test-compile) >"$out/build.log" 2>&1 || {
    tail -n 12 "$out/build.log" >&2
    exit 1
}

for revision in "${revisions[@]}"; do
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
        java -Dincognito.ocr.recheck="$recheck" -Dincognito.ocr.pairs=true -Dincognito.revision="$revision" \
            -cp "$source_dir/classes:target/classes:target/test-classes:$runtime" \
            incognito.onnx.PrintedSample "$pt" "$en" "$@"
    ) >"$out/$revision.log"
done

"${compare[@]}" --before-spanish "$out/${revisions[0]}.log" "$out/${revisions[1]}.log"
"${compare[@]}" "$out/${revisions[1]}.log" "$out/${revisions[2]}.log"
"${compare[@]}" "$out/${revisions[2]}.log" "$out/${revisions[3]}.log"
