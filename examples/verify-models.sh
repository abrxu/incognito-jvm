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
english=$models/pii-en
if [ ! -d "$english" ] && [ -d "$models/pii-distilbert-en" ]; then
    english=$models/pii-distilbert-en
fi
cache=${MAVEN_REPO_LOCAL:-$HOME/.m2/repository}
./mvnw -B -ntp -pl starter,model-setup -am -DskipTests package
sh examples/verify.sh models
reference() {
    ./mvnw -B -ntp -f examples/reference/pom.xml \
        "-Dmaven.repo.local=$PWD/examples/target/repository" "-Dmaven.repo.local.tail=$cache" "$@"
}
reference -Dincognito.setup.model=pii-br "-Dincognito.setup.directory=$models/pii-br" generate-resources
reference -Dincognito.setup.model=pii-distilbert-en "-Dincognito.setup.directory=$english" generate-resources
# The Spanish download is optional. Qualify it when an operator has provisioned it.
set -- -DexcludedGroups=spanish-model
if [ -d "$models/ner-es" ]; then
    set -- "-Dincognito.es.directory=$models/ner-es"
fi
./mvnw -B -ntp clean verify "$@" -Dincognito.holdout=true -Dincognito.breakdown=true \
    "-Dincognito.ptbr.directory=$models/pii-br" "-Dincognito.en.directory=$english"

# Stage the verified JARs again and require the exact templates on all 42 turns.
# The timed load test also accepts a consistently rejected non-control turn.
sh examples/verify.sh models
reference clean verify "-Dincognito.ptbr.directory=$models/pii-br" "-Dincognito.en.directory=$english"

# Maven treats disabled tests as successful. Require actual execution of
# the model suites as well as a clean reactor build.
python3 - "$models" <<'PY'
import sys
from pathlib import Path
import xml.etree.ElementTree as ET

required = {
    'onnx': {
        'ChallengeTests.brazilianPortuguese', 'ChallengeTests.english',
        'IntakeTests.portuguese', 'IntakeTests.english',
        'OcrSampleTests.portugueseModelKeepsLabeledFieldCoverage',
        'OcrSampleTests.englishModelKeepsLabeledFieldCoverage',
        'OcrHoldoutTests.portuguese', 'OcrHoldoutTests.english',
        'FieldSampleTests.portuguese', 'FieldSampleTests.english',
        'PrintedSampleTests.portuguese', 'PrintedSampleTests.english',
        'ConversationHoldoutTests.comparesFreshAndRetainedStateOnTheSameInputs',
        'IdentityTurnsTests.portugueseWithAndWithoutBindings', 'IdentityTurnsTests.englishWithAndWithoutBindings',
    },
    'starter': {
        'OnnxAutoConfigurationTests.canCombineBothManagedModels',
        'ReviewedStreamingTests.bootDiscoversDetectorAndSendsOnlyReviewedTokensToStream',
        'ReviewedStreamingTests.concurrentCallsAndStreamsShareTheModelButKeepSeparateReferences',
    },
    'demo': {'TraceDemoTests.producesLocalReplayThroughTheBootConsumer'},
    'examples/reference': {'MixedLoadTests.acceptsEveryTurnWithBothModels'},
}
if (Path(sys.argv[1]) / 'ner-es').is_dir():
    required['onnx'].add('PrintedSampleTests.spanishNames')
    required['onnx'].add('SpanishDetectorTests.addsPeopleAlongsideSpanishRulesWhileKeepingPublicText')
for module, expected in required.items():
    reports = Path(module, 'target/surefire-reports').glob('TEST-*.xml')
    suites = [ET.parse(report).getroot() for report in reports]
    tests = sum(int(s.attrib['tests']) for s in suites)
    skipped = sum(int(s.attrib['skipped']) for s in suites)
    print(f'{module} tests={tests} skipped={skipped}')
    executed = {case.attrib['classname'].split('.')[-1] + '.' + case.attrib['name']
                for suite in suites for case in suite.findall('testcase')
                if all(case.find(tag) is None for tag in ('skipped', 'failure', 'error'))}
    missing = expected - executed
    if missing or skipped:
        raise SystemExit(f'Incomplete model qualification in {module}, missing tests {sorted(missing)}')
    for suite in suites:
        if suite.attrib['name'].endswith('.ChallengeTests') and suite.find(
                "./properties/property[@name='incognito.holdout'][@value='true']") is None:
            raise SystemExit('Challenge holdouts were not enabled')
PY
