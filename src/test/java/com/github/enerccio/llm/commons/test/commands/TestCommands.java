package com.github.enerccio.llm.commons.test.commands;

import com.github.enerccio.llm.commons.domain.service.command.CommandContext;
import com.github.enerccio.llm.commons.domain.traits.Command;
import com.github.enerccio.llm.commons.domain.traits.CommandDataSeverity;
import com.github.enerccio.llm.commons.domain.traits.CommandParameter;
import com.github.enerccio.llm.commons.domain.traits.CommandParameterSignature;
import com.github.enerccio.llm.commons.domain.traits.CommandReturn;

import java.util.ArrayList;

/** Commands of the tests (overloads, a question, choices, a flag, any arguments, failures, a status). */
public class TestCommands {

    @Command(commandName = "test-add", humanNameText = "test-add", descriptionText = "A command of the test.", llmDescriptionText = "A command of the test.",
            dataSeverity = CommandDataSeverity.NON_DESTRUCTIVE,
            signature = @CommandParameterSignature({
                    @CommandParameter(name = "a", descriptionText = "a", type = Integer.class, min = "0", max = "100"),
                    @CommandParameter(name = "b", descriptionText = "b", type = Integer.class, optional = true, defaultValue = "1")}),
            returns = @CommandReturn(name = "sum", type = Integer.class, descriptionText = "The sum"))
    public void add(CommandContext context) {
        context.setReturn(context.get("a", Integer.class) + context.get("b", Integer.class));
    }

    @Command(commandName = "test-add", humanNameText = "test-add", descriptionText = "A command of the test.", llmDescriptionText = "A command of the test.",
            dataSeverity = CommandDataSeverity.NON_DESTRUCTIVE,
            signature = @CommandParameterSignature(@CommandParameter(name = "a", descriptionText = "a", type = Integer.class)),
            returns = @CommandReturn(name = "sum", type = Integer.class, descriptionText = "The sum"))
    public void addOne(CommandContext context) {
        context.setReturn(context.get("a", Integer.class) + 1);
    }

    @Command(commandName = "test-ask", humanNameText = "test-ask", descriptionText = "A command of the test.", llmDescriptionText = "A command of the test.",
            dataSeverity = CommandDataSeverity.NON_DESTRUCTIVE)
    public void ask(CommandContext context) throws InterruptedException {
        context.setReturn(context.confirm("Really?") ? "yes" : "no");
    }

    @Command(commandName = "test-mode", humanNameText = "test-mode", descriptionText = "A command of the test.", llmDescriptionText = "A command of the test.",
            dataSeverity = CommandDataSeverity.NON_DESTRUCTIVE,
            signature = @CommandParameterSignature(@CommandParameter(name = "mode", descriptionText = "mode", allowed = {"fast", "slow"})))
    public void mode(CommandContext context) {
        context.setReturn("mode " + context.get("mode"));
    }

    @Command(commandName = "test-flag", humanNameText = "test-flag", descriptionText = "A command of the test.", llmDescriptionText = "A command of the test.",
            dataSeverity = CommandDataSeverity.NON_DESTRUCTIVE,
            signature = @CommandParameterSignature(@CommandParameter(name = "on", descriptionText = "on", type = Boolean.class)))
    public void flag(CommandContext context) {
        context.setReturn(context.get("on", Boolean.class) ? "on" : "off");
    }

    @Command(commandName = "test-any", humanNameText = "test-any", descriptionText = "A command of the test.", llmDescriptionText = "A command of the test.",
            dataSeverity = CommandDataSeverity.NON_DESTRUCTIVE)
    public void any(CommandContext context) {
        context.setReturn(new ArrayList<>(context.getPositional()));
    }

    @Command(commandName = "test-throw", humanNameText = "test-throw", descriptionText = "A command of the test.", llmDescriptionText = "A command of the test.",
            dataSeverity = CommandDataSeverity.NON_DESTRUCTIVE)
    public void fails(CommandContext context) {
        throw new IllegalStateException("broken on purpose");
    }

    @Command(commandName = "test-fail", humanNameText = "test-fail", descriptionText = "A command of the test.", llmDescriptionText = "A command of the test.",
            dataSeverity = CommandDataSeverity.NON_DESTRUCTIVE)
    public void reports(CommandContext context) {
        context.fail(new IllegalStateException("reported"));
    }

    @Command(commandName = "test-status", humanNameText = "test-status", descriptionText = "A command of the test.", llmDescriptionText = "A command of the test.",
            dataSeverity = CommandDataSeverity.NON_DESTRUCTIVE)
    public void status(CommandContext context) {
        context.setStatus("working");
        context.setSubStatus("step 1");
        context.setReturn("done");
    }
}
