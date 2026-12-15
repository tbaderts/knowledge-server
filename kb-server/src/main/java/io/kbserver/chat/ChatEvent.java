package io.kbserver.chat;

import java.util.List;

/**
 * One server-sent event of a chat answer: text deltas and tool calls, then exactly one
 * {@link Done} or {@link Error}. {@link #event()} is the SSE event name; the record components are
 * the event's JSON data.
 */
public sealed interface ChatEvent {

    String event();

    /** A piece of the answer text. */
    record Text(String text) implements ChatEvent {
        public String event() {
            return "text";
        }
    }

    /** The model called the knowledge base tool {@code name}. */
    record Tool(String name) implements ChatEvent {
        public String event() {
            return "tool";
        }
    }

    /** The answer is complete: the documents the tools found or read, and whether the step limit cut it short. */
    record Done(List<String> sources, boolean incomplete) implements ChatEvent {
        public String event() {
            return "done";
        }
    }

    /** The answer failed; the message is readable by a user. */
    record Error(String message) implements ChatEvent {
        public String event() {
            return "error";
        }
    }
}
