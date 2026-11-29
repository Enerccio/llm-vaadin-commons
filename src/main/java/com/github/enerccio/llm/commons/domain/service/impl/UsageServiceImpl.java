package com.github.enerccio.llm.commons.domain.service.impl;

import com.github.enerccio.llm.commons.domain.collections.LimitStrategy;
import com.github.enerccio.llm.commons.domain.components.AILimit;
import com.github.enerccio.llm.commons.domain.model.impl.AI;
import com.github.enerccio.llm.commons.domain.model.impl.Usage;
import com.github.enerccio.llm.commons.domain.repository.UsageRepository;
import com.github.enerccio.llm.commons.domain.security.AdminGuard;
import com.github.enerccio.llm.commons.domain.service.*;
import com.github.enerccio.llm.commons.domain.traits.CommonTx;
import com.github.enerccio.llm.commons.domain.traits.CommonTxReadOnly;
import com.github.enerccio.llm.commons.domain.traits.NoTx;
import com.github.enerccio.llm.commons.utils.AppClock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Lazy;

import java.util.Date;
import java.util.List;
import java.util.Objects;

/**
 * The implementation of {@link com.github.enerccio.llm.commons.domain.service.UsageService}: the tokens of the users per AI, counted in
 * SQL.
 */
public class UsageServiceImpl extends OwnedServiceImpl<Usage, UsageRepository> implements UsageService {

    private static final Logger log = LoggerFactory.getLogger(UsageServiceImpl.class);

    /**
     * The first use of an AI creates the usage; the lock is held until that transaction committed, so two parallel
     * first uses don't both create it.
     */
    private final Object createLock = new Object();

    @Autowired
    @Lazy
    private UsageService self;

    @Autowired
    private AIService aiService;

    @Autowired
    @Lazy
    private AILimitService limitService;

    @Autowired
    private AdminGuard adminGuard;

    /** Told of every counted request (the statistics of an object), looked up at each use. */
    @Autowired
    private ObjectProvider<UsageListener> listeners;

    @Override
    @NoTx
    public void record(AI ai, long prefillTokens, long generatedTokens) {
        if (ai == null || ai.getId() == null) {
            return;
        }
        try {
            synchronized (createLock) {
                self.add(ai, Math.max(0, prefillTokens), Math.max(0, generatedTokens));
            }
        } catch (Exception e) {
            log.warn("Failed to count the usage of AI {}", ai.getId(), e);
        }
        Long context = UsageContext.current();
        listeners.orderedStream().forEach(listener -> {
            try {
                listener.counted(context, prefillTokens, generatedTokens);
            } catch (RuntimeException e) {
                log.warn("A listener of the usage failed for {}", context, e);
            }
        });
    }

    @Override
    @CommonTx
    public void add(AI ai, long prefillTokens, long generatedTokens) throws Exception {
        if (currentUser.getId() == null) {
            // no user to count it for (a thread without a session): not saved as the usage of nobody
            log.warn("The usage of AI {} was not counted, there is no user", ai.getId());
            return;
        }
        AI stored = aiService.find(ai.getId());
        // the tokens since the last reset are counted only for a user with a token limit, and start from zero in a new period
        AILimit limit = limitService.getLimit(stored);
        boolean limited = limit.getStrategy() == LimitStrategy.TOKEN_LIMIT;
        Date now = AppClock.now();
        if (limited) {
            getRepository().resetPeriod(ai, currentUser, limit.getResetStrategy().periodStart(now));
        }
        if (getRepository().add(ai, currentUser, prefillTokens, generatedTokens, limited) > 0) {
            return;
        }
        Usage usage = new Usage();
        usage.setAi(stored);
        usage.setPrefillTokens(prefillTokens);
        usage.setGeneratedTokens(generatedTokens);
        if (limited) {
            usage.setPeriodPrefillTokens(prefillTokens);
            usage.setPeriodGeneratedTokens(generatedTokens);
        }
        usage.setRequests(1);
        usage.setLastUsed(now);
        save(usage);
    }

    @Override
    @CommonTxReadOnly
    public Usage findForUser(AI ai) throws Exception {
        if (ai == null || ai.getId() == null) {
            return null;
        }
        return getRepository().findByAI(ai, currentUser);
    }

    @Override
    @CommonTxReadOnly
    public List<Usage> findAllForAI(AI ai) throws Exception {
        AI stored = ai == null ? null : aiService.find(ai.getId());
        if (stored == null) {
            return List.of();
        }
        boolean owner = stored.getOwner() != null && Objects.equals(stored.getOwner().getId(), currentUser.getId());
        if (!owner && !adminGuard.isAdmin()) {
            throw new SecurityException("Only the owner of the AI or an administrator can see who uses it");
        }
        return getRepository().findAllByAI(stored);
    }

    @Override
    @CommonTxReadOnly
    public List<Usage> findAllUsages() throws Exception {
        adminGuard.requireAdmin();
        return getRepository().findAllUsages();
    }
}
