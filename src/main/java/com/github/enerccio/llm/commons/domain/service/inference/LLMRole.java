package com.github.enerccio.llm.commons.domain.service.inference;

public enum LLMRole {

    SYSTEM, ASSISTANT, USER,
    /** Result of a function the assistant called, see {@link LLMChatMessage#ofToolResult}. */
    TOOL

}
