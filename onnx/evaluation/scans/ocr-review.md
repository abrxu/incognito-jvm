# Blind OCR boundary review

I reviewed all 144 originals alongside their clear and reduced OCR outputs in
blocks of eight source lines. I used only the protocol and nine text files,
without access to detector code, predictions or scores.

Each of the six OCR files had 32 marked values and 16 controls. Across 288
outputs, I checked 192 spans and 96 controls. No output was empty and no
value was fully erased.

## Boundary decisions

Line numbers start at 1.

- **Spanish reduced, line 46** was the only adjustment. I moved the closing
  marker one character to the right. The attached digit completes the last
  group of the identifier. The following period separates fields.
- On Spanish reduced lines 10, 12, 15, 21, 29, 39 and 48, punctuation added
  in gaps between fields stays outside the values.
- On English line 45 in both settings, the final period belongs to the name
  suffix. On Portuguese reduced line 22, English reduced lines 20 and 31,
  and Spanish reduced line 26, changed sentence punctuation stays outside.
- Internal spaces introduced in email addresses remain inside the spans on
  Portuguese reduced line 9, English reduced lines 18, 28 and 40, and Spanish
  reduced line 17.

I compared each OCR file byte for byte with its initial copy after stripping
markers from both. All six matched. Every line retained its source type or
control status. No span had leading or trailing whitespace.

Reviewed by the independent OCR reviewer, GPT-6.3 Astra High.
