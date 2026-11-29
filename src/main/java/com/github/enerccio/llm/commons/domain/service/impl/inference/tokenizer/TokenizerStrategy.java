package com.github.enerccio.llm.commons.domain.service.impl.inference.tokenizer;

import com.github.enerccio.llm.commons.domain.model.impl.AI;

/** A way to count the tokens of a text for an AI. */
public interface TokenizerStrategy {

    /** The tokens the text takes for the AI; throws when the way does not work for it. */
    long countTokens(AI ai, String text) throws Exception;

    /** The name of the way, for the settings and the log. */
    String getName();
}