package com.github.enerccio.llm.commons.command;

import com.github.enerccio.llm.commons.domain.service.CommandBundleService;
import com.github.enerccio.llm.commons.domain.service.CommandService;
import com.github.enerccio.llm.commons.domain.service.command.CommandBundle;
import com.github.enerccio.llm.commons.domain.service.command.CommandContext;
import com.github.enerccio.llm.commons.domain.service.command.CommandDefinition;
import com.github.enerccio.llm.commons.domain.traits.Command;
import com.github.enerccio.llm.commons.loc.L;
import com.github.enerccio.llm.commons.test.PlatformTestBase;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.function.Predicate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * {@link CommandBundleService}: the defaults of a bundle, the defaults an extension adds and removes, and the
 * administrator's choices, which win over both and stay when the extension comes back.
 */
class CommandBundleServiceTest extends PlatformTestBase {

    public static class Suite {
        @Command(commandName = "bundle-test-own", humanNameText = "Own")
        public void own(CommandContext context) {
        }
    }

    public static class ExtensionSuite {
        @Command(commandName = "bundle-test-extension", humanNameText = "Extension")
        public void extension(CommandContext context) {
        }
    }

    @Autowired
    private CommandService commandService;

    @Autowired
    private CommandBundleService bundles;

    private final Suite suite = new Suite();
    private final ExtensionSuite extension = new ExtensionSuite();
    private String id;

    @BeforeEach
    void setUp() throws Exception {
        loginAdmin();
        id = uniqueName("bundle");
        commandService.registerCommands(suite);
        commandService.registerCommands(extension);
        bundles.registerBundle(new CommandBundle(id, L.LABEL_NAME, null, definition -> definition.instance() == suite));
    }

    @AfterEach
    void tearDown() {
        commandService.unregisterCommands(suite);
        commandService.unregisterCommands(extension);
        bundles.unregisterBundle(id);
    }

    private CommandDefinition command(String name) {
        return commandService.getCommands(name).getFirst();
    }

    @Test
    void theDefaultsOfTheBundleDecideWithoutAChoice() throws Exception {
        Predicate<CommandDefinition> members = bundles.members(id);
        assertThat(members.test(command("bundle-test-own"))).isTrue();
        assertThat(members.test(command("bundle-test-extension"))).isFalse();
        assertThat(bundles.members("no-such-bundle").test(command("bundle-test-own"))).isFalse();
    }

    @Test
    void anExtensionAddsItsCommandsAndTakesThemAway() throws Exception {
        Predicate<CommandDefinition> mine = definition -> definition.instance() == extension;
        bundles.addDefaults(id, mine);
        assertThat(bundles.members(id).test(command("bundle-test-extension"))).isTrue();

        bundles.removeDefaults(id, mine);
        assertThat(bundles.members(id).test(command("bundle-test-extension"))).isFalse();
    }

    @Test
    void defaultsAddedBeforeTheBundleIsRegisteredHoldOnceItIs() throws Exception {
        String later = uniqueName("later-bundle");
        Predicate<CommandDefinition> mine = definition -> definition.instance() == extension;
        bundles.addDefaults(later, mine);
        assertThat(bundles.isDefault(later, command("bundle-test-extension"))).as("no bundle yet").isFalse();
        assertThat(bundles.members(later).test(command("bundle-test-extension"))).isFalse();
        try {
            bundles.registerBundle(new CommandBundle(later, L.LABEL_NAME, null, definition -> definition.instance() == suite));
            assertThat(bundles.members(later).test(command("bundle-test-extension"))).isTrue();
            assertThat(bundles.members(later).test(command("bundle-test-own"))).isTrue();

            // they are the extension's: the bundle taken away and registered again still has them
            bundles.unregisterBundle(later);
            assertThat(bundles.members(later).test(command("bundle-test-extension"))).isFalse();
            bundles.registerBundle(new CommandBundle(later, L.LABEL_NAME, null, _ -> false));
            assertThat(bundles.members(later).test(command("bundle-test-extension"))).isTrue();

            bundles.removeDefaults(later, mine);
            assertThat(bundles.members(later).test(command("bundle-test-extension"))).isFalse();
        } finally {
            bundles.removeDefaults(later, mine);
            bundles.unregisterBundle(later);
        }
    }

    @Test
    void theChoiceOfTheAdministratorWinsAndStaysWhenTheExtensionComesBack() throws Exception {
        Predicate<CommandDefinition> mine = definition -> definition.instance() == extension;
        bundles.addDefaults(id, mine);
        bundles.setChoice(id, "bundle-test-extension", false);
        bundles.setChoice(id, "bundle-test-own", false);
        assertThat(bundles.members(id).test(command("bundle-test-extension"))).isFalse();
        assertThat(bundles.members(id).test(command("bundle-test-own"))).isFalse();

        // the extension is unloaded and loaded again: the command stays out
        bundles.removeDefaults(id, mine);
        bundles.addDefaults(id, mine);
        assertThat(bundles.members(id).test(command("bundle-test-extension"))).isFalse();
        assertThat(bundles.getChoice(id, "bundle-test-extension")).isFalse();

        // removing the choice gives the default back
        bundles.setChoice(id, "bundle-test-extension", null);
        assertThat(bundles.getChoice(id, "bundle-test-extension")).isNull();
        assertThat(bundles.members(id).test(command("bundle-test-extension"))).isTrue();
        bundles.removeDefaults(id, mine);
    }

    @Test
    void aCommandOutsideTheDefaultsCanBePutIn() throws Exception {
        bundles.setChoice(id, "bundle-test-extension", true);
        assertThat(bundles.members(id).test(command("bundle-test-extension"))).isTrue();
        assertThat(bundles.isDefault(id, command("bundle-test-extension"))).isFalse();
    }

    @Test
    void onlyAnAdministratorChooses() throws Exception {
        login();
        assertThatThrownBy(() -> bundles.setChoice(id, "bundle-test-own", false)).isInstanceOf(Exception.class);
    }
}
