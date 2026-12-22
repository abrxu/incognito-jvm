package incognito;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class SpanishNameTests {
    private final Detector spanish = Detector.spanish();

    @Test
    void identifiesSpeakersAndPeopleNamedInServiceRequests() {
        person("Hola, soy ", "Noe\u0301 de la Bruma", " y necesito ayuda.");
        person("Le atiende ", "Inés María del Mar Peña", ", ¿en qué puedo ayudarle?");
        person("Te escribe ", "Luz M. de los Ríos", " desde la sucursal.");
        person("Le habla ", "J. M. Niebla", ".");
        person("Me llamo ", "Luz S. A. Niebla", ".");
        person("Hablé con ", "J.M. del Valle", " y su asesora.");
        person("La Sra. ", "María del Río", " presentó una queja.");
        person("Me atendio\u0301 ", "Ámbar-Luz D’Olmo", " ayer.");
        person("La titular es ", "Mar Sol", ".");
        person("El paciente se llama ", "Noé", ".");
        person("La reserva está a nombre de ", "Aída del Bosque", ".");
        person("A la atención de la Sra. ", "Nai\u0301ra Sol", ", por favor.");
    }

    @Test
    void recognizesSignedMessagesWithoutTakingTheSignOffOrAnotherLine() {
        person("Atentamente,\r\n  ", "MARÍA DE LA LUZ SOL", "\r\nAdministración");
        person("Saludos cordiales,\n", "Ana J. Peña", "\nÁrea de soporte");
        person("Atte., \n", "Á. del Monte", "\n");
        person("Un saludo, ", "Lía del Valle", ".");
        person("Firmado por: ", "I. Montes", ", representante legal.");
        person("Fdo. ", "Inés D’Ámbar", "\nDepartamento legal");
    }

    @Test
    void distinguishesSurnamesFromStreetsAndArticles() {
        person("Nombre: ", "Ana Calle Peña", ".");
        person("Apellido: ", "La Rosa", ".");
        person("Apellido paterno: ", "El Valle", ".");
        person("Nombre: ", "Ana Carrera Sol", " DNI: pendiente");
        person("Nombre: ", "Pilar Plaza", ".");
        visible("Saludos, Recursos Humanos", "Atentamente, Departamento de Ventas",
                "Cliente: La Empresa", "Nombre: El Cliente");
    }

    @Test
    void readsPersonalFieldsAndKeepsTheirValuesSeparate() {
        person("Nombre completo de la beneficiaria: ", "María Sol", " Código Postal: 00000");
        person("Nombre de contacto: ", "Ámbar Peña", " Ref. ZZ-21");
        person("Titular de la cuenta: ", "Ana del Río", " Folio 123");
        person("Segundo apellido: ", "De la Bruma", ", lote 32");
        person("Persona de contacto: ", "Ana", " Referencia ABC-37");
        person("Destinatario: ", "Noé", " Pedido 351");
        person("\"nombre_del_pasajero\":\"", "Lu\u200bz D’Olmo", "\"");
        person("Atendido por: ", "Lía Peña", " Correo electrónico: demo@example.org");
        person("Contacto: ", "Inés Peña", " Teléfono de contacto: pendiente");
        var text = "Cliente: Ana Sol Primer apellido: Luna Segundo apellido: Mar";
        assertThat(spanish.detect(text)).containsExactly(
                new Detector.Hit("PERSON", 9, 16), new Detector.Hit("PERSON", 34, 38),
                new Detector.Hit("PERSON", 57, 60));
    }

    @Test
    void separatesAddressesAndOtherDetectionsWithoutChangingTheirTypes() {
        var text = "Titular: Luz Peña Calle Sol 14 DNI: 00000000Z";
        assertThat(spanish.detect(text)).containsExactly(
                new Detector.Hit("PERSON", 9, 17), new Detector.Hit("ADDRESS", 18, 30),
                new Detector.Hit("DOCUMENT", 36, 45));
        assertThat(spanish.detect("Destinatario: Calle del Sol 42"))
                .containsExactly(new Detector.Hit("ADDRESS", 14, 30));
        assertThat(spanish.detect("Calle de la Señora Luz Sol 14"))
                .containsExactly(new Detector.Hit("ADDRESS", 0, 29));
        var combined = Detector.combine(Detector.baseline(), spanish);
        assertThat(combined.detect("Soy Luz Mar ANA+test@example.org.")).containsExactly(
                new Detector.Hit("PERSON", 4, 11), new Detector.Hit("EMAIL", 12, 32));
    }

    @Test
    void leavesProductsCompaniesAndTeamsVisible() {
        visible("Soy cliente de Plan Azul", "Soy Cliente Premium", "Soy de Santa Bruma", "Se llama Luz Azul",
                "El producto se llama Sol Nuevo", "Nombre del producto: Luz Nueva", "Cliente: Plan Básico",
                "Titular: Viento Azul SL", "Cliente: Viento Azul SA", "Contacto: Centro de Ayuda",
                "Titular: Bruma Dorada S.L.", "A nombre de Viento Azul, S.A.", "Saludos,\nEquipo de Soporte",
                "Atentamente,\nAtención al Cliente", "Contacto: Mesa de Ayuda", "Firma: Soporte Técnico",
                "Nombre del archivo: Informe Final.pdf", "Firmado por: Firma Digital");
    }

    @Test
    void leavesInstructionsReferencesAndPlaceholdersVisible() {
        visible("Nombre: Escriba su nombre", "Apellido: Introduzca aquí", "Paciente: Por confirmar",
                "Firma: A Completar", "Nombre: Ingresar nombre y apellidos", "Nombre: Escribir en mayúsculas",
                "Cliente: Sin Asignar", "Titular: Pendiente", "Contacto: Ver Anexo", "Nombre: No aplica",
                "Destinatario: Pedido ZZ-21", "Cliente: Referencia ABC-37", "Solicitante: ABC-123",
                "Referencia de cliente: Nota Pública", "Servicio al cliente: Horario Comercial",
                "Cliente: DNI: pendiente", "Contacto: Ana.Sol@example.org", "Firma: Resumen Anual.pdf",
                "Saludos,\nPor favor revise el archivo", "Soy Responsable", "Gracias,\nHasta pronto");
    }

    private void person(String cue, String name, String suffix) {
        String prefix = "📄 " + cue;
        String text = prefix + name + suffix;
        assertThat(spanish.detect(text)).as(text).containsExactly(
                new Detector.Hit("PERSON", prefix.length(), prefix.length() + name.length()));
    }

    private void visible(String... controls) {
        for (var text : controls) {
            assertThat(spanish.detect(text)).as(text).isEmpty();
        }
    }
}
