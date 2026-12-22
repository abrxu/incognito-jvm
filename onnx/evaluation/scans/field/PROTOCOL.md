# First mailbox and public code sample

An isolated GPT-6.3 Astra author wrote 36 synthetic lines per language without
detector access, earlier samples or measurements. The PT-BR and Spanish sets
each have 20 emails and 16 controls including sites and handles. English has
eight fictitious SSNs, six phones, six emails and 16 public controls. Review
all labels before inference, check for repeated messages and templates, and
freeze the same OCR output for both revisions.

Use Linux amd64, JDK 21 and Lato Regular (SHA-256
6f6940be0835c3ddec9199e5fc42be4cbc61ebcfd58c623fdf719366253f1780).
Use the parent rendering and recognition tools with the two input count
checks set to 36 and 20. Keep both Tesseract 5.5.0 readings at 22 px and
13 px with skew and seeded noise. Preserve recognition errors in the labels.

Compare the first combined candidate with 0834a2a on the same models. Count
complete PT-BR and Spanish email coverage on reduced text and English control
alarms in Balanced on clean and reduced text. Keep Spanish rules and the optional
name model enabled for the main Spanish comparison. Report unmatched predictions,
exposure, excess masking, and exact typed matches for every profile. Record
the first score separately from subsequent tuning. Repeated readings of
one source line are dependent.
