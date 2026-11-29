package com.github.enerccio.llm.commons.ui.jobs;

import com.github.enerccio.llm.commons.CssStyles;
import com.github.enerccio.llm.commons.domain.service.JobService;
import com.github.enerccio.llm.commons.domain.service.job.ActiveJob;
import com.github.enerccio.llm.commons.domain.service.job.Jobs;
import com.github.enerccio.llm.commons.loc.L;
import com.github.enerccio.llm.commons.loc.Localization;
import com.github.enerccio.llm.commons.utils.UIUtils;
import com.vaadin.flow.component.AttachEvent;
import com.vaadin.flow.component.Component;
import com.vaadin.flow.component.DetachEvent;
import com.vaadin.flow.component.UI;
import com.vaadin.flow.component.button.Button;
import com.vaadin.flow.component.button.ButtonVariant;
import com.vaadin.flow.component.grid.Grid;
import com.vaadin.flow.component.grid.GridVariant;
import com.vaadin.flow.component.html.Span;
import com.vaadin.flow.component.orderedlayout.VerticalLayout;
import com.vaadin.flow.shared.Registration;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Configurable;

import java.time.Instant;
import java.util.List;
import java.util.stream.Collectors;

/**
 * The jobs that run now, refreshed every few seconds while it is on the page: who started them, how long they run and what
 * they wait for, so an administrator sees at a glance whether the server is busy. For administrators only (the service checks).
 */
@Configurable
public class ActiveJobsGrid extends VerticalLayout {

    private static final int POLL_MILLIS = 2000;

    @Autowired
    private Localization loc;

    @Autowired
    private JobService jobService;

    private final Grid<ActiveJob> grid = new Grid<>();
    private final PolledRows<ActiveJob> rows = new PolledRows<>(grid, this::shownAs);
    private final Span summary = new Span();
    private int previousPollInterval = -1;
    private Registration pollRegistration;

    /** A grid of the jobs that run now. */
    public ActiveJobsGrid() {
        setSizeFull();
        setPadding(false);
    }

    /**
     * Builds the components; call once after construction.
     */
    public ActiveJobsGrid create() {
        grid.addThemeVariants(GridVariant.LUMO_ROW_STRIPES, GridVariant.LUMO_COMPACT);
        grid.setSizeFull();
        grid.addColumn(job -> job.login() == null ? "" : job.login()).setHeader(loc.getValue(L.LABEL_USER)).setAutoWidth(true).setFlexGrow(0);
        grid.addColumn(ActiveJob::kind).setHeader(loc.getValue(L.LABEL_JOB_KIND)).setAutoWidth(true).setFlexGrow(0);
        grid.addColumn(job -> job.containerName() == null ? "" : job.containerName()).setHeader(JobFormat.containerHeader(loc)).setFlexGrow(1);
        grid.addColumn(job -> job.label() == null ? "" : job.label()).setHeader(loc.getValue(L.LABEL_VERSION_LABEL)).setFlexGrow(1);
        grid.addColumn(job -> JobFormat.time(job.startedAt())).setHeader(loc.getValue(L.LABEL_JOB_STARTED)).setAutoWidth(true).setFlexGrow(0);
        grid.addColumn(job -> JobFormat.duration(job.startedAt(), null)).setHeader(loc.getValue(L.LABEL_JOB_DURATION)).setAutoWidth(true).setFlexGrow(0);
        grid.addColumn(job -> (job.callCount() - job.runningCalls()) + " / " + job.callCount()).setHeader(loc.getValue(L.LABEL_JOB_CALLS))
                .setAutoWidth(true).setFlexGrow(0);
        grid.addColumn(this::inFlight).setHeader(loc.getValue(L.LABEL_JOB_IN_FLIGHT)).setFlexGrow(2);
        grid.addComponentColumn(this::stop).setAutoWidth(true).setFlexGrow(0);
        summary.addClassName(CssStyles.TEXT_SECONDARY);
        add(summary, grid);
        refresh();
        return this;
    }

    private String inFlight(ActiveJob job) {
        return job.calls().stream().filter(call -> call.endedAt() == null)
                .map(call -> JobFormat.type(loc, call.type()) + " " + (call.backend() == null ? "" : call.backend())
                        + (call.model() == null ? "" : " (" + call.model() + ")") + " " + JobFormat.duration(call.startedAt(), Instant.now()))
                .collect(Collectors.joining(", "));
    }

    /** The Stop of the run the job works for (the job ends when its work does), nothing for a job without one. */
    private Component stop(ActiveJob job) {
        if (!job.stoppable()) {
            return new Span();
        }
        Button stop = new Button(loc.getValue(L.LABEL_STOP), _ -> {
            Jobs.stop(job.uuid());
            refresh();
        });
        stop.addThemeVariants(ButtonVariant.LUMO_SMALL, ButtonVariant.LUMO_ERROR);
        return stop;
    }

    /** Everything the row shows: the grid is sent a new row only when this changes. */
    private String shownAs(ActiveJob job) {
        return String.join("\u0001", job.login() == null ? "" : job.login(), job.kind(), job.label() == null ? "" : job.label(),
                job.containerName() == null ? "" : job.containerName(), String.valueOf(job.stoppable()),
                JobFormat.time(job.startedAt()), JobFormat.duration(job.startedAt(), null),
                (job.callCount() - job.runningCalls()) + " / " + job.callCount(), inFlight(job));
    }

    /** Loads the running jobs again. */
    public void refresh() {
        try {
            List<ActiveJob> jobs = jobService.active();
            if (!rows.update(jobs)) {
                return;
            }
            int calls = jobs.stream().mapToInt(ActiveJob::runningCalls).sum();
            summary.setText(jobs.isEmpty() ? loc.getValue(L.MSG_JOBS_NONE_ACTIVE)
                    : String.format(loc.getValue(L.MSG_JOBS_ACTIVE_SUMMARY), jobs.size(), calls));
        } catch (Exception e) {
            UIUtils.internalServerError(loc, e);
        }
    }

    @Override
    protected void onAttach(AttachEvent attachEvent) {
        super.onAttach(attachEvent);
        UI ui = attachEvent.getUI();
        previousPollInterval = ui.getPollInterval();
        ui.setPollInterval(previousPollInterval > 0 ? Math.min(previousPollInterval, POLL_MILLIS) : POLL_MILLIS);
        pollRegistration = ui.addPollListener(_ -> refresh());
        refresh();
    }

    @Override
    protected void onDetach(DetachEvent detachEvent) {
        if (pollRegistration != null) {
            pollRegistration.remove();
            pollRegistration = null;
            detachEvent.getUI().setPollInterval(previousPollInterval);
        }
        super.onDetach(detachEvent);
    }
}
