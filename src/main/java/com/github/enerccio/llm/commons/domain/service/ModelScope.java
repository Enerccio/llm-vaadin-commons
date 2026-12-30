package com.github.enerccio.llm.commons.domain.service;

import com.github.enerccio.llm.commons.domain.components.ModelReplacement;
import com.github.enerccio.llm.commons.domain.model.impl.AI;
import com.github.enerccio.llm.commons.loc.Localization;

import java.util.List;

/**
 * An area of the application that stores which model it uses, where {@link ModelReplacementService} can replace one model by another. The
 * platform has the one of the extensions ({@code ExtensionModelScope}); an application declares a bean for each of its own (its containers,
 * its agents), and the user chooses among them. The order of the beans is the order on the screen.
 */
public interface ModelScope {

    /** Unique id of the area. */
    String getId();

    /** The name of the area, in the language of the session. */
    String getLabel(Localization loc);

    /** What is replaced there, in the language of the session; null for nothing to say. */
    default String getHelp(Localization loc) {
        return null;
    }

    /**
     * Who works with the model now, by name: while there is anybody the model can't be replaced (in any area). The requests on their way
     * and the runs that asked the model are known without it; this is for what the area alone knows, for example an agent that waits for the
     * user and goes on with the same model.
     */
    default List<String> findUses(AI ai, Localization loc) throws Exception {
        return List.of();
    }

    /**
     * Replaces the model in everything of the current user in the area, in the transaction of the whole replacement: an exception takes back
     * all of it. The dates of the last change of what it saves stay ({@code saveWithoutModification}).
     *
     * @return how many references were replaced
     */
    int replace(ModelReplacement replacement) throws Exception;
}
