# Third printed sample, focused on the three P0 changes

Three isolated GPT-6.3 Astra authors wrote 36 synthetic records each without
the detector, previous examples or results. Each set includes ten mailboxes,
five names, three phones, two identifiers and sixteen controls. A fourth
reviewer checked the clean spans, controls and variety. We replaced two
check-valid DNI examples and three plausible phone prefixes with deliberately
invalid examples before rendering. Do not infer national validity from a match.

Use the existing renderer and Tesseract 5.5.0 language packs with Liberation
Sans Regular (SHA-256 075e71be4c58beda172ecb574a799308f04c3d054c6a5b7434954d3b0f1b28d8).
Keep both conditions, 22 px clear and 13 px reduced with skew and noise.
Review projected boundaries before scoring, preserving every OCR character.
Freeze both readings for every line. No author has access to predictions.

Compare ab53fc9 with the first combined candidates on Linux x64, JDK 21,
using the same PT and English weights. Compare opt-in Spanish rules with
and without person recognition separately. Count fully covered and exact
values, exposed and excess UTF-16 units and controls with hits. Track
individual losses and report any follow-up tuning separately. Primary
outcomes are complete mailbox coverage by language, English Balanced
control alarms and full Spanish name coverage. Repeated readings of a
line are dependent. This small synthetic sample cannot establish production
accuracy. Keep this test set separate from implementation worktrees.
