-- Webhooks (Webhook, WebhookDelivery): the user's addresses the application tells about its events, and the deliveries kept
-- and retried. An application copies these tables into a migration of its own.
create table webhooks
(
    id              bigint      not null
        primary key,
    creation        timestamp,
    is_deleted      boolean     not null,
    modification    timestamp,
    uuid            varchar(36) not null
        unique,
    extendedContent blob,
    _fulltext       clob,
    userId          bigint,
    name            varchar(255) not null,
    enabled         boolean     not null,
    secret          varchar(512)
);

create table webhooks_SEQ
(
    next_val bigint
);
INSERT INTO webhooks_SEQ (next_val) VALUES (1);

create index ix_webhooks_owner on webhooks (userId);

create table webhook_deliveries
(
    id              bigint      not null
        primary key,
    creation        timestamp,
    is_deleted      boolean     not null,
    modification    timestamp,
    uuid            varchar(36) not null
        unique,
    extendedContent blob,
    _fulltext       clob,
    userId          bigint,
    webhook_id      bigint      not null,
    eventId         varchar(36) not null,
    type            varchar(40) not null,
    status          varchar(16) not null,
    attempts        integer     not null,
    nextAttempt     bigint
);

create table webhook_deliveries_SEQ
(
    next_val bigint
);
INSERT INTO webhook_deliveries_SEQ (next_val) VALUES (1);

create index ix_webhook_deliveries_due on webhook_deliveries (status, nextAttempt);
create index ix_webhook_deliveries_webhook on webhook_deliveries (webhook_id);
