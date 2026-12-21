package example.reference;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

final class MessageTemplates {

    private static final Pattern MARK = Pattern.compile("⟦([A-Z][A-Z0-9_]{0,47}):([^⟦⟧]+)⟧");
    private static final Pattern TOKEN = Pattern.compile("<([A-Z][A-Z0-9_]{0,47}):[0-9a-f]{32}>");
    private static final Pattern EMAIL_TOKEN = Pattern.compile("<EMAIL:[0-9a-f]{32}>");
    private static final int MEDIUM_WORDS = 30;

    private final Map<String, Integer> lineByTemplate;

    private MessageTemplates(Map<String, Integer> lineByTemplate) {
        this.lineByTemplate = lineByTemplate;
    }

    static MessageTemplates read(Path file) throws IOException {
        return parse(Files.readAllLines(file));
    }

    static MessageTemplates parse(List<String> lines) {
        var templates = new HashMap<String, Integer>();
        for (int index = 0; index < lines.size(); index++) {
            var line = lines.get(index);
            var text = MARK.matcher(line).replaceAll("$2");
            if (text.split("\\s+").length < MEDIUM_WORDS) {
                continue;
            }
            var template = MARK.matcher(line).replaceAll("<$1>");
            if (!template.contains("<EMAIL>") || text.matches(".*[⟦⟧<>].*")
                    || templates.put(template, index + 1) != null) {
                throw new IllegalArgumentException("Invalid or repeated synthetic fixture at line " + (index + 1));
            }
        }
        if (templates.isEmpty()) {
            throw new IllegalArgumentException("Expected medium or long synthetic fixtures");
        }
        return new MessageTemplates(Map.copyOf(templates));
    }

    int size() {
        return lineByTemplate.size();
    }

    boolean isEmailToken(String candidate) {
        return EMAIL_TOKEN.matcher(candidate).matches();
    }

    int line(String candidate) {
        if (TOKEN.matcher(candidate).replaceAll("").contains("<")) {
            return 0;
        }
        return lineByTemplate.getOrDefault(TOKEN.matcher(candidate).replaceAll("<$1>"), 0);
    }

    boolean approves(String candidate) {
        return isEmailToken(candidate) || line(candidate) > 0;
    }
}
