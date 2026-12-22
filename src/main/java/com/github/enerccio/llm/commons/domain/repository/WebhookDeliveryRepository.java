package com.github.enerccio.llm.commons.domain.repository;

import com.github.enerccio.llm.commons.domain.repository.ExtendableRepository;
import com.github.enerccio.llm.commons.domain.model.impl.Webhook;
import com.github.enerccio.llm.commons.domain.model.impl.WebhookDelivery;

import java.util.Collection;
import java.util.Date;
import java.util.List;

public interface WebhookDeliveryRepository extends ExtendableRepository<WebhookDelivery> {

    /** The deliveries waiting whose attempt is due at the time (epoch milliseconds), the oldest first. */
    List<WebhookDelivery> findDue(long now, int max) throws Exception;

    /** As {@link #findDue(long, int)}, without the deliveries of the users of these ids ({@code null} or empty: of none). */
    List<WebhookDelivery> findDue(long now, int max, Collection<Long> withoutOwners) throws Exception;

    /** The webhook's latest deliveries, the newest first. */
    List<WebhookDelivery> findRecent(Webhook webhook, int max) throws Exception;

    /** Deletes for good the deliveries made before the time that are no longer waiting; how many. */
    int purgeBefore(Date before) throws Exception;
}
