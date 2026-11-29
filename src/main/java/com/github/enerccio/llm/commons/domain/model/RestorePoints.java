package com.github.enerccio.llm.commons.domain.model;

import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.UUID;

/**
 * The restore points of soft deletes ({@link ExtendableEntity#getDeletedIn()}): one per transaction, so a delete and the deletes of the
 * rows it owns (the services delete them inside the same {@code @CommonTx}) share it. A restore brings back the owned rows of the same
 * restore point only.
 */
public final class RestorePoints {

    private static final Object KEY = new Object();

    private RestorePoints() {
    }

    /**
     * Marks an entity that is soft deleted now with the restore point of the transaction. An entity that is deleted already keeps its
     * own: it went with an earlier delete.
     */
    public static void mark(BaseEntity entity, boolean wasDeleted) {
        if (!wasDeleted && entity instanceof ExtendableEntity extendable) {
            extendable.setDeletedIn(current());
        }
    }

    /** The restore point of the current transaction, a new one when no transaction is active. */
    public static String current() {
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            return UUID.randomUUID().toString();
        }
        String point = (String) TransactionSynchronizationManager.getResource(KEY);
        if (point == null) {
            point = UUID.randomUUID().toString();
            TransactionSynchronizationManager.bindResource(KEY, point);
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCompletion(int status) {
                    TransactionSynchronizationManager.unbindResourceIfPossible(KEY);
                }
            });
        }
        return point;
    }
}
