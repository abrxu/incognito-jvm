package incognito;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

class OcrMailboxTests {

    @ParameterizedTest
    @CsvSource({
            "'✉️ Dirección de correo electrónico: ', turno+altasG buzón test",
            "'Send it to ', maya li@office org",
            "'📄 Recibo para ', press+group(Hsender test",
            "'Solicitud de ', astro(Smail.test",
            "'Forwarded by ', dawn-39GTmailer org",
            "'Confirmação em ', call@site. org",
            "'Recibir en ', mira.stone+skyWmail org",
            "'📩 Entregar em ', ola+azulQ caixa. net",
            "'Email: ', maya. liWoffice. org",
            "'Código: ', flor(papel.org",
            "'Send to ', river. stone@site net",
            "'Retour ', archive+copyZTsender.org",
            "'📨 Confirmar por e-mail para ', vela.verdeQporto.org",
            "'E-mail a ', vela verdeGporto org",
            "'E-mail: ', vela37 porto net",
            "'Enviar para ', ficha-5Qarquivo.test",
            "'Confirmation sent to ', reply-7£office.test",
            "'Email address is ', river stone47@horizon org",
            "'Volunteer email: ', rowan_k7@lantern test",
            "'Reply to ', proof-42@records org",
            "'Send to ', report@site\u00a0IO",
            "'Correio eletrônico: ', recado+novocaixa．COM．BR",
            "'📄 Enviar para ', pasta+férias@navio com.br",
            "'Email address: ', records+copymailroom.org",
            "'Email address is ', records+copymailroom.org",
            "'Envio por e-mail para ', guia+reciboservico.net",
            "'Retorno pelo endereço eletrônico ', retorno+guiaexample.org",
            "'Correio eletronico: ', equipe_5oficina.com.br",
            "'✉️ E-mail: ', sócio+novo\u200bcaixa.org"
    })
    void protectsTheWholeObservationAndRestoresOnlyWithTheSamePermission(String prefix, String value) {
        String text = prefix + value + ".";
        for (var profile : DetectionProfile.values()) {
            var detector = profile.detector(ignored -> List.of());
            assertThat(detector.detect(text)).as("%s %s", profile, text).containsExactly(
                    new Detector.Hit("EMAIL", prefix.length(), prefix.length() + value.length()));
            try (var scope = new Scope()) {
                var result = scope.detectAndProtect(text, detector);
                assertThat(result.text()).isEqualTo(prefix + result.tokens().getFirst() + ".");
                assertThat(scope.restore(result.text(), scope.referencesFor("EMAIL", value))).isEqualTo(text);
                var unrelated = scope.referencesFor("EMAIL", "other@example.org");
                assertThatIllegalArgumentException().isThrownBy(() -> scope.restore(result.text(), unrelated));
            }
        }
    }

    @ParameterizedTest
    @CsvSource({
            "'Correo: ', luz.verdeQarchivo.es",
            "'✉️ Dirección de correo electrónico: ', turno+altasG buzón com.mx",
            "'Envíe a ', luz-roja£archivo.org",
            "'Buzón: ', puerta-7Garchivo test",
            "'Correo electrónico a ', luna.32archivo.net",
            "'Correo: ', equipo@escuela com.mx"
    })
    void addsSpanishCuesOnlyWhenEnabled(String prefix, String value) {
        String text = prefix + value + ", gracias.";
        var profile = DetectionProfile.PERFORMANCE.detector(null);
        assertThat(profile.detect(text)).isEmpty();
        assertThat(Detector.combine(profile, Detector.spanish()).detect(text)).containsExactly(
                new Detector.Hit("EMAIL", prefix.length(), prefix.length() + value.length()));
    }

    @ParameterizedTest
    @CsvSource({
            "'📬 Please send the draft to ', cover+art@office net, ' before noon.'",
            "'Mande o comprovante para ', vela verdeGporto org, ' antes da viagem.'",
            "'Escríbeme a ', carta-7(Farchivo.net, ' en la tarde.'",
            "'Se comparte la factura con ', archivo-azul£papel.test, '.'",
            "'Los informes van a ', susana_12Gescuela org, '.'",
            "'El correo de avisos debe llegar a ', luz.verde9Qpuerto.mx, '.'"
    })
    void stopsAtTheEndOfAMailboxInDeliveryInstructions(String prefix, String value, String suffix) {
        String text = prefix + value + suffix;
        var detector = Detector.combine(DetectionProfile.PERFORMANCE.detector(null), Detector.spanish());
        assertThat(detector.detect(text)).containsExactly(
                new Detector.Hit("EMAIL", prefix.length(), prefix.length() + value.length()));
    }

    @ParameterizedTest
    @CsvSource({
            "'Buzón compartido ', luna.florWempresa.test",
            "'Email shared ', team.mailWsender.test",
            "'E-mail compartilhado: ', folha.sulWcaixa.org",
            "'Buzón privado ', alba.surWcorreo.test",
            "'Correo personal: ', alba.surWcorreo.test",
            "'E-mail pessoal ', folha.sulWcaixa.org",
            "'Conta pessoal ', arquivoQempresa.org",
            "'Caixa de ', lia48Warquivo.org",
            "'Caixa  de ', rio8Gempresa.net",
            "'Conta de ', equipe.roxaQgrupo.net",
            "'Buzón de ', luz17Gescuela.es",
            "'Buzón de ', azuladoQempresa.net",
            "'Correo ', archivoQempresa.org",
            "'Caixa ', depositoQempresa.org",
            "'Conta: profissional ', julia.rioGempresa.com.br",
            "'Desde personal ', citaQoficina.es",
            "'Desde privado: ', luz.azulGempresa.es",
            "'Email address for ', jo@office.org",
            "'Email address for ', jo@office org",
            "'Send to shared ', user@office org",
            "'Enviar para particular ', cliente@office org",
            "'Email: work ', paper.northWoffice.org",
            "'Email: ', maya li@office org",
            "'Email: ', jo li@office org",
            "'Email: ', j. li@office org",
            "'Correo: ', sol pazWcorreo test"
    })
    void keepsQualifiersOutsideThePermissionWhileRetainingSplitLocalParts(String prefix, String value) {
        var detector = Detector.combine(DetectionProfile.PERFORMANCE.detector(null), Detector.spanish());
        String text = prefix + value + ".";
        try (var scope = new Scope()) {
            var result = scope.detectAndProtect(text, detector);
            assertThat(result.tokens()).hasSize(1);
            String token = result.tokens().getFirst();
            assertThat(result.text()).isEqualTo(prefix + token + ".");
            assertThat(scope.restore(token, scope.referencesFor("EMAIL", value))).isEqualTo(value);
            assertThatIllegalArgumentException().isThrownBy(
                    () -> scope.restore(token, scope.referencesFor("EMAIL", prefix + value)));
        }
    }

    @ParameterizedTest
    @CsvSource({
            "'📨 Pode mandar os recibos pra ', boletinsgoficina.org, ' ainda esta semana.'",
            "'Escrever para ', propostasQarquivo.com.br, ' com o pedido.'",
            "'Compartilhe o arquivo com ', nota+azulwcaixa.net, '.'",
            "'E-mail para receber os avisos: ', cadastro 09 oficina.test, '.'",
            "'Encaminhe uma cópia para ', jardim sulGTporto org, ' que eu verifico.'",
            "'Coloque ', aviso-azul(Gposto.net, ' em cópia.'",
            "'Resposta em ', retorno27Qarquivo.org, '.'",
            "'Acesso à conta ', azul.rioOempresa.test, '.'",
            "'Para receber, use a caixa ', mar.norte(Qporto.net, '.'",
            "'📎 ', equipe+azul(Imesa test, ' é o endereço cadastrado.'"
    })
    void recoversDeliveryAddressesWithoutExtendingTheRestorationPermission(String prefix, String value, String suffix) {
        assertScannedAddress(DetectionProfile.PERFORMANCE.detector(null), prefix, value, suffix);
    }

    @ParameterizedTest
    @CsvSource({
            "'✉️ Escribe a ', agendaQoficina.mx, ' e indica la fecha.'",
            "'Reenvía el formulario a ', patio Garchivo.org, '.'",
            "'Buzón de respuesta del equipo: ', turno_nuevooficina.es, '.'",
            "'Poner en copia a ', sala. surOoficina test, ' cuando termine.'",
            "'Mensaje dirigido a «', copia.7b:Qescuela.org, '» por correo.'",
            "'Lo recibe ', agenda-9G%empresa.net, ' hasta el viernes.'",
            "'Desde ', turno-surGlago.es, ' nos mandan el recibo.'",
            "'', boletinesWcentro.test, ' es la cuenta de la escuela.'",
            "'Te pido que reenvíes la copia a ', azul.rioQcorreo.red.es, '.'",
            "'Las notas se reciben en ', librosGtienda.escuela.org, ' hasta mañana.'",
            "'Debe remitirse a ', mesa-surGcontacto.grupo.org, '.'",
            "'Enviad la lista a ', actas17Gcolegio test, ' sin demora.'",
            "'El correo del grupo, ', pazGcorreo net, '.'",
            "'Desde ', luz rGarchivo test, '.'",
            "'El buzón de ', sol_norteempresa.net, ' está lleno.'"
    })
    void usesSpanishDeliveryEvidenceOnlyWhenEnabled(String prefix, String value, String suffix) {
        var profile = DetectionProfile.PERFORMANCE.detector(null);
        assertThat(profile.detect(prefix + value + suffix)).isEmpty();
        assertScannedAddress(Detector.combine(profile, Detector.spanish()), prefix, value, suffix);
    }

    private static void assertScannedAddress(Detector detector, String prefix, String value, String suffix) {
        String text = prefix + value + suffix;
        assertThat(detector.detect(text)).containsExactly(
                new Detector.Hit("EMAIL", prefix.length(), prefix.length() + value.length()));
        try (var scope = new Scope()) {
            var result = scope.detectAndProtect(text, detector);
            String token = result.tokens().getFirst();
            assertThat(result.text()).isEqualTo(prefix + token + suffix);
            assertThat(scope.restore(token, scope.referencesFor("EMAIL", value))).isEqualTo(value);
        }
    }

    @ParameterizedTest
    @CsvSource({
            "'📧 ', linha+festivalGarte.museu.org, ' por favor.'",
            "'Para os recibos ', nota_novaQcaixa.clube.net, '.'",
            "'📬 ', luz+feiragpostal.net, '.'",
            "'Contato ', aviso+turmagloja net, ' em cópia.'",
            "'Encaminhe o recibo para ', ana+viawenvios.equipe.net, '.'",
            "'Envia o arquivo pra ', solDcaixa org, ' antes da reunião.'",
            "'Manda o resumo pra ', luQposto. net, '.'",
            "'Escrever para ', jardimG sala.grupo.org, '.'",
            "'Escreva para ', avisosQrecepcao.centro.grupo.org, '.'",
            "'Resposta em ', recibos8Wcaixa.clube.net, '.'"
    })
    void recoversSubdomainsAndDisplacedDotsWhenTheMailboxHasStrongEvidence(
            String prefix, String value, String suffix) {
        assertScannedAddress(DetectionProfile.PERFORMANCE.detector(null), prefix, value, suffix);
    }

    @Test
    void aRecognizedDottedSuffixEndsATaggedAddressBeforeAnotherSuffixWord() {
        assertScannedAddress(DetectionProfile.PERFORMANCE.detector(null),
                "Email: ", "nota+novaGcontato.empresa.org", " test.");
    }

    @ParameterizedTest
    @CsvSource({
            "Envia o resumo pra arquivo.museu.org",
            "Envía a https://hojaQcorreo.red.org",
            "Escribir a equipo.local.guia.es",
            "Site: luzGguia.rede.org",
            "Site: vendas-2026Gportal.rede.net",
            "El correo del grupo, portalOnline.org",
            "Site: versão+guia.net",
            "Escreva para linkQarquivo.org/documento.pdf",
            "Site: acessoQempresa.local test",
            "Envia pra folhaQempresa.clube.rede.grupo.net",
            "Nota: luz+feiragpostal.net.pdf"
    })
    void leavesDottedHostsAndFilePathsOutsideMailboxPermissions(String text) {
        var detector = Detector.combine(DetectionProfile.PERFORMANCE.detector(null), Detector.spanish());
        assertThat(detector.detect(text)).isEmpty();
    }

    @Test
    void overlappingAccountAndTaggedMailboxRulesKeepTheSamePermission() {
        String prefix = "📨 Desde personal ";
        String value = "avisos+surQempresa.org";
        var profile = DetectionProfile.PERFORMANCE.detector(null);
        assertScannedAddress(profile, prefix, value, ".");
        assertScannedAddress(Detector.spanish(), prefix, value, ".");
        assertScannedAddress(Detector.combine(profile, Detector.spanish()), prefix, value, ".");
    }

    @ParameterizedTest
    @CsvSource({
            "Go to version2Guide.org",
            "Acesse o portal em sales2024Dashboard.com",
            "Navegue para loja2Online.com",
            "Ir pra loja2Online.com"
    })
    void leavesNumberedPublicHostsVisibleAfterAPreposition(String text) {
        var detector = Detector.combine(DetectionProfile.PERFORMANCE.detector(null), Detector.spanish());
        assertThat(detector.detect(text)).isEmpty();
    }

    @Test
    void deliveryWordsAloneCannotTurnLinksOrPublicHostsIntoAddresses() {
        var detector = Detector.combine(DetectionProfile.PERFORMANCE.detector(null), Detector.spanish());
        for (String text : List.of("Enviar para ajuda.oficina.org", "Escreva para helpCenter.org",
                "Escribe a biblioteca.local.es", "Reenvía a https://agendaQarchivo.org",
                "Escreva para arquivoQoficina.org/download", "Manda pra arquivoQoficina.org?ref=12",
                "E-mail para contato: portal-2025docs.org", "Enviar para manuais org",
                "Reenvía a ayuda(archivo.org)", "Poner en copia a portalOnline.org",
                "Site: portal2024Online.org", "Site: version2Guide.org", "Email: photography.org",
                "Enviar para stagingarea.org", "Escreva para photography.org", "Email site: helpCenter.org",
                "Site: retorno76Store.net", "Escreva para equipe (arquivo.org)", "Manda pra conta.org")) {
            assertThat(detector.detect(text)).as(text).isEmpty();
        }
    }

    @Test
    void keepsTheNeighborsOfScannedAndLiteralMailboxesIndependent() {
        var detector = Detector.combine(DetectionProfile.PERFORMANCE.detector(null), Detector.spanish());
        for (String prefix : List.of("Email (", "Correo: (")) {
            String first = "blue path@cedar test";
            String second = "file-8@cedar.test";
            String text = prefix + first + ") | Email: send " + second + " org.";
            try (var scope = new Scope()) {
                var result = scope.detectAndProtect(text, detector);
                assertThat(result.tokens()).hasSize(2);
                String one = result.tokens().getFirst();
                String two = result.tokens().getLast();
                assertThat(result.text()).isEqualTo(prefix + one + ") | Email: send " + two + " org.");
                assertThat(scope.restore(one, scope.referencesFor("EMAIL", first))).isEqualTo(first);
                assertThatIllegalArgumentException().isThrownBy(
                        () -> scope.restore(two, scope.referencesFor("EMAIL", first)));
            }
        }
    }

    @Test
    void neverMovesAPermissionAcrossAdjacentMailboxesOrAnOrdinaryLeadingWord() {
        var detector = Detector.combine(DetectionProfile.PERFORMANCE.detector(null), Detector.spanish());
        for (String prefix : List.of("Name ", "Email: Maya ", "Send it to maya ", "Correo: Luz ")) {
            String first = "john@valid.org";
            String second = "cloud+paper(YTsender test";
            String text = prefix + first + ". " + second + "!";
            try (var scope = new Scope()) {
                var result = scope.detectAndProtect(text, detector);
                assertThat(result.tokens()).as(text).hasSize(2);
                String one = result.tokens().getFirst();
                String two = result.tokens().getLast();
                assertThat(result.text()).isEqualTo(prefix + one + ". " + two + "!");
                assertThat(scope.restore(one, scope.referencesFor("EMAIL", first))).isEqualTo(first);
                assertThatIllegalArgumentException().isThrownBy(
                        () -> scope.restore(two, scope.referencesFor("EMAIL", first)));
            }
        }
    }

    @Test
    void leavesOuterParenthesesVisible() {
        String text = "(call@site. org)";
        assertThat(DetectionProfile.PERFORMANCE.detector(null).detect(text)).containsExactly(
                new Detector.Hit("EMAIL", 1, text.length() - 1));
    }

    @Test
    void leavesQuotesOutsideTheValue() {
        for (String value : List.of("team@host test", "equipe+fichacaixa.org")) {
            String text = "Email: '" + value + "'.";
            assertThat(DetectionProfile.PERFORMANCE.detector(null).detect(text)).containsExactly(
                    new Detector.Hit("EMAIL", 8, 8 + value.length()));
        }
    }

    @ParameterizedTest
    @CsvSource({"team+test@example.tech, test", "guia@navio.online, com", "proof@records.example, org"})
    void neverExtendsACompleteAddressJustBecauseTheNextWordLooksLikeASuffix(String value, String word) {
        String text = "Email: " + value + " " + word + ".";
        for (var profile : DetectionProfile.values()) {
            try (var scope = new Scope()) {
                var result = scope.detectAndProtect(text, profile.detector(ignored -> List.of()));
                assertThat(result.text()).isEqualTo("Email: " + result.tokens().getFirst() + " " + word + ".");
                assertThat(scope.restore(result.text(), scope.referencesFor("EMAIL", value))).isEqualTo(text);
            }
        }
    }

    @Test
    void keepsOrdinaryMailboxesSeparateFromLabelsAndPublicWords() {
        for (String suffix : List.of(" test.", " org.", " com.", " com prazo hoje.", " e versão 2.")) {
            String text = "📄 Email: team+test@example.org" + suffix;
            for (var profile : DetectionProfile.values()) {
                var detector = profile.detector(ignored -> List.of());
                assertThat(detector.detect(text)).as("%s %s", profile, text).containsExactly(
                        new Detector.Hit("EMAIL", text.indexOf("team"), text.length() - suffix.length()));
            }
        }
    }

    @Test
    void qualifiersDoNotTurnPublicDomainsIntoPersonalAddresses() {
        var detector = Detector.combine(DetectionProfile.PERFORMANCE.detector(null), Detector.spanish());
        for (String line : List.of("Email: work helpCenter.org", "Buzón compartido equipoWarchivo.test",
                "E-mail pessoal portalOnline.org", "Send to shared helpCenter.org", "Email address for helpCenter.org")) {
            assertThat(detector.detect(line)).as(line).isEmpty();
        }
    }

    @Test
    void ignoresAmbiguousHostsFilenamesCommandsAndIncompleteValues() {
        for (String text : List.of(
                "Email: portal-2025docs.org", "Email: version-2beta.org",
                "Version-2Beta.org", "office-22Store.net", "price 45@23. org", "12 @ 2. test",
                "Email: help(Guide.org)", "Correo: consulta(ayuda.org)", "help(Guide.org)", "print(archive.test)", "cmd --email=dog+catWsite.org",
                "https://example.org/view?q=dog+catWsite.org", "File: box+cardWmail org.pdf",
                "email: guide@office. test-run", "helpCenter org", "portal-11Admin.org",
                "Email: helpCenter.org", "Email: portal2025docs.org", "Email: north-East.org",
                "Correo: biblioteca.central.es", "Buzón: archivos.doc", "Correo: el portal.es",
                "Email: old.service.org (archive.org)", "El enlace se comparte con archivos.es",
                "Email: 5.00 £total.org", "Email: route12 docs.org", "Email: public.news.org", "Send to user.test",
                "E-mail: teste 42 com", "Email: please visit.org", "E-mail: site-42.net",
                "Email: dev-4Qsite.test/path", "Email: report-7£office.test.md", "E-mail: a£b",
                "Email: blue path@cedar test cases", "Email: dev-4Qsite\norg",
                "Site: work.teamQhelp.org", "cmd --email=work.teamQhelp.org", "Email: price £32.00",
                "E-mail: example.org", "E-mail: https://equipe_5.example.org", "Site: arquivo+inbox.org",
                "E-mail: public_guide.org?view=all", "https://user@host test.", "ssh build@staging test",
                "https://files.test/?email=public_guide.org", "https://files.test/path/email=public_guide.org",
                "https://files.test/?contact-email=public_guide.org", "cmd --email=public_docs.org",
                "E-mail: user@host test.md", "Email: https://user@host test.",
                "E-mail: mail.service.org", "Email address: public_guide.pdf", "E-mail: list+files.org/index",
                "E-mail: equipe+nome", "Lista: equipe_5oficina.com.br", "anexe a+ficha.org",
                "Ask @team test.", "Use o@terminal com cuidado.", "help@desk today.", "guide@portal org.pdf",
                "File: pin@stage test-25", "E-mail: help+docs.org.zip", "org @ caixa test")) {
            for (var profile : DetectionProfile.values()) {
                var detector = Detector.combine(profile.detector(ignored -> List.of()), Detector.spanish());
                assertThat(detector.detect(text)).as("%s %s", profile, text).isEmpty();
            }
        }
    }
}
