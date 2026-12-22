package com.github.enerccio.llm.commons;

import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityManagerFactory;
import org.springframework.orm.jpa.EntityManagerFactoryUtils;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.DefaultTransactionDefinition;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * A read-write transaction of the transaction manager for code that works on an entity manager outside a service, for
 * example a data migration that rewrites a table in batches, one transaction per batch:
 *
 * <pre>{@code
 * try (WriteTransaction tx = WriteTransaction.begin(transactionManager, entityManagerFactory)) {
 *     EntityManager em = tx.entityManager();
 *     ... em.persist(row) ...
 *     tx.commit();
 * }
 * }</pre>
 * <p>
 * It is one of Spring's transactions, so it gets a connection that begins with the SQLite write lock
 * ({@link ReadWriteRoutingDataSource}: a read followed by a write never fails with SQLITE_BUSY_SNAPSHOT) and everything
 * Hibernate does for it runs on that connection, the allocation of new ids included. A transaction of an entity manager
 * made with {@code createEntityManager()} and {@code getTransaction().begin()} has neither: it reads from the read-only
 * pool, and the ids of its new rows are allocated on another connection. The entity manager is the transaction's own
 * (closed at its end, so a batch's entities don't pile up), unless the thread is already in a read-write transaction,
 * which it joins. Inside a read-only transaction there is nothing to write in: {@link #begin} throws. A transaction
 * that is not committed is rolled back by {@link #close()}.
 */
public final class WriteTransaction implements AutoCloseable {

    private final PlatformTransactionManager transactionManager;
    private final TransactionStatus status;
    private final EntityManager entityManager;

    private WriteTransaction(PlatformTransactionManager transactionManager, TransactionStatus status, EntityManager entityManager) {
        this.transactionManager = transactionManager;
        this.status = status;
        this.entityManager = entityManager;
    }

    /**
     * Begins a read-write transaction (or joins the read-write one the thread is in) and binds an entity manager to it.
     *
     * @throws IllegalStateException when the thread is in a read-only transaction, which can't be written in
     */
    public static WriteTransaction begin(PlatformTransactionManager transactionManager, EntityManagerFactory entityManagerFactory) {
        if (TransactionSynchronizationManager.isActualTransactionActive()
                && TransactionSynchronizationManager.isCurrentTransactionReadOnly()) {
            throw new IllegalStateException("A write transaction can't begin inside a read-only transaction:"
                    + " begin it outside, or make the outer transaction read-write");
        }
        TransactionStatus status = transactionManager.getTransaction(new DefaultTransactionDefinition());
        try {
            EntityManager entityManager = EntityManagerFactoryUtils.getTransactionalEntityManager(entityManagerFactory);
            if (entityManager == null) {
                throw new IllegalStateException("The transaction manager bound no entity manager of this factory");
            }
            return new WriteTransaction(transactionManager, status, entityManager);
        } catch (RuntimeException e) {
            transactionManager.rollback(status);
            throw e;
        }
    }

    /** The entity manager of the transaction. */
    public EntityManager entityManager() {
        return entityManager;
    }

    /** Commits the transaction. */
    public void commit() {
        transactionManager.commit(status);
    }

    /** Rolls the transaction back when it was not committed. */
    @Override
    public void close() {
        if (!status.isCompleted()) {
            transactionManager.rollback(status);
        }
    }
}
