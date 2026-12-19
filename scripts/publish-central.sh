#!/usr/bin/env bash
# Only the publish job calls this script, after checking the signed ZIP.
set -euo pipefail
[[ "${GITHUB_REPOSITORY:-}" == abrxu/incognito-jvm && "${GITHUB_EVENT_NAME:-}" == push &&
   "${GITHUB_REF:-}" =~ ^refs/tags/v[0-9]+\.[0-9]+\.[0-9]+$ ]] || {
    echo "Expected a release tag push in abrxu/incognito-jvm" >&2
    exit 1
}
bundle=target/central-publishing/central-bundle.zip
test -s "$bundle"
api=https://central.sonatype.com/api/v1/publisher
token=$(printf '%s:%s' "${CENTRAL_USERNAME:?Missing token username}" "${CENTRAL_PASSWORD:?Missing token password}" | base64 -w0)
unset CENTRAL_USERNAME CENTRAL_PASSWORD
request() {
    printf 'Authorization: Bearer %s\n' "$token" |
        curl --disable --fail --silent --show-error --max-time 120 --header @- --request POST "$@"
}

# Never automatically retry an upload. Sonatype can accept it before a network timeout.
id=$(request --form "bundle=@$bundle;type=application/octet-stream" \
    "$api/upload?publishingType=AUTOMATIC&name=incognito-jvm-${GITHUB_REF##*/}")
[[ "$id" =~ ^[0-9a-fA-F-]{36}$ ]] || { echo "Unexpected deployment ID. Check Central." >&2; exit 1; }
echo "Central deployment $id"
for attempt in {1..120}; do
    state=$(request --retry 2 "$api/status?id=$id" | jq -er --arg id "$id" 'select(.deploymentId == $id) | .deploymentState')
    echo "Deployment $id ($attempt) $state"
    case "$state" in
        PUBLISHED) exit 0 ;;
        PENDING|VALIDATING|VALIDATED|PUBLISHING) sleep 15 ;;
        *) echo "Review deployment $id in the Central Portal." >&2; exit 1 ;;
    esac
done
echo "Still waiting. Check deployment $id before retrying." >&2
exit 1
