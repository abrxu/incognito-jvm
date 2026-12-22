# Spanish service forms

GPT-6.3 Astra high authored this synthetic sample blind, using only the brief. The author had no access to project data, detector behavior, previous samples or external references.

Each consecutive block of 18 messages covers one region, in order of Spain, Mexico, the Southern Cone and the Andes. Each has 12 marked messages and 6 controls. The writing mixes short forms, receipts and conversational requests. Controls include product names, ambiguous labels, general locations, tracking references, purchase dates and instructions.

The UTF-8 text has one LF-terminated message per line. Each `[TYPE|value]` marks only the value, including punctuation internal to a name, number or address. Labels and sentence punctuation stay outside. Passports have a separate category from other identity documents. Only birth dates are tagged.

## Audited totals

72 distinct messages, 48 marked and 24 controls, with 82 spans.

| Type | Spans |
| --- | ---: |
| PERSON | 19 |
| PHONE | 15 |
| DOCUMENT | 12 |
| DATE_OF_BIRTH | 12 |
| PASSPORT | 8 |
| ADDRESS | 8 |
| EMAIL | 8 |

Structural checks covered encoding, line breaks, markup, counts and duplicate templates after replacing values. Names and addresses are invented. Numbers use zeros or masks and emails use reserved domains. These choices limit realism. The sample does not test OCR, identifier validity or regional prevalence. Annotations have a single author.
