package com.github.enerccio.llm.commons.domain.service.impl.inference.tokenizer;

import com.github.enerccio.llm.commons.domain.model.impl.AI;
import com.knuddels.jtokkit.Encodings;
import com.knuddels.jtokkit.api.Encoding;
import com.knuddels.jtokkit.api.EncodingRegistry;
import com.knuddels.jtokkit.api.ModelType;

/** Counts the tokens locally with JTokkit (the encoding of GPT-4o), the estimate when the provider can't count. */
public class JavaTokkitStrategy implements TokenizerStrategy {

    private final EncodingRegistry registry = Encodings.newDefaultEncodingRegistry();
    private final Encoding encoding = registry.getEncodingForModel(ModelType.GPT_4O);

    @Override
    public long countTokens(AI ai, String text) {
        return encoding.countTokens(text);
    }

    @Override
    public String getName() {
        return "LOCAL_TOKKIT";
    }
}