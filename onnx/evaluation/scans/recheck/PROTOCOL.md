# Second independent printed sample

We want to know how well the changes made after the first printed sample transfer
to new texts and a different typeface. This is a paired comparison within this
sample. The two samples differ in case mix as well as typography.

## Before detection

1. Give three fresh GPT-6.3 Astra high-effort authors isolated directories. Each
   authors 48 clean, synthetic service lines in one language without looking at
   the library, existing corpora, results, rules or other authors' work. Mix
   eight phones, eight identifiers, six birth dates, six mailboxes, four personal
   names and sixteen controls. Each positive has one [TYPE|value] span. Vary
   layouts, genres and surrounding text. Do not simulate recognition mistakes.
2. A separate fresh reviewer checks language, controls, scope, boundaries and
   fictitious values without detector feedback. Run the existing inventory check
   on normalized clean rows and templates. Resolve duplicate templates, illegible
   glyphs or annotation issues before freezing the inputs. Record the hashes of
   clean inputs, reviewer notes, the protocol and both tools from the first study.
3. Keep the renderer, conditions and Tesseract language packs of the first
   printed study. Use Lato Regular from the Linux host for all lines. The SHA-256
   of the font is `6f6940be0835c3ddec9199e5fc42be4cbc61ebcfd58c623fdf719366253f1780`.
   Keep 22 px and 13 px with the same skew, noise and seed. Run each line at
   both settings, including every control. No selective reruns.
4. Have another fresh reviewer check the spans proposed by minimum edit distance.
   Only boundaries can change. Preserve every OCR character and the original
   label type. Report any erased value separately and exclude it from coverage
   and control counts. Confirm exact reproduction before scoring. Freeze hashes
   for the transcriptions, audit and scorer before any detection on this sample.

## Comparison

Compare the core before the initial OCR changes (`c43b6f8`), the version evaluated
in the first printed study (`93ada20`), and the reviewed core after the printed
field and mailbox changes. Hold the ONNX adapter, model and vocabulary files,
test harness, platform and JVM fixed within each comparison. Spanish is opt-in
and absent in the earliest core. Run the same comparisons on both architectures.

Report full and exact coverage per profile, language and reading. Track losses as
well as gains, exposed and excess UTF-16 units, and alarms on controls. Review all
changed pairs. The primary comparison is against `93ada20`. Count distinct
source lines too. Scores for multiple readings or profiles of a line are dependent.
All data are synthetic. Report small or null effects and avoid claims of field
performance. Later tuning must remain separate from this first score.
