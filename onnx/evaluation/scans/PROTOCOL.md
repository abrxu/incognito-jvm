# Printed service records through an OCR engine

This study asks whether the gains on typed simulations survive when an OCR engine introduces
the errors. All records are invented. No scanner, production records or external OCR service
are involved. Measure the text returned by OCR and the corresponding clean text separately.

## Freeze and isolation

1. Three GPT-6.3 Astra high agents in fresh contexts each write 48 clean, single-line excerpts
   in one language. They have no access to detector code, examples, prior samples, results or
   the other authors' work. Each author writes 32 positives with one `[TYPE|value]` and
   16 unmarked controls. Per language, 12 values are phones, eight are national, postal
   or travel identifiers, four are birth dates, four are email addresses and four are names.
   Use synthetic, deliberately invalid or reserved values.
2. A separate fresh agent checks every clean annotation, the language and controls without
   detector feedback. Check clean text and templates against the repository inventory.
   Address any conflicts before recording the clean sample hashes. Leave both the source
   rows and the rendering recipe unchanged after this point.
3. Use the same two settings on **every** row. Draw the unmarked text in DejaVu Sans at
   22 pixels or at 13 pixels with mild skew and seeded noise. Use Tesseract 5.5.0 in single-line
   mode with the corresponding language pack. Keep the output in order, including controls.
   Do not choose settings, drop lines or rerun selected cases based on detector results.
4. Align the printed text and OCR output by minimum Unicode edit distance to propose the
   value boundaries. A separate blind reviewer checks the proposed spans. They may adjust
   boundaries only, preserving the exact OCR text and type. Document adjustments. A fully
   erased value or empty output must be reported separately and never counted as a correct
   detection or a new control. Freeze the resulting text and hashes before scoring.
5. Run the same scorer on the frozen clean, clear and reduced inputs for each code revision.
   Report different languages, rendering conditions and profiles separately. The OCR copies
   are paired observations of the same messages. Do not count them as independent new rows.

## Outcomes

For Portuguese and English compare the pre-OCR-change revision (`c43b6f8`), the earlier
independent sample release (`d2f3a17`) and the new phone rules. Isolate detector changes
by holding inference settings, model bytes and vocabularies constant. If using rules only
for an older revision, label it explicitly. For Spanish compare Performance with and without
the opt-in Spanish detector, both before and after the service form update. There is no
Spanish model in this study.

The primary measure is full coverage of the **OCR output span**, regardless of token type.
Also count exact typed spans, exposed sensitive UTF-16 units, excess public UTF-16 units and
controls with hits. Compare gains and losses row by row. A hit does not guarantee full
coverage. An OCR error is not protection. Report changes from clean text and the character
error rate (sum of Unicode edit distances over sum of clean code points) by language and
condition. Report negative and null results too.

The authors and reviewers use the same model family. The sample measures clean digital
printing under two specific settings on synthetic single lines. It cannot estimate performance
on real scanned pages, handwriting, photographs, tables, other fonts or OCR engines.
