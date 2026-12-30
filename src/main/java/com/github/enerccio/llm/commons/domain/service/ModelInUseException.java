package com.github.enerccio.llm.commons.domain.service;

import com.github.enerccio.llm.commons.loc.L;
import com.github.enerccio.llm.commons.loc.Localization;

import java.util.List;

/** A model that can't be replaced because somebody works with it now. */
public class ModelInUseException extends LockedException {

    private final List<String> uses;

    /** @param uses who uses the model, as {@link ModelReplacementService#findUses} says */
    public ModelInUseException(List<String> uses) {
        super("The model is in use: " + String.join(", ", uses), String.join(", ", uses));
        this.uses = List.copyOf(uses);
    }

    /** Who uses the model. */
    public List<String> getUses() {
        return uses;
    }

    @Override
    public String describe(Localization loc) {
        return String.format(loc.getValue(L.ERROR_MODEL_IN_USE), String.join(", ", uses));
    }
}
