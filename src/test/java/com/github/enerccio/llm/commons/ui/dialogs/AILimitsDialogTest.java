package com.github.enerccio.llm.commons.ui.dialogs;

import com.github.enerccio.llm.commons.domain.collections.LimitStrategy;
import com.github.enerccio.llm.commons.domain.collections.ResetStrategy;
import com.github.enerccio.llm.commons.domain.components.AILimit;
import com.github.enerccio.llm.commons.domain.model.impl.OpenAICompatible;
import com.github.enerccio.llm.commons.domain.security.model.User;
import com.github.enerccio.llm.commons.domain.service.AILimitService;
import com.github.enerccio.llm.commons.domain.service.AILimitService.Entry;
import com.github.enerccio.llm.commons.loc.L;
import com.github.enerccio.llm.commons.loc.Localization;
import com.github.enerccio.llm.commons.test.PlatformUITestBase;
import com.github.mvysny.kaributesting.v10.GridKt;
import com.vaadin.flow.component.button.Button;
import com.vaadin.flow.component.combobox.ComboBox;
import com.vaadin.flow.component.grid.Grid;
import com.vaadin.flow.component.textfield.NumberField;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import static com.github.mvysny.kaributesting.v10.LocatorJ._click;
import static com.github.mvysny.kaributesting.v10.LocatorJ._get;
import static com.github.mvysny.kaributesting.v10.LocatorJ._setValue;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * {@link AILimitsDialog} and {@link AILimitEditDialog} on the server (Karibu): an administrator adds the token limit of a user of a
 * shared AI, a limit that can never be reached is refused, a user who has a limit is not offered again, and a limit is removed after
 * the question.
 */
class AILimitsDialogTest extends PlatformUITestBase {

    @Autowired
    private Localization loc;

    @Autowired
    private AILimitService limitService;

    private OpenAICompatible shared;
    private User reader;

    @BeforeEach
    void setUp() throws Exception {
        loginAdmin();
        OpenAICompatible ai = createAI();
        ai.setShared(true);
        shared = (OpenAICompatible) aiService.save(ai);
        reader = createUser();
    }

    @SuppressWarnings("unchecked")
    private Grid<Entry> grid() {
        return _get(Grid.class);
    }

    @SuppressWarnings("unchecked")
    private ComboBox<User> users() {
        return _get(ComboBox.class, spec -> spec.withLabel(loc.getValue(L.LABEL_USER)));
    }

    private NumberField field(L label) {
        return _get(NumberField.class, spec -> spec.withLabel(loc.getValue(label)));
    }

    private void pick(User user) {
        _setValue(users(), users().getListDataView().getItems().filter(u -> u.getId().equals(user.getId())).findFirst().orElseThrow());
    }

    @Test
    void anAdministratorAddsATokenLimit() throws Exception {
        AILimitsDialog.show(shared);
        assertThat(GridKt._size(grid())).isZero();

        _click(button(loc.getValue(L.LABEL_ADD_LIMIT)));
        pick(reader);
        assertThat(_get(ComboBox.class, spec -> spec.withLabel(loc.getValue(L.LABEL_LIMIT_TYPE))).getValue())
                .as("a new limit is a token limit").isEqualTo(LimitStrategy.TOKEN_LIMIT);
        _setValue(_get(ComboBox.class, spec -> spec.withLabel(loc.getValue(L.LABEL_RESET_PERIOD))), ResetStrategy.DAILY);
        _setValue(field(L.LABEL_LIMIT_TOKENS_TOTAL), 5_000.0);
        _click(button(loc.getValue(L.LABEL_SAVE)));

        assertThat(GridKt._size(grid())).isEqualTo(1);
        AILimit stored = limitService.findLimits(shared).getFirst().limit();
        assertThat(stored.getStrategy()).isEqualTo(LimitStrategy.TOKEN_LIMIT);
        assertThat(stored.getResetStrategy()).isEqualTo(ResetStrategy.DAILY);
        assertThat(stored.getTotalTokens()).isEqualTo(5_000L);
    }

    @Test
    void aTotalThatCanNotBeReachedIsRefused() throws Exception {
        AILimitsDialog.show(shared);
        _click(button(loc.getValue(L.LABEL_ADD_LIMIT)));
        pick(reader);

        _setValue(field(L.LABEL_LIMIT_TOKENS_SENT), 100.0);
        _setValue(field(L.LABEL_LIMIT_TOKENS_GENERATED), 100.0);
        _setValue(field(L.LABEL_LIMIT_TOKENS_TOTAL), 1_000.0);
        _click(button(loc.getValue(L.LABEL_SAVE)));

        assertThat(notifications()).contains(loc.getValue(L.ERROR_LIMIT_TOTAL_UNREACHABLE));
        assertThat(limitService.findLimits(shared)).isEmpty();
    }

    @Test
    void aUserWithALimitIsNotOfferedAgainAndALimitIsRemoved() throws Exception {
        AILimit limit = new AILimit();
        limit.setStrategy(LimitStrategy.NOT_AVAILABLE);
        limitService.setLimit(shared, reader, limit);
        AILimitsDialog.show(shared);
        assertThat(GridKt._size(grid())).isEqualTo(1);

        _click(button(loc.getValue(L.LABEL_ADD_LIMIT)));
        assertThat(users().getListDataView().getItems()).noneMatch(u -> u.getId().equals(reader.getId()));
        _click(button(loc.getValue(L.LABEL_CANCEL)));

        grid().getColumns().getLast().setKey("tools");
        com.vaadin.flow.component.Component tools = GridKt._getCellComponent(grid(), 0, "tools");
        Button delete = (Button) tools.getChildren().toList().get(1);
        _click(delete);
        _click(button(loc.getValue(L.LABEL_YES)));

        assertThat(limitService.findLimits(shared)).isEmpty();
        assertThat(GridKt._size(grid())).isZero();
    }
}
