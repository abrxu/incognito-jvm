package example.reference;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.nio.ByteBuffer;

import incognito.springai.DispatchRejectedException;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.context.annotation.Profile;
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
@Profile("messages")
class MessageController {

    private static final int MAX_BYTES = 16 * 1024;
    private final ChatClient client;

    MessageController(ChatClient.Builder builder) {
        this.client = builder.build();
    }

    @PostMapping(path = "/messages/chat", consumes = MediaType.TEXT_PLAIN_VALUE, produces = MediaType.TEXT_PLAIN_VALUE)
    String chat(InputStream body) throws IOException {
        return client.prompt().user(message(body)).call().content();
    }

    @PostMapping(path = "/messages/stream", consumes = MediaType.TEXT_PLAIN_VALUE,
            produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    Flux<ServerSentEvent<String>> stream(InputStream body) throws IOException {
        return client.prompt().user(message(body)).stream().content().map(text -> ServerSentEvent.builder(text).build());
    }

    @ExceptionHandler
    ResponseEntity<Void> rejected(DispatchRejectedException failure) {
        var status = switch (failure.reason()) {
            case NO_DETECTIONS, REVIEW_DENIED -> HttpStatus.UNPROCESSABLE_ENTITY;
            case DETECTION_OVERLOADED, DETECTION_FAILED, REVIEW_FAILED -> HttpStatus.SERVICE_UNAVAILABLE;
        };
        return ResponseEntity.status(status).build();
    }

    private static String message(InputStream body) throws IOException {
        var bytes = body.readNBytes(MAX_BYTES + 1);
        if (bytes.length > MAX_BYTES) {
            throw new ResponseStatusException(HttpStatus.PAYLOAD_TOO_LARGE);
        }
        try {
            return StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(bytes)).toString();
        }
        catch (CharacterCodingException invalid) {
            throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY);
        }
    }
}
