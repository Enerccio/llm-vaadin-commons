package com.github.enerccio.llm.commons.domain.repository.impl;

import com.github.enerccio.llm.commons.domain.repository.impl.JpaExtendableRepository;
import com.github.enerccio.llm.commons.domain.security.model.User;
import com.github.enerccio.llm.commons.domain.model.impl.Webhook;
import com.github.enerccio.llm.commons.domain.repository.WebhookRepository;

import java.util.List;

public class JpaWebhookRepository extends JpaExtendableRepository<Webhook> implements WebhookRepository {

    @Override
    protected Class<Webhook> getEntityClass() {
        return Webhook.class;
    }

    @Override
    public List<Webhook> findEnabled(User user) throws Exception {
        return hydrateAll(entityManager.createQuery("SELECT e FROM Webhook e WHERE e.deleted = false AND e.enabled = true"
                        + " AND e.owner.id = :owner ORDER BY e.name, e.id", Webhook.class)
                .setParameter("owner", user.getId())
                .getResultList());
    }

    @Override
    public List<Webhook> findAllEnabled() throws Exception {
        return hydrateAll(entityManager.createQuery("SELECT e FROM Webhook e WHERE e.deleted = false AND e.enabled = true"
                + " ORDER BY e.id", Webhook.class).getResultList());
    }

    private List<Webhook> hydrateAll(List<Webhook> rows) throws Exception {
        for (Webhook row : rows) {
            hydrate(row);
        }
        return rows;
    }
}
