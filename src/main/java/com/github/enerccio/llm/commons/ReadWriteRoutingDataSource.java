package com.github.enerccio.llm.commons;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceException;
import org.springframework.jdbc.datasource.lookup.AbstractRoutingDataSource;
import org.springframework.orm.jpa.vendor.HibernateJpaDialect;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.TransactionException;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.sql.SQLException;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;

/**
 * SQLite lets one writer at a time in. A transaction that begins deferred reads first and takes the write lock at its
 * first write; when another connection has committed in between, the write fails at once with SQLITE_BUSY(_SNAPSHOT)
 * and the busy timeout does not help (the snapshot of the reads is stale). So a read-write transaction runs on a
 * connection that begins with the write lock ({@code transaction_mode=IMMEDIATE}) and the writers queue ({@link Dialect});
 * a read-only transaction keeps the plain connection and never waits for a writer.
 * <p>
 * The transaction manager asks for the connection when the transaction begins, before it publishes the read-only
 * flag, so {@link Dialect} tells the choice for that moment.
 */
public class ReadWriteRoutingDataSource extends AbstractRoutingDataSource {

    private static final ThreadLocal<Boolean> BEGINNING_WRITE = new ThreadLocal<>();

    /**
     * Routes the read-only transactions to {@code readOnly} and the others to {@code readWrite}; without a transaction the read-only pool
     * is used.
     */
    public ReadWriteRoutingDataSource(javax.sql.DataSource readOnly, javax.sql.DataSource readWrite) {
        setTargetDataSources(Map.of(Boolean.FALSE, readOnly, Boolean.TRUE, readWrite));
        setDefaultTargetDataSource(readOnly);
        afterPropertiesSet();
    }

    @Override
    protected Object determineCurrentLookupKey() {
        Boolean beginning = BEGINNING_WRITE.get();
        if (beginning != null) {
            return beginning;
        }
        return TransactionSynchronizationManager.isActualTransactionActive()
                && !TransactionSynchronizationManager.isCurrentTransactionReadOnly();
    }

    /**
     * Notes whether the transaction that begins writes, for the time its connection is taken, and lets one write transaction of its database
     * run at a time. The others wait for their turn here, in Java: a thread that waits inside SQLite keeps its carrier thread, so as many
     * waiting virtual threads as there are carriers would leave none for the one that holds the lock, and all of them would fail after the
     * busy timeout. SQLite's own lock still counts for writes outside a transaction and for other processes.
     */
    public static class Dialect extends HibernateJpaDialect {

        /** As long as the busy timeout of the connections. */
        private static final Duration LONGEST_WAIT = Duration.ofSeconds(10);

        private final Semaphore turn = new Semaphore(1, true);

        /** What the dialect of Hibernate keeps for a write transaction, whose end is the turn of the next. */
        private record Write(Object data) {
        }

        @Override
        public Object beginTransaction(EntityManager entityManager, TransactionDefinition definition)
                throws PersistenceException, SQLException, TransactionException {
            boolean write = !definition.isReadOnly();
            if (write) {
                await();
            }
            Boolean outer = BEGINNING_WRITE.get();
            BEGINNING_WRITE.set(write);
            boolean begun = false;
            try {
                Object data = super.beginTransaction(entityManager, definition);
                begun = true;
                return write ? new Write(data) : data;
            } finally {
                if (outer == null) {
                    BEGINNING_WRITE.remove();
                } else {
                    BEGINNING_WRITE.set(outer);
                }
                if (write && !begun) {
                    turn.release();
                }
            }
        }

        @Override
        public void cleanupTransaction(Object transactionData) {
            if (transactionData instanceof Write(Object data)) {
                try {
                    super.cleanupTransaction(data);
                } finally {
                    turn.release();
                }
            } else {
                super.cleanupTransaction(transactionData);
            }
        }

        /** Not cut short by an interrupt, as the wait inside SQLite is not: what a stopped job still stores is stored. */
        private void await() {
            long end = System.nanoTime() + LONGEST_WAIT.toNanos();
            boolean interrupted = false;
            try {
                while (true) {
                    try {
                        if (turn.tryAcquire(end - System.nanoTime(), TimeUnit.NANOSECONDS)) {
                            return;
                        }
                        throw new PersistenceException("The database is locked: another transaction has been writing for " + LONGEST_WAIT.toSeconds() + " seconds");
                    } catch (InterruptedException e) {
                        interrupted = true;
                    }
                }
            } finally {
                if (interrupted) {
                    Thread.currentThread().interrupt();
                }
            }
        }
    }
}
