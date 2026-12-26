package com.github.enerccio.llm.commons.domain.model;

import jakarta.transaction.Synchronization;
import org.hibernate.boot.model.naming.Identifier;
import org.hibernate.boot.model.relational.QualifiedName;
import org.hibernate.engine.jdbc.env.spi.JdbcEnvironment;
import org.hibernate.engine.spi.SharedSessionContractImplementor;
import org.hibernate.id.IdentifierGenerationException;
import org.hibernate.id.enhanced.DatabaseStructure;
import org.hibernate.id.enhanced.SequenceStyleGenerator;
import org.hibernate.id.enhanced.TableStructure;
import org.hibernate.type.Type;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.Map;
import java.util.Properties;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Draws ids from the {@code _SEQ} tables of Hibernate inside the running transaction, and never commits. Hibernate's own
 * generator draws them on a second connection and commits it; SQLite has no second writer, the connection it gets is the
 * one of the running transaction, and that commit would keep the first half of a transaction that is rolled back later.
 * <p>
 * A transaction draws its own blocks and what is left of the last one is dropped with it: a rollback takes the draw back,
 * so no other transaction may use ids of the same block. The tables mean the same as with Hibernate's generator: the
 * next block ends with {@code next_val}.
 */
public class TransactionalIdGenerator extends SequenceStyleGenerator {

    private final Map<SharedSessionContractImplementor, Block> blocks = new ConcurrentHashMap<>();

    private static final class Block {
        private long next;
        private long last;
    }

    @Override
    protected boolean isPhysicalSequence(JdbcEnvironment jdbcEnvironment, boolean forceTableUse) {
        return false;
    }

    @Override
    protected DatabaseStructure buildDatabaseStructure(Type type, Properties params, JdbcEnvironment jdbcEnvironment,
                                                       boolean forceTableUse, QualifiedName sequenceName, int initialValue,
                                                       int incrementSize) {
        return buildTableStructure(type, params, jdbcEnvironment, sequenceName, initialValue, incrementSize);
    }

    @Override
    public Object generate(SharedSessionContractImplementor session, Object object) {
        if (!session.isTransactionInProgress()) {
            return draw(session).next;
        }
        Block block = blocks.get(session);
        if (block == null) {
            block = draw(session);
            blocks.put(session, block);
            session.getTransactionCoordinator().getLocalSynchronizations().registerSynchronization(new Synchronization() {
                @Override
                public void beforeCompletion() {
                }

                @Override
                public void afterCompletion(int status) {
                    blocks.remove(session);
                }
            });
        } else if (block.next > block.last) {
            Block drawn = draw(session);
            block.next = drawn.next;
            block.last = drawn.last;
        }
        return block.next++;
    }

    private Block draw(SharedSessionContractImplementor session) {
        TableStructure table = (TableStructure) getDatabaseStructure();
        Identifier column = table.getLogicalValueColumnNameIdentifier();
        String name = session.getFactory().getSqlStringGenerationContext().format(table.getPhysicalName());
        String value = column.render(session.getJdbcServices().getDialect());
        int size = table.getIncrementSize();
        // the connection of the session: what is drawn is kept or taken back with the rest of the transaction
        return session.doReturningWork(connection -> draw(connection, name, value, size));
    }

    private static Block draw(Connection connection, String table, String column, int size) throws SQLException {
        long end;
        try (PreparedStatement select = connection.prepareStatement("select " + column + " from " + table);
             ResultSet row = select.executeQuery()) {
            if (!row.next()) {
                throw new IdentifierGenerationException("The table " + table + " has no row");
            }
            end = row.getLong(1);
        }
        try (PreparedStatement update = connection.prepareStatement("update " + table + " set " + column + " = ?")) {
            update.setLong(1, end + size);
            update.executeUpdate();
        }
        Block block = new Block();
        // a new table begins with 1, its first block is that one id
        block.next = Math.max(1, end - size + 1);
        block.last = end;
        return block;
    }
}
