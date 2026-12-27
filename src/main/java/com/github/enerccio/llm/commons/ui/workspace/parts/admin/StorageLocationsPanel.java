package com.github.enerccio.llm.commons.ui.workspace.parts.admin;

import com.flowingcode.vaadin.addons.fontawesome.FontAwesome.Solid;
import com.github.enerccio.llm.commons.CssStyles;
import com.github.enerccio.llm.commons.domain.security.model.User;
import com.github.enerccio.llm.commons.domain.security.service.UserService;
import com.github.enerccio.llm.commons.domain.service.StorageLocationService;
import com.github.enerccio.llm.commons.domain.service.StorageLocationService.Mode;
import com.github.enerccio.llm.commons.domain.service.StorageLocationService.Problem;
import com.github.enerccio.llm.commons.domain.service.StorageLocationService.StorageLocation;
import com.github.enerccio.llm.commons.loc.L;
import com.github.enerccio.llm.commons.loc.Localization;
import com.github.enerccio.llm.commons.ui.LLMInteract;
import com.github.enerccio.llm.commons.ui.dialogs.ConfirmDialog;
import com.github.enerccio.llm.commons.ui.dialogs.StorageLocationDialog;
import com.github.enerccio.llm.commons.ui.widgets.Notification;
import com.github.enerccio.llm.commons.utils.UIUtils;
import com.vaadin.flow.component.Component;
import com.vaadin.flow.component.button.Button;
import com.vaadin.flow.component.grid.Grid;
import com.vaadin.flow.component.html.Span;
import com.vaadin.flow.component.orderedlayout.HorizontalLayout;
import com.vaadin.flow.component.orderedlayout.VerticalLayout;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Configurable;

import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;

/**
 * The storage locations for external files on the Admin page (see {@link StorageLocationService}): add, change, test and
 * remove them.
 */
@Configurable
public class StorageLocationsPanel implements LLMInteract {

    @Autowired
    private Localization loc;

    @Autowired
    private StorageLocationService storageLocationService;

    @Autowired
    private UserService userService;

    // the phone layout: fewer columns
    private final boolean phone;
    private final Grid<StorageLocation> grid = new Grid<>(StorageLocation.class, false);
    private Map<String, String> logins = Map.of();

    /** The panel for a desktop screen. */
    public StorageLocationsPanel() {
        this(false);
    }

    /** The panel, laid out for the phone when {@code phone} is true. */
    public StorageLocationsPanel(boolean phone) {
        this.phone = phone;
    }

    /** Builds the component of the panel. */
    public Component create() {
        VerticalLayout layout = new VerticalLayout();
        layout.setSizeFull();
        Span description = new Span(loc.getValue(L.HELP_STORAGE_LOCATIONS));
        description.addClassName(CssStyles.TEXT_SECONDARY);

        grid.addColumn(StorageLocation::name).setHeader(loc.getValue(L.LABEL_NAME)).setFlexGrow(2);
        if (!phone) {
            grid.addColumn(StorageLocation::folder).setHeader(loc.getValue(L.LABEL_STORAGE_FOLDER)).setFlexGrow(3);
            grid.addColumn(location -> loc.getValue(location.mode() == Mode.MANAGED ? L.ENUM_STORAGE_MODE_MANAGED : L.ENUM_STORAGE_MODE_LINKED))
                    .setHeader(loc.getValue(L.LABEL_STORAGE_MODE)).setFlexGrow(1);
            grid.addColumn(location -> location.users().stream().map(logins::get).filter(Objects::nonNull).collect(Collectors.joining(", ")))
                    .setHeader(loc.getValue(L.LABEL_STORAGE_USERS)).setFlexGrow(2);
        }
        grid.addComponentColumn(this::actionsOf).setAutoWidth(true).setFlexGrow(0);
        grid.setAllRowsVisible(true);

        Button add = new Button(loc.getValue(L.LABEL_ADD_STORAGE_LOCATION), Solid.PLUS_CIRCLE.create(), _ -> edit(null));
        layout.add(description, add, grid);
        refresh();
        return layout;
    }

    private Component actionsOf(StorageLocation location) {
        Button test = new Button(loc.getValue(L.LABEL_TEST_STEP), _ -> test(location));
        test.setThemeName("small");
        Button edit = new Button(Solid.PEN.create(), _ -> edit(location));
        edit.setThemeName("tertiary icon small");
        edit.setTooltipText(loc.getValue(L.LABEL_EDIT));
        Button delete = new Button(Solid.TRASH.create(), _ -> delete(location));
        delete.setThemeName("tertiary icon small");
        delete.setTooltipText(loc.getValue(L.LABEL_DELETE));
        return new HorizontalLayout(test, edit, delete);
    }

    private void edit(StorageLocation location) {
        try {
            new StorageLocationDialog(location, users(), this::refresh).open();
        } catch (Exception e) {
            UIUtils.internalServerError(loc, e);
        }
    }

    private void test(StorageLocation location) {
        try {
            Problem problem = storageLocationService.test(location);
            String text = location.name() + ": " + StorageLocationDialog.textOf(loc, problem, location);
            if (problem == null) {
                Notification.success(text);
            } else {
                Notification.error(text);
            }
        } catch (Exception e) {
            UIUtils.internalServerError(loc, e);
        }
    }

    private void delete(StorageLocation location) {
        try {
            long files = storageLocationService.countFilesInUse(location.id());
            ConfirmDialog.show(loc.getValue(L.MSG_DELETE_STORAGE_LOCATION).formatted(location.name(), files), () -> {
                try {
                    storageLocationService.delete(location.id());
                    refresh();
                } catch (Exception e) {
                    UIUtils.internalServerError(loc, e);
                }
            });
        } catch (Exception e) {
            UIUtils.internalServerError(loc, e);
        }
    }

    private List<User> users() throws Exception {
        return userService.findAll().stream().sorted(Comparator.comparing(User::getLogin, String.CASE_INSENSITIVE_ORDER)).toList();
    }

    /** Reads the locations again. */
    public void refresh() {
        try {
            logins = users().stream().collect(Collectors.toMap(User::getUuid, User::getLogin));
            grid.setItems(storageLocationService.findAll());
        } catch (Exception e) {
            UIUtils.internalServerError(loc, e);
        }
    }

    @Override
    public String getLLMState() {
        return "The storage locations tab: the folders outside the data folder for big external files, each with its folder, whether"
                + " the application manages the files or only reads them, and the users who may use it.";
    }
}
