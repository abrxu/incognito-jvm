# Revisão independente cega das amostras OCR sintéticas (versão final, rodada 2)

Revisor: Claude (Sonnet 5.5), 2026-12-20. Li apenas `format.md`, `en.txt`, `pt.txt`, `en.md`, `pt.md` e o meu `review.md` anterior, todos neste diretório. Não li repositório, código ou regras do detector, nem resultados, e não rodei detector nem inferência. Não usei git nem subagents. Os checks foram scripts locais de formato, regex de anotação e checksum de CPF e CNPJ, sem relação com o detector.

## Veredito

**APROVADO PARA CONGELAR, com duas ressalvas de metadado sem efeito sobre rótulos** (ver "Pendências não bloqueantes"). Depois das correções da rodada 1 e das duas correções de metadado desta rodada, as duas amostras atendem aos mínimos de `format.md`. Os rótulos, os controles, os tipos e as contagens conferem linha a linha.

## Resultado por critério (48 linhas por idioma)

| Critério | EN | PT |
| --- | --- | --- |
| Linhas (40 a 60) | 48 | 48 |
| Positivas (mínimo 30) | 34 | 34 |
| Controles (mínimo 12 e 25%) | 14 (29%) | 14 (29%) |
| Spans | 44 | 60 |
| Domínios (mínimo 5) | 8 | 11 |
| Formato do arquivo | UTF-8, sem BOM, `\n`, newline final, sem linhas em branco | idem |
| Duplicatas após lowercase e colapso de espaço | 0 | 0 |
| Colchetes fora das anotações, valores vazios ou com espaço nas bordas, aninhamento | nenhum | nenhum |
| Comprimento das linhas (40 a 300, "roughly") | todas com 52 ou mais | 12 linhas abaixo de 40 (ver abaixo) |

Spans por tipo, todos conferidos contra os `.md`:
- **EN:** PERSON 9, EMAIL 5, PHONE 7, ADDRESS 7, DATE_OF_BIRTH 6, DOCUMENT 6, SSN 4. Todos os tipos obrigatórios têm 3 ou mais.
- **PT:** PERSON 17, EMAIL 5, PHONE 8, ADDRESS 6, DATE_OF_BIRTH 6, DOCUMENT 5, CPF 5, CNPJ 3, CEP 5. Todos os tipos obrigatórios têm 3 ou mais.

## Verificações feitas

- **Tabela Rows dos `.md`.** A ordem das linhas é 1 a 48. A coluna `Kind` bate com a presença de marcação em cada linha. Nenhum controle tem span corrompido. Nenhuma linha positiva declara mais spans corrompidos do que spans existentes. Os totais por domínio batem com a tabela Rows e somam 48.
- **Linhas com mais de um span (PT).** A lista do `pt.md` estava sem a linha 47 (`DOCUMENT` e `PERSON`). Corrigi.
- **Checksums (PT).** Os CPF pretendidos `384.715.092-61`, `291.846.507-30`, `517.392.846-83`, `640.218.375-09` e `905.127.463-71` falham no dígito verificador. Os CNPJ pretendidos `00.111.222/0001-33`, `31.904.558/0001-26` e o alfanumérico `7K.3M9.XB2/00A1-17` também falham, com valor de cada caractere igual a ord menos 48. Isso confirma o que o `pt.md` afirma.
- **SSN (EN).** As áreas são 000 (linha 25), 666 (linha 26) e 9xx (linhas 6 e 27). A linha 27 tem também grupo 00. A nota do `en.md` dizia que a linha 25 tinha grupo 00, mas o grupo dela é 12. Corrigi a nota.
- **Telefones.** Os EN usam 555-0100 a 0199 em todas as ocorrências, inclusive a de 7 dígitos da linha 31. Os PT usam `95555-01NN`.
- **E-mails.** Os domínios são `.test`, `example.net` ou `example.org` antes da corrupção. A linha 35 EN (`exarnple.com`) é rn no lugar de m, e o span preserva isso. A linha 44 PT tem `|` dentro do e-mail, e a leitura do span segue a regra do primeiro `|` após o tipo.
- **Controles.** Revisei os 28 controles (14 por idioma). Todos são lookalikes benignos, sem valor pessoal. Entre eles há formato de SSN, CPF, telefone, CEP, passaporte e e-mail em número de pedido, protocolo, nota, peça ou código. Há também nomes de empresa, escola e hospital, datas que não são nascimento, rótulos sem valor e IP privado. Não encontrei valor sensível sem anotação em nenhuma linha, positiva ou de controle.
- **Tipos.** Nenhum tipo fora da lista. O SSN está como `SSN` e não como `DOCUMENT`. O CNPJ da linha 18 PT está anotado como CNPJ. Os CEPs isolados estão fora de ADDRESS, e nenhum ADDRESS contém CEP interno.
- **CEP da linha 19 PT** (`O1310-1OO`, intenção `01310-100`). A anotação está correta. É um CEP isolado, fora de ADDRESS, cujo valor mantém o O no lugar do zero. O CEP existe de fato e é o de uma avenida pública, sem relação com pessoa privada. O próprio `format.md` usa `01310-100` como exemplo de CEP isolado. Não há regra de checksum para CEP. **Mantive o valor, sem alteração.** Os CEPs das linhas 28 e 36 usam prefixo 00, não distribuído, e são seguros. Os das linhas 8 (`30.125-070`) e 24 (`50.030-190`) têm formato de CEP de endereço público e também foram mantidos.
- **Provenance.** A ordem das seções, os títulos e as tabelas seguem `format.md`. As contagens dos dois `.md` conferem com os `.txt`. As seções Author têm até 10 linhas e as Notes têm até 10 linhas. Autoria, modelo, data e instrução estão declarados, e a observação de cegueira é explícita nos dois arquivos. A coluna `Corrupted spans` é coerente com os valores visíveis nas linhas, exceto pelas duas pendências abaixo.

## Pendências não bloqueantes (sem edição minha)

1. **PT, linhas 41 e 44, `Corrupted spans`.** O valor declarado é 1 na linha 41 e 2 na linha 44. A leitura do texto mostra corrupção visível apenas no `|` do e-mail da linha 44, e na linha 41 o OCR visível (`14.82O kWh`) está fora do span ADDRESS. Os valores intencionais do autor não são verificáveis a partir do texto, por exemplo vírgulas omitidas em `58 casa 2 Vila Nova`. Mantive como o autor declarou e peço que o autor confirme. Isso afeta só a estratificação por corrupção, não rótulos, tipos nem contagens de spans.
2. **CASE como corrupção do span.** O PT conta nome em maiúsculas como span corrompido (linhas 32 e 39), e o EN não conta a caixa alta isoladamente (linha 34). O resultado numérico só difere na linha 32 PT, e o `pt.md` documenta a escolha. Registro como divergência de convenção entre os idiomas.
3. **PT, linhas curtas.** As linhas 1, 2, 4, 5, 6, 8, 10, 13, 16, 18, 19 e 24, que vêm da primeira rodada, têm menos de 40 caracteres. O `format.md` diz "roughly" e o EN já alongou as dele. Não é impeditivo.
4. **Códigos de corrupção de rótulo.** Alguns rótulos com `1` no lugar de `l` (EN linhas 1, 2 e 14, por exemplo) estão como BROKEN_LABEL, e outros não aparecem como LETTER_DIGIT. Os códigos são só descritivos, e o `format.md` não fixa a convenção.
5. **EN, CEPs e ZIPs de cidades existentes.** Como a rua é inventada e a cidade é real, o risco de dado real de pessoa privada é desprezível.

## Mudanças entre rodadas

**Rodada 1** (amostras de 24 linhas), feitas por mim:
- EN linha 6: `[DOCUMENT|52l-70-4O93]` virou `[SSN|92l-70-4O93]`, para corrigir o tipo e usar área 9xx.
- E-mails `.example` e `exemplo.com.br` passaram para `.test`.
- Telefones PT das linhas 6, 16 e 21 passaram para a faixa fictícia `5555-01NN`.
- PT linha 14: a avenida real foi trocada por rua inventada.
- PT linha 18: o CNPJ deixou de ser controle e virou `[CNPJ|…]`.
- Contagens dos `.md` alinhadas aos `.txt`.

**Rodada 2** (amostras de 48 linhas):
- Os autores expandiram os dois idiomas para 48 linhas e incorporaram as correções da rodada 1.
- Os autores reescreveram os `.md` na estrutura do `format.md` e trocaram o passaporte EN da linha 8 por valor de formato inválido.
- Minhas edições nesta rodada foram só duas, ambas em `.md`:
  - `en.md`, Notes: a nota de SSN deixou de afirmar que a linha 25 tinha grupo 00. Só a linha 27 tem.
  - `pt.md`, Counts: a lista de linhas com mais de um span passou a incluir a linha 47.
- Não alterei nenhum `.txt` nesta rodada. Preservei a autoria.

## SHA256 finais dos quatro arquivos

```
612e5a55247e4fa6fb74ce73fd2ee0cd9019516df5807f0bea7c12a90979e96c  en.txt
68f15aa495b28d137bde15e58d0b91ce87dae0ae5fb27a8bbfbae9138ffa078a  pt.txt
bc89c9aac1867faa9ee03e04dd237e6dffc725aa48c22613785fcbde726e8358  en.md
4c12fe2f78a64ac9c634a24769f431bf572e7beda8ca2679713f564900a6b9e8  pt.md
```

SHA256 dos mesmos arquivos antes das minhas duas edições desta rodada (somente `.md` mudaram):

```
612e5a55247e4fa6fb74ce73fd2ee0cd9019516df5807f0bea7c12a90979e96c  en.txt
68f15aa495b28d137bde15e58d0b91ce87dae0ae5fb27a8bbfbae9138ffa078a  pt.txt
08b597b96ca1d4ad959b89b22ebcc0b98a489b586de9913cae696e3a3faf10ce  en.md
62831ce022e9eb5fb2aedf27fd7c33f6dceb5d598aeb092700dff2800d9d0a8e  pt.md
```

Qualquer mudança posterior nesses quatro arquivos invalida o congelamento e exige novo check.
