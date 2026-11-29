package com.github.enerccio.llm.commons.domain.traits;

import com.github.enerccio.llm.commons.loc.L;

import java.lang.annotation.Documented;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * The description of one parameter of a command's signature, by its {@link CommandParameter#name()}; usable only in
 * the {@code parameters} of {@link CommandTexts}.
 */
@Documented
@Retention(RetentionPolicy.RUNTIME)
@Target({})
public @interface CommandParameterText {

    /** The {@link CommandParameter#name()} of the described parameter. */
    String name();

    /** The description of the parameter, one key. */
    L[] description();
}
