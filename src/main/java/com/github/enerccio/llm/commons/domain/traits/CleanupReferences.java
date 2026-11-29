package com.github.enerccio.llm.commons.domain.traits;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/** The container of repeated {@link CleanupReference} annotations. */
@Target({ElementType.FIELD, ElementType.TYPE})
@Retention(RetentionPolicy.RUNTIME)
public @interface CleanupReferences {

    /** The repeated annotations. */
    CleanupReference[] value();

}
