package com.github.enerccio.llm.commons.domain.service;

import com.github.enerccio.llm.commons.domain.collections.AIType;
import com.github.enerccio.llm.commons.domain.model.impl.AI;
import com.github.enerccio.llm.commons.domain.model.impl.ExtensionAI;
import com.github.enerccio.llm.commons.extensions.ExtensionAIFactory;

import java.util.List;

/**
 * Makes the {@link InferenceService} of an AI, from the providers of the platform and those of extensions, wrapped with the connections of
 * the AI and the listeners; and the role of function results per model.
 */
public interface InferenceServices {

    /**
     * The inference service of the AI, created once and cached in the AI. For an
     * {@link ExtensionAI} it is created by the
     * {@link ExtensionAIFactory} of its extension.
     *
     * @return null when there is no AI, or when the extension of an ExtensionAI is not loaded (see
     * {@link #forAIOrThrow})
     */
    InferenceService forAI(AI ai) throws Exception;

    /**
     * Like {@link #forAI}, for code that can't go on without the service.
     *
     * @return the service, null only when there is no AI
     * @throws InferenceException of the type {@link InferenceException.Type#EXTENSION_UNAVAILABLE} when the extension of
     *                            the AI is not loaded, the user is told to load it
     */
    default InferenceService forAIOrThrow(AI ai) throws Exception {
        InferenceService service = forAI(ai);
        if (service == null && ai != null && ai.getAiType() == AIType.EXTENSION) {
            String extensionId = ai instanceof ExtensionAI extensionAI ? extensionAI.getExtensionId() : "?";
            throw new InferenceException(InferenceException.Type.EXTENSION_UNAVAILABLE, null, null,
                    new IllegalStateException("Extension " + extensionId + " is not loaded"));
        }
        return service;
    }

    /**
     * Makes the provider of an extension available: AIs of the type Extension with its id can be created and used.
     * Called by the extension when it is loaded, undone with {@link #unregisterExtensionFactory} when it is unloaded.
     *
     * @throws IllegalStateException when another factory has the same id
     */
    void registerExtensionFactory(ExtensionAIFactory factory);

    /** Removes a factory that {@code registerExtensionFactory} added, in {@code onExtensionUnload}. */
    void unregisterExtensionFactory(ExtensionAIFactory factory);

    /**
     * @return the factory with the id, null when the extension is not loaded
     */
    ExtensionAIFactory getExtensionFactory(String extensionId);

    /**
     * The factories of the extensions that are loaded now, ordered by name.
     */
    List<ExtensionAIFactory> getExtensionFactories();

    /**
     * Encrypts a secret (an API key, a token) with the installation key, for the settings of an
     * {@link ExtensionAI}: they are stored as they are, the AI of an
     * extension has no encrypted column. Null and empty values are returned as they are.
     */
    String protectSecret(String secret);

    /**
     * Decrypts what {@link #protectSecret} returned; null for a secret that was encrypted with another installation's key.
     */
    String revealSecret(String protectedSecret);

    /**
     * The value of the header {@value InferenceSession#HEADER} for the request that starts on this thread now: an
     * opaque hash (hex) of the current user and of the kind of work named by the open {@link InferenceSession}. The
     * same user and kind always give the same value, other users and kinds give other ones. An inference service
     * calls it in the thread that starts the request and sends the value to the provider, which may use it for its
     * prompt cache.
     *
     * @return null when no {@link InferenceSession} is open or there is no user
     */
    String currentSessionId();

    /**
     * The functions the LLM can call, compiled once per interface. See {@link FunctionRegistry}.
     */
    FunctionRegistry getFunctionRegistry();

    /**
     * Lets an extension change the role the results of function calls are sent with ({@link #DEFAULT_TOOL_ROLE}), for
     * models whose chat template expects another name. Remove it again when the extension is unloaded.
     */
    void addToolRoleResolver(ToolRoleResolver resolver);

    /** Removes a resolver that {@code addToolRoleResolver} added. */
    void removeToolRoleResolver(ToolRoleResolver resolver);

    /**
     * The role to send the results of function calls to the AI's model with: the answer of the first resolver that
     * has one, otherwise {@link #DEFAULT_TOOL_ROLE}.
     */
    String resolveToolRole(AI ai);

    /** The role of the results of function calls in the OpenAI chat API. */
    String DEFAULT_TOOL_ROLE = "tool";

    /**
     * Chooses the role of the results of function calls for the model of an AI (some chat templates want another one than {@code tool}).
     */
    interface ToolRoleResolver {

        /**
         * @return the role for the AI's model, null to leave it to the other resolvers
         */
        String toolRole(AI ai);

    }

    /** Makes the inference service of an AI of one kind. */
    interface InferenceProvider {

        /** The inference service of the AI. */
        InferenceService create(AI ai) throws Exception;

    }

}
