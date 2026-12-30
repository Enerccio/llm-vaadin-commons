package com.github.enerccio.llm.commons.domain.service.run;

import com.github.enerccio.llm.commons.domain.model.BaseEntity;
import com.github.enerccio.llm.commons.domain.model.OwnedEntity;
import com.github.enerccio.llm.commons.domain.service.LockedException;
import com.github.enerccio.llm.commons.domain.service.job.Jobs;
import com.github.enerccio.llm.commons.loc.L;
import com.github.enerccio.llm.commons.loc.Localization;
import com.vaadin.flow.component.UI;
import com.vaadin.flow.shared.Registration;
import org.hibernate.proxy.HibernateProxy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.lang.ref.WeakReference;
import java.time.Duration;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * The registry of the runs that work on the containers now: a generation, the window of a container, the windows that rewrite an item,
 * a translation. In memory (a restart ends every run, and with them what they held); static like {@link
 * com.github.enerccio.llm.commons.domain.service.job.Jobs}, so the libraries the plugins embed and the base of the repositories reach the
 * same one.
 * <p>
 * A run <b>holds</b> objects in a {@link Mode}, and the holds are what the rest asks about: {@link #check} refuses an {@link Operation}
 * that would pull a held object from under its run (the base {@code delete} of every repository asks it, so a service or a plugin
 * cannot forget it), and {@link #busyWith} tells the cards of the editor which of their items a run works on. A hold is never stored:
 * it lives with its run and ends with it ({@link Run#end()}, in the {@code finally} of the work), so it cannot be stuck apart from it.
 * <p>
 * The agent lock is not here: it is a state of the agent's run in the database ({@code AgentRunService.findLockingRun}), checked by the
 * services that change a container (it outlives the worker: a run that waits for the user still locks its container). The work session of an
 * agent is a run here ({@link #AGENT}), for the panel and for {@link Operation#START_AGENT}.
 */
public final class Runs {

    private static final Logger log = LoggerFactory.getLogger(Runs.class);

    /**
     * How a run holds an object.
     */
    public enum Mode {
        /** It writes the object: no delete. */
        WRITE,
        /** The object must stay where and what it is (a window works on the item): no delete; its text may be saved. */
        STRUCTURE,
        /** It only reads the object: nothing is refused, a delete ends the run. */
        READ,
        /** The window of the container: only one per container; a delete, a restore or an import of the container is refused to other pages. */
        OPEN
    }

    /**
     * What is asked of a held object.
     */
    public enum Operation {
        /** Delete it (soft or hard); for a container also everything in it. */
        DELETE,
        /** Replace the container as a whole: restore a backup into it, import into it. */
        REPLACE,
        /** Generate the next item of the container. */
        GENERATE,
        /** Open the window of the container. */
        OPEN,
        /** Write the object (a rewrite of an item): refused while another run writes it. */
        WRITE,
        /** Change the text of an item by hand (an edit, a rewrite applied, a merge into it): refused while a generation writes it. */
        EDIT,
        /** Change where an item is in the tree (merge it into the one before, insert an item after it): refused by a hold that writes it or needs it to stay. */
        MOVE,
        /** Change the end of the active branch of a container (swipe, switch to a branch): refused while a generation writes the container's next item. */
        SWITCH,
        /** Start an agent on the container: refused by any run of it (the window of the container too, also the page's own). */
        START_AGENT
    }

    /**
     * Where a generation is. Before the inference it builds the prompt from one state of the container: its page holds everything; from the
     * inference on it holds only the item it writes and the branch above it.
     */
    public enum Stage {
        /** Building the prompt and creating the item (seconds). */
        PREPARE,
        /** The model writes the item. */
        INFERENCE
    }

    /** The source of a generation of the editor. */
    public static final String GENERATION = "generation";
    /** The source of the window of a container. */
    public static final String CONTAINER_WINDOW = "container-window";
    /**
     * The source of the hold of a command of the editor's command bar that will generate ({@code /next}, {@code /regenerate}), from
     * its start to the start of its generation: no other generation of the container starts in between (the command's own does, from the
     * thread it is bound to, and ends it).
     */
    public static final String GENERATION_COMMAND = "generation-command";
    /** The source of the work session of an agent run (its worker), on the agent's container; the lock of the container is the run's status. */
    public static final String AGENT = "agent";
    /** The source of what follows a generated item (the steps the application runs after it): the second phase of the generation. */
    public static final String AFTER_PART = "after-part";

    /**
     * What a run holds: the object (its class and id) and the container it is in.
     */
    public record Hold(Class<?> type, Long id, Long containerId, Mode mode) {
    }

    /**
     * A conflicting operation: the run that is in the way.
     */
    public static final class HeldException extends LockedException {
        private final transient Run run;

        HeldException(Run run) {
            super("In use by a run: " + run.getLabel(), run.getLabel());
            this.run = run;
        }

        /** The run that holds the object. */
        public Run getRun() {
            return run;
        }

        @Override
        public String describe(Localization loc) {
            return String.format(loc.getValue(L.ERROR_HELD_BY_RUN), run.getLabel());
        }
    }

    /**
     * How a run ended, for the notification the panel sends when the page that started it is gone.
     */
    public enum Outcome {
        FINISHED, FAILED, STOPPED
    }

    /**
     * What the panel says at the end of a run whose page is gone: the source of the notification ({@code NotificationService.Source}),
     * whether the run started by itself, and what it was about (the title of the container).
     */
    public record Notice(String source, boolean automatic, String detail) {
    }

    /**
     * What the model writes for a run now: the end of its reasoning and of its answer in the request that goes on, and its place in
     * the queue of the AI. Fed by the gate of the connections for every request made on a thread the run is {@link Run#bind bound}
     * to; read by the panel.
     */
    public static final class Text {
        /** The end of each text that is kept (the panel shows only the end). */
        public static final int KEPT = 4000;

        private final StringBuilder reasoning = new StringBuilder();
        private final StringBuilder answer = new StringBuilder();
        private int waiting = -1;
        private int requests;

        /** The end of what the model thought in the request that goes on (or the last one), empty when nothing. */
        public synchronized String getReasoning() {
            return reasoning.toString();
        }

        /** The end of what the model answered in the request that goes on (or the last one), empty when nothing. */
        public synchronized String getAnswer() {
            return answer.toString();
        }

        /** How many requests are before the run's at the AI, -1 when it does not wait. */
        public synchronized int getWaiting() {
            return waiting;
        }

        /** How many requests the run sent so far. */
        public synchronized int getRequests() {
            return requests;
        }

        synchronized void started() {
            reasoning.setLength(0);
            answer.setLength(0);
            waiting = -1;
            requests++;
        }

        synchronized void waiting(int ahead) {
            waiting = ahead <= 0 ? -1 : ahead;
        }

        synchronized void append(boolean isReasoning, String piece) {
            StringBuilder box = isReasoning ? reasoning : answer;
            box.append(piece);
            if (box.length() > KEPT * 2) {
                box.delete(0, box.length() - KEPT);
            }
        }
    }

    /**
     * One run.
     */
    public static final class Run {
        private final long id;
        private final String source;
        // dropped at the end: a finished run is kept for the panel and must not keep the classes of an unloaded plugin
        private volatile Supplier<String> label;
        private volatile String endedLabel;
        private final Long containerId;
        private final String containerName;
        private final Long ownerId;
        private final String ownerLogin;
        private final WeakReference<Object> page;
        // the Vaadin session of the page: when it ends (a logout), its generations are stopped
        private final WeakReference<Object> session;
        private final boolean marksParts;
        private volatile Runnable stop;
        private final Notice notice;
        private final Instant started = Instant.now();
        private final List<Hold> holds = new CopyOnWriteArrayList<>();
        private final Text text = new Text();
        // the uuids of the models it asked, see isUsingModel
        private final Set<String> models = java.util.concurrent.ConcurrentHashMap.newKeySet();
        private final AtomicBoolean noticed = new AtomicBoolean();
        private volatile boolean ended;
        private volatile boolean stopping;
        /** The stop action has run: a held work goes on only then, so that it sees the stop in its own state. */
        private volatile boolean stopActed;
        private volatile boolean waitingForUser;
        private volatile Outcome outcome;
        private volatile Stage stage;
        // the run whose step started this one: the panel shows it in that run's entry, its text goes there too
        private final Run parent;
        private final List<Run> children = new CopyOnWriteArrayList<>();
        // a run that takes the runs started on its thread as its own
        private volatile boolean adopts;
        private volatile boolean blocksGeneration;
        private volatile Runnable onOpen;
        // the sweeper: the threads that work for it now, when it last showed a sign of life, whether it lives as long as its window
        private final AtomicInteger boundThreads = new AtomicInteger();
        private volatile Instant lastActivity = started;
        private final boolean window;
        private volatile Instant endedAt;
        // the pause: whether it can be paused, for how long a pause holds its work, the user's pause, the gate that holds now
        private final Object pauseLock = new Object();
        private final Supplier<Duration> pauseTimeout;
        private final Run pausedWith;
        private volatile boolean paused;
        private volatile boolean holding;
        private volatile Instant resumesAt;

        private Run(Builder builder) {
            this.id = SEQUENCE.incrementAndGet();
            this.source = builder.source;
            this.label = builder.label;
            this.containerId = builder.containerId;
            this.containerName = builder.containerName;
            Jobs.Owner user = Jobs.currentOwner();
            this.ownerId = builder.ownerId != null ? builder.ownerId : user == null ? null : user.userId();
            this.ownerLogin = user != null && Objects.equals(user.userId(), ownerId) ? user.login() : null;
            this.page = builder.page == null ? null : new WeakReference<>(builder.page);
            Object pageSession = sessionOf(builder.page);
            this.session = pageSession == null ? null : new WeakReference<>(pageSession);
            this.marksParts = builder.marksParts;
            this.stop = builder.stop;
            this.notice = builder.notice;
            this.holds.addAll(builder.holds);
            this.stage = builder.stage;
            this.window = builder.window;
            this.pauseTimeout = builder.pauseTimeout;
            this.pausedWith = builder.pausedWith;
            Run current = current();
            this.parent = builder.parent != null ? builder.parent : current != null && current.adopts ? current : null;
            if (parent != null) {
                parent.children.add(this);
            }
        }

        /**
         * The run whose work started this one (a step after the item), null for a run of its own. The panel
         * does not list it apart: it is a part of the parent's entry, which shows its text and whose Stop stops it.
         */
        public Run getParent() {
            return parent;
        }

        /**
         * The runs started on a thread bound to this run become its {@link #getParent() children} (the second phase of a
         * generation: what its steps start is one entry).
         */
        public void setAdopts(boolean adopts) {
            this.adopts = adopts;
        }

        /** Whether a new generation of its container is refused while it runs (the item is being written again). */
        public boolean blocksGeneration() {
            return blocksGeneration && !ended;
        }

        /** Sets whether a new generation of its container is refused while it runs. */
        public void setBlocksGeneration(boolean blocks) {
            if (blocksGeneration != blocks) {
                blocksGeneration = blocks;
                changed();
            }
        }

        /**
         * What the panel's <b>Review</b> does for a run that waits for the user (opens the result in the page of the click), null when it
         * has nothing to open.
         */
        public Runnable getOnOpen() {
            return ended ? null : onOpen;
        }

        /** Sets the value of {@link #getOnOpen()}. */
        public void setOnOpen(Runnable open) {
            this.onOpen = open;
            changed();
        }

        /** What it does changed (its label is read again): the pages show it again. */
        public void relabel() {
            if (!ended) {
                changed();
            }
        }

        /** The login of the user it works for, null when it is not known (started without a session). */
        public String getOwnerLogin() {
            return ownerLogin;
        }

        /** The title of the container when the run started, null when it is not known. */
        public String getContainerName() {
            return containerName;
        }

        /** What the model writes for it now. */
        public Text getText() {
            return text;
        }

        /** Whether it can be stopped (it was given a way to stop). */
        public boolean canStop() {
            return stop != null && !ended;
        }

        /**
         * Whether it can be paused now: it was made {@link Builder#pausable pausable}, it neither ended nor was asked to stop.
         */
        public boolean canPause() {
            return pauseTimeout != null && !ended && !stopping && !stopActed;
        }

        /**
         * Whether the user paused it (and has not resumed it): the step in hand goes on, the work holds before the next one
         * ({@link #awaitResume()}).
         */
        public boolean isPaused() {
            return paused && !ended;
        }

        /** Whether its work holds now at a {@link #awaitResume() pause} (its step is over, the next waits). */
        public boolean isHolding() {
            return holding && !ended;
        }

        /** When the work that {@link #isHolding() holds} goes on by itself, null while it waits until it is resumed (or does not hold). */
        public Instant getResumesAt() {
            return holding ? resumesAt : null;
        }

        /**
         * Pauses it: the step in hand finishes, the next one waits for {@link #resume()} or the timeout of the run. Nothing happens
         * when it {@link #canPause() can not be paused}.
         */
        public void pause() {
            if (!canPause() || paused) {
                return;
            }
            paused = true;
            changed();
        }

        /**
         * Lets its work go on (and the work of the run it is {@link Builder#pausedWith paused with}: Resume is for everything that
         * holds it).
         */
        public void resume() {
            boolean was = paused || holding;
            paused = false;
            if (pausedWith != null && pausedWith.paused) {
                pausedWith.resume();
            }
            synchronized (pauseLock) {
                pauseLock.notifyAll();
            }
            if (was) {
                changed();
            }
        }

        /**
         * The gate of a pausable run, called by its work between two steps: returns at once when the run is not paused (nor the run it
         * is {@link Builder#pausedWith paused with}); otherwise it holds until it is resumed, stopped or ended (or the other run
         * is stopped or ended), or until its timeout
         * passed (then the pause is over as after {@link #resume()}, of the other run too). A timeout of zero or less holds until the run
         * is resumed. One pause is one hold: the gates after it go on.
         *
         * @return whether it held
         * @throws InterruptedException when the waiting thread is interrupted
         */
        public boolean awaitResume() throws InterruptedException {
            if (!mustHold()) {
                return false;
            }
            Duration timeout = pauseTimeout == null ? null : pauseTimeout.get();
            Instant deadline = timeout == null || timeout.isZero() || timeout.isNegative() ? null : Instant.now().plus(timeout);
            resumesAt = deadline;
            holding = true;
            changed();
            try {
                synchronized (pauseLock) {
                    while (mustHold()) {
                        long wait = PAUSE_CHECK_MILLIS;
                        if (deadline != null) {
                            long left = deadline.toEpochMilli() - System.currentTimeMillis();
                            if (left <= 0) {
                                // the time is up: the pause is over, as after a Resume (the user is not there to say)
                                paused = false;
                                if (pausedWith != null && pausedWith.paused) {
                                    pausedWith.resume();
                                }
                                break;
                            }
                            wait = Math.min(wait, left);
                        }
                        touch();
                        pauseLock.wait(wait);
                    }
                }
            } finally {
                holding = false;
                resumesAt = null;
                changed();
            }
            return true;
        }

        private boolean mustHold() {
            if (ended || stopActed) {
                return false;
            }
            // the pause of a run that was stopped holds nobody: the run that waits for this one could never end
            return paused || pausedWith != null && pausedWith.isPaused() && !pausedWith.stopActed;
        }

        private void wakePause() {
            synchronized (pauseLock) {
                pauseLock.notifyAll();
            }
        }

        /** Whether its own way to stop was used and it has not ended yet (never for a run {@link #canStop() without one}). */
        public boolean isStopping() {
            return stopping && !ended;
        }

        /** What stops it, for a run whose work exists only after it started (a batch that makes its own token). */
        public void setOnStop(Runnable stop) {
            this.stop = stop;
            changed();
        }

        /** Whether it waits for the user (a proposal to review), not for the model. */
        public boolean isWaitingForUser() {
            return waitingForUser;
        }

        /** Sets the value of {@link #isWaitingForUser()}. */
        public void setWaitingForUser(boolean waiting) {
            if (waitingForUser != waiting) {
                waitingForUser = waiting;
                touch();
                changed();
            }
        }

        /** How it ended, null while it runs or when it ended without saying. */
        public Outcome getOutcome() {
            return outcome;
        }

        /** What the panel says at its end when its page is gone, null for nothing. */
        public Notice getNotice() {
            return notice;
        }

        /** True once, for the one page that sends the notification of its end. */
        public boolean claimNotice() {
            return notice != null && noticed.compareAndSet(false, true);
        }

        /**
         * Makes this the run of the current thread until the result is closed: the requests to a model made on it report to its
         * {@link #getText() text} (also those made later from their callbacks).
         */
        public Binding bind() {
            Run before = CURRENT.get();
            CURRENT.set(this);
            boundThreads.incrementAndGet();
            touch();
            return () -> {
                boundThreads.decrementAndGet();
                touch();
                if (before == null) {
                    CURRENT.remove();
                } else {
                    CURRENT.set(before);
                }
            };
        }

        /** A request of the run goes to the model (it got its connection). */
        public void requestStarted() {
            touch();
            text.started();
            textChanged(this);
            changed();
            if (parent != null) {
                parent.requestStarted();
            }
        }

        /** The run asks the model with the uuid (its request may still wait for a connection). */
        public void asksModel(String uuid) {
            if (uuid == null) {
                return;
            }
            models.add(uuid);
            if (parent != null) {
                parent.asksModel(uuid);
            }
        }

        /**
         * Whether the run works with the model: it asked it before and goes on, so it may ask it again. A run that waits for the user or
         * lives only as long as its window does not, unless a thread works for it.
         */
        public boolean isUsingModel(String uuid) {
            return !ended && uuid != null && models.contains(uuid) && (isWorking() || !waitingForUser && !window);
        }

        /** The request of the run waits for a connection: {@code ahead} before it, 0 when it is sent. */
        public void waiting(int ahead) {
            touch();
            int before = text.getWaiting();
            text.waiting(ahead);
            if (before != text.getWaiting()) {
                changed();
            }
            if (parent != null) {
                parent.waiting(ahead);
            }
        }

        /** A piece of what the model writes for the run. */
        public void chunk(boolean reasoning, String piece) {
            if (piece == null || piece.isEmpty() || ended) {
                return;
            }
            touch();
            text.append(reasoning, piece);
            textChanged(this);
            if (parent != null) {
                parent.chunk(reasoning, piece);
            }
        }

        /** The id of the run, unique while the application runs. */
        public long getId() {
            return id;
        }

        /** What started it, e.g. {@value #GENERATION}, {@code reallang-translator}. */
        public String getSource() {
            return source;
        }

        /** What it does, as it is shown (read each time, it may be localized). */
        public String getLabel() {
            Supplier<String> live = label;
            if (live == null) {
                return endedLabel == null ? source : endedLabel;
            }
            try {
                String text = live.get();
                return text == null ? source : text;
            } catch (RuntimeException e) {
                return source;
            }
        }

        /** The container it works on, null when none. */
        public Long getContainerId() {
            return containerId;
        }

        /** The user the container belongs to, null when it is not known. */
        public Long getOwnerId() {
            return ownerId;
        }

        /** The page (the {@link UI}) that started it, null when it has none or the page is gone. */
        public Object getPage() {
            return page == null ? null : page.get();
        }

        /** Whether the cards of the items it holds show it (a generation does not: the page shows it already). */
        public boolean marksParts() {
            return marksParts;
        }

        /** When the run started. */
        public Instant getStarted() {
            return started;
        }

        /** What the run holds. */
        public List<Hold> getHolds() {
            return List.copyOf(holds);
        }

        /** Whether the run ended. */
        public boolean isEnded() {
            return ended;
        }

        /** Where a generation is, null for a run that has no stages. */
        public Stage getStage() {
            return stage;
        }

        /** The run moved on (a generation starts its inference). */
        public void setStage(Stage stage) {
            if (ended || this.stage == stage) {
                return;
            }
            this.stage = stage;
            touch();
            changed();
        }

        /** The id of the item the run writes, null when it writes none (or more than one). */
        public Long getWrittenPart() {
            Long found = null;
            for (Hold hold : holds) {
                if (SCOPE.isPart(hold.type()) && hold.mode() == Mode.WRITE) {
                    if (found != null) {
                        return null;
                    }
                    found = hold.id();
                }
            }
            return found;
        }

        /** The ids of the items held in the mode. */
        public Set<Long> getParts(Mode mode) {
            Set<Long> ids = new HashSet<>();
            for (Hold hold : holds) {
                if (SCOPE.isPart(hold.type()) && hold.mode() == mode) {
                    ids.add(hold.id());
                }
            }
            return ids;
        }

        /**
         * Holds one more object (the item a generation created).
         */
        public void hold(BaseEntity entity, Mode mode) {
            Hold hold = holdOf(entity, mode);
            if (hold == null || ended) {
                return;
            }
            holds.removeIf(h -> h.type() == hold.type() && Objects.equals(h.id(), hold.id()));
            holds.add(hold);
            changed();
        }

        /**
         * Holds exactly these items (and nothing else of theirs).
         */
        public void holdParts(Collection<? extends BaseEntity> parts, Mode mode) {
            if (ended) {
                return;
            }
            holds.removeIf(h -> SCOPE.isPart(h.type()));
            for (BaseEntity part : parts) {
                Hold hold = holdOf(part, mode);
                if (hold != null) {
                    holds.add(hold);
                }
            }
            changed();
        }

        /**
         * Holds these items too, in the mode, beside what it holds already (the branch above the item a generation writes); an item it
         * holds already keeps its hold.
         */
        public void holdMore(Collection<? extends BaseEntity> parts, Mode mode) {
            if (ended) {
                return;
            }
            Set<Long> held = new HashSet<>();
            for (Hold hold : holds) {
                if (SCOPE.isPart(hold.type())) {
                    held.add(hold.id());
                }
            }
            List<Hold> added = new ArrayList<>();
            for (BaseEntity part : parts) {
                Hold hold = holdOf(part, mode);
                if (hold != null && held.add(hold.id())) {
                    added.add(hold);
                }
            }
            if (!added.isEmpty()) {
                holds.addAll(added);
                changed();
            }
        }

        /**
         * Asks the run to stop (the work stops, then it ends its run); a window closes. Nothing happens when it ended. A work that
         * holds at its {@link #awaitResume() gate} goes on, also the work of a run without a way to stop of its own (a part of this
         * run, once this run's stop has run) and of the runs {@link Builder#pausedWith paused with} it.
         */
        public void stop() {
            stopWork();
            // what has no stop of its own is stopped by the run above it: its gate opens once that stop has run
            openGates();
        }

        private void stopWork() {
            for (Run child : children) {
                child.stopWork();
            }
            Runnable action = stop;
            if (ended || action == null) {
                return;
            }
            boolean first = !stopping;
            stopping = true;
            try {
                action.run();
            } catch (RuntimeException e) {
                log.warn("The run {} could not be stopped: {}", getSource(), e.getMessage());
            }
            // a held work goes on to see the stop, once the action has marked it (before, it could take the next step)
            openGate();
            if (first) {
                changed();
            }
        }

        /** The gates of this run and of its parts that are still closed to a stop. */
        private void openGates() {
            for (Run child : children) {
                child.openGates();
            }
            if (!ended && !stopActed) {
                openGate();
            }
        }

        /** The stop is done: its work does not hold any more, nor the work of the runs paused with it. */
        private void openGate() {
            stopActed = true;
            wakePause();
            for (Run run : RUNS) {
                if (run.pausedWith == this) {
                    run.wakePause();
                }
            }
        }

        /**
         * The run is over: its holds are given back. Called in the {@code finally} of the work; again is harmless.
         */
        public void end() {
            end(null);
        }

        /**
         * As {@link #end()}, saying how it went (the panel's notification when the page is gone); a run that was stopped ended
         * {@link Outcome#STOPPED}.
         */
        public void end(Outcome how) {
            if (ended) {
                return;
            }
            outcome = stopping && how != Outcome.FAILED ? Outcome.STOPPED : how;
            endedAt = Instant.now();
            endedLabel = getLabel();
            ended = true;
            wakePause();
            RUNS.remove(this);
            keepFinished(this);
            // what the finished run is kept with: its label as it was, nothing of the work
            label = null;
            stop = null;
            onOpen = null;
            if (parent != null) {
                parent.children.remove(this);
            }
            changed();
            for (Consumer<Run> listener : END_LISTENERS) {
                try {
                    listener.accept(this);
                } catch (RuntimeException e) {
                    log.warn("A listener of the end of a run failed: {}", e.getMessage());
                    log.debug(e.getMessage(), e);
                }
            }
        }

        /** When it ended, null while it runs. */
        public Instant getEnded() {
            return endedAt;
        }

        /** The user has seen that it ended: it leaves the list of the {@link #finishedOfUser finished runs}. */
        public void dismiss() {
            if (FINISHED.remove(this)) {
                changed();
            }
        }

        /** A sign of life of the work (a request, a piece of the answer, a thread that binds it): the sweeper leaves it. */
        public void touch() {
            lastActivity = Instant.now();
        }

        /** When the run last showed a sign of life ({@link #touch()}). */
        public Instant getLastActivity() {
            return lastActivity;
        }

        /** Whether a thread works for it now (it is {@link #bind() bound}). */
        public boolean isWorking() {
            return boundThreads.get() > 0;
        }

        /** Whether it lives as long as a window of a page ({@link Builder#window()}). */
        public boolean isWindow() {
            return window;
        }

        @Override
        public String toString() {
            return "Run " + id + " " + source + " container " + containerId;
        }
    }

    /**
     * What is asked to start a run.
     */
    public static final class Builder {
        private final String source;
        private final Supplier<String> label;
        private Long containerId;
        private String containerName;
        private Long ownerId;
        private Object page;
        private boolean marksParts = true;
        private Runnable stop;
        private Notice notice;
        private Stage stage;
        private Run parent;
        private boolean window;
        private Supplier<Duration> pauseTimeout;
        private Run pausedWith;
        private final List<Hold> holds = new ArrayList<>();

        private Builder(String source, Supplier<String> label) {
            this.source = source;
            this.label = label;
        }

        /** The container (the container of the {@link RunScope}) it works on (needed: the holds of its items are by container). */
        public Builder container(OwnedEntity container) {
            if (container != null) {
                this.containerId = idOf(container);
                // a proxy of a container read in another session is not touched
                boolean plain = !(container instanceof HibernateProxy);
                this.ownerId = !plain || container.getOwner() == null ? null : idOf(container.getOwner());
                this.containerName = plain ? SCOPE.nameOf(container) : null;
            }
            return this;
        }

        /** The user it works for, when it has no container or the container is a proxy (the session's user). */
        public Builder owner(Long userId) {
            if (userId != null) {
                this.ownerId = userId;
            }
            return this;
        }

        /**
         * What the panel of a live page of the user says when the run ends and the page that started it is gone (the page itself
         * says it as before).
         *
         * @param source the id of the source of the notification
         */
        public Builder notifies(String source, boolean automatic, String detail) {
            this.notice = source == null ? null : new Notice(source, automatic, detail);
            return this;
        }

        /** Makes the run hold the entity in the mode (what others may not do with it while the run works on it). */
        public Builder hold(BaseEntity entity, Mode mode) {
            Hold hold = holdOf(entity, mode, containerId);
            if (hold != null) {
                holds.add(hold);
            }
            return this;
        }

        /** The page that started it; the page itself is never refused by the {@link Mode#OPEN} hold of its own container's window. */
        public Builder page(Object page) {
            this.page = page;
            return this;
        }

        /** The current page, when there is one. */
        public Builder currentPage() {
            return page(UI.getCurrent());
        }

        /** The cards of its items do not show it. */
        public Builder quiet() {
            this.marksParts = false;
            return this;
        }

        /**
         * The run is a window of its {@link #page page} (the window of a container, a model window): it ends when the window closes,
         * and the {@link #sweep sweeper} ends it only when its page is gone, however long it waits for the user.
         */
        public Builder window() {
            this.window = true;
            return this;
        }

        /** The first stage of a run that has stages. */
        public Builder stage(Stage stage) {
            this.stage = stage;
            return this;
        }

        /**
         * The run it is a part of ({@link Run#getParent()}); without it, the run bound to the thread when that one
         * {@link Run#setAdopts adopts} what it starts.
         */
        public Builder partOf(Run parent) {
            this.parent = parent;
            return this;
        }

        /**
         * The run can be paused ({@link Run#pause()}): its work calls {@link Run#awaitResume()} between its steps.
         *
         * @param timeout how long a pause holds the work at most, read each time it holds; zero, negative or a null result holds until
         *                the user resumes it
         */
        public Builder pausable(Supplier<Duration> timeout) {
            this.pauseTimeout = timeout == null ? () -> null : timeout;
            return this;
        }

        /**
         * Its work holds at its {@link Run#awaitResume() gate} also while the other run is paused (a run that the other one waits
         * for: a pause of the other holds both); its Resume resumes the other too.
         */
        public Builder pausedWith(Run other) {
            this.pausedWith = other;
            return this;
        }

        /** What {@link Run#stop()} does. */
        public Builder onStop(Runnable stop) {
            this.stop = stop;
            return this;
        }

        /**
         * Starts the run without asking anything: the caller checked what it had to ({@link #check}).
         */
        public Run start() {
            Run run = new Run(this);
            RUNS.add(run);
            ensureSweeper();
            changed();
            return run;
        }

        /**
         * Starts the run unless a run refuses the operation on the object; the check and the start are one step, so two callers can not
         * both get through.
         *
         * @throws HeldException naming the run that is in the way
         */
        public Run startUnless(BaseEntity entity, Operation operation) {
            return startUnless(List.of(entity), operation);
        }

        /**
         * As {@link #startUnless(BaseEntity, Operation)} for several objects (the items of a range).
         */
        public Run startUnless(Collection<? extends BaseEntity> entities, Operation operation) {
            Run run;
            synchronized (RUNS) {
                for (BaseEntity entity : entities) {
                    check(entity, operation);
                }
                run = new Run(this);
                RUNS.add(run);
            }
            ensureSweeper();
            changed();
            return run;
        }
    }

    /**
     * Ends {@link Run#bind} without a checked exception.
     */
    public interface Binding extends AutoCloseable {
        @Override
        void close();
    }

    private static final AtomicLong SEQUENCE = new AtomicLong();
    private static final List<Run> RUNS = new CopyOnWriteArrayList<>();
    /** What the runs know of the objects of the application, see {@link #setScope}. */
    private static volatile RunScope SCOPE = RunScope.NONE;
    private static final List<Runnable> LISTENERS = new CopyOnWriteArrayList<>();
    private static final List<Consumer<Run>> TEXT_LISTENERS = new CopyOnWriteArrayList<>();
    private static final List<Consumer<Run>> END_LISTENERS = new CopyOnWriteArrayList<>();
    private static final ThreadLocal<Run> CURRENT = new ThreadLocal<>();
    private static final ThreadLocal<Boolean> READ_ONLY = new ThreadLocal<>();
    // the runs that ended lately, newest first, for the panel
    private static final List<Run> FINISHED = new CopyOnWriteArrayList<>();
    /** How many ended runs are kept for the panel. */
    public static final int FINISHED_KEPT = 20;
    /** How long an ended run stays in the panel's list. */
    public static final Duration FINISHED_SHOWN = Duration.ofHours(2);
    private static volatile ScheduledExecutorService sweeper;
    // how often a held work looks again whether the run it is paused with was resumed
    private static final long PAUSE_CHECK_MILLIS = 500;

    /**
     * How long a run that no thread works for may show no sign of life before the {@link #sweep sweeper} ends it. Long: a model on a
     * busy server may think for many minutes before the first piece of its answer.
     */
    public static final Duration IDLE_LIMIT = Duration.ofMinutes(60);

    private Runs() {
    }

    /**
     * Makes the current thread one that only reads the text of the items until the result is closed: a change of the text of an item
     * made on it is refused ({@link #checkMayWriteText}). For the steps after an item that run beside each other
     * (the application's steps that run in parallel): two of them writing the item would lose one of the texts.
     */
    public static Binding readingOnly() {
        Boolean before = READ_ONLY.get();
        READ_ONLY.set(Boolean.TRUE);
        return () -> {
            if (before == null) {
                READ_ONLY.remove();
            } else {
                READ_ONLY.set(before);
            }
        };
    }

    /**
     * Refuses a change of the text of an item on a thread that only reads ({@link #readingOnly}).
     *
     * @throws IllegalStateException on such a thread
     */
    public static void checkMayWriteText() {
        if (Boolean.TRUE.equals(READ_ONLY.get())) {
            throw new IllegalStateException("A step that runs beside others only reads the parts: the text of a part is not changed here");
        }
    }

    /** The run the current thread works for ({@link Run#bind}), null when none or it ended. */
    public static Run current() {
        Run run = CURRENT.get();
        return run == null || run.isEnded() ? null : run;
    }

    /**
     * Stops the generations ({@link #GENERATION}, {@link #GENERATION_COMMAND}, with the runs that are a part of them) that a page of the
     * session started: the session ended (a logout, a password change, it timed out), so no one is there to see them. The other runs of
     * the user (an agent, a job) keep going.
     *
     * @param session the {@code VaadinSession} that ends
     * @return the runs that were stopped
     */
    public static List<Run> stopGenerationsOf(Object session) {
        if (session == null) {
            return List.of();
        }
        List<Run> stopped = new ArrayList<>();
        for (Run run : RUNS) {
            boolean generation = GENERATION.equals(run.source) || GENERATION_COMMAND.equals(run.source);
            if (generation && !run.isEnded() && run.session != null && run.session.get() == session) {
                run.stop();
                stopped.add(run);
            }
        }
        return stopped;
    }

    private static Object sessionOf(Object page) {
        try {
            return page instanceof UI ui ? ui.getSession() : null;
        } catch (RuntimeException | LinkageError e) {
            return null;
        }
    }

    /** The runs of a user (the owner of their containers, or the user the run said), oldest first. */
    public static List<Run> ofUser(Long userId) {
        if (userId == null) {
            return List.of();
        }
        return RUNS.stream().filter(run -> userId.equals(run.getOwnerId())).toList();
    }

    /**
     * Called when the model writes for a run (often: a listener that shows it throttles itself), on the thread of the request.
     */
    public static Registration addTextListener(Consumer<Run> listener) {
        TEXT_LISTENERS.add(listener);
        return () -> TEXT_LISTENERS.remove(listener);
    }

    /**
     * Called once when a run ends, after the {@link #addListener listeners} were told, on the thread that ended it.
     */
    public static Registration addEndListener(Consumer<Run> listener) {
        END_LISTENERS.add(listener);
        return () -> END_LISTENERS.remove(listener);
    }

    private static void textChanged(Run run) {
        for (Consumer<Run> listener : TEXT_LISTENERS) {
            try {
                listener.accept(run);
            } catch (RuntimeException e) {
                log.debug("A listener of the text of the runs failed: {}", e.getMessage(), e);
            }
        }
    }

    /**
     * A new run.
     *
     * @param source what starts it (the id used for notifications, e.g. {@code reallang-translator})
     * @param label  what it does, read each time it is shown
     */
    public static Builder run(String source, Supplier<String> label) {
        return new Builder(source, label);
    }

    /**
     * The runs of a user that ended lately ({@link #FINISHED_SHOWN}) and that the user has not {@link Run#dismiss() dismissed},
     * newest first: the work that went on by itself (a batch, what followed an item, an agent's session, an
     * import). A window, the window of a container, a generation of the editor (the editor shows its end), a run that was a part of
     * another and a run that was stopped are not kept.
     */
    public static List<Run> finishedOfUser(Long userId) {
        if (userId == null) {
            return List.of();
        }
        Instant limit = Instant.now().minus(FINISHED_SHOWN);
        return FINISHED.stream().filter(run -> userId.equals(run.getOwnerId()) && run.getEnded() != null && run.getEnded().isAfter(limit))
                .toList();
    }

    private static void keepFinished(Run run) {
        // a run the user stopped is not news to them
        if (run.window || run.parent != null || run.outcome == Outcome.STOPPED || CONTAINER_WINDOW.equals(run.source)
                || GENERATION.equals(run.source) || GENERATION_COMMAND.equals(run.source)) {
            return;
        }
        FINISHED.addFirst(run);
        while (FINISHED.size() > FINISHED_KEPT) {
            FINISHED.removeLast();
        }
    }

    /** Every run, oldest first. */
    public static List<Run> all() {
        return List.copyOf(RUNS);
    }

    /** The runs of a container. */
    public static List<Run> ofContainer(Long containerId) {
        if (containerId == null) {
            return List.of();
        }
        return RUNS.stream().filter(run -> containerId.equals(run.getContainerId())).toList();
    }

    /** The generation of a container that runs now, null when none. */
    public static Run generationOf(Long containerId) {
        for (Run run : ofContainer(containerId)) {
            if (GENERATION.equals(run.getSource()) && !run.isEnded()) {
                return run;
            }
        }
        return null;
    }

    /**
     * Tells the runs which objects are containers and items ({@link RunScope}); the application calls it once at start.
     */
    public static void setScope(RunScope scope) {
        SCOPE = scope == null ? RunScope.NONE : scope;
    }

    /** The scope the application set, {@link RunScope#NONE} until then. */
    public static RunScope getScope() {
        return SCOPE;
    }

    /**
     * Adds a listener called after every change of a run (started, held more, moved on to a stage, ended), on the thread that
     * changed it; the registration removes it.
     */
    public static Registration addListener(Runnable listener) {
        LISTENERS.add(listener);
        return () -> LISTENERS.remove(listener);
    }

    /**
     * What a run that shows itself on the cards does to the item, null when no such run holds it.
     */
    public static String busyWith(Long partId) {
        if (partId == null) {
            return null;
        }
        for (Run run : RUNS) {
            if (run.marksParts() && !run.isEnded()) {
                for (Hold hold : run.holds) {
                    if (SCOPE.isPart(hold.type()) && partId.equals(hold.id()) && hold.mode() != Mode.READ) {
                        return run.getLabel();
                    }
                }
            }
        }
        return null;
    }

    /**
     * The run that refuses the operation on the object, null when nothing is in the way. The {@link Mode#OPEN} hold of the current
     * page (its own container's window) is never in the way.
     */
    public static Run holder(BaseEntity entity, Operation operation) {
        if (entity == null || entity.getId() == null || RUNS.isEmpty()) {
            return null;
        }
        Class<?> type = type(entity);
        Object current = currentPage();
        Run own = current();
        for (Run run : RUNS) {
            if (run.isEnded()) {
                continue;
            }
            if (run == own && operation == Operation.GENERATE && GENERATION_COMMAND.equals(run.getSource())) {
                // the command's own generation
                continue;
            }
            if (SCOPE.isContainer(type)) {
                if (refusesContainer(run, entity.getId(), operation, current)) {
                    return run;
                }
            } else {
                for (Hold hold : run.holds) {
                    if (hold.type() == type && entity.getId().equals(hold.id()) && refuses(run, hold.mode(), operation)) {
                        return run;
                    }
                }
            }
        }
        return null;
    }

    /**
     * Whether a hold of an object (not a container) in the mode refuses the operation on it.
     */
    private static boolean refuses(Run run, Mode mode, Operation operation) {
        return switch (operation) {
            case DELETE, MOVE -> mode == Mode.WRITE || mode == Mode.STRUCTURE;
            case WRITE -> mode == Mode.WRITE;
            // a rewrite writes its item, the user may still edit it (the rewrite sees the change): only a generation refuses
            case EDIT -> mode == Mode.WRITE && GENERATION.equals(run.getSource());
            case REPLACE, GENERATE, OPEN, SWITCH, START_AGENT -> false;
        };
    }

    private static boolean refusesContainer(Run run, Long containerId, Operation operation, Object current) {
        if (!containerId.equals(run.getContainerId())) {
            return false;
        }
        boolean window = CONTAINER_WINDOW.equals(run.getSource());
        boolean ownWindow = window && current != null && current == run.getPage();
        return switch (operation) {
            // an item is being written again after it was generated: the next item would be written after the old text
            case GENERATE -> GENERATION.equals(run.getSource()) || GENERATION_COMMAND.equals(run.getSource()) || run.blocksGeneration();
            case OPEN -> window && !ownWindow;
            case DELETE, REPLACE -> !ownWindow;
            // the generation itself moves the end of the branch to its new item while it prepares
            case SWITCH -> GENERATION.equals(run.getSource()) && run.getStage() == Stage.INFERENCE;
            // the agent works on a copy and compares it with the container when it is merged: nothing else may work on the container meanwhile
            case START_AGENT -> true;
            case WRITE, EDIT, MOVE -> false;
        };
    }

    /**
     * Refuses the operation when a run holds the object.
     *
     * @throws HeldException naming the run
     */
    public static void check(BaseEntity entity, Operation operation) {
        Run run = holder(entity, operation);
        if (run != null) {
            throw new HeldException(run);
        }
    }

    /**
     * The check of the base {@code delete} (and of a save that marks the object deleted): refused when a run writes the object or needs
     * it to stay; a run that only reads it is stopped.
     */
    public static void deleting(BaseEntity entity) {
        if (entity == null || entity.getId() == null || RUNS.isEmpty()) {
            return;
        }
        check(entity, Operation.DELETE);
        Class<?> type = type(entity);
        for (Run run : RUNS) {
            for (Hold hold : run.holds) {
                if (hold.mode() == Mode.READ && hold.type() == type && entity.getId().equals(hold.id())) {
                    run.stop();
                    break;
                }
            }
        }
    }

    /**
     * Ends the runs whose work is gone without ending them (a step that never went on, a callback that was never called), so that
     * what they hold is given back without a restart:
     * <ul>
     *     <li>a {@link Builder#window() window} whose page is closed or gone;</li>
     *     <li>any other run that no thread works for, that does not wait for the user or for its place at a model, and that showed
     *     no sign of life ({@link Run#touch()}) for the idle time.</li>
     * </ul>
     * The application does it every minute with {@link #IDLE_LIMIT}; public for tests.
     *
     * @return the runs it ended
     */
    public static List<Run> sweep(Duration idle) {
        Instant limit = Instant.now().minus(idle);
        List<Run> ended = new ArrayList<>();
        for (Run run : RUNS) {
            if (run.isEnded()) {
                continue;
            }
            boolean gone;
            if (run.window) {
                gone = pageGone(run);
            } else {
                // the page does not keep it: a generation whose step never went on still has its container's window
                gone = !run.isWorking() && !run.isWaitingForUser() && run.getText().getWaiting() < 0
                        && run.getLastActivity().isBefore(limit);
            }
            if (gone) {
                log.warn("The run {} ({}) was ended by the sweeper: {}", run, run.getLabel(),
                        run.window ? "its page is gone" : "nothing worked for it since " + run.getLastActivity());
                run.end(Outcome.FAILED);
                ended.add(run);
            }
        }
        return ended;
    }

    private static boolean pageGone(Run run) {
        if (run.page == null) {
            return false;
        }
        Object page = run.page.get();
        if (page == null) {
            return true;
        }
        try {
            // a window ends with the detach of its page; this is for a page that went without one
            return page instanceof UI ui && ui.isClosing();
        } catch (RuntimeException | LinkageError e) {
            return false;
        }
    }

    private static void ensureSweeper() {
        if (sweeper != null) {
            return;
        }
        synchronized (Runs.class) {
            if (sweeper == null) {
                ScheduledExecutorService executor = Executors.newSingleThreadScheduledExecutor(task -> {
                    Thread thread = new Thread(task, "run-sweeper");
                    thread.setDaemon(true);
                    return thread;
                });
                executor.scheduleWithFixedDelay(() -> {
                    try {
                        sweep(IDLE_LIMIT);
                    } catch (RuntimeException e) {
                        log.warn("The sweeper of the runs failed: {}", e.getMessage(), e);
                    }
                }, 1, 1, TimeUnit.MINUTES);
                sweeper = executor;
            }
        }
    }

    /**
     * The check of the base {@code save}: the item a generation writes is saved only by the generation's own work (a thread bound to
     * its run, or to a run that is a part of it); any other save of it (a stale copy of the page, a plugin, a command) is refused. The
     * paths by hand ask {@link Operation#EDIT} before they get here and say it better; this is the floor under them.
     *
     * @throws HeldException naming the generation
     */
    public static void saving(BaseEntity entity) {
        if (entity == null || entity.getId() == null || RUNS.isEmpty() || !SCOPE.isPart(type(entity))) {
            return;
        }
        Run own = current();
        for (Run run : RUNS) {
            if (run.isEnded() || !GENERATION.equals(run.source) || isPartOf(own, run)) {
                continue;
            }
            for (Hold hold : run.holds) {
                if (hold.mode() == Mode.WRITE && SCOPE.isPart(hold.type()) && entity.getId().equals(hold.id())) {
                    throw new HeldException(run);
                }
            }
        }
    }

    /** Whether the run is the other one or a part of it ({@link Run#getParent()}). */
    private static boolean isPartOf(Run run, Run of) {
        for (Run r = run; r != null; r = r.parent) {
            if (r == of) {
                return true;
            }
        }
        return false;
    }

    /** Ends every run (for a test that starts over). */
    public static void reset() {
        for (Run run : List.copyOf(RUNS)) {
            run.end();
        }
        FINISHED.clear();
    }

    private static Object currentPage() {
        try {
            return UI.getCurrent();
        } catch (RuntimeException | LinkageError e) {
            return null;
        }
    }

    private static void changed() {
        for (Runnable listener : LISTENERS) {
            try {
                listener.run();
            } catch (RuntimeException e) {
                log.warn("A listener of the runs failed: {}", e.getMessage());
                log.debug(e.getMessage(), e);
            }
        }
    }

    private static Hold holdOf(BaseEntity entity, Mode mode) {
        return holdOf(entity, mode, null);
    }

    private static Hold holdOf(BaseEntity entity, Mode mode, Long fallbackContainer) {
        if (entity == null || entity.getId() == null) {
            return null;
        }
        Class<?> type = type(entity);
        Long container = SCOPE.containerOf(entity);
        return new Hold(type, entity.getId(), container == null ? fallbackContainer : container, mode);
    }

    /** The id of an entity without initializing a proxy (it may be detached). */
    private static Long idOf(Object entity) {
        return RunScope.idOf(entity);
    }

    /** The class of the entity, without initializing a proxy. */
    private static Class<?> type(BaseEntity entity) {
        return entity instanceof HibernateProxy proxy ? proxy.getHibernateLazyInitializer().getPersistentClass() : entity.getClass();
    }
}
