package dev.formz.core;

/** A problem with user-supplied content. The message is shown to the player as is. */
public class FormzException extends Exception {
    private static final long serialVersionUID = 1L;

    public FormzException(String message) {
        super(message);
    }

    public FormzException(String message, Throwable cause) {
        super(message, cause);
    }
}
