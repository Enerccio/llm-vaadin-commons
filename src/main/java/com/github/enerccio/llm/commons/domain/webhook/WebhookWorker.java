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
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * The webhooks' background work, never on a request's thread. The thread {@code webhooks} looks for the deliveries that
 * are due (woken after a transaction that queued one commits, and every {@link #DELIVERY_SECONDS} for the retries and
 * those a restart left), makes the scheduled events every minute as each user, and deletes the deliveries older than
 * {@link #KEEP_DAYS} days; it calls no receiver itself, so none holds these up. The calls are made by up to
 * {@link #SENDERS} threads {@code webhook-delivery-n}: the due deliveries of one user are sent one after the other, the
 * oldest first (so those of one webhook keep their order), and those of different users at the same time. A user whose
 * receiver is slow has one of the threads at most, and the others' deliveries go on. The scheduled events are those of
 * the {@link WebhookEventSource} beans.
 */
public class WebhookWorker implements InitializingBean, DisposableBean {

    private static final Logger log = LoggerFactory.getLogger(WebhookWorker.class);

    static final int DELIVERY_SECONDS = 20;
    static final int SCHEDULE_SECONDS = 60;
    static final int KEEP_DAYS = 30;
    /** The threads that call receivers: the users whose deliveries are sent at the same time. */
    static final int SENDERS = 4;
    private static final int BATCH = 50;
    // the deliveries of a user nobody owns (none is made so) go together
    private static final Long NO_OWNER = -1L;

    @Autowired
    @Lazy
    private WebhookService webhookService;

    @Autowired
    private ObjectProvider<WebhookEventSource> sources;

    private boolean autoStart = true;
    private ScheduledExecutorService executor;
    private volatile ExecutorService senders;
    private volatile boolean stopped;
    // the users whose deliveries a sender thread has now: nobody else attempts them meanwhile
    private final Set<Long> sending = ConcurrentHashMap.newKeySet();
    // a look for due deliveries is queued on the thread: another wake adds nothing
    private final AtomicBoolean woken = new AtomicBoolean();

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
        executor.scheduleWithFixedDelay(this::sendQuietly, DELIVERY_SECONDS, DELIVERY_SECONDS, TimeUnit.SECONDS);
        executor.scheduleWithFixedDelay(this::scheduleQuietly, SCHEDULE_SECONDS, SCHEDULE_SECONDS, TimeUnit.SECONDS);
        executor.scheduleWithFixedDelay(this::purgeQuietly, 1, 6 * 60, TimeUnit.MINUTES);
    }

    /** The threads that call the receivers, made when first needed; they end when there is nothing to send. */
    private ExecutorService senders() {
        ExecutorService made = senders;
        return made != null ? made : makeSenders();
    }

    private ExecutorService makeSenders() {
        synchronized (sending) {
            if (stopped) {
                throw new RejectedExecutionException("The webhooks are stopped");
            }
            if (senders != null) {
                return senders;
            }
            AtomicInteger number = new AtomicInteger();
            ThreadPoolExecutor pool = new ThreadPoolExecutor(SENDERS, SENDERS, 30, TimeUnit.SECONDS, new LinkedBlockingQueue<>(), task -> {
                Thread thread = new Thread(task, "webhook-delivery-" + number.incrementAndGet());
                thread.setDaemon(true);
                return thread;
            });
            pool.allowCoreThreadTimeOut(true);
            senders = pool;
            return pool;
        }
    }

    /**
     * Sends what is due soon, off the caller's thread. Cheap to call often: while one look for due deliveries waits to
     * run, more calls add nothing.
     */
    public void wake() {
        if (executor == null || !woken.compareAndSet(false, true)) {
            return;
        }
        try {
            executor.execute(() -> {
                // what is queued from here on needs a look of its own
                woken.set(false);
                sendQuietly();
            });
        } catch (RejectedExecutionException e) {
            // the server is going down; the deliveries are sent after the restart
            woken.set(false);
        }
    }

    private void sendQuietly() {
        try {
            sendDue(System.currentTimeMillis());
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

    /** The ids of the deliveries by their user, the users and each one's deliveries in the order they are due. */
    private static Map<Long, List<Long>> byOwner(List<WebhookDelivery> due) {
        Map<Long, List<Long>> byOwner = new LinkedHashMap<>();
        for (WebhookDelivery delivery : due) {
            Long owner = delivery.getOwner() == null || delivery.getOwner().getId() == null ? NO_OWNER : delivery.getOwner().getId();
            byOwner.computeIfAbsent(owner, _ -> new ArrayList<>()).add(delivery.getId());
        }
        return byOwner;
    }

    /** Attempts the deliveries one after the other; how many. Stops when the thread is interrupted (the server stops). */
    private int attempt(List<Long> deliveries, long now) throws Exception {
        int attempted = 0;
        for (Long delivery : deliveries) {
            if (Thread.currentThread().isInterrupted()) {
                break;
            }
            webhookService.attempt(delivery, now);
            attempted++;
        }
        return attempted;
    }

    /**
     * Hands the deliveries due at the time to the sender threads, a user's together, and returns without waiting for
     * them: the users whose deliveries are being sent are left out, the others' are found whatever those have waiting.
     */
    private void sendDue(long now) throws Exception {
        List<WebhookDelivery> due = webhookService.findDue(now, BATCH, new HashSet<>(sending));
        for (Map.Entry<Long, List<Long>> entry : byOwner(due).entrySet()) {
            Long owner = entry.getKey();
            if (!sending.add(owner)) {
                continue;
            }
            try {
                senders().execute(() -> {
                    boolean done = false;
                    try {
                        attempt(entry.getValue(), now);
                        done = !Thread.currentThread().isInterrupted();
                    } catch (Exception e) {
                        log.warn("The webhook deliveries were not sent", e);
                    } finally {
                        sending.remove(owner);
                    }
                    if (done) {
                        // what became due meanwhile, and what did not fit this time; after a failure the next look is the timer's
                        wake();
                    }
                });
            } catch (RejectedExecutionException e) {
                // the server is going down; the deliveries are sent after the restart
                sending.remove(owner);
            }
        }
    }

    /**
     * Attempts every delivery due at the time (epoch milliseconds) and waits for the attempts; how many were made. As
     * the background sender does it: a user's deliveries one after the other, different users' at the same time. The
     * deliveries of a user that the background sender has right now are left to it.
     */
    public synchronized int deliverDue(long now) throws Exception {
        int attempted = 0;
        Set<Long> seen = new HashSet<>();
        while (true) {
            List<WebhookDelivery> due = webhookService.findDue(now, BATCH);
            due.removeIf(delivery -> !seen.add(delivery.getId()));
            if (due.isEmpty()) {
                return attempted;
            }
            List<Future<Integer>> running = new ArrayList<>();
            for (Map.Entry<Long, List<Long>> entry : byOwner(due).entrySet()) {
                Long owner = entry.getKey();
                running.add(senders().submit(() -> {
                    if (!sending.add(owner)) {
                        return 0;
                    }
                    try {
                        return attempt(entry.getValue(), now);
                    } finally {
                        sending.remove(owner);
                    }
                }));
            }
            Exception failed = null;
            for (Future<Integer> one : running) {
                try {
                    attempted += one.get();
                } catch (ExecutionException e) {
                    failed = e.getCause() instanceof Exception cause ? cause : e;
                }
            }
            if (failed != null) {
                throw failed;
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

    /**
     * Stops the threads. A call in flight is cut off and is no attempt: its delivery waits as it did and is sent after
     * the restart.
     */
    @Override
    public void destroy() {
        if (executor != null) {
            executor.shutdownNow();
        }
        synchronized (sending) {
            stopped = true;
            if (senders != null) {
                senders.shutdownNow();
            }
        }
    }
}
