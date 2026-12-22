# Field annotation review

I checked all 108 clean lines against both OCR readings (216 lines) without
seeing detector code, predictions or scores. Each language has 20 positives
and 16 controls per reading. English has eight SSNs, six phones and six emails.
Portuguese and Spanish have 20 emails each. Types and counts agree by line.
No clean messages repeat after replacing labeled values with a placeholder.

No boundary edits or text changes were needed. In `english-reduced.txt`
line 5 the space replacing a dot stays inside the email. In
`portuguese-reduced.txt` line 23 the observed address ends in `or` and
the sentence period stays outside. In `spanish-reduced.txt` lines 15 and 36
the preceding word runs into the address but stays outside the span.

No missing target labels found. Check scope if scoring every identifier.
`portuguese.txt` line 27 and `spanish.txt` line 28 use documentation IPs,
and line 6 of both files uses a public handle. All remain controls.
