# pt-BR OCR sample provenance

## Author

- Modelo: Claude Sonnet 5.5 (claude-sonnet-5-5), agente autor de português. Data: 2026-12-20.
- Instrução 1: inventar 24 linhas sintéticas de formulário OCR em português do Brasil, com rótulos quebrados, espaços perdidos e confusão letra/dígito, 16 positivas e 8 controles benignos, marcadas com `[TIPO|valor]`, sem ler nada do repositório.
- Instrução 2: ler `format.md` e `review.md`, expandir `pt.txt` para 48 linhas (34 positivas, 14 controles), preservar o material já revisado, cumprir os mínimos de tipos e domínios, tratar a revisão e usar identificadores fictícios seguros.
- Instrução 3: completar `pt.md` conforme `format.md`, editar só `pt.txt` e `pt.md`, sem inferência de detector e sem git.
- As 24 primeiras linhas são as da primeira rodada, com as correções do revisor independente mantidas (domínios `.test`, telefones `95555-01NN`, avenida inventada, linha 18 promovida a CNPJ). As linhas 25 a 48 são novas.

## Blindness

Na primeira rodada não li nenhum arquivo. Na expansão li apenas `format.md` e `review.md` deste diretório, além de `pt.txt` e `pt.md` no estado em que o revisor os deixou. Não li repositório, código, regras ou saídas de detector, nem exemplos existentes, e não executei nenhum detector. Observação: `review.md` traz resumos de contagem do arquivo em inglês, mas não li `en.txt` nem `en.md`. Não usei git nem subagentes.

## Counts

| Rows | Positive rows | Controls | Spans | PERSON | EMAIL | PHONE | ADDRESS | DATE_OF_BIRTH | DOCUMENT | CPF | CNPJ | CEP |
| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |
| 48 | 34 | 14 | 60 | 17 | 5 | 8 | 6 | 6 | 5 | 5 | 3 | 5 |

Controles: 14 de 48 linhas (29%). Linhas com mais de um span: 17, 21, 25, 26, 28, 29, 30, 32, 33, 35, 36, 37, 39, 40, 43, 44, 46, 47.

## Domains

| Domain | Rows |
| --- | --- |
| cadastro geral | 9 |
| clínica | 6 |
| conta bancária | 5 |
| contrato de energia | 5 |
| retirada de encomenda | 5 |
| matrícula escolar | 4 |
| candidatura a emprego | 4 |
| locação | 3 |
| sinistro de seguro | 3 |
| atendimento ao cidadão | 2 |
| pedido comercial | 2 |

## Rows

| Line | Domain | Kind | Corruptions | Corrupted spans |
| --- | --- | --- | --- | --- |
| 1 | cadastro geral | positive | BROKEN_LABEL, LETTER_DIGIT, DIACRITIC | 1 |
| 2 | conta bancária | positive | DROPPED_SPACE, LETTER_DIGIT | 1 |
| 3 | atendimento ao cidadão | control | LETTER_DIGIT | 0 |
| 4 | clínica | positive | DROPPED_SPACE, LETTER_DIGIT | 1 |
| 5 | cadastro geral | positive | BROKEN_LABEL, LETTER_DIGIT | 0 |
| 6 | cadastro geral | positive | LETTER_DIGIT | 1 |
| 7 | cadastro geral | control | LETTER_DIGIT | 0 |
| 8 | cadastro geral | positive | DROPPED_SPACE, LETTER_DIGIT | 1 |
| 9 | cadastro geral | positive | BROKEN_LABEL, DROPPED_SPACE, LETTER_DIGIT | 1 |
| 10 | conta bancária | positive | BROKEN_LABEL, LETTER_DIGIT | 1 |
| 11 | clínica | control | NONE | 0 |
| 12 | cadastro geral | positive | DROPPED_SPACE, LETTER_DIGIT | 1 |
| 13 | clínica | positive | DROPPED_SPACE, LETTER_DIGIT | 1 |
| 14 | contrato de energia | positive | DROPPED_SPACE, LETTER_DIGIT | 1 |
| 15 | atendimento ao cidadão | control | LETTER_DIGIT | 0 |
| 16 | cadastro geral | positive | DROPPED_SPACE, LETTER_DIGIT | 1 |
| 17 | matrícula escolar | positive | BROKEN_LABEL, DROPPED_SPACE, LETTER_DIGIT | 2 |
| 18 | contrato de energia | positive | NONE | 0 |
| 19 | retirada de encomenda | positive | DROPPED_SPACE, LETTER_DIGIT | 1 |
| 20 | cadastro geral | control | NONE | 0 |
| 21 | clínica | positive | LETTER_DIGIT | 1 |
| 22 | pedido comercial | control | LETTER_DIGIT | 0 |
| 23 | pedido comercial | control | NONE | 0 |
| 24 | retirada de encomenda | positive | LETTER_DIGIT | 1 |
| 25 | matrícula escolar | positive | DIACRITIC, LETTER_DIGIT | 3 |
| 26 | locação | positive | DROPPED_SPACE, EXTRA_SPACE, LETTER_DIGIT | 2 |
| 27 | retirada de encomenda | control | LETTER_DIGIT | 0 |
| 28 | locação | positive | BROKEN_LABEL, LETTER_DIGIT | 2 |
| 29 | conta bancária | positive | DROPPED_SPACE, EXTRA_SPACE, LETTER_DIGIT | 2 |
| 30 | conta bancária | positive | BROKEN_LABEL, EXTRA_SPACE, LETTER_DIGIT | 2 |
| 31 | locação | control | LETTER_DIGIT | 0 |
| 32 | clínica | positive | CASE, BROKEN_LABEL, LETTER_DIGIT | 2 |
| 33 | clínica | positive | DIACRITIC, EXTRA_SPACE, LETTER_DIGIT | 3 |
| 34 | matrícula escolar | control | LETTER_DIGIT | 0 |
| 35 | retirada de encomenda | positive | LETTER_DIGIT | 1 |
| 36 | retirada de encomenda | positive | DROPPED_SPACE, NOISE, LETTER_DIGIT | 2 |
| 37 | sinistro de seguro | positive | LETTER_DIGIT | 1 |
| 38 | conta bancária | control | LETTER_DIGIT | 0 |
| 39 | sinistro de seguro | positive | CASE, DIACRITIC, LETTER_DIGIT | 3 |
| 40 | contrato de energia | positive | EXTRA_SPACE, LETTER_DIGIT | 2 |
| 41 | contrato de energia | positive | PUNCTUATION, LETTER_DIGIT | 1 |
| 42 | sinistro de seguro | control | LETTER_DIGIT | 0 |
| 43 | candidatura a emprego | positive | LETTER_DIGIT | 3 |
| 44 | candidatura a emprego | positive | DROPPED_SPACE, PUNCTUATION, LETTER_DIGIT | 2 |
| 45 | contrato de energia | control | LETTER_DIGIT | 0 |
| 46 | matrícula escolar | positive | DIACRITIC, LETTER_DIGIT | 2 |
| 47 | candidatura a emprego | positive | LETTER_DIGIT | 1 |
| 48 | candidatura a emprego | control | LETTER_DIGIT | 0 |

## Notes

- CASE conta como corrupção do span quando as letras maiúsculas diferem do valor pretendido (linhas 32 e 39).
- CPF pretendidos falham no dígito verificador, conferidos à mão: 384.715.092-61, 291.846.507-30, 517.392.846-83, 640.218.375-09 e 905.127.463-71. CNPJ pretendidos também falham: 00.111.222/0001-33, 31.904.558/0001-26 e o alfanumérico 7K.3M9.XB2/00A1-17.
- DOCUMENT usa números inventados em faixa não emitível (blocos de zeros, série `ZZ`, matrícula `MAT-000582`). CEP novos usam prefixo `00`, que não é distribuído. Telefones seguem `95555-01NN`.
- Linha 19: o CEP pretendido `01310-100` tem formato de CEP real e foi mantido da rodada revisada. Se o integrador preferir, troque por prefixo `00`.
- Linha 44: o `|` dentro do e-mail é OCR de `l` e fica dentro do span, conforme `format.md`.
- Linhas 27, 38, 45 e 48 são controles com formato de CPF, telefone, e-mail e passaporte. Linha 31 traz nome de rua, linha 34 nome de escola com nome de pessoa e instituição pública, linha 42 rótulos sem valor.
- Datas que não são nascimento (vencimento, validade, vistoria, inscrição) aparecem sem marcação, inclusive dentro de linhas positivas (linhas 41 e 46).
- Códigos de corrupção descrevem também rótulos e texto fora dos spans. `Corrupted spans` conta só valores anotados que diferem do valor pretendido.
- A estrutura deste arquivo substitui a versão anterior, com a revisão incorporada. Nenhuma linha das 24 primeiras foi alterada nesta expansão.
