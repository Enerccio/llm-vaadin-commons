package com.github.enerccio.llm.commons.domain.webhook;

import com.github.enerccio.llm.commons.bound.ApiRequestAttributes;
import com.github.enerccio.llm.commons.bound.SessionPoint;
import com.github.enerccio.llm.commons.bound.ThreadCopyRequestAttributes.InRequestScope;
import com.github.enerccio.llm.commons.domain.security.model.User;
import com.github.enerccio.llm.commons.domain.model.impl.Webhook;
import com.github.enerccio.llm.commons.domain.model.impl.WebhookDelivery;
import com.github.enerccio.llm.commons.domain.service.WebhookService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.InitializingBean;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Lazy;

import java.time.LocalDateTime;
import java.util.*;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * The webhooks' background thread: sends the deliveries that are due (woken after a transaction that queued one commits,
 * and every {@link #DELIVERY_SECONDS} for the retries and those a restart left), makes the scheduled events every minute
 * as each user, and deletes the deliveries older than {@link #KEEP_DAYS} days. One thread, so a slow receiver holds up only
 * the webhooks, never a request. The scheduled events are those of the {@link WebhookEventSource} beans.
 */
public class WebhookWorker implements InitializingBean, DisposableBean {

    private static final Logger log = LoggerFactory.getLogger(WebhookWorker.class);

    static final int DELIVERY_SECONDS = 20;
    static final int SCHEDULE_SECONDS = 60;
    static final int KEEP_DAYS = 30;
    private static final int BATCH = 50;

    @Autowired
    @Lazy
    private WebhookService webhookService;

    @Autowired
    private ObjectProvider<WebhookEventSource> sources;

    private boolean autoStart = true;
    private ScheduledExecutorService executor;

    /** Whether the thread starts with the application (the tests drive the worker themselves). */
    public void setAutoStart(boolean autoStart) {
        this.autoStart = autoStart;
    }

    @Override
    public void afterPropertiesSet() {
        if (!autoStart) {
            return;
        }
        executor = Executors.newSingleThreadScheduledExecutor(task -> {
            Thread thread = new Thread(task, "webhooks");
            thread.setDaemon(true);
            return thread;
        });
        executor.scheduleWithFixedDelay(this::deliverQuietly, DELIVERY_SECONDS, DELIVERY_SECONDS, TimeUnit.SECONDS);
        executor.scheduleWithFixedDelay(this::scheduleQuietly, SCHEDULE_SECONDS, SCHEDULE_SECONDS, TimeUnit.SECONDS);
        executor.scheduleWithFixedDelay(this::purgeQuietly, 1, 6 * 60, TimeUnit.MINUTES);
    }

    /** Sends what is due soon, off the caller's thread. */
    public void wake() {
        if (executor == null) {
            return;
        }
        try {
            executor.execute(this::deliverQuietly);
        } catch (RejectedExecutionException e) {
            // the server is going down; the deliveries are sent after the restart
        }
    }

    private void deliverQuietly() {
        try {
            deliverDue(System.currentTimeMillis());
        } catch (Exception e) {
            log.warn("The webhook deliveries were not sent", e);
        }
    }

    private void scheduleQuietly() {
        try {
            runScheduled(LocalDateTime.now());
        } catch (Exception e) {
            log.warn("The scheduled webhook events were not made", e);
        }
    }

    private void purgeQuietly() {
        try {
            int purged = webhookService.purgeBefore(new Date(System.currentTimeMillis() - KEEP_DAYS * 24L * 3600 * 1000));
            if (purged > 0) {
                log.debug("Deleted {} old webhook deliveries", purged);
            }
        } catch (Exception e) {
            log.warn("The old webhook deliveries were not deleted", e);
        }
    }

    /** Attempts every delivery due at the time (epoch milliseconds); how many attempts were made. */
    public synchronized int deliverDue(long now) throws Exception {
        int attempted = 0;
        Set<Long> seen = new HashSet<>();
        while (true) {
            List<WebhookDelivery> due = webhookService.findDue(now, BATCH);
            due.removeIf(delivery -> !seen.add(delivery.getId()));
            if (due.isEmpty()) {
                return attempted;
            }
            for (WebhookDelivery delivery : due) {
                webhookService.attempt(delivery.getId(), now);
                attempted++;
            }
        }
    }

    /** Makes the scheduled events due at the time, as each user who has a webhook on. */
    public synchronized void runScheduled(LocalDateTime now) throws Exception {
        Map<Long, User> owners = new LinkedHashMap<>();
        for (Webhook webhook : webhookService.findAllEnabled()) {
            if (webhook.getOwner() != null) {
                owners.putIfAbsent(webhook.getOwner().getId(), webhook.getOwner());
            }
        }
        for (User owner : owners.values()) {
            try (ApiRequestAttributes attributes = new ApiRequestAttributes(owner, new SessionPoint());
                 InRequestScope _ = new InRequestScope(attributes)) {
                for (WebhookEventSource source : sources.orderedStream().toList()) {
                    try {
                        source.runScheduled(now);
                    } catch (Exception e) {
                        log.warn("The scheduled webhook events of {} were not made", source.getClass().getSimpleName(), e);
                    }
                }
            }
        }
    }

    @Override
    public void destroy() {
        if (executor != null) {
            executor.shutdownNow();
        }
    }
}
