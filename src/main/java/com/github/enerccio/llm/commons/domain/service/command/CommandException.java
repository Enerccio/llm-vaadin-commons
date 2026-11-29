package com.github.enerccio.llm.commons.domain.service.command;

/**
 * A command failed: its method threw, or it reported an error with {@link CommandContext#fail}. The cause is what the
 * command threw.
 */
public class CommandException extends RuntimeException {

    private final String commandName;

    /** The command failed with the cause. */
    public CommandException(String commandName, Throwable cause) {
        super("Command " + commandName + " failed: " + cause, cause);
        this.commandName = commandName;
    }

    /** The name of the command that failed. */
    public String getCommandName() {
        return commandName;
    }

}
