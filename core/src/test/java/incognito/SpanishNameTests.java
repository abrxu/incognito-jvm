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
    void readsTravelAndDeliveryFieldsWithoutTakingAdjacentLabels() {
        person("Viajera: ", "Inés del Mar", " Titular del documento: pendiente");
        person("\"nombre_del_viajero\":\"", "Noe\u0301 del Río", "\"");
        person("Titular del documento: ", "Ana Luz", " Firma aclarada: sin datos");
        person("Firma aclarada: ", "M. de la Rosa", " Recibe: pendiente");
        person("Recibe: ", "Lía Peña", " Referencia ABC-37");
        visible("Referencia de viajera: Ruta Azul", "El viajero recibe Luz Verde",
                "Recibe: Plan Familiar", "Recibe: Viento Sur S.A.", "Firma aclarada: Firma Digital",
                "Titular del documento: Empresa Nacional", "Viajero: Sin Asignar", "Recibe: Transferencia Bancaria",
                "Recibe: Departamento Comercial", "Recibe: Fundación Amanecer", "Recibe: Aviso");
    }

    @Test
    void findsTheNameWhenAFormFieldContainsAnotherIntroduction() {
        for (var opening : new String[] {"Yo, ", "Firma aclarada: ", "Viajera: ", "Recibe: "}) {
            for (var cue : new String[] {"Me llamo ", "Mi nombre es ", "Fdo. ", "Firmado por ", "Saludos cordiales, "}) {
                person(opening + cue, "Ana Lucía Díaz", ".");
            }
        }
        visible("Recibe: Acuse de Recibo", "Recibe: Aviso de Entrega", "Recibe: Tarjeta de Crédito",
                "Recibe: Factura Electrónica", "Recibe: Orden de Compra", "Recibe: Envío Gratis");
        person("Firma aclarada: Yo, ", "Ana Luz", ", me identifico.");
        person("Nombre: ", "F. Nacimiento López", ".");
        person("Soy ", "Ana F. Nacimiento", " y vivo en Madrid.");
        visible("Firma aclarada: Firma Electrónica", "Firma aclarada: Firma Manuscrita");
    }

    @Test
    void stopsBeforeAnotherDeclarationInTheSameParagraph() {
        for (var cue : new String[] {" Firmado por ", " Fdo. ", " Saludos cordiales, ", " Le atiende ", " Me llamo "}) {
            var lead = "Recibe: Ana Sol";
            var text = lead + cue + "Luis Díaz";
            assertThat(spanish.detect(text)).as(text).containsExactly(
                    new Detector.Hit("PERSON", 8, lead.length()),
                    new Detector.Hit("PERSON", lead.length() + cue.length(), text.length()));
        }
    }

    @Test
    void recognizesExplicitBeneficiaryNameChanges() {
        person("Solicito cambiar el nombre de la beneficiaria a ", "Ana del Río", ".");
        person("Cambié el nombre de la beneficiaria a ", "Luz del Monte", ".");
        person("Cambie el nombre del beneficiario por ", "Luz Peña", " DNI: pendiente");
        person("El nombre del beneficiario debe decir: ", "Ángel Sol", ".");
        person("El nombre de la beneficiaria cambio\u0301 a ", "Ámbar Sol", ".");
        person("El nombre del beneficiario debe quedar como ", "Lucía López", ".");
        visible("Cambiar el nombre del producto a Nube Azul", "Cambiar el nombre de la empresa por Mar Azul",
                "El nombre del beneficiario debe decir Plan Verde", "Cambiar el nombre del beneficiario a Viento Sur SL");
    }

    @Test
    void requiresAnIdentificationClauseAfterAFormalIntroduction() {
        person("Yo, ", "Nai\u0301ra de los Montes", ", me identifico con mi documento.");
        person("Yo, Soy ", "Ana Sol", " y necesito ayuda.");
        person("YO, ", "J. M. DEL RÍO", ", ME IDENTIFICO ante la oficina.");
        visible("Yo, Ana Sol, prefiero esperar", "Yo, Cliente Premium, me identifico con la marca",
                "Yo, Nube Azul, me identificoCon", "Yo, Viento Sur S.L., me identifico.");
    }

    @Test
    void joinsInvertedNamesOnlyWithAnExplicitSurnameFirstLabel() {
        person("Apellidos, nombres: ", "De la Peña Sol, María Inés", " Teléfono: pendiente");
        person("Apellido, nombre: ", "D’Olmo, Noe\u0301", " Primer apellido: pendiente");
        person("Apellido: ", "Ríos", ", Luz");
        person("Nombre: ", "Luz", ", Ventas");
        visible("Apellidos, nombres: Pendiente, Sin Asignar", "Apellidos, nombres: Nube Azul, S.A.",
                "Apellidos, nombres: Nube Azul, SA", "Apellidos, nombres: Nube Azul SL, Ventas");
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
