package io.kbserver.chat;

import java.util.List;

import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.codec.ServerSentEvent;
import org.springframework.web.bind.annotation.CrossOrigin;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import lombok.extern.slf4j.Slf4j;
import reactor.core.publisher.Flux;

/**
 * Chat over the knowledge base, for kb-explorer: {@code GET /api/kb/chat/status} and
 * {@code POST /api/kb/chat}, which streams the answer as server-sent events ({@code text},
 * {@code tool}, then one {@code done} or {@code error}). An invalid conversation is a 400 and an
 * unavailable chat a 503, both Problem+JSON and both before any model call.
 *
 * <p>Active with the profiles that run the web server, like the rest of the REST API.
 */
@Slf4j
@Profile({"local", "dev"})
@RestController
@RequestMapping("/api/kb/chat")
@CrossOrigin(origins = {"http://localhost:5173", "http://localhost:5174", "http://localhost:5175", "http://localhost:5176", "http://localhost:5177"})
public class ChatApiController {

    private final KnowledgeChatService chat;

    public ChatApiController(KnowledgeChatService chat) {
        this.chat = chat;
    }

    @GetMapping("/status")
    public ChatStatus status() {
        return chat.status();
    }

    @PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE,
            produces = {MediaType.TEXT_EVENT_STREAM_VALUE, MediaType.APPLICATION_PROBLEM_JSON_VALUE})
    public Flux<ServerSentEvent<ChatEvent>> chat(@RequestBody ChatRequest request) {
        List<ChatMessage> messages = validated(request);
        ChatStatus status = chat.status();
        if (!status.available()) {
            throw new ChatUnavailableException(status.reason());
        }
        log.info("[API] POST /api/kb/chat ({} messages)", messages.size());
        return chat.chat(messages).map(e -> ServerSentEvent.<ChatEvent>builder(e).event(e.event()).build());
    }

    private static List<ChatMessage> validated(ChatRequest request) {
        List<ChatMessage> messages = request == null ? null : request.messages();
        if (messages == null || messages.isEmpty()) {
            throw new ChatRequestException("messages must not be empty");
        }
        for (int i = 0; i < messages.size(); i++) {
            ChatMessage m = messages.get(i);
            String role = m == null ? null : m.role();
            if (!ChatMessage.USER.equals(role) && !ChatMessage.ASSISTANT.equals(role)) {
                throw new ChatRequestException("unknown role '" + role + "' in message " + (i + 1));
            }
        }
        ChatMessage last = messages.getLast();
        if (!ChatMessage.USER.equals(last.role())) {
            throw new ChatRequestException("the last message must be from the user");
        }
        if (last.content() == null || last.content().isBlank()) {
            throw new ChatRequestException("the question must not be blank");
        }
        return messages;
    }

    @ExceptionHandler(ChatRequestException.class)
    public ResponseEntity<ProblemDetail> invalid(ChatRequestException e) {
        log.info("[API] invalid chat request: {}", e.getMessage());
        return problem(HttpStatus.BAD_REQUEST, "Invalid chat request", e.getMessage());
    }

    @ExceptionHandler(ChatUnavailableException.class)
    public ResponseEntity<ProblemDetail> unavailable(ChatUnavailableException e) {
        log.info("[API] chat unavailable: {}", e.getMessage());
        return problem(HttpStatus.SERVICE_UNAVAILABLE, "Chat unavailable", e.getMessage());
    }

    private static ResponseEntity<ProblemDetail> problem(HttpStatus status, String title, String detail) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, detail);
        problem.setTitle(title);
        return ResponseEntity.status(status).contentType(MediaType.APPLICATION_PROBLEM_JSON).body(problem);
    }

    /** A conversation the endpoint does not accept (400). */
    static class ChatRequestException extends RuntimeException {
        ChatRequestException(String message) {
            super(message);
        }
    }

    /** Chat is off or has no model (503). */
    static class ChatUnavailableException extends RuntimeException {
        ChatUnavailableException(String message) {
            super(message);
        }
    }
}
