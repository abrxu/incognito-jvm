# Blind review of synthetic OCR phone messages

**Reviewer designation** — GPT-6.3 Astra high, independent blind review.

I read only `phones.md`, `portuguese-phones.txt` and `english-phones.txt`. I reviewed every message in its own language for clarity, plausible OCR artifacts, the intended use of each number, and the presence of other personal or sensitive information. I used no detector, external references, other samples or system results.

## Final counts

| Language | Messages | One phone span | Unmarked controls | Distinct local numbers | Distinct templates |
| --- | ---: | ---: | ---: | ---: | ---: |
| Brazilian Portuguese | 48 | 32 | 16 | 32 | 48 |
| US English | 48 | 32 | 16 | 32 | 48 |
| Total | 96 | 64 | 32 | 64 | 96 |

## Checks and decisions

- I checked UTF-8 decoding, nonempty single-line records, balanced brackets and the exact `[PHONE|value]` syntax. Each positive spans the whole printed main number, including prefixes, internal spacing, punctuation and OCR substitutions. Extensions, menu choices and adjacent text stay outside.
- I treated codes, public references, times and empty fields as controls when their context supported that reading. I found no additional personal or sensitive information.
- For comparison only, I mapped apparent OCR substitutions to digits, removed formatting and compared local numbers without country or area codes. All positives matched the synthetic patterns described in `phones.md`.
- I compared the full messages both literally and after case folding and removing accents, punctuation and spacing. I also removed phone spans and words containing digits before repeating the comparison. I reviewed the wording for repeated templates with only values changed. I found no duplicates.
- On Portuguese line 9, I corrected the position described in the prose. The OCR substitution is third from the end. The printed number and annotation stayed intact. I made no other changes to the samples and repeated the structural and uniqueness checks after the edit.

## Limits

The messages and OCR noise are invented. The constrained number patterns make these samples a limited representation of real scans. I did not verify public references, check number ownership or reachability, or measure detection performance.
