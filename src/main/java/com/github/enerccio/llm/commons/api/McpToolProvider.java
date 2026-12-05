package com.github.enerccio.llm.commons.api;

import java.util.List;

/**
 * The tools an application offers on its MCP endpoint ({@link McpServer}), a Spring bean of the application. Asked for each call of
 * the endpoint, in the request context of the key's user.
 */
public interface McpToolProvider {

    /** The tools. */
    List<McpTool> tools() throws Exception;

    /** What the agent should know about the tools as a whole (the {@code instructions} of {@code initialize}), null for nothing. */
    default String instructions() {
        return null;
    }
}
