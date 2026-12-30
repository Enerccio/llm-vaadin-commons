package com.github.enerccio.llm.commons.domain.service.impl;

import com.github.enerccio.llm.commons.domain.components.ModelReplacement;
import com.github.enerccio.llm.commons.domain.model.impl.AI;
import com.github.enerccio.llm.commons.domain.security.model.User;
import com.github.enerccio.llm.commons.domain.service.*;
import com.github.enerccio.llm.commons.domain.service.run.Runs;
import com.github.enerccio.llm.commons.domain.traits.CommonTx;
import com.github.enerccio.llm.commons.domain.traits.CommonTxReadOnly;
import com.github.enerccio.llm.commons.loc.L;
import com.github.enerccio.llm.commons.loc.Localization;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.*;

/** The implementation of {@link com.github.enerccio.llm.commons.domain.service.ModelReplacementService} over the {@link ModelScope} beans. */
public class ModelReplacementServiceImpl implements ModelReplacementService {

    private static final Logger log = LoggerFactory.getLogger(ModelReplacementServiceImpl.class);

    @Autowired
    private AIService aiService;

    @Autowired
    private AIGate aiGate;

    @Autowired
    private Localization loc;

    @Autowired
    private User currentUser;

    @Autowired
    private List<ModelScope> scopes;

    @Override
    public List<ModelScope> getScopes() {
        return List.copyOf(scopes);
    }

    @Override
    @CommonTxReadOnly
    public List<String> findUses(AI ai) throws Exception {
        if (ai == null || ai.getUuid() == null) {
            return List.of();
        }
        Set<String> uses = new LinkedHashSet<>();
        List<Runs.Run> using = Runs.all().stream().filter(run -> run.isUsingModel(ai.getUuid())).toList();
        // what another user does with a shared model is not told, only that it is used
        using.stream().filter(run -> Objects.equals(run.getOwnerId(), currentUser.getId())).forEach(run -> uses.add(run.getLabel()));
        for (ModelScope scope : scopes) {
            uses.addAll(scope.findUses(ai, loc));
        }
        if (uses.isEmpty() && (!using.isEmpty() || aiGate.active(ai) + aiGate.waiting(ai) > 0)) {
            uses.add(loc.getValue(L.MSG_MODEL_ANSWERS_NOW));
        }
        return List.copyOf(uses);
    }

    @Override
    @CommonTx
    public int replace(AI from, AI to, Collection<String> scopeIds) throws Exception {
        AI old = from == null ? null : aiService.findForUser(from.getUuid());
        AI replacing = to == null ? null : aiService.findForUser(to.getUuid());
        if (old == null || replacing == null) {
            throw new IllegalArgumentException("The model does not exist");
        }
        if (old.getId().equals(replacing.getId())) {
            throw new IllegalArgumentException("A model can't be replaced by itself");
        }
        List<ModelScope> chosen = scopes.stream().filter(scope -> scopeIds.contains(scope.getId())).toList();
        if (chosen.isEmpty() || chosen.size() != new HashSet<>(scopeIds).size()) {
            throw new IllegalArgumentException("Not the areas a model can be replaced in: " + scopeIds);
        }
        List<String> uses = findUses(old);
        if (!uses.isEmpty()) {
            throw new ModelInUseException(uses);
        }
        ModelReplacement replacement = new ModelReplacement(old, replacing);
        int count = 0;
        for (ModelScope scope : chosen) {
            int replaced = scope.replace(replacement);
            log.info("The model {} was replaced by {} in {}: {} references", old.getUuid(), replacing.getUuid(), scope.getId(), replaced);
            count += replaced;
        }
        return count;
    }
}
