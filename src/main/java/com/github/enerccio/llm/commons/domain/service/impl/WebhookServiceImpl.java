package com.github.enerccio.llm.commons.domain.service.impl;

import com.github.enerccio.llm.commons.domain.model.impl.Webhook;
import com.github.enerccio.llm.commons.domain.model.impl.WebhookDelivery;
import com.github.enerccio.llm.commons.domain.repository.WebhookDeliveryRepository;
import com.github.enerccio.llm.commons.domain.repository.WebhookRepository;
import com.github.enerccio.llm.commons.domain.security.model.Permission;
import com.github.enerccio.llm.commons.domain.service.WebhookService;
import com.github.enerccio.llm.commons.domain.webhook.WebhookActor;
import com.github.enerccio.llm.commons.domain.webhook.WebhookDeliveryStatus;
import com.github.enerccio.llm.commons.domain.webhook.WebhookEventSource;
import com.github.enerccio.llm.commons.domain.webhook.WebhookEventType;
import com.github.enerccio.llm.commons.domain.webhook.WebhookSender;
import com.github.enerccio.llm.commons.domain.webhook.WebhookWorker;
import com.github.enerccio.llm.commons.utils.BuildInfo;
import com.github.enerccio.llm.commons.domain.security.model.User;
import com.github.enerccio.llm.commons.domain.security.permissions.PermissionType;
import com.github.enerccio.llm.commons.domain.security.service.PermissionService;
import com.github.enerccio.llm.commons.domain.traits.CommonTx;
import com.github.enerccio.llm.commons.domain.traits.CommonTxReadOnly;
import com.github.enerccio.llm.commons.domain.traits.NoTx;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import org.apache.commons.lang3.StringUtils;
import org.hibernate.Hibernate;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Lazy;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.*;
import java.util.concurrent.Callable;

public class WebhookServiceImpl extends ExtendableServiceImpl<Webhook, WebhookRepository> implements WebhookService {

    private static final Logger log = LoggerFactory.getLogger(WebhookServiceImpl.class);
    private static final Gson GSON = new GsonBuilder().disableHtmlEscaping().serializeNulls().create();
    private static final int MAX_NAME = 100;

    @Autowired
    private WebhookDeliveryRepository deliveryRepository;

    @Autowired
    @Lazy
    private PermissionService permissionService;

    @Autowired
    private WebhookSender sender;

    // the proxy of this service: an attempt calls its transactional steps through it, the HTTP call outside them
    @Autowired
    @Lazy
    private WebhookService self;

    @Autowired
    @Lazy
    private WebhookWorker worker;

    @Autowired
    private ObjectProvider<WebhookEventSource> sources;

    @Autowired
    @Qualifier(CommonTx.QUALIFIER)
    private PlatformTransactionManager transactionManager;

    @Override
    public List<WebhookEventType> eventTypes() {
        Map<String, WebhookEventType> types = new LinkedHashMap<>();
        sources.orderedStream().forEach(source -> source.eventTypes().forEach(type -> {
            if (type != null && !WebhookEventType.PING.getCode().equals(type.getCode())) {
                types.putIfAbsent(type.getCode(), type);
            }
        }));
        return new ArrayList<>(types.values());
    }

    @Override
    public WebhookEventType eventType(String code) {
        if (WebhookEventType.PING.getCode().equals(code)) {
            return WebhookEventType.PING;
        }
        return eventTypes().stream().filter(type -> type.getCode().equals(code)).findFirst().orElse(null);
    }

    @Override
    @CommonTxReadOnly
    public boolean mayUse(User user) throws Exception {
        User holder = holder(user);
        if (holder == null) {
            return false;
        }
        if (holder.isAdmin()) {
            return true;
        }
        Permission permission = permissionService.getPermission(holder, PermissionType.NOTIFICATIONS);
        return permission != null && permission.isGranted();
    }

    @Override
    @CommonTxReadOnly
    public boolean mayUseLocalAddresses(User user) throws Exception {
        User holder = holder(user);
        if (holder == null) {
            return false;
        }
        if (holder.isAdmin()) {
            return true;
        }
        Permission permission = permissionService.getPermission(holder, PermissionType.NOTIFICATIONS);
        return permission != null && permission.isGranted() && permission.getNotificationsAllowLocal();
    }

    // the loaded user has the administrator's flag, the session's copy may not
    private User holder(User user) throws Exception {
        User holder = user == null || user.getId() == null ? null : userService.find(user.getId());
        return holder == null || holder.isDeleted() ? null : holder;
    }

    // no transaction of its own: the permission is read in one (through the proxy), the host looked up after it ended
    @Override
    public String checkUrl(String url) throws Exception {
        return self.mayUseLocalAddresses(currentUser) ? WebhookSender.checkSyntax(url) : sender.checkPublicAddress(url);
    }

    // no transaction of its own: what needs the network is checked first, then the webhook is saved in one
    @Override
    public Created create(String name, String url, boolean enabled, Set<String> events, Map<String, Integer> hours)
            throws Exception {
        checkBeforeSaving(name, url);
        return inTransaction(() -> {
            requireMayUse();
            Webhook webhook = new Webhook();
            fill(webhook, name, url, enabled, events, hours);
            String secret = sender.newSecret();
            webhook.setSecret(secret);
            return new Created(save(webhook), secret);
        });
    }

    @Override
    public Webhook update(Webhook webhook, String name, String url, boolean enabled, Set<String> events,
                          Map<String, Integer> hours) throws Exception {
        checkBeforeSaving(name, url);
        return inTransaction(() -> {
            requireMayUse();
            Webhook own = own(webhook);
            fill(own, name, url, enabled, events, hours);
            return save(own);
        });
    }

    /** The checks of a webhook that is to be saved, the lookup of its host among them: before the write transaction. */
    private void checkBeforeSaving(String name, String url) throws Exception {
        if (!self.mayUse(currentUser)) {
            throw new SecurityException("You may not have webhooks");
        }
        checkName(name);
        String problem = checkUrl(url);
        if (problem != null) {
            throw new IllegalArgumentException(problem);
        }
    }

    private static void checkName(String name) {
        if (StringUtils.isBlank(name) || name.strip().length() > MAX_NAME) {
            throw new IllegalArgumentException("The name is empty or longer than " + MAX_NAME + " characters");
        }
    }

    /** Runs the work in a read-write transaction (the caller's when there is one). */
    private <V> V inTransaction(Callable<V> work) throws Exception {
        try {
            return new TransactionTemplate(transactionManager).execute(_ -> {
                try {
                    return work.call();
                } catch (RuntimeException e) {
                    throw e;
                } catch (Exception e) {
                    throw new CheckedFailure(e);
                }
            });
        } catch (CheckedFailure e) {
            throw (Exception) e.getCause();
        }
    }

    private static final class CheckedFailure extends RuntimeException {
        CheckedFailure(Exception cause) {
            super(cause);
        }
    }

    // inside the transaction: the address was looked up before it (checkBeforeSaving), here only what needs no network
    private void fill(Webhook webhook, String name, String url, boolean enabled, Set<String> events,
                      Map<String, Integer> hours) throws Exception {
        checkName(name);
        String problem = WebhookSender.checkSyntax(url);
        if (problem != null) {
            throw new IllegalArgumentException(problem);
        }
        webhook.setName(name.strip());
        webhook.setUrl(url.strip());
        webhook.setEnabled(enabled);
        Set<String> known = new LinkedHashSet<>();
        for (String code : events == null ? Set.<String>of() : events) {
            if (eventType(code) == null) {
                throw new IllegalArgumentException("Unknown event: " + code);
            }
            known.add(code);
        }
        webhook.setEventCodes(known);
        for (WebhookEventType type : eventTypes()) {
            if (type.getDefaultHour() != null) {
                webhook.setHour(type, hours == null ? null : hours.get(type.getCode()));
            }
        }
    }

    @Override
    @CommonTx
    public String newSecret(Webhook webhook) throws Exception {
        requireMayUse();
        Webhook own = own(webhook);
        String secret = sender.newSecret();
        own.setSecret(secret);
        save(own);
        return secret;
    }

    @Override
    @CommonTx
    public void remove(Webhook webhook) throws Exception {
        delete(own(webhook), false);
    }

    @Override
    @CommonTxReadOnly
    public List<WebhookDelivery> recentDeliveries(Webhook webhook, int max) throws Exception {
        return deliveryRepository.findRecent(own(webhook), max);
    }

    @Override
    @NoTx
    public WebhookDelivery sendTest(Webhook webhook) throws Exception {
        long delivery = self.queueTest(webhook);
        return self.attempt(delivery, System.currentTimeMillis());
    }

    @Override
    @CommonTx
    public long queueTest(Webhook webhook) throws Exception {
        requireMayUse();
        Webhook own = own(webhook);
        JsonObject data = new JsonObject();
        data.addProperty("webhook", own.getName());
        data.addProperty("message", "A test of the webhook from " + BuildInfo.current().getName() + "'s settings");
        return queue(WebhookEventType.PING, null, data, List.of(own)).getFirst().getId();
    }

    @Override
    @CommonTxReadOnly
    public List<Webhook> listeners(WebhookEventType event) throws Exception {
        Long id = userId();
        if (id == null) {
            return List.of();
        }
        List<Webhook> wanted = new ArrayList<>();
        for (Webhook webhook : getRepository().findEnabled(currentUser)) {
            if (webhook.wants(event)) {
                wanted.add(webhook);
            }
        }
        return wanted.isEmpty() || !mayUse(currentUser) ? List.of() : wanted;
    }

    @Override
    @CommonTx
    public void publish(WebhookEventType event, LocalDate day, JsonObject data) throws Exception {
        List<Webhook> to = listeners(event);
        if (!to.isEmpty()) {
            queue(event, day, data, to);
        }
    }

    @Override
    @CommonTx
    public void publish(WebhookEventType event, LocalDate day, JsonObject data, Collection<Webhook> to) throws Exception {
        List<Webhook> own = new ArrayList<>();
        for (Webhook webhook : to) {
            Webhook current = getRepository().find(webhook.getId());
            if (current != null && !current.isDeleted() && current.wants(event) && Objects.equals(ownerId(current), userId())) {
                own.add(current);
            }
        }
        if (!own.isEmpty()) {
            queue(event, day, data, own);
        }
    }

    /** One delivery per webhook of the one envelope; the sender is woken once the transaction commits. */
    private List<WebhookDelivery> queue(WebhookEventType event, LocalDate day, JsonObject data, List<Webhook> to) throws Exception {
        String id = UUID.randomUUID().toString();
        JsonObject envelope = new JsonObject();
        envelope.addProperty("id", id);
        envelope.addProperty("type", event.getCode());
        envelope.addProperty("version", VERSION);
        envelope.addProperty("createdAt", Instant.now().truncatedTo(ChronoUnit.MILLIS).toString());
        envelope.addProperty("user", currentUser.getLogin());
        WebhookActor actor = WebhookActor.current();
        if (actor != null) {
            envelope.add("actor", actor.json());
        }
        if (day != null) {
            envelope.addProperty("day", day.toString());
        }
        envelope.add("data", data == null ? new JsonObject() : data);
        String body = GSON.toJson(envelope);
        long now = System.currentTimeMillis();
        // a test is its caller's to send (sendTest, attempt): the background sender takes it only when it was left waiting
        boolean test = WebhookEventType.PING.getCode().equals(event.getCode());
        long due = test ? now + TEST_WAIT_SECONDS * 1000L : now;
        List<WebhookDelivery> queued = new ArrayList<>();
        for (Webhook webhook : to) {
            WebhookDelivery delivery = new WebhookDelivery();
            delivery.setOwner(webhook.getOwner());
            delivery.setWebhook(webhook);
            delivery.setEventId(id);
            delivery.setType(event.getCode());
            delivery.setStatus(WebhookDeliveryStatus.PENDING);
            delivery.setAttempts(0);
            delivery.setNextAttempt(due);
            delivery.setBody(body);
            queued.add(deliveryRepository.save(delivery));
        }
        if (!test) {
            wakeAfterCommit();
        }
        return queued;
    }

    private void wakeAfterCommit() {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    worker.wake();
                }
            });
        } else {
            worker.wake();
        }
    }

    @Override
    @CommonTx
    public void saveMarks(Webhook webhook) throws Exception {
        Webhook own = own(webhook);
        webhook.getSentMarks().forEach(own::setSentFor);
        saveWithoutModification(own);
    }

    // --- the sender ---

    @Override
    @CommonTxReadOnly
    public List<WebhookDelivery> findDue(long now, int max) throws Exception {
        return deliveryRepository.findDue(now, max);
    }

    @Override
    @CommonTxReadOnly
    public List<WebhookDelivery> findDue(long now, int max, Collection<Long> withoutOwners) throws Exception {
        return deliveryRepository.findDue(now, max, withoutOwners);
    }

    @Override
    @CommonTxReadOnly
    public List<Webhook> findAllEnabled() throws Exception {
        List<Webhook> all = getRepository().findAllEnabled();
        for (Webhook webhook : all) {
            webhook.setOwner((User) Hibernate.unproxy(webhook.getOwner()));
        }
        return all;
    }

    @Override
    @CommonTx
    public Outgoing prepare(long id, long now) throws Exception {
        WebhookDelivery delivery = deliveryRepository.find(id);
        if (delivery == null || delivery.isDeleted() || delivery.getStatus() != WebhookDeliveryStatus.PENDING) {
            return null;
        }
        Webhook webhook = getRepository().find(delivery.getWebhook().getId());
        String problem = null;
        if (webhook == null || webhook.isDeleted() || !webhook.isEnabled() && !WebhookEventType.PING.getCode().equals(delivery.getType())) {
            problem = "The webhook is deleted or off";
        } else if (webhook.getSecret() == null) {
            problem = "The secret can't be read (a database of another installation?): make a new one";
        } else if (!mayUse(webhook.getOwner())) {
            problem = "The user may not have webhooks";
        }
        if (problem != null) {
            giveUp(delivery, null, problem, now);
            return null;
        }
        return new Outgoing(delivery.getId(), webhook.getUrl(), webhook.getSecret(), delivery.getEventId(),
                delivery.getType(), delivery.getBody(), mayUseLocalAddresses(webhook.getOwner()));
    }

    @Override
    @CommonTx
    public WebhookDelivery record(long id, Integer status, String error, long now) throws Exception {
        WebhookDelivery delivery = deliveryRepository.find(id);
        if (delivery == null) {
            return null;
        }
        delivery.setAttempts(delivery.getAttempts() + 1);
        delivery.setLastAttempt(now);
        delivery.setStatusCode(status);
        delivery.setError(error);
        boolean delivered = error == null && status != null && status / 100 == 2;
        if (delivered) {
            delivery.setStatus(WebhookDeliveryStatus.DELIVERED);
            delivery.setNextAttempt(null);
        } else if (WebhookEventType.PING.getCode().equals(delivery.getType()) || delivery.getAttempts() > RETRY_MINUTES.length) {
            delivery.setStatus(WebhookDeliveryStatus.FAILED);
            delivery.setNextAttempt(null);
        } else {
            delivery.setNextAttempt(now + RETRY_MINUTES[delivery.getAttempts() - 1] * 60_000L);
        }
        return deliveryRepository.saveWithoutModification(delivery);
    }

    private void giveUp(WebhookDelivery delivery, Integer status, String error, long now) throws Exception {
        delivery.setStatus(WebhookDeliveryStatus.FAILED);
        delivery.setNextAttempt(null);
        delivery.setStatusCode(status);
        delivery.setError(error);
        delivery.setLastAttempt(now);
        deliveryRepository.saveWithoutModification(delivery);
    }

    @Override
    @NoTx
    public WebhookDelivery attempt(long id, long now) throws Exception {
        Outgoing outgoing = self.prepare(id, now);
        if (outgoing == null) {
            return self.findDelivery(id);
        }
        WebhookSender.Answer answer = sender.send(outgoing, Instant.now().getEpochSecond());
        if (answer.interrupted()) {
            // the server stops: nothing is known of this attempt, the delivery waits as it did. The thread stays
            // interrupted for its caller; the read is made without the flag, which a database connection may refuse
            boolean interrupted = Thread.interrupted();
            try {
                return self.findDelivery(id);
            } finally {
                if (interrupted) {
                    Thread.currentThread().interrupt();
                }
            }
        }
        if (!answer.delivered()) {
            log.info("Webhook delivery {} ({}) failed: {}", outgoing.eventId(), outgoing.type(), answer.error());
        }
        return self.record(id, answer.status(), answer.error(), now);
    }

    @Override
    @CommonTxReadOnly
    public WebhookDelivery findDelivery(long id) throws Exception {
        return deliveryRepository.find(id);
    }

    @Override
    @CommonTx
    public int purgeBefore(Date before) throws Exception {
        return deliveryRepository.purgeBefore(before);
    }

    // --- helpers ---

    private void requireMayUse() throws Exception {
        if (!mayUse(currentUser)) {
            throw new SecurityException("You may not have webhooks");
        }
    }

    private Webhook own(Webhook webhook) throws Exception {
        Webhook own = webhook == null || webhook.getUuid() == null ? null : findForUser(webhook.getUuid());
        if (own == null || own.isDeleted()) {
            throw new IllegalArgumentException("Not a webhook of the user");
        }
        return own;
    }

    private Long userId() {
        try {
            return currentUser.getId();
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static Long ownerId(Webhook webhook) {
        return webhook.getOwner() == null ? null : webhook.getOwner().getId();
    }
}
