# US English synthetic OCR forms

GPT-6.3 Astra high authored this set independently under blind conditions. I used only the assignment, without consulting repository material, existing examples, other datasets, model results, detectors, or external sources.

## Composition

I wrote 80 distinct single-line form excerpts, inventing the field combinations and values. Of the 56 positive lines, 27 contain one annotated value and 29 contain two. The other 24 lines are controls. A line can contribute to multiple type counts or contain two values of one type.

| Type | Marked values | Lines containing the type |
| --- | ---: | ---: |
| SSN | 17 | 16 |
| PHONE | 16 | 16 |
| DATE_OF_BIRTH | 16 | 16 |
| PERSON | 13 | 12 |
| EMAIL | 7 | 7 |
| ADDRESS | 7 | 7 |
| DOCUMENT | 9 | 9 |

The 85 values span employment, tax and benefit forms, health care, education, housing, insurance, licensing, civil records, community programs, and customer services. Controls include manufacturing and order numbers, maintenance records, service and expiry dates, course codes, blank fields, and placeholders.

## Annotation conventions

The file uses UTF-8 with LF line endings. Each pair of square brackets encloses a type, a vertical bar, and the literal printed value. Field labels, surrounding spaces, and sentence punctuation stay outside. Internal spaces, separators, phone prefixes, and misread characters stay inside. I assigned the type by the field's meaning. DOCUMENT covers identifiers assigned to a person, including record, membership, and credential numbers. DATE_OF_BIRTH applies only to human birth dates. Product codes and other operational references remain unmarked even when they resemble personal data.

I manually simulated OCR errors in labels and values, including letter and digit confusions, split words, missing spaces, and inconsistent punctuation. Some fields are clean. Before corruption, SSNs use areas 000, 666, or 900 through 999. Telephone numbers use the fictional 555-0100 through 555-0199 range. Email domains are example.org or end in .test. Names and locations are invented.

## Checks and limits

I checked encoding, line endings, uniqueness, markup structure, counts, and the fictional number and domain conventions locally. These checks used the annotations directly and ran no detector. This is a small, hand-composed set. It does not reproduce measured OCR error frequencies, page layout, or multiline damage. Invented names may coincide with real names by chance.
