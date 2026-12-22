# Independent replication after the first transfer scores

A fresh author wrote 24 new synthetic lines per language in isolation from the
implementation, earlier corpora and scores. Each set has eight mailboxes, five
names, one phone and ten controls, including four equipment or inventory codes.
The three sets share one author. No detector feedback goes to the author or
label reviewer. Check for duplicates before scoring. Freeze all inputs before
comparing detectors. Use the existing renderer, both conditions, language packs
and Tesseract 5.5.0 with DejaVu Serif Regular (SHA-256
a52c2a69dfc93d0b511b98c1019a57eb3d6a62d328bdf1387f00851b02e3a315).

Compare ab53fc9 with the reviewed changes on Linux amd64 with Java 21 and the
same PT-BR and English models. Keep regional Spanish rules on, and measure the
person model separately. Focus on full mailbox coverage, English Balanced alarms
and Spanish names, and report paired losses and gains. This is a small targeted
replication, not an accuracy estimate. Readings of a line are dependent.
