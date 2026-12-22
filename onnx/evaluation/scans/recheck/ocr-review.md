# Blind OCR boundary review

I compared both readings of all 144 clean lines before detection. Each of the six files had 32 spans with the original types and 16 unlabeled controls. Across 288 readings, 192 spans and 96 controls were retained. No values were erased. No boundaries or transcription files changed.

In 41 spans (14 clear, 27 reduced), the recognized value differed from the clean value. Internal spaces and substitutions stayed inside the spans. In the reduced readings, the extra leading digit on Spanish row 15 precedes the complete identifier, and the final digit on Portuguese row 37 corresponds to sentence punctuation. Both stayed outside. Spanish row 44 starts at the first surviving mailbox character.

Two independent methods of removing OCR markup gave identical UTF-8 bytes for every file. To repeat the check, concatenate the files in English, Portuguese, Spanish order, clear then reduced per language, removing only the opening type markers and closing brackets and preserving all line endings. The SHA-256 before and after review was `5a5e2ed3ad87d2be70330f43d685d166a5cae32fff311f55022b74ab113d4c60`.
