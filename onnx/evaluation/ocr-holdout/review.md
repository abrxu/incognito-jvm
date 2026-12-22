# Blind review of synthetic OCR form fragments

**Verdict.** Both samples passed the pre-freeze review. I found no demonstrable annotation, content or metadata errors. I left all four input files unchanged.

## Scope and method

GPT-6.3 Astra high performed this independent review. The authors also report using GPT-6.3 Astra high. No human reviewed these samples. The review was blind to the repository, detection logic, detector output, other samples and external sources. The annotations and the two authors' descriptions were visible.

I read lines 1–80 of each text file in order, including every control. I checked each field's meaning, type, boundaries, internal OCR damage and neighboring text for omissions. I used each author's stated conventions and compared my counts with the two accompanying Markdown files. Line references below are one-based within each language.

Temporary local Python checks validated UTF-8, LF termination, nonempty lines, delimiters, allowed types, whitespace at span edges, counts and uniqueness. For the duplicate check I removed the markup, normalized Unicode with NFKC, folded case and collapsed whitespace. All 160 resulting lines were distinct. All annotated type and literal value pairs were distinct within each sample.

I checked the plausibility of birth dates, including written months, under the intended locale and format. For numeric checks only, I reversed plausible letter and digit substitutions in annotated values and ignored separators. All 14 CPF and 13 CNPJ values failed their check-digit tests as intended. All 14 CEP values had eight digits. The 13 Brazilian phone area codes appeared unassigned based on general knowledge. All 17 SSNs used 000, 666 or 900–999 as their area. All 16 US phones used 555-0100 through 555-0199. All 14 email domains were example.org or ended in .test after ignoring internal spaces. No source text was normalized or repaired.

## Decisions and change log

No lines changed in either file. The following cases explain the main judgment calls.

- PT 3, 40, 59 and 79 remain controls. The contexts describe a product, commercial reference, part and manufacturer's code. PT 79 could also suggest a manufacturer's tax ID because of its formatting. The catalog context and stated product-reference convention support leaving it unmarked. PT 12 is a case number, and PT 77 is a format instruction.
- PT 17, 47 and 57 keep the dialing prefix, damaged country code and full-width parentheses inside their respective phone spans. PT 23 retains the damaged written month. PT 43 retains the backslash within the CNPJ. PT 44 includes the property name in the address. PT 54 counts both postal codes.
- EN 2, 14, 22, 29, 36, 41, 48, 59, 62, 68, 72 and 75 retain operational references as controls regardless of digit patterns. EN 6 describes a building. EN 39 uses DOB as a course code. EN 78 records phone availability without providing a phone number.
- EN 10, 12, 18, 30, 38, 46, 60, 70 and 80 use DOCUMENT for person-linked identifiers under the English convention. The Portuguese sample uses this type for identity cards, passports and voter registration numbers. The samples differ in their coverage of this type.
- EN 24 counts both SSNs. EN 65 counts the former and new names separately. EN 31 excludes the date format hint. EN 37 preserves the spelling of the damaged month. EN 54 preserves the misread letter in the email domain.

### Control lines

- PT — 3, 7, 10, 12, 15, 19, 21, 24, 28, 32, 37, 40, 42, 46, 49, 52, 56, 59, 62, 65, 68, 72, 77, 79.
- EN — 2, 6, 9, 14, 17, 20, 22, 25, 29, 32, 36, 39, 41, 45, 48, 53, 56, 59, 62, 66, 68, 72, 75, 78.

## Verified totals

| Sample | Lines | Positive | Controls | One span | Two spans | Three spans | Spans |
| --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| PT | 80 | 56 | 24 | 15 | 36 | 5 | 102 |
| EN | 80 | 56 | 24 | 27 | 29 | 0 | 85 |
| Total | 160 | 112 | 48 | 42 | 65 | 5 | 187 |

| Type | PT spans | EN spans | Total spans |
| --- | ---: | ---: | ---: |
| CPF | 14 | 0 | 14 |
| CNPJ | 13 | 0 | 13 |
| CEP | 14 | 0 | 14 |
| PHONE | 13 | 16 | 29 |
| SSN | 0 | 17 | 17 |
| DATE_OF_BIRTH | 14 | 16 | 30 |
| PERSON | 13 | 13 | 26 |
| EMAIL | 7 | 7 | 14 |
| ADDRESS | 7 | 7 | 14 |
| DOCUMENT | 7 | 9 | 16 |
| Total | 102 | 85 | 187 |

## Limits

The samples simulate OCR. No original images or clean transcriptions were available for comparison. I did not check registries or look up any individuals. Coincidental matches remain possible for names, addresses, postal codes, document numbers and lookalike operational codes. The review cannot establish real-world frequencies, detection performance or agreement with an independent human annotator.
