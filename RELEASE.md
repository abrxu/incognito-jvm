# Publishing Incognito JVM

**Pushing a new tag such as `v0.1.0` publishes all eight libraries and both parent POMs to Maven Central.** Published versions are immutable. Tag only an approved commit already in `main`. The tag must equal `v` plus the version in the root POM. A local tag stays on your computer. PRs and manual [Maven Central](.github/workflows/central.yml) runs only preview the bundle.

## One-time setup

1. Sign in to the [Central Portal](https://central.sonatype.com/) with the maintainer's GitHub account. Confirm that [Namespaces](https://central.sonatype.com/publishing/namespaces) shows `io.github.abrxu` as verified. Follow the [namespace guide](https://central.sonatype.org/register/namespace/) if needed.
2. [Generate a Central Portal user token](https://central.sonatype.org/publish/generate-portal-token/). Save its generated username and password securely.
3. Use a dedicated, passphrase-protected OpenPGP signing key. To create one locally, run `gpg --full-generate-key`. The user ID becomes public. Use a project alias and a GitHub noreply address if desired. Back up the key securely. Run `gpg --list-secret-keys --keyid-format long` and set `FINGERPRINT` to the full fingerprint of that key.
4. [Publish the public key](https://central.sonatype.org/publish/requirements/gpg/) with `gpg --keyserver hkps://keyserver.ubuntu.com --send-keys "$FINGERPRINT"`. Allow time for the key to propagate.
5. In [GitHub Environments](https://github.com/abrxu/incognito-jvm/settings/environments) create `maven-central`, select deployment **tags** matching `v*` and add the four secrets below. If your plan lacks environments for private repositories, [repository secrets](https://github.com/abrxu/incognito-jvm/settings/secrets/actions) also work. Use that fallback only while all writers are trusted. Move secrets into the protected environment and remove repository copies when available.

| Secret | Value |
| --- | --- |
| `CENTRAL_USERNAME` | Username from the Central user token |
| `CENTRAL_PASSWORD` | Password from the same token |
| `MAVEN_GPG_PRIVATE_KEY` | ASCII-armored signing key, including the header and footer |
| `MAVEN_GPG_PASSPHRASE` | Passphrase for the signing key |

On macOS, copy the private key directly to the clipboard with `gpg --armor --export-secret-keys "$FINGERPRINT" | pbcopy`. Paste only into the GitHub secret field on a trusted device. Clear the clipboard with `pbcopy < /dev/null`. Keep the key and tokens out of files in Git, chat and build logs.

## Review and authorization

- Follow the [compatibility policy](CONTRIBUTING.md#compatibility-and-versioning) and include a proposed version and migration notes in the PR. Check the entire diff since the last published tag.
- Before giving others write access, [protect main and release tags](https://github.com/abrxu/incognito-jvm/settings/rules). Require a PR, passing checks and an independent maintainer's approval for changes to main. Dismiss stale approvals. Restrict creation of `v*` tags to release maintainers and block tag updates and deletion. Review workflow, build and dependency changes as privileged code. A workflow file in an untrusted tag could bypass checks inside that file.
- A maintainer can release immediately after PR approval by pushing a tag. To require a second decision at release time, enable required reviewers and prevent self-review on the `maven-central` environment where supported. The job will pause before receiving secrets. These controls require repository settings. The workflow alone cannot enforce contributor consensus.

## Preview without credentials

Use JDK 21, Python 3.9+, Bash, curl and jq on Linux, or run the workflow manually on GitHub. The release profile normally signs and deploys, so keep **both** skip flags for a local preview.

```sh
./mvnw -B -ntp -Prelease,quarkus -Dquarkus.analytics.disabled=true \
  -Dmaven.repo.local="$(mktemp -d)" -DskipUpload=true -Dgpg.skip=true clean deploy
bundle=target/central-publishing/central-bundle.zip
python3 scripts/verify-central.py "$bundle" --unsigned
python3 scripts/release.py "$bundle"
```

Preview checks 34 artifacts, four checksums per artifact and the license in every JAR. It compares the eight binary JARs with the latest stable release from Central. Only the first `0.1.0` can proceed with no published parent. A tag from a failed upload does not become the compatibility baseline.

On pull requests, the preview builds the unsigned bundle without repeating the reactor tests covered by Verify and Quarkus. Manual previews and tag builds run the tests and fetch full Git history.

## Release a version

1. The first version is already set to `0.1.0`. For a subsequent patch, run `python3 scripts/prepare-version.py 0.1.1` on a review branch. Inspect `git diff` for the root version, reactor parents, example coordinates, launch scripts and current installation instructions. The command changes files only. Keep all modules on one exact version. Review the [inventory](THIRD-PARTY.md) and [CI results](https://github.com/abrxu/incognito-jvm/actions) at the intended commit. For the first release, make the repository and source links public before tagging.
2. Qualify the pinned models with `sh examples/verify-models.sh "$MODEL_ROOT"` followed by `sh examples/verify-quarkus.sh "$MODEL_ROOT"`. Use the same writable model directory. These checks can download model files.
3. After approval, push **one** new tag from the approved main commit. For the first release, use the following commands. The final command starts publication.

```sh
git switch main
git pull --ff-only origin main
git log -1 --oneline
git tag -a v0.1.0 -m "Incognito JVM 0.1.0"
git push origin refs/tags/v0.1.0
```

The [workflow](.github/workflows/central.yml) checks tag, version, main ancestry and the previous published tag. It builds the signed ZIP with upload disabled, verifies the signatures and compatibility of those exact bytes, then submits it once with [automatic publication](https://central.sonatype.org/publish/publish-portal-api/) and waits for `PUBLISHED`. Local Maven settings retain manual approval. The demo, examples and model weights stay outside the ZIP.

If a run fails or times out, inspect the deployment ID in the [Central Portal](https://central.sonatype.com/publishing) **before retrying**. A timeout can follow a successful upload. Wait for a processing deployment. If upload never happened, fix credentials and rerun the original failed tag job. For a rejected deployment, resolve it in the portal first. For code changes or an already published version, use a new version and tag. Never move a release tag.

## Verify the published version

Allow time for Central to serve the artifacts. Check consumers in a fresh local repository, without staged artifacts.

```sh
(
  set -eu
  repository=$(mktemp -d)
  for app in plain boot kotlin quarkus-extension; do
    ./mvnw -B -ntp -Dmaven.repo.local="$repository" -Dquarkus.analytics.disabled=true \
      -f "examples/$app/pom.xml" clean verify
  done
)
```

Confirm downloads came from Central. Remove local Gradle repository overrides for this group and use `mavenCentral()`. Announce the version with release notes linking the tag and migration guidance. Update the source-only installation instructions.
