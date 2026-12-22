package incognito;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class SpanishPrintedFormTests {

    private final Detector spanish = Detector.spanish();
    private final Detector combined = Detector.combine(DetectionProfile.PERFORMANCE.detector(null), spanish);

    @Test
    void keepsBirthLabelsAndTheirHoldersOutsideTheNameAndDate() {
        field("DATE_OF_BIRTH", "Fecha de nacimiento de la niña: ", "2 de junio de 2016");
        field("DATE_OF_BIRTH", "Nacimiento del asegurado ", "2000-05-02");
        field("DATE_OF_BIRTH", "Nac. del titular ", "02/05/1980");
        field("DATE_OF_BIRTH", "Nac.: ", "02/05/1980");
        expect("Nacimiento del proyecto: 02/05/1980");
        expect("Fecha de alta del paciente: 02/05/1980");
        expect("Nac. del titular, cita 02/05/1980");
    }

    @Test
    void allowsPersonalRolesAndCountryQualifiersOnDocumentFields() {
        field("DOCUMENT", "DNI del beneficiario: ", "00.000.003");
        field("DOCUMENT", "DNI argentino de la solicitante ", "00.000.004");
        field("DOCUMENT", "RUN del paciente chileno ", "00.000.005-K");
        field("DOCUMENT", "Cédula ecuatoriana de ciudadanía del compareciente ", "0000000007");
        field("DOCUMENT", "C.I. uruguaya ", "0.000.008-2");
        field("DOCUMENT", "Cédula de identidad de la titular: ", "0000000009");
        expect("DNI del pedido: 00.000.003");
        expect("Cédula ecuatoriana del titular: 0000000");
        expect("RUN del paciente, lote 00.000.005-K");
        expect("DNI peruano del cliente: 0000000");
    }

    @Test
    void numericChileanCheckDigitAlsoMatchesTheProfilesBrazilianId() {
        String label = "RUT chileno de la titular: ";
        String text = label + "00.000.006-1";
        assertThat(spanish.detect(text)).containsExactly(new Detector.Hit("DOCUMENT", label.length(), text.length()));
        assertThat(combined.detect(text)).containsExactly(new Detector.Hit("SENSITIVE", label.length(), text.length()));
    }

    @Test
    void includesBothParenthesesAroundAnInternationalDialingCode() {
        String phone = "(+506) 0000 1010";
        expect(phone + " 9 a 14", new Detector.Hit("PHONE", 0, phone.length()));
        field("PHONE", "Móvil: ", "(+34) 000 000 020");
        field("PHONE", "Tel. ", "(+52) (00) 0000-0030");
        expect("(+34) 0000 1010");
        expect("(+506) *** **** *");
        expect("(+506) 000010100");
        expect("Referencia 00506 0000 1010");
        expect("+506) 0000 1010");
    }

    @Test
    void limitsHomePhoneLabelsToContactAndResidentialPhrases() {
        field("PHONE", "Fono fijo de la vivienda: ", "(00) 000-0001");
        field("PHONE", "Fono fijo de la vivienda en Lima: ", "(00) 000-0002");
        field("PHONE", "Teléfono fijo del titular ", "000 000 003");
        field("PHONE", "Tel. particular ", "000 000 004");
        field("PHONE", "Móvil del titular: ", "000 000 005");
        field("PHONE", "Celular de la paciente: ", "000 000 006");
        expect("Fono del pedido: 000 000 003");
        expect("Fono fijo de la vivienda, referencia 000 000 003");
        expect("Teléfono de la sede, extensión 000 000 004");
    }

    @Test
    void readsACellStartingWithABirthDateOnlyWhenTheLabelHasNoValueOfItsOwn() {
        expect("02/05/1980   Nac. del paciente   Día/Mes/Año", new Detector.Hit("DATE_OF_BIRTH", 0, 10));
        expect("Ficha | 1990-01-02 Fecha de nacimiento | 72", new Detector.Hit("DATE_OF_BIRTH", 8, 18));
        expect("Ficha\n 2 de mayo de 1998 Nacimiento del menor.", new Detector.Hit("DATE_OF_BIRTH", 7, 24));
        expect("Turno 02/05/1980 Nac. del paciente");
        expect("02/05/1980 Nacimiento del proyecto");
        String prefix = "03/05/2024 Nac. del paciente: ";
        expect(prefix + "02/05/1980", new Detector.Hit("DATE_OF_BIRTH", prefix.length(), prefix.length() + 10));
    }

    @Test
    void readsDocumentAndPassportCaptionsWithoutTakingNumbersFromAdjacentFields() {
        expect("00000003-A DNI del titular", new Detector.Hit("DOCUMENT", 0, 10));
        expect("00000004B DNI de la solicitante de la ayuda", new Detector.Hit("DOCUMENT", 0, 9));
        expect("Acta | 000000005 Pasaporte presentado en el registro", new Detector.Hit("PASSPORT", 7, 16));
        expect("ZZ000006 Pasaporte", new Detector.Hit("PASSPORT", 0, 8));
        expect("Folio 00000003-A DNI del titular");
        expect("REF 000000 Pasaporte");
        expect("REF-000000 Pasaporte");
        expect("00000003-A DNI del pedido");
        expect("00000003-A DNI pendiente");
        expect("00000003-A DNI: 00000001Z", new Detector.Hit("DOCUMENT", 16, 25));
        expect("000000001 Pasaporte ZZ000006", new Detector.Hit("PASSPORT", 20, 28));
        expect("********-X DNI del titular");
    }

    @Test
    void acceptsATrailingContactCaptionOnlyInItsOwnCell() {
        expect("(000) 000-0101 Teléfono para devolver la llamada", new Detector.Hit("PHONE", 0, 14));
        expect("Ficha | 000 000 002 Móvil del titular", new Detector.Hit("PHONE", 8, 19));
        expect("000 000 003 Móvil", new Detector.Hit("PHONE", 0, 11));
        expect("Ref. 000 000 003 Móvil");
        expect("000 000 003 Móvil de empresa");
        expect("000 000 003 Móvil: 000 000 004", new Detector.Hit("PHONE", 19, 30));
        expect("000 000 003 Teléfono de la sede: ______");
        expect("000 000 003 Tel. 000 000 004", new Detector.Hit("PHONE", 17, 28));
    }

    private void field(String type, String label, String value) {
        String prefix = "📄 Nombre: Ana Sol " + label;
        expect(prefix + value + ", folio 007.", new Detector.Hit("PERSON", 11, 18),
                new Detector.Hit(type, prefix.length(), prefix.length() + value.length()));
    }

    private void expect(String text, Detector.Hit... hits) {
        assertThat(spanish.detect(text)).as(text).containsExactly(hits);
        assertThat(combined.detect(text)).as(text).containsExactly(hits);
    }
}
