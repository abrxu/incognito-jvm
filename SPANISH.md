# Add Spanish rules to a detector

`Detector.spanish()` is an opt-in set of local rules in `incognito-core`. It recognizes selected fields and contact details used in Spain and Latin America. It needs no model files. The baseline and the three detection profiles keep their existing behavior.

## Recognize Spanish names locally

For names outside labeled fields, add `incognito-onnx` and run
`./setup-models ner-es` once. Check cached files with
`./setup-models --offline ner-es`. Both commands use a separate cache.
The recommended two-model install and the framework switches below stay
unchanged. Use the Java API to select this model explicitly.

```java
import incognito.DetectionProfile;
import incognito.Detector;
import incognito.onnx.SpanishDetector;
import java.nio.file.Path;

class SpanishNames {
    public static void main(String[] args) {
        var directory = Path.of(System.getProperty("user.home"), ".cache", "incognito", "models", "ner-es");
        try (var model = new SpanishDetector(directory)) {
            var detector = Detector.combine(DetectionProfile.BALANCED.detector(model), Detector.spanish());
            var hits = detector.detect("Ayer hablé con Elena García en Madrid. DNI: 00000000T");
            System.out.println(hits.size());
        }
    }
}
```

The [multilingual NER model](THIRD-PARTY.md#separately-provisioned-spanish-name-recognition)
learned from Spanish news among other sources. The adapter keeps person predictions
and baseline rules. It ignores the model's organization, location and date labels.
The separate Spanish rules handle selected identifiers and contacts. Results may
include partial names, public names or misspelled text. Check the entire protected
message before sending it. Reuse a model instance and close it at shutdown.

## Try it in plain Java

Combine the rules with the detector you already use. This example keeps the profile's email coverage and adds two Spanish fields. The input is synthetic.

```java
import incognito.DetectionProfile;
import incognito.Detector;
import incognito.Scope;
import java.util.Set;

class SpanishExample {
    public static void main(String[] args) {
        var detector = Detector.combine(
                DetectionProfile.PERFORMANCE.detector(null), Detector.spanish());
        String text = "Me llamo Luz Niebla. DNI: 00000000Z. Correo: desk@example.org.";
        try (var scope = new Scope()) {
            var result = scope.detectAndProtect(text, detector);
            var tokens = result.tokens();
            if (tokens.size() != 3 || !tokens.get(0).startsWith("<PERSON:")
                    || !tokens.get(1).startsWith("<DOCUMENT:") || !tokens.get(2).startsWith("<EMAIL:")
                    || !result.text().equals("Me llamo " + tokens.get(0) + ". DNI: " + tokens.get(1)
                            + ". Correo: " + tokens.get(2) + ".")) {
                throw new IllegalStateException("Unexpected protected message");
            }
            // This local reply is authorized to refer only to the person.
            String reply = "Hola, " + tokens.get(0) + ".";
            if (!scope.restore(reply, Set.of(tokens.get(0))).equals("Hola, Luz Niebla.")) {
                throw new IllegalStateException("Unexpected restoration");
            }
        }
    }
}
```

For an existing profile and local detector, use `Detector.combine(profile.detector(local), Detector.spanish())`. `PERFORMANCE` ignores the local detector passed to `profile.detector(...)`. The outer `combine` runs both sets of rules in every mode. Reuse the Spanish detector across calls and keep each scope private to its operation.

## Enable in an application

| Integration | Setting to add to the existing configuration |
| --- | --- |
| [Spring Boot and guarded Spring AI](STARTER.md) | `incognito.spanish.enabled=true` |
| [Quarkus JVM](QUARKUS.md) | `quarkus.incognito.spanish.enabled=true` |

Both switches default to `false`. Set the switch on the application that performs detection.
Keep the usual profile, application rules and review policy. Balanced and Strict still require
a local detector. These framework switches do not select a language or download the Spanish model.
For a domain-specific identifier, see the [policy number example](examples/plain/LANGUAGES.md).

## What the rules recognize

| Type | Selected cues and formats | Synthetic example |
| --- | --- | --- |
| `PERSON` | Capitalized names with initials, particles or two surnames in personal fields, introductions and service messages. After `soy` or a sign-off, the rules require a second part or an initial. | `Nombre completo: Inés de la Bruma Sol`, `Le atiende Luz M. del Río` |
| `DOCUMENT` | Labeled DNI, NIF, NIE, cédula (including C.C. and C.I.), RUT, RUN, RUC (11 or 13 digits), CUIT, CUIL, CURP and RFC formats | `NIE n.º X-0000000-R`, `RUT: 00.000.005-K` |
| `PASSPORT` | A passport label followed by digits or a short letter prefix and digits. A space after the prefix requires uppercase letters | `Pasaporte número ZZZ000007` |
| `DATE_OF_BIRTH` | Birth declarations, corrections and short answers with numeric dates or Spanish month names. A written month also allows a two-digit year after `del`. | `Nací el 7 de septiembre de 1991`, `¿Cuándo nació? El 3 de mayo del 58` |
| `PHONE` | A phone cue and 8–11 digits including masked digits, or a supported international prefix and matching length | `Móvil: 600 00 00 00`, `+52 (55) 0000 0005` |
| `EMAIL` | Spanish dictation with `arroba` or `punto`, including bracketed separators and selected regional endings | `Correo electrónico: luna [arroba] biblioteca [punto] org`, `ana punto sol arroba ejemplo punto com punto mx` |
| `ADDRESS` | A named street and house number, or a numbered street with a house marker. May include units, a labeled neighborhood, a postal code and a capitalized locality on the same line. Without a postal code, a locality needs a preceding comma and a clear ending. | `Calle de la Nube, 12, piso 3`, `Cra. 7A # 12-34, apto. 5, Barrio Azul, Villa Luz` |

The international phone rule accepts `+34`, `+51`, `+52`, `+53`, `+54`, `+56`, `+57`, `+58`, `+502` through `+507`, `+591`, `+593`, `+595` and `+598`. The rules check shapes. They do not verify checksums, calendar validity, phone assignments or the existence of an address.

For forms, the field name matters. `Apellidos, nombres` allows surname-first order across a comma.
`DNI peruano`, `Cédula ecuatoriana`, `Clave de elector`, `RFC del titular` and `Teléfono de casa`
give the detector context for a number. A block and lot can form part of an address, as in
`Urb. Las Brisas, Mz. B Lt. 12, Lima`. A bare lot number can also refer to inventory.

Some printed forms put the value first. For example, `Ficha | 1990-01-02 Fecha de nacimiento`
and `00000003-A DNI del titular` have a value at the start of a line or cell and a caption
with no value of its own. A reference such as `Folio 00000003-A DNI del titular` can belong
to another field. When both sides contain a value, the Spanish rule prefers the one after
the label. Test the actual reading order and separators produced by your OCR tool.

A phone cue can be a field such as `telefono_movil` or a phrase such as `Puedes llamarme al`. With a cue, `0034 000 000 000` also matches. The `00` prefix alone can start a public reference, so the Spanish rules leave it visible without a cue. A following schedule such as `9 a 18` stays outside the phone span.

For supported document, passport and phone formats, the rules accept `*`, `•` and `X` or `x` in place of individual digits. For example, `DNI: ***0000**` and `Cel: 000 *** 000` protect the complete values, including the masks. A shortened value or one with no visible digits can escape detection. Abbreviated labels such as `C.C.` can also introduce unrelated codes.

[Contact tests](core/src/test/java/incognito/SpanishContactTests.java) cover these formats and numeric mailboxes. With `PERFORMANCE` and the Spanish rules, `Tel: 0000000000+tag@example.org` yields one `EMAIL` hit. A mailbox containing eleven consecutive digits can already match the baseline CPF rule and produce `SENSITIVE` before the Spanish rules run.

[Dictated email tests](core/src/test/java/incognito/SpanishSpokenEmailTests.java) show how to protect
the whole address with one token and restore its original spelling. Keep the profile for literal
addresses such as `luna@example.org`. The Spanish rule handles mixed forms such as
`luna@ejemplo punto org` on a single line. It checks selected endings such as `org`, `es` and `mx`
to avoid interpreting `punto final` or `punto pdf` as a domain ending. It can miss unfamiliar
endings, letter-by-letter dictation and addresses split across lines.

A complete literal address ends before a spoken `punto`. In `ana@ejemplo.org punto juan@otro.org`,
the two mailboxes get independent permissions. This leaves `punto mx` outside the token in
`ana@ejemplo.com punto mx`. Dictating the full domain as `ana arroba ejemplo punto com punto mx`
protects the regional suffix too. To make the boundary clear in a list of dictated addresses,
separate them with a comma. A word like `me` after `punto` can be a domain ending or the start
of another mailbox.

An explicit document or passport field can overlap a dictated address. For example,
`RUT: 00.000.000-K arroba correo punto cl` produces one `SENSITIVE` token so an email-only
policy cannot disclose the identifier. The existing behavior for literal mailboxes stays the same.

In `Tel: 0000000000+alta arroba ejemplo punto org`, the Spanish rule recognizes the whole
address. Performance independently identifies the digits as a phone number. Combining them
produces one `SENSITIVE` token, so an email-only disclosure policy cannot restore it.

## Check your messages

On the [first independent evaluation](onnx/evaluation/spanish/README.md), Performance with Spanish
fully covered 36 of 90 values. It caught all 12 emails but only 1 of 25 names and 1 of 8 addresses.
Three of 32 controls triggered a prediction, with or without the extra rules.
After improving the rules on these known examples, the [regression run](onnx/evaluation/spanish/README.md#subsequent-regression-check)
covered 68 of 90 values. On a [separate sample of 72 Spanish forms](onnx/evaluation/fields/README.md),
that version covered 59 of 82 values. After adapting the rules to both samples, the opt-in
covered 71 of 90 and 78 of 82 respectively. It still missed 17 names in the first sample
and four in the second. On the [printed sample](onnx/evaluation/scans/README.md#checks-after-tuning),
the updated rules cover 25 of 32 values in clean text, 20 in clear scans and 16 in reduced scans.
Check your formats against full message templates before enabling dispatch.

- The Spanish detector alone leaves `Lote 00000000Z`, `Nombre del producto: Luz Nueva` and `Fecha de entrega: 1991-01-02` visible. Other detectors can match those same messages, especially in `STRICT`.
- A profile can recognize a different regional format in the same value. For example, the Spanish rules classify `00000000X` after `DNI:` as `DOCUMENT`. The profile also sees a Brazilian `RG`. Combining the two yields one `SENSITIVE` span covering the entire value. Test any type-specific review or restoration policy against the combined detector.
- Free-form mentions, lower-case names, unlisted regional formats, extra address lines and numbers without cues can escape detection. A field called `Nombre` can also refer to a product. Check the entire protected message against an approved template before dispatch and authorize restoration per token.

[Spanish rule tests](core/src/test/java/incognito/SpanishDetectorTests.java) check exact UTF-16 offsets, neighboring fields, controls and restricted restoration. [Profile tests](core/src/test/java/incognito/DetectionProfileTests.java) check opt-in behavior and overlaps. Run these and the contact tests from the repository root.

```sh
./mvnw -pl core '-Dtest=Spanish*Tests,DetectionProfileTests' test
```
