package com.github.enerccio.llm.commons.bound;

/** Work run for a session of a user, see {@link SessionManager#runForUsers}. */
public interface RunInSession {
		
	/** Runs the work for the session. */
	void run(SessionInformation sessionInfo);
		
}