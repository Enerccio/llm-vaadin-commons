package com.github.enerccio.llm.commons.extensions;

import com.github.enerccio.llm.commons.domain.components.ModelReplacement;

import java.util.function.Supplier;

/**
 * What the extensions do when the user replaces a model by another one ({@code ModelReplacementService}, the area of the extensions). An
 * extension that stores a model of its own (in its settings, in what it keeps with an object) autowires this bean and registers a
 * {@link Replacer} in {@code onExtensionLoad}; it goes with the extension when that is unloaded.
 * <p>
 * The application declares the bean (this class).
 */
public class ModelReplacers extends KeyedExtensionRegistry<ModelReplacers.Replacer> {

    /**
     * The replacement in one extension.
     *
     * @param key    unique, for example the symbolic name of the extension
     * @param label  the name of the extension in the language of the session, for the message when it fails
     * @param action replaces the old model by the new one in everything of the current user
     */
    public record Replacer(String key, Supplier<String> label, Action action) {
    }

    /** Replaces a model in what an extension stores. */
    @FunctionalInterface
    public interface Action {

        /**
         * Called on the thread of the user, in the transaction of the whole replacement: an exception takes back all of it. It saves what it
         * changed without changing its date.
         *
         * @param replacement the old and the new model
         * @return how many references were replaced
         */
        int replace(ModelReplacement replacement) throws Exception;
    }

    /** The registry of the replacers, by key. */
    public ModelReplacers() {
        super(Replacer::key);
    }
}
