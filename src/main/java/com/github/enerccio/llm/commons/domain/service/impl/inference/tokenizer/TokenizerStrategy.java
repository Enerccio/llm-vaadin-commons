package com.github.enerccio.llm.commons.domain.service.impl.inference.tokenizer;

import com.github.enerccio.llm.commons.domain.model.impl.AI;

public interface TokenizerStrategy {

    long countTokens(AI ai, String text) throws Exception;

    String getName();
}