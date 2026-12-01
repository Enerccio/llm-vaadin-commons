package com.github.enerccio.llm.commons.domain.security.model;

import java.util.ArrayDeque;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.Deque;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * The registry of the {@link ApiScope}s: the platform's ({@link PlatformScope}) are always there, an application registers its own
 * when it starts (its web initializer), an extension when it is loaded (and unregisters them when it is unloaded). Also the scopes
 * a client gets that the user approved with the OAuth device login or that fetched a token over the local socket
 * ({@link #deviceScopes()}). Static, as the application is one per class loader.
 */
public final class ApiScopes {

    private static final List<ApiScope> SCOPES = new CopyOnWriteArrayList<>(List.of(PlatformScope.values()));
    // ordered, as every set this class gives
    private static volatile Set<ApiScope> deviceScopes = Collections.unmodifiableSet(
            new LinkedHashSet<>(List.of(PlatformScope.READ, PlatformScope.WRITE)));

    /** The order of {@link #all()}; a scope that is not registered goes last, by name. */
    public static final Comparator<ApiScope> ORDER = Comparator.<ApiScope>comparingInt(scope -> {
        int index = SCOPES.indexOf(scope);
        return index < 0 ? Integer.MAX_VALUE : index;
    }).thenComparing(ApiScope::name);

    private ApiScopes() {
    }

    /**
     * Registers scopes; registering one that is there already does nothing.
     *
     * @throws IllegalArgumentException when another registered scope has the same name
     */
    public static synchronized void register(ApiScope... scopes) {
        for (ApiScope scope : scopes) {
            ApiScope other = find(scope.name());
            if (other == scope) {
                continue;
            }
            if (other != null) {
                throw new IllegalArgumentException("A scope named " + scope.name() + " is registered already");
            }
            SCOPES.add(scope);
        }
    }

    /** Removes scopes that an extension registered; the platform's stay. */
    public static synchronized void unregister(ApiScope... scopes) {
        for (ApiScope scope : scopes) {
            if (!(scope instanceof PlatformScope)) {
                SCOPES.remove(scope);
            }
        }
    }

    /** The registered scopes, in the order they were registered. */
    public static List<ApiScope> all() {
        return Collections.unmodifiableList(SCOPES);
    }

    /** The registered scope of the name, null when none. */
    public static ApiScope find(String name) {
        if (name == null) {
            return null;
        }
        for (ApiScope scope : SCOPES) {
            if (scope.name().equals(name)) {
                return scope;
            }
        }
        return null;
    }

    /** The scopes with those they imply, in the {@link #ORDER}. */
    public static Set<ApiScope> normalized(Collection<? extends ApiScope> scopes) {
        Set<ApiScope> set = new LinkedHashSet<>();
        Deque<ApiScope> todo = new ArrayDeque<>(scopes == null ? List.of() : scopes);
        while (!todo.isEmpty()) {
            ApiScope scope = todo.pop();
            if (scope != null && set.add(scope)) {
                todo.addAll(scope.implies());
            }
        }
        return sorted(set);
    }

    /** The scopes in the {@link #ORDER}, as an unmodifiable set. */
    public static Set<ApiScope> sorted(Collection<? extends ApiScope> scopes) {
        Set<ApiScope> set = new LinkedHashSet<>();
        scopes.stream().sorted(ORDER).forEach(set::add);
        return Collections.unmodifiableSet(set);
    }

    /**
     * The scopes of a credential the user did not choose scopes for: a device approved with the OAuth device login, a client that
     * fetched a token over the local socket, a call without credentials when no auth is on. Never an administration scope. By default
     * {@link PlatformScope#READ} and {@link PlatformScope#WRITE}.
     */
    public static Set<ApiScope> deviceScopes() {
        return deviceScopes;
    }

    /**
     * Sets {@link #deviceScopes()}; the administration scopes are left out. Called by the application when it starts.
     */
    public static void setDeviceScopes(Collection<? extends ApiScope> scopes) {
        Set<ApiScope> set = new LinkedHashSet<>(normalized(scopes));
        set.removeIf(ApiScope::isAdministration);
        deviceScopes = Collections.unmodifiableSet(set);
    }
}
