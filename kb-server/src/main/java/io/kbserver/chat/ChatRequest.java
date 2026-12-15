package io.kbserver.chat;

import java.util.List;

/** The body of {@code POST /api/kb/chat}: the conversation, ending with the new question. */
public record ChatRequest(List<ChatMessage> messages) {
}
