package com.github.enerccio.llm.commons.ui.components;

import com.github.enerccio.llm.commons.domain.security.model.ApiKey;
import com.github.enerccio.llm.commons.domain.security.model.User;
import com.github.enerccio.llm.commons.domain.security.permissions.PermissionType;
import com.github.enerccio.llm.commons.domain.security.service.ApiKeyService;
import com.github.enerccio.llm.commons.domain.security.model.ApiScope;
import com.github.enerccio.llm.commons.loc.L;
import com.github.enerccio.llm.commons.loc.Localization;
import com.github.enerccio.llm.commons.test.PlatformUITestBase;
import com.github.mvysny.kaributesting.v10.GridKt;
import com.vaadin.flow.component.UI;
import com.vaadin.flow.component.checkbox.CheckboxGroup;
import com.vaadin.flow.component.grid.Grid;
import com.vaadin.flow.component.html.Span;
import com.vaadin.flow.component.textfield.TextField;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.Set;

import static com.github.mvysny.kaributesting.v10.LocatorJ._click;
import static com.github.mvysny.kaributesting.v10.LocatorJ._find;
import static com.github.mvysny.kaributesting.v10.LocatorJ._get;
import static com.github.mvysny.kaributesting.v10.LocatorJ._setValue;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * {@link ApiKeysView} on the server (Karibu): a user without the permission sees why, a new key is shown once and works, a user
 * who is not an administrator is not offered the administration scopes, and a key is revoked after the question.
 */
class ApiKeysViewTest extends PlatformUITestBase {

    @Autowired
    private Localization loc;

    @Autowired
    private ApiKeyService apiKeyService;

    private ApiKeysView open() {
        ApiKeysView view = new ApiKeysView();
        UI.getCurrent().add(view);
        return view;
    }

    private User apiUser() throws Exception {
        User user = createUser();
        setPermission(user, PermissionType.API, true);
        return loginAs(user);
    }

    @SuppressWarnings("unchecked")
    private CheckboxGroup<ApiScope> access() {
        return _get(CheckboxGroup.class, spec -> spec.withLabel(loc.getValue(L.LABEL_ACCESS)));
    }

    @Test
    void aUserWithoutThePermissionSeesWhy() throws Exception {
        login();
        open();

        assertThat(_find(Span.class)).extracting(Span::getText).contains(loc.getValue(L.MSG_API_NOT_ALLOWED));
        assertThat(_find(Grid.class)).isEmpty();
    }

    @Test
    void aNewKeyIsShownOnceAndWorks() throws Exception {
        User user = apiUser();
        open();

        _click(button(loc.getValue(L.LABEL_NEW_API_KEY)));
        _setValue(_get(TextField.class, spec -> spec.withLabel(loc.getValue(L.LABEL_NAME))), "my script");
        assertThat(access().getValue()).as("read by default").containsExactly(ApiScope.READ);
        assertThat(access().getListDataView().getItems()).as("no administration scope for a user")
                .noneMatch(ApiScope::isAdministration);
        _click(button(loc.getValue(L.LABEL_CREATE_KEY)));

        String token = _get(TextField.class, spec -> spec.withLabel(loc.getValue(L.LABEL_KEY))).getValue();
        assertThat(token).startsWith(ApiKeyService.tokenStart());
        assertThat(apiKeyService.authenticate(token)).isNotNull();
        @SuppressWarnings("unchecked")
        Grid<ApiKey> grid = _get(Grid.class);
        assertThat(GridKt._size(grid)).isEqualTo(1);
        ApiKey key = GridKt._get(grid, 0);
        assertThat(key.getName()).isEqualTo("my script");
        assertThat(key.getScopes()).isEqualTo(Set.of(ApiScope.READ));
        assertThat(user).isNotNull();
    }

    @Test
    void anAdministratorIsOfferedTheAdministrationScopes() throws Exception {
        loginAdmin();
        open();

        _click(button(loc.getValue(L.LABEL_NEW_API_KEY)));

        assertThat(access().getListDataView().getItems()).contains(ApiScope.UPDATE, ApiScope.EXTENSIONS);
    }

    @Test
    void aKeyIsRevokedAfterTheQuestion() throws Exception {
        apiUser();
        String token = apiKeyService.create("old", Set.of(ApiScope.READ), null).token();
        open();
        @SuppressWarnings("unchecked")
        Grid<ApiKey> grid = _get(Grid.class);
        assertThat(GridKt._size(grid)).isEqualTo(1);

        // the columns have no keys: the last one holds the revoke button
        grid.getColumns().getLast().setKey("revoke");
        _click((com.vaadin.flow.component.button.Button) GridKt._getCellComponent(grid, 0, "revoke"));
        assertThat(apiKeyService.authenticate(token)).as("not before the answer").isNotNull();
        _click(button(loc.getValue(L.LABEL_YES)));

        assertThat(apiKeyService.authenticate(token)).isNull();
        assertThat(GridKt._size(grid)).isZero();
    }
}
