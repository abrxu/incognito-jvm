---
name: Synthetic reproduction
about: Report a missed match, extra masking, incorrect reference or other routine bug.
---

For a suspected vulnerability, [report it privately](https://github.com/abrxu/spring-incognito/security/policy). Keep security details out of this issue.

Invent a minimal example from scratch, even in private reports. Omit real prompts, transcripts, logs, token mappings, credentials and model files.

## Setup

Which revision, JDK and API did you use? Include relevant Boot and Spring AI versions, property names, detector profile, language and model key. Leave out secrets and local paths.

## Steps to reproduce

Give the smallest synthetic input and steps, or a focused JUnit test. Include earlier turns only if they affect the result. For streams, say when you subscribed or cancelled.

## Expected behavior

Which text should be protected or left visible? For detection, include the type and Java UTF-16 offsets `[start, end)` and a similar input that should remain visible. Which references should stay distinct?

## Actual behavior

Describe the difference using the invented input. Use token types in place of IDs. If dispatch is involved, how many model or tool calls did you expect and observe?
