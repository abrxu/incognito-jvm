# Synthetic OCR phone messages

GPT-6.3 Astra high authored this sample blind, using only the assignment. All messages and OCR artifacts were invented directly in Brazilian Portuguese and US English. No external sources, personal records, or system outputs were used.

Each UTF-8 text file contains 48 unique single-line messages in shuffled order. Each language has 32 positives with one phone span and 16 unmarked controls covering lookalike codes, public references, empty labels, and times.

The span [PHONE|value] includes the main number, any country and area codes, and their original spacing, punctuation, and OCR noise. Separate extensions and menu choices stay outside. Context determines whether a sequence is a phone number.

Brazilian numbers use area code 00 or zero blocks. US numbers use the fictional 555-0100 through 555-0199 range. These constrained patterns and simulated OCR errors limit generalization to real scans and working numbers. Public references serve as synthetic context and were not independently verified.
