set -eu
root=$(CDPATH='' cd "$(dirname "$0")/.." && pwd)
repository="$root/examples/target/repository"
cache=${MAVEN_REPO_LOCAL:-$HOME/.m2/repository}
version=0.1.0
build='./mvnw -pl starter,model-setup -am package'
if [ "${1:-}" = plain ]; then
    build='./mvnw -q -pl core -am package -DskipTests'
fi

usage() {
    printf 'Usage: sh examples/verify.sh [stage | models | plain [-o] | kotlin [-o] | local [-o] | reference [-o]]\n' >&2
    exit 2
}

case "$#:${1:-}:${2:-}" in
    0::|1:stage:|1:plain:|2:plain:-o|1:reference:|1:models:|1:kotlin:|1:local:|2:kotlin:-o|2:local:-o|2:reference:-o) ;;
    *) usage ;;
esac

stage() {
    artifact=incognito-$1
    destination="$repository/io/github/abrxu/$artifact/$version"
    mkdir -p "$destination"
    cp "$root/$2/pom.xml" "$destination/$artifact-$version.pom"
    if [ "$2" != . ]; then
        jar="$root/$2/target/$artifact-$version.jar"
        if [ ! -f "$jar" ]; then
            printf 'Missing %s. Run %s first.\n' "$jar" "$build" >&2
            exit 1
        fi
        cp "$jar" "$destination/"
    fi
}

stage parent .
stage core core
if [ "${1:-}" = plain ]; then
    shift
    exec "$root/mvnw" -q "-Dmaven.repo.local=$repository" "-Dmaven.repo.local.tail=$cache" \
        -f "$root/examples/plain/pom.xml" clean test "$@"
fi
stage micrometer micrometer
if [ "${1:-}" != local ]; then
    stage spring-ai spring-ai
fi
stage spring-boot-starter starter

if [ "${1:-}" = stage ]; then
    exit 0
fi

if [ "${1:-}" = models ]; then
    stage model-setup model-setup
    stage onnx onnx
    exit 0
fi

if [ "$#" -gt 0 ]; then
    app=$1
    shift
    if [ "$app" = reference ]; then
        stage model-setup model-setup
        stage onnx onnx
    fi
    exec "$root/mvnw" -B -ntp "-Dmaven.repo.local=$repository" "-Dmaven.repo.local.tail=$cache" \
        -f "$root/examples/$app/pom.xml" clean verify "$@"
fi

for app in plain boot; do
    "$root/mvnw" -B -ntp -o "-Dmaven.repo.local=$repository" "-Dmaven.repo.local.tail=$cache" \
        -f "$root/examples/$app/pom.xml" clean test
done
