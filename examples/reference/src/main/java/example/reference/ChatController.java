package example.reference;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.regex.Pattern;

import incognito.springai.DispatchRejectedException;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.codec.ServerSentEvent;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;
import reactor.core.publisher.Flux;

@RestController
class ChatController {

    private static final int MAX_BYTES = 64;
    private static final Pattern SYNTHETIC_EMAIL = Pattern.compile("desk[0-9]{1,4}@example[.]org");
    private final ChatClient client;

    ChatController(ChatClient.Builder builder) {
        this.client = builder.build();
    }

    @PostMapping(path = "/chat", consumes = MediaType.TEXT_PLAIN_VALUE, produces = MediaType.TEXT_PLAIN_VALUE)
    String chat(InputStream body) throws IOException {
        return client.prompt().user(email(body)).call().content();
    }

    @PostMapping(path = "/stream", consumes = MediaType.TEXT_PLAIN_VALUE, produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    Flux<ServerSentEvent<String>> stream(InputStream body) throws IOException {
        return client.prompt().user(email(body)).stream().content().map(text -> ServerSentEvent.builder(text).build());
    }

    @ExceptionHandler
    ResponseEntity<Void> rejected(DispatchRejectedException failure) {
        var status = switch (failure.reason()) {
            case NO_DETECTIONS, REVIEW_DENIED -> HttpStatus.UNPROCESSABLE_ENTITY;
            case DETECTION_OVERLOADED, DETECTION_FAILED, REVIEW_FAILED -> HttpStatus.SERVICE_UNAVAILABLE;
        };
        return ResponseEntity.status(status).build();
    }

    private static String email(InputStream body) throws IOException {
        var bytes = body.readNBytes(MAX_BYTES + 1);
        if (bytes.length > MAX_BYTES) {
            throw new ResponseStatusException(HttpStatus.PAYLOAD_TOO_LARGE);
        }
        var text = new String(bytes, StandardCharsets.US_ASCII);
        if (!SYNTHETIC_EMAIL.matcher(text).matches()) {
            throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY);
        }
        return text;
    }
}
