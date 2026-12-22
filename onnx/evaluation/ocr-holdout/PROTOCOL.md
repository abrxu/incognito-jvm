# Independent check of the numeric OCR rules

## Question and comparison

Does the increase in fully masked values on the [development sample](../ocr/README.md) carry over to
unseen forms? Compare the rules before [the change](https://github.com/abrxu/incognito-jvm/pull/17)
(`c43b6f88ca40289838d885406e975e1b5a431ad3`) and the reviewed change on the same texts.
Use the same test harness, JDK and pinned ONNX models for both runs. Change only the core sources.
Keep PT-BR and US English separate. For each language run PERFORMANCE without a model, then
BALANCED and STRICT with that language's model. Do not use the other language's model.

The primary outcome is the number of fully covered labels per language and profile.
Report exact type and span matches, precision, recall, F1, partial and missed labels, exposed and
excess UTF-16 units, controls flagged, incomplete rows and incomplete rows with hits. Examine
coverage by type, including labels outside the targeted numeric fields. Report any trade-offs.
A gain in one language or profile cannot stand in for another.

## Sampling and independence

Two independent GPT-6.3 Astra agents at high effort each write 80 unique synthetic rows, one
author per language, with no access to source, examples, scores or other authors' work.
Both receive the [bracketed annotation convention](../ocr/PROTOCOL.md#annotation-convention),
a request for varied OCR errors and domains, and a quota of 56 positive rows and 24 controls.
Each positive row may include more than one value. Include intact fields alongside noisy ones.
The PT-BR assignment asks for at least nine examples each of CPF, CNPJ, CEP, phone and birth date.
The English assignment asks for at least 14 each of SSN, phone and birth date.
Both also include names, email, addresses and personal documents. These quotas deliberately
emphasize fields in scope. They do not estimate production prevalence.

A separate reviewer without access to detector code or results checks both sets for boundary,
type, synthetic data and control issues. Record any corrections before the freeze.
Check for normalized duplicate messages and repeated templates across the repository with
`CorpusInventoryTests`. Commit the inputs, provenance, review, digests and scoring harness before
running detection. No tuning or annotation changes between measurements. Keep the first scores
even if further work changes the rules. Similar authorship, paraphrases and unrecognized annotation
errors limit independence. There is no human adjudication or real scan noise.
