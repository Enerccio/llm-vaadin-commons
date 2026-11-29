package com.github.enerccio.llm.commons.domain.collections;

/** The kind of an AI, which decides the class of its row and its inference service. Stored as an ordinal. */
public enum AIType {

    OPEN_AI_COMPATIBLE,

    /** An AI whose provider comes from an extension, see {@code ExtensionAI}. Stored as an ordinal: keep it last. */
    EXTENSION,

}
