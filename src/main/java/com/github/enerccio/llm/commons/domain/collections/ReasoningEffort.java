package com.github.enerccio.llm.commons.domain.collections;

/**
 * How much the model may think before it answers, for the models that take a reasoning effort. {@link #CUSTOM} sends
 * the text of the AI's custom reasoning effort ({@code AI.getCustomReasoningEffort()}) as it is, for a model that takes
 * other values (xhigh, off...); only OpenAI-compatible AIs send it, the other providers use their default.
 */
public enum ReasoningEffort {

    NONE, LOW, MEDIUM, HIGH, CUSTOM

}
