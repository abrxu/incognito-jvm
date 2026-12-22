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
                arguments("Data de nascimento do dependente por extenso; ", "17 de março de 2009"),
                arguments("Nascimento da mãe: ", "3 de abril de 1972"),
                arguments("Data de nascimento do pai: ", "12/04/1989"),
                arguments("Data de nascimento da filha: ", "20.02.2019"),
                arguments("Birth date of the child: ", "December 1, 2018"),
                arguments("DOB of mother: ", "11/12/1982"),
                arguments("DOB of applicant; ", "08/0I/1986"),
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
    void keepsTheUnderlineOutsideAPrintedBirthDate() {
        for (String field : List.of("DOB:03/28/1984", "Nascimento:14/02/1990", "D.O.B.:O3/28/198I",
                "Data de nascimento:I4/02/199O")) {
            for (String suffix : List.of("_ Insurance card scanned", "__\tFicha impressa", "___", "_\nNext")) {
                var text = field + suffix;
                for (var profile : DetectionProfile.values()) {
                    var detector = profile.detector(ignored -> List.of());
                    assertThat(detector.detect(text)).as("%s %s", profile, text).containsExactly(
                            new Detector.Hit("DATE_OF_BIRTH", field.indexOf(':') + 1, field.length()));
                }
            }
        }
        var rules = DetectionProfile.PERFORMANCE.detector(null);
        for (String suffix : List.of("_id", "__id", "_12", "_.csv", "_campo")) {
            assertThat(rules.detect("DOB:03/28/1984" + suffix)).as(suffix).isEmpty();
            assertThat(rules.detect("Nascimento:I4/02/199O" + suffix)).as(suffix).isEmpty();
        }
    }

    @Test
    void anUnderlinedDateMustNotExposeTheSurnameNascimento() {
        for (String prefix : List.of("Surname: ", "Sobrenome: ")) {
            for (String separator : List.of(" ............ ", " ")) {
                String label = prefix + "Nascimento" + separator;
                String text = label + "01/01/1998_ ";
                for (var profile : DetectionProfile.values()) {
                    assertThat(profile.detector(ignored -> List.of()).detect(text)).as("%s %s", profile, text)
                            .containsExactly(new Detector.Hit("PERSON", prefix.length(), prefix.length() + 10),
                                    new Detector.Hit("DATE_OF_BIRTH", label.length(), label.length() + 10));
                }
            }
        }
    }

    @Test
    void keepsASurnameBeforeAnUnrelatedNumber() {
        String prefix = "Nome completo: ";
        for (String tail : List.of("300", "1ª via", "1.234,50", "212 912 3456", "OO/OO/OOOO", "03.12.2000kg",
                "O1.O2.OOOO", "01/01/1998_id", "OO/OO/OOOO 300", "OO/OO/OOOO, 300")) {
            String name = "Davi Nascimento";
            String text = prefix + name + " ............ " + tail;
            for (var profile : DetectionProfile.values()) {
                assertThat(profile.detector(ignored -> List.of()).detect(text)).as("%s %s", profile, tail)
                        .contains(new Detector.Hit("PERSON", prefix.length(), prefix.length() + name.length()));
            }
        }
    }

    @Test
    void separatesWordDatesFromThePreviousName() {
        String english = "Full Name: Eva Date of Birth of Applicant: ";
        String portuguese = "Nome completo: Eva Data de nascimento da paciente por extenso: ";
        for (var profile : DetectionProfile.values()) {
            var detector = profile.detector(ignored -> List.of());
            for (String label : List.of(english, portuguese, "Nome completo: Eva Data de nascimento em ")) {
                String text = label + (label.equals(english) ? "July 14, 1987" : "seis de abril de 1978");
                int name = label.indexOf("Eva");
                assertThat(detector.detect(text)).as("%s %s", profile, label).containsExactly(
                        new Detector.Hit("PERSON", name, name + 3),
                        new Detector.Hit("DATE_OF_BIRTH", label.length(), text.length()));
            }
        }
    }

    @Test
    void distinguishesQualifiedOcrLabelsFromBareSurnames() {
        for (String label : List.of("Nascimento do titular: ", "Nascimento da dependente ...... ",
                "Nascimento (DD/MM/AAAA) ")) {
            String prefix = "Nome completo: Ana " + label;
            String text = prefix + "O1/09/1985";
            for (var profile : DetectionProfile.values()) {
                assertThat(profile.detector(ignored -> List.of()).detect(text)).as(label).containsExactly(
                        new Detector.Hit("PERSON", 15, 18), new Detector.Hit("DATE_OF_BIRTH", prefix.length(), text.length()));
            }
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
    void protectsBirthBeforeAHyphenAndTheNextField() {
        for (String text : List.of("Born 24 June 1978-SSN: 000-54-1274", "DOB: 12/09/1978-CPF: 000.008.999-55",
                "DOB: I2/O9/1978-CPF: 000.008.999-55", "DOB: 12/09/1978-18:00",
                "DOB: 12/09/1978-Patient ID: unknown")) {
            int end = text.indexOf('-');
            for (var profile : DetectionProfile.values()) {
                var hits = profile.detector(ignored -> List.of()).detect(text);
                assertThat(hits).as("%s %s", profile, text).contains(new Detector.Hit("DATE_OF_BIRTH", 5, end));
                if (text.contains("-CPF")) {
                    assertThat(hits).contains(new Detector.Hit("CPF", end + 6, text.length()));
                } else if (text.contains("-SSN")) {
                    assertThat(hits).contains(new Detector.Hit("SSN", end + 6, text.length()));
                }
            }
        }
    }

    @Test
    void preservesExplicitCorrectionsAfterPunctuation() {
        for (String prefix : List.of("My date of birth is incorrect. Should read ", "DOB was wrong; should be ",
                "A data de nascimento foi copiada. Houve um erro. O correto é ",
                "The birth date was entered wrong. For Robin Vale it should read ",
                "My date of birth is incorrect. It  should read ",
                "My date of birth has an issue. It should be ",
                "My date of birth on the appointment form is wrong. It should be ",
                "Data de nascimento na ficha da consulta está errada. A correta é ",
                "Minha data de nascimento está errada. A  correta é ",
                "Minha data de nascimento está errada. Correta é ", "DOB recorded incorrectly. It should be ")) {
            String date = "02/01/1980";
            for (var profile : DetectionProfile.values()) {
                assertThat(profile.detector(ignored -> List.of()).detect(prefix + date + ".")).as(prefix)
                        .contains(new Detector.Hit("DATE_OF_BIRTH", prefix.length(), prefix.length() + date.length()));
            }
        }
    }

    @Test
    void doesNotTreatACorrectionToTheNextFieldAsABirthDate() {
        var rules = DetectionProfile.PERFORMANCE.detector(null);
        for (String text : List.of("D.O.B. of insured (MM/DD/YYYY): missing. Issue date should be 11/17/2022",
                "DOB: missing. Issue date is wrong. It should be 12/19/2025.",
                "DOB: unknown. Date of issue is wrong. It should be 12/19/2025.",
                "Data de nascimento: em branco. Emissão errada. A correta é 11/07/2021",
                "DOB missing, appointment was entered wrong. It should read 06/05/2021",
                "DOB missing. The appointment date is wrong. It should be 06/05/2021",
                "Nascimento em branco, data da consulta errada. A correta é 02/03/2024",
                "Nascimento do titular: em branco. A data de emissão correta é 02/03/2024",
                "DOB: not provided; appointment date corrected to July 15, 2024")) {
            assertThat(rules.detect(text)).as(text).isEmpty();
        }
    }

    @Test
    void leavesUnrelatedDatesVisible() {
        var rules = DetectionProfile.PERFORMANCE.detector(null);
        for (String text : List.of("Admissão do paciente: 04/07/1986", "Nascimento do projeto: 9 de junho de 1976",
                "Data de nascimento da dependente pendente. Emissão: 03/09/2012",
                "Enrollment date of insured: 6 April 1982", "Birth date of the company: July 22, 1997",
                "Data de nascimento do pai do projeto: 14/03/2010", "Birth date of the child company: 1998-06-30",
                "DOB of dependent: missing. Verified on 11/03/2012",
                "DOB of dependent; Issue date: 01/03/2005", "Born; 03/07/1987",
                "Nascimento (dd/mm/aaaa) ............. Emissão: 20/12/2010",
                "Data de nascimento do paciente (revisão) 06/12/1980", "DOB (MM/DD/YYYY) ........",
                "Date of birth .............\n02/04/2025", "DOB of patient ........ 04/05/1999X",
                "Data de nascimento da segurada: OO/OO/OOII", "Date of b1rth of insured: O4/2B/198I_id",
                "DOB of patient: 1983-03-02_id", "Nascimento da paciente: 1992-08-05-ABC")) {
            assertThat(rules.detect(text)).as(text).isEmpty();
        }
    }
}
