package com.github.enerccio.llm.commons.domain.service.impl;

import com.github.enerccio.llm.commons.domain.listener.ExtendableEntityListener;
import com.github.enerccio.llm.commons.domain.model.BaseEntity;
import com.github.enerccio.llm.commons.domain.model.ExtendableEntity;
import com.github.enerccio.llm.commons.domain.model.OwnedEntity;
import com.github.enerccio.llm.commons.domain.model.impl.*;
import com.github.enerccio.llm.commons.domain.security.AdminGuard;
import com.github.enerccio.llm.commons.domain.security.model.User;
import com.github.enerccio.llm.commons.domain.service.CleanupService;
import com.github.enerccio.llm.commons.domain.service.TrashPolicy;
import com.github.enerccio.llm.commons.domain.service.TrashService;
import com.github.enerccio.llm.commons.domain.traits.CleanupReference;
import com.github.enerccio.llm.commons.domain.traits.CleanupReference.Policy;
import com.github.enerccio.llm.commons.domain.traits.CommonTx;
import com.github.enerccio.llm.commons.domain.traits.CommonTxReadOnly;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonParser;
import jakarta.persistence.*;
import jakarta.persistence.metamodel.*;
import org.apache.commons.lang3.StringUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.interceptor.TransactionAspectSupport;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import java.util.concurrent.Callable;
import com.github.enerccio.llm.commons.domain.traits.NoTx;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.beans.factory.annotation.Qualifier;

/**
 * Cleanup of soft deleted entities and, on the same reference model, listing and restoring them ({@link TrashService}).
 * Cleanup is for administrators only, the trash is for every user (own objects) and administrators (all objects).
 */
public class CleanupServiceImpl implements CleanupService, TrashService {

    private static final Logger log = LoggerFactory.getLogger(CleanupServiceImpl.class);

    private static final int CHUNK_SIZE = 500;
    // the text of a column that may name a resource by its uuid
    private static final Pattern UUID_PATTERN = Pattern.compile(
            "[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}");
    private static final int REMOVE_BATCH_SIZE = 200;
    private static final int MAX_REASONS = 5;
    private static final String[] LABEL_METHODS = {"getName", "getLogin", "getValue"};
    // columns that never name a resource: the own uuid of a row, the text copy kept for the full text search
    private static final Set<String> NOT_NAMING_RESOURCES = Set.of("uuid", "_fulltext");

    private final ExtendableEntityListener extendableEntityListener = new ExtendableEntityListener();
    private final List<CleanupContributor> contributors = new CopyOnWriteArrayList<>();

    @Autowired
    private AdminGuard adminGuard;

    @Autowired
    private User currentUser;

    /** What the application adds: the kinds that can be deleted for good, the work around a restore and a delete. */
    @Autowired(required = false)
    private TrashPolicy policy = TrashPolicy.NONE;

    private EntityManager entityManager;
    private volatile Model model;

    @Autowired
    @Qualifier("common")
    private PlatformTransactionManager transactionManager;

    @Override
    @CommonTxReadOnly
    public List<ReferenceDescriptor> getReferenceModel() throws Exception {
        adminGuard.requireAdmin();
        return Collections.unmodifiableList(getModel().references);
    }

    @Override
    @CommonTxReadOnly
    public CleanupPlan analyze() throws Exception {
        adminGuard.requireAdmin();
        CleanupPlan plan = computePlan(getModel());
        for (BlockedEntity blocked : plan.getBlocked().values()) {
            blocked.setLabel(label(blocked.getKey()));
        }
        return plan;
    }

    private record Planned(Set<EntityKey> softDeleted, CleanupPlan plan) {
    }

    /**
     * The analysis runs in a read-only transaction: it reads every deleted row and what points at them, and a write transaction begins
     * with the write lock of the database (every other write would wait for it). The purge itself is a short write transaction; when the
     * deleted rows changed since the analysis (a restore, a new delete) or the plan is blocked now, it analyses again under the lock.
     */
    @Override
    @NoTx
    public CleanupPlan purge() throws Exception {
        adminGuard.requireAdmin();
        Model m = getModel();
        TransactionTemplate read = new TransactionTemplate(transactionManager);
        read.setReadOnly(true);
        Planned planned = inTransaction(read, () -> new Planned(softDeletedKeys(m), computePlan(m)));
        return inTransaction(new TransactionTemplate(transactionManager), () -> {
            CleanupPlan plan = planned.plan();
            if (!softDeletedKeys(m).equals(planned.softDeleted()) || !findBlocked(m, plan.getPurge()).isEmpty()) {
                log.info("Cleanup: the trash changed during the analysis, analysed again");
                plan = computePlan(m);
            }
            Set<EntityKey> purge = Collections.unmodifiableSet(plan.getPurge());
            if (!purge.isEmpty()) {
                executePurge(m, purge);
            }
            plan.setExecuted(true);
            log.info("Cleanup purged {} entities, {} soft deleted entities blocked", purge.size(), plan.getBlocked().size());
            return plan;
        });
    }

    private <V> V inTransaction(TransactionTemplate template, Callable<V> work) throws Exception {
        try {
            return template.execute(status -> {
                try {
                    return work.call();
                } catch (RuntimeException e) {
                    throw e;
                } catch (Exception e) {
                    throw new WrappedException(e);
                }
            });
        } catch (WrappedException e) {
            throw (Exception) e.getCause();
        }
    }

    private static final class WrappedException extends RuntimeException {
        WrappedException(Exception cause) {
            super(cause);
        }
    }

    /** The keys of every soft deleted row. */
    private Set<EntityKey> softDeletedKeys(Model m) {
        Set<EntityKey> softDeleted = new LinkedHashSet<>();
        for (Map.Entry<Class<?>, String> root : m.rootEntities.entrySet()) {
            for (Long id : entityManager.createQuery("SELECT e.id FROM " + root.getValue() + " e WHERE e.deleted = true", Long.class)
                    .getResultList()) {
                softDeleted.add(new EntityKey(root.getKey(), id));
            }
        }
        return softDeleted;
    }

    private void executePurge(Model m, Set<EntityKey> purge) throws Exception {
        // the writes start: what the index of the soft references holds may change
        SoftEdges.drop();
        clearWeakReferences(m, purge);
        for (CleanupContributor contributor : contributors) {
            contributor.beforePurge(purge);
        }
        entityManager.flush();
        entityManager.clear();
        detachReferences(m, purge);
        remove(purge);
    }

    @Override
    public void registerContributor(CleanupContributor contributor) {
        contributors.add(contributor);
    }

    @Override
    public void unregisterContributor(CleanupContributor contributor) {
        contributors.remove(contributor);
    }

    // ---------------------------------------------------------------------------------------------------------------
    // reference model
    // ---------------------------------------------------------------------------------------------------------------

    private static class Model {
        private final List<ReferenceDescriptor> references = new ArrayList<>();
        private final Map<Class<?>, String> rootEntities = new LinkedHashMap<>();
        private final Map<String, Class<?>> classNameToRoot = new HashMap<>();
    }

    private Model getModel() {
        if (model == null) {
            synchronized (this) {
                if (model == null) {
                    model = buildModel();
                }
            }
        }
        return model;
    }

    private Model buildModel() {
        Model m = new Model();
        Metamodel metamodel = entityManager.getMetamodel();

        for (EntityType<?> entityType : metamodel.getEntities()) {
            EntityType<?> root = rootOf(entityType);
            m.classNameToRoot.put(entityType.getJavaType().getName(), root.getJavaType());
            if (root == entityType && BaseEntity.class.isAssignableFrom(root.getJavaType())) {
                m.rootEntities.put(root.getJavaType(), root.getName());
            }
        }

        for (EntityType<?> entityType : metamodel.getEntities()) {
            boolean isRoot = rootOf(entityType) == entityType;
            Class<?> referrerType = rootOf(entityType).getJavaType();
            // root sees inherited mapped superclass attributes, subclasses only add their own
            Set<? extends Attribute<?, ?>> attributes = isRoot ? entityType.getAttributes() : entityType.getDeclaredAttributes();
            Map<String, Attribute<?, ?>> attributesByName = new HashMap<>();

            for (Attribute<?, ?> attribute : attributes) {
                attributesByName.put(attribute.getName(), attribute);
                if (!attribute.isAssociation()) {
                    continue;
                }
                Field field = attribute.getJavaMember() instanceof Field f ? f : null;
                if (field != null && isInverseSide(field)) {
                    continue;
                }
                Class<?> targetJavaType = attribute instanceof PluralAttribute<?, ?, ?> plural
                        ? plural.getElementType().getJavaType()
                        : ((SingularAttribute<?, ?>) attribute).getType().getJavaType();
                Class<?> targetType = m.classNameToRoot.get(targetJavaType.getName());
                if (targetType == null) {
                    continue;
                }
                m.references.add(new ReferenceDescriptor(entityType.getName(), referrerType, attribute.getName(),
                        targetType, null, resolvePolicy(entityType.getJavaType(), attribute.getName(), field),
                        true, attribute.isCollection(), true));
            }

            for (Field field : getFields(entityType.getJavaType(), isRoot)) {
                CleanupReference annotation = field.getAnnotation(CleanupReference.class);
                Attribute<?, ?> attribute = attributesByName.get(field.getName());
                if (annotation == null || (attribute != null && attribute.isAssociation())) {
                    continue;
                }
                Class<?> targetType = annotation.target() != BaseEntity.class ? m.classNameToRoot.get(annotation.target().getName()) : null;
                String targetClassField = StringUtils.trimToNull(annotation.targetClassField());
                if (targetType == null && targetClassField == null) {
                    log.warn("Soft reference {}.{} has neither known target nor target class field, ignoring", entityType.getName(), field.getName());
                    continue;
                }
                m.references.add(new ReferenceDescriptor(entityType.getName(), referrerType, field.getName(),
                        targetType, targetClassField, annotation.value(), false, false, attribute != null));
            }
        }

        log.debug("Cleanup reference model: {}", m.references);
        return m;
    }

    private EntityType<?> rootOf(EntityType<?> entityType) {
        IdentifiableType<?> type = entityType;
        while (type.getSupertype() instanceof EntityType<?> superType) {
            type = superType;
        }
        return (EntityType<?>) type;
    }

    private boolean isInverseSide(Field field) {
        OneToMany oneToMany = field.getAnnotation(OneToMany.class);
        if (oneToMany != null && StringUtils.isNotBlank(oneToMany.mappedBy())) {
            return true;
        }
        OneToOne oneToOne = field.getAnnotation(OneToOne.class);
        if (oneToOne != null && StringUtils.isNotBlank(oneToOne.mappedBy())) {
            return true;
        }
        ManyToMany manyToMany = field.getAnnotation(ManyToMany.class);
        return manyToMany != null && StringUtils.isNotBlank(manyToMany.mappedBy());
    }

    private Policy resolvePolicy(Class<?> entityClass, String fieldName, Field field) {
        if (field != null && field.getAnnotation(CleanupReference.class) != null) {
            return field.getAnnotation(CleanupReference.class).value();
        }
        for (Class<?> cls = entityClass; cls != null; cls = cls.getSuperclass()) {
            for (CleanupReference annotation : cls.getAnnotationsByType(CleanupReference.class)) {
                if (fieldName.equals(annotation.field())) {
                    return annotation.value();
                }
            }
        }
        return Policy.STRONG;
    }

    private List<Field> getFields(Class<?> entityClass, boolean includeSuperclasses) {
        List<Field> fields = new ArrayList<>(Arrays.asList(entityClass.getDeclaredFields()));
        if (includeSuperclasses) {
            for (Class<?> cls = entityClass.getSuperclass(); cls != null && cls != Object.class; cls = cls.getSuperclass()) {
                fields.addAll(Arrays.asList(cls.getDeclaredFields()));
            }
        }
        return fields;
    }

    // ---------------------------------------------------------------------------------------------------------------
    // planning
    // ---------------------------------------------------------------------------------------------------------------

    private record Edge(EntityKey referrer, EntityKey target, ReferenceDescriptor descriptor) {
    }

    private static class Closure {
        private final Set<EntityKey> members = new LinkedHashSet<>();
        // members that must be purged for their origins to be purged (reached only via OWNED_BY)
        private final Set<EntityKey> mandatory = new HashSet<>();
        private final Map<EntityKey, Set<EntityKey>> origins = new HashMap<>();
    }

    private CleanupPlan computePlan(Model m) throws Exception {
        Set<EntityKey> softDeleted = softDeletedKeys(m);

        Set<EntityKey> blockedRoots = new HashSet<>();
        // soft deleted objects owned by a blocked one (a soft delete takes the owned objects with it): they stay while
        // their owner stays, so the owner can still be restored whole
        Set<EntityKey> heldBack = new HashSet<>();
        Set<EntityKey> expanded = new HashSet<>();
        Set<EntityKey> excluded = new HashSet<>();
        Map<EntityKey, List<String>> reasons = new LinkedHashMap<>();
        Closure closure;

        while (true) {
            Set<EntityKey> roots = new LinkedHashSet<>(softDeleted);
            roots.removeAll(blockedRoots);
            roots.removeAll(heldBack);
            closure = closure(m, roots, excluded);

            boolean changed = false;
            for (Map.Entry<EntityKey, List<String>> blocked : findBlocked(m, closure.members).entrySet()) {
                EntityKey node = blocked.getKey();
                if (closure.mandatory.contains(node)) {
                    for (EntityKey root : closure.origins.getOrDefault(node, Set.of(node))) {
                        changed |= blockedRoots.add(root);
                        List<String> rootReasons = reasons.computeIfAbsent(root, k -> new ArrayList<>());
                        for (String reason : blocked.getValue()) {
                            if (rootReasons.size() < MAX_REASONS) {
                                rootReasons.add(node.equals(root) ? reason : node + ": " + reason);
                            }
                        }
                    }
                } else {
                    changed |= excluded.add(node);
                }
            }
            changed |= holdBackOwned(m, softDeleted, blockedRoots, heldBack, expanded);
            if (!changed) {
                break;
            }
        }

        CleanupPlan plan = new CleanupPlan();
        plan.getPurge().addAll(closure.members);
        for (EntityKey key : softDeleted) {
            plan.getStats().computeIfAbsent(key.type(), EntityStats::new).setSoftDeleted(
                    plan.getStats().get(key.type()).getSoftDeleted() + 1);
        }
        for (EntityKey key : closure.members) {
            EntityStats stats = plan.getStats().computeIfAbsent(key.type(), EntityStats::new);
            stats.setPurgeable(stats.getPurgeable() + 1);
        }
        for (EntityKey key : blockedRoots) {
            EntityStats stats = plan.getStats().computeIfAbsent(key.type(), EntityStats::new);
            stats.setBlocked(stats.getBlocked() + 1);
            BlockedEntity blockedEntity = new BlockedEntity(key);
            blockedEntity.getReasons().addAll(reasons.getOrDefault(key, List.of()));
            plan.getBlocked().put(key, blockedEntity);
        }

        Set<EntityKey> unused = unusedResources(m, closure.members);
        if (!unused.isEmpty()) {
            plan.getPurge().addAll(unused);
            EntityStats stats = plan.getStats().computeIfAbsent(Resource.class, EntityStats::new);
            stats.setPurgeable(stats.getPurgeable() + unused.size());
        }
        return plan;
    }

    /**
     * Resources that are not deleted but that nothing uses any more: the object they are linked to ({@code clazz} and
     * {@code objectId}, a note kept by whoever added them: the audio of an audiobook, a picture of a part) is no longer in
     * the database or is purged by this plan, and no other row names the uuid of the resource (a branch made from the
     * copy has the same pictures, an object names its images). Rows in the trash count, so restoring them keeps
     * their files; rows purged by this plan do not. A resource that is linked to nothing, or to a class that is not an
     * entity, is kept: there is no telling whether it is needed.
     *
     * @param purged the soft deleted objects the plan purges
     */
    private Set<EntityKey> unusedResources(Model m, Set<EntityKey> purged) throws Exception {
        Class<?> resourceRoot = m.classNameToRoot.get(Resource.class.getName());
        if (resourceRoot == null) {
            return Set.of();
        }
        List<Object[]> resources = entityManager.createQuery("SELECT r.id, r.uuid, r.clazz, r.objectId FROM "
                        + m.rootEntities.get(resourceRoot) + " r WHERE r.deleted = false AND r.clazz IS NOT NULL AND r.objectId IS NOT NULL",
                Object[].class).getResultList();
        Map<Class<?>, Set<Long>> linked = new LinkedHashMap<>();
        for (Object[] row : resources) {
            Class<?> root = m.classNameToRoot.get((String) row[2]);
            if (root != null && m.rootEntities.containsKey(root)) {
                linked.computeIfAbsent(root, k -> new HashSet<>()).add((Long) row[3]);
            }
        }
        Map<Class<?>, Set<Long>> existing = new HashMap<>();
        for (Map.Entry<Class<?>, Set<Long>> group : linked.entrySet()) {
            Set<Long> found = existing.computeIfAbsent(group.getKey(), k -> new HashSet<>());
            for (List<Long> chunk : chunks(new ArrayList<>(group.getValue()))) {
                found.addAll(entityManager.createQuery("SELECT e.id FROM " + m.rootEntities.get(group.getKey()) + " e WHERE e.id IN :ids", Long.class)
                        .setParameter("ids", chunk)
                        .getResultList());
            }
        }

        // by uuid
        Map<String, EntityKey> candidates = new HashMap<>();
        for (Object[] row : resources) {
            Class<?> root = m.classNameToRoot.get((String) row[2]);
            if (root == null || !existing.containsKey(root)) {
                continue;
            }
            Long objectId = (Long) row[3];
            if (!existing.get(root).contains(objectId) || purged.contains(new EntityKey(root, objectId))) {
                candidates.put(((String) row[1]).toLowerCase(Locale.ROOT), new EntityKey(resourceRoot, (Long) row[0]));
            }
        }
        if (candidates.isEmpty()) {
            return Set.of();
        }
        keepNamed(m, resourceRoot, candidates, purged);
        Set<EntityKey> unused = new LinkedHashSet<>(candidates.values());
        if (!unused.isEmpty()) {
            unused.removeAll(findBlocked(m, unused).keySet());
        }
        return unused;
    }

    /**
     * Removes from {@code candidates} the resources whose uuid is named in the text of a row (a text column or the extended
     * content, where the images of a part and the data of extensions are), except the rows of the resources and the rows
     * purged by the plan.
     */
    private void keepNamed(Model m, Class<?> resourceRoot, Map<String, EntityKey> candidates, Set<EntityKey> purged) {
        for (EntityType<?> entityType : entityManager.getMetamodel().getEntities()) {
            EntityType<?> rootType = rootOf(entityType);
            Class<?> root = rootType.getJavaType();
            if (root == resourceRoot || !m.rootEntities.containsKey(root)) {
                continue;
            }
            // root sees inherited mapped superclass attributes, subclasses only add their own
            Set<? extends Attribute<?, ?>> attributes = rootType == entityType ? entityType.getAttributes() : entityType.getDeclaredAttributes();
            List<String> texts = new ArrayList<>();
            for (Attribute<?, ?> attribute : attributes) {
                Class<?> javaType = attribute.getJavaType();
                if (!attribute.isAssociation() && !attribute.isCollection() && (javaType == String.class || javaType == byte[].class)
                        && !NOT_NAMING_RESOURCES.contains(attribute.getName())) {
                    texts.add(attribute.getName());
                }
            }
            if (texts.isEmpty()) {
                continue;
            }
            StringBuilder select = new StringBuilder("SELECT e.id");
            for (String text : texts) {
                select.append(", e.").append(text);
            }
            select.append(" FROM ").append(entityType.getName()).append(" e WHERE e.id > :last ORDER BY e.id");
            long last = Long.MIN_VALUE;
            while (true) {
                List<Object[]> rows = entityManager.createQuery(select.toString(), Object[].class)
                        .setParameter("last", last)
                        .setMaxResults(CHUNK_SIZE)
                        .getResultList();
                for (Object[] row : rows) {
                    last = (Long) row[0];
                    if (purged.contains(new EntityKey(root, last))) {
                        continue;
                    }
                    for (int i = 1; i < row.length; i++) {
                        String text = row[i] instanceof byte[] bytes ? new String(ExtendableEntity.plain(bytes), StandardCharsets.UTF_8)
                                : (String) row[i];
                        for (String uuid : uuidsIn(text)) {
                            candidates.remove(uuid.toLowerCase(Locale.ROOT));
                        }
                    }
                    if (candidates.isEmpty()) {
                        return;
                    }
                }
                if (rows.size() < CHUNK_SIZE) {
                    break;
                }
            }
        }
    }

    /**
     * Adds to {@code heldBack} the soft deleted objects owned (OWNED_BY, directly or through other held objects) by a
     * blocked root.
     *
     * @param expanded objects already searched for owned objects
     * @return whether anything was added
     */
    private boolean holdBackOwned(Model m, Set<EntityKey> softDeleted, Set<EntityKey> blockedRoots, Set<EntityKey> heldBack,
                                  Set<EntityKey> expanded) throws Exception {
        Set<EntityKey> frontier = new LinkedHashSet<>(blockedRoots);
        frontier.addAll(heldBack);
        frontier.removeAll(expanded);
        boolean changed = false;
        while (!frontier.isEmpty()) {
            expanded.addAll(frontier);
            Set<EntityKey> next = new LinkedHashSet<>();
            Map<Class<?>, List<Long>> grouped = group(frontier);
            for (ReferenceDescriptor descriptor : m.references) {
                if (descriptor.getPolicy() != Policy.OWNED_BY) {
                    continue;
                }
                for (Map.Entry<Class<?>, List<Long>> group : grouped.entrySet()) {
                    for (Edge edge : edgesByTarget(m, descriptor, group.getKey(), group.getValue())) {
                        EntityKey owned = edge.referrer();
                        if (softDeleted.contains(owned) && !blockedRoots.contains(owned) && heldBack.add(owned)) {
                            next.add(owned);
                            changed = true;
                        }
                    }
                }
            }
            next.removeAll(expanded);
            frontier = next;
        }
        return changed;
    }

    private Closure closure(Model m, Set<EntityKey> roots, Set<EntityKey> excluded) throws Exception {
        Closure closure = new Closure();
        for (EntityKey root : roots) {
            closure.members.add(root);
            closure.mandatory.add(root);
            closure.origins.put(root, new HashSet<>(Set.of(root)));
        }

        Set<EntityKey> frontier = new LinkedHashSet<>(roots);
        while (!frontier.isEmpty()) {
            Set<EntityKey> next = new LinkedHashSet<>();
            Map<Class<?>, List<Long>> grouped = group(frontier);
            for (ReferenceDescriptor descriptor : m.references) {
                if (descriptor.getPolicy() == Policy.OWNED_BY) {
                    for (Map.Entry<Class<?>, List<Long>> group : grouped.entrySet()) {
                        for (Edge edge : edgesByTarget(m, descriptor, group.getKey(), group.getValue())) {
                            propagate(closure, edge.referrer(), edge.target(), true, excluded, next);
                        }
                    }
                } else if (descriptor.getPolicy() == Policy.OWNS) {
                    List<Long> ids = grouped.get(descriptor.getReferrerType());
                    if (ids != null) {
                        for (Edge edge : edgesByReferrer(m, descriptor, ids)) {
                            propagate(closure, edge.target(), edge.referrer(), false, excluded, next);
                        }
                    }
                }
            }
            frontier = next;
        }
        return closure;
    }

    private void propagate(Closure closure, EntityKey child, EntityKey from, boolean ownedBy, Set<EntityKey> excluded, Set<EntityKey> next) {
        if (excluded.contains(child)) {
            return;
        }
        boolean changed = closure.members.add(child);
        if (ownedBy && closure.mandatory.contains(from)) {
            changed |= closure.mandatory.add(child);
            changed |= closure.origins.computeIfAbsent(child, k -> new HashSet<>()).addAll(closure.origins.get(from));
        }
        if (changed) {
            next.add(child);
        }
    }

    private Map<EntityKey, List<String>> findBlocked(Model m, Set<EntityKey> members) throws Exception {
        Map<EntityKey, List<String>> blocked = new LinkedHashMap<>();
        Map<Class<?>, List<Long>> grouped = group(members);
        for (ReferenceDescriptor descriptor : m.references) {
            if (descriptor.getPolicy() == Policy.WEAK) {
                continue;
            }
            for (Map.Entry<Class<?>, List<Long>> group : grouped.entrySet()) {
                for (Edge edge : edgesByTarget(m, descriptor, group.getKey(), group.getValue())) {
                    if (!members.contains(edge.referrer())) {
                        blocked.computeIfAbsent(edge.target(), k -> new ArrayList<>())
                                .add(edge.referrer() + " (" + descriptor.getField() + ")");
                    }
                }
            }
        }
        Set<EntityKey> candidates = Collections.unmodifiableSet(members);
        for (CleanupContributor contributor : contributors) {
            contributor.collectReferences(candidates, (target, reason) -> {
                if (members.contains(target)) {
                    blocked.computeIfAbsent(target, k -> new ArrayList<>()).add(reason);
                }
            });
        }
        return blocked;
    }

    // ---------------------------------------------------------------------------------------------------------------
    // reference queries
    // ---------------------------------------------------------------------------------------------------------------

    private List<Edge> edgesByTarget(Model m, ReferenceDescriptor descriptor, Class<?> targetType, List<Long> ids) throws Exception {
        if (descriptor.getTargetType() != null && descriptor.getTargetType() != targetType) {
            return List.of();
        }
        List<Edge> edges = new ArrayList<>();
        if (!descriptor.isPersistent()) {
            // a soft reference in the extended attributes can't be queried: every referrer is read, once per transaction
            Set<Long> idSet = new HashSet<>(ids);
            for (Edge edge : SoftEdges.of(descriptor, () -> allSoftEdges(m, descriptor))) {
                if (edge.target().type() == targetType && idSet.contains(edge.target().id())) {
                    edges.add(edge);
                }
            }
            return edges;
        }
        String targetExpression = targetExpression(descriptor);
        for (List<Long> chunk : chunks(ids)) {
            List<Object[]> rows = entityManager.createQuery(selectClause(descriptor) + " WHERE " + targetExpression + " IN :ids", Object[].class)
                    .setParameter("ids", chunk)
                    .getResultList();
            addEdges(m, descriptor, rows, edges, targetType);
        }
        return edges;
    }

    private List<Edge> allSoftEdges(Model m, ReferenceDescriptor descriptor) {
        List<Edge> edges = new ArrayList<>();
        for (Object entity : entityManager.createQuery("SELECT e FROM " + descriptor.getReferrerEntity() + " e", Object.class).getResultList()) {
            EntityKey target;
            try {
                target = readSoftReference(m, descriptor, entity);
            } catch (Exception e) {
                throw new IllegalStateException("Cannot read the soft reference " + descriptor.getField() + ": " + e.getMessage(), e);
            }
            if (target != null) {
                edges.add(new Edge(new EntityKey(descriptor.getReferrerType(), ((BaseEntity) entity).getId()), target, descriptor));
            }
        }
        return edges;
    }

    /** The edges of the soft references read in this transaction, by descriptor; dropped at the end of it or before a write. */
    private static final class SoftEdges {
        private static final Object KEY = new Object();

        @SuppressWarnings("unchecked")
        static List<Edge> of(ReferenceDescriptor descriptor, java.util.function.Supplier<List<Edge>> read) {
            if (!TransactionSynchronizationManager.isSynchronizationActive()) {
                return read.get();
            }
            Map<ReferenceDescriptor, List<Edge>> index = (Map<ReferenceDescriptor, List<Edge>>) TransactionSynchronizationManager.getResource(KEY);
            if (index == null) {
                index = new HashMap<>();
                TransactionSynchronizationManager.bindResource(KEY, index);
                TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                    @Override
                    public void afterCompletion(int status) {
                        TransactionSynchronizationManager.unbindResourceIfPossible(KEY);
                    }
                });
            }
            return index.computeIfAbsent(descriptor, _ -> read.get());
        }

        static void drop() {
            if (TransactionSynchronizationManager.isSynchronizationActive()) {
                @SuppressWarnings("unchecked")
                Map<ReferenceDescriptor, List<Edge>> index = (Map<ReferenceDescriptor, List<Edge>>) TransactionSynchronizationManager.getResource(KEY);
                if (index != null) {
                    index.clear();
                }
            }
        }
    }

    private List<Edge> edgesByReferrer(Model m, ReferenceDescriptor descriptor, List<Long> referrerIds) throws Exception {
        List<Edge> edges = new ArrayList<>();
        if (!descriptor.isPersistent()) {
            for (List<Long> chunk : chunks(referrerIds)) {
                for (Object entity : entityManager.createQuery("SELECT e FROM " + descriptor.getReferrerEntity() + " e WHERE e.id IN :ids", Object.class)
                        .setParameter("ids", chunk).getResultList()) {
                    EntityKey target = readSoftReference(m, descriptor, entity);
                    if (target != null) {
                        edges.add(new Edge(new EntityKey(descriptor.getReferrerType(), ((BaseEntity) entity).getId()), target, descriptor));
                    }
                }
            }
            return edges;
        }
        String targetExpression = targetExpression(descriptor);
        for (List<Long> chunk : chunks(referrerIds)) {
            List<Object[]> rows = entityManager.createQuery(selectClause(descriptor) + " WHERE e.id IN :ids AND " + targetExpression + " IS NOT NULL", Object[].class)
                    .setParameter("ids", chunk)
                    .getResultList();
            addEdges(m, descriptor, rows, edges, null);
        }
        return edges;
    }

    private String targetExpression(ReferenceDescriptor descriptor) {
        if (descriptor.isCollection()) {
            return "x.id";
        }
        return descriptor.isAssociation() ? "e." + descriptor.getField() + ".id" : "e." + descriptor.getField();
    }

    private String selectClause(ReferenceDescriptor descriptor) {
        String select = "SELECT e.id, " + targetExpression(descriptor);
        if (descriptor.getTargetClassField() != null) {
            select += ", e." + descriptor.getTargetClassField();
        }
        select += " FROM " + descriptor.getReferrerEntity() + " e";
        if (descriptor.isCollection()) {
            select += " JOIN e." + descriptor.getField() + " x";
        }
        return select;
    }

    private void addEdges(Model m, ReferenceDescriptor descriptor, List<Object[]> rows, List<Edge> edges, Class<?> targetTypeFilter) {
        for (Object[] row : rows) {
            if (!(row[1] instanceof Number targetId)) {
                continue;
            }
            Class<?> targetType = descriptor.getTargetType();
            if (descriptor.getTargetClassField() != null) {
                targetType = row[2] != null ? m.classNameToRoot.get(row[2].toString()) : null;
            }
            if (targetType == null || (targetTypeFilter != null && targetType != targetTypeFilter)) {
                continue;
            }
            edges.add(new Edge(new EntityKey(descriptor.getReferrerType(), ((Number) row[0]).longValue()),
                    new EntityKey(targetType, targetId.longValue()), descriptor));
        }
    }

    private EntityKey readSoftReference(Model m, ReferenceDescriptor descriptor, Object entity) throws Exception {
        Object value = findField(entity.getClass(), descriptor.getField()).get(entity);
        if (!(value instanceof Number id)) {
            return null;
        }
        Class<?> targetType = descriptor.getTargetType();
        if (descriptor.getTargetClassField() != null) {
            Object className = findField(entity.getClass(), descriptor.getTargetClassField()).get(entity);
            targetType = className != null ? m.classNameToRoot.get(className.toString()) : null;
        }
        return targetType != null ? new EntityKey(targetType, id.longValue()) : null;
    }

    // ---------------------------------------------------------------------------------------------------------------
    // purge
    // ---------------------------------------------------------------------------------------------------------------

    private void clearWeakReferences(Model m, Set<EntityKey> purge) throws Exception {
        Map<Class<?>, List<Long>> grouped = group(purge);
        for (ReferenceDescriptor descriptor : m.references) {
            if (descriptor.getPolicy() != Policy.WEAK) {
                continue;
            }
            Map<Long, Set<EntityKey>> targetsByReferrer = new LinkedHashMap<>();
            for (Map.Entry<Class<?>, List<Long>> group : grouped.entrySet()) {
                for (Edge edge : edgesByTarget(m, descriptor, group.getKey(), group.getValue())) {
                    if (!purge.contains(edge.referrer())) {
                        targetsByReferrer.computeIfAbsent(edge.referrer().id(), k -> new HashSet<>()).add(edge.target());
                    }
                }
            }
            if (targetsByReferrer.isEmpty()) {
                continue;
            }

            if (descriptor.isPersistent() && !descriptor.isCollection()) {
                String update = "UPDATE " + descriptor.getReferrerEntity() + " e SET e." + descriptor.getField() + " = NULL";
                if (descriptor.getTargetClassField() != null) {
                    update += ", e." + descriptor.getTargetClassField() + " = NULL";
                }
                for (List<Long> chunk : chunks(new ArrayList<>(targetsByReferrer.keySet()))) {
                    entityManager.createQuery(update + " WHERE e.id IN :ids").setParameter("ids", chunk).executeUpdate();
                }
                continue;
            }

            for (Map.Entry<Long, Set<EntityKey>> entry : targetsByReferrer.entrySet()) {
                Object referrer = entityManager.find(descriptor.getReferrerType(), entry.getKey());
                if (referrer == null) {
                    continue;
                }
                Field field = findField(referrer.getClass(), descriptor.getField());
                if (descriptor.isCollection()) {
                    Object value = field.get(referrer);
                    if (value instanceof Collection<?> collection) {
                        collection.removeIf(o -> o instanceof BaseEntity be
                                && entry.getValue().contains(new EntityKey(descriptor.getTargetType(), be.getId())));
                    }
                } else {
                    field.set(referrer, null);
                    if (descriptor.getTargetClassField() != null) {
                        findField(referrer.getClass(), descriptor.getTargetClassField()).set(referrer, null);
                    }
                    if (referrer instanceof ExtendableEntity extendable) {
                        extendableEntityListener.serialize(extendable);
                    }
                }
                if (referrer instanceof BaseEntity baseEntity) {
                    baseEntity.setModification(new Date());
                }
            }
            entityManager.flush();
        }
    }

    /**
     * Purged entities can reference each other (even in cycles, ie a parent and its active child), hibernate
     * refuses to remove entity still referenced by loaded one, so references are nulled first.
     */
    private void detachReferences(Model m, Set<EntityKey> purge) {
        Map<Class<?>, List<Long>> grouped = group(purge);
        for (ReferenceDescriptor descriptor : m.references) {
            List<Long> ids = grouped.get(descriptor.getReferrerType());
            if (ids == null || !descriptor.isAssociation() || descriptor.isCollection()) {
                continue;
            }
            for (List<Long> chunk : chunks(ids)) {
                entityManager.createQuery("UPDATE " + descriptor.getReferrerEntity() + " e SET e." + descriptor.getField() + " = NULL WHERE e.id IN :ids")
                        .setParameter("ids", chunk)
                        .executeUpdate();
            }
        }
        entityManager.flush();
        entityManager.clear();
    }

    private void remove(Set<EntityKey> purge) {
        for (Map.Entry<Class<?>, List<Long>> group : group(purge).entrySet()) {
            int count = 0;
            for (Long id : group.getValue()) {
                Object entity = entityManager.find(group.getKey(), id);
                if (entity != null) {
                    entityManager.remove(entity);
                }
                if (++count % REMOVE_BATCH_SIZE == 0) {
                    entityManager.flush();
                    entityManager.clear();
                }
            }
            entityManager.flush();
            entityManager.clear();
        }
    }

    // ---------------------------------------------------------------------------------------------------------------
    // trash (list and restore soft deleted entities)
    // ---------------------------------------------------------------------------------------------------------------

    private record TrashRow(EntityKey key, Date modification) {
    }

    /** Newest first (as the database sorts each type: no time last), then by id, then by type, so a page is the same every time. */
    private static final Comparator<TrashRow> TRASH_ORDER = Comparator
            .comparingLong((TrashRow row) -> row.modification() != null ? row.modification().getTime() : Long.MIN_VALUE).reversed()
            .thenComparing(row -> row.key().id())
            .thenComparing(row -> row.key().type().getName());

    @Override
    @CommonTxReadOnly
    public List<Class<?>> getTypes() throws Exception {
        trashScope();
        return trashTypes(getModel());
    }

    @Override
    @CommonTxReadOnly
    public long count(TrashFilter filter) throws Exception {
        Model m = getModel();
        Long owner = trashOwner(filter);
        long total = 0;
        for (Class<?> type : trashTypes(m, filter)) {
            TypedQuery<Long> query = entityManager.createQuery("SELECT COUNT(e) FROM " + m.rootEntities.get(type)
                    + " e WHERE e.deleted = true" + (owner != null ? " AND e.owner.id = :owner" : ""), Long.class);
            if (owner != null) {
                query.setParameter("owner", owner);
            }
            total += query.getSingleResult();
        }
        return total;
    }

    @Override
    @CommonTxReadOnly
    public List<TrashItem> find(TrashFilter filter, int offset, int limit) throws Exception {
        Model m = getModel();
        Long owner = trashOwner(filter);
        int from = Math.max(offset, 0);
        if (limit <= 0) {
            return List.of();
        }
        // a row is on the page only if it is among the first offset + limit of its own type: each type reads at most that many
        // (id and the time only, sorted by the database), the merge of those short lists gives the page
        int perType = (int) Math.min(Integer.MAX_VALUE, (long) from + limit);
        List<TrashRow> rows = new ArrayList<>();
        for (Class<?> type : trashTypes(m, filter)) {
            TypedQuery<Object[]> query = entityManager.createQuery("SELECT e.id, e.modification FROM " + m.rootEntities.get(type)
                    + " e WHERE e.deleted = true" + (owner != null ? " AND e.owner.id = :owner" : "")
                    + " ORDER BY e.modification DESC, e.id", Object[].class);
            if (owner != null) {
                query.setParameter("owner", owner);
            }
            query.setMaxResults(perType);
            for (Object[] row : query.getResultList()) {
                rows.add(new TrashRow(new EntityKey(type, ((Number) row[0]).longValue()),
                        row[1] != null ? new Date(((Date) row[1]).getTime()) : null));
            }
        }
        rows.sort(TRASH_ORDER);
        if (from >= rows.size()) {
            return List.of();
        }
        List<TrashRow> page = rows.subList(from, Math.min(rows.size(), from + limit));

        // the rest of an entry for the rows of the page only
        Map<EntityKey, Object[]> details = new HashMap<>();
        for (Map.Entry<Class<?>, List<Long>> group : group(page.stream().map(TrashRow::key).toList()).entrySet()) {
            for (List<Long> chunk : chunks(group.getValue())) {
                List<Object[]> found = entityManager.createQuery("SELECT e.id, e.uuid, o.id, o.login FROM "
                                + m.rootEntities.get(group.getKey()) + " e LEFT JOIN e.owner o WHERE e.id IN :ids", Object[].class)
                        .setParameter("ids", chunk)
                        .getResultList();
                for (Object[] row : found) {
                    details.put(new EntityKey(group.getKey(), ((Number) row[0]).longValue()), row);
                }
            }
        }
        List<TrashItem> items = new ArrayList<>();
        for (TrashRow row : page) {
            Object[] detail = details.get(row.key());
            if (detail == null) {
                // purged between the two reads
                continue;
            }
            items.add(new TrashItem(row.key(), (String) detail[1], label(row.key()),
                    detail[2] != null ? ((Number) detail[2]).longValue() : null, (String) detail[3],
                    row.modification(), ExtendableEntity.class.isAssignableFrom(row.key().type())));
        }
        return items;
    }

    @Override
    @CommonTxReadOnly
    public String getExtendedContent(EntityKey key) throws Exception {
        Model m = getModel();
        if (!ExtendableEntity.class.isAssignableFrom(key.type()) || !deletedAccessible(m, List.of(key)).contains(key)) {
            return null;
        }
        List<byte[]> content = entityManager.createQuery("SELECT e.extendedContent FROM " + m.rootEntities.get(key.type())
                        + " e WHERE e.id = :id", byte[].class)
                .setParameter("id", key.id())
                .getResultList();
        if (content.isEmpty() || content.getFirst() == null || content.getFirst().length == 0) {
            return null;
        }
        String json = new String(ExtendableEntity.plain(content.getFirst()), StandardCharsets.UTF_8);
        try {
            JsonElement parsed = JsonParser.parseString(json);
            return new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create().toJson(parsed);
        } catch (Exception e) {
            return json;
        }
    }

    @Override
    @CommonTx
    public RestoreResult restore(Collection<EntityKey> keys) throws Exception {
        Model m = getModel();
        Set<EntityKey> selection = deletedAccessible(m, keys);
        RestoreResult result = new RestoreResult();
        if (selection.isEmpty()) {
            return result;
        }
        // the soft delete took the owned objects with it, so the restore brings them back
        selection.addAll(deletedOwned(m, selection));

        Map<EntityKey, List<Blocker>> blocked = findDeletedParents(m, selection);
        if (!blocked.isEmpty()) {
            result.getBlocked().putAll(blocked);
            for (EntityKey key : blocked.keySet()) {
                result.getBlockedLabels().put(key, label(key));
            }
            return result;
        }

        // bulk update on purpose: no listeners, extended attributes of the entities stay as they are
        Date now = new Date();
        for (Map.Entry<Class<?>, List<Long>> group : group(selection).entrySet()) {
            for (List<Long> chunk : chunks(group.getValue())) {
                entityManager.createQuery("UPDATE " + m.rootEntities.get(group.getKey())
                                + " e SET e.deleted = false, e.modification = :now WHERE e.id IN :ids")
                        .setParameter("now", now)
                        .setParameter("ids", chunk)
                        .executeUpdate();
            }
        }
        entityManager.flush();
        touchSizeOf(selection);
        entityManager.clear();
        result.getRestored().addAll(selection);
        log.info("Restored {} soft deleted entities", selection.size());
        return result;
    }

    private void touchSizeOf(Set<EntityKey> selection) {
        policy.changed(selection);
    }

    @Override
    public List<Class<?>> getPermanentlyDeletableTypes() {
        return policy.permanentlyDeletable();
    }

    @Override
    @CommonTx
    public DeleteResult deletePermanently(Collection<EntityKey> keys) throws Exception {
        Model m = getModel();
        for (EntityKey key : keys) {
            if (!policy.permanentlyDeletable().contains(key.type())) {
                throw new IllegalArgumentException("Can't be deleted permanently: " + key.type().getName());
            }
        }
        Set<EntityKey> selection = deletedAccessible(m, keys);
        DeleteResult result = new DeleteResult();
        if (selection.isEmpty()) {
            return result;
        }

        touchSizeOf(selection);
        policy.beforePermanentDelete(selection);

        Closure closure = closure(m, selection, Set.of());
        Map<EntityKey, List<String>> reasons = new LinkedHashMap<>();
        Set<EntityKey> purge = new LinkedHashSet<>(closure.members);
        // what else would go with the selection: only what the application says belongs to it and tag links
        for (EntityKey member : closure.members) {
            if (!selection.contains(member) && !policy.ownedOnDelete().contains(member.type())) {
                for (EntityKey root : closure.origins.getOrDefault(member, selection)) {
                    reasons.computeIfAbsent(root, k -> new ArrayList<>()).add(member + " belongs to it");
                }
            }
        }
        for (Map.Entry<EntityKey, List<String>> blocked : findBlocked(m, closure.members).entrySet()) {
            if (closure.mandatory.contains(blocked.getKey())) {
                for (EntityKey root : closure.origins.getOrDefault(blocked.getKey(), Set.of(blocked.getKey()))) {
                    List<String> rootReasons = reasons.computeIfAbsent(root, k -> new ArrayList<>());
                    for (String reason : blocked.getValue()) {
                        if (rootReasons.size() < MAX_REASONS) {
                            rootReasons.add(blocked.getKey().equals(root) ? reason : blocked.getKey() + ": " + reason);
                        }
                    }
                }
            } else {
                // something that something else uses stays
                purge.remove(blocked.getKey());
            }
        }

        if (!reasons.isEmpty()) {
            // the parts were already moved: undo it
            TransactionAspectSupport.currentTransactionStatus().setRollbackOnly();
            for (Map.Entry<EntityKey, List<String>> blocked : reasons.entrySet()) {
                if (selection.contains(blocked.getKey())) {
                    result.getBlocked().put(blocked.getKey(), blocked.getValue());
                    result.getBlockedLabels().put(blocked.getKey(), label(blocked.getKey()));
                }
            }
            return result;
        }

        executePurge(m, purge);
        result.getDeleted().addAll(purge);
        log.info("Permanently deleted {} entities from the trash", purge.size());
        // what is outside the database (files) only once the delete is committed: a rollback can't undo it
        Set<EntityKey> deleted = Set.copyOf(purge);
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    afterPermanentDelete(deleted);
                }
            });
        } else {
            afterPermanentDelete(deleted);
        }
        return result;
    }

    private void afterPermanentDelete(Set<EntityKey> deleted) {
        try {
            policy.afterPermanentDelete(deleted);
        } catch (RuntimeException e) {
            log.warn("The work after a permanent delete failed: {}", e.getMessage(), e);
        }
    }

    /**
     * Owner the current user is limited to, null for administrator (all owners). Fails when nobody is logged in.
     */
    private Long trashScope() throws Exception {
        if (currentUser.getId() == null) {
            throw new SecurityException("Nobody is logged in");
        }
        return adminGuard.isAdmin() ? null : currentUser.getId();
    }

    private Long trashOwner(TrashFilter filter) throws Exception {
        Long scope = trashScope();
        return scope != null ? scope : filter != null ? filter.ownerId() : null;
    }

    private List<Class<?>> trashTypes(Model m) {
        List<Class<?>> types = new ArrayList<>();
        for (Class<?> type : m.rootEntities.keySet()) {
            if (OwnedEntity.class.isAssignableFrom(type)) {
                types.add(type);
            }
        }
        return types;
    }

    private List<Class<?>> trashTypes(Model m, TrashFilter filter) {
        List<Class<?>> types = trashTypes(m);
        if (filter == null || filter.type() == null) {
            return types;
        }
        if (!types.contains(filter.type())) {
            throw new IllegalArgumentException("Not a restorable type: " + filter.type().getName());
        }
        return List.of(filter.type());
    }

    /**
     * Requested objects that are still deleted. Objects that do not exist or were restored in the meantime are left
     * out, and so are the objects of someone else (for a user who is not an administrator): the answer must not tell that they
     * exist.
     */
    private Set<EntityKey> deletedAccessible(Model m, Collection<EntityKey> keys) throws Exception {
        Long scope = trashScope();
        List<Class<?>> types = trashTypes(m);
        Set<EntityKey> deleted = new LinkedHashSet<>();
        for (Map.Entry<Class<?>, List<Long>> group : group(new LinkedHashSet<>(keys)).entrySet()) {
            if (!types.contains(group.getKey())) {
                throw new IllegalArgumentException("Not a restorable type: " + group.getKey().getName());
            }
            for (List<Long> chunk : chunks(group.getValue())) {
                List<Object[]> rows = entityManager.createQuery("SELECT e.id, o.id, e.deleted FROM " + m.rootEntities.get(group.getKey())
                                + " e LEFT JOIN e.owner o WHERE e.id IN :ids", Object[].class)
                        .setParameter("ids", chunk)
                        .getResultList();
                for (Object[] row : rows) {
                    Long ownerId = row[1] != null ? ((Number) row[1]).longValue() : null;
                    if (scope != null && !scope.equals(ownerId)) {
                        // skipped like a key that does not exist: the answer must not tell that it does
                        continue;
                    }
                    if (Boolean.TRUE.equals(row[2])) {
                        deleted.add(new EntityKey(group.getKey(), ((Number) row[0]).longValue()));
                    }
                }
            }
        }
        return deleted;
    }

    /**
     * Deleted objects the selection owns, directly or through each other: the objects that are OWNED_BY a selected
     * object (the children of a parent) and the objects a selected one OWNS (a note of a child). Soft delete
     * of an object deletes these too.
     */
    private Set<EntityKey> deletedOwned(Model m, Set<EntityKey> selection) throws Exception {
        // the restore points of the selection: an owned row marked by another delete (one of its own before) stays in the trash; a
        // row without a mark comes back (deleted before there were restore points, or by a bulk delete of its owner, which marks
        // nothing)
        Set<String> points = new HashSet<>();
        Map<EntityKey, String> selected = restorePoints(m, selection);
        for (EntityKey key : selection) {
            points.add(selected.get(key));
        }
        Set<EntityKey> owned = new LinkedHashSet<>();
        Set<EntityKey> frontier = new LinkedHashSet<>(selection);
        while (!frontier.isEmpty()) {
            Set<EntityKey> candidates = new LinkedHashSet<>();
            Map<Class<?>, List<Long>> grouped = group(frontier);
            for (ReferenceDescriptor descriptor : m.references) {
                if (descriptor.getPolicy() == Policy.OWNED_BY) {
                    for (Map.Entry<Class<?>, List<Long>> group : grouped.entrySet()) {
                        for (Edge edge : edgesByTarget(m, descriptor, group.getKey(), group.getValue())) {
                            candidates.add(edge.referrer());
                        }
                    }
                } else if (descriptor.getPolicy() == Policy.OWNS) {
                    List<Long> ids = grouped.get(descriptor.getReferrerType());
                    if (ids != null) {
                        for (Edge edge : edgesByReferrer(m, descriptor, ids)) {
                            candidates.add(edge.target());
                        }
                    }
                }
            }
            candidates.removeAll(selection);
            candidates.removeAll(owned);
            candidates = new LinkedHashSet<>(deletedAmong(m, candidates));
            Map<EntityKey, String> marked = restorePoints(m, candidates);
            candidates.removeIf(key -> marked.get(key) != null && !points.contains(marked.get(key)));
            owned.addAll(candidates);
            frontier = candidates;
        }
        return owned;
    }

    /**
     * Objects of the selection that depend on a deleted object outside of the selection. Dependency is everything the
     * object can't live without: the objects it is owned by or strongly references, and the object that owns it. Weak
     * references are cleared by purge anyway, so they are not a dependency.
     */
    private Map<EntityKey, List<Blocker>> findDeletedParents(Model m, Set<EntityKey> selection) throws Exception {
        Map<EntityKey, Map<EntityKey, String>> parentsOf = new LinkedHashMap<>();
        Map<Class<?>, List<Long>> grouped = group(selection);
        for (ReferenceDescriptor descriptor : m.references) {
            switch (descriptor.getPolicy()) {
                case STRONG, OWNED_BY -> {
                    List<Long> ids = grouped.get(descriptor.getReferrerType());
                    if (ids != null) {
                        for (Edge edge : edgesByReferrer(m, descriptor, ids)) {
                            parentsOf.computeIfAbsent(edge.referrer(), k -> new LinkedHashMap<>())
                                    .putIfAbsent(edge.target(), descriptor.getField());
                        }
                    }
                }
                case OWNS -> {
                    for (Map.Entry<Class<?>, List<Long>> group : grouped.entrySet()) {
                        for (Edge edge : edgesByTarget(m, descriptor, group.getKey(), group.getValue())) {
                            parentsOf.computeIfAbsent(edge.target(), k -> new LinkedHashMap<>())
                                    .putIfAbsent(edge.referrer(), descriptor.getField());
                        }
                    }
                }
                case WEAK -> {
                }
            }
        }

        Set<EntityKey> outside = new LinkedHashSet<>();
        for (Map<EntityKey, String> parents : parentsOf.values()) {
            for (EntityKey parent : parents.keySet()) {
                if (!selection.contains(parent)) {
                    outside.add(parent);
                }
            }
        }
        Set<EntityKey> deletedOutside = deletedAmong(m, outside);

        Map<EntityKey, List<Blocker>> blocked = new LinkedHashMap<>();
        Map<EntityKey, String> labels = new HashMap<>();
        for (Map.Entry<EntityKey, Map<EntityKey, String>> child : parentsOf.entrySet()) {
            for (Map.Entry<EntityKey, String> parent : child.getValue().entrySet()) {
                if (deletedOutside.contains(parent.getKey())) {
                    blocked.computeIfAbsent(child.getKey(), k -> new ArrayList<>()).add(new Blocker(parent.getKey(),
                            labels.computeIfAbsent(parent.getKey(), this::label), parent.getValue()));
                }
            }
        }
        return blocked;
    }

    /**
     * The restore points ({@code deletedIn}) of the extendable rows among the keys, {@code null} for a row without one; a key of a type
     * that is not extendable is not in the map (it has no restore point and is restored as before).
     */
    private Map<EntityKey, String> restorePoints(Model m, Collection<EntityKey> keys) {
        Map<EntityKey, String> points = new HashMap<>();
        for (Map.Entry<Class<?>, List<Long>> group : group(keys).entrySet()) {
            String entityName = m.rootEntities.get(group.getKey());
            if (entityName == null || !ExtendableEntity.class.isAssignableFrom(group.getKey())) {
                continue;
            }
            for (List<Long> chunk : chunks(group.getValue())) {
                for (Object[] row : entityManager.createQuery("SELECT e.id, e.extendedContent FROM " + entityName + " e WHERE e.id IN :ids",
                        Object[].class).setParameter("ids", chunk).getResultList()) {
                    points.put(new EntityKey(group.getKey(), ((Number) row[0]).longValue()), deletedIn((byte[]) row[1]));
                }
            }
        }
        return points;
    }

    private static String deletedIn(byte[] content) {
        if (content == null || content.length == 0) {
            return null;
        }
        try {
            JsonElement parsed = JsonParser.parseString(new String(ExtendableEntity.plain(content), StandardCharsets.UTF_8));
            if (parsed.isJsonObject() && parsed.getAsJsonObject().has("deletedIn") && !parsed.getAsJsonObject().get("deletedIn").isJsonNull()) {
                return parsed.getAsJsonObject().get("deletedIn").getAsString();
            }
        } catch (RuntimeException e) {
            log.debug("Unreadable extended content in a restore: {}", e.getMessage());
        }
        return null;
    }

    private Set<EntityKey> deletedAmong(Model m, Set<EntityKey> keys) {
        Set<EntityKey> deleted = new HashSet<>();
        for (Map.Entry<Class<?>, List<Long>> group : group(keys).entrySet()) {
            String entityName = m.rootEntities.get(group.getKey());
            if (entityName == null) {
                continue;
            }
            for (List<Long> chunk : chunks(group.getValue())) {
                for (Long id : entityManager.createQuery("SELECT e.id FROM " + entityName + " e WHERE e.id IN :ids AND e.deleted = true", Long.class)
                        .setParameter("ids", chunk).getResultList()) {
                    deleted.add(new EntityKey(group.getKey(), id));
                }
            }
        }
        return deleted;
    }

    // ---------------------------------------------------------------------------------------------------------------
    // helpers
    // ---------------------------------------------------------------------------------------------------------------

    private String label(EntityKey key) {
        try {
            Object entity = entityManager.find(key.type(), key.id());
            if (entity == null) {
                return key.toString();
            }
            for (String methodName : LABEL_METHODS) {
                try {
                    Method method = entity.getClass().getMethod(methodName);
                    Object value = method.invoke(entity);
                    if (value != null && StringUtils.isNotBlank(value.toString())) {
                        return value.toString();
                    }
                } catch (NoSuchMethodException ignored) {
                }
            }
            return entity instanceof BaseEntity baseEntity ? baseEntity.getUuid() : key.toString();
        } catch (Exception e) {
            log.debug("Failed to resolve label for {}", key, e);
            return key.toString();
        }
    }

    private Map<Class<?>, List<Long>> group(Collection<EntityKey> keys) {
        Map<Class<?>, List<Long>> grouped = new LinkedHashMap<>();
        for (EntityKey key : keys) {
            grouped.computeIfAbsent(key.type(), k -> new ArrayList<>()).add(key.id());
        }
        return grouped;
    }

    private static Set<String> uuidsIn(String text) {
        Set<String> found = new LinkedHashSet<>();
        if (text != null) {
            Matcher matcher = UUID_PATTERN.matcher(text);
            while (matcher.find()) {
                found.add(matcher.group());
            }
        }
        return found;
    }

    private List<List<Long>> chunks(List<Long> ids) {
        List<List<Long>> chunks = new ArrayList<>();
        for (int i = 0; i < ids.size(); i += CHUNK_SIZE) {
            chunks.add(ids.subList(i, Math.min(ids.size(), i + CHUNK_SIZE)));
        }
        return chunks;
    }

    private Field findField(Class<?> cls, String name) throws NoSuchFieldException {
        for (Class<?> c = cls; c != null; c = c.getSuperclass()) {
            try {
                Field field = c.getDeclaredField(name);
                field.setAccessible(true);
                return field;
            } catch (NoSuchFieldException ignored) {
            }
        }
        throw new NoSuchFieldException(cls.getName() + "." + name);
    }

    /** The entity manager of the persistence unit. */
    public EntityManager getEntityManager() {
        return entityManager;
    }

    /** Sets the entity manager of the persistence unit. */
    public void setEntityManager(EntityManager entityManager) {
        this.entityManager = entityManager;
    }
}
