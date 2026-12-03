package com.github.enerccio.llm.commons.domain.service.impl;

import com.github.enerccio.llm.commons.Configuration;
import com.github.enerccio.llm.commons.domain.collections.AIType;
import com.github.enerccio.llm.commons.domain.model.impl.AI;
import com.github.enerccio.llm.commons.domain.model.impl.ExtensionAI;
import com.github.enerccio.llm.commons.domain.security.model.User;
import com.github.enerccio.llm.commons.domain.service.*;
import com.github.enerccio.llm.commons.domain.service.impl.inference.GatedInferenceService;
import com.github.enerccio.llm.commons.domain.service.impl.inference.ObservedInferenceService;
import com.github.enerccio.llm.commons.domain.service.impl.inference.PlacedInferenceService;
import com.github.enerccio.llm.commons.domain.service.impl.inference.PromptPlacements;
import com.github.enerccio.llm.commons.domain.traits.SupportedAI;
import com.github.enerccio.llm.commons.extensions.ExtensionAIFactory;
import org.apache.commons.lang3.StringUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.InitializingBean;
import org.springframework.beans.factory.annotation.Autowired;

import java.lang.reflect.Constructor;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

/** The implementation of {@link com.github.enerccio.llm.commons.domain.service.InferenceServices}. */
public class InferenceServicesImpl implements InferenceServices, InitializingBean {
    private static final Logger log = LoggerFactory.getLogger(InferenceServicesImpl.class);

    @Autowired
    private Configuration configuration;

    @Autowired
    private User currentUser;

    @Autowired(required = false)
    private AIGate aiGate;

    @Autowired(required = false)
    private GpuService gpuService;

    private final Map<String, ExtensionAIFactory> extensionFactories = new ConcurrentHashMap<>();

    private List<Class<? extends InferenceService>> inferenceProviders;
    private final Map<AIType, Constructor<? extends InferenceService>> providerMap = new EnumMap<>(AIType.class);
    private final FunctionRegistry functionRegistry = new FunctionRegistryImpl();
    private final List<ToolRoleResolver> toolRoleResolvers = new CopyOnWriteArrayList<>();

    /** The classes of the built-in inference services, by the kind of AI. */
    public List<Class<? extends InferenceService>> getInferenceProviders() {
        return inferenceProviders;
    }

    /** Sets the classes of the built-in inference services, from the Spring configuration. */
    public void setInferenceProviders(List<Class<? extends InferenceService>> services) {
        this.inferenceProviders = services;
    }

    @Override
    public String currentSessionId() {
        InferenceSession.Scope scope = InferenceSession.current();
        if (scope == null) {
            return null;
        }
        try {
            Long userId = currentUser.getId();
            return userId == null ? null : configuration.hmac("session-id", userId + ":" + scope.key());
        } catch (Exception e) {
            // a thread without a session has no user, the request then goes without the header
            log.debug("No session id: {}", e.getMessage());
            return null;
        }
    }

    @Override
    public FunctionRegistry getFunctionRegistry() {
        return functionRegistry;
    }

    @Override
    public void addToolRoleResolver(ToolRoleResolver resolver) {
        toolRoleResolvers.add(resolver);
    }

    @Override
    public void removeToolRoleResolver(ToolRoleResolver resolver) {
        toolRoleResolvers.remove(resolver);
    }

    @Override
    public String resolveToolRole(AI ai) {
        for (ToolRoleResolver resolver : toolRoleResolvers) {
            String role = resolver.toolRole(ai);
            if (role != null && !role.isBlank()) {
                return role;
            }
        }
        return DEFAULT_TOOL_ROLE;
    }

    @Override
    public void afterPropertiesSet() throws Exception {
        if (inferenceProviders == null) {
            return;
        }

        for (Class<? extends InferenceService> clazz : inferenceProviders) {
            SupportedAI annotation = clazz.getAnnotation(SupportedAI.class);
            if (annotation == null) {
                throw new IllegalStateException("Class " + clazz.getName() + " missing @SupportedAI annotation");
            }

            Constructor<? extends InferenceService> constructor = clazz.getConstructor(AI.class);
            providerMap.put(annotation.value(), constructor);
        }
    }

    @Override
    public InferenceService forAI(AI ai) throws Exception {
        InferenceService service = cachedOrCreate(ai);
        if (service == null) {
            return null;
        }
        // listeners (see InferenceSession.addListener) see the requests of the wrapper, the cached service stays plain
        List<InferenceListener> listeners = InferenceSession.listeners();
        InferenceService observed = listeners.isEmpty() ? service : new ObservedInferenceService(service, ai, listeners);
        // the parts of the request where the AI wants them (images, function definitions, the rule), before the listeners see it
        InferenceService placed = PromptPlacements.needed(ai) ? new PlacedInferenceService(observed, ai) : observed;
        // every request takes a connection of the AI (outside the observation: the time in the queue is not the request's)
        if (aiGate == null) {
            if (ai.getGpuLock() != null) {
                log.warn("The AI {} has the GPU lock {}, but there is no AI gate: its requests run without the lock", ai.getName(), ai.getGpuLock());
            }
            return placed;
        }
        return new GatedInferenceService(placed, ai, aiGate, gpuService);
    }

    private InferenceService cachedOrCreate(AI ai) throws Exception {
        if (ai == null)
            return null;

        if (ai.getAiType() == AIType.EXTENSION) {
            return forExtensionAI((ExtensionAI) ai);
        }

        if (ai.getInferenceService() != null) {
            return ai.getInferenceService();
        }

        Constructor<? extends InferenceService> constructor = providerMap.get(ai.getAiType());
        if (constructor == null) {
            throw new IllegalArgumentException("Unknown provider for AI type: " + ai.getAiType());
        }

        InferenceService service = constructor.newInstance(ai);
        ai.setInferenceService(service);
        return service;
    }

    /**
     * The service of an AI of an extension comes from the factory of the extension. The cached one is used only while
     * the factory that created it is still the one registered: when the extension was unloaded the AI has no service
     * (null), when it was loaded again the service is created anew.
     */
    private InferenceService forExtensionAI(ExtensionAI ai) throws Exception {
        ExtensionAIFactory factory = extensionFactories.get(ai.getExtensionId());
        if (factory == null) {
            ai.setInferenceService(null);
            ai.setInferenceServiceFactory(null);
            return null;
        }
        if (ai.getInferenceService() != null && ai.getInferenceServiceFactory() == factory) {
            return ai.getInferenceService();
        }

        InferenceService service = factory.createInferenceService(ai);
        if (service == null) {
            throw new IllegalStateException("Extension " + ai.getExtensionId() + " created no inference service");
        }
        ai.setInferenceService(service);
        ai.setInferenceServiceFactory(factory);
        return service;
    }

    @Override
    public void registerExtensionFactory(ExtensionAIFactory factory) {
        String id = factory.getExtensionId();
        if (StringUtils.isBlank(id)) {
            throw new IllegalArgumentException("The extension id of " + factory.getClass().getName() + " is blank");
        }
        if (extensionFactories.putIfAbsent(id, factory) != null) {
            throw new IllegalStateException("There is an AI provider of an extension with the id " + id + " already");
        }
        log.info("Registered the AI provider of the extension {}", id);
    }

    @Override
    public void unregisterExtensionFactory(ExtensionAIFactory factory) {
        if (extensionFactories.remove(factory.getExtensionId(), factory)) {
            log.info("Unregistered the AI provider of the extension {}", factory.getExtensionId());
        }
    }

    @Override
    public ExtensionAIFactory getExtensionFactory(String extensionId) {
        return extensionId == null ? null : extensionFactories.get(extensionId);
    }

    @Override
    public List<ExtensionAIFactory> getExtensionFactories() {
        return extensionFactories.values().stream()
                .sorted(Comparator.comparing(ExtensionAIFactory::getName, String.CASE_INSENSITIVE_ORDER))
                .toList();
    }

    @Override
    public String protectSecret(String secret) {
        return configuration.encrypt(secret);
    }

    @Override
    public String revealSecret(String protectedSecret) {
        return configuration.decrypt(protectedSecret);
    }
}
