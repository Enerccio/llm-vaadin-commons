---
label: Webhooks
icon: broadcast
order: 445
verified: 387e44e
covers:
  - src/main/java/com/github/enerccio/llm/commons/domain/webhook
  - src/main/java/com/github/enerccio/llm/commons/domain/model/impl/Webhook.java
  - src/main/java/com/github/enerccio/llm/commons/domain/model/impl/WebhookDelivery.java
  - src/main/java/com/github/enerccio/llm/commons/domain/repository/WebhookRepository.java
  - src/main/java/com/github/enerccio/llm/commons/domain/repository/WebhookDeliveryRepository.java
  - src/main/java/com/github/enerccio/llm/commons/domain/repository/impl/JpaWebhookRepository.java
  - src/main/java/com/github/enerccio/llm/commons/domain/repository/impl/JpaWebhookDeliveryRepository.java
  - src/main/java/com/github/enerccio/llm/commons/domain/service/WebhookService.java
  - src/main/java/com/github/enerccio/llm/commons/domain/service/impl/WebhookServiceImpl.java
  - src/main/java/com/github/enerccio/llm/commons/ui/components/WebhooksView.java
  - src/test/resources/platform-test-migration/V6__webhooks.sql
---

# Webhooks

A user can give the application addresses (webhooks) that it tells about events: another program (an assistant, a notification
service) learns what happens without asking. The application says which events it has; the platform stores the webhooks, signs and
sends the events, tries again, keeps the deliveries and gives the settings their tab.

## The parts

| Part | What it does |
|---|---|
| `Webhook` (table `webhooks`) | One address of a user: `name`, `enabled`, `secret` (columns; the secret encrypted with the installation key), and as extended attributes `url`, `events` (the codes, a JSON array), `hours` (the hour of each scheduled event the user set, by code) and `sent` (the day each scheduled event was last sent for). `getEventCodes`, `wants(event)`, `getHour(event)` (the user's, else the event's default), `getSentFor` / `setSentFor`. |
| `WebhookDelivery` (table `webhook_deliveries`) | One event on its way to one webhook: `eventId`, `type`, `status` (`WebhookDeliveryStatus`: `PENDING`, `DELIVERED`, `FAILED`), `attempts`, `nextAttempt` (epoch ms), and the body exactly as signed, the last status code, error and attempt. |
| `WebhookEventType` | An event of the application: `getCode()` (stored, the envelope's `type`: never rename one), `getLabel()`, `getDefaultHour()` (non-null for an event made once a day at an hour of the user's day). `WebhookEventType.PING` is the platform's test. |
| `WebhookEventSource` | A bean of the application (or an extension): `eventTypes()` and `runScheduled(now)`, which makes the scheduled events for the current user. |
| `WebhookService` | The current user's webhooks (`create`, `update`, `newSecret`, `remove`, `recentDeliveries`, `sendTest`), the events (`eventTypes`, `eventType(code)`, `listeners(event)`, `publish(event, day, data[, to])`, `saveMarks`) and the sender's steps (`findDue`, `prepare`, `record`, `attempt`, `purgeBefore`). |
| `WebhookSender` | The HTTP side: checks an address (`checkSyntax`, `checkPublic`), makes a secret, signs (`sign`), posts. No redirects; the URL never goes to the log. An attempt has an end: 5 seconds for the connection, 15 for the head of the answer, and `attemptTimeout` (a bean property, 20 seconds) for the whole of it, the body of the answer included. |
| `WebhookWorker` | The background work. The thread `webhooks` looks for what is due (woken after the transaction that queued an event commits, and every 20 seconds), runs every source's `runScheduled` each minute as each user with a webhook on, and deletes deliveries older than 30 days; it calls no receiver. Up to 4 threads `webhook-delivery-n` make the calls: one user's due deliveries one after the other, the oldest first, different users' at the same time. `wake()` is cheap to call often. `autoStart=false` in tests (they call `deliverDue` and `runScheduled`). |
| `WebhookActor` | Who made the change: `ApiDispatcher` sets the credential of an API or MCP call for the time of the call; an event queued meanwhile carries it as `actor`, so a receiver can skip its own changes. |
| `WebhooksView` | The settings' tab: the list, a new webhook (its secret shown once), the events, an hour field per scheduled event, a new secret, Send test, delete, the latest deliveries. |

## What is sent

A `POST` with `Content-Type: application/json` and the envelope

```json
{"id": "uuid", "type": "event.code", "version": 1, "createdAt": "2026-12-09T10:15:00.000Z", "user": "login",
 "actor": {"key": "uuid", "name": "Assistant", "kind": "key"}, "day": "2026-12-09", "data": {}}
```

(`actor` only for a change made through the API, `day` only for an event about a day). The headers are named after the
application's id (`BuildInfo.getId()`, first letter capital): `X-<Id>-Event` (the code), `X-<Id>-Delivery` (the envelope's id,
the same at every attempt), `X-<Id>-Timestamp` (epoch seconds) and `X-<Id>-Signature`: `sha256=` and the hex HMAC-SHA256 of
`timestamp + "." + body` with the secret's UTF-8 bytes as the key. `User-Agent` is `<id>-webhooks`. A receiver checks the
signature and refuses an old timestamp.

An answer 2xx delivers the event. Any other answer, none, or one that has not ended within the time of an attempt (20 seconds)
is tried again after 1, 5, 30, 120 and 720 minutes (`WebhookService.RETRY_MINUTES`), then given up. The test (`ping`) is sent
once, at once, by the one who asked for it: `sendTest` on its own thread, or `queueTest` and then `attempt` with the id on a
thread of the application. The background sender leaves a queued test alone for `WebhookService.TEST_WAIT_SECONDS` (120) and
sends one that is still waiting then, once.

A receiver answers quickly and does its work afterwards: while one of a user's receivers is being called, that user's other
deliveries wait for it (they keep their order); other users' deliveries do not. A call cut off because the server stops is not
an attempt: the delivery is sent after the restart.

## Who may have webhooks

An administrator, or a user with the permission `NOTIFICATIONS`. The server calls only addresses on the internet unless the
permission also allows local ones (`notificationsAllowLocal`: the server's machine, private networks); the address is checked
when it is saved and again when it is connected to (`OutboundAddressGuard`). `create` and `update` look the host up before
their transaction begins, so no other writer waits for the network; call them (and `checkUrl`) outside a transaction. A delivery of a user who lost the permission, of a
webhook deleted or turned off, or whose secret can't be read is given up without a call.

## Making events

The application implements `WebhookEventSource` and declares it as a bean; its event types are usually an enum implementing
`WebhookEventType`. Where something happens, inside the service's transaction, for the current user:

```java
if (!webhookService.listeners(MyEvent.LESSON_FINISHED).isEmpty()) {
    webhookService.publish(MyEvent.LESSON_FINISHED, day, data);
}
```

The deliveries are stored with the transaction and sent after it commits; an event never breaks what caused it, so catch and log
a failure. A scheduled event (non-null `getDefaultHour()`) is made in `runScheduled(now)`: for each webhook of
`listeners(event)` whose `getHour(event)` has come and whose `getSentFor(event)` is not today, `publish(event, day, data,
List.of(webhook))`, then `setSentFor` and `saveMarks`.

## In an application

- The tables of `V6__webhooks.sql` (test schema) in a migration of the application, and `Webhook`, `WebhookDelivery` in its
  `persistence.xml`.
- The beans: `JpaWebhookRepository` (`webhookRepository`), `JpaWebhookDeliveryRepository` (`webhookDeliveryRepository`),
  `WebhookServiceImpl` (property `repository`), `WebhookSender`, `WebhookWorker` (`webhookWorker`; `autoStart=false` in the
  tests' configuration) and the application's `WebhookEventSource`.
- A tab with `new WebhooksView()` in the user's settings.
