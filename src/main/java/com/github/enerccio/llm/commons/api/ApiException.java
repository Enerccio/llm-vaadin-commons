package com.github.enerccio.llm.commons.api;

/**
 * A call of the API that ends with the status and the message, thrown by the handlers of {@link ApiDispatcher}.
 */
public class ApiException extends RuntimeException {

    private final int status;

    /** A failure that the API answers with this HTTP status and message. */
    public ApiException(int status, String message) {
        super(message);
        this.status = status;
    }

    /** The HTTP status of the answer. */
    public int getStatus() {
        return status;
    }
}
