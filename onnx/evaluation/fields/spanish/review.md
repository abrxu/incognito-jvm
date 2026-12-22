# Blind review of Spanish service forms

The review used only spanish-forms.txt and spanish-forms.md. The supplied reviewer designation was GPT-6.3 Astra high. No detector output or external sources informed the review.

Each of four regional blocks contains 12 marked messages and 6 controls. The 72 LF-terminated lines contain 48 marked messages, 24 controls and 82 spans.

| Type | Count |
| --- | ---: |
| PERSON | 19 |
| PHONE | 15 |
| DOCUMENT | 12 |
| DATE_OF_BIRTH | 12 |
| PASSPORT | 8 |
| ADDRESS | 8 |
| EMAIL | 8 |

Line 63 paired a phone field with a feminine participle that had no clear referent. I changed the wording to two parallel field labels. All values, types and span boundaries were retained. The controls fit the stated rules. All messages remained distinct after masking values and normalizing digits, case and punctuation.

The invented names, addresses, masked or zero-filled identifiers and reserved email domains appear synthetic. I found no apparent real personal data. This review cannot rule out coincidences, validate identifiers or establish regional representativeness.
