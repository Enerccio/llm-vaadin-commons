package com.github.enerccio.llm.commons.domain.security.model;

import com.github.enerccio.llm.commons.loc.LocalizationKey;

import java.util.Collection;
import java.util.Set;

/**
 * What a credential of the HTTP API ({@link ApiKey}) may do; a key has any set of them. The platform's scopes are
 * {@link PlatformScope} (the constants here name them); an application or an extension adds its own by implementing this
 * interface (usually with an enum) and registering them with {@link ApiScopes#register}. Every key may ask for the version and for
 * itself. The administration scopes ({@link #isAdministration()}) can be given only by an administrator and work only while the
 * owner of the key is one.
 * <p>
 * A key stores its scopes by {@link #name()}, so a name must never change, and the names of all registered scopes must differ. A
 * stored name that no registered scope has (an extension that is not loaded) grants nothing.
 */
public interface ApiScope {

    /** {@link PlatformScope#READ}. */
    ApiScope READ = PlatformScope.READ;

    /** {@link PlatformScope#WRITE}. */
    ApiScope WRITE = PlatformScope.WRITE;

    /** {@link PlatformScope#UPDATE}. */
    ApiScope UPDATE = PlatformScope.UPDATE;

    /** {@link PlatformScope#EXTENSIONS}. */
    ApiScope EXTENSIONS = PlatformScope.EXTENSIONS;

    /** The stored name of the scope; never changes. */
    String name();

    /** Whether the scope is one of the administration ones, which only administrators may give and use. */
    boolean isAdministration();

    /** The text of the scope in the dialog of a key. */
    LocalizationKey label();

    /**
     * The scopes that come with this one (WRITE brings READ), usually none. Not a default method on purpose: an interface with one
     * is initialized before the enum that implements it, and the constants above would then read the enum's constants while they
     * are still null.
     */
    Set<ApiScope> implies();

    /** The registered scopes, in the order they were registered (the platform's first). */
    static Collection<ApiScope> values() {
        return ApiScopes.all();
    }

    /**
     * The registered scope of the name.
     *
     * @throws IllegalArgumentException when no registered scope has the name
     */
    static ApiScope valueOf(String name) {
        ApiScope scope = ApiScopes.find(name);
        if (scope == null) {
            throw new IllegalArgumentException("No scope " + name);
        }
        return scope;
    }

    /** The scopes with those they imply ({@link #implies()}), in the order of {@link #values()}. */
    static Set<ApiScope> normalized(Collection<? extends ApiScope> scopes) {
        return ApiScopes.normalized(scopes);
    }
}
