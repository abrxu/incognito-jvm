package incognito.setup;

import java.io.IOException;
import java.io.OutputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.Map;
import java.util.stream.Collectors;

import com.fasterxml.jackson.databind.ObjectMapper;

public final class ModelSetup {

    private static final String USAGE = "Usage: ModelSetup DIRECTORY pii-br|pii-distilbert-en --offline=true|false";
    private static final String VOCAB = "vocab.txt";
    private static final String ENGLISH_VOCAB_HASH = "eeaa9875b23b04b4c54ef759d03db9d1ba1554838f8fb26c5d96fa551df93d02";

    private ModelSetup() {}

    public static void main(String[] args) throws Exception {
        if (args.length != 3 || args[0].isBlank()) {
            throw new IllegalArgumentException(USAGE);
        }
        var name = args[1];
        var directory = Path.of(args[0]).toAbsolutePath().normalize();
        var spec = model(name);
        switch (args[2]) {
            case "--offline=false" -> install(directory, spec, ModelSetup::download);
            case "--offline=true" -> {
                if (!cached(directory, spec)) {
                    throw new IOException("Model missing in offline mode");
                }
            }
            default -> throw new IllegalArgumentException(USAGE);
        }
        System.out.println("Verified " + name + " weights and vocabulary.");
    }

    record Model(String repository, String revision, String weights, String weightsHash,
            String tokenizer, String tokenizerHash, String vocabularyHash) {

        URI resolve(String file) {
            return URI.create("https://huggingface.co/" + repository + "/resolve/" + revision + "/" + file);
        }
    }

    static Model model(String name) {
        return switch (name) {
            case "pii-br" -> new Model("brennocm/PII-BR", "42f9202e1431c0daf8f1a8e7ab98db9097a3c280",
                    "model_int8.onnx", "70ddf90720a1275fe66be7c9122ec5fc6163e769d3335e08b28e5af0abf71b63",
                    "tokenizer.json", "ae94988a28fa11fafe67a906e4fb193773779b009aa383c4d218ca649819a0c9",
                    "69c28584c67a0e5018f85ca734aa272cc38e26b5dd0d33fffa28059299f21707");
            case "pii-distilbert-en" -> new Model("ChadTollison/pii-distilbert-v5", "65dff25ab51fd09349796ef93223d0f88e9a8951",
                    "model_quantized.onnx", "d4b83e05c192ef949fb84889afbbf9b321d0ca580e9b82f509c913867f3755ac",
                    VOCAB, ENGLISH_VOCAB_HASH, ENGLISH_VOCAB_HASH);
            default -> throw new IllegalArgumentException(USAGE);
        };
    }

    @FunctionalInterface
    interface Download {
        void fetch(URI source, Path target) throws IOException, InterruptedException;
    }

    private static boolean cached(Path target, Model model) throws IOException {
        if (Files.notExists(target, LinkOption.NOFOLLOW_LINKS)) {
            return false;
        }
        if (!Files.isDirectory(target, LinkOption.NOFOLLOW_LINKS)) {
            throw new IOException("Expected a model directory: " + target);
        }
        try (var entries = Files.list(target)) {
            if (entries.findAny().isEmpty()) {
                return false;
            }
        }
        verify(target.resolve(model.weights()), model.weightsHash());
        verify(target.resolve(VOCAB), model.vocabularyHash());
        return true;
    }

    static void install(Path directory, Model model, Download download) throws IOException, InterruptedException {
        var target = directory.toAbsolutePath().normalize();
        if (cached(target, model)) {
            return;
        }
        Files.createDirectories(target.getParent());
        var staging = Files.createTempDirectory(target.getParent(), ".incognito-");
        var weights = staging.resolve(model.weights());
        var tokenizer = staging.resolve(model.tokenizer());
        var vocabulary = staging.resolve(VOCAB);
        try {
            download.fetch(model.resolve("onnx/" + model.weights()), weights);
            verify(weights, model.weightsHash());
            download.fetch(model.resolve(model.tokenizer()), tokenizer);
            verify(tokenizer, model.tokenizerHash());
            if (!tokenizer.equals(vocabulary)) {
                extractVocabulary(tokenizer, vocabulary);
                verify(vocabulary, model.vocabularyHash());
                Files.delete(tokenizer);
            }
            publish(staging, target, model);
        }
        finally {
            Files.deleteIfExists(weights);
            Files.deleteIfExists(tokenizer);
            Files.deleteIfExists(vocabulary);
            Files.deleteIfExists(staging);
        }
    }

    private static void publish(Path staging, Path target, Model model) throws IOException {
        try {
            Files.move(staging, target, StandardCopyOption.ATOMIC_MOVE);
        }
        catch (IOException ex) {
            if (!cached(target, model)) {
                throw ex;
            }
        }
    }

    private static void download(URI source, Path target) throws IOException, InterruptedException {
        System.out.println("Downloading " + target.getFileName());
        var request = HttpRequest.newBuilder(source).timeout(Duration.ofMinutes(10)).build();
        try (var client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(30))
                .followRedirects(HttpClient.Redirect.NORMAL).build()) {
            var result = client.send(request, HttpResponse.BodyHandlers.ofFile(target));
            if (result.statusCode() != 200) {
                throw new IOException("Download failed for " + target.getFileName() + " (HTTP " + result.statusCode() + ")");
            }
        }
    }

    private static void verify(Path file, String expected) throws IOException {
        if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) {
            throw new IOException("Missing or invalid file in model directory: " + file.getFileName());
        }
        try (var input = new DigestInputStream(Files.newInputStream(file), MessageDigest.getInstance("SHA-256"))) {
            input.transferTo(OutputStream.nullOutputStream());
            if (!HexFormat.of().formatHex(input.getMessageDigest().digest()).equals(expected)) {
                throw new IOException("Unexpected SHA-256 for " + file.getFileName());
            }
        }
        catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException(ex);
        }
    }

    private static void extractVocabulary(Path tokenizer, Path vocabulary) throws IOException {
        var words = new ObjectMapper().readTree(tokenizer.toFile()).at("/model/vocab").properties();
        var tokens = words.stream().sorted(Comparator.comparingInt(word -> word.getValue().intValue()))
                .map(Map.Entry::getKey).collect(Collectors.joining("\n", "", "\n"));
        Files.writeString(vocabulary, tokens);
    }
}
