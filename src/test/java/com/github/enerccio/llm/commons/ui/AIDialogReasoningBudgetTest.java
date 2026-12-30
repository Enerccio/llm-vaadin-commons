package com.github.enerccio.llm.commons.ui;

import com.github.enerccio.llm.commons.domain.collections.AIType;
import com.github.enerccio.llm.commons.domain.collections.ReasoningEffort;
import com.github.enerccio.llm.commons.domain.model.impl.AI;
import com.github.enerccio.llm.commons.domain.model.impl.OpenAICompatible;
import com.github.enerccio.llm.commons.test.PlatformTestBase;
import com.github.enerccio.llm.commons.ui.dialogs.AIDialog;
import com.vaadin.flow.component.UI;
import com.vaadin.flow.component.checkbox.Checkbox;
import com.vaadin.flow.component.combobox.ComboBox;
import com.vaadin.flow.component.textfield.IntegerField;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import static org.assertj.core.api.Assertions.assertThat;

/** The reasoning token budget in the AI dialog: a check box turns it on, and it has to be lower than the response tokens. */
class AIDialogReasoningBudgetTest extends PlatformTestBase {

    /** The UI of the test, held strongly (the current UI is a weak reference). */
    private UI ui;

    @BeforeEach
    void setUp() throws Exception {
        ui = new UI();
        UI.setCurrent(ui);
        login();
    }

    @AfterEach
    void tearDown() {
        UI.setCurrent(null);
        ui = null;
    }

    @SuppressWarnings("unchecked")
    private static <T> T field(AIDialog dialog, String name) {
        return (T) ReflectionTestUtils.getField(dialog, name);
    }

    @Test
    void theBudgetIsCheckedAndSaved() throws Exception {
        OpenAICompatible ai = createAI();
        ai.setMaxContext(32000);
        ai.setMaxCompletionTokens(4000);
        ai = (OpenAICompatible) aiService.save(ai);
        AIDialog dialog = new AIDialog(ai);
        dialog.create();
        Checkbox reasoning = field(dialog, "enabledReasoningCheckbox");
        ComboBox<ReasoningEffort> effort = field(dialog, "reasoningEffortCombo");
        Checkbox limit = field(dialog, "reasoningBudgetCheckbox");
        IntegerField budget = field(dialog, "reasoningBudgetField");
        IntegerField response = field(dialog, "maxResponseField");
        assertThat(limit.isEnabled()).as("without reasoning").isFalse();

        reasoning.setValue(true);
        effort.setValue(ReasoningEffort.HIGH);
        assertThat(limit.isEnabled()).isTrue();
        assertThat(budget.isEnabled()).as("the check box is off").isFalse();

        limit.setValue(true);
        assertThat(budget.isEnabled()).isTrue();
        assertThat(budget.isInvalid()).as("nothing entered").isTrue();
        budget.setValue(4000);
        assertThat(budget.isInvalid()).as("nothing is left for the answer").isTrue();
        assertThat(budget.getErrorMessage()).contains("4000");
        ReflectionTestUtils.invokeMethod(dialog, "save");
        assertThat(aiService.findForUser(ai.getUuid()).isReasoningBudgetEnabled()).as("refused").isFalse();

        response.setValue(5000);
        assertThat(budget.isInvalid()).as("a longer answer").isFalse();
        response.setValue(3000);
        assertThat(budget.isInvalid()).as("a shorter answer").isTrue();
        budget.setValue(1000);
        assertThat(budget.isInvalid()).isFalse();
        ReflectionTestUtils.invokeMethod(dialog, "save");
        AI stored = aiService.findForUser(ai.getUuid());
        assertThat(stored.isReasoningBudgetEnabled()).isTrue();
        assertThat(stored.getReasoningTokenBudget()).isEqualTo(1000);

        AIDialog again = new AIDialog(stored);
        again.create();
        assertThat(((Checkbox) field(again, "reasoningBudgetCheckbox")).getValue()).isTrue();
        assertThat(((IntegerField) field(again, "reasoningBudgetField")).getValue()).isEqualTo(1000);
        ((ComboBox<AIType>) field(again, "typeCombo")).setReadOnly(false);
        ((ComboBox<AIType>) field(again, "typeCombo")).setValue(AIType.EXTENSION);
        assertThat(((Checkbox) field(again, "reasoningBudgetCheckbox")).isVisible()).as("no provider that takes a budget").isFalse();
    }
}
