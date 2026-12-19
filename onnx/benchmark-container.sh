set -eu
if [ "$#" -ne 7 ] && [ "$#" -ne 9 ]; then
    printf 'Usage: sh onnx/benchmark-container.sh cpus memory-mib pt|en concurrency rate seconds workers [pending timeout-ms]\n' >&2
    exit 2
fi
cpus=$1
memory=$2
lang=$3
shift 3
case "$lang" in
    pt) model=pii-br ;;
    en) model=pii-en ;;
    *) exit 2 ;;
esac
host=${DOCKER_HOST:-$(docker context inspect --format '{{.Endpoints.docker.Host}}')}
case "$host" in
    unix://*) ;;
    *) printf 'Use a local Unix socket\n' >&2; exit 2 ;;
esac
project=$(CDPATH='' cd "$(dirname "$0")/.." && pwd)
models=${MODEL_ROOT:-$project/../models}
runtime=${MAVEN_REPO_LOCAL:-$HOME/.m2/repository}/com/microsoft/onnxruntime/onnxruntime/1.22.0/onnxruntime-1.22.0.jar
image=${JAVA_IMAGE:-eclipse-temurin:21-jdk}
docker --host "$host" run --rm -i --pull never --network none --read-only \
    --user 65534:65534 --cap-drop ALL --security-opt no-new-privileges \
    --env "MESSAGES_PER_INPUT=${MESSAGES_PER_INPUT:-1}" \
    --cgroupns private --cpus "$cpus" --memory "${memory}m" --memory-swap "${memory}m" \
    --tmpfs /tmp:rw,exec,nosuid,nodev,size=64m,mode=1777 --pids-limit 256 \
    --mount "type=bind,source=$project/core/target/classes,target=/core,readonly" \
    --mount "type=bind,source=$project/onnx/target/classes,target=/onnx-classes,readonly" \
    --mount "type=bind,source=$project/onnx/target/test-classes,target=/bench/onnx/src/test/resources,readonly" \
    --mount "type=bind,source=$models/$model,target=/model,readonly" \
    --mount "type=bind,source=$runtime,target=/runtime.jar,readonly" \
    --workdir /bench --entrypoint /bin/bash "$image" -s -- "$cpus" "$memory" "$lang" "$@" <<'BASH'
set -eu -o pipefail
group=/sys/fs/cgroup
read -r quota period < "$group/cpu.max"
read -r max < "$group/memory.max"
read -r swap < "$group/memory.swap.max"
printf 'arch=%s cpu.max=%s/%s memory.max=%s memory.swap.max=%s\n' "$(uname -m)" "$quota" "$period" "$max" "$swap"
test "$quota" -eq "$(($1 * period))"
test "$max" -eq "$(($2 * 1048576))"
test "$swap" -eq 0
language=$3
shift 3
snapshot() {
    printf 'cgroup=%s memory.current=%s memory.peak=%s' "$1" "$(<"$group/memory.current")" "$(<"$group/memory.peak")"
    while read -r key value; do
        case "$key" in
            usage_usec|nr_periods|nr_throttled|throttled_usec|max|oom|oom_kill) printf ' %s=%s' "$key" "$value" ;;
        esac
    done < <(cat "$group/cpu.stat" "$group/memory.events")
    while read -r key value; do
        case "$key" in
            anon|file) printf ' %s=%s' "$key" "$value" ;;
        esac
    done < "$group/memory.stat"
    printf '\n'
}
snapshot before
trap 'snapshot after' EXIT
java -showversion "-Dincognito.benchmark.messages=$MESSAGES_PER_INPUT" -Xms128m -Xmx128m -XX:+AlwaysPreTouch -cp /core:/onnx-classes:onnx/src/test/resources:/runtime.jar \
    incognito.onnx.ArrivalBenchmark "$language" /model "$@" |
    while IFS= read -r line; do
        case "$line" in
            warm:*) snapshot warm ;;
            rate=*) snapshot measured ;;
        esac
        printf '%s\n' "$line"
    done
BASH
