package com.github.enerccio.llm.commons.bound;

/** Told when a session of the container is closed (see {@link SessionManager#addSessionCloseListener}). */
public interface SessionCloseListener {

    /** The session is closed. */
    void onSessionClose(SessionInformation sessionInformation);

}
