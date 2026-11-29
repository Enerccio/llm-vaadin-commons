package com.github.enerccio.llm.commons.domain.templates;

import java.util.List;

/**
 * Runs the command of a {@code {{command::name::argument}}} macro. A render that has none (for example a prompt of a batch or an
 * export) leaves the macro empty; a generation brings one that runs the command for the object it generates in and keeps
 * the answer, see {@code CommandMacros}.
 */
@FunctionalInterface
public interface CommandMacroRunner {

    /**
     * @param commandName the name of the command
     * @param arguments   the arguments of the macro after the name
     * @return what the command answered as text, empty when it failed
     */
    String run(String commandName, List<String> arguments);
}
