package com.github.enerccio.llm.commons.domain.traits;

import org.springframework.transaction.annotation.Transactional;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Runs the method (or every method of the class) in a transaction of the common transaction manager; only calls through the Spring proxy
 * are transactional.
 */
@Target({ElementType.METHOD, ElementType.TYPE})
@Retention(RetentionPolicy.RUNTIME)
@Transactional(CommonTx.QUALIFIER)
public @interface CommonTx {

    String QUALIFIER = "common";

}
