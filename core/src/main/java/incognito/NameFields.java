package incognito;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import incognito.Detector.Hit;

/** Person declarations in prose and forms. All offsets refer to the supplied detection view. */
final class NameFields {
    private static final String SPACE = "\\h{0,8}+";
    private static final String GAP = "\\h{1,4}+";
    private static final String JOIN = "(?:[-_]|" + GAP + ")?";
    private static final String WORD = "[\\p{L}\\p{M}\\p{N}]";
    static final String NAME_PART = "\\p{Lu}\\p{M}{0,3}(?:[-'’]?\\p{IsLatin}\\p{M}{0,3}){1,47}+";
    private static final String PARTICLE = "(?:(?iu:d[aeo]s?|de\\h{1,4}l[ao]s?|van(?:\\h{1,4}de[rn])?|von)\\h{1,4})?";
    private static final String FAMILY_PART = PARTICLE + NAME_PART;
    static final String FAMILY_NAME = "(?:sobrenome|surname|(?:last|family)\\h{1,4}name)";

    private static final String PT_ROLE = "(?:paciente|cliente|titular|benefici[áa]ri[oa]|passageir[oa]|destinat[áa]ri[oa])";
    private static final String EN_ROLE = "(?:patient|customer|passenger|recipient|beneficiary|applicant|cardholder)";
    private static final String NAME_FIELD = "(?:sobrenome|surname|nome" + JOIN
            + "(?:completo|civil|social|(?:d[ao]" + JOIN + ")?" + PT_ROLE + ")"
            + "|(?:first|given|middle|full|last|family|legal|preferred|" + EN_ROLE + "(?:['’]s)?)" + JOIN + "name)";
    private static final String OTHER_NAME_FIELD = "(?:(?:product|company|business)(?:['’]s)?" + GAP
            + "(?:(?:legal|full)" + GAP + ")?name|nome" + GAP + "d[ao]" + GAP + "(?:produto|empresa))";
    private static final String LABEL_END = "\\b[\"']?" + SPACE + "[:=>]";
    // Adjacent form labels delimit a name even when a copied form loses its line breaks.
    private static final String FIELD_LABEL = "(?iu:" + OcrFieldDetector.NEXT_FIELD
            + "|(?:" + NAME_FIELD + "|" + OTHER_NAME_FIELD
            + "|(?:(?:e[- ]?)?mail|mailing|postal|home|billing|shipping|street|delivery)" + GAP + "address"
            + "|(?:phone|mobile|telephone|contact)" + GAP + "number"
            + "|time" + GAP + "zone|fuso" + GAP + "hor[áa]rio"
            + "|date\\h{1,4}of\\h{1,4}b[i1]rth|b[i1]rth\\h{1,4}date|data\\h{1,4}de\\h{1,4}nascimento"
            + "|n[úu]mero\\h{1,4}de\\h{1,4}(?:telefone|contato)|endere[çc]o\\h{1,4}de\\h{1,4}e[- ]?mail)" + LABEL_END + ")";

    // Require a personal field or the name on a record. "Company name" and "product name" are different cues.
    private static final String EN_RECORD = "(?:the|my|your|their|his|her)" + GAP + "name" + GAP + "(?:on|in)" + GAP
            + "(?:(?:the|my|your|their|his|her|this|an?)" + GAP + ")?"
            + "(?:(?:(?:patient|medical|employee)" + GAP + ")?(?:record|file|form)"
            + "|(?:(?:membership|identity|employee|visitor)" + GAP + ")?(?:card|badge)"
            + "|(?:credit|debit|id)" + GAP + "card"
            + "|(?:shipping|mailing|delivery|address)" + GAP + "label|passport|ticket|certificate)";
    private static final String PT_RECORD = "(?:o|meu|seu)" + GAP + "nome" + GAP + "n[ao]" + GAP
            + "(?:(?:ficha|cadastro|registro|formul[áa]rio|documento|cart[ãa]o|bilhete|reserva)"
            + "(?:" + GAP + "de" + GAP + "(?:inscri[çc][ãa]o|identifica[çc][ãa]o|embarque))?"
            + "|etiqueta" + GAP + "de" + GAP + "(?:entrega|envio|remessa))";
    // On contracts and invoices, require a personal possessive on the name itself.
    private static final String EN_OWNER = "(?:my|your|his|her|their)" + GAP + "name"
            + "(?:" + GAP + "(?:on|in)" + GAP + "the" + GAP + "(?:invoice|contract))?";
    private static final String PT_OWNER = "(?:meu|seu)" + GAP + "nome"
            + "(?:" + GAP + "(?:no" + GAP + "contrato|na" + GAP + "fatura))?";
    private static final String INTRODUCTION = "(?:me\\h{1,4}chamo|chamo-me|meu\\h{1,4}nome\\h{1,4}[eé]"
            + "|my\\h{1,4}name\\h{1,4}is|" + NAME_FIELD + GAP + "(?:is|é))";
    private static final String CORRECTION = "(?:(?:" + NAME_FIELD + "|" + EN_OWNER + "|" + EN_RECORD + ")"
            + GAP + "(?:should|must)" + GAP + "(?:read|be|say)"
            + "|(?:" + NAME_FIELD + "|" + PT_OWNER + "|" + PT_RECORD + ")"
            + GAP + "(?:deve|deveria)" + GAP + "(?:ser|constar" + GAP + "como))";
    private static final String NOT_A_NAME = "(?:unknown|missing|pending|tbd|null|not\\h{1,4}(?:provided|available)"
            + "|em\\h{1,4}branco|cadastro\\h{1,4}pendente|n[ãa]o\\h{1,4}(?:informad[oa]|preencher|imprimir)"
            + "|leave\\h{1,4}blank|do\\h{1,4}not|please|enter|print|printed|typed|preenchid[oa]|impress[oa]|digite|preencha)";
    private static final Pattern FORM_TEXT = Pattern.compile(FIELD_LABEL + "|(?iu:" + NOT_A_NAME + "\\b)");
    private static final String NEXT_FIELD = "(?!" + FIELD_LABEL + ")";
    private static final String FIELD_PART = NEXT_FIELD + "(?!(?:CPF|CNPJ|CNH|RG|SSN|CEP|DOB)\\b)"
            + "(?:\\p{Lu}\\.?\\h{1,4}){0,2}(?:d['’])?" + NAME_PART
            + "(?!" + WORD + "|[@_]|[-./]\\p{N}|" + SPACE + "[:=])";
    // Every declaration and inverted label contains one of these substrings, including surname and sobrenome.
    // Extend this check when adding a new family of cues. Match the same normalized, case-insensitive view.
    private static final Pattern DECLARATION_CUE = Pattern.compile("(?iu)n[ao]me|chamo");
    private static final Pattern DECLARATION = Pattern.compile(
            "(?iu:\\b" + OTHER_NAME_FIELD + "\\b)|(?iu:\\b(?:(?:" + INTRODUCTION + "|" + CORRECTION + ")(?:" + GAP + "|:" + SPACE + ")"
                    + "|" + NAME_FIELD + LABEL_END + SPACE + ")[\"'“‘]?(?!" + NOT_A_NAME + "\\b))"
                    + "(" + FIELD_PART + "(?:" + GAP + PARTICLE + FIELD_PART + "){0,5})");
    private static final String COMPANY = "(?:ltda|llc|ltd|inc|corp|corporation|limited)";
    private static final Pattern COMPANY_END = Pattern.compile("(?iu)\\b" + COMPANY + "$");
    private static final Pattern COMPANY_SUFFIX = Pattern.compile("(?:,?" + GAP + "S[./]A|," + GAP
            + "(?=\\p{Lu})(?iu:" + COMPANY + "))\\b");
    private static final Pattern INVERTED_NAME = Pattern.compile("(?iu:\\b" + FAMILY_NAME + SPACE + "," + SPACE
            + "(?:nomes?|(?:given|first)\\h{1,4}names?))" + SPACE + "[:=]" + SPACE
            + "(" + FAMILY_PART + "(?:\\h{1,4}" + FAMILY_PART + "){0,3}" + SPACE + "," + SPACE
            + NAME_PART + "(?:\\h{1,4}" + NAME_PART + "(?!" + SPACE + "[:=])){0,3})(?!" + WORD + ")");

    // Consume entire labels so STRICT cannot restart at "Of Birth" in "Date Of Birth:".
    private static final String NAME_WORD = "(?=\\p{Lu})" + NEXT_FIELD + "\\p{Lu}[\\p{Ll}\\p{M}]{1,48}";
    private static final Pattern BROAD = Pattern.compile("(?<![\\p{L}\\p{M}])(?:" + FIELD_LABEL
            + "|((?!(?:Text|Call|Email|Contact|Put|For|Leave)(?:\\h{1,4}" + NAME_WORD + "){2}(?![\\p{L}\\p{M}]))"
            + NAME_WORD + "(?:[ \\t]+(?:(?:d[aeo]s?|e)[ \\t]+)?" + NAME_WORD + "){1,6}(?![\\p{L}\\p{M}])))");

    private NameFields() {}

    static boolean isFormText(String text, int start) {
        return FORM_TEXT.matcher(text).region(start, text.length()).lookingAt();
    }

    static void collect(String text, List<Hit> known, List<Hit> names) {
        if (!DECLARATION_CUE.matcher(text).find()) {
            return;
        }
        outsideEmails(DECLARATION, text, known, names);
        outsideEmails(INVERTED_NAME, text, known, names);
    }

    static List<Hit> broad(String text, List<Hit> known) {
        var names = new ArrayList<Hit>();
        outsideEmails(BROAD, text, known, names);
        return List.copyOf(names);
    }

    // Both callers supply email spans in reading order. A name before a spoken mailbox must survive
    // even if the first part of the mailbox also looks like a surname.
    private static void outsideEmails(Pattern pattern, String text, List<Hit> known, List<Hit> names) {
        // Label lookaheads can inspect a numeric mailbox without consuming it as part of the name.
        var matcher = pattern.matcher(text).useTransparentBounds(true);
        int cursor = 0;
        for (var hit : known) {
            if (hit.type().equals("EMAIL")) {
                if (cursor < hit.start()) {
                    collectRegion(matcher.region(cursor, hit.start()), text, names);
                }
                cursor = Math.max(cursor, hit.end());
            }
        }
        if (cursor < text.length()) {
            collectRegion(matcher.region(cursor, text.length()), text, names);
        }
    }

    private static void collectRegion(Matcher matches, String text, List<Hit> names) {
        while (matches.find()) {
            if (matches.start(1) < 0) {
                continue;
            }
            if (matches.pattern() == DECLARATION
                    && (COMPANY_END.matcher(text).region(matches.start(1), matches.end(1)).find()
                    || COMPANY_SUFFIX.matcher(text).region(matches.end(1), matches.regionEnd()).lookingAt())) {
                continue;
            }
            names.add(new Hit("PERSON", matches.start(1), matches.end(1)));
        }
    }
}
