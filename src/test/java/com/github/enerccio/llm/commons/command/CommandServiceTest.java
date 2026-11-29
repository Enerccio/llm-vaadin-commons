package com.github.enerccio.llm.commons.command;

import com.github.enerccio.llm.commons.domain.service.CommandService;
import com.github.enerccio.llm.commons.domain.service.command.CommandContext;
import com.github.enerccio.llm.commons.domain.service.command.CommandException;
import com.github.enerccio.llm.commons.domain.service.command.CommandRun;
import com.github.enerccio.llm.commons.domain.traits.Command;
import com.github.enerccio.llm.commons.domain.traits.CommandDataSeverity;
import com.github.enerccio.llm.commons.domain.traits.CommandParameter;
import com.github.enerccio.llm.commons.domain.traits.CommandParameterSignature;
import com.github.enerccio.llm.commons.domain.traits.CommandReturn;
import com.github.enerccio.llm.commons.test.PlatformTestBase;
import com.github.enerccio.llm.commons.test.commands.HelloWorldCommands;
import com.github.enerccio.llm.commons.test.commands.TestCommandScopeSource;
import com.github.enerccio.llm.commons.test.commands.TestCommands;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CancellationException;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Running commands ({@code CommandServiceImpl}, {@code CommandContextImpl}, {@code CommandValues}, {@code CommandRun}): the
 * choice of the overload, the conversion of the arguments, the defaults and limits of the parameters, the errors, the
 * status, and stopping a run.
 */
class CommandServiceTest extends PlatformTestBase {

    @Autowired
    private CommandService commandService;

    @Autowired
    private TestCommandScopeSource scopeSource;

    private final TestCommands commands = new TestCommands();
    private final HelloWorldCommands hello = new HelloWorldCommands();

    @BeforeEach
    void register() throws Exception {
        login();
        commandService.registerCommands(commands);
        commandService.registerCommands(hello);
    }

    @AfterEach
    void unregister() {
        commandService.unregisterCommands(commands);
        commandService.unregisterCommands(hello);
    }

    private static Object result(CommandRun run) throws Exception {
        return run.get(5, TimeUnit.SECONDS);
    }

    private static Throwable failure(CommandRun run) {
        try {
            run.get(5, TimeUnit.SECONDS);
        } catch (ExecutionException e) {
            return e.getCause();
        } catch (Exception e) {
            return e;
        }
        throw new AssertionError("the run did not fail");
    }

    @Test
    void theOverloadIsChosenByTheArguments() throws Exception {
        assertThat(result(commandService.executePositional("hello-world", List.of()))).isEqualTo("Hello world");
        assertThat(result(commandService.executePositional("hello-world", List.of("hi")))).isEqualTo("hi");
        assertThat(result(commandService.executeLine("/hello-world \"two words\""))).isEqualTo("two words");
        assertThat(commandService.getCommands("hello-world")).hasSize(2);
    }

    @Test
    void textIsConvertedToTheTypesOfTheParameters() throws Exception {
        assertThat(result(commandService.executeLine("/test-add 2 3"))).isEqualTo(5);
        assertThat(result(commandService.execute("test-add", Map.of("a", "40", "b", 2)))).isEqualTo(42);
        assertThat(result(commandService.executeLine("/test-flag true"))).isEqualTo("on");
        assertThat(result(commandService.executePositional("test-flag", List.of(false)))).isEqualTo("off");
    }

    @Test
    void theShorterFormOfALadderIsChosenForFewerArguments() throws Exception {
        assertThat(result(commandService.executeLine("/test-add 2"))).isEqualTo(3);
        assertThat(result(commandService.execute("test-add", Map.of("a", 7)))).isEqualTo(8);
        assertThat(commandService.getCommands("test-add")).extracting(d -> d.parameters().size()).containsExactly(1, 2);
    }

    @Test
    void theCommandLinePassesWhatItIsGivenTheLimitsAreForAgents() throws Exception {
        assertThat(result(commandService.executeLine("/test-add 101 0"))).as("max is shown to an agent, not checked here").isEqualTo(101);
        assertThat(result(commandService.executeLine("/test-mode medium"))).isEqualTo("mode medium");
        assertThat(failure(commandService.executeLine("/test-add many"))).as("text that is no number fits no form")
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void aQuestionGoesToTheScopeOfTheSession() throws Exception {
        scopeSource.answer = true;
        assertThat(result(commandService.executeLine("/test-ask"))).isEqualTo("yes");
        scopeSource.answer = false;
        assertThat(result(commandService.executeLine("/test-ask"))).isEqualTo("no");
        assertThat(scopeSource.questions).endsWith("Really?", "Really?");
    }

    @Test
    void aCommandWithoutASignatureTakesAnyArguments() throws Exception {
        assertThat(result(commandService.executePositional("test-any", List.of("a", 2, true)))).isEqualTo(List.of("a", 2, true));
        assertThat(result(commandService.executeLine("/test-any x y"))).isEqualTo(List.of("x", "y"));
    }

    @Test
    void errorsOfTheCommandAndUnknownCommands() {
        assertThat(failure(commandService.executeLine("/test-throw"))).isInstanceOf(CommandException.class)
                .rootCause().hasMessageContaining("broken on purpose");
        assertThat(failure(commandService.executeLine("/test-fail"))).isInstanceOf(CommandException.class)
                .rootCause().hasMessageContaining("reported");
        assertThat(failure(commandService.executeLine("/no-such-command"))).isInstanceOf(IllegalArgumentException.class);
        assertThat(failure(commandService.execute("test-add", Map.of("x", 1)))).as("no overload has these names")
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> result(commandService.executeLine("no slash"))).hasRootCauseInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void theStatusReachesTheListenersAndStaysOnTheRun() throws Exception {
        CommandRun run = commandService.executeLine("/test-status");

        assertThat(result(run)).isEqualTo("done");
        assertThat(run.getStatus()).isEqualTo("working");
        assertThat(run.getSubStatus()).isEqualTo("step 1");
    }

    @Test
    void anAsyncRunStopsWhenItIsCancelled() throws Exception {
        CommandRun run = commandService.executeLine("/hello-world-async");
        assertThat(run.isDone()).as("runs on a worker thread").isFalse();

        assertThat(run.cancel(true)).isTrue();

        assertThatThrownBy(() -> run.get(5, TimeUnit.SECONDS)).isInstanceOf(CancellationException.class);
    }

    @Test
    void anUninterruptableRunCanNotBeCancelled() throws Exception {
        CommandRun run = commandService.executeLine("/hello-world-async", true);
        try {
            assertThat(run.isUninterruptable()).isTrue();
            assertThat(run.cancel(true)).isFalse();
            assertThat(run.isCancelled()).isFalse();
        } finally {
            // let the worker go: the flag blocks the cancel of the run, not the end of the test
            run.complete(null);
        }
    }

    @Test
    void unregisteredCommandsAreGone() throws Exception {
        commandService.unregisterCommands(commands);

        assertThat(commandService.getCommands("test-add")).isEmpty();
        assertThat(failure(commandService.executeLine("/test-add 1 2"))).isInstanceOf(IllegalArgumentException.class);
        Map<String, Object> none = new HashMap<>();
        assertThat(result(commandService.execute("hello-world", none))).as("the other suite stays").isEqualTo("Hello world");
    }
}
