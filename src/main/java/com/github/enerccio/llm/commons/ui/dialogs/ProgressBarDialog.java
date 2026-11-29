package com.github.enerccio.llm.commons.ui.dialogs;

import com.github.enerccio.llm.commons.domain.traits.*;
import com.github.enerccio.llm.commons.loc.L;
import com.github.enerccio.llm.commons.loc.Localization;
import com.vaadin.flow.component.ModalityMode;
import com.vaadin.flow.component.button.Button;
import com.vaadin.flow.component.html.Span;
import com.vaadin.flow.component.orderedlayout.VerticalLayout;
import com.vaadin.flow.component.progressbar.ProgressBar;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Configurable;

/** A dialog with a progress bar whose action runs on a worker thread; the after action runs and the dialog closes when it ends. */
@Configurable
@Extendable
public class ProgressBarDialog extends ThreadAccessDialog {
    private static final long THRESHOLD = 5 * 100 * 1000 * 1000;

    @Autowired
    protected Localization loc;

    private Long total;
    private long current;
    private ProgressAction progressAction;
    protected Runnable afterAction;
    private ProgressBar progressBar;
    private Span status;
    private final boolean enableCancel;
    private volatile boolean cancelled;
    private L cancelLabel = L.LABEL_CANCEL;
    protected boolean manualCancel;
    protected VerticalLayout contentContainer;
    private long lastUpdateTime;

    /** A dialog that pushes its updates when {@code enablePush} is true, with a Cancel button when {@code enableCancel} is true. */
    public ProgressBarDialog(boolean enablePush, boolean enableCancel) {
        super("progressbarThread", enablePush);
        this.enableCancel = enableCancel;
    }

    /** A dialog without a Cancel button. */
    public ProgressBarDialog(boolean enablePush) {
        this(enablePush, false);
    }

    /** Builds the dialog. */
    @PublicAPI(from = "1.0.0",
            returns = @APIReturn(type = void.class),
            locals = {@APILocals(name = "vl", type = VerticalLayout.class),
                    @APILocals(name = "cancel", type = Button.class)})
    public void create() {
        setWidth("450px");
        setHeight("160px");
        setCloseOnEsc(false);
        setCloseOnOutsideClick(false);
        setModality(ModalityMode.STRICT);

        VerticalLayout vl = new VerticalLayout();
        vl.setSizeFull();

        contentContainer = new VerticalLayout();
        contentContainer.setSizeFull();
        vl.add(contentContainer);

        progressBar = new ProgressBar();
        progressBar.setWidth("100%");
        contentContainer.add(progressBar);

        if (isDefined()) {
            progressBar.setIndeterminate(false);
            progressBar.setMin(0.0);
            progressBar.setMax(1.0);

            status = new Span("");
            contentContainer.add(status);
        } else {
            progressBar.setIndeterminate(true);
        }

        if (enableCancel) {
            setHeight("200px");
            Button cancel = new Button(loc.getValue(cancelLabel));
            cancel.addClickListener(event -> cancelled = true);
            vl.add(cancel);
        }

        add(vl);
    }

    /**
     * The text of the button that cancels (stops) the action, to set before {@link #create()}; cancel by default.
     */
    @PublicAPI(from = "1.0.0",
            returns = @APIReturn(type = void.class),
            parameters = {@APIParameter(name = "cancelLabel", type = L.class)})
    public void setCancelLabel(L cancelLabel) {
        this.cancelLabel = cancelLabel;
    }

    /** Whether the user cancelled; the action checks it. */
    @PublicAPI(from = "1.0.0",
            returns = @APIReturn(type = boolean.class))
    public boolean isCancelled() {
        return cancelled;
    }

    /**
     * Ends the dialog without its after action (a failed run, or one that had nothing to show); called on the worker
     * thread, the caller closes the dialog.
     */
    @PublicAPI(from = "1.0.0",
            returns = @APIReturn(type = void.class))
    public void endWithoutResult() {
        manualCancel = true;
    }

    /** Whether the dialog ends without its after action, see {@link #endWithoutResult()}. */
    @PublicAPI(from = "1.0.0",
            returns = @APIReturn(type = boolean.class))
    public boolean isEndingWithoutResult() {
        return manualCancel;
    }

    /** Sets the action, run on the worker thread with the dialog. */
    @PublicAPI(from = "1.0.0",
            returns = @APIReturn(type = void.class),
            parameters = {@APIParameter(name = "progressAction", type = ProgressBarDialog.ProgressAction.class)})
    public void setAction(ProgressAction progressAction) {
        this.progressAction = progressAction;
    }

    /** Sets what runs on the UI thread after the action, before the dialog closes. */
    @PublicAPI(from = "1.0.0",
            returns = @APIReturn(type = void.class),
            parameters = {@APIParameter(name = "afterAction", type = Runnable.class)})
    public void setAfterAction(Runnable afterAction) {
        this.afterAction = afterAction;
    }

    /** Sets the title of the dialog. */
    @PublicAPI(from = "1.0.0",
            returns = @APIReturn(type = void.class),
            parameters = {@APIParameter(name = "title", type = String.class)})
    public void setTitle(String title) {
        super.setHeaderTitle(title);
    }

    /** Sets the total of the steps, {@code null} for a progress bar that shows no amount. */
    @PublicAPI(from = "1.0.0",
            returns = @APIReturn(type = void.class),
            parameters = {@APIParameter(name = "total", type = Long.class)})
    public void setTotal(Long total) {
        this.total = total;
    }

    /** Whether the total is known. */
    @PublicAPI(from = "1.0.0",
            returns = @APIReturn(type = boolean.class))
    protected boolean isDefined() {
        return total != null;
    }

    /** Counts one step done. */
    @PublicAPI(from = "1.0.0",
            returns = @APIReturn(type = void.class))
    public void updateProgress() {
        updateProgressMultiple(1);
    }

    /** Counts steps done; the bar is updated at most every half a second. */
    @PublicAPI(from = "1.0.0",
            returns = @APIReturn(type = void.class),
            parameters = {@APIParameter(name = "delta", type = long.class)})
    public void updateProgressMultiple(long delta) {
        if (isDefined()) {
            current += delta;
            double progress = ((1.0) / total) * current;

            long ctime = System.nanoTime();
            if (ctime - lastUpdateTime > THRESHOLD) {
                lastUpdateTime = ctime;
                vaadinLocked(() -> {
                    progressBar.setValue(Math.min(1.0, Math.max(progress, 0.0)));
                    status.setText(String.format("%s / %s", current, total));
                });
            }
        }
    }

    @PublicAPI(from = "1.0.0",
            returns = @APIReturn(type = void.class))
    @Override
    public void open() {
        super.open();
        run();
    }

    @PublicAPI(from = "1.0.0",
            returns = @APIReturn(type = void.class))
    @Override
    protected void runInThread() {
        lastUpdateTime = System.nanoTime();
        if (progressAction != null) {
            progressAction.run(this);
        }
        if (!manualCancel) {
            vaadinLockedSync(() -> {
                if (afterAction != null) {
                    afterAction.run();
                }
                close();
            });
        }
    }

    /** The work of the dialog. */
    public interface ProgressAction {

        /** Does the work, reporting the progress to the dialog. */
        void run(ProgressBarDialog dialog);

    }

    /** Thrown by an action to stop when the user cancelled. */
    public static class CancelProgressException extends RuntimeException {

    }
}
