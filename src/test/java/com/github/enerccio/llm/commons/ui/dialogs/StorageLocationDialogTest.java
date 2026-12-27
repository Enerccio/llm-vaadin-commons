package com.github.enerccio.llm.commons.ui.dialogs;

import com.github.enerccio.llm.commons.domain.security.model.User;
import com.github.enerccio.llm.commons.domain.service.StorageLocationService;
import com.github.enerccio.llm.commons.domain.service.StorageLocationService.Mode;
import com.github.enerccio.llm.commons.domain.service.StorageLocationService.StorageLocation;
import com.github.enerccio.llm.commons.loc.L;
import com.github.enerccio.llm.commons.loc.Localization;
import com.github.enerccio.llm.commons.test.PlatformUITestBase;
import com.github.enerccio.llm.commons.ui.workspace.parts.admin.StorageLocationsPanel;
import com.vaadin.flow.component.UI;
import com.vaadin.flow.component.combobox.MultiSelectComboBox;
import com.vaadin.flow.component.grid.Grid;
import com.vaadin.flow.component.html.Span;
import com.vaadin.flow.component.radiobutton.RadioButtonGroup;
import com.vaadin.flow.component.textfield.TextField;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static com.github.mvysny.kaributesting.v10.LocatorJ.*;
import static org.assertj.core.api.Assertions.assertThat;

/** The storage locations of the Admin page: a location is added, tested, changed and removed. */
class StorageLocationDialogTest extends PlatformUITestBase {

    @Autowired
    private Localization loc;

    @Autowired
    private StorageLocationService locations;

    @TempDir
    Path disk;

    private User user;
    private StorageLocationsPanel panel;

    @BeforeEach
    void setUp() throws Exception {
        loginAdmin();
        user = createUser();
        panel = new StorageLocationsPanel();
        UI.getCurrent().add(panel.create());
    }

    @AfterEach
    void removeLocations() throws Exception {
        for (StorageLocation location : locations.findAll()) {
            locations.delete(location.id());
        }
    }

    private TextField field(L label) {
        return _get(TextField.class, spec -> spec.withLabel(loc.getValue(label)));
    }

    private void says(L key) {
        _assertOne(Span.class, spec -> spec.withText(loc.getValue(key)));
    }

    @SuppressWarnings("unchecked")
    private MultiSelectComboBox<User> users() {
        return _get(MultiSelectComboBox.class);
    }

    @Test
    void locationIsAddedTestedAndChanged() throws Exception {
        _click(button(loc.getValue(L.LABEL_ADD_STORAGE_LOCATION)));
        field(L.LABEL_NAME).setValue("Videos");
        field(L.LABEL_STORAGE_FOLDER).setValue(disk.resolve("missing").toString());
        _click(button(loc.getValue(L.LABEL_SAVE)));
        says(L.ERROR_STORAGE_FOLDER_MISSING);
        assertThat(locations.findAll()).isEmpty();

        field(L.LABEL_STORAGE_FOLDER).setValue(disk.toString());
        _click(button(loc.getValue(L.LABEL_TEST_STEP)));
        says(L.MSG_STORAGE_LOCATION_WORKS);
        users().select(users().getListDataView().getItems().filter(item -> item.getUuid().equals(user.getUuid())).toList());
        _click(button(loc.getValue(L.LABEL_SAVE)));

        _assertNone(StorageLocationDialog.class);
        StorageLocation saved = locations.findAll().getFirst();
        assertThat(saved).isEqualTo(new StorageLocation(saved.id(), "Videos", disk.toString(), Mode.MANAGED, List.of(user.getUuid())));
        assertThat(disk.resolve(StorageLocationService.MARKER)).hasContent(saved.id());
        assertThat(_get(Grid.class).getGenericDataView().getItems().toList()).hasSize(1);

        // the mode of a saved location is fixed, the name is not; the disk may be away
        Files.delete(disk.resolve(StorageLocationService.MARKER));
        StorageLocationDialog dialog = new StorageLocationDialog(saved, userService.findAll(), panel::refresh);
        dialog.open();
        assertThat(_get(RadioButtonGroup.class).isReadOnly()).isTrue();
        assertThat(users().getValue()).extracting(User::getUuid).containsExactly(user.getUuid());
        _click(_get(dialog, com.vaadin.flow.component.button.Button.class, spec -> spec.withText(loc.getValue(L.LABEL_TEST_STEP))));
        _assertOne(Span.class, spec -> spec.withText(loc.getValue(L.ERROR_STORAGE_NOT_MOUNTED).formatted(StorageLocationService.MARKER, saved.id())));
        field(L.LABEL_NAME).setValue("Films");
        _click(button(loc.getValue(L.LABEL_SAVE)));
        assertThat(locations.findAll()).extracting(StorageLocation::name).containsExactly("Films");
    }
}
