package com.github.enerccio.llm.commons.domain.service.function;

/**
 * A function call of the model that could not be carried out. The message is written for the model (it is sent back
 * as the function's result so that it can correct itself), so it says what was wrong with the call, not where in the
 * code.
 */
public class FunctionCallException extends RuntimeException {

    /** Why the call of a function failed. */
    public enum Kind {
        /** No function of that name is bound. */
        UNKNOWN_FUNCTION,
        /** The arguments are not JSON, miss a required one or do not fit the parameter type. */
        INVALID_ARGUMENTS,
        /** The Java method threw. */
        FAILED
    }

    private final Kind kind;

    /** A failed call of the kind. */
    public FunctionCallException(Kind kind, String message) {
        super(message);
        this.kind = kind;
    }

    /** A failed call of the kind, with its cause. */
    public FunctionCallException(Kind kind, String message, Throwable cause) {
        super(message, cause);
        this.kind = kind;
    }

    /** Why the call failed. */
    public Kind getKind() {
        return kind;
    }

}
