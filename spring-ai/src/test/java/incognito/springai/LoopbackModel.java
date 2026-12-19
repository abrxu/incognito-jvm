package incognito.springai;

import java.time.Duration;
import java.util.List;

import com.sun.net.httpserver.HttpServer;
import io.micrometer.observation.ObservationRegistry;
import org.springframework.ai.openai.OpenAiChatModel;
import org.springframework.ai.openai.setup.OpenAiSetup;

final class LoopbackModel {
    private LoopbackModel() {}

    static OpenAiChatModel create(HttpServer server) {
        var client = OpenAiSetup.setupSyncClient("http://127.0.0.1:" + server.getAddress().getPort() + "/v1",
                "loopback-only", null, null, null, null, false, false, null, Duration.ofSeconds(5),
                0, null, null, ObservationRegistry.NOOP, null, List.of());
        return OpenAiChatModel.builder().openAiClient(client).openAiClientAsync(client.async()).build();
    }
}
