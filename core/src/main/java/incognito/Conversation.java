package incognito;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.function.BooleanSupplier;

public final class Conversation implements AutoCloseable {

    public enum HistoryView {
        AS_RECORDED, CONFIRMED_REFERENCES
    }

    public static final class NoDetectionsException extends IllegalStateException {
        private NoDetectionsException() {
            super("No protected references found");
        }
    }

    private final int maxTurns;
    private final int maxReferences;
    private final BooleanSupplier expired;
    private final List<String> history = new ArrayList<>();
    private IdentityState committed = new IdentityState();
    private Turn active;

    public Conversation() {
        this(32, 1024);
    }

    public Conversation(int maxTurns, int maxReferences) {
        this(maxTurns, maxReferences, () -> false);
    }

    Conversation(int maxTurns, int maxReferences, BooleanSupplier expired) {
        if (maxTurns < 1 || maxReferences < 1) {
            throw new IllegalArgumentException("Conversation limits must be positive");
        }
        this.maxTurns = maxTurns;
        this.maxReferences = maxReferences;
        this.expired = Objects.requireNonNull(expired);
    }

    public synchronized Turn begin() {
        requireIdle();
        if (history.size() >= maxTurns) {
            throw new IllegalStateException("Conversation turn limit reached");
        }
        active = new Turn();
        return active;
    }

    public synchronized List<String> history() {
        requireOpen();
        return List.copyOf(history);
    }

    public synchronized Scope.Graph snapshot() {
        requireOpen();
        return committed.scope.snapshot();
    }

    public synchronized Set<String> referencesFor(String type, String original) {
        requireOpen();
        return committed.scope.referencesFor(type, original);
    }

    public synchronized String personToken(String applicationId) {
        requireOpen();
        return committed.personToken(applicationId);
    }

    public synchronized void confirmByApplicationId(String mention, String id) {
        requireIdle();
        committed.scope.confirmByApplicationId(mention, id);
    }

    public synchronized void link(String source, String relation, String target) {
        requireIdle();
        committed.scope.link(source, relation, target);
    }

    public synchronized void unlink(String source, String relation, String target) {
        requireIdle();
        committed.scope.unlink(source, relation, target);
    }

    public synchronized String restore(String text, Set<String> allowed) {
        requireOpen();
        return committed.scope.restore(text, Set.copyOf(allowed));
    }

    public synchronized boolean isClosed() {
        if (committed != null && expired.getAsBoolean()) {
            close();
        }
        return committed == null;
    }

    private void requireOpen() {
        if (isClosed()) {
            throw new IllegalStateException("Conversation closed");
        }
    }

    private void requireIdle() {
        requireOpen();
        if (active != null) {
            throw new IllegalStateException("Conversation has an active turn");
        }
    }

    @Override
    public synchronized void close() {
        if (active != null) {
            active.close();
        }
        if (committed != null) {
            committed.scope.close();
            committed = null;
            history.clear();
        }
    }

    public final class Turn implements AutoCloseable {

        private boolean started;
        private IdentityState staged;
        private String message;

        private Turn() {}

        public void checkActive() {
            synchronized (Conversation.this) {
                requireOpen();
                if (active != this) {
                    throw new IllegalStateException("Inactive conversation turn");
                }
            }
        }

        public List<String> history() {
            synchronized (Conversation.this) {
                checkActive();
                return List.copyOf(history);
            }
        }

        public List<String> replay(int previousTurns, HistoryView view) {
            synchronized (Conversation.this) {
                checkActive();
                if (previousTurns < 0) {
                    throw new IllegalArgumentException("History window cannot be negative");
                }
                if (message == null) {
                    throw new IllegalStateException("Protect the current turn before replay");
                }
                var window = history.subList(Math.max(0, history.size() - previousTurns), history.size());
                staged.checkReplay(window);
                checkActive();
                return switch (view) {
                    case AS_RECORDED -> List.copyOf(window);
                    case CONFIRMED_REFERENCES -> window.stream().map(committed.scope::confirmedReferences).toList();
                };
            }
        }

        public String protect(String text, Detector detector, List<IdentityBinding> bindings) {
            synchronized (Conversation.this) {
                checkActive();
                if (started) {
                    throw new IllegalStateException("Turn already used");
                }
                started = true;
            }
            try {
                var trusted = List.copyOf(bindings);
                var hits = Scope.detect(text, detector);
                synchronized (Conversation.this) {
                    checkActive();
                    staged = committed.copy();
                    String result = staged.protect(text, hits, trusted, maxReferences);
                    if (result == null) {
                        throw new NoDetectionsException();
                    }
                    checkActive();
                    message = result;
                    return result;
                }
            }
            catch (RuntimeException | Error failure) {
                close();
                throw failure;
            }
        }

        public void commit() {
            synchronized (Conversation.this) {
                checkActive();
                if (message == null) {
                    throw new IllegalStateException("Turn has no protected message");
                }
                committed.scope.close();
                committed = staged;
                history.add(message);
                staged = null;
                close();
            }
        }

        @Override
        public void close() {
            synchronized (Conversation.this) {
                if (active == this) {
                    active = null;
                    if (staged != null) {
                        staged.scope.close();
                        staged = null;
                    }
                    message = null;
                }
            }
        }
    }
}
