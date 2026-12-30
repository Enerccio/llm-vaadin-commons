package com.github.enerccio.llm.commons.domain.service;

import com.github.enerccio.llm.commons.domain.components.ModelReplacement;
import com.github.enerccio.llm.commons.domain.model.impl.AI;
import com.github.enerccio.llm.commons.domain.model.impl.OpenAICompatible;
import com.github.enerccio.llm.commons.domain.security.model.User;
import com.github.enerccio.llm.commons.domain.service.impl.ExtensionModelScope;
import com.github.enerccio.llm.commons.domain.service.run.Runs;
import com.github.enerccio.llm.commons.extensions.ModelReplacers;
import com.github.enerccio.llm.commons.test.PlatformTestBase;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Replacing a model: the callback of the extensions, what is refused, and when a model is in use. */
class ModelReplacementServiceTest extends PlatformTestBase {

    private static final String OWNER = "test-extension";

    @Autowired
    private ModelReplacementService service;

    @Autowired
    private ModelReplacers replacers;

    private final List<ModelReplacement> calls = new ArrayList<>();

    @AfterEach
    void unload() {
        replacers.unregisterAll(OWNER);
    }

    private void register(String key, ModelReplacers.Action action) {
        replacers.register(OWNER, new ModelReplacers.Replacer(key, () -> key, action));
    }

    @Test
    void everyRegisteredExtensionIsToldTheOldAndTheNewModel() throws Exception {
        login();
        AI from = createAI();
        AI to = createAI();
        register("a", replacement -> {
            calls.add(replacement);
            return 2;
        });
        register("b", replacement -> {
            calls.add(replacement);
            return 1;
        });

        assertThat(service.replace(from, to, List.of(ExtensionModelScope.ID))).isEqualTo(3);
        assertThat(calls).hasSize(2).allSatisfy(call -> {
            assertThat(call.getFrom().getUuid()).isEqualTo(from.getUuid());
            assertThat(call.getTo().getUuid()).isEqualTo(to.getUuid());
        });

        replacers.unregisterAll(OWNER);
        assertThat(service.replace(from, to, List.of(ExtensionModelScope.ID))).as("unloaded").isZero();
    }

    @Test
    void wrongRequestsAreRefused() throws Exception {
        login();
        AI foreign = createAI();
        login();
        AI from = createAI();
        AI to = createAI();
        List<String> all = List.of(ExtensionModelScope.ID);

        assertThatThrownBy(() -> service.replace(from, from, all)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service.replace(foreign, to, all)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service.replace(from, foreign, all)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service.replace(from, to, List.of())).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service.replace(from, to, List.of("nowhere"))).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void aFailureNamesTheExtensionAndTakesBackWhatWasSaved() throws Exception {
        login();
        AI from = createAI();
        OpenAICompatible to = createAI();
        String name = to.getName();
        register("saves", replacement -> {
            AI stored = aiService.findForUser(to.getUuid());
            stored.setName("changed");
            aiService.save(stored);
            return 1;
        });
        register("fails", _ -> {
            throw new Exception("broken");
        });

        assertThatThrownBy(() -> service.replace(from, to, List.of(ExtensionModelScope.ID))).hasMessageContaining("fails");
        assertThat(aiService.findForUser(to.getUuid()).getName()).isEqualTo(name);
    }

    @Test
    void aModelARunWorksWithCantBeReplaced() throws Exception {
        User user = login();
        AI from = createAI();
        AI to = createAI();
        assertThat(service.findUses(from)).isEmpty();

        Runs.Run run = Runs.run("test", () -> "Writing a summary").owner(user.getId()).start();
        try {
            assertThat(service.findUses(from)).as("it did not ask the model").isEmpty();
            run.asksModel(from.getUuid());
            assertThat(service.findUses(from)).containsExactly("Writing a summary");
            assertThat(service.findUses(to)).isEmpty();
            assertThatThrownBy(() -> service.replace(from, to, List.of(ExtensionModelScope.ID)))
                    .isInstanceOfSatisfying(ModelInUseException.class, e -> assertThat(e.getUses()).containsExactly("Writing a summary"));
        } finally {
            run.end();
        }
        assertThat(service.findUses(from)).isEmpty();
    }

    @Test
    void theWorkOfAnotherUserIsNotNamed() throws Exception {
        User other = createUser();
        loginAdmin();
        AI shared = createAI();
        Runs.Run run = Runs.run("test", () -> "Secret title").owner(other.getId()).start();
        try {
            run.asksModel(shared.getUuid());
            assertThat(service.findUses(shared)).hasSize(1).doesNotContain("Secret title");
        } finally {
            run.end();
        }
    }

    @Test
    void referencesInJsonAreReplacedAtAnyDepthAndKeepTheirKind() throws Exception {
        login();
        AI from = createAI();
        AI to = createAI();
        JsonObject json = JsonParser.parseString("""
                {"aiUuid": "%s", "note": "%s", "aiId": %d, "count": %d, "list": [{"aiUuid": "%s"}, {"aiUuid": "other"}, {"aiUuid": null}]}
                """.formatted(from.getUuid(), from.getUuid(), from.getId(), from.getId(), from.getUuid())).getAsJsonObject();

        ModelReplacement replacement = new ModelReplacement(from, to);
        assertThat(replacement.replaceIn(json, Set.of("aiUuid", "aiId"))).isEqualTo(3);

        assertThat(json.get("aiUuid").getAsString()).isEqualTo(to.getUuid());
        assertThat(json.get("aiId").getAsJsonPrimitive().isNumber()).isTrue();
        assertThat(json.get("aiId").getAsLong()).isEqualTo(to.getId());
        assertThat(json.get("note").getAsString()).as("not a field of a model").isEqualTo(from.getUuid());
        assertThat(json.get("count").getAsLong()).isEqualTo(from.getId());
        assertThat(json.getAsJsonArray("list").get(1).getAsJsonObject().get("aiUuid").getAsString()).isEqualTo("other");
        assertThat(replacement.replaceIn(null, Set.of("aiUuid"))).isZero();
    }
}
