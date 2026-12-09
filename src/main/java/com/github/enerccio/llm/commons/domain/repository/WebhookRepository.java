package com.github.enerccio.llm.commons.domain.repository;

import com.github.enerccio.llm.commons.domain.repository.ExtendableRepository;
import com.github.enerccio.llm.commons.domain.security.model.User;
import com.github.enerccio.llm.commons.domain.model.impl.Webhook;

import java.util.List;

public interface WebhookRepository extends ExtendableRepository<Webhook> {

    /** The user's webhooks that are on, by name. */
    List<Webhook> findEnabled(User user) throws Exception;

    /** Every user's webhooks that are on (the scheduled events). */
    List<Webhook> findAllEnabled() throws Exception;
}
