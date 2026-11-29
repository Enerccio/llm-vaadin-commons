package com.github.enerccio.llm.commons.domain.traits;

import com.github.enerccio.llm.commons.loc.L;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * The localized texts of a {@link Command} of the platform, {@link L} keys (see {@link CommandTextSource}). The
 * application's commands use an annotation of its own.
 */
@Documented
@CommandTextSource
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.METHOD)
public @interface CommandTexts {

    /** The name of the command shown to the user, one key. */
    L[] humanName() default {};

    /** The description of the command shown to the user, one key. */
    L[] description() default {};

    /** The description of the command given to the model, one key. */
    L[] llmDescription() default {};

    /** What the returned value is. */
    L[] returns() default {};

    /** The descriptions of the parameters of the command. */
    CommandParameterText[] parameters() default {};

}
