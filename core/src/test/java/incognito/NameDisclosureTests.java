package incognito;

import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

class NameDisclosureTests {

    private final Detector rules = DetectionProfile.PERFORMANCE.detector(null);

    @Test
    void protectsSelfIntroductionsAndExplicitPersonalNameFields() {
        assertPerson("👤 Meu nome é ", "Eli\u0301sa dos Reis", " e tenho uma dúvida.");
        assertPerson("Me chamo ", "Bento D'Ávila", ", bom dia.");
        assertPerson("My name is ", "Zoë van der Arden", " and I need a receipt.");
        assertPerson("Full name: ", "Liam J. O’Reilly", " on my ticket.");
        assertPerson("Nome do cliente: ", "Iara Mota", " CPF: 000.000.000-00.");
        assertPerson("Nome completo = ", "JOA\u0303O DA LUZ", " na ficha.");
        assertPerson("Chamo-me ", "A. d’Ávila", ".");
        assertPerson("My full name is ", "Clare de la Croix", ".");
        assertPerson("{\"nomeCompleto\":\"", "Noé Fer\u200breira", "\"}");
        assertPerson("{\"first_name\":\"", "Uma", "\"}");
        assertPerson("Patient name: ", "Ada-Lou Fraser", ", next in line.");
    }

    @Test
    void recognizesDeclarationCuesAfterUnicodeNormalization() {
        assertDeclaration("ＭＥ ＣＨＡＭＯ ", "ÉVA LUZ", ".");
        assertDeclaration("Meu n\u200bome é ", "NOA LIMA", ".");
        assertDeclaration("ＦＵＬＬ ＮＡＭＥ: ", "MARA WEST", ".");
        assertDeclaration("ＳＯＢＲＥＮＯＭＥ: ", "MÉDICI", ".");
    }

    @Test
    void preservesTitleCaseLabelsAndSeparatesAdjacentFieldsInAllProfiles() {
        for (var profile : DetectionProfile.values()) {
            var detector = profile.detector(ignored -> List.of());
            assertThat(detector.detect("First Name: Dana Last Name: Zane")).as(profile.name())
                    .containsExactly(new Detector.Hit("PERSON", 12, 16), new Detector.Hit("PERSON", 28, 32));
            assertThat(detector.detect("Nome Completo: Lia Viana")).as(profile.name())
                    .containsExactly(new Detector.Hit("PERSON", 15, 24));
            assertThat(detector.detect("First Name: Last Name: First Name: Last Name:")).as(profile.name()).isEmpty();
        }
    }

    @Test
    void keepsContactAndBirthLabelsVisibleWhenFormsLoseLineBreaks() {
        assertForm("Full Name: ", "Dana", " Email Address: ", "user@example.org", "EMAIL");
        assertForm("First Name: ", "Dana", " Date of Birth: ", "1999-01-01", "DATE_OF_BIRTH");
        assertForm("First Name: ", "Dana", " Date Of Birth: ", "1999-01-01", "DATE_OF_BIRTH");
        assertForm("Full Name: ", "Dana", " Mailing Address: ", "68 Maple Street", "ADDRESS");
        assertForm("Nome Completo: ", "Ana", " Data de Nascimento: ", "01/01/1999", "DATE_OF_BIRTH");
        assertForm("Nome Do Titular: ", "Ana", " Data De Nascimento: ", "01/01/1999", "DATE_OF_BIRTH");
        assertForm("Full Name: ", "Dana", " Phone Number: ", "312-555-0188", "PHONE");
        assertForm("Full Name: ", "Dana", " Phone No.: ", "312-555-O188", "PHONE");
        assertForm("Full Name: ", "Dana", " Phone No. ", "(2O2) 555-O118", "PHONE");
        assertForm("Full Name: ", "Dana", " Date of B1rth: ", "O1/1O/1999", "DATE_OF_BIRTH");
        assertForm("Full Name: ", "Dana", " Date of Birth (MM/DD/YYYY): ", "O1/1O/1999", "DATE_OF_BIRTH");
        assertForm("Full Name: ", "Dana", " Soc. Sec. No.: ", "9O1-O1-23l4", "SSN");
        assertForm("Full Name: ", "Dana", " Phone No. ", "O12-555-O118", "PHONE");
        assertDeclaration("Full Name: ", "Dana", " Product Name: ECHO");
        assertDeclaration("First Name: ", "Dana", " Company Name: TIDAL LLC");
    }

    @Test
    void keepsLabelsBeforeScannedValuesWithNoDigitsInTheFirstGroup() {
        assertForm("Full Name: ", "Dana", " Soc. Sec. No.: ", "OOO-l2-3O45", "SSN");
        assertForm("Full Name: ", "Dana", " Phone No.: ", "(OO) 9 5555-O1 12", "PHONE");
        assertForm("Nome Completo: ", "Lia", " Tel. ", "(OO) 5555-O1 12", "PHONE");
        assertForm("Full Name: ", "Dana", " Date of Birth (MM/DD/YYYY): ", "O I/1l/1985", "DATE_OF_BIRTH");
        assertDeclaration("Full Name: ", "Dana Ph Li", " arrived.");
    }

    @Test
    void keepsLabelsVisibleBeforeNumericMailboxes() {
        assertForm("Full Name: ", "Dana", " Phone No.: ", "555-O112@example.org", "EMAIL");
        assertForm("Full Name: ", "Dana", " Soc. Sec. No.: ", "OOO-l2-3O45@example.org", "EMAIL");
    }

    @Test
    void keepsNamesSeparateFromAdjacentMailboxesStartingWithTheSameName() {
        assertForm("Nome completo: ", "ANA COSTA", " ", "ANA.COSTA@example.org", "EMAIL");
        assertForm("Full Name: ", "Dana Zane", " ", "DANA+test@example.org", "EMAIL");
        assertForm("Full Name: ", "Dana Zane", " ", "Dana.Zane@example.org", "EMAIL");
        assertForm("Nome completo: ", "ANA COSTA", " ", "ANA.COSTA [at] example [dot] org", "EMAIL");
        assertForm("Full Name: ", "Dana Zane", " ", "Dana.Zane (at) example (dot) org", "EMAIL");
        assertForm("📋 Nome completo: ", "ANA COSTA", "\u00a0", "ANA.COSTA [arroba] example [ponto] org", "EMAIL");
    }

    @Test
    void restoresDeclarationsBetweenAndAfterMultipleMailboxes() {
        String text = "📋 help@example.org / Full Name: Lia Cruz Lia.Cruz [at] example [dot] net / Nome completo: Rita Luz";
        for (var profile : DetectionProfile.values()) {
            try (var scope = new Scope()) {
                var message = scope.detectAndProtect(text, profile.detector(ignored -> List.of()));
                var tokens = message.tokens();
                assertThat(tokens).as(profile.name()).hasSize(4);
                assertThat(message.text()).isEqualTo("📋 " + tokens.get(0) + " / Full Name: " + tokens.get(1)
                        + " " + tokens.get(2) + " / Nome completo: " + tokens.get(3));
                assertThat(scope.restore(message.text(), Set.copyOf(tokens))).isEqualTo(text);
            }
        }
    }

    @Test
    void aLaterOcrMailboxKeepsAnEarlierNameAndDictatedMailboxSeparate() {
        assertMailboxes("Full Name: ", "Dana Zane", "Dana.Zane (at) example (dot) org",
                " / Email: ", "records+copymailroom.org");
        assertMailboxes("📋 Nome completo: ", "ANA COSTA", "ANA.COSTA [at] example [dot] org",
                " | E-mail: ", "vela37 porto net");
    }

    private static void assertMailboxes(String prefix, String name, String first, String separator, String second) {
        String text = prefix + name + " " + first + separator + second;
        for (var profile : DetectionProfile.values()) {
            try (var scope = new Scope()) {
                var message = scope.detectAndProtect(text, profile.detector(ignored -> List.of()));
                var tokens = message.tokens();
                assertThat(tokens).as(profile.name()).hasSize(3);
                assertThat(message.tokensOfType("PERSON")).containsExactly(tokens.getFirst());
                assertThat(message.tokensOfType("EMAIL")).containsExactlyInAnyOrder(tokens.get(1), tokens.get(2));
                assertThat(message.text()).isEqualTo(prefix + tokens.getFirst() + " " + tokens.get(1)
                        + separator + tokens.get(2));
                assertThat(scope.restore(tokens.getFirst(), Set.of(tokens.getFirst()))).isEqualTo(name);
                assertThatIllegalArgumentException().isThrownBy(() ->
                        scope.restore(message.text(), message.tokensOfType("EMAIL")));
                assertThat(scope.restore(message.text(), Set.copyOf(tokens))).isEqualTo(text);
                var control = scope.detectAndProtect(prefix + first + separator + second,
                        profile.detector(ignored -> List.of()));
                assertThat(control.tokensOfType("PERSON")).isEmpty();
                assertThat(control.tokensOfType("EMAIL")).hasSize(2);
            }
        }
    }

    @Test
    void coversCapitalizedNamesInPersonalDeclarationsAndCorrections() {
        assertDeclaration("🛂 My legal name is ", "FAE O'REILLY", ", thank you.");
        assertDeclaration("Me chamo ", "LÍVIA DOS ANJOS", " e vim buscar a ficha.");
        assertDeclaration("Meu nome completo é ", "MAI\u0301RA LUZ", ".");
        assertDeclaration("Meu nome social é ", "NOA S MIRANDA", ".");
        assertDeclaration("Surname: ", "O’REILLY", ".");
        assertDeclaration("Sobrenome: ", "COSTA", ".");
        assertDeclaration("The passenger’s name is ", "MIRA VAN DER LEE", ", thanks.");
        assertDeclaration("O nome da beneficiária é ", "ELZA FERRAZ", ".");
        assertDeclaration("My name in the patient record should read “", "ZARA J. FINCH", "”.");
        assertDeclaration("The name on my membership card must be ", "OLIVIA-MAE YOUNG", ".");
        assertDeclaration("O nome na ficha de inscrição deve constar como ", "ÍRIS D’ÁVILA", ".");
        assertDeclaration("O nome na etiqueta de envio deve ser ", "ANA SOARES", ".");
        assertDeclaration("Meu nome no contrato deve ser ", "ANA LUZ", ".");
        assertDeclaration("My name on the invoice should read ", "FAE FINCH", ".");
        assertDeclaration("The name on my credit card should read ", "JANE DOE", ".");
        assertDeclaration("The name on my ID card must be ", "MARA WEST", ".");
    }

    private static void assertDeclaration(String before, String value, String after) {
        String text = before + value + after;
        for (var profile : DetectionProfile.values()) {
            assertThat(profile.detector(ignored -> List.of()).detect(text)).as("%s %s", profile, text)
                    .containsExactly(new Detector.Hit("PERSON", before.length(), before.length() + value.length()));
        }
    }

    @Test
    void keepsCorporateLabelsInstructionsAndAlphanumericReferencesVisible() {
        for (var text : List.of("The company name on my badge should read PUBLIC SERVICE.",
                "Product name: ECHO SIX.", "O nome da empresa é CLARO NORTE.",
                "The product’s full name is ECHO SIX.", "The company's legal name is ECHO.",
                "The name on the invoice should read CABIN RENTAL.",
                "O nome no contrato deve ser PLANO AZUL.",
                "The company name on my credit card should read BLUE SEA.",
                "The name on the product label should read BLUE RIVER.",
                "O nome na etiqueta de produto deve ser RIO AZUL.",
                "Product legal name: WINTER FESTIVAL.", "Surname: Unknown.",
                "The name on the badge should read TIDAL SHIPPING LLC.",
                "O nome no cadastro deve ser MONTANHA LTDA.",
                "O nome no cadastro deve ser MONTANHA S.A.",
                "The name on the form must be OCEAN VIEW, INC.",
                "The name on the badge should be PRINTED IN CAPITAL LETTERS.",
                "The name on the form should read DO NOT PRINT.",
                "O nome na ficha deve ser PREENCHIDO EM LETRA DE FORMA.",
                "Full name: LEAVE BLANK.", "Nome completo: NÃO PREENCHER.",
                "Full name: ENTER YOUR NAME.", "Nome do titular: DIGITE AQUI.",
                "The name on my card is correct. The message should read HELLO WORLD.",
                "O nome no cadastro foi corrigido. O status deve ser APROVADO.",
                "Full name: QR-1234.", "Nome completo: SIG-7Z.", "The name on my badge is CODE-4.")) {
            for (var profile : DetectionProfile.values()) {
                assertThat(profile.detector(ignored -> List.of()).detect(text)).as("%s %s", profile, text).isEmpty();
            }
        }
    }

    private static void assertForm(String before, String name, String between, String value, String type) {
        String text = before + name + between + value;
        for (var profile : DetectionProfile.values()) {
            assertThat(profile.detector(ignored -> List.of()).detect(text)).as("%s %s", profile, text)
                    .containsExactly(new Detector.Hit("PERSON", before.length(), before.length() + name.length()),
                            new Detector.Hit(type, text.length() - value.length(), text.length()));
        }
    }

    @Test
    void leavesInstructionsPlaceholdersAndUnrelatedNameFieldsVisible() {
        for (var text : List.of("Product name: Blue River.", "My user name is Sky.", "O nome da empresa é Rio Azul.",
                "O nome completo do produto é Lua Cheia.", "Nome completo: Não informado.", "Full name: Not provided.",
                "First name field is required.", "Meu nome é o mesmo do cadastro.", "Nome do cliente: Em branco.",
                "Nome completo: CADASTRO PENDENTE.", "Full name: TBD.")) {
            assertThat(rules.detect(text)).as(text).isEmpty();
        }
        var email = "Full name: Arden@example.org";
        assertThat(rules.detect(email)).containsExactly(new Detector.Hit("EMAIL", 11, email.length()));
    }

    @Test
    void coversUnfamiliarSurnamesWithSpeechOrTranscriptionCues() {
        assertPerson("The surname entered as ", "L a n c h", ", please.");
        assertPerson("Surname pronounced over a crackly radio as ", "F l i n t e l l", ".");
        assertPerson("Last name: ", "V e r s a n", " on the form.");
        assertPerson("No cadastro o sobrenome é ", "B a r t e l i", ".");
        assertPerson("Sobrenome soletrado como ", "S I L V A N E L L I", " na chamada.");
        assertPerson("Nome: ", "S A R A H E L L E", " e outra pessoa.");
    }

    @Test
    void preservesAccentedInitialsAndMasksNamesLongerThanADictionaryPrefix() {
        assertPerson("Nome: ", "É R I C A", " na lista.");
        assertPerson("O sobrenome é ", "É V O R A", ".");
        assertPerson("O sobrenome é ", "T e i x e i r i n h a", " na certidão.");
        assertPerson("Sobrenome: ", "O’ C o n n e l l", " no passaporte.");
        assertPerson("First name: ", "A m a n d i n e", ".");
    }

    @Test
    void shieldsLabeledSurnamesEvenWhenTheyAreAlsoOrdinaryWords() {
        assertPerson("", "Luz", " é o sobrenome?");
        assertPerson("Was ", "Dune", " the surname?");
        assertPerson("The family name is ", "Vale", ".");
    }

    @Test
    void coversHyphenatedNamesAndTheirSurroundingFamilyNames() {
        assertPerson("Estou ajudando ", "João-Pedro Farias", " no portal.");
        assertPerson("Envie para ", "Ana‑Luísa Rebelo", " hoje.");
        assertPerson("📎 ", "Mary‐Jane Porter", " called.");
        assertPerson("Referência ", "João−Pedro", ".");
    }

    @Test
    void recognizesIdentityContextsOnBothSidesOfPortugueseNames() {
        assertPerson("A conta 00004228 é da ", "Conceição", ", certo?");
        assertPerson("O número 00000007400 é da ", "Soraia", ".");
        assertPerson("A ficha associa ", "Clara Monteiro", " ao CNPJ.");
        assertPerson("O sistema vinculou ", "Jacira Vasques", " ao CPF já informado.");
    }

    @Test
    void protectsInvertedNamesWhenBothFieldLabelsAreExplicit() {
        assertPerson("Do check-in ficou assim: surname, given names = ", "Ferralume, Tomás", " / passaporte nº 12.");
        assertPerson("Sobrenome, nome: ", "Nunes, Joana Paula", " ao embarcar.");
        assertPerson("Sobrenome, nome: ", "Dias, Joana", " CPF: 00000000000");
        assertPerson("📋 Family name, first name: ", "O’Neill, Ava-Marie", "; gate 5.");
        assertPerson("SOBRENOME,NOMES=", "DA COSTA,JOÃO LUIZ", ".");
        assertPerson("Last name, given name: ", "Pereira da Luz, Noé", " on the manifest.");
    }

    @Test
    void includesHyphenatedParticlesInNamesTranscribedOverSeveralWords() {
        assertPerson("Ao conferir a ficha de papel vi que o nome anotado foi ",
                "D-a-n-i-l-o H-e-l-i-o d-a C-o-s-t-a B-r-a-v-a", "; mandaram soletrar com traços.");
        assertPerson("📋 O nome completo registrado era ", "L-í-v-i-a d-o-s A-r-c-o-s", " e voltou no formulário.");
        assertPerson("O sobrenome informado foi ", "R-o-q-u-e B-e-l-o", ", no segundo campo.");
        assertThat(rules.detect("O código anotado foi F-O-R-M A-Z-U-L, protocolo P-D-F.")).isEmpty();
    }

    @Test
    void includesSplitMailboxAfterAnExplicitCueWithoutSwallowingTheInstruction() {
        assertEmail("Para gerar o comprovante sem papel, use ", "silvar entrega arroba example ponto org",
                " como endereço eletrônico.");
        assertEmail("E-mail: ", "anabela suporte arroba example ponto net", " para o recibo.");
        assertEmail("Para gerar o comprovante sem papel, use ", "caixa arroba example ponto org",
                " como endereço eletrônico.");
        assertEmail("O e-mail para ", "recepcao arroba example ponto org", " vai direto para a equipe.");
        assertEmail("Utilize agora ", "central arroba example ponto org", " para cobranças.");
        assertEmail("Use o e-mail ", "atendimento arroba example ponto org", " para ajuda.");
        assertEmail("Para reclamações use ", "relato@example.org", " enquanto durar a campanha.");
        assertEmail("A equipe confirmou ", "oficina arroba example ponto org", " como contato.");
    }

    private void assertEmail(String before, String value, String after) {
        var text = before + value + after;
        assertThat(rules.detect(text)).as(text).containsExactly(
                new Detector.Hit("EMAIL", before.length(), before.length() + value.length()));
    }

    @Test
    void ordinaryListsAndUnrelatedFormFieldsDoNotImplyInvertedNames() {
        for (String text : List.of("Roteiro: Norte, Sul e Oeste.", "Categoria, produto: Flores, Margarida Azul.",
                "Surname, given names must be printed in uppercase.", "Surname, country: Brazil, Mexico.",
                "No formulário estão os campos Sobrenome, nome: preencha os dois.")) {
            assertThat(rules.detect(text)).as(text).isEmpty();
        }
    }

    @Test
    void leavesIncidentalTermsAndNonPersonalLetterSequencesAlone() {
        for (String text : List.of("A luz caiu.", "Keep the light on.", "A luz vem da Cidade Alta.",
                "Surname is unknown. The code is A B C D.", "Sobrenome em branco, setor V E R S A N.",
                "This check is for the surname field, catalog entry F L I N T.", "The label reads Round-Trip.",
                "The surname is missing.", "O nome do produto é Azul.", "Rota Norte-Sul parada.")) {
            assertThat(rules.detect(text)).as(text).isEmpty();
        }
    }

    private void assertPerson(String before, String value, String after) {
        String text = before + value + after;
        var hits = rules.detect(text);
        assertThat(hits).as(text).contains(new Detector.Hit("PERSON", before.length(), before.length() + value.length()));
        try (var scope = new Scope()) {
            var result = scope.detectAndProtect(text, rules);
            assertThat(result.text()).doesNotContain(value);
            assertThat(scope.restore(result.text(), Set.copyOf(result.tokens()))).isEqualTo(text);
        }
    }
}
