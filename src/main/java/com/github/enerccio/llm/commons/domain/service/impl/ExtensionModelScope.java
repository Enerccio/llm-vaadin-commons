package com.github.enerccio.llm.commons.domain.service.impl;

import com.github.enerccio.llm.commons.domain.components.ModelReplacement;
import com.github.enerccio.llm.commons.domain.service.LockedException;
import com.github.enerccio.llm.commons.domain.service.ModelScope;
import com.github.enerccio.llm.commons.extensions.ModelReplacers;
import com.github.enerccio.llm.commons.loc.L;
import com.github.enerccio.llm.commons.loc.Localization;
import org.springframework.beans.factory.annotation.Autowired;

/** The area of the extensions: every loaded extension that registered itself with {@link ModelReplacers}. */
public class ExtensionModelScope implements ModelScope {

    /** The id of the area. */
    public static final String ID = "extensions";

    @Autowired
    private ModelReplacers replacers;

    @Override
    public String getId() {
        return ID;
    }

    @Override
    public String getLabel(Localization loc) {
        return loc.getValue(L.LABEL_EXTENSIONS);
    }

    @Override
    public String getHelp(Localization loc) {
        return loc.getValue(L.HELP_REPLACE_MODEL_EXTENSIONS);
    }

    @Override
    public int replace(ModelReplacement replacement) throws Exception {
        int count = 0;
        for (ModelReplacers.Replacer replacer : replacers.getEntries()) {
            try {
                count += replacer.action().replace(replacement);
            } catch (LockedException e) {
                throw e;
            } catch (Exception e) {
                throw new IllegalStateException("The extension " + replacer.label().get() + " could not replace the model", e);
            }
        }
        return count;
    }
}
