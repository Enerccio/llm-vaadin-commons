package com.github.enerccio.llm.commons.ui.components;

import com.github.enerccio.llm.commons.domain.service.CommandService;
import com.github.enerccio.llm.commons.loc.L;
import com.github.enerccio.llm.commons.loc.Localization;
import com.github.enerccio.llm.commons.test.PlatformUITestBase;
import com.github.enerccio.llm.commons.test.commands.TestCommands;
import com.github.mvysny.kaributesting.v10.ComboBoxKt;
import com.github.mvysny.kaributesting.v10.MockVaadin;
import com.vaadin.flow.component.UI;
import com.vaadin.flow.component.button.Button;
import com.vaadin.flow.component.combobox.ComboBox;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.BooleanSupplier;

import static com.github.mvysny.kaributesting.v10.LocatorJ._click;
import static com.github.mvysny.kaributesting.v10.LocatorJ._get;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * {@link CommandBar} on the server (Karibu), with the commands of {@code CommandServiceTest}: the list offers the commands that
 * match, the run button runs the line and hands the result to the target, a text that is not a command or an unknown command is
 * an error and stays in the field, a failing command is reported, and a line runner or a list of commands of the place replace the
 * command service.
 */
class CommandBarTest extends PlatformUITestBase {

    @Autowired
    private Localization loc;

    @Autowired
    private CommandService commandService;

    private final TestCommands commands = new TestCommands();
    private final List<CommandResult> results = new CopyOnWriteArrayList<>();
    private CommandBar bar;

    @BeforeEach
    void setUp() throws Exception {
        login();
        commandService.registerCommands(commands);
        bar = new CommandBar();
        bar.setResultTarget(results::add);
        UI.getCurrent().add(bar);
    }

    @AfterEach
    void unregister() {
        commandService.unregisterCommands(commands);
    }

    @SuppressWarnings("unchecked")
    private ComboBox<String> input() {
        return _get(bar, ComboBox.class);
    }

    private void type(String line) {
        ComboBoxKt._fireCustomValueSet(input(), line);
    }

    private void run() {
        _click(_get(bar, Button.class));
    }

    /** Lets the UI work through what other threads gave it, until the condition holds. */
    private static void until(BooleanSupplier condition) throws InterruptedException {
        for (int i = 0; i < 200 && !condition.getAsBoolean(); i++) {
            Thread.sleep(25);
            MockVaadin.clientRoundtrip();
        }
    }

    @Test
    void theListOffersTheCommandsThatMatch() {
        ComboBoxKt.setUserInput(input(), "/test-a");

        assertThat(ComboBoxKt.getSuggestionItems(input())).contains("/test-add", "/test-any", "/test-ask")
                .doesNotContain("/test-mode");
    }

    @Test
    void theRunButtonRunsTheLineAndTheResultGoesToTheTarget() throws Exception {
        type("/test-add 2 3");

        run();
        until(() -> !results.isEmpty());

        assertThat(results).singleElement().satisfies(result -> {
            assertThat(result.commandName()).isEqualTo("test-add");
            assertThat(result.value()).isEqualTo(5);
        });
        assertThat(input().getValue()).as("the field is empty for the next one").isNullOrEmpty();
    }

    @Test
    void aTextThatIsNoCommandStaysInTheField() {
        type("hello");
        run();
        assertThat(notifications()).contains(loc.getValue(L.ERROR_COMMAND_NEEDS_SLASH));

        type("/no-such-command");
        run();
        assertThat(notifications()).contains(String.format(loc.getValue(L.ERROR_COMMAND_UNKNOWN), "no-such-command"));
        assertThat(results).isEmpty();
    }

    @Test
    void aFailingCommandIsReported() throws Exception {
        type("/test-throw");

        run();
        until(() -> !notifications().isEmpty());

        assertThat(results).isEmpty();
        assertThat(notifications()).isNotEmpty();
    }

    @Test
    void aLineRunnerGetsTheLineInsteadOfTheService() {
        List<String> lines = new CopyOnWriteArrayList<>();
        bar.setLineRunner(lines::add);
        type("/test-add 1");

        run();

        assertThat(lines).containsExactly("/test-add 1");
        assertThat(results).isEmpty();
    }

    @Test
    void theCommandsOfThePlaceReplaceTheRegisteredOnes() {
        bar.setCommands(() -> commandService.getCommands().stream().filter(c -> c.commandName().equals("test-mode")).toList());

        ComboBoxKt.setUserInput(input(), "/test-");
        assertThat(ComboBoxKt.getSuggestionItems(input())).containsExactly("/test-mode");

        type("/test-add 1");
        run();
        assertThat(notifications()).contains(String.format(loc.getValue(L.ERROR_COMMAND_UNKNOWN), "test-add"));
    }
}
