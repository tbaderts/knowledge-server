package io.kbserver.index;

/** The provider refuses the request as configured (key, credit, model or data policy): trying again cannot help. */
class EmbeddingRejectedException extends IllegalStateException {

    EmbeddingRejectedException(String message) {
        super(message);
    }
}
