package io.kbserver.chat;

/** The chat's system prompt: answer from the knowledge base, through its tools, and cite what was used. */
public final class ChatPrompts {

    private ChatPrompts() {
    }

    public static String system() {
        return String.join(" ",
                "You answer questions about a knowledge base of Markdown documents.",
                "Always search the knowledge base with your tools before answering, and read the relevant documents"
                        + " when you need their content or are asked for a summary.",
                "Answer only from what the tools returned; if nothing relevant is found, say so instead of guessing.",
                "Cite the documents you used by the path the tools return (repository/path.md).",
                "Be concise; use Markdown.");
    }
}
