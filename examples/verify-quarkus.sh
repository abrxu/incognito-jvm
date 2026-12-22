#!/bin/sh
# Build the extension and exercise independent consumers with an isolated Maven repository.
set -eu
if [ "$#" -gt 1 ] || { [ "$#" -eq 1 ] && [ ! -d "$1" ]; }; then
    echo "Usage: sh examples/verify-quarkus.sh [MODEL_ROOT]" >&2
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

build -Pquarkus -pl quarkus/deployment -am clean install
build -f examples/quarkus/pom.xml clean test
build -f examples/quarkus-extension/pom.xml clean verify
if [ "$#" -eq 1 ]; then
    build -f examples/quarkus-onnx/pom.xml -Dquarkus.incognito.onnx.model=pii-br \
        "-Dquarkus.incognito.onnx.directory=$models/pii-br" clean test
    build -f examples/quarkus-onnx/pom.xml -Dquarkus.incognito.onnx.model=pii-distilbert-en \
        "-Dquarkus.incognito.onnx.directory=$english" clean test
fi
