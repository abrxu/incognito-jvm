package incognito.onnx;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;

import static org.assertj.core.api.Assertions.assertThat;

// Scoring annotations only. Each declaration is one ID, local to one conversation.
// The numbers are one-based turns. Each (turn, type) occurs at most once in this batch.
final class TurnIdentifiers {

    static TurnIdentifiers forFile(Path file) {
        return switch (file.getFileName().toString()) {
            case "atelie_de_ceramica.txt" -> new TurnIdentifiers(previous("PHONE", 1, 8), id("EMAIL", 2, 9),
                    id("DOCUMENT", 3), replacement("PHONE", 6));
            case "clube_de_remo.txt" -> new TurnIdentifiers(previous("RG", 1, 8), id("EMAIL", 2, 9),
                    id("PHONE", 3), replacement("RG", 6, 10));
            case "ensaio_fotografico.txt" -> new TurnIdentifiers(id("PHONE", 1, 9), id("EMAIL", 2, 10),
                    previous("DOCUMENT", 4, 7), replacement("DOCUMENT", 5));
            case "revezamento_na_serra.txt" -> new TurnIdentifiers(id("RG", 1), previous("RG", 2, 7),
                    replacement("RG", 5), id("DOCUMENT", 6));
            case "viagem_do_trio.txt" -> new TurnIdentifiers(previous("EMAIL", 1, 10), id("EMAIL", 2),
                    previous("DOCUMENT", 3, 6), replacement("DOCUMENT", 5, 8), replacement("EMAIL", 8));
            case "flight_rebooking.txt" -> new TurnIdentifiers(id("PASSPORT", 1, 9), previous("PASSPORT", 2, 8),
                    id("EMAIL", 3), replacement("PASSPORT", 6), id("PHONE", 10));
            case "lease_applications.txt" -> new TurnIdentifiers(previous("PHONE", 1, 9), id("EMAIL", 2),
                    previous("DOCUMENT", 3, 10), replacement("DOCUMENT", 6), replacement("PHONE", 7));
            case "parcel_pickup.txt" -> new TurnIdentifiers(id("EMAIL", 1, 10), id("PHONE", 2, 9),
                    previous("DOCUMENT", 3, 8), replacement("DOCUMENT", 6, 10));
            case "pottery_workshop.txt" -> new TurnIdentifiers(id("EMAIL", 1, 9), previous("EMAIL", 2, 8),
                    id("PHONE", 3, 10), replacement("EMAIL", 5));
            case "van_rental.txt" -> new TurnIdentifiers(id("EMAIL", 1, 9), previous("DRIVER_LICENSE", 2, 7),
                    id("PHONE", 4), replacement("DRIVER_LICENSE", 6, 10));
            default -> throw new IllegalArgumentException("Missing identifier annotations for " + file.getFileName());
        };
    }

    private enum Role { UNCHANGED, PREVIOUS, REPLACEMENT }

    static final class Identifier {
        final String type;
        final Role role;
        final List<Integer> turns;
        int covered;

        private Identifier(String type, Role role, Integer... turns) {
            this.type = type;
            this.role = role;
            this.turns = List.of(turns);
        }

        boolean repeated() {
            return turns.size() > 1;
        }

        boolean number() {
            return NUMBER_TYPES.contains(type);
        }
    }

    static Identifier id(String type, Integer... turns) {
        return new Identifier(type, Role.UNCHANGED, turns);
    }

    static Identifier previous(String type, Integer... turns) {
        return new Identifier(type, Role.PREVIOUS, turns);
    }

    static Identifier replacement(String type, Integer... turns) {
        return new Identifier(type, Role.REPLACEMENT, turns);
    }

    private static final Set<String> NUMBER_TYPES = Set.of("PHONE", "RG", "DOCUMENT", "PASSPORT", "DRIVER_LICENSE");

    private record Occurrence(String type, int turn) {}

    private final Map<Occurrence, Identifier> pending = new HashMap<>();
    private final List<Identifier> ids = new ArrayList<>();
    int refused;
    int committed;
    int incompleteCommitted;

    TurnIdentifiers(Identifier... annotations) {
        for (var id : annotations) {
            assertThat(id.turns).isNotEmpty().isSorted();
            for (int turn : id.turns) {
                var key = new Occurrence(id.type, turn);
                assertThat(pending).as("duplicate annotation").doesNotContainKey(key);
                pending.put(key, id);
            }
            ids.add(id);
        }
    }

    void add(Corpus.Example row, List<String> owners, Corpus.Mask mask, boolean accepted) {
        if (accepted) {
            committed++;
            if (mask.exposedUnits() > 0) {
                incompleteCommitted++;
            }
        }
        else {
            refused++;
        }
        for (int i = 0; i < row.expected().size(); i++) {
            var hit = row.expected().get(i);
            if (hit.type().equals("PERSON")) {
                continue;
            }
            var id = pending.remove(new Occurrence(hit.type(), row.line()));
            assertThat(id).as("identifier for %s in %s", hit.type(), row).isNotNull();
            assertThat(owners.get(i).endsWith("!")).as("correction in %s", row)
                    .isEqualTo(id.role == Role.REPLACEMENT && id.turns.getFirst() == row.line());
            if (mask.fullyCovered().contains(hit)) {
                id.covered++;
            }
        }
    }

    void include(TurnIdentifiers thread) {
        assertThat(thread.pending.keySet()).as("unused annotations").isEmpty();
        ids.addAll(thread.ids);
        refused += thread.refused;
        committed += thread.committed;
        incompleteCommitted += thread.incompleteCommitted;
    }

    record Coverage(int complete, int total, int coveredMentions, int mentions) {
        String ratio() {
            return complete + "/" + total;
        }
    }

    private Coverage count(Predicate<Identifier> selected) {
        int complete = 0, total = 0, covered = 0, mentions = 0;
        for (var id : ids) {
            if (selected.test(id)) {
                total++;
                if (id.covered == id.turns.size()) {
                    complete++;
                }
                covered += id.covered;
                mentions += id.turns.size();
            }
        }
        return new Coverage(complete, total, covered, mentions);
    }

    Coverage all() {
        return count(id -> true);
    }

    Coverage repeated() {
        return count(Identifier::repeated);
    }

    Coverage repeatedContacts() {
        return count(id -> id.repeated() && (id.type.equals("EMAIL") || id.type.equals("PHONE")));
    }

    Coverage previousNumbers() {
        return count(id -> id.number() && id.role == Role.PREVIOUS);
    }

    Coverage replacementNumbers() {
        return count(id -> id.number() && id.role == Role.REPLACEMENT);
    }

    @Override
    public String toString() {
        var all = all();
        return "identifiersFullyCovered=" + all.ratio() + " identifierMentions=" + all.coveredMentions + "/" + all.mentions
                + " repeatedIdentifiers=" + repeated().ratio() + " repeatedContacts=" + repeatedContacts().ratio()
                + " previousNumbers=" + previousNumbers().ratio() + " replacementNumbers=" + replacementNumbers().ratio()
                + " refusedPositives=" + refused + " incompleteCommitted=" + incompleteCommitted + "/" + committed;
    }
}
