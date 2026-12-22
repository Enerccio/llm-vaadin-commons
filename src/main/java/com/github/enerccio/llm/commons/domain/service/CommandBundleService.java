package com.github.enerccio.llm.commons.domain.service;

import com.github.enerccio.llm.commons.domain.service.command.CommandBundle;
import com.github.enerccio.llm.commons.domain.service.command.CommandDefinition;

import java.util.List;
import java.util.function.Predicate;

/**
 * The bundles of commands: which registered commands (of the application, the library and the extensions) a kind of
 * agent may be given. The application registers its bundles when it starts; an extension that knows a bundle adds its
 * own defaults on load ({@link #addDefaults}) and removes them on unload, so its commands join the bundle when it is
 * installed and leave it with the extension. The administrator can put any command into a bundle or take it out
 * ({@link #setChoice}); a choice is kept in the settings of the installation and wins over the defaults, also when the
 * extension is installed again.
 */
public interface CommandBundleService {

    /** Registers the bundle, replacing one of the same id. */
    void registerBundle(CommandBundle bundle);

    /**
     * Removes the bundle of the id. The choices stay in the settings and the defaults added with {@link #addDefaults}
     * stay with the id (they are their extension's): a bundle registered with the id again has both.
     */
    void unregisterBundle(String id);

    /** The registered bundles, in the order of registration. */
    List<CommandBundle> getBundles();

    /** The bundle of the id, null when there is none. */
    CommandBundle getBundle(String id);

    /**
     * Adds commands to the defaults of the bundle of the id (an extension, on load). The bundle need not be registered
     * yet: the defaults are kept for the id and hold from the moment a bundle of that id is registered, whichever of
     * the two loads first. They stay until {@link #removeDefaults}.
     */
    void addDefaults(String bundleId, Predicate<CommandDefinition> defaults);

    /** Removes defaults added with {@link #addDefaults} (the same object). */
    void removeDefaults(String bundleId, Predicate<CommandDefinition> defaults);

    /** Whether the command is in the bundle by its defaults alone. False for an unknown bundle. */
    boolean isDefault(String bundleId, CommandDefinition definition);

    /**
     * Which commands are in the bundle now: the administrator's choice, else the defaults. The choices are read once,
     * so test many commands with one predicate. An unknown bundle has no commands.
     */
    Predicate<CommandDefinition> members(String bundleId) throws Exception;

    /** The administrator's choice for the command in the bundle: in, out, or null (the defaults decide). */
    Boolean getChoice(String bundleId, String commandName) throws Exception;

    /** Sets the choice for the command in the bundle; null removes it. Administrators only. */
    void setChoice(String bundleId, String commandName, Boolean included) throws Exception;
}
