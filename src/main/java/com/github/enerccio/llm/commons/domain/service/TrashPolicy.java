package com.github.enerccio.llm.commons.domain.service;

import com.github.enerccio.llm.commons.domain.service.CleanupService.EntityKey;
import com.github.enerccio.llm.commons.loc.L;
import com.github.enerccio.llm.commons.loc.LocalizationKey;

import java.util.List;
import java.util.Set;

/**
 * What the application adds to the trash ({@link TrashService}): which kinds of objects may be deleted for good and what goes with
 * them, and the work around a restore or a delete that only the application knows (children hang in a tree, the size of a
 * parent is kept). The trash calls it from its own transaction; without one, nothing can be deleted for good.
 */
public interface TrashPolicy {

    /** No kind can be deleted for good, nothing to do. */
    TrashPolicy NONE = new TrashPolicy() {
    };

    /**
     * The kinds of objects that can be deleted for good from the trash, see {@link TrashService#getPermanentlyDeletableTypes()}.
     */
    default List<Class<?>> permanentlyDeletable() {
        return List.of();
    }

    /**
     * The kinds that go with a deleted object without being a reason to refuse the delete (notes about it, its
     * tag links); anything else that belongs to it blocks the delete.
     */
    default Set<Class<?>> ownedOnDelete() {
        return Set.of();
    }

    /**
     * The trash brings these back or takes them away with bulk updates that no service hears.
     */
    default void changed(Set<EntityKey> selection) {
    }

    /**
     * Right before these are deleted for good, in the same transaction, before the checks (what it moves no longer blocks the
     * delete): what must not point at them any more is moved. Database only: when the delete is refused the transaction is rolled
     * back, which undoes the database but nothing else; work outside it (files) belongs in {@link #afterPermanentDelete}.
     */
    default void beforePermanentDelete(Set<EntityKey> selection) {
    }

    /**
     * After these were deleted for good and the delete is committed: for work outside the database (files of the objects). Not
     * called for a refused delete. A failure is logged, the delete stands.
     */
    default void afterPermanentDelete(Set<EntityKey> deleted) {
    }

    /**
     * The tooltip of the trash's button that deletes for good: which kinds it removes. The default speaks of the selected
     * objects; an application names its kinds.
     */
    default LocalizationKey permanentDeleteHint() {
        return L.MSG_DELETE_PERMANENTLY_HINT;
    }

    /**
     * The question before a delete for good, with {@code %s} for the number of objects. The default says only that it cannot
     * be undone; an application adds what {@link #beforePermanentDelete} moves.
     */
    default LocalizationKey permanentDeleteConfirmation() {
        return L.MSG_CONFIRM_DELETE_PERMANENTLY;
    }
}
