package com.github.enerccio.llm.commons.ui.dialogs;

import com.github.enerccio.llm.commons.domain.traits.*;
import com.github.enerccio.llm.commons.ui.LLMInteract;
import com.github.enerccio.llm.commons.bound.ThreadCopyRequestAttributes;
import com.github.enerccio.llm.commons.bound.ThreadCopyRequestAttributes.InRequestScope;
import com.vaadin.flow.component.UI;
import com.vaadin.flow.component.dialog.Dialog;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.RequestContextHolder;
import com.github.enerccio.llm.commons.ui.UIPushGuard;

/**
 * A dialog whose work runs on a worker thread with the request attributes of the session; the thread changes the UI through {@link
 * #vaadinLocked} and {@link #vaadinLockedSync}.
 */
@Extendable
public abstract class ThreadAccessDialog extends Dialog implements LLMInteract {
	private static final Logger log = LoggerFactory.getLogger(ThreadAccessDialog.class);

	private RequestAttributes attributes;
	protected UI ui;
	private final String threadName;
	protected final boolean push;
	
	/** A dialog whose worker thread has the name; the UI is pushed after every change when {@code push} is true. */
	public ThreadAccessDialog(String threadName, boolean push) {
		this.threadName = threadName;
		this.push = push;
	}
	
	/** Starts {@link #runInThread()} on the worker thread. */
    @PublicAPI(from = "1.0.0",
            returns = @APIReturn(type = void.class),
            locals = {@APILocals(name = "t", type = Thread.class)})
	public void run() {
		ui = UI.getCurrent();
		attributes = ThreadCopyRequestAttributes.create();
		Thread t = new Thread(() -> {
			try (InRequestScope _ = new InRequestScope(attributes)) {
				runInThread();
			} catch (Exception e) {
				log.error(e.getMessage(), e);
			}
		});
		t.setName(threadName);
		t.start();
	}

	/** The work, run on the worker thread. */
	protected abstract void runInThread() throws Exception;
	
	/** Runs the change of the UI with the session locked, later. */
    @PublicAPI(from = "1.0.0",
            returns = @APIReturn(type = void.class),
            parameters = {@APIParameter(name = "r", type = Runnable.class)})
	public void vaadinLocked(Runnable r) {
		ui.access(() -> {
			try (InRequestScope _ = new InRequestScope(attributes)) {
				RequestContextHolder.setRequestAttributes(attributes);
				r.run();
			}
			if (push) {
				UIPushGuard.push(ui);
			}
		});
	}

	/** Runs the change of the UI with the session locked and waits for it. */
    @PublicAPI(from = "1.0.0",
            returns = @APIReturn(type = void.class),
            parameters = {@APIParameter(name = "r", type = Runnable.class)})
	public void vaadinLockedSync(Runnable r) {
		ui.accessSynchronously(() -> {
			try (InRequestScope _ = new InRequestScope(attributes)) {;
				r.run();
			}
			if (push) {
				UIPushGuard.push(ui);
			}
		});
	}
}
