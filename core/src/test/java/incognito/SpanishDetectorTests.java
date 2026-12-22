package incognito;

import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SpanishDetectorTests {

    private final Detector spanish = Detector.spanish();

    @Test
    void requiresDocumentCuesAndPreservesInternalPunctuation() {
        assertValue("DOCUMENT", "Mi DNI es ", "00000000Z");
        assertValue("DOCUMENT", "DNI NÚMERO: ", "00000000 Z");
        assertThat(spanish.detect("DNI 00000000 y correo")).containsExactly(new Detector.Hit("DOCUMENT", 4, 12));
        assertValue("DOCUMENT", "N.I.F.: ", "00.000.000-A");
        assertValue("DOCUMENT", "NIE n.º ", "X-0000000-R");
        assertValue("DOCUMENT", "DNI: ", "00.000.001");
        assertValue("DOCUMENT", "Documento nacional de identidad: ", "00000002");
        assertValue("DOCUMENT", "Cédula de ciudadanía #", "1.000.000.003");
        assertValue("DOCUMENT", "Cedula de identidad: ", "0000000004");
        assertValue("DOCUMENT", "RUT: ", "00.000.005-K");
        assertValue("DOCUMENT", "CUIL: ", "00-00000006-0");
        assertValue("DOCUMENT", "CURP: ", "ZZZZ000000HZZZZZ00");
        assertValue("DOCUMENT", "RFC: ", "ÑZZZ000000AA0");
        assertValue("PASSPORT", "Pasaporte número ", "ZZZ000007");
        assertValue("PASSPORT", "Mi pasaporte es ", "ZZ-000008");
        assertVisible("Lote 00000000Z, pieza X-0000000-R, serie 00.000.005-K",
                "Versión ZZZZ000000HZZZZZ00, producto ZZ-000008", "NIE: T0000000R",
                "DNI: 00000000ZA", "DNI: 000000000", "RUT: 00000000-12",
                "Pasaporte: 2025", "éDNI: 00000000Z", "DNI pendiente. Pedido 00000000Z");
    }

    @Test
    void acceptsDecomposedAccentsInCuesAndValues() {
        assertValue("PHONE", "Tele\u0301fono: ", "600 00 00 00");
        assertValue("DATE_OF_BIRTH", "Naci\u0301 el ", "7 de septiembre de 1991");
        assertValue("DOCUMENT", "Ce\u0301dula de ciudadani\u0301a nu\u0301mero ", "1.000.000.003");
        assertValue("PERSON", "Nombre: ", "Noé del Río");
        assertValue("PERSON", "Nombre: ", "Noe\u0301 del Ri\u0301o");
    }

    @Test
    void handlesAFieldSeparatorAfterTheVerb() {
        assertValue("PHONE", "Mi teléfono es: ", "600 00 00 00");
        assertValue("PERSON", "Mi nombre es: ", "Ana Sol");
        assertValue("DOCUMENT", "Mi DNI es: ", "00000000Z");
        assertValue("DATE_OF_BIRTH", "Mi fecha de nacimiento es: ", "2/1/1991");
        assertVisible("Mi nombre esconde un secreto", "DNI especial: 00000000Z");
    }

    @Test
    void keepsTimesAndSchedulesOutsidePhoneValues() {
        for (String number : List.of("+34 910 000 004", "+52 (55) 0000 0005", "600 00 00 00")) {
            String prefix = "Teléfono: ";
            for (String suffix : List.of(" 24/7", " 09:00-18:00", " 2/3/2026")) {
                String text = prefix + number + suffix;
                assertThat(spanish.detect(text)).as(text).containsExactly(
                        new Detector.Hit("PHONE", prefix.length(), prefix.length() + number.length()));
            }
        }
    }

    @Test
    void separatesAlternateNumbersFromHoursAndAvailability() {
        assertAdjacent("Teléfono: ", "PHONE", "600 00 00 00", "/", "PHONE", "600 00 00 01");
        assertAdjacent("Teléfono: ", "PHONE", "55 0000 00 00", "/", "PHONE", "11 0000 0001");
        assertAdjacent("Teléfono: ", "PHONE", "(55) 0000-0002", " / ", "PHONE", "55 0000 0003");
        String cue = "Teléfono: ";
        for (String number : List.of("600 00 00 00", "+54 (11) 0000 0000", "55 0000 00 00")) {
            for (String suffix : List.of("/24h", "/24/7", " 9:30-14:30")) {
                String text = cue + number + suffix;
                assertThat(spanish.detect(text)).as(text).containsExactly(
                        new Detector.Hit("PHONE", cue.length(), cue.length() + number.length()));
            }
        }
        assertVisible("Lote 600 00 00 00/600 00 00 01");
    }

    @Test
    void recognizesInternationalNumbersAndCuedLocalNumbers() {
        assertValue("PHONE", "Llama al ", "600 00 00 00");
        assertValue("PHONE", "Teléfono móvil: ", "600-000-001");
        assertValue("PHONE", "Mi celular es ", "(55) 0000-0002");
        assertValue("PHONE", "WhatsApp: ", "3000000003");
        assertValue("PHONE", "Por favor, usa ", "+34 910 000 004");
        assertValue("PHONE", "", "+52 (55) 0000 0005");
        assertValue("PHONE", "", "+54 9 11 0000-0006");
        assertValue("PHONE", "", "+56 9 0000 0007");
        assertValue("PHONE", "", "+57 300 000 0008");
        assertValue("PHONE", "", "+51900000009");
        assertValue("PHONE", "", "+598 90 000 010");
        assertValue("PHONE", "", "+506 8000 0011");
        assertValue("PHONE", "", "+593 90 000 0012");
        assertVisible("Referencia: 600 00 00 00", "Versión 600-000-001", "Lote (55) 0000-0002",
                "Teléfono sin confirmar, pedido 3000000003", "Teléfono: 1234", "+34 1234",
                "+346000000000", "Móvil: 600000000ABC");
    }

    @Test
    void recognizesPersonalFieldsAndIntroductions() {
        assertValue("PERSON", "Nombre completo: ", "Inés de la Bruma Sol");
        assertValue("PERSON", "Nombres y apellidos: ", "ANA DEL RÍO");
        assertValue("PERSON", "Apellido paterno: ", "De los Montes");
        assertValue("PERSON", "Nombre del cliente: ", "Luz D’Ámbar");
        assertValue("PERSON", "Me llamo ", "María-Luz Peña");
        assertValue("PERSON", "Mi nombre es ", "Nai\u0301ra del Bosque");
        assertValue("PERSON", "\"nombre_completo\":\"", "Luz Nie\u200bbla");
        assertVisible("Nombre del producto: Luz Nueva", "Nombre de empresa: Cielo Azul",
                "Nombre: Pendiente", "Apellidos: No disponibles", "Nombre: Ana.Sol@example.org",
                "Mi nombre de usuario es Sol", "El nombre es Plan Verde", "Cambio de nombre del archivo",
                "Se llama Plan Verde", "Me llamo a mí misma", "Nombre: DNI: sin datos");
    }

    @Test
    void separatesAdjacentFieldsAndAnEmail() {
        String text = "Nombre: Ana Apellidos: Del Mar Fecha de Nacimiento: 1990-01-02";
        assertThat(spanish.detect(text)).containsExactly(
                new Detector.Hit("PERSON", 8, 11), new Detector.Hit("PERSON", 23, 30),
                new Detector.Hit("DATE_OF_BIRTH", 52, 62));
        assertThat(spanish.detect("Me llamo Ana Luz ANA+test@example.org")).containsExactly(
                new Detector.Hit("PERSON", 9, 16));
    }

    @Test
    void separatesDocumentsAndContactLabelsFromNamesAndCities() {
        assertAdjacent("Nombre: ", "PERSON", "Ana", " Cédula de ciudadanía: ", "DOCUMENT", "1.000.000.003");
        assertAdjacent("Nombre: ", "PERSON", "Ana", " Documento nacional de identidad: ", "DOCUMENT", "00000002");
        assertAdjacent("Nombre: ", "PERSON", "Luz", " RUN ", "DOCUMENT", "00.000.005-K");
        assertAdjacent("Nombre: ", "PERSON", "Ámbar", " Pasaporte número ", "PASSPORT", "ZZZ000007");
        assertAdjacent("", "ADDRESS", "Calle Sol 12, 00000 Villanube", " Teléfono: ", "PHONE", "600 00 00 00");
        assertAdjacent("", "ADDRESS", "Calle Sol 12, 00000 Villanube", " DNI ", "DOCUMENT", "00000000Z");
    }

    @Test
    void acceptsFieldWordsInsideStreetsAndKeepsAdjacentDocumentCuesVisible() {
        assertValue("ADDRESS", "Domicilio: ", "Calle del Nacimiento 12");
        assertValue("ADDRESS", "Dirección: ", "Calle del Teléfono 12");
        assertAdjacent("Nombre: ", "PERSON", "Ana", " NIE ", "DOCUMENT", "X 0000000 R");
        assertAdjacent("Nombre: ", "PERSON", "Ana Sol", ".DNI: ", "DOCUMENT", "00000000Z");
        assertAdjacent("Nombre: ", "PERSON", "Ana Sol", ".Teléfono: ", "PHONE", "600 00 00 00");
        assertAdjacent("Nombre: ", "PERSON", "Luz", " RFC ", "DOCUMENT", "N\u0303ZZZ000000AA0");
        assertValue("DOCUMENT", "RFC: ", "N\u0303ZZZ000000AA0");
    }

    @Test
    void excludesFileNamesAndDistances() {
        assertVisible("Nombre: Resumen Final.pdf", "Nombre: Acta Anual.docx",
                "Evento: Carrera Popular 10 km", "Carrera Familiar 500 metros");
        assertValue("PERSON", "Nombre: ", "Luz Marina");
        assertValue("PERSON", "Nombre: ", "Rut Niebla");
        assertValue("ADDRESS", "Dirección: ", "Calle Sol 12, 00000 Nacimiento");
        assertValue("ADDRESS", "Domicilio: ", "Carrera del Sol 10");
    }

    @Test
    void retainsLabelsBetweenANamedCustomerAndTwoNumbers() {
        var combined = Detector.combine(DetectionProfile.PERFORMANCE.detector(null), spanish);
        String text = "Nombre: Ámbar Peña DNI: 00000000Z Teléfono: 600 00 00 00";
        assertThat(combined.detect(text)).containsExactly(
                new Detector.Hit("PERSON", 8, 18), new Detector.Hit("DOCUMENT", 24, 33),
                new Detector.Hit("PHONE", 44, 56));
        assertThat(combined.detect("Nombre del producto: Nube Azul. Lote 00000000Z. Fecha de envío: 02/01/1991."))
                .isEmpty();
    }

    @Test
    void distinguishesBirthDatesFromOtherDates() {
        assertValue("DATE_OF_BIRTH", "Nací el ", "7 de septiembre de 1991");
        assertValue("DATE_OF_BIRTH", "Nacio el ", "2/1/1991");
        assertValue("DATE_OF_BIRTH", "Mi fecha de nacimiento es el ", "1991-01-02");
        assertValue("DATE_OF_BIRTH", "\"fecha_nacimiento\":\"", "02.01.1991");
        assertVisible("Fecha de entrega: 1991-01-02", "El evento fue el 7 de septiembre de 1991",
                "Fecha de nacimiento pendiente, cita el 02.01.1991", "Nació el 02/01/19910");
    }

    @Test
    void recognizesShortBirthLabelsAndValuesTypedIntoNamedFields() {
        assertValue("DATE_OF_BIRTH", "F. de nac.: ", "09/04/1990");
        assertValue("DATE_OF_BIRTH", "Fecha nac. = ", "8 de junio de 1975");
        assertValue("DATE_OF_BIRTH", "En «Fecha de nacimiento» puse ", "1990-05-04");
        assertValue("DATE_OF_BIRTH", "En “F. de nacimiento” anoté el ", "01.02.1985");
        assertValue("DATE_OF_BIRTH", "En \"Fecha de nac.\" escribí ", "2 de enero de 1987");
        assertAdjacent("Titular: ", "PERSON", "Ana Sol", ".F. de nac.: ", "DATE_OF_BIRTH", "04/03/1988");
        assertVisible("F. de entrega: 01/01/2026", "En «fecha de alta» puse 1990-05-04",
                "Fecha de nacionalidad: 02/03/1990", "Entrega nac. 02/03/1990", "F. 10/02/1990",
                "En «fecha de nacimiento» puse pendiente, cita el 04.07.2026",
                "En «Fecha de nacimiento» puse\n1990-05-04", "F. de nac.: 10/01/199900");
    }

    @Test
    void keepsDottedBirthAndPhoneLabelsSeparate() {
        for (var separator : List.of(" ", ".")) {
            assertAdjacent("Nombre: ", "PERSON", "Luz Peña", separator + "F. de Nac.: ", "DATE_OF_BIRTH", "11/12/1989");
            assertAdjacent("DNI peruano: ", "DOCUMENT", "00000002", separator + "Nombre: ", "PERSON", "Luz Peña");
            assertAdjacent("DNI peruano: ", "DOCUMENT", "00000002", separator + "F. de nac.: ", "DATE_OF_BIRTH", "11/12/1989");
            for (var label : List.of("Cel.", "Tlf.", "Teléfono de casa", "Celular de contacto")) {
                var cue = separator + label + ": ";
                assertAdjacent("DNI peruano: ", "DOCUMENT", "00000002", cue, "PHONE", "000000000");
                assertAdjacent("F. Nac.: ", "DATE_OF_BIRTH", "11/12/1989", cue, "PHONE", "000000000");
            }
        }
        assertVisible("DNI peruano: 00000000.csv", "F. de nac.: 12/03/1999.xls",
                "DNI: 00000000.NombreDelArchivo", "DNI peruano: 00000000.Tlf.txt");
    }

    @Test
    void keepsAnAdjacentPlotLabelOutOfAPersonOrDocument() {
        for (var label : List.of("Dirección", "Dirección de envío", "Domicilio")) {
            assertAdjacent("DNI: ", "DOCUMENT", "00000000", "." + label + ": ", "ADDRESS", "Mz B Lt 3");
            assertAdjacent("Titular: ", "PERSON", "Ana Luz", "." + label + ": ", "ADDRESS", "Mz B Lt 3");
        }
    }

    @Test
    void separatesDottedNationalIdentifiersAcrossCopiedFields() {
        for (String label : List.of("R.U.T.", "R.U.N.")) {
            assertAdjacent("F. de nac.: ", "DATE_OF_BIRTH", "12/06/1987", "." + label + ": ", "DOCUMENT", "00.000.001-9");
        }
        for (String label : List.of("C.U.I.L.", "C.U.I.T.")) {
            assertAdjacent("DNI peruano: ", "DOCUMENT", "00000000", "." + label + ": ", "DOCUMENT", "00-00000001-0");
        }
        assertValue("DOCUMENT", "RFC de la solicitante: ", "XXXX000000XX0");
        assertValue("DOCUMENT", "RFC del cliente: ", "XXXX000000XX1");
        assertValue("PHONE", "Anoté mi número anterior, ", "000 000 00XX");
        assertValue("PHONE", "Mi número viejo. El nuevo es ", "099 000 0XX");
        assertValue("PHONE", "Que me timbre al ", "9XX 000 184");
        assertVisible("El código viejo. El nuevo es 099 000 000", "En el timbre figura 000000000",
                "Número anterior, 000 000 000", "RFC del trámite: XXXX000000XX1");
    }

    @Test
    void recognizesLabeledCorrectionsAndRegionalDocumentFormats() {
        assertValue("DOCUMENT", "Cédula de identidad: ", "0.000.000-8");
        assertValue("DOCUMENT", "RUC de persona natural ", "10000000000");
        assertValue("DOCUMENT", "R.U.C.: ", "0000000000001");
        assertValue("DOCUMENT", "Mi CURP quedó como ", "ZZZZ000000HZZZZZ00");
        assertValue("DOCUMENT", "RUN quedó ", "0.000.000-2");
        assertValue("DOCUMENT", "El DNI, el ", "00.000.000");
        assertValue("PASSPORT", "Mi pasaporte nuevo es el ", "ZZ0000001");
        assertValue("PASSPORT", "Pasaporte chileno n.º ", "P000001XX");
        assertValue("PASSPORT", "Mi pasaporte. El número correcto es ", "ZZ00X001");
        assertAdjacent("Nombre: ", "PERSON", "Ana", " RUC ", "DOCUMENT", "0000000000001");
        assertVisible("RUC: 0000000000", "RUC: 000000000000", "RUC de referencia 10000000000",
                "CURP quedó pendiente. Código ZZZZ000000HZZZZZ00", "DNI, el lote 00.000.000",
                "Renovar el pasaporte. El número de pedido es ZZ00X001", "Cédula: 0.000.000-90");
    }

    @Test
    void distinguishesBirthCorrectionsAndShortAnswersFromAppointments() {
        assertAdjacent("Responsable: ", "PERSON", "Ana Sol", ".Fecha de nacimiento corregida: ",
                "DATE_OF_BIRTH", "1991-04-01");
        assertAdjacent("Responsable: ", "PERSON", "Ana Sol", " Fecha de nacimiento corregida: ",
                "DATE_OF_BIRTH", "1991-04-01");
        assertValue("DATE_OF_BIRTH", "Nació el ", "primero de abril de 2021");
        assertValue("DATE_OF_BIRTH", "Fecha de nacimiento corregida: ", "03-04-2001");
        assertValue("DATE_OF_BIRTH", "Mi fecha de nacimiento, tendría que decir ", "01/01/1980");
        assertValue("DATE_OF_BIRTH", "Fecha de nacimiento quedó ", "05.12.1991");
        assertValue("DATE_OF_BIRTH", "¿Cuándo nació? El ", "1 de mayo de 2021");
        assertValue("DATE_OF_BIRTH", "¿En qué fecha nació la niña? —El ", "2 de julio de 2024");
        assertValue("DATE_OF_BIRTH", "Me preguntan cuándo nació. Fue el ", "29 de septiembre del 58");
        assertVisible("Cuándo nació no consta. Fue el 29 de septiembre del 58",
                "Falta el certificado de nacimiento. El 01/02/2026 vence el plazo.",
                "¿Cuándo nació? La cita es el 12/12/2000", "Fecha de nacimiento pendiente. Entrega el 01/09/2025",
                "Nació el 1 de abril del 123", "El evento fue el primero de abril de 2021",
                "Fecha de revisión corregida: 03-04-2001", "Entrega, tendría que decir 01/01/1980");
    }

    @Test
    void identifiesServiceRolesWithoutCapturingPublicNotices() {
        assertValue("PERSON", "Titular del billete: ", "Luz Alba");
        assertValue("PERSON", "Acudiente principal: ", "Inés del Río");
        assertValue("PERSON", "Responsable: ", "Ámbar Sol");
        assertValue("PERSON", "El responsable es ", "Nilo Verde");
        assertValue("PERSON", "Buenas, habla ", "Ana Sol");
        assertValue("PERSON", "En la ficha consto como ", "Nilo de la Luz");
        assertValue("PERSON", "Mi hija se llama ", "Luz Alba");
        assertValue("PHONE", "Mi fijo ", "011 0000 0912");
        assertVisible("El producto se llama Luz Alba", "Titular del artículo: Nueva Línea",
                "En la ficha consto como Cliente Preferente", "El manual habla de Nube Azul",
                "Número fijo de referencia 011 0000 0912", "Responsable: Equipo de Atención");
    }

    @Test
    void protectsStreetAndUnitsWithoutConsumingAnUnrelatedField() {
        assertValue("ADDRESS", "Dirección: ", "Calle de la Nube, 12, piso 3");
        assertValue("ADDRESS", "Vivo en ", "Avenida del Viento 42B");
        assertValue("ADDRESS", "Domicilio: ", "C/ Bruma 18, 2º B");
        assertValue("ADDRESS", "Dirección de envío: ", "Carrera 7 # 12-34");
        assertValue("ADDRESS", "", "Calle Sol 12, 00000 Villanube");
        assertVisible("Calle sin salida", "Dirección del proyecto: Viento 42B",
                "La calle estará cerrada hasta las 12", "Calle Nube, pedido 12", "Avenida del Viento");
    }

    @Test
    void restoresOriginalUnicodeOnlyWithAuthorizedTokens() {
        var detector = Detector.combine(DetectionProfile.PERFORMANCE.detector(null), spanish);
        String text = "📄 Me llamo Luz Nie\u200bbla. ＤＮＩ: ００００\u200b００００Z. Correo: desk@example.org.";
        try (var scope = new Scope()) {
            var result = scope.detectAndProtect(text, detector);
            var tokens = result.tokens();
            assertThat(tokens).hasSize(3);
            assertThat(result.text()).isEqualTo("📄 Me llamo " + tokens.get(0) + ". ＤＮＩ: " + tokens.get(1)
                    + ". Correo: " + tokens.get(2) + ".");
            assertThatThrownBy(() -> scope.restore(result.text(), Set.of(tokens.get(2))))
                    .isInstanceOf(IllegalArgumentException.class);
            assertThat(scope.restore(result.text(), Set.copyOf(tokens))).isEqualTo(text);
        }
    }

    private void assertAdjacent(String cue, String firstType, String first, String next, String secondType, String second) {
        String prefix = cue + first + next;
        String text = prefix + second;
        assertThat(spanish.detect(text)).as(text).containsExactly(
                new Detector.Hit(firstType, cue.length(), cue.length() + first.length()),
                new Detector.Hit(secondType, prefix.length(), text.length()));
    }

    private void assertValue(String type, String cue, String value) {
        String prefix = "📄 " + cue;
        String text = prefix + value + ", lote 42.";
        assertThat(spanish.detect(text)).as(text).containsExactly(
                new Detector.Hit(type, prefix.length(), prefix.length() + value.length()));
    }

    private void assertVisible(String... controls) {
        for (String text : controls) {
            assertThat(spanish.detect(text)).as(text).isEmpty();
        }
    }
}
