# Blind review of the clean sample

I read all 144 source lines against the protocol before seeing any OCR or detector output. Row numbers below are one-based within each language file. No lines or annotations needed changes.

| Language | Phones | Identifiers | Birth dates | Mailboxes | Names | Controls | Rows |
| --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| English | 8 | 8 SSN | 6 | 6 | 4 | 16 | 48 |
| Portuguese | 8 | 3 CPF, 2 CNPJ, 3 CEP | 6 | 6 | 4 | 16 | 48 |
| Spanish | 8 | 5 DOCUMENT, 3 PASSPORT | 6 | 6 | 4 | 16 | 48 |

All 96 positives have one complete, contextually appropriate span. Internal punctuation, name particles and phone formatting belong to the value. Sentence punctuation and surrounding prose stay outside. Dates are calendar-valid, including Portuguese 39 and Spanish 18. English 27 has an ambiguous date order, but the birth-date meaning and boundaries are explicit. The mix of form fragments, correspondence and regional usage reads naturally.

All 48 controls describe nonpersonal material or refer to fields without giving a personal value. English 2, 19, 30 and 48, Portuguese 8, 15 and 35, and Spanish 23, 29 and 41 deliberately resemble contact or document formats in context. Their stock, serial, shipment or other reference roles are explicit. Portuguese 19 gives an internal factory extension with no person attached. English 42 concerns a form revision. I retained these as controls.

Mailboxes use example or test domains. Phones use fictional ranges or conspicuous dummy digits. English SSNs use excluded prefixes, and the five Portuguese CPF/CNPJ values fail check-digit validation. Postal codes and Spanish documents use placeholder patterns. These features limit what this sample can show about valid identifiers and real contact formats. Invented names, dates and numeric lookalikes may coincide with real values. No external identity or assignment checks were performed.
