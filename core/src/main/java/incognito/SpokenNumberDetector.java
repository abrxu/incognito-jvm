package incognito;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

final class SpokenNumberDetector implements Detector {
    private static final String WORD_BOUNDARY = "[\\p{L}\\p{M}\\p{N}]";
    private static final String PT_UNIT = "um|uma|dois|duas|tr(?:e|ê|e\\u0302)s|quatro|cinco|seis|sete|oito|nove";
    private static final String PT_CARDINAL = "dez|onze|doze|treze|catorze|quatorze|quinze|dezesseis|dezessete|dezoito|dezenove|"
            + "(?:vinte|trinta|quarenta|cinquenta|sessenta|setenta|oitenta|noventa)(?:\\h{1,4}+e\\h{1,4}+(?:" + PT_UNIT + "))?";
    private static final String DIGIT_WORD = "zero|meia|" + PT_UNIT + "|oh|one|two|three|four|five|six|seven|eight|nine";
    private static final Pattern TENS_CONNECTOR = Pattern.compile("\\h{1,4}+e\\h{1,4}+");
    private static final Pattern TERM = Pattern.compile("(?iu)(?<!" + WORD_BOUNDARY + ")"
            + "(?:(?:(double|triple|duplo|triplo)\\h{1,8}+)?(" + PT_CARDINAL + "|" + DIGIT_WORD + "|[0-9]++)"
            + "(?!" + WORD_BOUNDARY + ")|(plus|mais)(?!" + WORD_BOUNDARY + ")|(\\+))");
    private static final Pattern DOCUMENT_CUE = Pattern.compile("(?iu)\\b(cpf|cnpj|ssn|social\\h{1,4}security)"
            + "(?:\\h{1,4}(?:number|n[uú]mero|is|was|é|eh|como|as)){0,3}[\\h:=.\"'(]{0,8}$");
    private static final Pattern PHONE_CUE = Pattern.compile("(?iu)\\b(?:phone(?:\\h{1,4}number)?|telephone|"
            + "mobile(?:\\h{1,4}number)?|cell\\h{1,4}phone|telefone|celular|fone|fixo|tel|whatsapp|"
            + "call(?:\\h{1,4}me)?(?:\\h{1,4}back)?\\h{1,4}(?:at|on)|reach\\h{1,4}me\\h{1,4}at|ligue\\h{1,4}para)"
            + "(?:\\h{1,4}(?:number|n[uú]mero|is|was|é|eh)){0,3}[\\h:=.\"'(]{0,8}$");
    private static final Pattern GAP = Pattern.compile("\\h{1,8}+|\\h{0,4}+(?:[,.(-]|\\)\\h{0,4}+[,.(-]?)\\h{0,4}+");
    private static final Pattern GROUP_GAP = Pattern.compile("[,.()\\-]");
    private static final int MAX_DIGITS = 15;
    private static final int MAX_CUE_LENGTH = 96;

    @Override
    public List<Hit> detect(String raw) {
        return DetectionText.detect(raw, SpokenNumberDetector::detectWords);
    }

    private static List<Hit> detectWords(String text) {
        var terms = TERM.matcher(text);
        var hits = new ArrayList<Hit>();
        NumberRun run = null;
        while (terms.find()) {
            boolean prefix = terms.group(2) == null;
            boolean connected = run != null && gap(text, run.end, terms.start(), run.digits.isEmpty());
            if (run == null || !connected || prefix) {
                boolean previousHit = run != null && run.addHit(text, hits);
                boolean cue = phoneCue(text, terms.start());
                int initialEnd = prefix ? terms.end() : terms.start();
                run = new NumberRun(terms.start(), initialEnd, cue, prefix,
                        terms.group(3) != null, prefix && connected && !cue && !previousHit);
            }
            if (!prefix) {
                run.append(text, terms.start(), terms.end(), terms.group(1), terms.group(2));
            }
        }
        if (run != null) {
            run.addHit(text, hits);
        }
        return List.copyOf(hits);
    }

    private static boolean phoneCue(String text, int start) {
        return PHONE_CUE.matcher(text).region(Math.max(0, start - MAX_CUE_LENGTH), start).find();
    }

    private static boolean gap(String text, int start, int end, boolean afterPrefix) {
        return afterPrefix && start == end || GAP.matcher(text).region(start, end).matches();
    }

    private static String decode(String word) {
        var parts = TENS_CONNECTOR.split(word.toLowerCase(Locale.ROOT), 2);
        String first = switch (parts[0]) {
            case "zero", "oh" -> "0";
            case "one", "um", "uma" -> "1";
            case "two", "dois", "duas" -> "2";
            case "three", "três", "tre\u0302s", "tres" -> "3";
            case "four", "quatro" -> "4";
            case "five", "cinco" -> "5";
            case "six", "seis", "meia" -> "6";
            case "seven", "sete" -> "7";
            case "eight", "oito" -> "8";
            case "nine", "nove" -> "9";
            case "dez" -> "10";
            case "onze" -> "11";
            case "doze" -> "12";
            case "treze" -> "13";
            case "catorze", "quatorze" -> "14";
            case "quinze" -> "15";
            case "dezesseis" -> "16";
            case "dezessete" -> "17";
            case "dezoito" -> "18";
            case "dezenove" -> "19";
            case "vinte" -> "20";
            case "trinta" -> "30";
            case "quarenta" -> "40";
            case "cinquenta" -> "50";
            case "sessenta" -> "60";
            case "setenta" -> "70";
            case "oitenta" -> "80";
            case "noventa" -> "90";
            default -> word;
        };
        return parts.length == 1 ? first : first.substring(0, 1) + decode(parts[1]);
    }

    private static final class NumberRun {
        private final int start;
        private final boolean cue;
        private final boolean prefix;
        private final List<Integer> groups = new ArrayList<>();
        private final StringBuilder digits = new StringBuilder();
        private int end;
        private int groupSize;
        private boolean spoken;
        private boolean numeric;
        private boolean invalid;

        private NumberRun(int start, int end, boolean cue, boolean prefix, boolean spoken, boolean invalid) {
            this.start = start;
            this.end = end;
            this.cue = cue;
            this.prefix = prefix;
            this.spoken = spoken;
            this.invalid = invalid;
        }

        private void append(String text, int termStart, int termEnd, String modifier, String value) {
            boolean written = value.charAt(0) >= '0' && value.charAt(0) <= '9';
            String decoded = written ? value : decode(value);
            boolean cardinal = !written && decoded.length() == 2;
            if (cardinal && ((!cue && !prefix) || digits.length() > 2) || modifier != null && decoded.length() != 1) {
                invalid = true;
            }
            if (modifier != null && !invalid) {
                decoded = decoded.repeat(modifier.equalsIgnoreCase("triple") || modifier.equalsIgnoreCase("triplo") ? 3 : 2);
            }
            boolean newGroup = groupSize > 0 && GROUP_GAP.matcher(text).region(end, termStart).find();
            end = termEnd;
            if (invalid || decoded.length() > MAX_DIGITS - digits.length()) {
                invalid = true;
                return;
            }
            if (newGroup) {
                groups.add(groupSize);
                groupSize = 0;
            }
            digits.append(decoded);
            groupSize += decoded.length();
            numeric |= written;
            spoken |= !written || modifier != null;
        }

        private boolean phoneNumber() {
            int length = digits.length();
            if (invalid || !spoken) {
                return false;
            }
            if (prefix) {
                return length == 11 && digits.indexOf("1") == 0
                        || (length == 12 || length == 13) && digits.indexOf("55") == 0;
            }
            if (cue) {
                return length >= 7 && length <= 11;
            }
            return !numeric && groupSize == 4 && (groups.equals(List.of(3, 3)) || groups.equals(List.of(2, 4))
                    || groups.equals(List.of(2, 5)) || digits.charAt(0) == '1' && groups.equals(List.of(4, 3))
                    || digits.charAt(0) == '0' && groups.equals(List.of(3, 4)));
        }

        private boolean addHit(String text, List<Hit> hits) {
            if (!invalid && spoken && !prefix) {
                var label = DOCUMENT_CUE.matcher(text).region(Math.max(0, start - MAX_CUE_LENGTH), start);
                if (label.find()) {
                    String type = switch (label.group(1).toLowerCase(Locale.ROOT)) {
                        case "cpf" -> "CPF";
                        case "cnpj" -> "CNPJ";
                        default -> "SSN";
                    };
                    int required = switch (type) {
                        case "CPF" -> 11;
                        case "CNPJ" -> 14;
                        default -> 9;
                    };
                    if (digits.length() == required) {
                        hits.add(new Hit(type, start, end));
                        return true;
                    }
                }
            }
            if (!phoneNumber()) {
                return false;
            }
            int first = start;
            if (!prefix && first > 0 && text.charAt(first - 1) == '(') {
                if (text.indexOf(')', first, end) >= 0) {
                    first--;
                }
            }
            hits.add(new Hit("PHONE", first, end));
            return true;
        }
    }
}
