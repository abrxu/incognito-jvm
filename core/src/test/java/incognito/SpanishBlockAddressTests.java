package incognito;

import java.util.List;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class SpanishBlockAddressTests {
    private final Detector spanish = Detector.spanish();

    @Test
    void includesTheDevelopmentAndDistrictOnEitherSideOfThePlot() {
        assertAddress("Deja la caja en ", "Urb. Las Brisas, Mz. B Lt. 12, distrito de San Río, Lima",
                ", por favor.");
        assertAddress("La tienda queda en ", "Manzana 17, lote 8-B, Urbanización Los Álamos, Distrito Norte, Villa Azul",
                ". Abre temprano.");
        assertAddress("Nos mudamos a ", "Urbanización del Lago Manzana C-2 Lote 9", " hace un mes.");
        assertAddress("La entrada está en ", "Mz. F Lt. 3 Urb. El Prado, San Lucero", ". Toca dos veces.");
        assertAddress("La tienda está en ", "Mz. B, lote 8, urb. Los Sauces, San Río, Lima", ".");
        assertAddress("La tienda está en ", "Mz. B, lote 8, urb. Los Sauces, San Río", ", Referencia: puerta roja.");
    }

    @Test
    void carriesBlockContextAcrossAStreetOrPersonLabel() {
        assertAddress("Dirección: ", "Calle Sol 12, Urb. Los Sauces, Mz. A Lt. 2, Lima", ".");
        assertAddress("Dirección: ", "Calle Sol 12, Mz. A Lt. 2, Urb. La Luz, San Río, Lima", ".");
        assertAddress("Dirección: ", "Calle Sol Mz. A Lt. 2, Urb. La Luz, San Río, Lima", ", Referencia: puerta roja.");
        for (String place : List.of("Urb. Las Brisas, Mz. B Lt. 12", "Mz. B Lt. 12, Urb. Las Brisas",
                "Calle del Viento Manzana B Lote 3, Urb. Las Brisas")) {
            String text = "Nombre: Ana Luz " + place;
            assertThat(spanish.detect(text)).as(text).containsExactly(
                    new Detector.Hit("PERSON", 8, 15), new Detector.Hit("ADDRESS", 16, text.length()));
        }
    }

    @Test
    void keepsTheContextAndDeliveryInstructionsVisible() {
        assertAddress("📦 Mi dirección es ", "Mz. H Lt. 4, Villa Río", ", dejar en recepción.");
        assertAddress("Domicilio: ", "manzana 9, lote 14", " (portón rojo).");
        assertAddress("Domicilio ", "Mz. D1 Lt. Nº 7", ". Llamar al llegar.");
        assertAddress("Vivo en ", "Mz A Lt 5", " desde marzo.");
        assertAddress("Dirección de envío: ", "Manzana B, lote 3", ", Reserva Confirmada.");
        assertAddress("Dirección: ", "Mz. C Lt. 7, Urb. La Reserva", ", Inventario Cerrado.");
        assertAddress("Dirección: ", "Mz. D Lt. 2", "\nUrbanización El Prado");
    }

    @Test
    void keepsFollowingFormFieldsSeparate() {
        String address = "Mz. A Lt. 7, Urb. Los Sauces, distrito de La Luz, Lima";
        String text = "Entrega en " + address + " Teléfono: 600 00 00 00, DNI 12345678";
        int start = text.indexOf(address);
        assertThat(spanish.detect(text)).containsExactly(
                new Detector.Hit("ADDRESS", start, start + address.length()),
                new Detector.Hit("PHONE", text.indexOf("600"), text.indexOf(", DNI")),
                new Detector.Hit("DOCUMENT", text.indexOf("123"), text.length()));
    }

    @Test
    void retainsTheStreetAndLimitsDirectionsToCompoundHouseNumbers() {
        assertAddress("Pasa por ", "Calle del Viento Manzana 3 Lote 7, San Río", ", antes del viernes.");
        assertAddress("Te espero en ", "Av. Norte 21, Mz. A Lt. 2, Urb. Brisa", ".");
        assertAddress("Mi oficina queda en ", "Cra. 8 # 12-34 Sur, piso 3, Villa Alba", ".");
        assertAddress("Te espero en ", "Calle Sol 12-34", " este sábado.");
        assertAddress("Te espero en ", "Calle Sol 12", ", lote 42.");
        assertAddress("La reunión será en ", "Calle La Reserva 74, San Río", ".");
        assertAddress("Vivo en ", "Calle La Manzana 12", " desde abril.");
    }

    @Test
    void leavesInventoryReservationsAndIncompleteDirectionsVisible() {
        for (String text : List.of(
                "Inventario: manzana A, lote 12, dos cajas.",
                "Manzana 4 lote 9.",
                "Se reservó el lote 3 en la manzana C.",
                "Reserva: Mz. B Lt. 7, Villa Azul.",
                "La urbanización Los Álamos tiene un lote libre.",
                "En el distrito de La Luz se cosecha manzana.",
                "Dirección: Manzana B, lote pendiente.",
                "Domicilio: Mz. A\nLt. 9",
                "Dirección: Mz. A Lt. 12345678",
                "Dirección: Mz. A Lt. 12.pdf",
                "Urb. El Prado, lote 7",
                "Manzana A lote 9, distrito sin datos.")) {
            assertThat(spanish.detect(text)).as(text).isEmpty();
        }
    }

    private void assertAddress(String prefix, String address, String suffix) {
        String text = prefix + address + suffix;
        assertThat(spanish.detect(text)).as(text).containsExactly(
                new Detector.Hit("ADDRESS", prefix.length(), prefix.length() + address.length()));
    }
}
