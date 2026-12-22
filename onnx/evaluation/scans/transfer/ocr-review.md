# Transfer OCR review

I reviewed the clean text and both OCR readings in English, Portuguese and Spanish without detector output.

Each clean file contains 36 distinct lines with 10 email addresses, 5 names, 3 phone numbers, 2 identifiers and 16 controls. The examples vary in register and setting. I found no repeated sentence templates or personal data in the controls. English lines 4, 17 and 32 use number strings as inventory references. The revised clean files use zero prefixes for the flagged phone numbers and invalid check letters for the Spanish DNIs.

Across 216 OCR lines, all 120 entity spans match the source labels and cover the full observed values. All 96 control lines remain unmarked. OCR changed 22 of 60 values in the clear readings and 35 of 60 in the reduced readings. Internal spaces and misread characters stay inside spans, while surrounding punctuation stays outside. No delimiter adjustments or transcription edits were needed.
