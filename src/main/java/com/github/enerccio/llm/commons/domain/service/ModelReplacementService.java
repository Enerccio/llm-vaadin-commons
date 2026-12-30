package com.github.enerccio.llm.commons.domain.service;

import com.github.enerccio.llm.commons.domain.model.impl.AI;

import java.util.Collection;
import java.util.List;

/**
 * Replaces a model by another one in everything the current user stored, in the areas they choose ({@link ModelScope}).
 */
public interface ModelReplacementService {

    /** The areas a model can be replaced in, in the order they are shown. */
    List<ModelScope> getScopes();

    /**
     * Who uses the model now, in the language of the session; empty when it is free. It is in use while a request is on its way to it or
     * waits for it (of any user), while a run that asked it works, and as long as an area says so ({@link ModelScope#findUses}).
     */
    List<String> findUses(AI ai) throws Exception;

    /**
     * Replaces the model in the areas, all or nothing.
     *
     * @param from     the model to replace, one the user can use
     * @param to       the model to put in its place, another one the user can use
     * @param scopeIds the ids of the areas
     * @return how many references were replaced
     * @throws ModelInUseException      when somebody uses the model now
     * @throws IllegalArgumentException when a model does not exist, both are the same, or an area is unknown or none is given
     */
    int replace(AI from, AI to, Collection<String> scopeIds) throws Exception;
}
