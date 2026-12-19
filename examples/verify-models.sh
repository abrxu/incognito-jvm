#!/bin/sh
# Manual qualification only. See THIRD-PARTY.md before fetching weights.
set -eu
cd "$(dirname "$0")/.."
if [ "$#" -ne 1 ] || [ -z "$1" ]; then
    echo "Usage: sh examples/verify-models.sh MODEL_ROOT" >&2
    exit 2
fi
mkdir -p -- "$1"
models=$(CDPATH='' cd -- "$1" && pwd)
cache=${MAVEN_REPO_LOCAL:-$HOME/.m2/repository}
./mvnw -B -ntp -pl starter,model-setup -am -DskipTests package
sh examples/verify.sh models
provision() {
    ./mvnw -B -ntp -f examples/reference/pom.xml \
        "-Dmaven.repo.local=$PWD/examples/target/repository" "-Dmaven.repo.local.tail=$cache" \
        "-Dincognito.model=$1" "-Dincognito.modelDirectory=$models/$2" generate-resources
}
provision pii-br pii-br
provision pii-distilbert-en pii-en
./mvnw -B -ntp clean verify -Dincognito.holdout=true -Dincognito.breakdown=true \
    "-Dincognito.ptbr.directory=$models/pii-br" "-Dincognito.en.directory=$models/pii-en"

# Maven treats disabled tests as successful. Require actual execution of
# the model suites as well as a clean reactor build.
python3 - <<'PY'
from pathlib import Path
import xml.etree.ElementTree as ET

for module in ('onnx', 'starter', 'demo'):
    reports = Path(module, 'target/surefire-reports').glob('TEST-*.xml')
    suites = [ET.parse(report).getroot() for report in reports]
    tests = sum(int(s.attrib['tests']) for s in suites)
    skipped = sum(int(s.attrib['skipped']) for s in suites)
    print(f'{module} tests={tests} skipped={skipped}')
    if not tests or skipped:
        raise SystemExit(f'Incomplete model qualification in {module}')
PY
