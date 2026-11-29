package com.github.enerccio.llm.commons.domain.service;

import com.github.enerccio.llm.commons.domain.traits.CleanupReference;

import java.util.*;

/**
 * Purges soft deleted entities that are no longer referenced.
 * <p>
 * Reference model is built from hibernate metamodel (associations) and {@link CleanupReference} annotations
 * (policies and soft references). Extensions can contribute additional references via {@link CleanupContributor}.
 */
public interface CleanupService {

    /** The references between the entities that the cleanup follows. */
    List<ReferenceDescriptor> getReferenceModel() throws Exception;

    /** What a purge would remove and what blocks it, without removing anything. */
    CleanupPlan analyze() throws Exception;

    /** Purges the soft deleted entities that nothing references any more; an administrator's action. */
    CleanupPlan purge() throws Exception;

    /** Adds the references an extension knows of (its data that points to entities). */
    void registerContributor(CleanupContributor contributor);

    /** Removes the references an extension added, in {@code onExtensionUnload}. */
    void unregisterContributor(CleanupContributor contributor);

    /** An entity by its class and id. */
    record EntityKey(Class<?> type, Long id) {
        @Override
        public String toString() {
            return type.getSimpleName() + " #" + id;
        }
    }

    /** Where a contributor reports an entity it still references. */
    interface BlockSink {
        /** Keeps the entity from being purged, with the reason shown to the administrator. */
        void block(EntityKey target, String reason);
    }

    /** References of an extension that the cleanup asks before it purges. */
    interface CleanupContributor {

        /**
         * Called during analysis, contributor blocks entities from candidates it still references.
         */
        default void collectReferences(Set<EntityKey> candidates, BlockSink sink) throws Exception {

        }

        /**
         * Called in purge transaction right before listed entities are removed.
         */
        default void beforePurge(Set<EntityKey> purged) throws Exception {

        }
    }

    /** A reference from a field of one entity to another, and what the cleanup does with it ({@link CleanupReference.Policy}). */
    class ReferenceDescriptor {
        private final String referrerEntity;
        private final Class<?> referrerType;
        private final String field;
        private final Class<?> targetType;
        private final String targetClassField;
        private final CleanupReference.Policy policy;
        private final boolean association;
        private final boolean collection;
        private final boolean persistent;

        /** A reference of {@code field} of the referrer to the target, with its policy. */
        public ReferenceDescriptor(String referrerEntity, Class<?> referrerType, String field, Class<?> targetType,
                                   String targetClassField, CleanupReference.Policy policy,
                                   boolean association, boolean collection, boolean persistent) {
            this.referrerEntity = referrerEntity;
            this.referrerType = referrerType;
            this.field = field;
            this.targetType = targetType;
            this.targetClassField = targetClassField;
            this.policy = policy;
            this.association = association;
            this.collection = collection;
            this.persistent = persistent;
        }

        /**
         * JPA entity name used in queries.
         */
        public String getReferrerEntity() {
            return referrerEntity;
        }

        /**
         * Root entity type of the referrer.
         */
        public Class<?> getReferrerType() {
            return referrerType;
        }

        /** The field that holds the reference. */
        public String getField() {
            return field;
        }

        /**
         * Root entity type of the target, null for polymorphic soft reference.
         */
        public Class<?> getTargetType() {
            return targetType;
        }

        /** The field that names the class of the target, for a soft reference by id; {@code null} for a plain one. */
        public String getTargetClassField() {
            return targetClassField;
        }

        /** What the cleanup does with the reference. */
        public CleanupReference.Policy getPolicy() {
            return policy;
        }

        /** Whether the reference is a JPA association (not a soft reference by id). */
        public boolean isAssociation() {
            return association;
        }

        /** Whether the field holds a collection. */
        public boolean isCollection() {
            return collection;
        }

        /**
         * False when reference is stored in extended attributes and can't be queried.
         */
        public boolean isPersistent() {
            return persistent;
        }

        @Override
        public String toString() {
            return referrerEntity + "." + field + " -> " + (targetType != null ? targetType.getSimpleName() : "*") + " (" + policy + ")";
        }
    }

    /** What the cleanup found of one entity class. */
    class EntityStats {
        private final Class<?> type;
        private int softDeleted;
        private int purgeable;
        private int blocked;

        /** The statistics of the class, zero so far. */
        public EntityStats(Class<?> type) {
            this.type = type;
        }

        /** The entity class. */
        public Class<?> getType() {
            return type;
        }

        /** How many entities are soft deleted. */
        public int getSoftDeleted() {
            return softDeleted;
        }

        /** Sets how many entities are soft deleted. */
        public void setSoftDeleted(int softDeleted) {
            this.softDeleted = softDeleted;
        }

        /** How many of them can be purged. */
        public int getPurgeable() {
            return purgeable;
        }

        /** Sets how many of them can be purged. */
        public void setPurgeable(int purgeable) {
            this.purgeable = purgeable;
        }

        /** How many of them are still referenced. */
        public int getBlocked() {
            return blocked;
        }

        /** Sets how many of them are still referenced. */
        public void setBlocked(int blocked) {
            this.blocked = blocked;
        }
    }

    /** A soft deleted entity that is still referenced, with the reasons. */
    class BlockedEntity {
        private final EntityKey key;
        private String label;
        private final List<String> reasons = new ArrayList<>();

        /** A blocked entity, without a label or reasons yet. */
        public BlockedEntity(EntityKey key) {
            this.key = key;
        }

        /** The entity. */
        public EntityKey getKey() {
            return key;
        }

        /** The text the administrator sees for the entity. */
        public String getLabel() {
            return label;
        }

        /** Sets the text the administrator sees for the entity. */
        public void setLabel(String label) {
            this.label = label;
        }

        /** Why the entity can't be purged. */
        public List<String> getReasons() {
            return reasons;
        }
    }

    /** The result of an analysis or a purge: what is purged, the statistics per class and what is blocked. */
    class CleanupPlan {
        private final Set<EntityKey> purge = new LinkedHashSet<>();
        private final Map<Class<?>, EntityStats> stats = new LinkedHashMap<>();
        private final Map<EntityKey, BlockedEntity> blocked = new LinkedHashMap<>();
        private boolean executed;

        /** The entities that are (or would be) purged. */
        public Set<EntityKey> getPurge() {
            return purge;
        }

        /** The statistics per entity class. */
        public Map<Class<?>, EntityStats> getStats() {
            return stats;
        }

        /** The entities that are still referenced. */
        public Map<EntityKey, BlockedEntity> getBlocked() {
            return blocked;
        }

        /** Whether the plan was carried out (a purge), not only analyzed. */
        public boolean isExecuted() {
            return executed;
        }

        /** Sets whether the plan was carried out. */
        public void setExecuted(boolean executed) {
            this.executed = executed;
        }
    }
}
