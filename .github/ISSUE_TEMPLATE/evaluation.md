---
name: Evaluation or dataset
about: Report a label or scoring error, or propose a synthetic evaluation batch.
---

For a suspected vulnerability, [report it privately](https://github.com/abrxu/spring-incognito/security/policy). Keep security details out of this issue.

Use invented examples only. Keep real inputs, logs, token mappings, model files and credentials out of the report.

## What needs review?

For an existing fixture, give the revision, file and line. For a new batch, describe how you invented it, its language and domain, the number of messages and controls, and whether the cases have already guided development.

## Expected labels or counts

Give the smallest example with expected types and boundaries, or a hand-calculated score. Identify any ambiguity. For a conversation, describe which turns must be evaluated together.

## How can we check it?

Give the command, profile, model key and holdout setting if relevant. Include observed counts and denominators by language. Explain whether the difference affects coverage, exact matches, clean messages or extra masking.
