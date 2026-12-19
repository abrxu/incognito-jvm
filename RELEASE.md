# Publishing Incognito JVM 0.1.0

This is the first release under `io.github.abrxu`. It targets Java 21 and includes the Java core, Spring AI adapter, Spring Boot starter, Micrometer integration, model installer, ONNX integration and experimental Quarkus JVM extension (runtime and deployment). Spring Boot uses [`incognito.*` settings](STARTER.md#configuration-prefix). The core works without models. [Models and native dependencies](THIRD-PARTY.md) have separate distribution terms.

The release contains two parent POMs and eight libraries. Each library contributes a POM and three JARs (binary, sources and Javadoc). The demo, standalone applications and model weights stay outside the bundle.

## Preview without credentials

Use the wrapper with JDK 21 and Python 3.9+ from the repository root. The release profile signs and deploys by default, so **keep both skip flags for a preview**. Use a separate Maven repository to avoid installing an unpublished build into your usual cache.

```sh
./mvnw -B -ntp -Prelease,quarkus -Dquarkus.analytics.disabled=true \
  -Dmaven.repo.local="$(mktemp -d)" \
  -DskipUpload=true -Dgpg.skip=true clean deploy
python3 scripts/verify-central.py target/central-publishing/central-bundle.zip --unsigned
```

The [Maven Central workflow](.github/workflows/central.yml) runs the same preview when dispatched with staging unchecked. A push or tag alone never uploads anything. The checker requires the expected files, four checksums per artifact and the project license in each JAR. An unsigned preview cannot be published.

## Prepare the first release

1. Sign in to the [Central Portal](https://central.sonatype.com/) with the maintainer's GitHub account. Check that [Namespaces](https://central.sonatype.com/publishing/namespaces) lists `io.github.abrxu` as verified. If it is missing, follow [Sonatype's namespace instructions](https://central.sonatype.org/register/namespace/).
2. Choose a passphrase-protected OpenPGP signing key or create one locally with `gpg --full-generate-key`. Use a public project identity and a GitHub noreply address if desired. The key's user ID will be public. Back up the private key securely and keep it out of Git, logs and chat.
3. Run `gpg --list-secret-keys --keyid-format long`. Set `FINGERPRINT` to the full fingerprint of the signing key. Publish only its **public** part with `gpg --keyserver hkps://keyserver.ubuntu.com --send-keys "$FINGERPRINT"`. Allow time for [Central to find the key](https://central.sonatype.org/publish/requirements/gpg/).
4. Check the commit's [CI results](https://github.com/abrxu/incognito-jvm/actions), the [release inventory](THIRD-PARTY.md) and the [model qualification](CONTRIBUTING.md). Run `sh examples/verify-models.sh "$MODEL_ROOT"` followed by `sh examples/verify-quarkus.sh "$MODEL_ROOT"` using the same writable model directory. These commands can download the pinned models.
5. Check that the repository and source links will be publicly accessible. From the approved clean commit, create the annotated tag with `git tag -a v0.1.0 -m "Incognito JVM 0.1.0"` and push it with `git push origin refs/tags/v0.1.0`. The tag must match the version in the root POM.

Choose **one** of the following upload methods.

## Option A — Sign locally and upload through the portal

This route keeps the signing key on your machine and needs no CI secrets or Portal API token. In a clean checkout of the tag, run the following in Bash. Set `FINGERPRINT` in the same shell.

```bash
(
  set -eu
  test "$(git describe --tags --exact-match HEAD)" = v0.1.0
  test -z "$(git status --porcelain)"
  read -rs -p "Signing key passphrase " MAVEN_GPG_PASSPHRASE
  echo
  export MAVEN_GPG_PASSPHRASE
  ./mvnw -B -ntp -Prelease,quarkus -Dquarkus.analytics.disabled=true \
    -Dmaven.repo.local="$(mktemp -d)" \
    -DskipUpload=true -Dgpg.keyname="${FINGERPRINT:?Set FINGERPRINT first}" clean deploy
  python3 scripts/verify-central.py target/central-publishing/central-bundle.zip --signed --tag v0.1.0
)
```

Check that GnuPG used the intended signing key and verified all 34 signatures. Use **Publish Component** in the [Central Portal](https://central.sonatype.com/publishing) to [upload the verified ZIP](https://central.sonatype.org/publish/publish-portal-upload/) at `target/central-publishing/central-bundle.zip`. Keep publishing manual. Never upload a preview or a test-key bundle.

## Option B — Stage through GitHub Actions

Create the `maven-central` GitHub environment, restrict deployments to reviewed release tags and configure approval where available. Use the local route if you cannot protect the environment. Store these four environment secrets.

| Secret | Value |
| --- | --- |
| `CENTRAL_USERNAME` | Username from a [Central Portal user token](https://central.sonatype.org/publish/generate-portal-token/) |
| `CENTRAL_PASSWORD` | Password from the same token |
| `MAVEN_GPG_PRIVATE_KEY` | ASCII-armored export of the dedicated signing key, including header and footer |
| `MAVEN_GPG_PASSPHRASE` | Passphrase for that key |

Use the release tag as the workflow ref. For example, run `gh workflow run central.yml --ref v0.1.0 -f stage=true`. The preview checks the tag and bundle before the signing job receives credentials. The [publishing plugin](https://central.sonatype.org/publish/publish-portal-maven/) waits for validation with automatic publishing disabled. If a job times out, inspect the portal before retrying to avoid a duplicate deployment.

## Publish once

In the portal, wait for `VALIDATED`. Review the namespace, version, artifact list, signatures and tag. Drop an incorrect deployment before trying again. Click **Publish** only after review. Published versions are immutable. A correction requires a new version.

## Verify the published version

After the deployment shows `PUBLISHED`, wait for Central to serve the artifacts. Test a fresh Maven repository to rule out locally installed copies of `0.1.0`.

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

Check all four builds and confirm the artifacts came from Central. Remove local Gradle repository overrides for this group and use `mavenCentral()`. For Maven, keep using a fresh repository if you installed a development build with the same coordinates. Update the source-only installation instructions, publish release notes linking the tag, then move development to the next snapshot.
