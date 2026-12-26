package com.github.enerccio.llm.commons.db;

import com.github.enerccio.llm.commons.WriteTransaction;
import com.github.enerccio.llm.commons.test.entities.TestNote;
import com.github.enerccio.llm.commons.test.PlatformTestBase;
import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityManagerFactory;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * SQLite has one writer at a time: a transaction that reads and then writes fails at once (SQLITE_BUSY_SNAPSHOT) when
 * another connection has committed between the two, unless it began with the write lock. Read-write transactions do,
 * read-only ones must not wait for them, see {@code ReadWriteRoutingDataSource}.
 */
class ConcurrentTransactionsTest extends PlatformTestBase {

    private static final int THREADS = 8;
    private static final int ROUNDS = 25;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private EntityManagerFactory entityManagerFactory;

    @BeforeEach
    void table() {
        jdbc.execute("CREATE TABLE IF NOT EXISTS concurrent_tx_test (id INTEGER PRIMARY KEY AUTOINCREMENT, writer INTEGER)");
        jdbc.execute("DELETE FROM concurrent_tx_test");
    }

    @Test
    void transactionsThatReadAndThenWriteWaitForEachOtherInsteadOfFailing() throws Exception {
        TransactionTemplate readWrite = new TransactionTemplate(transactionManager);
        ExecutorService pool = Executors.newFixedThreadPool(THREADS);
        try {
            CountDownLatch start = new CountDownLatch(1);
            List<Future<?>> done = new ArrayList<>();
            for (int writer = 0; writer < THREADS; writer++) {
                int id = writer;
                done.add(pool.submit(() -> {
                    start.await();
                    for (int round = 0; round < ROUNDS; round++) {
                        readWrite.executeWithoutResult(_ -> {
                            // reads first: the snapshot is taken before the write
                            jdbc.queryForObject("SELECT count(*) FROM concurrent_tx_test", Integer.class);
                            jdbc.update("INSERT INTO concurrent_tx_test (writer) VALUES (?)", id);
                        });
                    }
                    return null;
                }));
            }
            start.countDown();
            for (Future<?> future : done) {
                future.get(60, TimeUnit.SECONDS);
            }
        } finally {
            pool.shutdownNow();
        }

        assertThat(jdbc.queryForObject("SELECT count(*) FROM concurrent_tx_test", Integer.class)).isEqualTo(THREADS * ROUNDS);
    }

    /**
     * A thread that waits inside SQLite keeps its carrier: when as many virtual threads wait as there are carriers, the one that holds the lock can't go
     * on, and all of them fail after the busy timeout. So they have to wait in Java.
     */
    @Test
    void moreVirtualThreadsThanCarriersWriteOneAfterTheOther() throws Exception {
        TransactionTemplate readWrite = new TransactionTemplate(transactionManager);
        int writers = Runtime.getRuntime().availableProcessors() * 4;
        try (ExecutorService threads = Executors.newVirtualThreadPerTaskExecutor()) {
            List<Future<?>> done = new ArrayList<>();
            for (int writer = 0; writer < writers; writer++) {
                int id = writer;
                done.add(threads.submit(() -> readWrite.executeWithoutResult(_ -> {
                    jdbc.update("INSERT INTO concurrent_tx_test (writer) VALUES (?)", id);
                    // leaves its carrier while it holds the lock
                    java.util.concurrent.locks.LockSupport.parkNanos(Duration.ofMillis(5).toNanos());
                })));
            }
            for (Future<?> future : done) {
                future.get(60, TimeUnit.SECONDS);
            }
        }
        assertThat(jdbc.queryForObject("SELECT count(*) FROM concurrent_tx_test", Integer.class)).isEqualTo(writers);
    }

    /** What a stopped job still stores is stored: the wait for the lock is not cut short, and the thread stays interrupted. */
    @Test
    void anInterruptedThreadStillWrites() {
        Thread.currentThread().interrupt();
        try {
            new TransactionTemplate(transactionManager).executeWithoutResult(_ -> jdbc.update("INSERT INTO concurrent_tx_test (writer) VALUES (1)"));
        } finally {
            assertThat(Thread.interrupted()).isTrue();
        }
        assertThat(jdbc.queryForObject("SELECT count(*) FROM concurrent_tx_test", Integer.class)).isEqualTo(1);
    }

    @Test
    void aReadOnlyTransactionDoesNotWaitForAWriterThatHoldsTheLock() throws Exception {
        TransactionTemplate readWrite = new TransactionTemplate(transactionManager);
        TransactionTemplate readOnly = new TransactionTemplate(transactionManager);
        readOnly.setReadOnly(true);
        ExecutorService pool = Executors.newSingleThreadExecutor();
        CountDownLatch holding = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        try {
            Future<?> writer = pool.submit(() -> readWrite.executeWithoutResult(_ -> {
                jdbc.update("INSERT INTO concurrent_tx_test (writer) VALUES (0)");
                holding.countDown();
                try {
                    release.await(30, TimeUnit.SECONDS);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }));
            assertThat(holding.await(10, TimeUnit.SECONDS)).isTrue();

            long begin = System.nanoTime();
            Integer seen = readOnly.execute(_ -> jdbc.queryForObject("SELECT count(*) FROM concurrent_tx_test", Integer.class));
            Duration took = Duration.ofNanos(System.nanoTime() - begin);

            assertThat(took).as("the reader does not queue behind the writer").isLessThan(Duration.ofSeconds(2));
            assertThat(seen).as("the write is not committed yet").isZero();
            release.countDown();
            writer.get(10, TimeUnit.SECONDS);
        } finally {
            release.countDown();
            pool.shutdownNow();
        }
    }

    /**
     * Code that works on an entity manager outside a service (the batches of a data migration) begins a
     * {@link WriteTransaction}: it holds the write lock from its start, so another writer waits for it and its read
     * followed by a write does not fail with SQLITE_BUSY_SNAPSHOT, and the ids of its new rows are allocated on its own
     * connection (on another one, the allocation would wait for the lock this transaction holds).
     */
    @Test
    void aWriteTransactionHoldsTheLockFromItsStartAndAllocatesIdsOnItsOwnConnection() throws Exception {
        ExecutorService pool = Executors.newSingleThreadExecutor();
        try (WriteTransaction tx = WriteTransaction.begin(transactionManager, entityManagerFactory)) {
            EntityManager em = tx.entityManager();
            em.createNativeQuery("SELECT count(*) FROM concurrent_tx_test").getSingleResult();

            Future<?> other = pool.submit(() -> jdbc.update("INSERT INTO concurrent_tx_test (writer) VALUES (2)"));
            Thread.sleep(300);
            assertThat(other).as("the other writer waits for the lock").isNotDone();

            em.createNativeQuery("INSERT INTO concurrent_tx_test (writer) VALUES (1)").executeUpdate();
            // more rows than one block of ids: the generator allocates at least once
            for (int i = 0; i < 120; i++) {
                TestNote note = new TestNote();
                note.setUuid(java.util.UUID.randomUUID().toString());
                note.setName("write transaction " + i);
                em.persist(note);
            }
            tx.commit();
            other.get(10, TimeUnit.SECONDS);
        } finally {
            pool.shutdownNow();
        }

        assertThat(jdbc.queryForList("SELECT writer FROM concurrent_tx_test ORDER BY id", Integer.class)).containsExactly(1, 2);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM test_notes WHERE name LIKE 'write transaction %'", Integer.class))
                .isGreaterThanOrEqualTo(120);
    }

    @Test
    void aWriteTransactionThatIsNotCommittedIsRolledBack() {
        try (WriteTransaction tx = WriteTransaction.begin(transactionManager, entityManagerFactory)) {
            tx.entityManager().createNativeQuery("INSERT INTO concurrent_tx_test (writer) VALUES (3)").executeUpdate();
        }

        assertThat(jdbc.queryForObject("SELECT count(*) FROM concurrent_tx_test", Integer.class)).isZero();
    }

    @Test
    void aWriteTransactionDoesNotBeginInsideAReadOnlyOne() {
        TransactionTemplate readOnly = new TransactionTemplate(transactionManager);
        readOnly.setReadOnly(true);
        readOnly.executeWithoutResult(_ -> assertThatThrownBy(() -> WriteTransaction.begin(transactionManager, entityManagerFactory))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("read-only"));

        // a read-write one is joined
        new TransactionTemplate(transactionManager).executeWithoutResult(_ -> {
            try (WriteTransaction tx = WriteTransaction.begin(transactionManager, entityManagerFactory)) {
                tx.entityManager().createNativeQuery("INSERT INTO concurrent_tx_test (writer) VALUES (4)").executeUpdate();
                tx.commit();
            }
        });
        assertThat(jdbc.queryForObject("SELECT count(*) FROM concurrent_tx_test WHERE writer = 4", Integer.class)).isEqualTo(1);
    }

    /** Ids are drawn in blocks of 50: more notes than that in one transaction draw a block after the first note is written. */
    @Test
    void aRolledBackTransactionLeavesNothingAlsoWhenItDrewIds() {
        String name = "rolled back " + java.util.UUID.randomUUID();
        TransactionTemplate readWrite = new TransactionTemplate(transactionManager);
        for (int round = 0; round < 3; round++) {
            assertThatThrownBy(() -> readWrite.executeWithoutResult(_ -> {
                save(name, 120);
                throw new IllegalStateException("fails at the end");
            })).hasMessage("fails at the end");
            assertThat(notes(name)).isZero();
        }
    }

    @Test
    void idsStayAheadOfTheRowsWhenTransactionsAreRolledBackInBetween() throws Exception {
        String name = "ids " + java.util.UUID.randomUUID();
        TransactionTemplate readWrite = new TransactionTemplate(transactionManager);
        try (ExecutorService pool = Executors.newFixedThreadPool(4)) {
            List<Future<?>> done = new ArrayList<>();
            for (int i = 0; i < 40; i++) {
                int round = i;
                done.add(pool.submit(() -> readWrite.executeWithoutResult(status -> {
                    save(name, 30);
                    if (round % 3 == 0) {
                        status.setRollbackOnly();
                    }
                })));
            }
            for (Future<?> future : done) {
                future.get(60, TimeUnit.SECONDS);
            }
        }
        assertThat(notes(name)).isEqualTo(26 * 30);
        // the next block begins 49 before the value of the table: every id in use is below it, also after a restart
        assertThat(jdbc.queryForObject("SELECT (SELECT next_val FROM test_notes_SEQ) - 49 - (SELECT max(id) FROM test_notes)", Long.class))
                .isPositive();
    }

    private void save(String name, int count) {
        EntityManager em = org.springframework.orm.jpa.EntityManagerFactoryUtils.getTransactionalEntityManager(entityManagerFactory);
        for (int i = 0; i < count; i++) {
            TestNote note = new TestNote();
            note.setUuid(java.util.UUID.randomUUID().toString());
            note.setName(name);
            em.persist(note);
            em.flush();
        }
    }

    private int notes(String name) {
        return jdbc.queryForObject("SELECT count(*) FROM test_notes WHERE name = ?", Integer.class, name);
    }
}
