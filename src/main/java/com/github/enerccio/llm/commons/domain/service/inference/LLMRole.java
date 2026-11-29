package com.github.enerccio.llm.commons.domain.service.inference;

/** Who a message of a request is from. */
public enum LLMRole {

    SYSTEM, ASSISTANT, USER,
    /** Result of a function the assistant called, see {@link LLMChatMessage#ofToolResult}. */
    TOOL

}
