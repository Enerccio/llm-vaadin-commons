package com.github.enerccio.llm.commons.domain.service;

/**
 * An extension was not loaded because it doesn't fit this version of the application. The message is the verification
 * report.
 */
public class ExtensionVerificationException extends Exception {

    private final String extension;

    /** The extension JAR was refused with this verification report. */
    public ExtensionVerificationException(String extension, String report) {
        super(report);
        this.extension = extension;
    }

    /**
     * Name of the extension JAR.
     */
    public String getExtension() {
        return extension;
    }

    /** The verification report, the same as the message. */
    public String getReport() {
        return getMessage();
    }
}
