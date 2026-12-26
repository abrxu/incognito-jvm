#!/bin/sh
# Build the extension and exercise independent consumers with an isolated Maven repository.
set -eu
skip_upstream=false
if [ "${1:-}" = --skip-upstream-tests ]; then
    skip_upstream=true
    shift
fi
if [ "$#" -gt 1 ] || { [ "$#" -eq 1 ] && [ ! -d "$1" ]; }; then
    echo "Usage: sh examples/verify-quarkus.sh [--skip-upstream-tests] [MODEL_ROOT]" >&2
    exit 2
fi
if [ "$#" -eq 1 ]; then
    models=$(CDPATH='' cd -- "$1" && pwd)
    english=$models/pii-en
    if [ ! -d "$english" ]; then
        english=$models/pii-distilbert-en
    fi
    if [ ! -d "$models/pii-br" ] || [ ! -d "$english" ]; then
        printf 'Expected pii-br and either pii-en or pii-distilbert-en under %s.\n' "$models" >&2
        echo "Run ./setup-models and pass ~/.cache/incognito/models to use the default cache." >&2
        exit 2
    fi
fi
cd "$(dirname "$0")/.."
build() {
    ./mvnw -B -ntp -Dquarkus.analytics.disabled=true \
        "-Dmaven.repo.local=$PWD/examples/target/repository" \
        "-Dmaven.repo.local.tail=${MAVEN_REPO_LOCAL:-$HOME/.m2/repository}" "$@"
}

if [ "$skip_upstream" = true ]; then
    # Verify runs these modules on the same JDK. Keep all extension and consumer tests here.
    build -pl micrometer,onnx -am -Dmaven.test.skip=true clean install
    build -f quarkus/pom.xml clean install
else
    build -Pquarkus -pl quarkus/deployment -am clean install
fi
build -f examples/quarkus/pom.xml clean test
build -f examples/quarkus-extension/pom.xml clean verify
if [ "$#" -eq 1 ]; then
    build -f examples/quarkus-onnx/pom.xml -Dquarkus.incognito.onnx.model=pii-br \
        "-Dquarkus.incognito.onnx.directory=$models/pii-br" clean test
    build -f examples/quarkus-onnx/pom.xml -Dquarkus.incognito.onnx.model=pii-distilbert-en \
        "-Dquarkus.incognito.onnx.directory=$english" clean test
fi
