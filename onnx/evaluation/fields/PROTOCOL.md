# Second independent check of contact and form detection

The [first Brazilian Portuguese and English comparison](../ocr-holdout/README.md) found that
many scanned phone numbers remained exposed. The [first Spanish sample](../spanish/README.md)
showed gaps in names and addresses. Those two sets have since informed development. Keep their
first scores and measure further changes on new inputs.

## Sampling

An independent author wrote 48 synthetic OCR messages in Brazilian Portuguese and 48 in US English.
Each language has 32 positive messages with one phone number each and 16 public controls. The task
asks for varied labels, punctuation, adjacent public fields, OCR errors and local or international
formats. The target ends before a separate extension. There are no other labeled types.

A separate author wrote 72 Spanish customer-service forms and short messages, with 48 positives
and 24 public controls. The brief asks for common identifying fields, declarations and adjacent
values in Spain, Mexico, the Southern Cone and the Andean region. There is no OCR in this set.
The narrower form task differs from the first Spanish sample with more free-form prose.

Each assignment has a separate blind reviewer. All four used GPT-6.3 Astra at high effort,
with separate contexts, no source code, previous examples or detector outputs. They share a
model family. There is no human adjudication or random sample of real requests. These checks
can expose failures on individual rows. They cannot establish detection rates in production.

## Paired comparison

Freeze the reviewed inputs and digests before measuring. Use the existing bracketed annotation,
corpus inventory and exact and coverage scorer. Compare unchanged inputs before and after each
change using the same harness. For phones, report Performance and both model-backed profiles
per language with the same local models. For Spanish, use Performance with the Spanish rules
explicitly enabled in both runs. The default Performance profile provides an additional reference.

The primary measure is full value coverage. Also report exact matches, exposure, excess and
control alarms. Compare rows to identify any value that lost coverage, any increase in exposed
or excess UTF-16 units and any change in control alarms. Keep the first comparison available if
the fixtures become regression cases.
