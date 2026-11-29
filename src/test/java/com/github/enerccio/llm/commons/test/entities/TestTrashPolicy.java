package com.github.enerccio.llm.commons.test.entities;

import com.github.enerccio.llm.commons.domain.service.CleanupService.EntityKey;
import com.github.enerccio.llm.commons.domain.service.TrashPolicy;

import java.util.List;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * The trash policy of the platform's tests: shelves and cards can be deleted for good, a card goes with its shelf (a note
 * does not, so a card with a note is refused). It records what the trash told it.
 */
public class TestTrashPolicy implements TrashPolicy {

    /** The selections of {@link #changed}. */
    public final List<Set<EntityKey>> changed = new CopyOnWriteArrayList<>();
    /** The selections of {@link #beforePermanentDelete}. */
    public final List<Set<EntityKey>> before = new CopyOnWriteArrayList<>();
    /** What {@link #afterPermanentDelete} was told, after the commit. */
    public final List<Set<EntityKey>> after = new CopyOnWriteArrayList<>();
    /** Set by a test: what {@link #beforePermanentDelete} does besides recording (a write that must roll back). */
    public volatile Runnable onBefore = () -> { };

    @Override
    public List<Class<?>> permanentlyDeletable() {
        return List.of(TestShelf.class, TestCard.class);
    }

    @Override
    public Set<Class<?>> ownedOnDelete() {
        return Set.of(TestCard.class);
    }

    @Override
    public void changed(Set<EntityKey> selection) {
        changed.add(Set.copyOf(selection));
    }

    @Override
    public void beforePermanentDelete(Set<EntityKey> selection) {
        before.add(Set.copyOf(selection));
        onBefore.run();
    }

    @Override
    public void afterPermanentDelete(Set<EntityKey> deleted) {
        after.add(Set.copyOf(deleted));
    }

    /** Forgets what was recorded. */
    public void reset() {
        changed.clear();
        before.clear();
        after.clear();
        onBefore = () -> { };
    }
}
