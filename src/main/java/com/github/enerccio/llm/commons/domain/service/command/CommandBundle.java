package com.github.enerccio.llm.commons.domain.service.command;

import com.github.enerccio.llm.commons.loc.LocalizationKey;

import java.util.Objects;
import java.util.function.Predicate;

/**
 * A named set of commands that a kind of agent of the application may be given, for example the commands of the agents
 * that work on one kind of data. The application registers its bundles with
 * {@link com.github.enerccio.llm.commons.domain.service.CommandBundleService}; which commands are in a bundle is decided
 * by its defaults (this predicate and the ones extensions add) unless the administrator chose otherwise for a command.
 *
 * @param id          the stable id, stored in the settings
 * @param name        the name shown to the administrator
 * @param description what the bundle is for, shown to the administrator
 * @param defaults    the commands that are in the bundle when the administrator did not choose
 */
public record CommandBundle(String id, LocalizationKey name, LocalizationKey description, Predicate<CommandDefinition> defaults) {

    public CommandBundle {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(name, "name");
        defaults = defaults == null ? _ -> false : defaults;
    }
}
