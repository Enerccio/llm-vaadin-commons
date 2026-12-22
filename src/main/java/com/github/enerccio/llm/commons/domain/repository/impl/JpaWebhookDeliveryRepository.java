package com.github.enerccio.llm.commons.domain.repository.impl;

import com.github.enerccio.llm.commons.domain.repository.impl.JpaExtendableRepository;
import com.github.enerccio.llm.commons.domain.webhook.WebhookDeliveryStatus;
import com.github.enerccio.llm.commons.domain.model.impl.Webhook;
import com.github.enerccio.llm.commons.domain.model.impl.WebhookDelivery;
import com.github.enerccio.llm.commons.domain.repository.WebhookDeliveryRepository;

import jakarta.persistence.TypedQuery;

import java.util.Collection;
import java.util.Date;
import java.util.List;

public class JpaWebhookDeliveryRepository extends JpaExtendableRepository<WebhookDelivery> implements WebhookDeliveryRepository {

    @Override
    protected Class<WebhookDelivery> getEntityClass() {
        return WebhookDelivery.class;
    }

    @Override
    public List<WebhookDelivery> findDue(long now, int max) throws Exception {
        return findDue(now, max, null);
    }

    @Override
    public List<WebhookDelivery> findDue(long now, int max, Collection<Long> withoutOwners) throws Exception {
        boolean without = withoutOwners != null && !withoutOwners.isEmpty();
        TypedQuery<WebhookDelivery> query = entityManager.createQuery("SELECT e FROM WebhookDelivery e WHERE e.deleted = false"
                        + " AND e.status = :status AND e.nextAttempt <= :now"
                        + (without ? " AND (e.owner IS NULL OR e.owner.id NOT IN :without)" : "")
                        + " ORDER BY e.nextAttempt, e.id", WebhookDelivery.class)
                .setParameter("status", WebhookDeliveryStatus.PENDING)
                .setParameter("now", now)
                .setMaxResults(max);
        if (without) {
            query.setParameter("without", withoutOwners);
        }
        return hydrateAll(query.getResultList());
    }

    @Override
    public List<WebhookDelivery> findRecent(Webhook webhook, int max) throws Exception {
        return hydrateAll(entityManager.createQuery("SELECT e FROM WebhookDelivery e WHERE e.deleted = false"
                        + " AND e.webhook.id = :webhook ORDER BY e.id DESC", WebhookDelivery.class)
                .setParameter("webhook", webhook.getId())
                .setMaxResults(max)
                .getResultList());
    }

    @Override
    public int purgeBefore(Date before) throws Exception {
        return entityManager.createQuery("DELETE FROM WebhookDelivery e WHERE e.status <> :status AND e.creation < :before")
                .setParameter("status", WebhookDeliveryStatus.PENDING)
                .setParameter("before", before)
                .executeUpdate();
    }

    private List<WebhookDelivery> hydrateAll(List<WebhookDelivery> rows) throws Exception {
        for (WebhookDelivery row : rows) {
            hydrate(row);
        }
        return rows;
    }
}
