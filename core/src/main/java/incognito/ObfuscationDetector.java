package incognito;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

final class ObfuscationDetector implements Detector {
    private static final String WORD = "[\\p{L}\\p{M}\\p{N}]";
    private static final String LATIN_LETTER = "\\p{IsLatin}\\p{M}{0,3}";
    private static final String LOCAL = EmailPatterns.LOCAL;
    private static final String SPELLED_LOCAL = "[\\p{L}0-9](?:\\h{1,3}[\\p{L}0-9]){2,31}";
    private static final String DOMAIN = "[\\p{L}\\p{M}0-9-]{1,63}";
    private static final String SPACE = "\\h{0,8}";
    private static final String AT_WORDS = "at|arroba";
    private static final Pattern AT_WORD = Pattern.compile("(?iu)" + AT_WORDS);
    static final String AT = separator("@", AT_WORDS);
    private static final String DOT = "(?:\\.|\\h{1,8}\\.\\h{0,8}|" + separator("", "dot|ponto") + ")";
    static final String LOCAL_CONTINUATION = "(?:" + DOT + LOCAL + "{1,64}+){0,5}";
    static final Pattern EMAIL = Pattern.compile("(?iu)" + EmailPatterns.START
            + "((?:" + SPELLED_LOCAL + "|" + LOCAL + "{1,64}+)" + LOCAL_CONTINUATION + ")(" + AT + ")"
            + "(?<domain>" + DOMAIN + "(?:" + DOT + DOMAIN + "){0,8}"
            + DOT + "[\\p{L}\\p{M}]{2,24})(?![\\p{L}\\p{M}0-9-])");
    private static final Pattern PLAIN_AT = Pattern.compile("(?iu)\\h+(?:" + AT_WORDS + ")\\h+");
    private static final Pattern WORD_DOT = Pattern.compile("(?iu)\\b(?:dot|ponto)\\b");
    private static final Pattern LOCAL_SPACE = Pattern.compile("\\h");
    private static final Pattern EMAIL_CUE = cue("e[- ]?mail(?:\\h+(?:address|é|is))?|correio\\h+eletr[oô]nico");
    private static final Pattern SPOKEN_AT = Pattern.compile("(?iu)\\barroba\\b");
    private static final Pattern MAILBOX_PREFIX = Pattern.compile(EmailPatterns.START + "(" + LOCAL + "{2,32}+)\\h{1,4}$");
    private static final Set<String> MAILBOX_CONTEXT = Set.of("para", "por", "em", "no", "na", "de", "do", "da",
            "agora", "apenas", "somente", "esse", "este", "meu", "seu", "nosso");
    private static final Pattern DELIVERY_CUE = cue("use|utilize|(?:envie|mande|escreva|responda)\\h{1,4}para");
    private static final Pattern CPF_CUE = cue("cpf");
    private static final Pattern SSN_CUE = cue("ssn|social\\h+security(?:\\h+number)?");
    private static final Pattern RG_CUE = cue("rg|registro\\h+geral");
    private static final String FAMILY_NAME = NameFields.FAMILY_NAME;
    private static final Pattern SURNAME_CUE = cue(FAMILY_NAME);
    private static final Pattern TRANSCRIPTION = cue(FAMILY_NAME
            + "(?:\\h{1,4}(?:was|is|foi|está|é))?\\h{1,4}"
            + "(?:entered|spelt|spelled|recorded|pronounced|written|listed|soletrad[ao]|escrit[ao]|pronunciad[ao]|registrad[ao])"
            + "(?:\\h{1,4}\\p{L}{1,16}+){0,6}\\h{1,4}(?:as|como)");
    private static final Pattern RECORDED_NAME = cue("(?:sobrenome|nome(?:\\h{1,4}completo)?)\\h{1,4}"
            + "(?:anotado|informado|registrado|declarado|transcrito|soletrado|ditado)\\h{1,4}(?:foi|era|é)");
    private static final Pattern SURNAME_SUFFIX = Pattern.compile("(?iu)\\h{1,4}(?:(?:is|was|é)\\h{1,4}"
            + "(?:(?:the|o|meu|seu)\\h{1,4})?|the\\h{1,4})" + FAMILY_NAME + "\\b");
    private static final Pattern IDENTIFIER_OWNER = cue("(?:número|conta|cpf|telefone|rg|documento|celular|cadastro)"
            + "\\h{1,4}[0-9(+][0-9./() -]{4,22}[0-9X]\\h{1,4}(?:é\\h{1,4}d[ao]|pertence\\h{1,4}(?:ao|à))");
    private static final Pattern IDENTIFIER_SUFFIX = Pattern.compile("(?iu)(?:\\h{1,4}(?:ao|com\\h{1,4}o)|,)\\h{1,4}"
            + "(?:CPF|CNPJ|RG|passaporte|SSN)\\b|\\h{1,4}at\\h{1,4}\\+(?:1|55)[\\h(\\d]");
    private static final Pattern PERSON_CUE = cue(FAMILY_NAME + "|nome(?:\\h+(?:completo|é|e|da pessoa))?|me\\h+chamo|chamad[oa]|"
            + "titular|cliente|paciente|name(?:\\h+(?:is|of))?|called|customer|patient|contact");
    private static final Pattern CPF = digitSequence(11, false);
    private static final Pattern NINE_DIGITS = digitSequence(9, false);
    private static final Pattern RG_X = digitSequence(9, true);
    private static final Pattern NUMBER_GROUPS = Pattern.compile("[.\\-\\h]+");
    private static final Pattern NAME_WORD = Pattern.compile("(?<!" + WORD + ")" + LATIN_LETTER
            + "(?:[-._*·]?" + LATIN_LETTER + "){2,47}+" + "(?!" + WORD + ")");
    private static final Pattern HAN_NAME = Pattern.compile("(?<![\\p{L}\\p{M}])\\p{IsHan}(?:\\h{0,2}\\p{IsHan}){1,5}(?![\\p{L}\\p{M}])");
    private static final Pattern SINGLE_LETTER = Pattern.compile("(?<!" + WORD + ")" + LATIN_LETTER + "(?!" + WORD + ")");
    private static final Pattern LETTER_GAP = Pattern.compile("(?:\\h{1,3}|\\h{0,2}[-._*·'’]\\h{0,2})");
    private static final Pattern NON_LETTERS = Pattern.compile("[^\\p{IsLatin}]");
    private static final Pattern MARKS = Pattern.compile("\\p{M}+");
    private static final Set<String> COMMON_NAMES = Set.of(
            "ana", "alice", "amanda", "andre", "antonio", "beatriz", "bianca", "bruno", "camila", "carlos",
            "carolina", "daniel", "eduardo", "elena", "felipe", "fernanda", "gabriel", "helena", "isaac", "isabel",
            "joao", "jose", "julia", "juliana", "larissa", "leticia", "lucas", "lucia", "luiz", "marcela", "marcos",
            "maria", "mariana", "matheus", "miguel", "paulo", "pedro", "rafael", "renata", "ricardo", "roberto",
            "rodrigo", "sandra", "sofia", "thiago", "vinicius", "silva", "santos", "souza", "pereira", "oliveira",
            "almeida", "ferreira", "costa", "rodrigues", "martins", "andrew", "anthony", "charles", "charlotte",
            "david", "elizabeth", "emily", "ethan", "george", "grace", "henry", "jack", "james", "jane", "jennifer",
            "john", "joseph", "katherine", "margaret", "mary", "matthew", "michael", "nancy", "olivia", "patricia",
            "peter", "richard", "robert", "sarah", "thomas", "william", "smith", "johnson", "williams", "brown",
            "jones", "miller", "wilson", "anderson", "taylor", "thompson", "garcia");
    private static final Set<String> SURNAMES = Set.of(
            "silva", "santos", "souza", "sousa", "pereira", "oliveira", "almeida", "ferreira", "costa", "rodrigues",
            "martins", "lima", "gomes", "ribeiro", "barbosa", "araujo", "carvalho", "rocha", "mendes", "dias", "pinto",
            "melo", "moura", "teixeira", "machado", "duarte", "nunes", "pires", "correa", "azevedo", "moreira",
            "smith", "johnson", "williams", "brown", "jones", "miller", "wilson", "anderson", "taylor", "thompson",
            "garcia", "reed", "davis", "moore", "clark", "white", "hall", "lee", "walker", "wright", "lewis", "young",
            "harris", "robinson", "allen", "king", "scott", "green", "baker", "adams", "nelson", "doe");
    private static final Pattern SURNAME = Pattern.compile("(?iu)\\h{1,8}(?:(?:da|das|de|do|dos)\\h{1,8})?"
            + "(\\p{IsLatin}\\p{M}{0,3}(?:[-._*·]?\\p{IsLatin}\\p{M}{0,3}){1,47})(?!" + WORD + ")");
    private static final Pattern GIVEN_NAME = Pattern.compile("(?<!" + WORD + ")(\\p{IsLatin}\\p{M}{0,3}"
            + "(?:[-._*·]?\\p{IsLatin}\\p{M}{0,3}){1,47})\\h{1,8}(?:(?:da|das|de|do|dos)\\h{1,8})?$");
    private static final Pattern TITLECASE = Pattern.compile("\\p{Lu}\\p{M}{0,3}(?:\\p{Ll}\\p{M}{0,3}){1,47}");
    private static final Pattern COMPOUND = Pattern.compile("(" + TITLECASE + ")-(" + TITLECASE + ")");
    private static final Pattern NAME_GAP = Pattern.compile("(?iu)\\h{1,8}(?:(?:da|das|de|do|dos)\\h{1,8})?");
    private static final int MAX_NAME_LENGTH = 48;

    @Override
    public List<Hit> detect(String raw) {
        var view = DetectionText.of(raw);
        var text = view.text();
        var structured = new ArrayList<Hit>();
        detectEmails(text, structured);
        // Only the RG ending in X can have fewer than nine digits.
        if (DetectionText.hasAsciiDigits(text, 8)) {
            detectNumbers(text, structured);
        }
        // OCR and dictated addresses are found in separate passes. NameFields walks
        // the gaps between them in reading order, including gaps before the first one.
        if (structured.size() > 1) {
            structured.sort(Comparator.comparingInt(Hit::start));
        }
        var names = new ArrayList<Hit>();
        detectNameWords(raw, view, names);
        detectHanNames(raw, view, names);
        detectSpelledNames(text, names);
        if (!names.isEmpty()) {
            names = extendNameSpans(raw, view, names);
        }
        NameFields.collect(text, structured, names);
        if (structured.isEmpty() && names.isEmpty()) {
            return List.of();
        }
        var hits = new ArrayList<>(structured);
        names.sort(Comparator.comparingInt(Hit::start));
        int cursor = 0;
        for (var name : names) {
            while (cursor < structured.size() && structured.get(cursor).end() <= name.start()) {
                cursor++;
            }
            if (cursor == structured.size() || structured.get(cursor).start() >= name.end()) {
                hits.add(name);
            }
        }
        hits.replaceAll(view::original);
        return Detector.combine(ignored -> hits).detect(raw);
    }

    static String separator(String symbol, String words) {
        String word = "(?:" + words + ")";
        return "(?:" + SPACE + "(?:" + (symbol.isEmpty() ? "" : symbol + "|") + "\\[" + SPACE + word + SPACE + "\\]|\\(" + SPACE + word + SPACE
                + "\\)|\\{" + SPACE + word + SPACE + "\\})" + SPACE + "|\\h{1,8}" + word + "\\h{1,8})";
    }

    private static Pattern cue(String words) {
        return Pattern.compile("(?iu)\\b(?:" + words + ")\\h{0,8}(?:(?:é|is|n[º°o.]?|number)\\h{1,8})?"
                + "[:=]?\\h{0,8}$");
    }

    private static boolean hasCue(Pattern pattern, String text, int start) {
        return pattern.matcher(text).region(Math.max(0, start - 80), start).find();
    }

    private static void detectEmails(String text, List<Hit> hits) {
        OcrMailbox.collect(text, hits);
        if (text.indexOf('@') < 0 && !AT_WORD.matcher(text).find()) {
            return;
        }
        var matcher = EMAIL.matcher(text);
        while (matcher.find()) {
            if (PLAIN_AT.matcher(matcher.group(2)).matches() && !WORD_DOT.matcher(matcher.group(3)).find()
                    && !LOCAL_SPACE.matcher(matcher.group(1)).find() && !hasCue(EMAIL_CUE, text, matcher.start())) {
                continue;
            }
            int start = matcher.start(1);
            if (SPOKEN_AT.matcher(matcher.group(2)).find() && !LOCAL_SPACE.matcher(matcher.group(1)).find()
                    && !hasCue(EMAIL_CUE, text, start)) {
                var prefix = MAILBOX_PREFIX.matcher(text).region(Math.max(0, start - 40), start);
                if (prefix.find() && !MAILBOX_CONTEXT.contains(prefix.group(1).toLowerCase(Locale.ROOT))
                        && (hasCue(EMAIL_CUE, text, prefix.start()) || hasCue(DELIVERY_CUE, text, prefix.start()))) {
                    start = prefix.start(1);
                }
            }
            hits.add(new Hit("EMAIL", start, matcher.end()));
        }
    }

    private static Pattern digitSequence(int digits, boolean endsWithX) {
        String gap = "[.\\-\\h]{0,4}";
        String tail = endsWithX ? gap + "[Xx]" : "";
        return Pattern.compile("(?<![0-9]" + gap + ")[0-9](?:" + gap + "[0-9]){"
                + (digits - (endsWithX ? 2 : 1)) + "}" + tail + "(?!" + gap + "[0-9])");
    }

    private static void detectNumbers(String text, List<Hit> hits) {
        var cpfs = CPF.matcher(text);
        while (cpfs.find()) {
            var groups = NUMBER_GROUPS.split(cpfs.group());
            if (groups.length == 1 || groups.length == 11 || groupSizes(groups, 3, 3, 3, 2)
                    || hasCue(CPF_CUE, text, cpfs.start())) {
                hits.add(new Hit("CPF", cpfs.start(), cpfs.end()));
            }
        }
        var nines = NINE_DIGITS.matcher(text);
        while (nines.find()) {
            var groups = NUMBER_GROUPS.split(nines.group());
            if (groupSizes(groups, 2, 3, 3, 1) || hasCue(RG_CUE, text, nines.start())) {
                hits.add(new Hit("RG", nines.start(), nines.end()));
            } else if (groupSizes(groups, 3, 2, 4) || hasCue(SSN_CUE, text, nines.start())) {
                hits.add(new Hit("SSN", nines.start(), nines.end()));
            }
        }
        var rg = RG_X.matcher(text);
        while (rg.find()) {
            if (groupSizes(NUMBER_GROUPS.split(rg.group()), 2, 3, 3, 1) || hasCue(RG_CUE, text, rg.start())) {
                hits.add(new Hit("RG", rg.start(), rg.end()));
            }
        }
    }

    private static boolean groupSizes(String[] groups, int... sizes) {
        if (groups.length != sizes.length) {
            return false;
        }
        for (int i = 0; i < sizes.length; i++) {
            if (groups[i].length() != sizes[i]) {
                return false;
            }
        }
        return true;
    }

    private static String fold(String value) {
        String letters = MARKS.matcher(Normalizer.normalize(value, Normalizer.Form.NFD)).replaceAll("");
        return NON_LETTERS.matcher(letters).replaceAll("").toLowerCase(Locale.ROOT);
    }

    private static void detectNameWords(String raw, DetectionText view, List<Hit> hits) {
        String text = view.text();
        var words = NAME_WORD.matcher(text);
        var titlecase = TITLECASE.matcher(text);
        while (words.find()) {
            boolean title = titlecase.region(words.start(), words.end()).matches();
            boolean irregular = irregularSpelling(text, words.start(), words.end());
            if (text == raw && !title && !irregular) {
                continue;
            }
            var hit = new Hit("PERSON", words.start(), words.end());
            var original = view.original(hit);
            boolean changed = text != raw && (original.end() - original.start() != hit.end() - hit.start()
                    || !raw.regionMatches(original.start(), text, hit.start(), hit.end() - hit.start()));
            if (title && (hasCue(SURNAME_CUE, text, hit.start())
                    || hasCue(IDENTIFIER_OWNER, text, hit.start())
                    || SURNAME_SUFFIX.matcher(text).region(hit.end(), text.length()).lookingAt())
                    && !NameFields.isFormText(text, hit.start())) {
                hits.add(hit);
                continue;
            }
            if (changed || irregular) {
                String value = words.group();
                if (compoundName(value) || knownName(value) || changed && title && adjacentTitlecase(text, hit)
                        || hasCue(PERSON_CUE, text, hit.start())) {
                    hits.add(hit);
                    continue;
                }
            }
            if (title) {
                var next = SURNAME.matcher(text).region(hit.end(), text.length());
                if (next.lookingAt() && titlecase.region(next.start(1), next.end(1)).matches()
                        && IDENTIFIER_SUFFIX.matcher(text).region(next.end(), text.length()).lookingAt()) {
                    hits.add(new Hit("PERSON", hit.start(), next.end()));
                }
            }
        }
    }

    private static boolean compoundName(String value) {
        if (value.indexOf('-') < 0) {
            return false;
        }
        var pair = COMPOUND.matcher(value);
        return pair.matches() && (knownName(pair.group(1)) || knownName(pair.group(2)));
    }

    private static boolean adjacentTitlecase(String text, Hit name) {
        var previous = GIVEN_NAME.matcher(text).region(Math.max(0, name.start() - 80), name.start());
        var next = SURNAME.matcher(text).region(name.end(), text.length());
        return previous.find() && contextualWord(previous.group(1), false)
                || next.lookingAt() && TITLECASE.matcher(next.group(1)).matches();
    }

    private static boolean knownName(String value) {
        String folded = fold(value);
        return COMMON_NAMES.contains(folded) || SURNAMES.contains(folded);
    }

    private static void detectHanNames(String raw, DetectionText view, List<Hit> hits) {
        var names = HAN_NAME.matcher(view.text());
        while (names.find()) {
            var hit = new Hit("PERSON", names.start(), names.end());
            var original = view.original(hit);
            if (!raw.substring(original.start(), original.end()).equals(names.group())
                    || hasCue(PERSON_CUE, view.text(), names.start())) {
                hits.add(hit);
            }
        }
    }

    private static boolean irregularSpelling(String text, int start, int end) {
        boolean lower = false;
        int initialUppercase = 0;
        for (int i = start; i < end; i++) {
            char c = text.charAt(i);
            if ("-._*·".indexOf(c) >= 0) {
                return true;
            }
            if (Character.isUpperCase(c)) {
                if (lower) {
                    return true;
                }
                initialUppercase++;
            } else if (Character.isLowerCase(c)) {
                if (initialUppercase > 1) {
                    return true;
                }
                lower = true;
            }
        }
        return false;
    }

    private static void detectSpelledNames(String text, List<Hit> hits) {
        var letters = SINGLE_LETTER.matcher(text);
        var run = new ArrayList<Hit>();
        while (letters.find()) {
            if (!run.isEmpty() && !LETTER_GAP.matcher(text).region(run.getLast().end(), letters.start()).matches()) {
                spelledRun(text, run, hits);
                run.clear();
            }
            run.add(new Hit("PERSON", letters.start(), letters.end()));
        }
        spelledRun(text, run, hits);
    }

    private static void spelledRun(String text, List<Hit> run, List<Hit> hits) {
        for (int first = 0; first + 2 < run.size();) {
            int start = run.get(first).start();
            boolean cued = hasCue(PERSON_CUE, text, start) || hasCue(TRANSCRIPTION, text, start)
                    || hasCue(RECORDED_NAME, text, start);
            if (cued && text.codePointAt(start) == 'é' && hasCue(PERSON_CUE, text, run.get(first + 1).start())) {
                first++;
                continue;
            }
            int last = cued ? contextualNameEnd(text, run, first) : longestKnownName(text, run, first);
            if (last < first + 2) {
                first++;
                continue;
            }
            hits.add(new Hit("PERSON", run.get(first).start(), run.get(last).end()));
            first = last + 1;
        }
    }

    private static int longestKnownName(String text, List<Hit> run, int first) {
        int last = -1;
        var normalized = new StringBuilder();
        for (int i = first; i < Math.min(run.size(), first + 10); i++) {
            normalized.append(fold(text.substring(run.get(i).start(), run.get(i).end())));
            if (i >= first + 2 && (COMMON_NAMES.contains(normalized.toString()) || SURNAMES.contains(normalized.toString()))) {
                last = i;
            }
        }
        return last;
    }

    private static int contextualNameEnd(String text, List<Hit> run, int first) {
        int end = first;
        boolean uppercase = Character.isUpperCase(text.codePointAt(run.get(first).start()));
        while (end + 1 < run.size() && end - first < MAX_NAME_LENGTH - 1) {
            var next = run.get(end + 1);
            String letter = text.substring(next.start(), next.end());
            String gap = text.substring(run.get(end).end(), next.start());
            boolean separated = end > first && text.charAt(run.get(end).start() - 1) == '-';
            boolean continues = next.end() < text.length() && text.charAt(next.end()) == '-';
            if ((uppercase || separated) && !continues && end - first >= 2
                    && (letter.equals("e") || letter.equals("a")) && gap.isBlank()) {
                break;
            }
            uppercase &= Character.isUpperCase(text.codePointAt(next.start()));
            end++;
        }
        return end;
    }

    private static ArrayList<Hit> extendNameSpans(String raw, DetectionText view, List<Hit> candidates) {
        String text = view.text();
        var names = candidates.stream().sorted(Comparator.comparingInt(Hit::start)
                .thenComparing(Comparator.comparingInt(Hit::end).reversed())).toList();
        var extended = new ArrayList<Hit>();
        for (var name : names) {
            if (!extended.isEmpty() && name.end() <= extended.getLast().end()) {
                continue;
            }
            int start = name.start();
            int end = name.end();
            String value = text.substring(start, end);
            var original = view.original(name);
            boolean allowNewSurname = !raw.substring(original.start(), original.end()).equals(value)
                    || compoundName(value) || hasCue(SURNAME_CUE, text, start);
            var first = GIVEN_NAME.matcher(text).region(Math.max(0, start - 80), start);
            if (first.find() && contextualWord(first.group(1), false)) {
                start = first.start();
            }
            for (int i = 0; i < 3; i++) {
                var next = SURNAME.matcher(text).region(end, text.length());
                if (!next.lookingAt() || !contextualWord(next.group(1), allowNewSurname && i == 0)) {
                    break;
                }
                end = next.end();
            }
            if (!extended.isEmpty()) {
                var previous = extended.getLast();
                boolean continuation = knownName(value) || hasCue(PERSON_CUE, text, previous.start());
                if (start < previous.end() || continuation && NAME_GAP.matcher(text).region(previous.end(), start).matches()) {
                    extended.removeLast();
                    start = previous.start();
                    end = Math.max(end, previous.end());
                }
            }
            extended.add(new Hit("PERSON", start, end));
        }
        return extended;
    }

    private static boolean contextualWord(String word, boolean allowNewSurname) {
        return Character.isUpperCase(word.codePointAt(0)) && (knownName(word) || allowNewSurname && TITLECASE.matcher(word).matches());
    }
}
