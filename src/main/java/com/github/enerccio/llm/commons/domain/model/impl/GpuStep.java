package com.github.enerccio.llm.commons.domain.model.impl;

import com.github.enerccio.llm.commons.domain.model.BaseEntity;
import com.github.enerccio.llm.commons.domain.model.converter.EncryptedStringConverter;
import jakarta.persistence.*;

/**
 * An HTTP request made when a {@link GpuLock} takes a GPU or gives it to another lock: load a model, unload it, start or stop a
 * container. Several locks can use one step (the "unload the language model" request is usually the same for all of them).
 * Set up by the administrator, so private addresses are allowed.
 */
@Entity
@Table(name = "gpu_steps")
public class GpuStep extends BaseEntity {

    public static final int DEFAULT_TIMEOUT_SECONDS = 60;
    public static final int MAX_TIMEOUT_SECONDS = 600;
    public static final int MAX_WAIT_SECONDS = 300;

    @Column(nullable = false)
    private String name = "";

    @Column(nullable = false, length = 2000)
    private String url = "";

    @Column(nullable = false, length = 16)
    private String method = "POST";

    /** One header per line, {@code Name: value}; encrypted (usually holds a bearer key). */
    @Lob
    @Convert(converter = EncryptedStringConverter.class)
    private String headers;

    @Lob
    private String body;

    /** How long the answer may take, in seconds; 0 for {@link #DEFAULT_TIMEOUT_SECONDS}. */
    private int timeoutSeconds;

    /** How long to wait after the answer, in seconds (a server that is still busy after it said yes). */
    private int waitSeconds;

    /** The name of the step. */
    public String getName() {
        return name;
    }

    /** Sets the name of the step. */
    public void setName(String name) {
        this.name = name;
    }

    /** The URL the step calls. */
    public String getUrl() {
        return url;
    }

    /** Sets the URL the step calls. */
    public void setUrl(String url) {
        this.url = url;
    }

    /** The HTTP method of the call, {@code POST} when not set. */
    public String getMethod() {
        return method == null || method.isBlank() ? "POST" : method;
    }

    /** Sets the HTTP method of the call. */
    public void setMethod(String method) {
        this.method = method;
    }

    /** The headers of the call, one per line ({@code Name: value}), stored encrypted. */
    public String getHeaders() {
        return headers;
    }

    /** Sets the headers of the call. */
    public void setHeaders(String headers) {
        this.headers = headers;
    }

    /** The body of the call, {@code null} for none. */
    public String getBody() {
        return body;
    }

    /** Sets the body of the call. */
    public void setBody(String body) {
        this.body = body;
    }

    /** How long the answer may take, in seconds; 0 for the default. */
    public int getTimeoutSeconds() {
        return timeoutSeconds;
    }

    /** Sets how long the answer may take, in seconds. */
    public void setTimeoutSeconds(int timeoutSeconds) {
        this.timeoutSeconds = timeoutSeconds;
    }

    /** The time the answer may take: the default when none is set, never more than {@link #MAX_TIMEOUT_SECONDS}. */
    public int effectiveTimeoutSeconds() {
        return timeoutSeconds <= 0 ? DEFAULT_TIMEOUT_SECONDS : Math.min(timeoutSeconds, MAX_TIMEOUT_SECONDS);
    }

    /** How long to wait after the answer, in seconds. */
    public int getWaitSeconds() {
        return waitSeconds;
    }

    /** Sets how long to wait after the answer, in seconds. */
    public void setWaitSeconds(int waitSeconds) {
        this.waitSeconds = waitSeconds;
    }

    /** The time to wait after the answer, from 0 to {@link #MAX_WAIT_SECONDS}. */
    public int effectiveWaitSeconds() {
        return Math.max(0, Math.min(waitSeconds, MAX_WAIT_SECONDS));
    }
}
