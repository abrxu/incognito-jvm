# Add Spanish rules to a detector

`Detector.spanish()` is an opt-in set of local rules in `incognito-core`. It recognizes selected fields and contact details used in Spain and Latin America. It needs no model files. The baseline and the three detection profiles keep their existing behavior.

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
a local detector. There is no automatic language selection or Spanish model download.
For a domain-specific identifier, see the [policy number example](examples/plain/LANGUAGES.md).

## What the rules recognize

| Type | Selected cues and formats | Synthetic example |
| --- | --- | --- |
| `PERSON` | Capitalized names, including particles and two surnames, after personal fields or introductions | `Nombre completo: Inés de la Bruma Sol` |
| `DOCUMENT` | Labeled DNI, NIF, NIE, cédula, RUT, RUN, CUIT, CUIL, CURP and RFC formats | `NIE n.º X-0000000-R`, `RUT: 00.000.005-K` |
| `PASSPORT` | A passport label followed by digits or a short letter prefix and digits | `Pasaporte número ZZZ000007` |
| `DATE_OF_BIRTH` | Birth cues with numeric dates or Spanish month names and a four-digit year | `Nací el 7 de septiembre de 1991` |
| `PHONE` | A phone cue and 8–11 digits, or a supported international prefix and matching length | `Móvil: 600 00 00 00`, `+52 (55) 0000 0005` |
| `ADDRESS` | A street type, capitalized street name and house number, or a numbered street with a # marker | `Calle de la Nube, 12, piso 3`, `Carrera 7 # 12-34` |

The international phone rule accepts `+34`, `+51`, `+52`, `+53`, `+54`, `+56`, `+57`, `+58`, `+502` through `+507`, `+591`, `+593`, `+595` and `+598`. The rules check shapes. They do not verify checksums, calendar validity, phone assignments or the existence of an address.

## Check your messages

On the [first independent evaluation](onnx/evaluation/spanish/README.md), Performance with Spanish
fully covered 36 of 90 values. It caught all 12 emails but only 1 of 25 names and 1 of 8 addresses.
Three of 32 controls triggered a prediction, with or without the extra rules. Check your formats
against full message templates before enabling dispatch.

- The Spanish detector alone leaves `Lote 00000000Z`, `Nombre del producto: Luz Nueva` and `Fecha de entrega: 1991-01-02` visible. Other detectors can match those same messages, especially in `STRICT`.
- A profile can recognize a different regional format in the same value. For example, the Spanish rules classify `00000000X` after `DNI:` as `DOCUMENT`. The profile also sees a Brazilian `RG`. Combining the two yields one `SENSITIVE` span covering the entire value. Test any type-specific review or restoration policy against the combined detector.
- Free-form mentions, lower-case names, unlisted regional formats, extra address lines and numbers without cues can escape detection. A field called `Nombre` can also refer to a product. Check the entire protected message against an approved template before dispatch and authorize restoration per token.

[Spanish rule tests](core/src/test/java/incognito/SpanishDetectorTests.java) check exact UTF-16 offsets, neighboring fields, controls and restricted restoration. [Profile tests](core/src/test/java/incognito/DetectionProfileTests.java) check opt-in behavior and overlaps. Run both from the repository root.

```sh
./mvnw -pl core -Dtest=SpanishDetectorTests,DetectionProfileTests test
```
