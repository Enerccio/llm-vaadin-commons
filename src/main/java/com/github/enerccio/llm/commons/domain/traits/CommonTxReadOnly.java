package com.github.enerccio.llm.commons.domain.traits;

import org.springframework.transaction.annotation.Transactional;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/** Runs the method (or every method of the class) in a read only transaction of the common transaction manager. */
@Target({ElementType.METHOD, ElementType.TYPE})
@Retention(RetentionPolicy.RUNTIME)
@Transactional(value = CommonTx.QUALIFIER, readOnly = true)
public @interface CommonTxReadOnly {

}
