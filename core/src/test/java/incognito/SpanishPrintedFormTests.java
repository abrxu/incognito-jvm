package incognito;

import java.util.List;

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
        field("DATE_OF_BIRTH", "| Nac.: ", "02/05/1980");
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

    @Test
    void requiresACompleteDateFormatAndGivesTheFollowingValuePriority() {
        String label = "03/04/2026 Fecha de nacimiento DD/MM/AAAA";
        expect(label + ": 03/04/1990", new Detector.Hit("DATE_OF_BIRTH", label.length() + 2, label.length() + 12));
        expect(label, new Detector.Hit("DATE_OF_BIRTH", 0, 10));
        field("DATE_OF_BIRTH", "Fecha de nacimiento Día/Mes/Año: ", "03/04/1990");
        field("DATE_OF_BIRTH", "Nacimiento del menor AAAA-MM-DD ", "1990-04-03");
        expect("03/04/2026 Fecha de nacimiento DD/");
        expect("03/04/2026 Fecha de nacimiento DD/MM/AAAA pendiente");
        expect("03/04/2026 Nac. del paciente Día/mes/turno");
    }

    @Test
    void requiresASelfContainedFieldForUnqualifiedNac() {
        expect("Fecha de entrega nac.: 02/05/2026");
        expect("Envío NAC. = 03/05/2026");
        expect("Fecha de salida nac.: 02/05/2026");
        expect("Nac.: 02/05/1980", new Detector.Hit("DATE_OF_BIRTH", 6, 16));
        expect("Ficha | Nac.: 02/05/1980", new Detector.Hit("DATE_OF_BIRTH", 14, 24));
    }

    @Test
    void requiresAVisibleSubscriberDigitInsideThePhoneSpan() {
        expect("(+506) **** **** 1");
        expect("+34 xxx xxx xxx 1");
        expect("Móvil: 00506 **** **** 1");
        expect("Teléfono: (+52) (**) ****-**** 2");
        expect("+54 (**) ****-**** 9 a 18");
        field("PHONE", "Móvil: ", "(+506) **** ***1");
        field("PHONE", "Móvil: ", "00506 **** ***1");
        field("PHONE", "Móvil: ", "+34 1xx xxx xxx");
    }

    @Test
    void keepsTitleCaseRutAndACapitalizedFamilyNameWithoutAFieldSeparator() {
        expect("Nombre: Rut del Niño 00000000", new Detector.Hit("PERSON", 8, 20));
        expect("Nombre: Ana Rut del Niño 00000000", new Detector.Hit("PERSON", 8, 24));
        field("DOCUMENT", "Rut del Niño: ", "00000000");
        field("DOCUMENT", "RUT del niño ", "00000000");
        field("DOCUMENT", "Rut del paciente ", "00000000");
    }

    @Test
    void rejectsAnEarlierDniWhenTheQualifiedCaptionHasItsOwnNumber() {
        String label = "00000000Z DNI del titular de cuenta: ";
        expect(label + "00000001Z", new Detector.Hit("DOCUMENT", label.length(), label.length() + 9));
        field("DOCUMENT", "DNI de la titular de la cuenta: ", "00000002Z");
        expect("00000000Z DNI del titular de prueba: pendiente");
        expect("00000000Z DNI del titular de la cuenta 00000003A",
                new Detector.Hit("DOCUMENT", 39, 48));
        expect("00000000Z DNI del titular de la cuenta", new Detector.Hit("DOCUMENT", 0, 9));
    }

    @Test
    void requiresTheWholePassportOrCallbackCaptionBeforeTakingAnEarlierNumber() {
        String label = "000000001 Pasaporte presentado en el registro: ";
        expect(label + "ZZ000004", new Detector.Hit("PASSPORT", label.length(), label.length() + 8));
        expect("000000001 Pasaporte presentado en recepción del hotel, Villa Luz", new Detector.Hit("PASSPORT", 0, 9));
        expect("000000001 Pasaporte presentado en 2024");
        expect("000 000 001 Teléfono para llamar, 24 horas");
        String callback = "000 000 001 Teléfono para llamar: ";
        expect(callback + "000 000 002", new Detector.Hit("PHONE", callback.length(), callback.length() + 11));
        expect("000 000 001 Teléfono para llamar, Villa Luz", new Detector.Hit("PHONE", 0, 11));
    }

    @Test
    void distinguishesUppercaseRutNamesFromFormattedOrLabeledDocuments() {
        expect("NOMBRE: RUT DEL NIÑO 00000000", new Detector.Hit("PERSON", 8, 20));
        expect("Nombre: Ana RUT DEL NIÑO 00000000", new Detector.Hit("PERSON", 8, 24));
        expect("Rut del Titular 00.000.001-K", new Detector.Hit("DOCUMENT", 16, 28));
        field("DOCUMENT", "Rut del Paciente ", "00.000.001-K");
        field("DOCUMENT", "RUT DEL NIÑO ", "00000001-K");
        field("DOCUMENT", "Rut del Titular ", "00000001K");
        expect("RUT DEL TITULAR 00000000", new Detector.Hit("DOCUMENT", 16, 24));
    }

    @Test
    void doesNotTreatTheNextFieldOrAnUnrelatedNumberAsARutValue() {
        String label = "Nombre: Rut del Niño ";
        var name = new Detector.Hit("PERSON", 8, 20);
        expect(label + "DNI 00000000Z", name, new Detector.Hit("DOCUMENT", 25, 34));
        expect(label + "+34 000 000 000", name, new Detector.Hit("PHONE", 21, 36));
        expect("Nombre: Ana Rut del Niño Tel 000 000 000", new Detector.Hit("PERSON", 8, 24),
                new Detector.Hit("PHONE", 29, 40));
        expect(label + "02-05-1980", name);
        expect(label + "0000000000", name);
        expect(label + "00000000Z", name);
    }

    @Test
    void keepsAllTheFieldsWhenARutIsBetweenTwoDotSeparatedValues() {
        for (String prefix : List.of("DNI 00000000Z.", "Nombre: Ana Sol ")) {
            String text = prefix + "RUT 00.000.001-K.Tel: 00000000";
            int code = prefix.length() + 4;
            expect(text, prefix.startsWith("DNI") ? new Detector.Hit("DOCUMENT", 4, 13) : new Detector.Hit("PERSON", 8, 15),
                    new Detector.Hit("DOCUMENT", code, code + 12), new Detector.Hit("PHONE", text.length() - 8, text.length()));
        }
    }

    @Test
    void preservesPrecedingFieldsEvenWhenTheNextRutIsTruncated() {
        for (String label : List.of("RUT 12345", "RUN 0000000", "R.U.T. 00.000", "RUT **.***")) {
            expect("Nombre: Ana Sol." + label, new Detector.Hit("PERSON", 8, 15));
            expect("DNI 00000000Z." + label, new Detector.Hit("DOCUMENT", 4, 13));
        }
        expect("Nombre: Ana Sol.rut");
        expect("DNI 00000000Z.rut");
    }

    @Test
    void keepsNumbersIndependentAcrossSeveralRutFields() {
        String address = "Calle Sol 12, 00000 Villa Luz";
        String prefix = address + " RUT DEL TITULAR ";
        expect(prefix + "00000000", new Detector.Hit("ADDRESS", 0, address.length()),
                new Detector.Hit("DOCUMENT", prefix.length(), prefix.length() + 8));
        expect("Nombre: Rut del Niño 42", new Detector.Hit("PERSON", 8, 20));
        expect("Nombre: RUT DEL NIÑO 00000000; RUT DEL NIÑO 00000001",
                new Detector.Hit("PERSON", 8, 20), new Detector.Hit("DOCUMENT", 44, 52));
        expect("Nombre: Rut del Niño 00000000; Nombre: RUT DEL NIÑO 00000001",
                new Detector.Hit("PERSON", 8, 20), new Detector.Hit("PERSON", 39, 51));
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
