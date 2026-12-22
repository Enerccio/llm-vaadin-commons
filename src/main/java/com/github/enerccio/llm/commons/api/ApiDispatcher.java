package com.github.enerccio.llm.commons.api;

import com.github.enerccio.llm.commons.bound.SessionPoint;
import com.github.enerccio.llm.commons.bound.ApiRequestAttributes;
import com.github.enerccio.llm.commons.domain.model.impl.settings.BaseUserSetting;
import com.github.enerccio.llm.commons.domain.security.model.ApiScope;
import com.github.enerccio.llm.commons.domain.security.model.User;
import com.github.enerccio.llm.commons.domain.security.service.ApiKeyService;
import com.github.enerccio.llm.commons.domain.security.service.ApiKeyService.Principal;
import com.github.enerccio.llm.commons.domain.webhook.WebhookActor;
import com.github.enerccio.llm.commons.domain.service.*;
import com.github.enerccio.llm.commons.domain.service.command.*;
import com.github.enerccio.llm.commons.loc.Localization;
import com.github.enerccio.llm.commons.bound.ThreadCopyRequestAttributes.InRequestScope;
import com.github.enerccio.llm.commons.utils.BuildInfo;
import com.google.gson.*;
import org.apache.commons.lang3.StringUtils;
import org.osgi.framework.Bundle;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Lazy;

import java.io.File;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.*;
import java.util.concurrent.*;

/**
 * The HTTP API ({@value #PREFIX}): authenticates the bearer key ({@link ApiKeyService}), makes the request context of its user
 * ({@link ApiRequestAttributes}, no container session) and answers the call. {@code ApiServlet} only adapts the servlet request to an
 * {@link ApiRequest}, so the API is tested without HTTP.
 * <p>
 * The commands are the ones of the command bar ({@link CommandService}, those of the extensions included) and run in the scope of the
 * target the call names (the application's, {@link ApiTargets}: {@code GET /<collection>}, {@code POST /<collection>/<uuid>/commands/<name>});
 * the application and its extensions add calls of their own ({@link ApiRoute}). A key with {@link ApiScope#READ} runs only the commands that only read, one with
 * {@link ApiScope#WRITE} every command. A
 * command that has not ended within {@code wait} seconds goes on as a run, asked for by {@code GET /runs/<id>}. The administration
 * needs a scope for each part ({@link ApiScope#UPDATE} the update of the installation, {@link ApiScope#EXTENSIONS} the extensions; a key
 * has any combination of scopes), and the services check again that the user
 * is an administrator. The page of the API and its OpenAPI description are {@link ApiDocs}. See {@code manual/developer/api.md} for the calls.
 */
public class ApiDispatcher {
    private static final Logger log = LoggerFactory.getLogger(ApiDispatcher.class);

    public static final String PREFIX = "/api/v1";
    public static final int API_VERSION = 1;

    static final int DEFAULT_WAIT_SECONDS = 30;
    static final int MAX_WAIT_SECONDS = 300;
    static final int MAX_RUNNING_PER_USER = 16;
    static final long KEEP_FINISHED_RUN_MS = 60 * 60 * 1000L;
    static final int DEFAULT_LOG_BYTES = 64 * 1024;
    static final int MAX_LOG_BYTES = 4 * 1024 * 1024;

    @Autowired
    private ApiKeyService apiKeyService;

    @Autowired
    @Lazy
    private CommandService commandService;

    /** What the commands are aimed at (the application's targets). */
    @Autowired
    private ObjectProvider<ApiTargets> targets;

    /** The calls the application adds (its beans). */
    @Autowired
    private ObjectProvider<ApiRoute> routeBeans;

    /** The calls extensions add. */
    private final List<ApiRoute> registeredRoutes = new CopyOnWriteArrayList<>();

    /** The tools of the MCP endpoint the application lists. */
    @Autowired
    private ObjectProvider<McpToolProvider> mcpProviders;

    /** The tools of the MCP endpoint that are beans of their own. */
    @Autowired
    private ObjectProvider<McpTool> mcpToolBeans;

    /** The tools of the MCP endpoint extensions add. */
    private final List<McpTool> registeredMcpTools = new CopyOnWriteArrayList<>();

    private final McpServer mcpServer = new McpServer(new McpServer.Tools() {
        @Override
        public List<McpTool> tools() throws Exception {
            return mcpTools();
        }

        @Override
        public String instructions() {
            return mcpProviders.orderedStream().map(McpToolProvider::instructions).filter(StringUtils::isNotBlank)
                    .reduce((a, b) -> a + "\n\n" + b).orElse(null);
        }
    });

    @Autowired
    @Lazy
    private SettingService settingService;


    @Autowired
    @Lazy
    private UpdateService updateService;

    @Autowired
    @Lazy
    private Localization loc;

    /** Not in the tests (no OSGi): the extension calls then answer 503. */
    @Autowired
    private ObjectProvider<OsgiService> osgiService;

    private final Map<String, ApiRun> runs = new ConcurrentHashMap<>();

    /**
     * A command that went on after its call answered.
     */
    record ApiRun(String id, Long userId, String command, CommandRun run, long started, ApiRequestAttributes attributes) {
    }

    /**
     * Where a call is going: the segments of the path after {@value #PREFIX}.
     */
    private record Call(ApiRequest request, List<String> path, Principal principal, ApiRequestAttributes attributes) {
        String segment(int i) {
            return i < path.size() ? path.get(i) : null;
        }

        boolean is(String method, String... segments) {
            if (!request.method().equalsIgnoreCase(method) || path.size() != segments.length) {
                return false;
            }
            for (int i = 0; i < segments.length; i++) {
                if (!segments[i].equals("*") && !segments[i].equals(path.get(i))) {
                    return false;
                }
            }
            return true;
        }
    }

    /**
     * Answers a call of the API: checks the key, finds the call (a command, a target, a run, an administration call or an {@link
     * ApiRoute}), runs it as the key's user and turns exceptions into error answers.
     */
    /**
     * The user and the key of an {@code Authorization} header, before anything else of the call is looked at: the servlet reads the
     * body of a call only when this is not null, so a caller without a key can't make the server hold a body in memory.
     *
     * @return null for no key or one that is not valid
     * @throws Exception the key could not be checked
     */
    public Principal authenticate(String authorization) throws Exception {
        return authenticate(authorization, null);
    }

    /**
     * {@link #authenticate(String)} for a call that came over HTTP: without credentials it is let in by no auth only when it is the
     * server's own ({@link ApiCallOrigin#isOwn}).
     *
     * @param origin where the call came from, null for a call made inside the server
     * @return null for no key or one that is not valid
     * @throws Exception the key could not be checked
     */
    public Principal authenticate(String authorization, ApiCallOrigin origin) throws Exception {
        // nobody yet: a session bean asked for meanwhile must not open a session of the container
        try (ApiRequestAttributes anonymous = new ApiRequestAttributes(new User(), targets().newSessionPoint());
             InRequestScope _ = new InRequestScope(anonymous)) {
            return apiKeyService.authenticateHeader(authorization, origin);
        }
    }

    /**
     * Whether the call is the upload of an extension by a key that may do it: the only call with a large body.
     */
    public static boolean isExtensionUpload(String method, String path, Principal principal) {
        return principal != null && principal.has(ApiScope.EXTENSIONS) && "PUT".equalsIgnoreCase(method) && path != null
                && path.startsWith(PREFIX + "/admin/extensions/");
    }

    public ApiResponse handle(ApiRequest request) {
        Principal principal;
        try {
            principal = authenticate(request.authorization());
        } catch (Exception e) {
            log.error("API: the key could not be checked", e);
            return ApiResponse.error(500, "Internal error");
        }
        return handle(request, principal);
    }

    /**
     * Answers the call of a caller that {@link #authenticate} checked already.
     *
     * @param principal what {@link #authenticate} returned for the header of the request, null for no valid key
     */
    public ApiResponse handle(ApiRequest request, Principal principal) {
        List<String> path = split(request.path());
        if (path == null) {
            return ApiResponse.error(404, "Not found");
        }
        if ("GET".equalsIgnoreCase(request.method())) {
            // the page of the API and the description of its fixed calls need no key (ApiDocs)
            ApiResponse page = ApiDocs.page(request.path(), path);
            if (page != null) {
                return page;
            }
            if (path.equals(List.of("openapi.json")) && request.authorization() == null) {
                return ApiResponse.json(200, ApiDocs.spec(BuildInfo.current().getVersion(), description(), null, this::text));
            }
        }
        if (principal == null) {
            return ApiResponse.error(401, "A valid API key is needed: Authorization: Bearer <key>")
                    .withHeader("WWW-Authenticate", "Bearer realm=\"" + BuildInfo.current().getId() + "\"");
        }

        ApiRequestAttributes attributes = new ApiRequestAttributes(principal.user(), targets().newSessionPoint());
        boolean keep = false;
        try (InRequestScope _ = new InRequestScope(attributes)) {
            Call call = new Call(request, path, principal, attributes);
            try {
                setLanguage(attributes.getSessionPoint());
                ApiResponse response;
                // what the call changes tells the webhooks who made it (the credential's uuid in the event's actor)
                try (WebhookActor.Scope _ = WebhookActor.enter(principal)) {
                    response = route(call);
                }
                keep = response.status() == 202 && runs.values().stream().anyMatch(r -> r.attributes() == attributes);
                return response;
            } catch (ApiException e) {
                return ApiResponse.error(e.getStatus(), e.getMessage());
            } catch (SecurityException e) {
                return ApiResponse.error(403, StringUtils.defaultIfBlank(e.getMessage(), "Forbidden"));
            } catch (IllegalArgumentException e) {
                return ApiResponse.error(400, StringUtils.defaultIfBlank(e.getMessage(), "Bad request"));
            } catch (IllegalStateException e) {
                return ApiResponse.error(409, StringUtils.defaultIfBlank(e.getMessage(), "Conflict"));
            } catch (Exception e) {
                log.error("API: {} {} failed", request.method(), request.path(), e);
                return ApiResponse.error(500, "Internal error");
            }
        } finally {
            if (!keep) {
                attributes.close();
            }
        }
    }

    private ApiResponse route(Call call) throws Exception {
        if (call.is("GET", "version")) {
            return ApiResponse.json(200, version());
        }
        if (call.is("GET", "me")) {
            return ApiResponse.json(200, me(call.principal()));
        }
        if (call.is("GET", "openapi.json")) {
            return ApiResponse.json(200, ApiDocs.spec(BuildInfo.current().getVersion(), description(), runnable(call.principal()),
                    this::text));
        }
        if ("admin".equals(call.segment(0))) {
            return routeAdmin(call);
        }
        if (call.is("POST", "mcp")) {
            require(call, ApiScope.READ);
            return mcpServer.handle(call.request().body(), call.principal());
        }
        if ("mcp".equals(call.segment(0)) && call.path().size() == 1) {
            // no stream of the server's own messages (GET) and no sessions to end (DELETE)
            return ApiResponse.error(405, "Use POST").withHeader("Allow", "POST");
        }
        for (ApiRoute extra : extraRoutes()) {
            Map<String, String> parameters = match(extra.route(), call);
            if (parameters != null) {
                if (extra.route().scope() != null) {
                    require(call, extra.route().scope());
                }
                return extra.handle(new ApiCall(call.request(), parameters, call.principal()));
            }
        }
        require(call, ApiScope.READ);
        String collection = targets().collection();
        if (collection != null && call.is("GET", collection)) {
            return ApiResponse.json(200, targets().list(call.request()));
        }
        if (call.is("GET", "commands")) {
            return ApiResponse.json(200, commands(call.principal()));
        }
        if (call.is("POST", "commands", "*")) {
            return runCommand(call, null, call.segment(1));
        }
        if (collection != null && call.is("POST", collection, "*", "commands", "*")) {
            return runCommand(call, call.segment(1), call.segment(3));
        }
        if (call.is("GET", "runs", "*")) {
            return runStatus(call, findRun(call, call.segment(1)));
        }
        if (call.is("DELETE", "runs", "*")) {
            return cancelRun(call, findRun(call, call.segment(1)));
        }
        throw new ApiException(404, "Not found");
    }

    private ApiResponse routeAdmin(Call call) throws Exception {
        if ("update".equals(call.segment(1))) {
            require(call, ApiScope.UPDATE);
        } else if ("extensions".equals(call.segment(1))) {
            require(call, ApiScope.EXTENSIONS);
        } else {
            throw new ApiException(404, "Not found");
        }
        if (call.is("GET", "admin", "update")) {
            return ApiResponse.json(200, updateStatus(updateService.getStatus()));
        }
        if (call.is("POST", "admin", "update")) {
            updateService.requestUpdate();
            log.info("API: update of the installation requested by {}", call.principal().user().getLogin());
            JsonObject json = new JsonObject();
            json.addProperty("status", "requested");
            return ApiResponse.json(202, json);
        }
        if (call.is("GET", "admin", "update", "log")) {
            return ApiResponse.text(200, updateService.readLog(logBytes(call.request())));
        }
        if (call.is("GET", "admin", "extensions")) {
            OsgiService osgi = osgi();
            JsonArray list = new JsonArray();
            for (Bundle bundle : osgi.getBundles()) {
                list.add(extension(osgi, bundle));
            }
            return ApiResponse.json(200, list);
        }
        if (call.is("PUT", "admin", "extensions", "*")) {
            return installExtension(call, call.segment(2));
        }
        if (call.is("GET", "admin", "extensions", "*")) {
            OsgiService osgi = osgi();
            return ApiResponse.json(200, extension(osgi, bundle(osgi, call.segment(2))));
        }
        if (call.is("DELETE", "admin", "extensions", "*")) {
            OsgiService osgi = osgi();
            Bundle bundle = bundle(osgi, call.segment(2));
            osgi.uninstallPackage(bundle);
            log.info("API: extension {} uninstalled by {}", call.segment(2), call.principal().user().getLogin());
            JsonObject json = new JsonObject();
            json.addProperty("status", "uninstalled");
            return ApiResponse.json(200, json);
        }
        if (call.is("POST", "admin", "extensions", "*", "stop")) {
            OsgiService osgi = osgi();
            Bundle bundle = bundle(osgi, call.segment(2));
            osgi.stopExtension(bundle);
            return ApiResponse.json(200, extension(osgi, bundle));
        }
        if (call.is("POST", "admin", "extensions", "*", "start")) {
            OsgiService osgi = osgi();
            Bundle bundle = bundle(osgi, call.segment(2));
            osgi.startExtension(bundle);
            return ApiResponse.json(200, extension(osgi, bundle));
        }
        if (call.is("GET", "admin", "extensions", "*", "log")) {
            OsgiService osgi = osgi();
            return ApiResponse.text(200, osgi.readLog(bundle(osgi, call.segment(2)), logBytes(call.request())));
        }
        throw new ApiException(404, "Not found");
    }

    // --- general ---

    static JsonObject version() {
        BuildInfo info = BuildInfo.current();
        JsonObject json = new JsonObject();
        json.addProperty("application", info.getName());
        json.addProperty("version", info.getVersion());
        json.addProperty("commit", info.getCommit());
        json.addProperty("commitFull", info.getCommitFull());
        json.addProperty("commitTime", info.getCommitTime());
        json.addProperty("buildTime", info.getBuildTime());
        json.addProperty("api", API_VERSION);
        return json;
    }

    private static JsonObject me(Principal principal) {
        JsonObject json = new JsonObject();
        json.addProperty("login", principal.user().getLogin());
        json.addProperty("fullName", principal.user().getFullName());
        json.addProperty("admin", principal.user().isAdmin());
        json.addProperty("method", principal.method().name().toLowerCase(java.util.Locale.ROOT));
        JsonObject key = new JsonObject();
        if (principal.key() != null) {
            key.addProperty("uuid", principal.key().getUuid());
            key.addProperty("name", principal.key().getName());
            key.addProperty("kind", principal.key().getKind().name());
        }
        JsonArray scopes = new JsonArray();
        principal.scopes().forEach(scope -> scopes.add(scope.name()));
        key.add("scopes", scopes);
        key.addProperty("expires", principal.key() == null ? null : iso(principal.key().getExpires()));
        json.add("key", key);
        return json;
    }

    private ApiTargets targets() {
        return targets.getIfAvailable(() -> ApiTargets.NONE);
    }

    // --- the calls ---

    /**
     * Adds a call of an extension; {@link #unregisterRoute} removes it again (in {@code onExtensionUnload}).
     *
     * @throws IllegalArgumentException when the path is under {@code /admin} or the call is one the API already has
     */
    public void registerRoute(ApiRoute route) {
        check(route, routes());
        registeredRoutes.add(route);
    }

    /** Removes a route that {@link #registerRoute} added, in {@code onExtensionUnload}. */
    public void unregisterRoute(ApiRoute route) {
        registeredRoutes.remove(route);
    }

    /** Adds a tool of an extension to the MCP endpoint; {@link #unregisterMcpTool} removes it again (in {@code onExtensionUnload}). */
    public void registerMcpTool(McpTool tool) {
        registeredMcpTools.add(tool);
    }

    /** Removes a tool that {@link #registerMcpTool} added. */
    public void unregisterMcpTool(McpTool tool) {
        registeredMcpTools.remove(tool);
    }

    /** The tools of the MCP endpoint: the application's providers, its tool beans, then the extensions'. */
    List<McpTool> mcpTools() throws Exception {
        List<McpTool> tools = new ArrayList<>();
        for (McpToolProvider provider : mcpProviders.orderedStream().toList()) {
            tools.addAll(provider.tools());
        }
        tools.addAll(mcpToolBeans.orderedStream().toList());
        tools.addAll(registeredMcpTools);
        return tools;
    }

    /** The calls the application's beans and the extensions add. */
    private List<ApiRoute> extraRoutes() {
        List<ApiRoute> extra = new ArrayList<>(routeBeans.orderedStream().toList());
        extra.addAll(registeredRoutes);
        return extra;
    }

    /**
     * Every call of the API but the commands: the fixed ones, those of the targets, then those of the application and the extensions.
     */
    public List<ApiDocs.Route> routes() {
        List<ApiDocs.Route> routes = new ArrayList<>(ApiDocs.ROUTES);
        ApiTargets targets = targets();
        String collection = targets.collection();
        if (collection != null) {
            routes.add(new ApiDocs.Route("GET", "/" + collection, ApiScope.READ, targets.tag(), targets.listSummary(),
                    targets.listDescription(), false, ApiDocs.Body.NONE, ApiDocs.Answer.ARRAY, targets.listQuery(), targets.listFlags()));
            routes.add(new ApiDocs.Route("POST", "/" + collection + "/{" + targets.item() + "}/commands/{command}", ApiScope.READ,
                    targets.tag(), "Run a command on a " + targets.item(), targets.runDescription()
                    + " With a key, every command also has a call of its own under \"" + ApiDocs.TAG_EACH_COMMAND + "\".", true,
                    ApiDocs.Body.COMMAND, ApiDocs.Answer.RUN));
        }
        for (ApiRoute extra : extraRoutes()) {
            check(extra, routes);
            routes.add(extra.route());
        }
        return routes;
    }

    private ApiDocs.Description description() {
        Map<String, String> pathParameters = new HashMap<>();
        ApiTargets targets = targets();
        if (targets.collection() != null) {
            pathParameters.put(targets.item(), targets.itemDescription());
        }
        for (ApiRoute extra : extraRoutes()) {
            pathParameters.putAll(extra.pathParameters());
        }
        return new ApiDocs.Description(routes(), pathParameters, targets.collection(), targets.item());
    }

    /** Refuses a call under /admin or one whose method and path (any names of the parameters) another call has. */
    private static void check(ApiRoute extra, List<ApiDocs.Route> existing) {
        ApiDocs.Route route = extra.route();
        List<String> segments = pattern(route.path());
        if (!segments.isEmpty() && segments.getFirst().equals("admin")) {
            throw new IllegalArgumentException("An API route can't be under /admin: " + route.path());
        }
        for (ApiDocs.Route other : existing) {
            if (other.method().equalsIgnoreCase(route.method()) && wildcards(pattern(other.path())).equals(wildcards(segments))) {
                throw new IllegalArgumentException("The API already has " + route.method() + " " + other.path());
            }
        }
    }

    private static List<String> pattern(String path) {
        return Arrays.stream(path.split("/")).filter(segment -> !segment.isEmpty()).toList();
    }

    private static List<String> wildcards(List<String> segments) {
        return segments.stream().map(segment -> isParameter(segment) ? "*" : segment).toList();
    }

    private static boolean isParameter(String segment) {
        return segment.length() > 2 && segment.startsWith("{") && segment.endsWith("}");
    }

    /** The values of the {name} segments when the call is this route, null when it is not. */
    private static Map<String, String> match(ApiDocs.Route route, Call call) {
        if (!call.request().method().equalsIgnoreCase(route.method())) {
            return null;
        }
        List<String> segments = pattern(route.path());
        if (segments.size() != call.path().size()) {
            return null;
        }
        Map<String, String> parameters = new HashMap<>();
        for (int i = 0; i < segments.size(); i++) {
            String segment = segments.get(i);
            if (isParameter(segment)) {
                parameters.put(segment.substring(1, segment.length() - 1), call.path().get(i));
            } else if (!segment.equals(call.path().get(i))) {
                return null;
            }
        }
        return parameters;
    }

    // --- commands ---

    /** The commands the key may run, by name, the overloads of each together; empty for a key without READ or WRITE. */
    private List<List<CommandDefinition>> runnable(Principal principal) {
        Map<String, List<CommandDefinition>> byName = new LinkedHashMap<>();
        for (CommandDefinition definition : commandService.getCommands()) {
            byName.computeIfAbsent(definition.commandName(), _ -> new ArrayList<>()).add(definition);
        }
        return byName.entrySet().stream().sorted(Map.Entry.comparingByKey()).map(Map.Entry::getValue)
                .filter(overloads -> mayRun(principal, overloads)).toList();
    }

    private JsonArray commands(Principal principal) {
        JsonArray list = new JsonArray();
        runnable(principal).forEach(overloads -> {
            CommandDefinition first = overloads.getFirst();
            JsonObject json = new JsonObject();
            json.addProperty("name", first.commandName());
            json.addProperty("title", text(first.humanName()));
            json.addProperty("description", text(first.llmDescription()) != null ? text(first.llmDescription()) : text(first.description()));
            json.addProperty("async", first.async());
            json.addProperty("readOnly", overloads.stream().allMatch(CommandDefinition::readOnly));
            json.addProperty("destructive", overloads.stream().anyMatch(d -> d.dataSeverity().isDestructive()));
            JsonArray forms = new JsonArray();
            for (CommandDefinition definition : overloads) {
                JsonObject form = new JsonObject();
                form.addProperty("anyArguments", definition.anyArguments());
                JsonArray parameters = new JsonArray();
                for (CommandParameterDefinition parameter : definition.parameters()) {
                    JsonObject p = new JsonObject();
                    p.addProperty("name", parameter.name());
                    p.addProperty("type", parameter.typeName());
                    p.addProperty("description", text(parameter.description()));
                    p.addProperty("optional", parameter.optional());
                    p.addProperty("default", StringUtils.trimToNull(parameter.defaultValue()));
                    if (!parameter.allowed().isEmpty()) {
                        JsonArray allowed = new JsonArray();
                        parameter.allowed().forEach(allowed::add);
                        p.add("allowed", allowed);
                    }
                    p.addProperty("min", StringUtils.trimToNull(parameter.min()));
                    p.addProperty("max", StringUtils.trimToNull(parameter.max()));
                    parameters.add(p);
                }
                form.add("parameters", parameters);
                if (definition.returns() != null && !definition.returns().isVoid()) {
                    JsonObject returns = new JsonObject();
                    returns.addProperty("name", definition.returns().name());
                    returns.addProperty("type", definition.returns().type().getSimpleName());
                    returns.addProperty("description", text(definition.returns().description()));
                    form.add("returns", returns);
                }
                forms.add(form);
            }
            json.add("forms", forms);
            list.add(json);
        });
        return list;
    }

    /**
     * A {@link ApiScope#WRITE} key runs every command, a {@link ApiScope#READ} key only one whose every form only reads.
     */
    private static boolean mayRun(Principal principal, List<CommandDefinition> overloads) {
        return principal.has(ApiScope.WRITE) || principal.has(ApiScope.READ) && overloads.stream().allMatch(CommandDefinition::readOnly);
    }

    private ApiResponse runCommand(Call call, String bookUuid, String commandName) throws Exception {
        List<CommandDefinition> overloads = commandService.getCommands(commandName);
        if (overloads.isEmpty()) {
            throw new ApiException(404, "No such command: " + commandName);
        }
        if (!mayRun(call.principal(), overloads)) {
            throw new ApiException(403, "The key does not have the scope " + (call.principal().has(ApiScope.READ) ? "WRITE" : "READ"));
        }
        JsonObject body = jsonBody(call.request());
        boolean confirm = body.has("confirm") && !body.get("confirm").isJsonNull() && body.get("confirm").getAsBoolean();
        int wait = DEFAULT_WAIT_SECONDS;
        if (body.has("wait") && !body.get("wait").isJsonNull()) {
            wait = Math.clamp(body.get("wait").getAsInt(), 0, MAX_WAIT_SECONDS);
        }

        BaseCommandScope scope = targets().scope(bookUuid, call.attributes().getSessionPoint(), confirm);
        Long userId = call.principal().user().getId();
        purgeRuns();
        if (runs.values().stream().filter(r -> r.userId().equals(userId) && !r.run().isDone()).count() >= MAX_RUNNING_PER_USER) {
            throw new ApiException(429, "Too many commands are running, at most " + MAX_RUNNING_PER_USER);
        }

        JsonElement arguments = body.get("arguments");
        CommandRun run;
        if (arguments != null && arguments.isJsonArray()) {
            List<Object> positional = new ArrayList<>();
            for (JsonElement element : arguments.getAsJsonArray()) {
                positional.add(value(element));
            }
            run = commandService.executePositional(commandName, positional, false, scope);
        } else if (arguments == null || arguments.isJsonNull() || arguments.isJsonObject()) {
            Map<String, Object> named = new LinkedHashMap<>();
            if (arguments != null && arguments.isJsonObject()) {
                for (Map.Entry<String, JsonElement> entry : arguments.getAsJsonObject().entrySet()) {
                    named.put(entry.getKey(), value(entry.getValue()));
                }
            }
            run = commandService.execute(commandName, named, false, scope);
        } else {
            throw new ApiException(400, "The arguments are an object (by name) or an array (by position)");
        }

        try {
            run.get(wait, TimeUnit.SECONDS);
        } catch (TimeoutException e) {
            ApiRun apiRun = new ApiRun(UUID.randomUUID().toString(), userId, commandName, run, System.currentTimeMillis(), call.attributes());
            runs.put(apiRun.id(), apiRun);
            run.whenComplete((_, _) -> apiRun.attributes().close());
            return runStatus(call, apiRun);
        } catch (ExecutionException | CancellationException e) {
            // answered below from the state of the run
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            run.cancel(true);
            throw new ApiException(503, "The call was interrupted");
        }
        return runStatus(call, new ApiRun(null, userId, commandName, run, System.currentTimeMillis(), call.attributes()));
    }

    private ApiResponse runStatus(Call call, ApiRun apiRun) {
        CommandRun run = apiRun.run();
        JsonObject json = new JsonObject();
        if (apiRun.id() != null) {
            json.addProperty("run", apiRun.id());
        }
        json.addProperty("command", apiRun.command());
        if (!run.isDone()) {
            json.addProperty("status", "running");
            json.addProperty("progress", run.getStatus());
            json.addProperty("detail", run.getSubStatus());
            return ApiResponse.json(202, json);
        }
        if (run.isCancelled()) {
            json.addProperty("status", "cancelled");
            return ApiResponse.json(409, json);
        }
        try {
            Object result = run.getNow(null);
            json.addProperty("status", "done");
            json.add("result", result == null ? null : result instanceof String s ? new JsonPrimitive(s) : ApiResponse.GSON.toJsonTree(result));
            return ApiResponse.json(200, json);
        } catch (CancellationException e) {
            json.addProperty("status", "cancelled");
            return ApiResponse.json(409, json);
        } catch (RuntimeException e) {
            Throwable cause = e.getCause() != null ? e.getCause() : e;
            json.addProperty("status", "failed");
            json.addProperty("error", StringUtils.defaultIfBlank(cause.getMessage(), cause.getClass().getSimpleName()));
            int status = cause instanceof IllegalArgumentException ? 400
                    : cause instanceof SecurityException ? 403
                    : cause instanceof CommandException ? 422 : 500;
            if (status == 500) {
                log.error("API: command {} failed", apiRun.command(), cause);
            }
            return ApiResponse.json(status, json);
        }
    }

    private ApiResponse cancelRun(Call call, ApiRun apiRun) {
        if (!apiRun.run().isDone() && !apiRun.run().cancel(true)) {
            throw new ApiException(409, "The command can't be stopped now");
        }
        return runStatus(call, apiRun);
    }

    private ApiRun findRun(Call call, String id) {
        purgeRuns();
        ApiRun run = id == null ? null : runs.get(id);
        if (run == null || !run.userId().equals(call.principal().user().getId())) {
            throw new ApiException(404, "No such run: " + id);
        }
        return run;
    }

    private void purgeRuns() {
        long now = System.currentTimeMillis();
        runs.values().removeIf(r -> r.run().isDone() && now - r.started() > KEEP_FINISHED_RUN_MS);
    }

    /**
     * A JSON value as a command argument: text, a number, a boolean, null; an object or an array as its JSON text (commands take
     * text).
     */
    static Object value(JsonElement element) {
        if (element == null || element.isJsonNull()) {
            return null;
        }
        if (element.isJsonPrimitive()) {
            JsonPrimitive primitive = element.getAsJsonPrimitive();
            if (primitive.isBoolean()) {
                return primitive.getAsBoolean();
            }
            if (primitive.isNumber()) {
                return primitive.getAsNumber();
            }
            return primitive.getAsString();
        }
        return element.toString();
    }

    // --- administration ---

    private OsgiService osgi() {
        OsgiService osgi = osgiService.getIfAvailable();
        if (osgi == null) {
            throw new ApiException(503, "Extensions are not available");
        }
        return osgi;
    }

    private static Bundle bundle(OsgiService osgi, String jarName) {
        Bundle bundle = jarName == null ? null : osgi.findBundleByJar(jarName);
        if (bundle == null || bundle.getBundleId() == 0) {
            throw new ApiException(404, "No such extension: " + jarName);
        }
        return bundle;
    }

    private ApiResponse installExtension(Call call, String jarName) throws Exception {
        OsgiService osgi = osgi();
        if (jarName == null || !jarName.toLowerCase().endsWith(".jar")) {
            throw new ApiException(400, "The name of the extension is its JAR file, it ends with .jar");
        }
        byte[] data = call.request().body();
        if (data.length == 0) {
            throw new ApiException(400, "The body is the JAR of the extension");
        }
        try {
            Bundle bundle = osgi.installPackage(jarName, data);
            log.info("API: extension {} installed by {}", jarName, call.principal().user().getLogin());
            return ApiResponse.json(200, extension(osgi, bundle));
        } catch (ExtensionVerificationException e) {
            log.warn("API: extension {} was rejected:\n{}", e.getExtension(), e.getReport());
            JsonObject json = new JsonObject();
            json.addProperty("error", "The extension does not fit this version of the application");
            json.addProperty("extension", e.getExtension());
            json.addProperty("report", e.getReport());
            return ApiResponse.json(422, json);
        }
    }

    private static JsonObject extension(OsgiService osgi, Bundle bundle) throws Exception {
        JsonObject json = new JsonObject();
        json.addProperty("jar", jarName(bundle));
        json.addProperty("symbolicName", bundle.getSymbolicName());
        json.addProperty("name", bundle.getHeaders().get("Bundle-Name"));
        json.addProperty("version", bundle.getVersion() == null ? null : bundle.getVersion().toString());
        json.addProperty("state", state(bundle.getState()));
        json.addProperty("stopped", osgi.isStopped(bundle));
        json.addProperty("loaded", osgi.getLoadedExtensions().stream().anyMatch(e -> e.bundle().getBundleId() == bundle.getBundleId()));
        OsgiService.ExtensionReport report = osgi.getVerificationReport(bundle);
        json.addProperty("valid", report == null ? null : report.valid());
        try {
            json.addProperty("sha256", osgi.getSha256(bundle));
        } catch (Exception e) {
            json.addProperty("sha256", (String) null);
        }
        return json;
    }

    private static String jarName(Bundle bundle) {
        String location = StringUtils.defaultString(bundle.getLocation()).replace("file:", "").replace('\\', '/');
        return new File(location).getName();
    }

    private static String state(int state) {
        return switch (state) {
            case Bundle.UNINSTALLED -> "UNINSTALLED";
            case Bundle.INSTALLED -> "INSTALLED";
            case Bundle.RESOLVED -> "RESOLVED";
            case Bundle.STARTING -> "STARTING";
            case Bundle.STOPPING -> "STOPPING";
            case Bundle.ACTIVE -> "ACTIVE";
            default -> String.valueOf(state);
        };
    }

    private static JsonObject updateStatus(UpdateService.UpdateStatus status) {
        JsonObject json = new JsonObject();
        json.addProperty("watching", status.watching());
        json.addProperty("running", status.running());
        json.addProperty("requested", status.requested());
        json.addProperty("updateAvailable", status.updateAvailable());
        json.addProperty("canRequest", status.canRequest());
        json.addProperty("runningVersion", status.runningVersion());
        json.addProperty("runningCommit", status.runningCommit());
        json.addProperty("branch", status.branch());
        json.addProperty("upstream", status.upstream());
        json.addProperty("remoteCommit", status.remoteCommit());
        json.addProperty("fetchFailed", status.fetchFailed());
        json.addProperty("checked", iso(status.checked()));
        json.addProperty("lastRun", iso(status.lastRun()));
        json.addProperty("lastRunOk", status.lastRunOk());
        return json;
    }

    // --- helpers ---

    private static void require(Call call, ApiScope scope) {
        if (!call.principal().has(scope)) {
            throw new ApiException(403, "The key does not have the scope " + scope.name());
        }
    }

    private void setLanguage(SessionPoint sessionPoint) throws Exception {
        BaseUserSetting setting = settingService.getUserSetting();
        sessionPoint.setLanguage(loc.resolveLanguage(setting.getLanguage()));
        sessionPoint.setPromptLanguage(loc.resolvePromptLanguage(setting.getPromptLanguage()));
    }

    private String text(CommandText text) {
        if (text == null || text.isEmpty()) {
            return null;
        }
        return StringUtils.trimToNull(text.get(loc));
    }

    private static JsonObject jsonBody(ApiRequest request) {
        if (request.body().length == 0) {
            return new JsonObject();
        }
        try {
            JsonElement element = JsonParser.parseString(new String(request.body(), StandardCharsets.UTF_8));
            if (element.isJsonNull()) {
                return new JsonObject();
            }
            if (!element.isJsonObject()) {
                throw new ApiException(400, "The body is a JSON object");
            }
            return element.getAsJsonObject();
        } catch (JsonParseException | IllegalStateException | NumberFormatException e) {
            throw new ApiException(400, "The body is not valid JSON");
        }
    }

    private static int logBytes(ApiRequest request) {
        String bytes = request.query("bytes");
        if (StringUtils.isBlank(bytes)) {
            return DEFAULT_LOG_BYTES;
        }
        try {
            return Math.clamp(Integer.parseInt(bytes.trim()), 1, MAX_LOG_BYTES);
        } catch (NumberFormatException e) {
            throw new ApiException(400, "bytes is a number");
        }
    }

    /**
     * The key of an {@code Authorization: Bearer <key>} header, null for anything else.
     */
    public static String bearer(String authorization) {
        if (authorization == null) {
            return null;
        }
        String value = authorization.trim();
        if (value.length() < 7 || !value.regionMatches(true, 0, "Bearer ", 0, 7)) {
            return null;
        }
        return StringUtils.trimToNull(value.substring(7));
    }

    /**
     * The segments of the path after {@value #PREFIX}, null when the path is not in the API.
     */
    public static List<String> split(String path) {
        if (path == null || !(path.equals(PREFIX) || path.startsWith(PREFIX + "/"))) {
            return null;
        }
        List<String> segments = new ArrayList<>();
        for (String segment : path.substring(PREFIX.length()).split("/")) {
            if (!segment.isEmpty()) {
                // a plus is a plus in a path, only the query writes a space so
                segments.add(URLDecoder.decode(segment.replace("+", "%2B"), StandardCharsets.UTF_8));
            }
        }
        return segments;
    }

    private static String iso(Date date) {
        if (date == null) {
            return null;
        }
        SimpleDateFormat format = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'");
        format.setTimeZone(TimeZone.getTimeZone("UTC"));
        return format.format(date);
    }

    /**
     * The runs that are kept, for tests.
     */
    int runCount() {
        return runs.size();
    }
}
