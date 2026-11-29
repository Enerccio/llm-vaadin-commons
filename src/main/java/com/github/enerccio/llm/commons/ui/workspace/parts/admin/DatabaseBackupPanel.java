package com.github.enerccio.llm.commons.ui.workspace.parts.admin;

import com.github.enerccio.llm.commons.ui.LLMInteract;
import com.flowingcode.vaadin.addons.fontawesome.FontAwesome.Solid;
import com.github.enerccio.llm.commons.CssStyles;
import com.github.enerccio.llm.commons.domain.components.CronSchedule;
import com.github.enerccio.llm.commons.domain.service.DatabaseBackupService;
import com.github.enerccio.llm.commons.domain.service.DatabaseBackupService.BackupSchedule;
import com.github.enerccio.llm.commons.domain.service.DatabaseBackupService.DatabaseBackup;
import com.github.enerccio.llm.commons.domain.traits.*;
import com.github.enerccio.llm.commons.loc.L;
import com.github.enerccio.llm.commons.loc.Localization;
import com.github.enerccio.llm.commons.ui.dialogs.ConfirmDialog;
import com.github.enerccio.llm.commons.ui.widgets.Notification;
import com.github.enerccio.llm.commons.utils.UIUtils;
import com.vaadin.flow.component.Component;
import com.vaadin.flow.component.button.Button;
import com.vaadin.flow.component.checkbox.Checkbox;
import com.vaadin.flow.component.details.Details;
import com.vaadin.flow.component.grid.Grid;
import com.vaadin.flow.component.grid.GridVariant;
import com.vaadin.flow.component.html.Anchor;
import com.vaadin.flow.component.html.Span;
import com.vaadin.flow.component.orderedlayout.FlexComponent;
import com.vaadin.flow.component.orderedlayout.HorizontalLayout;
import com.vaadin.flow.component.orderedlayout.VerticalLayout;
import com.vaadin.flow.component.textfield.IntegerField;
import com.vaadin.flow.component.textfield.TextField;
import com.vaadin.flow.component.upload.Upload;
import com.vaadin.flow.data.value.ValueChangeMode;
import com.vaadin.flow.server.streams.DownloadHandler;
import com.vaadin.flow.server.streams.UploadHandler;
import org.apache.commons.io.FileUtils;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Configurable;

import java.time.ZonedDateTime;
import java.util.Date;
import java.util.List;
import java.util.stream.Collectors;

/** The admin panel of the database backups: makes, lists, downloads, restores and deletes them. */
@Configurable
@Extendable
public class DatabaseBackupPanel implements LLMInteract {

    @Autowired
    private Localization loc;

    @Autowired
    private DatabaseBackupService databaseBackupService;

    // the phone layout: a card for each backup instead of the columns, and the toolbar wraps
    private final boolean phone;

    private Span databaseSizeSpan;
    private HorizontalLayout pendingRestoreLayout;
    private Grid<DatabaseBackup> grid;
    private Checkbox scheduleEnabled;
    private TextField scheduleCron;
    private IntegerField scheduleKeep;
    private Span schedulePreview;
    private Span scheduleStatus;

    /** The panel for a desktop screen. */
    public DatabaseBackupPanel() {
        this(false);
    }

    /** The panel, laid out for the phone when {@code phone} is true. */
    public DatabaseBackupPanel(boolean phone) {
        this.phone = phone;
    }

    /** Builds the component of the panel. */
    @PublicAPI(from = "1.0.0",
            returns = @APIReturn(type = Component.class),
            locals = {@APILocals(name = "layout", type = VerticalLayout.class),
                    @APILocals(name = "toolbar", type = HorizontalLayout.class),
                    @APILocals(name = "createButton", type = Button.class),
                    @APILocals(name = "upload", type = Upload.class),
                    @APILocals(name = "refreshButton", type = Button.class),
                    @APILocals(name = "pendingSpan", type = Span.class),
                    @APILocals(name = "cancelRestoreButton", type = Button.class),
                    @APILocals(name = "e", type = Exception.class)})
    public Component create() {
        VerticalLayout layout = new VerticalLayout();
        layout.setSizeFull();

        HorizontalLayout toolbar = new HorizontalLayout();
        toolbar.setWidthFull();
        toolbar.setAlignItems(FlexComponent.Alignment.CENTER);

        Button createButton = new Button(loc.getValue(L.LABEL_CREATE_BACKUP), Solid.DATABASE.create(), e -> createBackup());
        createButton.setThemeName("primary");

        Upload upload = new Upload(UploadHandler.toTempFile((metadata, file) -> {
            try {
                databaseBackupService.importBackup(metadata.fileName(), file);
                refresh();
            } catch (IllegalArgumentException ex) {
                Notification.warning(String.format(loc.getValue(L.MSG_INVALID_DATABASE_FILE), ex.getMessage()));
            } catch (Exception ex) {
                UIUtils.internalServerError(loc, ex);
            } finally {
                FileUtils.deleteQuietly(file);
            }
        }));
        upload.setAcceptedFileExtensions(".sqlite", ".db");
        upload.setUploadButton(new Button(loc.getValue(L.LABEL_UPLOAD_BACKUP), Solid.UPLOAD.create()));
        upload.setDropLabel(new Span());

        Button refreshButton = new Button(loc.getValue(L.LABEL_REFRESH), Solid.REFRESH.create(), e -> refresh());

        databaseSizeSpan = new Span();

        toolbar.add(createButton, upload, refreshButton, databaseSizeSpan);

        pendingRestoreLayout = new HorizontalLayout();
        pendingRestoreLayout.setWidthFull();
        pendingRestoreLayout.setAlignItems(FlexComponent.Alignment.CENTER);
        pendingRestoreLayout.addClassName(CssStyles.NOTICE_WARNING);
        Span pendingSpan = new Span(loc.getValue(L.MSG_DATABASE_RESTORE_PENDING));
        Button cancelRestoreButton = new Button(loc.getValue(L.LABEL_CANCEL_RESTORE), Solid.TIMES.create(), e -> {
            try {
                databaseBackupService.cancelRestore();
                refresh();
            } catch (Exception ex) {
                UIUtils.internalServerError(loc, ex);
            }
        });
        cancelRestoreButton.setThemeName("small");
        pendingRestoreLayout.add(pendingSpan, cancelRestoreButton);
        pendingRestoreLayout.setFlexGrow(1, pendingSpan);
        pendingRestoreLayout.setVisible(false);

        grid = new Grid<>();
        grid.setSizeFull();

        if (phone) {
            toolbar.addClassName(CssStyles.FLEX_WRAP);
            grid.addThemeVariants(GridVariant.LUMO_NO_BORDER, GridVariant.LUMO_ROW_STRIPES, GridVariant.LUMO_WRAP_CELL_CONTENT);
            grid.addComponentColumn(this::createCard);
        } else {
            grid.addColumn(DatabaseBackup::getName)
                    .setHeader(loc.getValue(L.LABEL_NAME))
                    .setFlexGrow(1);

            grid.addColumn(backup -> loc.getDateHourFormat().format(backup.getCreation()))
                    .setHeader(loc.getValue(L.LABEL_CREATED))
                    .setFlexGrow(0)
                    .setWidth("200px");

            grid.addColumn(backup -> loc.getValue(backup.isScheduled() ? L.LABEL_BACKUP_SCHEDULED : L.LABEL_BACKUP_MANUAL))
                    .setHeader(loc.getValue(L.LABEL_TYPE))
                    .setFlexGrow(0)
                    .setWidth("120px");

            grid.addColumn(backup -> FileUtils.byteCountToDisplaySize(backup.getSize()))
                    .setHeader(loc.getValue(L.LABEL_SIZE))
                    .setFlexGrow(0)
                    .setWidth("120px");

            grid.addComponentColumn(this::createActions)
                    .setHeader("")
                    .setFlexGrow(0)
                    .setWidth("420px");
        }

        layout.add(toolbar, pendingRestoreLayout, createSchedule(), grid);
        layout.setFlexGrow(1, grid);

        refresh();
        try {
            loadSchedule();
        } catch (Exception e) {
            UIUtils.internalServerError(loc, e);
        }

        return layout;
    }

    @PublicAPI(from = "1.0.0",
            returns = @APIReturn(type = Component.class),
            locals = {@APILocals(name = "saveButton", type = Button.class),
                    @APILocals(name = "fields", type = HorizontalLayout.class),
                    @APILocals(name = "content", type = VerticalLayout.class),
                    @APILocals(name = "details", type = Details.class)})
    private Component createSchedule() {
        scheduleEnabled = new Checkbox(loc.getValue(L.LABEL_BACKUP_SCHEDULE_ENABLED));

        scheduleCron = new TextField(loc.getValue(L.LABEL_BACKUP_SCHEDULE));
        scheduleCron.setHelperText(loc.getValue(L.HELP_BACKUP_SCHEDULE));
        scheduleCron.setWidth("26em");
        scheduleCron.setMaxWidth("100%");
        scheduleCron.setValueChangeMode(ValueChangeMode.LAZY);
        scheduleCron.addValueChangeListener(e -> previewSchedule());
        scheduleEnabled.addValueChangeListener(e -> previewSchedule());

        scheduleKeep = new IntegerField(loc.getValue(L.LABEL_BACKUP_KEEP));
        scheduleKeep.setHelperText(loc.getValue(L.HELP_BACKUP_KEEP));
        scheduleKeep.setMin(0);
        scheduleKeep.setStepButtonsVisible(true);
        scheduleKeep.setWidth("14em");
        scheduleKeep.setMaxWidth("100%");

        Button saveButton = new Button(loc.getValue(L.LABEL_SAVE_SCHEDULE), Solid.SAVE.create(), e -> saveSchedule());
        saveButton.setThemeName("primary");

        HorizontalLayout fields = new HorizontalLayout(scheduleEnabled, scheduleCron, scheduleKeep, saveButton);
        fields.setAlignItems(FlexComponent.Alignment.BASELINE);
        fields.setWrap(true);
        fields.setWidthFull();

        schedulePreview = new Span();
        schedulePreview.addClassName(CssStyles.TEXT_SECONDARY);
        scheduleStatus = new Span();

        VerticalLayout content = new VerticalLayout(fields, schedulePreview, scheduleStatus);
        content.setPadding(false);
        content.setSpacing(false);

        Details details = new Details(loc.getValue(L.LABEL_SCHEDULED_BACKUPS), content);
        details.setOpened(true);
        details.setWidthFull();
        return details;
    }

    @PublicAPI(from = "1.0.0",
            returns = @APIReturn(type = void.class),
            locals = {@APILocals(name = "schedule", type = DatabaseBackupService.BackupSchedule.class)})
    private void loadSchedule() throws Exception {
        BackupSchedule schedule = databaseBackupService.getSchedule();
        scheduleEnabled.setValue(schedule.enabled());
        scheduleCron.setValue(schedule.cron());
        scheduleKeep.setValue(schedule.keep());
        previewSchedule();
        showScheduleStatus(schedule);
    }

    /**
     * Validates the typed expression and shows when it would run. An empty expression is valid while the schedule is
     * off, a set one is always validated so it can be turned on later.
     */
    @PublicAPI(from = "1.0.0",
            returns = @APIReturn(type = boolean.class),
            locals = {@APILocals(name = "schedule", type = CronSchedule.class),
                    @APILocals(name = "next", type = List.class),
                    @APILocals(name = "e", type = IllegalArgumentException.class)})
    private boolean previewSchedule() {
        if (!scheduleEnabled.getValue() && StringUtils.isBlank(scheduleCron.getValue())) {
            scheduleCron.setInvalid(false);
            schedulePreview.setText("");
            return true;
        }
        try {
            CronSchedule schedule = CronSchedule.parse(scheduleCron.getValue());
            List<ZonedDateTime> next = schedule.next(ZonedDateTime.now(schedule.getZone()), 3);
            scheduleCron.setInvalid(false);
            schedulePreview.setText(String.format(loc.getValue(L.MSG_BACKUP_SCHEDULE_NEXT), next.stream()
                    .map(t -> loc.getDateHourFormat().format(Date.from(t.toInstant())))
                    .collect(Collectors.joining(", "))));
            return true;
        } catch (IllegalArgumentException e) {
            scheduleCron.setErrorMessage(String.format(loc.getValue(L.MSG_BACKUP_SCHEDULE_INVALID), e.getMessage()));
            scheduleCron.setInvalid(true);
            schedulePreview.setText("");
            return false;
        }
    }

    @PublicAPI(from = "1.0.0",
            returns = @APIReturn(type = void.class),
            parameters = {@APIParameter(name = "schedule", type = DatabaseBackupService.BackupSchedule.class)},
            locals = {@APILocals(name = "next", type = Date.class),
                    @APILocals(name = "last", type = String.class)})
    private void showScheduleStatus(BackupSchedule schedule) {
        Date next = databaseBackupService.getNextScheduledBackup();
        if (!schedule.enabled() || next == null) {
            scheduleStatus.setText(loc.getValue(L.MSG_BACKUP_SCHEDULE_OFF));
            return;
        }
        String last = schedule.lastRun() == null ? loc.getValue(L.LABEL_NEVER) : loc.getDateHourFormat().format(schedule.lastRun());
        scheduleStatus.setText(String.format(loc.getValue(L.MSG_BACKUP_SCHEDULE_STATUS), last, loc.getDateHourFormat().format(next)));
    }

    @PublicAPI(from = "1.0.0",
            returns = @APIReturn(type = void.class),
            locals = {@APILocals(name = "keep", type = Integer.class),
                    @APILocals(name = "e", type = SecurityException.class),
                    @APILocals(name = "e", type = Exception.class)})
    private void saveSchedule() {
        if (!previewSchedule()) {
            return;
        }
        Integer keep = scheduleKeep.getValue();
        if (keep == null || keep < 0) {
            scheduleKeep.setInvalid(true);
            return;
        }
        scheduleKeep.setInvalid(false);
        try {
            showScheduleStatus(databaseBackupService.updateSchedule(scheduleEnabled.getValue(), scheduleCron.getValue(), keep));
            Notification.success(loc.getValue(L.MSG_BACKUP_SCHEDULE_SAVED));
        } catch (SecurityException e) {
            Notification.warning(loc.getValue(L.MSG_ADMIN_ONLY));
        } catch (Exception e) {
            UIUtils.internalServerError(loc, e);
        }
    }

    /**
     * A backup on a phone: its name, when it was made with the type and the size under it, and the buttons below.
     */
    @PublicAPI(from = "1.0.0",
            returns = @APIReturn(type = Component.class),
            parameters = {@APIParameter(name = "backup", type = DatabaseBackupService.DatabaseBackup.class)},
            locals = {@APILocals(name = "name", type = Span.class),
                    @APILocals(name = "details", type = Span.class),
                    @APILocals(name = "card", type = VerticalLayout.class)})
    private Component createCard(DatabaseBackup backup) {
        Span name = new Span(backup.getName());
        name.addClassNames(CssStyles.TEXT_SEMIBOLD, CssStyles.WRAP_ANYWHERE);
        Span details = new Span(loc.getDateHourFormat().format(backup.getCreation()) + " · "
                + loc.getValue(backup.isScheduled() ? L.LABEL_BACKUP_SCHEDULED : L.LABEL_BACKUP_MANUAL) + " · "
                + FileUtils.byteCountToDisplaySize(backup.getSize()));
        details.addClassNames(CssStyles.TEXT_SECONDARY, CssStyles.WRAP_ANYWHERE);
        VerticalLayout card = new VerticalLayout(name, details, createActions(backup));
        card.setPadding(false);
        card.setSpacing(false);
        card.setWidthFull();
        return card;
    }

    @PublicAPI(from = "1.0.0",
            returns = @APIReturn(type = Component.class),
            parameters = {@APIParameter(name = "backup", type = DatabaseBackupService.DatabaseBackup.class)},
            locals = {@APILocals(name = "actions", type = HorizontalLayout.class),
                    @APILocals(name = "downloadAnchor", type = Anchor.class),
                    @APILocals(name = "e", type = Exception.class),
                    @APILocals(name = "downloadButton", type = Button.class),
                    @APILocals(name = "restoreButton", type = Button.class),
                    @APILocals(name = "deleteButton", type = Button.class)})
    private Component createActions(DatabaseBackup backup) {
        HorizontalLayout actions = new HorizontalLayout();
        actions.setSpacing(true);
        actions.addClassName(CssStyles.FLEX_WRAP);

        Anchor downloadAnchor;
        try {
            downloadAnchor = new Anchor(DownloadHandler.forFile(databaseBackupService.getBackupFile(backup)), "");
        } catch (Exception e) {
            return actions;
        }
        downloadAnchor.getElement().setAttribute("download", true);
        Button downloadButton = new Button(loc.getValue(L.LABEL_DOWNLOAD), Solid.DOWNLOAD.create());
        downloadButton.setThemeName("small");
        downloadAnchor.add(downloadButton);

        Button restoreButton = new Button(loc.getValue(L.LABEL_RESTORE_ON_RESTART), Solid.UNDO.create(), e ->
                ConfirmDialog.show(String.format(loc.getValue(L.MSG_CONFIRM_DATABASE_RESTORE), backup.getName()), () -> {
                    try {
                        databaseBackupService.scheduleRestore(backup);
                        refresh();
                    } catch (IllegalArgumentException ex) {
                        Notification.warning(String.format(loc.getValue(L.MSG_INVALID_DATABASE_FILE), ex.getMessage()));
                    } catch (Exception ex) {
                        UIUtils.internalServerError(loc, ex);
                    }
                }));
        restoreButton.setThemeName("small");

        Button deleteButton = new Button(Solid.TRASH.create(), e ->
                ConfirmDialog.show(loc.getValue(L.MSG_CONFIRM_DELETE), () -> {
                    try {
                        databaseBackupService.deleteBackup(backup);
                        refresh();
                    } catch (Exception ex) {
                        UIUtils.internalServerError(loc, ex);
                    }
                }));
        deleteButton.setThemeName("small error");

        actions.add(downloadAnchor, restoreButton, deleteButton);
        return actions;
    }

    @PublicAPI(from = "1.0.0",
            returns = @APIReturn(type = void.class),
            locals = {@APILocals(name = "e", type = Exception.class)})
    private void createBackup() {
        try {
            databaseBackupService.createBackup();
            Notification.success(loc.getValue(L.MSG_DATABASE_BACKUP_CREATED));
            refresh();
        } catch (Exception e) {
            UIUtils.internalServerError(loc, e);
        }
    }

    /** Loads the list of the backups again. */
    @PublicAPI(from = "1.0.0",
            returns = @APIReturn(type = void.class),
            locals = {@APILocals(name = "e", type = Exception.class)})
    public void refresh() {
        if (grid == null) {
            return;
        }
        try {
            grid.setItems(databaseBackupService.getBackups());
            databaseSizeSpan.setText(String.format(loc.getValue(L.LABEL_DATABASE_SIZE),
                    FileUtils.byteCountToDisplaySize(databaseBackupService.getDatabaseSize())));
            pendingRestoreLayout.setVisible(databaseBackupService.isRestorePending());
            // fields keep unsaved edits, only the status (last/next run) is refreshed
            showScheduleStatus(databaseBackupService.getSchedule());
        } catch (Exception e) {
            UIUtils.internalServerError(loc, e);
        }
    }
}
