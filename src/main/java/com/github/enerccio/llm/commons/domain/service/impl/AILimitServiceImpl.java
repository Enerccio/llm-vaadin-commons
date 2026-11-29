package com.github.enerccio.llm.commons.domain.service.impl;

import com.github.enerccio.llm.commons.domain.collections.LimitStrategy;
import com.github.enerccio.llm.commons.domain.components.AILimit;
import com.github.enerccio.llm.commons.domain.components.AILimits;
import com.github.enerccio.llm.commons.domain.components.LimitStatus;
import com.github.enerccio.llm.commons.domain.model.impl.AI;
import com.github.enerccio.llm.commons.domain.model.impl.Usage;
import com.github.enerccio.llm.commons.domain.security.AdminGuard;
import com.github.enerccio.llm.commons.domain.security.model.User;
import com.github.enerccio.llm.commons.domain.security.service.UserService;
import com.github.enerccio.llm.commons.domain.service.AILimitService;
import com.github.enerccio.llm.commons.domain.service.AIService;
import com.github.enerccio.llm.commons.domain.service.InferenceException;
import com.github.enerccio.llm.commons.domain.service.InferenceException.Type;
import com.github.enerccio.llm.commons.domain.service.UsageService;
import com.github.enerccio.llm.commons.domain.traits.CommonTx;
import com.github.enerccio.llm.commons.domain.traits.CommonTxReadOnly;
import com.github.enerccio.llm.commons.utils.AppClock;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Map;
import org.springframework.context.annotation.Lazy;
import java.time.Duration;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * The implementation of {@link com.github.enerccio.llm.commons.domain.service.AILimitService}: the limits of the users of shared AIs and
 * the check before a request.
 */
public class AILimitServiceImpl implements AILimitService {

    @Autowired
    private AIService aiService;

    @Autowired
    private UsageService usageService;

    @Autowired
    private UserService userService;

    @Autowired
    private AdminGuard adminGuard;

    @Autowired
    private User currentUser;

    @Autowired
    @Lazy
    private AILimitService self;

    /**
     * The part of the reserved response a hold counts: answers are usually far shorter than their budget, so holding it all would
     * refuse parallel requests that fit; what goes over is counted for real at the end.
     */
    static final double HELD_RESPONSE_SHARE = 0.5;

    /** A hold nobody closed (a path that ended without recording) stops counting after this. */
    static final Duration HOLD_EXPIRY = Duration.ofMinutes(15);

    // per AI and user: the holds of the running requests; the list is also the lock of the check and the hold
    private final Map<String, List<OpenHold>> holds = new ConcurrentHashMap<>();

    private final class OpenHold implements Hold {
        private final List<OpenHold> of;
        private final long prefill;
        private final long generated;
        private final long expires = System.nanoTime() + HOLD_EXPIRY.toNanos();
        private final AtomicBoolean closed = new AtomicBoolean();

        private OpenHold(List<OpenHold> of, long prefill, long generated) {
            this.of = of;
            this.prefill = prefill;
            this.generated = generated;
        }

        private boolean expired(long now) {
            return now - expires > 0;
        }

        @Override
        public void close() {
            if (closed.compareAndSet(false, true)) {
                synchronized (of) {
                    of.remove(this);
                }
            }
        }
    }

    @Override
    @CommonTxReadOnly
    public List<Entry> findLimits(AI ai) throws Exception {
        AI stored = loadForAdmin(ai);
        List<Entry> entries = new ArrayList<>();
        for (Map.Entry<String, AILimit> e : AILimits.read(stored).entrySet()) {
            Long userId = userService.find(e.getKey());
            User user = userId == null ? null : userService.find(userId);
            if (user != null && !user.isDeleted()) {
                entries.add(new Entry(user, e.getValue()));
            }
        }
        return entries;
    }

    @Override
    @CommonTx
    public void setLimit(AI ai, User user, AILimit limit) throws Exception {
        AI stored = loadForAdmin(ai);
        if (!stored.isShared()) {
            throw new IllegalArgumentException("Limits are for shared AIs");
        }
        if (limit.validate() != null) {
            throw new IllegalArgumentException("Invalid limit: " + limit.validate());
        }
        Map<String, AILimit> limits = AILimits.read(stored);
        limits.put(user.getUuid(), limit);
        AILimits.write(stored, limits);
        aiService.save(stored);
    }

    @Override
    @CommonTx
    public void removeLimit(AI ai, User user) throws Exception {
        AI stored = loadForAdmin(ai);
        Map<String, AILimit> limits = AILimits.read(stored);
        if (limits.remove(user.getUuid()) != null) {
            AILimits.write(stored, limits);
            aiService.save(stored);
        }
    }

    @Override
    @CommonTxReadOnly
    public AILimit getLimit(AI ai) throws Exception {
        return AILimits.of(findAi(ai), currentUserUuid());
    }

    @Override
    @CommonTxReadOnly
    public LimitStatus getStatus(AI ai) throws Exception {
        AI stored = findAi(ai);
        AILimit limit = AILimits.of(stored, currentUserUuid());
        if (limit.getStrategy() != LimitStrategy.TOKEN_LIMIT) {
            return new LimitStatus(limit, 0, 0, null);
        }
        Date now = AppClock.now();
        Date periodStart = limit.getResetStrategy().periodStart(now);
        Date resetsAt = limit.getResetStrategy().nextReset(now);
        Usage usage = usageService.findForUser(stored);
        // not used in this period: the counters are from an earlier one
        if (usage == null || usage.getLastUsed() == null || usage.getLastUsed().before(periodStart)) {
            return new LimitStatus(limit, 0, 0, resetsAt);
        }
        return new LimitStatus(limit, usage.getPeriodPrefillTokens(), usage.getPeriodGeneratedTokens(), resetsAt);
    }

    @Override
    @CommonTxReadOnly
    public void check(AI ai, long promptTokens, long reservedTokens) throws Exception {
        LimitStatus.Block block = getStatus(ai).block(promptTokens, reservedTokens);
        if (block == null) {
            return;
        }
        throw new InferenceException(block == LimitStatus.Block.NOT_AVAILABLE ? Type.NOT_AVAILABLE : Type.LIMIT_REACHED,
                null, null, null);
    }

    /**
     * Not in a transaction of its own: the status is read inside the lock (through the proxy, a new read), so it sees the usage a
     * request recorded before it gave its hold back.
     */
    @Override
    public Hold hold(AI ai, long promptTokens, long reservedTokens) throws Exception {
        LimitStatus first = self.getStatus(ai);
        if (first.limit().getStrategy() != LimitStrategy.TOKEN_LIMIT) {
            throwIfBlocked(first.block(promptTokens, reservedTokens));
            return Hold.NONE;
        }
        List<OpenHold> open = holds.computeIfAbsent(ai.getId() + ":" + currentUserKey(), _ -> new ArrayList<>());
        synchronized (open) {
            long now = System.nanoTime();
            open.removeIf(hold -> hold.expired(now));
            long prefill = 0;
            long generated = 0;
            for (OpenHold hold : open) {
                prefill += hold.prefill;
                generated += hold.generated;
            }
            throwIfBlocked(self.getStatus(ai).plus(prefill, generated).block(promptTokens, reservedTokens));
            OpenHold hold = new OpenHold(open, Math.max(0, promptTokens), (long) Math.ceil(Math.max(0, reservedTokens) * HELD_RESPONSE_SHARE));
            open.add(hold);
            return hold;
        }
    }

    private String currentUserKey() throws Exception {
        return currentUser.getId() == null ? "" : String.valueOf(currentUser.getId());
    }

    private static void throwIfBlocked(LimitStatus.Block block) {
        if (block != null) {
            throw new InferenceException(block == LimitStatus.Block.NOT_AVAILABLE ? Type.NOT_AVAILABLE : Type.LIMIT_REACHED,
                    null, null, null);
        }
    }

    private AI findAi(AI ai) throws Exception {
        return ai == null || ai.getId() == null ? null : aiService.find(ai.getId());
    }

    /**
     * The uuid is not in the session's copy of the user.
     */
    private String currentUserUuid() throws Exception {
        User user = currentUser.getId() == null ? null : userService.find(currentUser.getId());
        return user == null ? null : user.getUuid();
    }

    private AI loadForAdmin(AI ai) throws Exception {
        adminGuard.requireAdmin();
        AI stored = findAi(ai);
        if (stored == null) {
            throw new IllegalArgumentException("Unknown AI");
        }
        if (!aiService.isOwnedByCurrentUser(stored)) {
            throw new SecurityException("Only the owner can change an AI");
        }
        return stored;
    }
}
