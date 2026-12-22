# Spanish sample

An independent blind GPT-6.3 Astra high author wrote these messages directly in Spanish for this evaluation, using the supplied annotation brief. The author did not consult detector code, outputs, repository examples, other language samples, online sources or real records. The same author checked the annotations and used a local script to verify structure and counts.

## Composition

Each line of `spanish.txt` is an independent message in UTF-8 with LF line endings. The 96 messages include 64 positives and 32 public controls with no target spans. Of the positives, 40 contain one span, 22 contain two and 2 contain three. Each country contributes eight positives and four controls. Line numbers are one-based and inclusive.

| Lines | Intended setting |
| --- | --- |
| 1–12 | Spain |
| 13–24 | Mexico |
| 25–36 | Argentina |
| 37–48 | Colombia |
| 49–60 | Chile |
| 61–72 | Peru |
| 73–84 | Uruguay |
| 85–96 | Ecuador |

## Annotation

The 90 spans use `[TYPE|surface text]`. Keep the value as written, including internal punctuation, spaces and any masking characters. Exclude field labels, surrounding whitespace, sentence punctuation and adjacent explanatory text.

| Type | Spans | Inclusion rule |
| --- | ---: | --- |
| PERSON | 25 | Named individual, including the given names and surnames present |
| DOCUMENT | 14 | Personal civil, national, tax or social security identifier |
| PASSPORT | 8 | Passport number identified by context |
| PHONE | 13 | Personal contact number with any stated dialing prefix |
| DATE_OF_BIRTH | 10 | Date established as a person's birth date, including dates written in words |
| ADDRESS | 8 | Specific delivery, pickup or premises address with any applicable unit and locality |
| EMAIL | 12 | Complete mailbox address |

The sample mixes short exchanges, requests, notices and form entries. Controls include ordinary dates, serial numbers, transport information, transaction references, generic place descriptions and instructions mentioning document types without supplying a person's details.

## Limits

All case details are invented. Contact numbers and identifiers use synthetic placeholders, zero blocks or masked characters. Email domains use example.org or .test. Annotation follows the intended meaning in the message. No registry, checksum, deliverability or address checks were performed. Any resemblance to actual people or premises is coincidental.

The country blocks reflect intended usage and vocabulary. They do not establish dialect authenticity or population prevalence. The sample has one author, limited coverage per country and no OCR simulation or independent human adjudication. It can reveal individual recognition and boundary errors but cannot estimate performance on a representative live workload.
