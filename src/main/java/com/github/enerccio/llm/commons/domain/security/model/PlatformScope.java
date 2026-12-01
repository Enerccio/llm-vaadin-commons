package com.github.enerccio.llm.commons.domain.security.model;

import com.github.enerccio.llm.commons.loc.L;
import com.github.enerccio.llm.commons.loc.LocalizationKey;

import java.util.Set;

/**
 * The {@link ApiScope}s of the platform: reading and writing through the commands of the HTTP API and the two parts of the
 * administration. Registered by {@link ApiScopes} itself. Never rename a constant: the keys store them by name.
 */
public enum PlatformScope implements ApiScope {

    /**
     * The targets of the user ({@code ApiTargets}) and the commands that only read ({@code readOnly}), the runs of the key's user.
     */
    READ(false, L.ENUM_API_SCOPE_READ),

    /**
     * Every command, also those that change or delete data; includes {@link #READ}.
     */
    WRITE(false, L.ENUM_API_SCOPE_WRITE),

    /**
     * The update of the installation: its status and log, and asking for an update ({@code /admin/update}).
     */
    UPDATE(true, L.ENUM_API_SCOPE_UPDATE),

    /**
     * The extensions: list, install or replace, stop, start, remove, read their logs ({@code /admin/extensions}).
     */
    EXTENSIONS(true, L.ENUM_API_SCOPE_EXTENSIONS);

    private final boolean administration;
    private final LocalizationKey label;

    PlatformScope(boolean administration, LocalizationKey label) {
        this.administration = administration;
        this.label = label;
    }

    @Override
    public boolean isAdministration() {
        return administration;
    }

    @Override
    public LocalizationKey label() {
        return label;
    }

    @Override
    public Set<ApiScope> implies() {
        return this == WRITE ? Set.of(READ) : Set.of();
    }
}
