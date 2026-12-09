package com.github.enerccio.llm.commons.domain.webhook;

import com.github.enerccio.llm.commons.loc.L;

/** Where a webhook's delivery of an event is: waiting for its (next) attempt, accepted, or given up. Stored by name. */
public enum WebhookDeliveryStatus {

    PENDING(L.ENUM_DELIVERY_STATUS_PENDING),
    DELIVERED(L.ENUM_DELIVERY_STATUS_DELIVERED),
    FAILED(L.ENUM_DELIVERY_STATUS_FAILED);

    private final L label;

    WebhookDeliveryStatus(L label) {
        this.label = label;
    }

    public L getLabel() {
        return label;
    }
}
