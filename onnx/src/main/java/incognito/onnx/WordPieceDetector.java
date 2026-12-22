package incognito.onnx;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.function.IntUnaryOperator;

import ai.onnxruntime.OnnxTensor;
import ai.onnxruntime.OrtEnvironment;
import ai.onnxruntime.OrtException;
import ai.onnxruntime.OrtSession;
import incognito.Detector;

abstract class WordPieceDetector implements Detector, AutoCloseable {

    private final List<String> types;
    private final boolean usesSegments;
    private final CasedWordPiece tokenizer;
    private final OrtEnvironment environment;
    private final OrtSession session;
    private final Detector hybrid = Detector.combine(this::infer, Detector.baseline());
    private final InferenceGate gate;
    private final int intraOpThreads;

    WordPieceDetector(Path directory, String filename, String vocabularyHash, String modelHash,
            List<String> types, boolean usesSegments, InferenceLimits limits, InferenceObserver observer) {
        this.gate = new InferenceGate(limits, observer);
        this.intraOpThreads = limits.intraOpThreads();
        this.types = List.copyOf(types);
        this.usesSegments = usesSegments;
        try {
            var vocabulary = directory.resolve("vocab.txt");
            var weights = directory.resolve(filename);
            verify(vocabulary, vocabularyHash);
            verify(weights, modelHash);
            tokenizer = new CasedWordPiece(Files.readAllLines(vocabulary));
            environment = OrtEnvironment.getEnvironment();
            try (var options = new OrtSession.SessionOptions()) {
                options.setIntraOpNumThreads(intraOpThreads);
                // Avoid U8S8 saturation on AVX2/AVX-512 CPUs without VNNI.
                options.addConfigEntry("session.x64quantprecision", "1");
                session = environment.createSession(weights.toString(), options);
            }
        }
        catch (IOException ex) {
            throw new UncheckedIOException("Cannot load local model", ex);
        }
        catch (OrtException ex) {
            throw new IllegalStateException("Cannot start local inference", ex);
        }
    }

    private static void verify(Path path, String expected) throws IOException {
        try (var input = Files.newInputStream(path)) {
            var digest = MessageDigest.getInstance("SHA-256");
            byte[] buffer = new byte[65536];
            int length;
            while ((length = input.read(buffer)) != -1) {
                digest.update(buffer, 0, length);
            }
            if (!HexFormat.of().formatHex(digest.digest()).equals(expected)) {
                throw new IllegalArgumentException("Unexpected local artifact");
            }
        }
        catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException(ex);
        }
    }

    @Override
    public List<Hit> detect(String text) {
        return gate.run(() -> filter(text, hybrid.detect(text)));
    }

    List<Hit> filter(String text, List<Hit> hits) {
        return hits;
    }

    /** Configured intra-op thread count for this session, including the calling thread. */
    public int intraOpThreads() {
        return intraOpThreads;
    }

    public int activeInferences() {
        return gate.active();
    }

    public int pendingInferences() {
        return gate.pending();
    }

    private List<Hit> infer(String text) {
        var pieces = tokenizer.encode(text);
        if (pieces.isEmpty()) {
            return List.of();
        }
        long[][] ids = new long[1][pieces.size() + 2];
        ids[0][0] = tokenizer.special("[CLS]");
        for (int i = 0; i < pieces.size(); i++) {
            ids[0][i + 1] = pieces.get(i).id();
        }
        ids[0][pieces.size() + 1] = tokenizer.special("[SEP]");
        long[][] mask = new long[1][ids[0].length];
        Arrays.fill(mask[0], 1);
        try (var tokens = OnnxTensor.createTensor(environment, ids);
             var attention = OnnxTensor.createTensor(environment, mask);
             var segments = usesSegments ? OnnxTensor.createTensor(environment, new long[1][ids[0].length]) : null;
             var output = session.run(usesSegments
                     ? Map.of("input_ids", tokens, "attention_mask", attention, "token_type_ids", segments)
                     : Map.of("input_ids", tokens, "attention_mask", attention))) {
            if (!(output.get(0).getValue() instanceof float[][][] logits) || logits.length != 1) {
                throw new IllegalStateException("Invalid prediction tensor");
            }
            var hits = predictions(pieces, logits[0]);
            return refineLeadingName(text, pieces.getFirst(), logits[0][1], hits)
                    .stream().map(hit -> nameBounds(text, hit)).toList();
        }
        catch (OrtException ex) {
            throw new IllegalStateException("local inference failed", ex);
        }
    }

    List<Hit> predictions(List<CasedWordPiece.Piece> pieces, float[][] logits) {
        return decode(pieces, logits, types);
    }

    // Decode validates all scores first. Row zero belongs to the leading special token.
    List<Hit> refineLeadingName(String text, CasedWordPiece.Piece first, float[] scores, List<Hit> hits) {
        return hits;
    }

    static Hit nameBounds(String text, Hit hit) {
        if (!hit.type().equals("PERSON")) {
            return hit;
        }
        int start = hit.start();
        int end = hit.end();
        if ("“«\"".indexOf(text.charAt(start)) >= 0) {
            start++;
        }
        if ("”»\"".indexOf(text.charAt(end - 1)) >= 0) {
            end--;
        }
        return start < end && (start != hit.start() || end != hit.end()) ? new Hit(hit.type(), start, end) : hit;
    }

    static List<Hit> decode(List<CasedWordPiece.Piece> pieces, float[][] logits, List<String> types) {
        return decode(pieces, logits, types, types.size() * 2 + 1, IntUnaryOperator.identity());
    }

    static List<Hit> decode(List<CasedWordPiece.Piece> pieces, float[][] logits, List<String> types,
            int labels, IntUnaryOperator toBio) {
        if (logits.length != pieces.size() + 2) {
            throw new IllegalStateException("Invalid prediction length");
        }
        var hits = new ArrayList<Hit>();
        boolean open = false;
        for (int i = 0; i < pieces.size(); i++) {
            var piece = pieces.get(i);
            var scores = logits[i + 1];
            if (scores.length != labels) {
                throw new IllegalStateException("Invalid label count");
            }
            int best = 0;
            for (int j = 0; j < scores.length; j++) {
                if (!Float.isFinite(scores[j])) {
                    throw new IllegalStateException("Invalid local scores");
                }
                if (scores[j] > scores[best]) {
                    best = j;
                }
            }
            best = toBio.applyAsInt(best);
            if (best == 0) {
                open = false;
                continue;
            }
            String type = types.get((best - 1) / 2);
            int tag = (best - 1) % 2;
            if (!hits.isEmpty() && hits.getLast().end() > piece.start()) {
                continue;
            }
            if (open && tag == 1 && hits.getLast().type().equals(type)) {
                hits.add(new Hit(type, hits.removeLast().start(), piece.end()));
            }
            else {
                hits.add(new Hit(type, piece.start(), piece.end()));
            }
            open = true;
        }
        return List.copyOf(hits);
    }

    @Override
    public void close() {
        gate.close(this::closeSession);
    }

    private void closeSession() {
        try {
            session.close();
        }
        catch (OrtException ex) {
            throw new IllegalStateException("Cannot release local model", ex);
        }
    }
}
