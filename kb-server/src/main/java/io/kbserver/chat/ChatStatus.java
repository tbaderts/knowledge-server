package io.kbserver.chat;

/** {@code GET /api/kb/chat/status}: whether chat answers, through which provider and model, and why not. */
public record ChatStatus(boolean available, String provider, String model, String reason) {
}
