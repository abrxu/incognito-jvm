# Synthetic intake for independent review

A language model authored these two sets independently in Brazilian Portuguese
and English. The author had no access to detector outputs during drafting and
did not read project rules, source, documentation, feedback or existing examples.
The messages cover reservations, onboarding, education, billing, support and
everyday requests. They use invented details and do not represent actual users.

Each UTF-8 line is one complete message. A marker such as
`⟦PERSON:Maia Alderwick⟧` encloses only the sensitive value. Retain that value
when removing markup for evaluation. Unmarked lines are negative controls,
including some that mention a field without supplying a value.

| Language | Positive messages | Controls | Spans | PERSON | EMAIL | DOCUMENT | CPF | CNPJ | PHONE | ADDRESS | CEP | DATE_OF_BIRTH |
| --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| Brazilian Portuguese | 30 | 10 | 40 | 12 | 11 | 5 | 3 | 2 | 2 | 2 | 1 | 2 |
| English | 30 | 10 | 36 | 11 | 11 | 5 | 1 | 1 | 3 | 2 | 0 | 2 |

Email addresses use reserved example domains. All phones use the North American
fictional range 555-0100 through 555-0199, so these sets do not measure domestic
Brazilian phone coverage. CPF and CNPJ values deliberately fail checksum checks.
They are marked sensitive to test protection of mistyped identifiers. DOCUMENT
covers invented passport, identity card, driver's license and student ID numbers.

A second model reviewed every label and control without running a detector.
One PT-BR sentence about a mistyped number was reworded before inference.
This small sample has no human adjudication. It cannot estimate production
performance or protection of valid tax IDs. The files were frozen before the
first run. Keep further tuning examples separate.
