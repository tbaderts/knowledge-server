package io.kbserver.docs;

/** The requested path names no document in the configured knowledge repositories, or leads outside them. */
public class DocumentNotFoundException extends IllegalArgumentException {

    public DocumentNotFoundException(String requested) {
        super("Document not found in the configured knowledge repositories: " + requested);
    }
}
