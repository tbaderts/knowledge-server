package io.kbserver.chat;

/** One message of a chat conversation as the client sends it: {@code user} or {@code assistant}. */
public record ChatMessage(String role, String content) {

    public static final String USER = "user";
    public static final String ASSISTANT = "assistant";
}
