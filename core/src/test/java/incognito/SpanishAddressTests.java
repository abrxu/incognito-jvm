package incognito;

import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SpanishAddressTests {
    private final Detector spanish = Detector.spanish();

    @Test
    void includesUnitsNeighborhoodsAndLocalitiesOnTheSameLine() {
        for (String address : List.of(
                "Av. Nube 152, Int. 4-B, Col. del Río, C.P. 00001, Villa Bruma",
                "Avda. del Faro nº 3, bloque B, escalera 2, 4.º A, 00002 Puerto Azul",
                "Jirón del Alba 432, dpto. 303, San Lucero",
                "Avenida 25 de Mayo 2345, piso 7, depto B, Barrio Las Nubes, Ciudad del Sol",
                "C/ Sol 15, 2ºB, Villanube",
                "C/ Sol 15, 2ºb",
                "Calle Sol 10K",
                "Carrera 7 # 42M",
                "Calle Brisa Núm. 40, Casa 2, Urb. Luz, CP 00000 San Río",
                "Jr. del Alba 12, San Sol, CP 00004",
                "Calle Luz 321, 1000 Río del Sol",
                "Calle Sol 12, 00001 Barrio Nuevo",
                "Calle Sol 12, 00001 Torre del Mar",
                "Calle Sol 12, 00001 Distrito Federal",
                "Calle Sol 12, 00001 La Torre",
                "Calle Sol 12, 00001 Plaza Mayor",
                "Calle La Plaza 12",
                "Calle José Plaza 12",
                "Calle José Carrera 12",
                "Calle La Plaza Mayor 12",
                "Camino Río 18 bis, apto. 5, Villa Nube",
                "Carrera 22 # 12-34, torre 2, conjunto Villa Bruma, Ciudad Sol",
                "Av. Bruma 8, oficina 3A, Bogotá D.C.",
                "Calle Sol 51, piso 3º B, puerta C, Barrio El Lago",
                "Calle Sol 20, colonia Brisa Norte, CP 00003")) {
            assertAddress(address, ", lote 42.");
        }
    }

    @Test
    void includesGroundFloorsAndTowerNamesBeforeAnApartment() {
        assertAddress("Avenida del Prado, 17, bajo B", ", junto al árbol.");
        assertAddress("C/ Nube 23, bajo 2", ", no llamar.");
        assertAddress("Privada de la Brisa 17, depto. 4", ". Gracias.");
        assertAddress("Privada del Mirador 8", ", dejar en portería.");
        assertAddress("Carrera 9 # 12-34, torre Costa Azul, apto. 301", ", dejar en recepción.");
        assertAddress("Calle del Lago 2, Torre del Sol, piso 2, puerta B", ".");
        assertAddress("Calle Luna 20, Torre Los Pinos Bajo 1, puerta C", ".");
        assertAddress("Calle del Lago 2", ", torre cerrada por obras.");
        assertAddress("Calle del Lago 2", ", torre Azul, entrega el viernes.");
        assertAddress("Calle del Lago 2", ", bajo a las seis.");
        assertAddress("Calle del Lago 2", ", bajo reserva.");
        assertThat(spanish.detect("Red privada Versión 2, permiso vigente.")).isEmpty();
        assertThat(spanish.detect("Red privada de Windows 11.")).isEmpty();
        assertThat(spanish.detect("Clave privada de Ensayo 1.")).isEmpty();
        assertThat(spanish.detect("La torre Costa Azul, apto. 301")).isEmpty();
    }

    @Test
    void endsTheCityBeforeReceiptAndSignatureLabels() {
        for (var street : List.of("Calle Rosa 1, Madrid", "Calle Rosa 1, 28008 Madrid")) {
            for (var cue : List.of(" Recibe: ", " Firma aclarada: ", " Viajera: ")) {
                var text = street + cue + "Elena Pérez";
                assertThat(spanish.detect(text)).as(text).containsExactly(
                        new Detector.Hit("ADDRESS", 0, street.length()),
                        new Detector.Hit("PERSON", street.length() + cue.length(), text.length()));
            }
        }
    }

    @Test
    void acceptsNumberedStreetsOnlyWithAHouseMarker() {
        assertAddress("Cra. 7A # 12B-34, torre 2 apto. 502, Barrio Nuevo, Villa Azul", ".");
        assertAddress("Calle 8 Sur No. 4-32, apartamento 7A", "; llamar al llegar.");
        assertAddress("Cll. 42A #12-34, Apto. #502, Villa Sol", ".");
        assertAddress("Cra 8 # 50 - 12, Villa Nube", ".");
        assertAddress("Diagonal 23 bis N° 12-34, interior 2", ".");
        for (String text : List.of("Calle 8 Sur 4-32", "Carrera 7 a las 12", "Diagonal 23 bis",
                "Calle 25 de Mayo", "Barrio Centro, 00000 Villa Bruma", "Jirón del Alba sin número", "Conjunto Bruma",
                "Carrera Popular 10K", "Carrera Popular 500m", "Calle Sol Fecha 1990",
                "Carrera Popular 12 kilómetros", "Calle Nube 9999999", "Av. azul 55")) {
            assertThat(spanish.detect(text)).as(text).isEmpty();
        }
    }

    @Test
    void preservesNotesInstructionsAndPublicText() {
        for (String suffix : List.of(", Observaciones de entrega: timbre roto.", ", Nota: tocar una vez.",
                ", Entregar a la vecina.", ", No llamar.", ", Dejar En Portería.", ", Pedido 123.",
                ", Referencia de acceso: verde.", ", Aviso Público: obras.", ", El parque abre a las diez.", ", Uso Interno",
                ", Información Pública.", ", Horario de Atención.", ", Llamar Antes.", ", Documento de identidad: n/a",
                ", Instrucción: llamar.", ", Entrega Programada.", ", Observación adicional: timbre roto.",
                "\nBarrio La Bruma", ", Nube@example.org")) {
            assertAddress("Calle del Sol 12, piso 3", suffix);
            assertAddress("Calle del Sol 12, 00000 Villa Luz", suffix);
        }
    }

    @Test
    void rejectsIncompleteSupplementsWithoutLosingTheStreetOrUnit() {
        for (String suffix : List.of(", Barrio", ", Col. sin datos", ", Barrio: pendiente", ", 00001",
                ", CP 1234567", ", 00000 Instrucciones: llamar", ", edificio cerrado", ", Apto. pendiente",
                ", Observaciones Generales", ", Turno de Atención", ", Por Favor Llamar", ", Nota de entrega")) {
            assertAddress("Calle del Sol 12, piso 3", suffix);
        }
        for (String suffix : List.of(" | notas", " — entrega", "  ", "\nNo llamar", "\"")) {
            assertAddress("Calle Bruma 123, Villa Luz", suffix);
        }
    }

    @Test
    void leavesPersonalLabelsAndAdjacentAddressesOutsideTheLocality() {
        String town = "Calle Sol 12, 00001 Plaza Mayor";
        String street = "Calle Brisa 18";
        assertThat(spanish.detect(town + " " + street)).containsExactly(
                new Detector.Hit("ADDRESS", 0, town.length()),
                new Detector.Hit("ADDRESS", town.length() + 1, town.length() + 1 + street.length()));
        String address = "Calle Brisa 1, Barrio Sur, Villa Luz";
        String next = "Av. del Alba 207, San Sol";
        String text = address + " Nombre completo: Ana Luz, " + next;
        int name = text.indexOf("Ana");
        assertThat(spanish.detect(text)).containsExactly(
                new Detector.Hit("ADDRESS", 0, address.length()),
                new Detector.Hit("PERSON", name, name + "Ana Luz".length()),
                new Detector.Hit("ADDRESS", text.indexOf(next), text.length()));
        for (String suffix : List.of(" Fecha de nacimiento: pendiente", " Correo electrónico: pendiente",
                ", Nombre del cliente: pendiente", " Instrucciones especiales: tocar dos veces",
                ", Teléfono de contacto: pendiente", " Observaciones generales: sin datos")) {
            assertAddress(address, suffix);
        }
    }

    @Test
    void includesHouseNumbersAfterAnUnpunctuatedPostalLocality() {
        for (String town : List.of("Calle Sol 12, 00001 Villa Azul", "Calle Sol 12, 00001 Plaza Mayor")) {
            for (String street : List.of("Calle La Plaza 12", "Calle José Carrera 12", "Plaza Mayor 15",
                    "Calle 25 de Mayo 15", "Avenida 9 de Julio 88", "Carrera 7 # 12-34")) {
                assertThat(spanish.detect(town + " " + street)).as("%s %s", town, street).containsExactly(
                        new Detector.Hit("ADDRESS", 0, town.length()),
                        new Detector.Hit("ADDRESS", town.length() + 1, town.length() + 1 + street.length()));
            }
        }
    }

    @Test
    void preservesLabelsAfterAnIncompleteAddress() {
        String text = "Calle Brisa Teléfono 600 00 00 00";
        assertThat(spanish.detect(text)).containsExactly(
                new Detector.Hit("PHONE", text.indexOf("600"), text.length()));
        String initial = "Calle Teléfono 600 00 00 00";
        assertThat(spanish.detect(initial)).containsExactly(
                new Detector.Hit("PHONE", initial.indexOf("600"), initial.length()));
        String second = "Calle Brisa DNI 12345678";
        assertThat(spanish.detect(second)).containsExactly(
                new Detector.Hit("DOCUMENT", second.indexOf("123"), second.length()));
    }

    @Test
    void separatesFieldsInCopiedForms() {
        String address = "Av. Brisa 101, Col. Norte, San Luz";
        for (String suffix : List.of(" Teléfono 600 00 00 00", ".Teléfono: 600 00 00 00",
                ", Teléfono: 600 00 00 00")) {
            String text = address + suffix;
            assertThat(spanish.detect(text)).as(text).containsExactly(
                    new Detector.Hit("ADDRESS", 0, address.length()),
                    new Detector.Hit("PHONE", text.indexOf("600"), text.length()));
        }
    }

    @Test
    void mergesOverlapsAndRestoresOnlyAuthorizedOriginalValues() {
        String address = "Cra. ２５ # １０-１２, apto. 3, Barrio Nie\u200bbla, San Ri\u0301o";
        String text = "📦 " + address + ", correo: desk@example.org";
        int start = text.indexOf(address);
        Detector fragment = input -> List.of(new Detector.Hit("ADDRESS", start, start + 7));
        Detector otherType = input -> List.of(new Detector.Hit("DOCUMENT", start + 5, start + 10));
        assertThat(Detector.combine(otherType, spanish).detect(text)).containsExactly(
                new Detector.Hit("SENSITIVE", start, start + address.length()));
        var combined = Detector.combine(Detector.baseline(), fragment, spanish);
        try (var scope = new Scope()) {
            var result = scope.detectAndProtect(text, combined);
            var tokens = result.tokens();
            assertThat(tokens).hasSize(2);
            assertThat(tokens.getFirst()).startsWith("<ADDRESS:");
            assertThat(result.text()).isEqualTo("📦 " + tokens.getFirst() + ", correo: " + tokens.getLast());
            assertThatThrownBy(() -> scope.restore(result.text(), Set.of(tokens.getFirst())))
                    .isInstanceOf(IllegalArgumentException.class);
            assertThat(scope.restore(result.text(), Set.copyOf(tokens))).isEqualTo(text);
        }
    }

    private void assertAddress(String address, String suffix) {
        String prefix = "📦 Dirección: ";
        String text = prefix + address + suffix;
        assertThat(spanish.detect(text)).as(text).containsExactly(
                new Detector.Hit("ADDRESS", prefix.length(), prefix.length() + address.length()));
    }
}
