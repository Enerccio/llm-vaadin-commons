package com.github.enerccio.llm.commons.domain.components;

/**
 * What a tokenizer answered to a test: the number of tokens, or the reason it did not.
 */
public record TokenizerProbe(String name, Long tokens, String error) {

    /** Whether the test counted the tokens. */
    public boolean worked() {
        return tokens != null;
    }
}
