package io.kbserver.index;

/** The provider works but does not take these texts, e.g. because one is too long: others may still pass. */
class RefusedTextsException extends IllegalStateException {

    RefusedTextsException(String message) {
        super(message);
    }
}
