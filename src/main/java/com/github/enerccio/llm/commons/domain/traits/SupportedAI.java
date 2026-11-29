package com.github.enerccio.llm.commons.domain.traits;

import com.github.enerccio.llm.commons.domain.collections.AIType;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/** The type of AI an inference service implements. */
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.TYPE)
public @interface SupportedAI {
    /** The type of AI. */
    AIType value();
}