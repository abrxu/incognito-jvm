# Sealed annotation review

I compared all 72 clean lines with both OCR readings (144 lines) without
seeing detector code, predictions or scores. Each language has 14 positives
and ten controls per reading. English has eight SSNs and six phones.
Portuguese and Spanish have 14 emails each. Types and counts agree by line.

No boundaries or text required edits. In `english-reduced.txt` lines 12,
15 and 19 the SSNs each lost a leading digit. In `portuguese-reduced.txt`
line 4 the comma inside the domain replaces a dot. In `spanish-reduced.txt`
line 11 the address starts at the surviving `or` and excludes the question
mark. All spans cover the observed characters.

No missing target labels found. Handles in `portuguese.txt` lines 3 and 13
and `spanish.txt` lines 14 and 21 remain controls. No clean messages repeat
within this set after replacing labeled values with a placeholder.
Portuguese line 21 shares a request pattern with field Portuguese line 1.
