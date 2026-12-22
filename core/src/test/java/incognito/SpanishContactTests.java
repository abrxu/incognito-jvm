package incognito;

import java.util.List;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class SpanishContactTests {

    private final Detector spanish = Detector.spanish();

    @Test
    void acceptsDocumentNumberLabelsAndSeparators() {
        value("DOCUMENT", "D.N.I. núm.: ", "00 000 000-Z");
        value("DOCUMENT", "DNI/NIE: ", "X-0000000-R");
        value("DOCUMENT", "DNI / NIE: ", "00000000Z");
        value("DOCUMENT", "\"numero_de_documento\":\"", "00000002");
        value("DOCUMENT", "Mi DNI es el nº ", "00.000.001");
        value("DOCUMENT", "Documento de identidad #", "00000002");
        value("DOCUMENT", "C.C. nro. ", "1.000.000.003");
        value("DOCUMENT", "Cédula de extranjería: ", "1 000 000 003");
        value("DOCUMENT", "C.I.: ", "V-00.000.004");
        value("DOCUMENT", "Cédula de identidad: ", "000-0000000-5");
        value("DOCUMENT", "R.U.T.: ", "00.000.006-K");
        value("DOCUMENT", "C.U.I.L. ", "00-00000007-0");
        value("DOCUMENT", "\"cedula_de_ciudadania\":\"", "0000000008");
        value("PASSPORT", "Pasaporte español n.º ", "ZZZ 000009");
        value("PASSPORT", "Pasaporte#", "ZZ-000010");
        value("PASSPORT", "\"numero_pasaporte\":\"", "ZZ000011");
    }

    @Test
    void recognizesCountryAndHolderLabels() {
        value("DOCUMENT", "Cédula ecuatoriana: ", "0000000000");
        value("DOCUMENT", "\"cedula_ecuatoriana\":\"", "000000***0");
        value("DOCUMENT", "DNI peruano n.º ", "00000000");
        value("DOCUMENT", "\"dni_peruano\":\"", "00.000.0**");
        value("DOCUMENT", "RFC de titular: ", "ÑZZZ000000AA0");
        value("DOCUMENT", "RFC del titular ", "ZZZZ000000***");
        value("DOCUMENT", "RFC de la titular: ", "ZZZZ000000AA0");
        value("DOCUMENT", "Clave de elector: ", "ZZZZZZ00000000H000");
        value("DOCUMENT", "Clave de elector mexicana: ", "ZZZZZZ00******M••0");
        value("DOCUMENT", "\"clave_de_elector\":\"", "******00000000X***");
    }

    @Test
    void recognizesContactHomeAndPreviousNumbers() {
        value("PHONE", "Celular de contacto: ", "(55) 0000-0000");
        value("PHONE", "\"celular_de_contacto\":\"", "000000000");
        value("PHONE", "Tele\u0301fono de casa: ", "0000-****");
        value("PHONE", "\"telefono_de_casa\":\"", "00000000");
        value("PHONE", "Mi número anterior: ", "000 000 000");
        value("PHONE", "Mi número anterior era el ", "000 000 000");
        value("PHONE", "El fijo es ", "000 00 00 00");
    }

    @Test
    void leavesLabelsOutsideNeighboringNamesAndCities() {
        adjacent("DOCUMENT", "Cédula ecuatoriana: ", "0000000000");
        adjacent("DOCUMENT", "DNI Peruano n.º ", "00000000");
        adjacent("DOCUMENT", "DNI peruano ", "XXXXXXX0");
        adjacent("DOCUMENT", "RFC del titular ", "ZZZZ000000***");
        adjacent("DOCUMENT", "Clave de elector ", "ZZZZZZ00******M••0");
        adjacent("PHONE", "Celular de contacto ", "*** 000 000");
        adjacent("PHONE", "Teléfono de casa: ", "00000000");
        adjacent("PHONE", "Mi número anterior era el ", "00000000");
        adjacent("PHONE", "El fijo ", "00000000");
        assertThat(spanish.detect("Nombre: Rut Niebla 00000000")).containsExactly(new Detector.Hit("PERSON", 8, 18));
    }

    @Test
    void keepsAdjacentNumbersSeparateFromEachOtherAndFromSchedules() {
        String text = "DNI peruano: 00000000.Celular de contacto: 000 000 001 09:30";
        assertThat(spanish.detect(text)).containsExactly(
                new Detector.Hit("DOCUMENT", text.indexOf('0'), text.indexOf('.')),
                new Detector.Hit("PHONE", text.indexOf("000 000"), text.indexOf(" 09:30")));
        assertThat(spanish.detect("DNI peruano: 00000000.pdf")).isEmpty();
    }

    @Test
    void rejectsPublicLabelsIncompleteFormatsAndDigitlessMasks() {
        for (String text : List.of("Cédula ecuatoriana: 000000000", "DNI peruano: 0000000", "DNI peruano: 00000000Z",
                "RFC del pedido: ZZZZ000000AA0", "Clave de referencia: ZZZZZZ00000000H000",
                "Clave de elector: ZZZZZZ00000000H00", "Clave de elector: ZZZZZZ00000000H0000",
                "Clave de elector: ZZZZZZXXXXXXXXM***", "Clave de elector: 000000000000000000",
                "Celular de contacto: *** *** ***", "Teléfono de casa: 00000000+tag@example.org",
                "DNI peruano: 00000000@example.org", "Mi número anterior de pedido: 00000000",
                "Número anterior: 00000000", "El fijo del lote 00000000", "Fijo: 00000000")) {
            assertThat(spanish.detect(text)).as(text).isEmpty();
        }
    }

    @Test
    void protectsVisiblePartsOfMaskedIdentifiersWithoutDroppingPunctuation() {
        value("DOCUMENT", "DNI: ", "***0000**");
        value("DOCUMENT", "NIF: ", "00.***.***-Z");
        value("DOCUMENT", "Mi NIE es ", "X-••••000-R");
        value("DOCUMENT", "Cédula de ciudadanía: ", "1.XXX.000.00x");
        value("DOCUMENT", "RUT: ", "**.000.000-*");
        value("DOCUMENT", "CUIT: ", "00-0000****-0");
        value("DOCUMENT", "CURP: ", "ZZZZ000000HZZZ****");
        value("DOCUMENT", "RFC: ", "ÑZZZ000000***");
        value("PASSPORT", "Pasaporte número ", "ZZZ***000");
        value("PASSPORT", "Pasaporte: ", "00••••00");
        value("PHONE", "Tel.: ", "000 0x xx 00");
        value("PHONE", "Mi celular es ", "(55) ****-0000");
        value("PHONE", "", "+34 000 *** 000");
    }

    @Test
    void recognizesPhonesInProseAndForms() {
        value("PHONE", "¿Puedes llamarme al ", "000 000 000");
        value("PHONE", "Escríbeme por WhatsApp al ", "000 000 0000");
        value("PHONE", "Contáctame al número ", "000 00 00 00");
        value("PHONE", "Mi número de contacto es el ", "0000-0000");
        value("PHONE", "Mi número es ", "000 000 000");
        value("PHONE", "Cel. ", "000 000 0000");
        value("PHONE", "Puedes contactarme al ", "000 000 0000");
        value("PHONE", "Llame al ", "000 000 0000");
        value("PHONE", "\"numero_de_telefono\":\"", "000000000");
        value("PHONE", "Tlf.: ", "000 00 00 00");
        value("PHONE", "\"telefono_movil\":\"", "000000000");
        value("PHONE", "En España marca el ", "0034 000 000 000");
        value("PHONE", "Llámame al ", "+54 9 (11) 0000-0000");
    }

    @Test
    void keepsSchedulesOutsideTheNumber() {
        for (String phone : List.of("000 000 000", "+54 9 (11) 0000-0000", "0000-****")) {
            String prefix = "Llamarme al ";
            for (String suffix : List.of(" 09:30", " 24/7", " 2/3/2026", " 9-18 h", " 9 a 18", " 24 horas")) {
                String text = prefix + phone + suffix;
                assertThat(spanish.detect(text)).as(text).containsExactly(
                        new Detector.Hit("PHONE", prefix.length(), prefix.length() + phone.length()));
            }
        }
    }

    @Test
    void keepsMaskedContactFieldsAndEmailSeparateInOneMessage() {
        var detector = Detector.combine(DetectionProfile.PERFORMANCE.detector(null), spanish);
        String text = "DNI: 00****00Z Tel: 000 *** 000/000 *** 001 Cel: 0000000000+tag@example.org";
        assertThat(detector.detect(text)).containsExactly(
                new Detector.Hit("DOCUMENT", 5, 14),
                new Detector.Hit("PHONE", 20, 31),
                new Detector.Hit("PHONE", 32, 43),
                new Detector.Hit("EMAIL", 49, text.length()));
    }

    @Test
    void retainsDocumentsAndPhonesNextToEmphasisAndBullets() {
        for (String number : List.of("00000000Z", "00000000", "X0000000Z", "+34 000 00 00 00")) {
            String cue = number.startsWith("+") ? "Tel" : number.startsWith("X") ? "NIE" : "DNI";
            String type = cue.equals("Tel") ? "PHONE" : "DOCUMENT";
            String prefix = "**" + cue + ": ";
            assertThat(spanish.detect(prefix + number + "**")).as(cue).containsExactly(
                    new Detector.Hit(type, prefix.length(), prefix.length() + number.length()));
        }
        String text = "DNI: 00000000Z•Tel: +34 000 000 000";
        assertThat(spanish.detect(text)).containsExactly(new Detector.Hit("DOCUMENT", 5, 14),
                new Detector.Hit("PHONE", text.indexOf('+'), text.length()));
        assertThat(spanish.detect("**DNI: ***0000****"))
                .containsExactly(new Detector.Hit("DOCUMENT", 7, 16));
    }

    @Test
    void coversAnEntireGroupedNumberWhenOnlyItsLastPartIsAnEmail() {
        var combined = Detector.combine(DetectionProfile.PERFORMANCE.detector(null), spanish);
        String text = "Tel: +34 000 00 00 00+tag@example.org";
        assertThat(combined.detect(text)).containsExactly(new Detector.Hit("SENSITIVE", 5, text.length()));
    }

    @Test
    void separatesSeveralMailboxesFromNeighboringNumbersInReadingOrder() {
        String text = "Tel: 00000000@example.org / DNI: 00000000Z / Tel: 00000000+tag@example.org"
                + " / Tel: +5300000000.+5300000000.+5300000000";
        int first = text.indexOf('+', text.indexOf(" / Tel: +"));
        assertThat(spanish.detect(text)).containsExactly(
                new Detector.Hit("DOCUMENT", text.indexOf("00000000Z"), text.indexOf("00000000Z") + 9),
                new Detector.Hit("PHONE", first, first + 11),
                new Detector.Hit("PHONE", first + 12, first + 23),
                new Detector.Hit("PHONE", first + 24, first + 35));
    }

    @Test
    void leavesNumericMailboxesToTheEmailRule() {
        var combined = Detector.combine(DetectionProfile.PERFORMANCE.detector(null), spanish);
        for (String text : List.of("Tel: 0000000000+tag@example.org", "DNI: 00000000Z%tag@example.org",
                "Pasaporte: ZZ000000'tag@example.org", "Móvil: +5300000000+tag@example.org")) {
            assertThat(spanish.detect(text)).as(text).isEmpty();
            assertThat(combined.detect(text)).as(text).containsExactly(
                    new Detector.Hit("EMAIL", text.indexOf(' ') + 1, text.length()));
        }
    }

    @Test
    void addsNoOverlappingPhoneWhenTheBaseProfileAlreadySeesAnEmailAndCpf() {
        String text = "Móvil: +34000000000+tag@example.org";
        var profile = DetectionProfile.PERFORMANCE.detector(null);
        assertThat(spanish.detect(text)).isEmpty();
        assertThat(Detector.combine(profile, spanish).detect(text)).isEqualTo(profile.detect(text));
    }

    @Test
    void preservesReferencesPlaceholdersAndOutOfRangeNumbers() {
        for (String text : List.of("Lote 0034 000 000 000", "Marca 000000000", "Pasaporte del 000000",
                "Número de pedido: 000000000", "Mi número de reserva es 000000000",
                "Documento técnico: 00000000", "Documento 00000000", "Serie ZZ 000000",
                "Teléfono del pedido 000000000", "Factura: 000 00 00 00", "Lote: 0000****Z",
                "DNI: XXXXXXXX", "Pasaporte: ********", "Tel: *** *** ***", "+34 *** *** ***",
                "+34 *** *** *** 24/7", "Móvil: 0000000",
                "DNI: 00000000ZA", "NIE: T-0000000-Z", "Pasaporte: 2025", "Tel: 000000000000")) {
            assertThat(spanish.detect(text)).as(text).isEmpty();
        }
    }

    private void adjacent(String type, String label, String value) {
        String name = "Nombre: Luz Peña ";
        String address = "Calle Sol 12, 00000 Villa Luz ";
        String field = label + value;
        assertThat(spanish.detect(name + field)).as(field).containsExactly(
                new Detector.Hit("PERSON", 8, name.length() - 1),
                new Detector.Hit(type, name.length() + label.length(), name.length() + field.length()));
        assertThat(spanish.detect(address + field)).as(field).containsExactly(
                new Detector.Hit("ADDRESS", 0, address.length() - 1),
                new Detector.Hit(type, address.length() + label.length(), address.length() + field.length()));
    }

    private void value(String type, String cue, String value) {
        String prefix = "📄 " + cue;
        String text = prefix + value + ", lote 42.";
        assertThat(spanish.detect(text)).as(text).containsExactly(
                new Detector.Hit(type, prefix.length(), prefix.length() + value.length()));
    }
}
