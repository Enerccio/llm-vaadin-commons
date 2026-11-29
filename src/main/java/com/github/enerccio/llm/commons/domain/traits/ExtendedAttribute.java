package com.github.enerccio.llm.commons.domain.traits;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/** A field of an extendable entity that is not a column but is serialized into its {@code extendedContent} JSON. */
@Target({ElementType.FIELD})
@Retention(RetentionPolicy.RUNTIME)
public @interface ExtendedAttribute {

    /**
     * Whether the value is flattened into the JSON: the keys of a JSON object value are stored as {@code <injectPrefix>_<key>}, any other
     * value under {@link #injectPrefix()}.
     */
    boolean inject() default false;
    /** The prefix of the flattened keys, see {@link #inject()}. */
    String injectPrefix() default "";

}
