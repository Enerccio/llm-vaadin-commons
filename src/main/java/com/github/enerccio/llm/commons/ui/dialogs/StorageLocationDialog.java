package com.github.enerccio.llm.commons.ui.dialogs;

import com.github.enerccio.llm.commons.CssStyles;
import com.github.enerccio.llm.commons.domain.security.model.User;
import com.github.enerccio.llm.commons.domain.service.StorageLocationException;
import com.github.enerccio.llm.commons.domain.service.StorageLocationService;
import com.github.enerccio.llm.commons.domain.service.StorageLocationService.Mode;
import com.github.enerccio.llm.commons.domain.service.StorageLocationService.Problem;
import com.github.enerccio.llm.commons.domain.service.StorageLocationService.StorageLocation;
import com.github.enerccio.llm.commons.loc.L;
import com.github.enerccio.llm.commons.loc.Localization;
import com.github.enerccio.llm.commons.ui.widgets.DialogFocus;
import com.github.enerccio.llm.commons.ui.widgets.DialogShortcuts;
import com.github.enerccio.llm.commons.utils.UIUtils;
import com.vaadin.flow.component.button.Button;
import com.vaadin.flow.component.combobox.MultiSelectComboBox;
import com.vaadin.flow.component.dialog.Dialog;
import com.vaadin.flow.component.html.Span;
import com.vaadin.flow.component.orderedlayout.VerticalLayout;
import com.vaadin.flow.component.radiobutton.RadioButtonGroup;
import com.vaadin.flow.component.textfield.TextField;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Configurable;

import java.util.List;

/** A storage location of the Admin page: its name, folder, mode and users, with a test of the folder. */
@Configurable(preConstruction = true)
public class StorageLocationDialog extends Dialog {

    @Autowired
    private Localization loc;

    @Autowired
    private StorageLocationService storageLocationService;

    private final StorageLocation location;
    private final TextField name;
    private final TextField folder;
    private final RadioButtonGroup<Mode> mode;
    private final MultiSelectComboBox<User> users;
    private final Span result = new Span();

    /**
     * A dialog that edits the location; {@code onSave} runs after it was saved.
     *
     * @param location the location, {@code null} for a new one
     * @param all      the users to choose from
     */
    public StorageLocationDialog(StorageLocation location, List<User> all, Runnable onSave) {
        this.location = location;
        setHeaderTitle(loc.getValue(L.LABEL_STORAGE_LOCATION));
        setWidth("min(560px, 95vw)");

        name = new TextField(loc.getValue(L.LABEL_NAME));
        name.setWidthFull();
        name.setRequired(true);
        folder = new TextField(loc.getValue(L.LABEL_STORAGE_FOLDER));
        folder.setWidthFull();
        folder.setRequired(true);
        folder.setPlaceholder("/media/videos");
        mode = new RadioButtonGroup<>(loc.getValue(L.LABEL_STORAGE_MODE));
        mode.setItems(Mode.values());
        mode.setItemLabelGenerator(value -> loc.getValue(value == Mode.MANAGED ? L.ENUM_STORAGE_MODE_MANAGED : L.ENUM_STORAGE_MODE_LINKED));
        mode.setValue(location == null ? Mode.MANAGED : location.mode());
        // the resources of a saved location depend on its mode
        mode.setReadOnly(location != null);
        Span modeHelp = new Span(loc.getValue(L.HELP_STORAGE_MODE));
        modeHelp.addClassName(CssStyles.HINT_TEXT);
        users = new MultiSelectComboBox<>(loc.getValue(L.LABEL_STORAGE_USERS));
        users.setItems(all);
        users.setItemLabelGenerator(User::getLogin);
        users.setWidthFull();
        if (location != null) {
            name.setValue(location.name());
            folder.setValue(location.folder());
            users.select(all.stream().filter(user -> location.users().contains(user.getUuid())).toList());
        }

        VerticalLayout content = new VerticalLayout(name, folder, mode, modeHelp, users, result);
        content.setPadding(false);
        add(content);

        Button test = new Button(loc.getValue(L.LABEL_TEST_STEP), _ -> test());
        Button save = new Button(loc.getValue(L.LABEL_SAVE), _ -> save(onSave));
        save.setThemeName("primary");
        getFooter().add(test, new Button(loc.getValue(L.LABEL_CANCEL), _ -> close()), save);
        DialogFocus.onOpen(this, name);
        DialogShortcuts.submitWith(save, name, folder);
    }

    private StorageLocation read() {
        return new StorageLocation(location == null ? null : location.id(), name.getValue(), folder.getValue(), mode.getValue(),
                users.getValue().stream().map(User::getUuid).toList());
    }

    private void test() {
        try {
            show(storageLocationService.test(read()));
        } catch (Exception e) {
            UIUtils.internalServerError(loc, e);
        }
    }

    private void save(Runnable onSave) {
        try {
            storageLocationService.save(read());
            close();
            onSave.run();
        } catch (StorageLocationException e) {
            show(e.getProblem());
        } catch (Exception e) {
            UIUtils.internalServerError(loc, e);
        }
    }

    private void show(Problem problem) {
        result.setText(textOf(loc, problem, location));
        result.removeClassNames(CssStyles.TEXT_ERROR, CssStyles.TEXT_SUCCESS);
        result.addClassName(problem == null ? CssStyles.TEXT_SUCCESS : CssStyles.TEXT_ERROR);
    }

    /** What the test of the location says, the problem or that it works ({@code null}). */
    public static String textOf(Localization loc, Problem problem, StorageLocation location) {
        if (problem == null) {
            return loc.getValue(L.MSG_STORAGE_LOCATION_WORKS);
        }
        return switch (problem) {
            case NAME_MISSING -> loc.getValue(L.ERROR_STORAGE_NAME_MISSING);
            case NAME_TAKEN -> loc.getValue(L.ERROR_STORAGE_NAME_TAKEN);
            case FOLDER_NOT_ABSOLUTE -> loc.getValue(L.ERROR_STORAGE_FOLDER_NOT_ABSOLUTE);
            case FOLDER_MISSING -> loc.getValue(L.ERROR_STORAGE_FOLDER_MISSING);
            case NOT_READABLE -> loc.getValue(L.ERROR_STORAGE_NOT_READABLE);
            case NOT_WRITABLE -> loc.getValue(L.ERROR_STORAGE_NOT_WRITABLE);
            case PROTECTED_FOLDER -> loc.getValue(L.ERROR_STORAGE_PROTECTED_FOLDER);
            case OVERLAPS -> loc.getValue(L.ERROR_STORAGE_OVERLAPS);
            case OTHER_LOCATION -> loc.getValue(L.ERROR_STORAGE_OTHER_LOCATION);
            case NOT_MOUNTED -> loc.getValue(L.ERROR_STORAGE_NOT_MOUNTED).formatted(StorageLocationService.MARKER,
                    location == null ? "" : location.id());
        };
    }
}
