package incognito.setup;

import java.io.IOException;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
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
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.stream.Collectors;

import com.fasterxml.jackson.databind.ObjectMapper;

public final class ModelSetup {

    private static final String USAGE = """
            Usage: ModelSetup --recommended|--model=NAME [--offline=true|false]
               or: ModelSetup DIRECTORY NAME --offline=true|false
            NAME must be pii-br, pii-distilbert-en or ner-es""";
    private static final String VOCAB = "vocab.txt";
    private static final String ENGLISH_VOCAB_HASH = "eeaa9875b23b04b4c54ef759d03db9d1ba1554838f8fb26c5d96fa551df93d02";
    private static final String SPANISH_VOCAB_HASH = "fe0fda7c425b48c516fc8f160d594c8022a0808447475c1a7c6d6479763f310c";

    private ModelSetup() {}

    public static void main(String[] args) throws Exception {
        if (args.length == 3 && !args[0].isBlank() && !args[0].startsWith("--")) {
            setup(args[1], Path.of(args[0]), offline(args[2]));
            return;
        }
        if (args.length < 1 || args.length > 2) {
            throw new IllegalArgumentException(USAGE);
        }
        boolean offline = args.length == 2 && offline(args[1]);
        if ("--recommended".equals(args[0])) {
            setup("pii-br", null, offline);
            setup("pii-distilbert-en", null, offline);
        }
        else if (args[0].startsWith("--model=")) {
            setup(args[0].substring("--model=".length()), null, offline);
        }
        else {
            throw new IllegalArgumentException(USAGE);
        }
    }

    private static boolean offline(String option) {
        return switch (option) {
            case "--offline=false" -> false;
            case "--offline=true" -> true;
            default -> throw new IllegalArgumentException(USAGE);
        };
    }

    private static void setup(String name, Path directory, boolean offline) throws IOException, InterruptedException {
        var target = provision(name, directory, offline);
        System.out.println("Verified " + name + " weights and vocabulary at " + target);
    }

    /**
     * Install or verify one pinned model and return its directory. A null directory uses
     * the per-model cache under the current user's home. Offline mode never writes files.
     */
    public static Path provision(String name, Path directory, boolean offline) throws IOException, InterruptedException {
        var spec = model(name);
        var target = target(name, directory);
        if (!offline) {
            install(target, spec, ModelSetup::download);
        }
        else if (!cached(target, spec)) {
            throw missing(name, target);
        }
        return target;
    }

    /**
     * Resolve the model directory at startup. Only "auto" permits a download.
     * An explicit offline directory may use symbolic links and need not allow listing.
     * On a cache hit the ONNX detector must verify the digests when it opens the files.
     * Use {@link #provision} for standalone verification.
     */
    public static Path resolve(String name, Path directory, String downloadMode) {
        return resolve(name, directory, downloadMode, ModelSetup::download);
    }

    static Path resolve(String name, Path directory, String downloadMode, Download download) {
        var spec = model(name);
        var target = target(name, directory);
        boolean auto = switch (downloadMode) {
            case "auto" -> true;
            case null -> false;
            case "offline" -> false;
            default -> throw new IllegalArgumentException("Set download-mode to offline or auto");
        };
        try {
            boolean available = !auto && directory != null
                    ? Files.isRegularFile(target.resolve(spec.weights())) && Files.isRegularFile(target.resolve(VOCAB))
                    : present(target, spec);
            if (!available) {
                if (!auto) {
                    throw missing(name, target);
                }
                install(target, spec, download);
            }
            return target;
        }
        catch (IOException ex) {
            throw new UncheckedIOException(ex);
        }
        catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while installing " + name, ex);
        }
    }

    private static IOException missing(String name, Path target) {
        return new IOException("Model missing in offline mode: " + name + " at " + target);
    }

    private static Path target(String name, Path directory) {
        if (directory == null) {
            var home = System.getProperty("user.home");
            if (home == null || home.isBlank()) {
                throw new IllegalStateException("Set a model directory when user.home is unavailable");
            }
            directory = Path.of(home, ".cache", "incognito", "models", name);
        }
        if (directory.toString().isBlank()) {
            throw new IllegalArgumentException("Expected a nonblank model directory");
        }
        return directory.toAbsolutePath().normalize();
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
            case "ner-es" -> new Model("onnx-community/bert-base-multilingual-cased-ner-hrl-ONNX",
                    "cfe67b1c1c4c91c1b26ac192955fc0971e62d8c8",
                    "model_quantized.onnx", "1213fdd405d295768b0d41d8214062f2f278f0e3acff6af67d8fd47360d2be0f",
                    VOCAB, SPANISH_VOCAB_HASH, SPANISH_VOCAB_HASH);
            default -> throw new IllegalArgumentException(USAGE);
        };
    }

    @FunctionalInterface
    interface Download {
        void fetch(URI source, Path target) throws IOException, InterruptedException;
    }

    private static boolean present(Path target, Model model) throws IOException {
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
        requireFile(target.resolve(model.weights()));
        requireFile(target.resolve(VOCAB));
        return true;
    }

    private static boolean cached(Path target, Model model) throws IOException {
        if (!present(target, model)) {
            return false;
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
        download(source, target, Duration.ofMinutes(10));
    }

    static void download(URI source, Path target, Duration timeout) throws IOException, InterruptedException {
        var request = HttpRequest.newBuilder(source).build();
        var client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(30))
                .followRedirects(HttpClient.Redirect.NORMAL).build();
        try {
            // On JDK 21 a request timeout alone does not cover a stalled response body.
            var transfer = client.sendAsync(request, headers -> {
                if (headers.statusCode() != 200) {
                    throw new UncheckedIOException(new IOException("Download failed for " + target.getFileName()
                            + " (HTTP " + headers.statusCode() + ")"));
                }
                return HttpResponse.BodySubscribers.ofFile(target);
            });
            try {
                transfer.get(timeout.toNanos(), TimeUnit.NANOSECONDS);
            }
            catch (TimeoutException ex) {
                throw new HttpTimeoutException("Download timed out for " + target.getFileName());
            }
            catch (ExecutionException ex) {
                if (ex.getCause() instanceof UncheckedIOException failure) {
                    throw failure.getCause();
                }
                if (ex.getCause() instanceof IOException failure) {
                    throw failure;
                }
                throw new IOException("Download failed for " + target.getFileName(), ex.getCause());
            }
            finally {
                if (!transfer.isDone()) {
                    transfer.cancel(true);
                }
            }
        }
        finally {
            client.shutdownNow();
        }
    }

    private static void requireFile(Path file) throws IOException {
        if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) {
            throw new IOException("Missing or invalid file in model directory: " + file.getFileName());
        }
    }

    private static void verify(Path file, String expected) throws IOException {
        requireFile(file);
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
