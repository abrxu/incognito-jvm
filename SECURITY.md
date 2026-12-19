# Security policy

The current maintenance line is 0.1.x. Report issues against the latest build. For source builds, include the exact commit because different revisions can share a version.

## Report a vulnerability privately

If a guarded call bypasses review, a scope restores another user's values or you suspect any other vulnerability, keep the details out of issues, discussions and pull requests. Coordinate disclosure with the maintainers before publishing a reproduction or fix.

1. Open the repository's **Security** tab on GitHub. If **Report a vulnerability** is available, use it to send a private report.
2. If that option is missing, open an issue titled **Request for a confidential contact**. Ask only “How can I reach a maintainer privately?” Leave out all details, links and attachments. Wait for a confidential channel before sharing the report.

## What to include privately

- The commit, affected module or API, JDK and relevant framework versions.
- The expected protection, what happened instead and who could be affected.
- The smallest steps or local test that reproduces the problem with invented data. For dispatch problems, use a local stub and report the number of calls.

**Use synthetic data only**, even in a private report. Never send real prompts, transcripts, production logs, token mappings, credentials or model files. A pseudonymized transcript can still identify someone.

For routine detection misses, extra masking or scoring errors, use the [contribution guide](CONTRIBUTING.md#report-a-problem). If you are unsure whether a problem has security implications, report it privately.

## Check dependencies

Run [Dependency review](.github/workflows/dependency-review.yml) from the Actions tab to check the current branch against fresh advisories. It also runs on pull requests that change dependency declarations or workflows and on pushes to `main` that change Maven manifests or the check itself.

The Maven job builds a CycloneDX inventory of the root reactor, including the Quarkus profile. Trivy scans it offline after downloading its database. A high or critical finding fails the job. The inventory excludes the standalone examples, build plugins and model weights. Public pull requests also check for newly introduced vulnerable dependencies visible in GitHub's dependency graph. Check the versions resolved by your own application, particularly when a framework overrides a library version.
