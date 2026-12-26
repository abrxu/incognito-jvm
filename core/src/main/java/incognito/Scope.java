package incognito;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.RejectedExecutionException;
import java.util.function.Function;
import java.util.function.Supplier;

public final class Scope implements AutoCloseable {
    public record Span(int start, int end, String token) {}
    public record Edge(String source, String relation, String target) {}
    public record Mention(Set<String> candidates, Optional<String> resolved) {
        public Mention {
            candidates = Set.copyOf(candidates);
        }
    }
    public record Graph(Set<Edge> edges, Map<String, Mention> mentions) {
        public Graph {
            edges = Set.copyOf(edges);
            mentions = Map.copyOf(mentions);
        }
    }
    private record Entry(String type, String original) {
        @Override
        public String toString() {
            return "Entry[type=" + type + "]";
        }
    }

    private final Map<String, Entry> entries = new HashMap<>();
    private final Map<String, String> candidatesById = new HashMap<>();
    private final Map<String, String> idsByCandidate = new HashMap<>();
    private final Set<Edge> edges = new HashSet<>();
    private final Map<String, Mention> mentions = new HashMap<>();
    private Set<Batch> batches;
    private boolean closed;

    public synchronized String issue(String type, String original) {
        checkOpen();
        if (!TokenScanner.validLabel(type) || TokenScanner.contains(original)) {
            throw new IllegalArgumentException("Invalid type or original");
        }
        return issueValidated(type, original);
    }

    // The caller holds the scope lock and has checked the label and the entire raw input.
    private String issueValidated(String type, String original) {
        if (original.isBlank()) {
            throw new IllegalArgumentException("Invalid type or original");
        }
        String token = "<" + type + ":" + UUID.randomUUID().toString().replace("-", "") + ">";
        entries.put(token, new Entry(type, original));
        return token;
    }

    /**
     * Stages new references for one operation. Only a successful {@link Batch#commit()}
     * makes them visible through this scope. Use try-with-resources to discard unused work.
     * Separate batches can proceed independently.
     */
    public synchronized Batch beginBatch() {
        checkOpen();
        if (batches == null) {
            batches = new HashSet<>();
        }
        var batch = new Batch();
        batches.add(batch);
        return batch;
    }

    /**
     * A single-use group of new references. A failed issuance or detection discards the whole batch.
     * While an operation is running, another issuance, detection or commit on this batch is rejected.
     * Closing the batch or its owner invalidates pending work even during detector execution.
     */
    public final class Batch implements AutoCloseable {
        private final Scope staged = new Scope();
        private boolean busy;

        private Batch() {}

        public String issue(String type, String original) {
            return stage(() -> staged.issue(type, original));
        }

        public ProtectedText detectAndProtect(String text, Detector detector) {
            return stage(() -> staged.detectAndProtect(text, detector));
        }

        private <T> T stage(Supplier<T> operation) {
            synchronized (Scope.this) {
                requireIdle();
                busy = true;
            }
            try {
                return operation.get();
            }
            catch (RuntimeException | Error failure) {
                close();
                throw failure;
            }
            finally {
                synchronized (Scope.this) {
                    busy = false;
                }
            }
        }

        private void requireIdle() {
            checkOpen();
            staged.checkOpen();
            if (busy) {
                throw new IllegalStateException("Batch operation in progress");
            }
        }

        /** Publishes all staged references together, preserving concurrent additions and graph changes. */
        public void commit() {
            synchronized (Scope.this) {
                requireIdle();
                try {
                    if (!Collections.disjoint(entries.keySet(), staged.entries.keySet())) {
                        throw new IllegalStateException("Conflicting token");
                    }
                    entries.putAll(staged.entries);
                }
                finally {
                    close();
                }
            }
        }

        @Override
        public void close() {
            synchronized (Scope.this) {
                batches.remove(this);
                staged.close();
            }
        }
    }

    public synchronized String pending(String type, String original, Set<String> candidates) {
        checkOpen();
        var mention = new Mention(candidates, Optional.empty());
        if (mention.candidates().size() < 2) {
            throw new IllegalArgumentException("Expected multiple candidates");
        }
        for (var candidate : mention.candidates()) {
            if (!entry(candidate).type().equals(type) || mentions.containsKey(candidate)) {
                throw new IllegalArgumentException("Expected concrete candidates of matching type");
            }
        }
        var token = issue(type, original);
        mentions.put(token, mention);
        return token;
    }

    public synchronized void registerApplicationId(String candidate, String applicationId) {
        entry(candidate);
        if (mentions.containsKey(candidate) || applicationId == null || applicationId.isBlank()
                || TokenScanner.contains(applicationId)) {
            throw new IllegalArgumentException("Expected a concrete candidate and an application ID");
        }
        if (!candidate.equals(candidatesById.getOrDefault(applicationId, candidate))
                || !applicationId.equals(idsByCandidate.getOrDefault(candidate, applicationId))) {
            throw new IllegalArgumentException("Conflicting application ID binding");
        }
        candidatesById.put(applicationId, candidate);
        idsByCandidate.put(candidate, applicationId);
    }

    public synchronized void confirmByApplicationId(String mention, String applicationId) {
        checkOpen();
        var candidate = candidatesById.get(applicationId);
        if (candidate == null) {
            throw new IllegalArgumentException("Unknown application ID");
        }
        confirm(mention, candidate);
    }

    public synchronized void confirm(String token, String candidate) {
        checkOpen();
        var mention = mentions.get(token);
        if (mention == null || mention.resolved().isPresent() || !mention.candidates().contains(candidate)) {
            throw new IllegalArgumentException("Invalid confirmation");
        }
        mentions.put(token, new Mention(mention.candidates(), Optional.of(candidate)));
    }

    public synchronized void link(String source, String relation, String target) {
        entry(source);
        entry(target);
        if (!TokenScanner.validLabel(relation)) {
            throw new IllegalArgumentException("Invalid relation");
        }
        edges.add(new Edge(source, relation, target));
    }

    public synchronized void unlink(String source, String relation, String target) {
        entry(source);
        entry(target);
        if (!edges.remove(new Edge(source, relation, target))) {
            throw new IllegalArgumentException("Unknown relationship");
        }
    }

    synchronized Scope copy() {
        checkOpen();
        var result = new Scope();
        result.entries.putAll(entries);
        result.candidatesById.putAll(candidatesById);
        result.idsByCandidate.putAll(idsByCandidate);
        result.edges.addAll(edges);
        result.mentions.putAll(mentions);
        return result;
    }

    synchronized int referenceCount() {
        checkOpen();
        return entries.size();
    }

    public synchronized Graph snapshot() {
        checkOpen();
        return new Graph(edges, mentions);
    }

    public record ProtectedText(String text, List<String> tokens) {
        public ProtectedText {
            tokens = List.copyOf(tokens);
        }

        /**
         * Returns this message's tokens with exactly the requested type, for local review.
         * Selection alone does not grant disclosure rights. Use only a trusted protection result.
         */
        public Set<String> tokensOfType(String type) {
            if (!TokenScanner.validLabel(type)) {
                throw new IllegalArgumentException("Invalid token type");
            }
            String prefix = "<" + type + ":";
            var selected = new HashSet<String>();
            for (String token : tokens) {
                if (token.startsWith(prefix) && TokenScanner.matches(token)) {
                    selected.add(token);
                }
            }
            return Set.copyOf(selected);
        }

        @Override
        public String toString() {
            return "ProtectedText[tokens=" + tokens.size() + "]";
        }
    }

    public ProtectedText detectAndProtect(String text, Detector detector) {
        checkOpen();
        return protectHits(text, detect(text, detector));
    }

    static List<Detector.Hit> detect(String text, Detector detector) {
        try {
            return List.copyOf(detector.detect(text));
        }
        catch (RejectedExecutionException failure) {
            throw new RejectedExecutionException("Local detection overloaded");
        }
        catch (RuntimeException failure) {
            throw new IllegalStateException("Local detection failed");
        }
    }

    private synchronized ProtectedText protectHits(String text, List<Detector.Hit> hits) {
        checkOpen();
        List<String> tokens = List.of();
        try {
            rejectReserved(text);
            if (hits.isEmpty()) {
                return new ProtectedText(text, List.of());
            }
            if (hits.size() == 1) {
                var hit = hits.getFirst();
                hit.validate(text);
                String token = issueValidated(hit.type(), text.substring(hit.start(), hit.end()));
                tokens = List.of(token);
                return new ProtectedText(replaceOne(text, hit.start(), hit.end(), token), tokens);
            }
            tokens = new ArrayList<>(hits.size());
            int length = text.length();
            int cursor = 0;
            boolean ordered = true;
            for (var hit : hits) {
                hit.validate(text);
                ordered &= hit.start() >= cursor;
                cursor = hit.end();
            }
            for (var hit : hits) {
                String token = issueValidated(hit.type(), text.substring(hit.start(), hit.end()));
                tokens.add(token);
                length = Math.addExact(length, token.length() - (hit.end() - hit.start()));
            }
            // A custom detector may return unsorted or overlapping spans. Preserve token
            // order and let manual protection sort and check these before substitution.
            if (!ordered) {
                var spans = new ArrayList<Span>(hits.size());
                for (int i = 0; i < hits.size(); i++) {
                    var hit = hits.get(i);
                    spans.add(new Span(hit.start(), hit.end(), tokens.get(i)));
                }
                return new ProtectedText(protect(text, spans), tokens);
            }
            var output = new StringBuilder(length);
            cursor = 0;
            for (int i = 0; i < hits.size(); i++) {
                var hit = hits.get(i);
                output.append(text, cursor, hit.start()).append(tokens.get(i));
                cursor = hit.end();
            }
            return new ProtectedText(output.append(text, cursor, text.length()).toString(), tokens);
        } catch (RuntimeException failure) {
            tokens.forEach(entries::remove);
            throw new IllegalStateException("Detection or substitution failed");
        }
    }

    private static void rejectReserved(String text) {
        if (TokenScanner.contains(text)) {
            throw new IllegalArgumentException("Reserved token in raw input");
        }
    }

    private static String replaceOne(String text, int start, int end, String token) {
        if (start == 0 && end == text.length()) {
            return token;
        }
        int length = Math.addExact(text.length() - (end - start), token.length());
        return new StringBuilder(length).append(text, 0, start).append(token).append(text, end, text.length()).toString();
    }

    public synchronized String protect(String text, List<Span> spans) {
        checkOpen();
        rejectReserved(text);
        if (spans.isEmpty()) {
            return text;
        }
        if (spans.size() == 1) {
            var span = spans.getFirst();
            validateSpan(text, span, 0);
            return replaceOne(text, span.start(), span.end(), span.token());
        }
        var sorted = new ArrayList<>(spans);
        sorted.sort(Comparator.comparingInt(Span::start));
        var output = new StringBuilder(text.length());
        int cursor = 0;
        for (var span : sorted) {
            validateSpan(text, span, cursor);
            output.append(text, cursor, span.start()).append(span.token());
            cursor = span.end();
        }
        return output.append(text, cursor, text.length()).toString();
    }

    private void validateSpan(String text, Span span, int cursor) {
        var original = entry(span.token()).original();
        if (span.start() < cursor || !DetectionText.validSpan(text, span.start(), span.end())
                || span.end() - span.start() != original.length() || !text.startsWith(original, span.start())) {
            throw new IllegalArgumentException("Overlapping or mismatched span");
        }
    }

    public synchronized Set<String> referencesFor(String type, String original) {
        checkOpen();
        var match = new Entry(type, original);
        var references = new HashSet<String>();
        entries.forEach((token, entry) -> {
            if (match.equals(entry)) {
                references.add(token);
            }
        });
        return Set.copyOf(references);
    }

    synchronized String confirmedReferences(String text) {
        checkOpen();
        if (mentions.isEmpty()) {
            return text;
        }
        return substitute(text, token -> {
            var mention = mentions.get(token);
            return mention == null ? token : mention.resolved().orElse(token);
        });
    }

    public synchronized String restore(String text, Set<String> allowed) {
        checkOpen();
        return substitute(text, token -> {
            if (!allowed.contains(token)) {
                throw new IllegalArgumentException("Disclosure denied");
            }
            return entry(token).original();
        });
    }

    private static String substitute(String text, Function<String, String> replacement) {
        var scanner = new TokenScanner(text);
        if (!scanner.find()) {
            return text;
        }
        String first = replacement.apply(scanner.token());
        if (scanner.start() == 0 && scanner.end() == text.length()) {
            return first;
        }
        var result = new StringBuilder(text.length());
        result.append(text, 0, scanner.start()).append(first);
        int cursor = scanner.end();
        while (scanner.find()) {
            result.append(text, cursor, scanner.start()).append(replacement.apply(scanner.token()));
            cursor = scanner.end();
        }
        return result.append(text, cursor, text.length()).toString();
    }

    private Entry entry(String token) {
        checkOpen();
        var entry = entries.get(token);
        if (entry == null) {
            throw new IllegalArgumentException("Unknown token");
        }
        return entry;
    }

    public synchronized void checkOpen() {
        if (closed) {
            throw new IllegalStateException("Scope closed");
        }
    }

    @Override
    public synchronized void close() {
        closed = true;
        if (batches != null) {
            batches.forEach(batch -> batch.staged.close());
            batches.clear();
        }
        entries.clear();
        candidatesById.clear();
        idsByCandidate.clear();
        edges.clear();
        mentions.clear();
    }
}
