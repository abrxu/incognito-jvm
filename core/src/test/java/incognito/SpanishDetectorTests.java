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
