package incognito;

import java.util.List;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.params.provider.Arguments.arguments;

class PrintedBirthFieldTests {

    static Stream<Arguments> fields() {
        return Stream.of(
                arguments("📋 Data de nascimento da dependente: ", "04/07/1986"),
                arguments("Nascimento do titular por extenso: ", "vinte de junho de 1976"),
                arguments("Data de nascimento do paciente = ", "2001-05-13"),
                arguments("Birth date of insured: ", "6 April 1982"),
                arguments("Date of birth of the patient — ", "July 22, 1997"),
                arguments("DOB of dependent: ", "11/03/2012"),
                arguments("Data de nascimento da segurada ............... ", "27/10/2000"),
                arguments("Nascimento (DD/MM/AAAA): ", "０７／０６／１９９４"),
                arguments("Data de nascimento da beneficiária (dd/mm/aaaa) ..... ", "2 9 / 0 2 / 1 9 9 6"),
                arguments("DOB (MM/DD/YYYY) ", "10/12/1976"),
                arguments("Date of birth of applicant (YYYY-MM-DD) ", "1985-08-25"),
                arguments("Birth date..............", "March 10th, 1989"),
                arguments("Nascimento da paciente (DD/MM/AAAA) .......... ", "I2/0B/198O"),
                arguments("Date of B1rth of the insured: ", "199O-1l-22"),
                arguments("D.O.B. of applicant (MM/DD/YYYY): ", "O3/27/198I"),
                arguments("Nasc. (DD/MM/AAAA): ", "O6/03/1994"),
                arguments("D.O.B. (DD/MM/YYYY) ", "14/06/199B"));
    }

    @ParameterizedTest
    @MethodSource("fields")
    void protectsOnlyTheDate(String label, String date) {
        for (var profile : DetectionProfile.values()) {
            var detector = profile.detector(ignored -> List.of());
            assertThat(detector.detect(label + date + ".")).as(profile.name())
                    .containsExactly(new Detector.Hit("DATE_OF_BIRTH", label.length(), label.length() + date.length()));
        }
    }

    @Test
    void keepsNeighboringLabelsAndValuesSeparate() {
        String label = "Nome completo: Eva Data de nascimento da paciente ............ ";
        String date = "0B/O5/1992";
        String text = label + date + "CEP: 00I12-34O";
        for (var profile : DetectionProfile.values()) {
            var detector = profile.detector(ignored -> List.of());
            assertThat(detector.detect(text)).as(profile.name()).containsExactly(
                    new Detector.Hit("PERSON", 15, 18),
                    new Detector.Hit("DATE_OF_BIRTH", label.length(), label.length() + date.length()),
                    new Detector.Hit("CEP", text.indexOf("00I12"), text.length()));
        }
    }

    @Test
    void keepsDateShapedMailboxesTypedAsEmail() {
        String label = "DOB of dependent ............. ";
        for (String email : List.of("1987-05-18+team@example.org", "14.03.198O [at] example [dot] org")) {
            for (var profile : DetectionProfile.values()) {
                var detector = profile.detector(ignored -> List.of());
                assertThat(detector.detect(label + email + ".")).as("%s %s", profile, email)
                        .containsExactly(new Detector.Hit("EMAIL", label.length(), label.length() + email.length()));
            }
        }
    }

    @Test
    void leavesUnrelatedDatesVisible() {
        var rules = DetectionProfile.PERFORMANCE.detector(null);
        for (String text : List.of("Admissão do paciente: 04/07/1986", "Nascimento do projeto: 9 de junho de 1976",
                "Data de nascimento da dependente pendente. Emissão: 03/09/2012",
                "Enrollment date of insured: 6 April 1982", "Birth date of the company: July 22, 1997",
                "DOB of dependent: missing. Verified on 11/03/2012",
                "Nascimento (dd/mm/aaaa) ............. Emissão: 20/12/2010",
                "Data de nascimento do paciente (revisão) 06/12/1980", "DOB (MM/DD/YYYY) ........",
                "Date of birth .............\n02/04/2025", "DOB of patient ........ 04/05/1999X",
                "Data de nascimento da segurada: OO/OO/OOII", "Date of b1rth of insured: O4/2B/198I_id",
                "DOB of patient: 1983-03-02_id", "Nascimento da paciente: 1992-08-05-ABC")) {
            assertThat(rules.detect(text)).as(text).isEmpty();
        }
    }
}
