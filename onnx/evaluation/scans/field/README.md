# Mailboxes and public inventory codes

The changes helped on the independent follow-up, but most damaged addresses
still leaked characters. English still masked most of the public codes designed
to resemble personal identifiers. These synthetic samples measure specific
failure modes. They cannot establish accuracy on production documents.

## What transferred

The table uses **Balanced**, with the same opt-in Spanish rules and name model
on both sides. Complete coverage means every observed character of the labeled
value was masked. An exact match also requires one span of the right type and
boundaries. An alarm means a message with no labeled value triggered any hit.

| Reduced OCR | Field baseline | First field run | Field after tuning | Sealed baseline | First sealed run |
|---|---:|---:|---:|---:|---:|
| PT-BR emails fully covered | 1/20 | 2/20 | 6/20 | 2/14 | 3/14 |
| Spanish emails fully covered | 1/20 | 1/20 | 8/20 | 2/14 | 4/14 |
| English controls flagged | 13/16 | 13/16 | 11/16 | 9/10 | 8/10 |
| English personal values fully covered | 19/20 | 19/20 | 19/20 | 14/14 | 14/14 |

- All 68 PT-BR and Spanish source addresses lost their literal at sign in both
  Tesseract readings. On the [independent Portuguese reading](../sealed/portuguese-reduced.txt),
  the new complete hit was the mailbox following a reference to an inbox on
  line 12. Ten addresses were only partially protected and one was missed.
  Exact matches rose from one to two. Exposed UTF-16 units fell from 186 to
  163 out of 312.
- In [Spanish](../sealed/spanish-reduced.txt), the tagged mailbox on line 1 and
  a forwarding request on line 11 gained protection. Exact matches rose from
  one to three. Ten addresses were missed. Exposed units fell from 271 to 225
  out of 314. Collapsed separators and words merged with domains remain hard.
- The part number before a quantity column on [English line 3](../sealed/english.txt)
  stayed public. Clean and clear English alarms also fell from nine to eight,
  with all 14 personal values covered. Codes shaped like US phones and ambiguous
  identifiers still trigger alarms. A private number recorded solely as a
  qualifying part number can be exposed.
- On clear follow-up OCR, full coverage rose from four to six PT-BR mailboxes
  and from zero to one Spanish mailbox out of 14 each. On clean text, both
  revisions covered all 14 in each language. On the two [previous operational
  sets](operations.tsv), alarms fell from 10 to 8 of 16 and from 12 to 6 of 12.
  All 28 personal values kept full coverage.

See the [field scores](results.tsv) and [sealed scores](../sealed/results.tsv)
for typed precision, recall and F1, partial coverage, exposed and excess units,
and alarms for each condition and profile. Across the 1,620 paired rows, the
candidate lost no full or exact hit and increased no row's exposure, excess
masking or control alarms relative to baseline. Profiles and readings of a
message are dependent. The first field run masked three extra public characters
on Portuguese clear line 9. The subsequent fix keeps the preposition public.

## How we separated tuning and evaluation

Two isolated GPT-6.3 Astra authors wrote [108 field messages](PROTOCOL.md) and
[72 sealed messages](../sealed/PROTOCOL.md). An independent reviewer checked
[the field annotations](ocr-review.md) and [the sealed annotations](../sealed/ocr-review.md)
against the OCR without predictions. The alternative fonts and input counts
are pinned in the protocols. Documentation IPs and public handles are controls.
The inventory test compares clean messages and normalized templates across
sets, including the earlier corpora. Some sentences share a task or phrase.

| Stage | Mail and English sources | Use |
|---|---|---|
| baseline | `0834a2a` | Previous main on both samples |
| pilot | `6041004` and `7b50db3` | First field run, before using the field errors |
| candidate | `1562573` and `fcd0aa2` | Regression on field and first run on sealed |

Both sets were frozen before inference. Only field examples were available to
the implementers after the pilot. The sealed set was kept out of tuning. We used
Linux amd64, JDK 21.0.13.1 and the same pinned model files for all revisions.

## Replay

Run the [printed evaluation](../../../CHALLENGE.md#printed-ocr-evaluation) to
check the candidate on all six sets. For the paired baseline comparison use
the [earlier replay recipe](../transfer/README.md#method-and-replay) with the
following changes, keeping the current test harness on the classpath.

1. Archive `0834a2a` as the earlier build. Use `FIELD SEALED` as the sample list.
2. Supply `-Dincognito.es.directory="$models/ner-es"` to **both** Java
   commands for each sample. Keep the same PT-BR and English directories.
3. Match each row by sample, language, condition, profile, line and type. Verify
   that the JVM, architecture, input manifest and model digests agree.
   The per-line limits in [field](limits.tsv) and [sealed](../sealed/limits.tsv)
   prevent a new incomplete row or control alarm from hiding behind another gain.
