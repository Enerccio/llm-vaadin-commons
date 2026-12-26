package com.github.enerccio.llm.commons.domain.model;

import org.hibernate.annotations.IdGeneratorType;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * The database id is drawn from the entity's {@code <Entity>_SEQ} table inside the transaction that saves it, see
 * {@link TransactionalIdGenerator}.
 */
@IdGeneratorType(TransactionalIdGenerator.class)
@Retention(RetentionPolicy.RUNTIME)
@Target({ElementType.FIELD, ElementType.METHOD})
public @interface TransactionalId {
}
