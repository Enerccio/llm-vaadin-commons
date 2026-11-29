package com.github.enerccio.llm.commons.domain.service.agent;

/**
 * A file operation of an agent that did not happen. The message is written for the model and is the only thing of the
 * exception that may reach it: it names virtual paths only, never a real path of the server. The cause, when there is
 * one, is for the log.
 */
public class VirtualFileException extends RuntimeException {

    /** A file operation refused, with a message for the model. */
    public VirtualFileException(String message) {
        super(message);
    }

    /** A file operation that failed, with its cause. */
    public VirtualFileException(String message, Throwable cause) {
        super(message, cause);
    }

}
