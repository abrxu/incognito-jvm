package incognito;

import java.time.Duration;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.function.LongSupplier;

public final class ConversationStore implements AutoCloseable {

    private record Key(String principal, String conversationId) {

        private Key {
            if (principal == null || principal.isBlank() || conversationId == null || conversationId.isBlank()) {
                throw new IllegalArgumentException("Principal and conversation ID are required");
            }
        }

        @Override
        public String toString() {
            return "ConversationKey[redacted]";
        }
    }

    private final Map<Key, Conversation> conversations = new HashMap<>();
    private final long ttlNanos;
    private final int maxConversations;
    private final int maxTurns;
    private final int maxReferences;
    private final LongSupplier clock;
    private boolean closed;

    public ConversationStore(Duration ttl, int maxConversations, int maxTurns, int maxReferences) {
        this(ttl, maxConversations, maxTurns, maxReferences, System::nanoTime);
    }

    ConversationStore(Duration ttl, int maxConversations, int maxTurns, int maxReferences, LongSupplier clock) {
        if (ttl == null || !ttl.isPositive() || maxConversations <= 0 || maxTurns <= 0 || maxReferences <= 0) {
            throw new IllegalArgumentException("Conversation TTL and limits must be positive");
        }
        try {
            this.ttlNanos = ttl.toNanos();
        }
        catch (ArithmeticException overflow) {
            throw new IllegalArgumentException("Conversation TTL exceeds the supported range");
        }
        this.maxConversations = maxConversations;
        this.maxTurns = maxTurns;
        this.maxReferences = maxReferences;
        this.clock = Objects.requireNonNull(clock);
    }

    public synchronized Conversation get(String principal, String conversationId) {
        checkOpen();
        var key = new Key(principal, conversationId);
        var existing = conversations.get(key);
        if (existing != null && !existing.isClosed()) {
            return existing;
        }
        if (conversations.size() >= maxConversations && size() >= maxConversations) {
            throw new IllegalStateException("Conversation capacity reached");
        }
        var created = newConversation(clock, ttlNanos, maxTurns, maxReferences);
        conversations.put(key, created);
        return created;
    }

    private static Conversation newConversation(LongSupplier clock, long ttl, int maxTurns, int maxReferences) {
        long started = clock.getAsLong();
        return new Conversation(maxTurns, maxReferences, () -> clock.getAsLong() - started >= ttl);
    }

    public synchronized boolean remove(String principal, String conversationId) {
        checkOpen();
        var removed = conversations.remove(new Key(principal, conversationId));
        if (removed == null) {
            return false;
        }
        removed.close();
        return true;
    }

    public synchronized boolean remove(String principal, String conversationId, Conversation expected) {
        checkOpen();
        var key = new Key(principal, conversationId);
        if (!conversations.remove(key, Objects.requireNonNull(expected))) {
            return false;
        }
        expected.close();
        return true;
    }

    public synchronized int size() {
        checkOpen();
        conversations.values().removeIf(Conversation::isClosed);
        return conversations.size();
    }

    private void checkOpen() {
        if (closed) {
            throw new IllegalStateException("Conversation store closed");
        }
    }

    @Override
    public synchronized void close() {
        closed = true;
        conversations.values().forEach(Conversation::close);
        conversations.clear();
    }
}
