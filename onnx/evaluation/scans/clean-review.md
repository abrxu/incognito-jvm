# Independent review of clean print samples

I am a separate Codex AI reviewer working in a fresh context. The three author notes
describe independent synthetic composition. I read only the protocol, the three clean
samples and their author notes. I reviewed all lines in blocks of 24 before rendering
or scoring, with no access to project examples, detector behavior, OCR, results, other
agents' reviews or external sources. I cannot independently verify the authors' isolation.
The authors and reviewer share a model family.

## Findings after corrections

| Sample | Lines | Marked | Controls | PHONE | Identifier types and counts | DATE_OF_BIRTH | EMAIL | PERSON | Longest visible line in code points |
| --- | ---: | ---: | ---: | ---: | --- | ---: | ---: | ---: | ---: |
| Brazilian Portuguese | 48 | 32 | 16 | 12 | 5 CPF, 3 CEP | 4 | 4 | 4 | 68 |
| US English | 48 | 32 | 16 | 12 | 5 SSN, 3 DOCUMENT | 4 | 4 | 4 | 76 |
| Spanish | 48 | 32 | 16 | 12 | 6 DOCUMENT, 2 PASSPORT | 4 | 4 | 4 | 76 |

I checked the language, local conventions, context, type and literal boundaries on each
line. The 96 marked lines each have one complete value, including internal formatting
and name suffixes. Field labels and separate sentence punctuation fall outside the span.
The 48 controls cover public material, dates unrelated to birth, product and inventory
references, measurements and empty fields. Context supports leaving lookalike codes
unmarked. I found no remaining annotation disagreements.

I checked invalid CPF and SSN patterns, Spanish DNI, Chilean RUN and Uruguayan identity
check digits, mock document formats, phone prefixes or fictional ranges, postal prefixes,
and email domains. Names and birth dates are invented according to the author notes.
The language is plausible for short service records. Some names, area codes and document
formats intentionally signal fiction. No registry lookup was performed, so coincidental
matches with real names or dates cannot be excluded.

All six input files use UTF-8 NFC and LF endings. Checks found no blank sample lines,
stray markers or hidden control characters. Among these samples there are 144 distinct
visible lines, 96 distinct marked strings and 144 distinct templates after replacing
marked spans and digit runs with placeholders, folding case and collapsing punctuation
and whitespace. This checks exact repetition within the three samples. It cannot rule
out similar wording or overlap with other repository files. The repository inventory
comparison is a separate pre-freeze step outside this blind review.

## Changes before freeze

- English line 5. I changed one digit of a stock number that could have been a
  structurally valid SSN. Its new leading group is invalid. It remains a control.
- English line 45. I removed a redundant sentence period outside the span. The
  abbreviated suffix already supplies the terminal period inside the name.

I recorded both changes in the English author note and repeated the checks. No types,
span contents, row order or counts changed. Portuguese and Spanish needed no edits.
