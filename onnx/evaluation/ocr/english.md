# English OCR sample provenance

## Author
Claude Sonnet 5.5 (`claude-sonnet-5-5`), 2026-12-20. Every row in `en.txt` was invented by this model as original synthetic data.
Instruction received (paraphrased):
- Continue blind authorship only inside this directory, with no repository, detector rules or results.
- Read `format.md` and `review.md`, then expand `en.txt` to 48 original rows: 34 positives and 14 controls.
- Preserve the previously reviewed material where possible, meet the type minimums and domain spread, and address the review findings.
- Use safe fictional identifiers (reserved email domains, 555-01NN phones, non-issuable SSN areas, invalid ID formats).
- Complete `en.md` per `format.md` with provenance, counts and per-row tables. Edit only `en.txt` and `en.md`. No inference, no git.

## Blindness
Nothing was read from the repository, detector rules, detector outputs or existing examples, and no detector or model was run on the rows. Files read: `format.md`, `review.md`, and my own earlier `en.txt` and `en.md` in this directory. `review.md` also discusses the Portuguese sample, so I saw its summary-level findings incidentally. I did not open `pt.txt` or `pt.md`, and no Portuguese content influenced these rows. The only checks run were a local script counting lines, spans and bracket hygiene.

## Counts
| Rows | Positive rows | Controls | Spans | PERSON | EMAIL | PHONE | ADDRESS | DATE_OF_BIRTH | DOCUMENT | SSN |
| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |
| 48 | 34 | 14 | 44 | 9 | 5 | 7 | 7 | 6 | 6 | 4 |

Controls are 29% of the rows. Lines 1 to 24 keep the earlier reviewed rows in the same order, with these changes: benign trailing fields were appended to lengthen short rows, and the passport value on line 8 was replaced with an invalid-format value as the review recommended. Lines 25 to 48 are new.

## Domains
| Domain | Rows |
| --- | --- |
| clinic intake | 7 |
| parcel pickup | 7 |
| bank or credit union account | 7 |
| school enrollment | 6 |
| job application | 6 |
| utility contract | 5 |
| insurance claim | 5 |
| rental lease | 5 |

## Rows
| Line | Domain | Kind | Corruptions | Corrupted spans |
| --- | --- | --- | --- | --- |
| 1 | school enrollment | positive | BROKEN_LABEL, DROPPED_SPACE | 0 |
| 2 | job application | positive | BROKEN_LABEL, EXTRA_SPACE | 0 |
| 3 | utility contract | positive | BROKEN_LABEL, DROPPED_SPACE, EXTRA_SPACE | 1 |
| 4 | clinic intake | positive | BROKEN_LABEL, LETTER_DIGIT | 1 |
| 5 | parcel pickup | positive | DROPPED_SPACE, LETTER_DIGIT | 1 |
| 6 | bank account | positive | LETTER_DIGIT | 1 |
| 7 | insurance claim | positive | BROKEN_LABEL, LETTER_DIGIT | 1 |
| 8 | bank account | positive | BROKEN_LABEL, DROPPED_SPACE, LETTER_DIGIT | 1 |
| 9 | rental lease | positive | BROKEN_LABEL, EXTRA_SPACE, LETTER_DIGIT | 1 |
| 10 | utility contract | positive | BROKEN_LABEL, DROPPED_SPACE, LETTER_DIGIT | 1 |
| 11 | clinic intake | positive | BROKEN_LABEL, DROPPED_SPACE, LETTER_DIGIT | 1 |
| 12 | school enrollment | positive | BROKEN_LABEL, LETTER_DIGIT | 1 |
| 13 | clinic intake | positive | LETTER_DIGIT | 1 |
| 14 | job application | positive | BROKEN_LABEL, DROPPED_SPACE, LETTER_DIGIT | 2 |
| 15 | parcel pickup | positive | BROKEN_LABEL, DROPPED_SPACE, LETTER_DIGIT | 1 |
| 16 | utility contract | positive | BROKEN_LABEL, LETTER_DIGIT | 1 |
| 17 | parcel pickup | control | NONE | 0 |
| 18 | parcel pickup | control | DROPPED_SPACE | 0 |
| 19 | utility contract | control | NONE | 0 |
| 20 | bank account | control | DROPPED_SPACE | 0 |
| 21 | job application | control | DROPPED_SPACE | 0 |
| 22 | parcel pickup | control | NONE | 0 |
| 23 | school enrollment | control | BROKEN_LABEL, NOISE | 0 |
| 24 | clinic intake | control | BROKEN_LABEL, EXTRA_SPACE | 0 |
| 25 | job application | positive | BROKEN_LABEL, LETTER_DIGIT | 1 |
| 26 | bank account | positive | BROKEN_LABEL, EXTRA_SPACE, LETTER_DIGIT | 1 |
| 27 | insurance claim | positive | NOISE, LETTER_DIGIT | 1 |
| 28 | school enrollment | positive | BROKEN_LABEL, LETTER_DIGIT | 1 |
| 29 | job application | positive | BROKEN_LABEL, DROPPED_SPACE, LETTER_DIGIT | 1 |
| 30 | bank account | positive | BROKEN_LABEL, EXTRA_SPACE, LETTER_DIGIT | 1 |
| 31 | rental lease | positive | BROKEN_LABEL, DROPPED_SPACE, LETTER_DIGIT | 2 |
| 32 | clinic intake | positive | LETTER_DIGIT | 1 |
| 33 | parcel pickup | positive | DROPPED_SPACE, EXTRA_SPACE, LETTER_DIGIT, NOISE | 1 |
| 34 | rental lease | positive | BROKEN_LABEL, CASE, LETTER_DIGIT | 1 |
| 35 | insurance claim | positive | LETTER_DIGIT | 2 |
| 36 | insurance claim | positive | PUNCTUATION | 1 |
| 37 | job application | positive | EXTRA_SPACE, LETTER_DIGIT | 1 |
| 38 | bank account | positive | DROPPED_SPACE, LETTER_DIGIT | 2 |
| 39 | clinic intake | positive | BROKEN_LABEL, CASE, DIACRITIC | 1 |
| 40 | rental lease | positive | LETTER_DIGIT | 1 |
| 41 | school enrollment | positive | DROPPED_SPACE, LETTER_DIGIT | 1 |
| 42 | utility contract | positive | BROKEN_LABEL, LETTER_DIGIT | 1 |
| 43 | insurance claim | control | NONE | 0 |
| 44 | bank account | control | BROKEN_LABEL, LETTER_DIGIT | 0 |
| 45 | parcel pickup | control | NONE | 0 |
| 46 | school enrollment | control | LETTER_DIGIT | 0 |
| 47 | rental lease | control | LETTER_DIGIT | 0 |
| 48 | clinic intake | control | NONE | 0 |

## Notes
- SSN values use area 000 (line 25), 666 (line 26) or 9xx (lines 6 and 27), and line 27 also has group 00, so none is issuable before corruption.
- The passport on line 8 and the state ID on line 30 are invented in formats that no issuer uses. Driver license, student and employee ID formats are invented.
- Phones use 555-0100 to 555-0199 only. Emails use `.test`, `example.net`, `example.org` or `example.com` before corruption. Line 35 reads `exarnple.com` after an rn-for-m confusion, and the span keeps it.
- Line 39 `JOSE ALVARADO` is intended as `JOSÉ ALVARADO`, so the lost accent counts as corruption and the span is counted as corrupted.
- Line 34 is printed in capitals on the imagined form, so CASE applies to the label text and the value is counted as corrupted only for `BR00K`.
- Line 14 `JonathanKessler` is a dropped space inside a PERSON span and counts as corrupted.
- Controls are lookalikes: order, tracking, invoice and claim numbers (line 43 has an SSN shape), IP and port, company and credit union names, a part number shaped like an email, public institution text, non-birth dates, labels with no value (`Fax:`, blank name, DOB format placeholder) and a person-like word as a clinic name.
- Several positive rows carry benign non-annotated fields such as `Acct: 4471-0932`, `Chart No: 66-1204` and `Date of Loss`, and none of them is a birth date or personal value.
