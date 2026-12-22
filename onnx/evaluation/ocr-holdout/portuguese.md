# Brazilian Portuguese OCR sample

## Provenance and design

GPT-6.3 Astra high wrote this sample independently under blind conditions. The author worked only in the Portuguese input directory, using the assignment and general knowledge of Brazilian Portuguese. No repository files, detection rules, existing samples, other languages, detector results, external sources or real records informed the writing.

Each UTF-8 line in `portuguese.txt` is a separate invented form fragment. The author chose the intended fields and wrote their observed text directly, simulating OCR substitutions between letters and digits, fragmented words and numbers, damaged labels, irregular punctuation and spacing. Some values remain clean alongside damaged fields. No OCR engine or document scans were used.

The fragments cover education, health care, social services, legal and municipal records, procurement, billing, utilities, deliveries, transport, sport, cultural activities, repairs, agriculture and inventory. They range from compact entries to free text.

## Annotation

A span uses `[TYPE|value]`. The value preserves the observed characters and internal spaces. Field labels, surrounding whitespace and sentence punctuation remain outside. A telephone's area-code parentheses and international prefix belong to its span. Street addresses include building and unit details when present. Postal codes are separate. Each occurrence counts, including multiple values of one type on the same line.

The intended field determines the label even when an identifier fails validation. Only birth dates qualify as DATE_OF_BIRTH. DOCUMENT covers identity cards, passports and voter registration numbers. Nonpersonal product references, public administrative numbers, ordinary dates, blank fields and format instructions are unmarked, even when they resemble a target value.

## Counts

The file has 80 unique LF-terminated lines. Of these, 56 contain at least one annotation and 24 are controls without annotations.

| Type | Spans |
| --- | ---: |
| CPF | 14 |
| CNPJ | 13 |
| CEP | 14 |
| PHONE | 13 |
| DATE_OF_BIRTH | 14 |
| PERSON | 13 |
| ADDRESS | 7 |
| EMAIL | 7 |
| DOCUMENT | 7 |
| **Total** | **102** |

## Checks and limitations

Local checks counted annotations, inspected delimiter structure, and checked encoding, line endings, whitespace and uniqueness. The author checked the intended digit sequences of annotated CPF and CNPJ values after reversing the simulated OCR substitutions. All have invalid check digits. Telephone numbers use deliberately invalid Brazilian area codes. Email domains use example.org or the reserved .test suffix. No personal-data detector was run.

Names, addresses, postal codes and other identifiers were invented. Coincidental matches with real names or locations are possible. The fixed mixture of controls and field types is deliberate. These small, manually composed fragments do not estimate real document frequencies or OCR error rates, and they omit page layout, line wrapping and image quality effects.
