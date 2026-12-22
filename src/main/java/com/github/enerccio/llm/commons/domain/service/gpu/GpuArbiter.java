package com.github.enerccio.llm.commons.domain.service.gpu;

import com.github.enerccio.llm.commons.domain.service.gpu.GpuStepRunner.Step;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;
import java.util.function.Function;
import java.util.function.IntConsumer;

/**
 * The turns on the GPUs, in memory (the rules are described at {@code GpuService}). Knows the locks only through the resolver, so it
 * needs no database and is tested on its own; the steps run on a thread of their own, never under a lock and never on the caller's
 * thread of {@link #acquireAsync}.
 */
public final class GpuArbiter {

    private static final Logger log = LoggerFactory.getLogger(GpuArbiter.class);
    private static final long POLL_MILLIS = 200;

    /** The variable a text generation job brings next to {@code model}: the model it generates with. */
    public static final String TEXT_MODEL = "text_model";

    /**
     * The variable every job of a lock gets: the model of the last text generation job of the lock ({@link #TEXT_MODEL}), remembered in
     * memory from the moment that job is taken; empty before the first one.
     */
    public static final String LAST_TEXT_MODEL = "last_text_model";

    /**
     * A lock as the arbiter needs it, read from the database by the resolver.
     *
     * @param maxConcurrent 0 for no limit
     * @param acquireEachJob the GPU is used outside the application too: what it holds is never trusted, the acquire steps run before every job of
     *                       the lock, also when the GPU is loaded with it
     * @param always         run before every job of the lock, whether the GPU is loaded with it or not (before the acquire steps of a switch)
     * @param card           the card arbiter of the GPU, null without one: with one, a switch to the lock takes the card's lease (asks for
     *                       {@code need}, waits until it is granted) before the acquire steps, and a switch away gives it back after the
     *                       release steps
     * @param need           what the lock needs the card to hold, filled with the variables of the job (null: nothing)
     */
    public record LockDef(String uuid, String name, String gpuUuid, int maxConcurrent, List<Step> acquire, List<Step> release, boolean acquireEachJob,
                          List<Step> always, CardArbiterEndpoint card, CardNeed need) {

        /** A lock; {@code null} always steps are none, a {@code null} need is nothing. */
        public LockDef {
            always = always == null ? List.of() : always;
            need = need == null ? CardNeed.NONE : need;
        }

        /** A lock without a card arbiter. */
        public LockDef(String uuid, String name, String gpuUuid, int maxConcurrent, List<Step> acquire, List<Step> release, boolean acquireEachJob,
                       List<Step> always) {
            this(uuid, name, gpuUuid, maxConcurrent, acquire, release, acquireEachJob, always, null, null);
        }

        /** A lock without always steps. */
        public LockDef(String uuid, String name, String gpuUuid, int maxConcurrent, List<Step> acquire, List<Step> release, boolean acquireEachJob) {
            this(uuid, name, gpuUuid, maxConcurrent, acquire, release, acquireEachJob, List.of());
        }

        /** A lock without always steps whose acquire steps run only when the GPU does not hold it. */
        public LockDef(String uuid, String name, String gpuUuid, int maxConcurrent, List<Step> acquire, List<Step> release) {
            this(uuid, name, gpuUuid, maxConcurrent, acquire, release, false);
        }

        /** What runs before a job of the lock when the GPU is already loaded with it: the always steps, and the acquire steps too on a GPU used outside. */
        List<Step> eachJob() {
            if (!acquireEachJob) {
                return always;
            }
            List<Step> steps = new ArrayList<>(always);
            steps.addAll(acquire);
            return steps;
        }

        /** What runs when the GPU switches to the lock: the always steps, then the acquire steps. */
        List<Step> onSwitch() {
            if (always.isEmpty()) {
                return acquire;
            }
            List<Step> steps = new ArrayList<>(always);
            steps.addAll(acquire);
            return steps;
        }
    }

    /** Runs the steps; {@link GpuStepRunner} in the application, a fake in the tests. */
    public interface StepRunner {

        /** In order, the first failure stops them. */
        void runAll(List<Step> steps) throws GpuException;

        /** All of them; the first failure, null when all went well. */
        String runAllRegardless(List<Step> steps);
    }

    /** The runner of the application. */
    public static final StepRunner HTTP = new StepRunner() {
        @Override
        public void runAll(List<Step> steps) throws GpuException {
            GpuStepRunner.runAll(steps);
        }

        @Override
        public String runAllRegardless(List<Step> steps) {
            return GpuStepRunner.runAllRegardless(steps);
        }
    };

    /**
     * A job (or an unload, {@code lock == null}) in the queue of a GPU, with the variables its steps are filled with.
     */
    private record Waiter(LockDef lock, Map<String, String> variables, CompletableFuture<GpuLease> lease, CompletableFuture<String> unload,
                          IntConsumer position) {

        CompletableFuture<?> future() {
            return lock == null ? unload : lease;
        }
    }

    /** One GPU; everything is guarded by the monitor of the object. */
    private static final class State {
        final String gpuUuid;
        LockDef loaded;
        /** The connection to the card arbiter, null when none is open. */
        CardLeaseClient.Connection connection;
        /** What the card was granted for the loaded lock (a lock with a card arbiter only). */
        CardNeed loadedNeed;
        /** The card arbiter asked for the card back, or the connection closed: the loaded lock admits no new job and lets go. */
        boolean releaseRequested;
        /** The program that holds the card while this GPU waits for it, as the arbiter said. */
        String cardHolder;
        /** The connection is of an arbiter the GPU does not have any more: it is closed once the card is given back. */
        boolean dropConnection;
        /** The variables of the last job of the loaded lock: its release steps are filled with them. */
        Map<String, String> loadedVariables = Map.of();
        /** {@link #LAST_TEXT_MODEL} per lock uuid. */
        final Map<String, String> lastTextModel = new HashMap<>();
        int active;
        boolean switching;
        final Deque<Waiter> queue = new ArrayDeque<>();

        State(String gpuUuid) {
            this.gpuUuid = gpuUuid;
        }
    }

    private final Function<String, LockDef> resolver;
    private final StepRunner runner;
    private final Executor executor;
    private final CardLeaseClient cardClient;
    private final Map<String, State> states = new HashMap<>();

    /**
     * @param resolver the lock of a uuid as it is now, null when there is none (called with any uuid, also blank ones)
     */
    public GpuArbiter(Function<String, LockDef> resolver, StepRunner runner) {
        this(resolver, runner, Executors.newThreadPerTaskExecutor(Thread.ofVirtual().name("gpu-switch-", 0).factory()));
    }

    /** An arbiter whose steps run on the executor. */
    public GpuArbiter(Function<String, LockDef> resolver, StepRunner runner, Executor executor) {
        this(resolver, runner, executor, new WebSocketCardLeaseClient());
    }

    /** An arbiter whose steps run on the executor and that reaches card arbiters with the client. */
    public GpuArbiter(Function<String, LockDef> resolver, StepRunner runner, Executor executor, CardLeaseClient cardClient) {
        this.resolver = resolver;
        this.runner = runner;
        this.executor = executor;
        this.cardClient = cardClient;
    }

    /** An arbiter that reaches card arbiters with the client (steps on threads of their own). */
    public GpuArbiter(Function<String, LockDef> resolver, StepRunner runner, CardLeaseClient cardClient) {
        this(resolver, runner, Executors.newThreadPerTaskExecutor(Thread.ofVirtual().name("gpu-switch-", 0).factory()), cardClient);
    }

    /** See {@code GpuService#acquireAsync}. */
    public CompletableFuture<GpuLease> acquireAsync(String lockUuid, IntConsumer position) {
        return acquireAsync(lockUuid, Map.of(), position);
    }

    /** See {@code GpuService#acquireAsync}; {@code variables} fill the steps (null: none). */
    public CompletableFuture<GpuLease> acquireAsync(String lockUuid, Map<String, String> variables, IntConsumer position) {
        LockDef lock = lockUuid == null || lockUuid.isBlank() ? null : resolver.apply(lockUuid);
        if (lock == null) {
            if (lockUuid != null && !lockUuid.isBlank()) {
                // a lock an AI or a job names that is gone (deleted, its GPU deleted, unreadable): the GPU is used unguarded
                log.warn("The GPU lock {} does not exist (or its GPU was deleted), the job runs without one", lockUuid);
            }
            return CompletableFuture.completedFuture(GpuLease.NONE);
        }
        CompletableFuture<GpuLease> future = new CompletableFuture<>();
        enqueue(new Waiter(lock, variables(lock, variables), future, null, position));
        return future;
    }

    /** See {@code GpuService#acquire}. */
    public GpuLease acquire(String lockUuid, BooleanSupplier cancelled) throws GpuException {
        return acquire(lockUuid, Map.of(), cancelled);
    }

    /** See {@code GpuService#acquire}; {@code variables} fill the steps (null: none). */
    public GpuLease acquire(String lockUuid, Map<String, String> variables, BooleanSupplier cancelled) throws GpuException {
        CompletableFuture<GpuLease> future = acquireAsync(lockUuid, variables, null);
        while (true) {
            try {
                return future.get(POLL_MILLIS, TimeUnit.MILLISECONDS);
            } catch (TimeoutException e) {
                if (cancelled != null && cancelled.getAsBoolean()) {
                    giveUp(future);
                    throw GpuException.cancelled();
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                giveUp(future);
                throw GpuException.cancelled();
            } catch (CancellationException e) {
                throw GpuException.cancelled();
            } catch (ExecutionException e) {
                if (e.getCause() instanceof GpuException gpu) {
                    throw gpu;
                }
                throw new GpuException(String.valueOf(e.getCause() == null ? e.getMessage() : e.getCause().getMessage()), e.getCause());
            }
        }
    }

    /** Out of the queue; a lease given meanwhile goes back. */
    private static void giveUp(CompletableFuture<GpuLease> future) {
        if (!future.cancel(true)) {
            GpuLease granted = future.getNow(null);
            if (granted != null) {
                granted.close();
            }
        }
    }

    /**
     * Waits for the jobs of the GPU, runs the release steps of its lock and leaves it unknown.
     *
     * @return the error of a release step, null when they went well
     */
    public CompletableFuture<String> unload(String gpuUuid) {
        CompletableFuture<String> future = new CompletableFuture<>();
        enqueue(new Waiter(null, Map.of(), null, future, null), gpuUuid);
        return future;
    }

    /** What the GPU holds now and who waits for it. */
    public GpuStatus status(String gpuUuid) {
        State state = state(gpuUuid);
        synchronized (state) {
            state.queue.removeIf(w -> w.future().isDone());
            return new GpuStatus(gpuUuid, state.loaded == null ? null : state.loaded.name(), state.active, state.queue.size(), state.switching,
                    state.switching ? state.cardHolder : null);
        }
    }

    /**
     * Whether a job of the lock would start without loading anything: its GPU is loaded with it, no switch runs and, with a card arbiter,
     * the card's lease is held for it and not asked back. True for a blank or unknown lock (its jobs run without one).
     */
    public boolean holds(String lockUuid) {
        LockDef lock = lockUuid == null || lockUuid.isBlank() ? null : resolver.apply(lockUuid);
        if (lock == null) {
            return true;
        }
        State state = state(lock.gpuUuid());
        synchronized (state) {
            if (state.switching || state.loaded == null || !state.loaded.uuid().equals(lock.uuid())) {
                return false;
            }
            if (lock.card() == null) {
                return true;
            }
            return !state.releaseRequested && state.connection != null && state.connection.isOpen()
                    && lock.card().equals(state.connection.endpoint());
        }
    }

    /**
     * The card arbiter of the GPU as it is defined now, null for none (also for a GPU that was deleted): a connection to another arbiter is
     * closed. A card that is held over it goes back first, as when the arbiter asks for it: the running jobs finish, no new one starts on
     * it, the release steps run.
     */
    public void cardArbiterIs(String gpuUuid, CardArbiterEndpoint endpoint) {
        State state = state(gpuUuid);
        List<Runnable> after = new ArrayList<>();
        CardLeaseClient.Connection close = null;
        synchronized (state) {
            if (state.connection == null || state.connection.endpoint().equals(endpoint)) {
                return;
            }
            state.dropConnection = true;
            if (!state.switching) {
                close = settleDrop(state);
                admit(state, after);
                positions(state, after);
            }
        }
        if (close != null) {
            close.close();
        }
        run(after);
    }

    /**
     * What is to be done with a connection that is to go: a card held over it is asked back (the connection goes after the release), a
     * connection that holds nothing is taken out and returned, to be closed outside of the monitor. Called with the monitor of the state,
     * when no switch runs.
     */
    private static CardLeaseClient.Connection settleDrop(State state) {
        if (!state.dropConnection) {
            return null;
        }
        if (state.connection == null) {
            state.dropConnection = false;
            return null;
        }
        if (state.loaded != null && state.loaded.card() != null) {
            state.releaseRequested = true;
            return null;
        }
        state.dropConnection = false;
        CardLeaseClient.Connection connection = state.connection;
        state.connection = null;
        return connection;
    }

    /** The uuid of the lock the GPU is loaded with, null when none is known. */
    public String loadedLock(String gpuUuid) {
        State state = state(gpuUuid);
        synchronized (state) {
            return state.loaded == null ? null : state.loaded.uuid();
        }
    }

    // --- the queue ---

    private void enqueue(Waiter waiter) {
        enqueue(waiter, waiter.lock().gpuUuid());
    }

    private void enqueue(Waiter waiter, String gpuUuid) {
        State state = state(gpuUuid);
        List<Runnable> after = new ArrayList<>();
        synchronized (state) {
            state.queue.addLast(waiter);
            admit(state, after);
            positions(state, after);
        }
        // a future cancelled in the queue goes out of the way of the others
        waiter.future().whenComplete((value, error) -> {
            if (error instanceof CancellationException) {
                List<Runnable> moved = new ArrayList<>();
                synchronized (state) {
                    state.queue.removeIf(w -> w == waiter);
                    admit(state, moved);
                    positions(state, moved);
                }
                run(moved);
            }
        });
        run(after);
    }

    private State state(String gpuUuid) {
        synchronized (states) {
            return states.computeIfAbsent(gpuUuid == null ? "" : gpuUuid, State::new);
        }
    }

    /**
     * Lets in whom it is the turn of, the oldest first: jobs of the loaded lock while there is room, or one switch when the GPU is free.
     * Called with the monitor of the state; what is to be done outside of it goes to {@code after}.
     */
    private void admit(State state, List<Runnable> after) {
        while (!state.switching) {
            Waiter head = state.queue.peekFirst();
            if (head == null) {
                letGoIfAsked(state, after);
                return;
            }
            if (head.future().isDone()) {
                state.queue.pollFirst();
                continue;
            }
            if (head.lock() != null && state.loaded != null && head.lock().uuid().equals(state.loaded.uuid()) && holdsCard(state, head)) {
                int max = head.lock().maxConcurrent();
                if (max > 0 && state.active >= max) {
                    return;
                }
                state.queue.pollFirst();
                state.active++;
                Map<String, String> variables = take(state, head);
                state.loadedVariables = variables;
                Held held = new Held(state, head.lock(), variables);
                if (!head.lock().eachJob().isEmpty()) {
                    // the always steps, and on a GPU used outside the acquire steps too: the GPU may have been used by someone else since
                    // (they make room themselves)
                    after.add(() -> executor.execute(() -> recheck(state, head, variables, held)));
                } else {
                    after.add(() -> grant(head, held));
                }
                continue;
            }
            if (state.active > 0) {
                // another lock works: everybody waits behind the head, so nobody starves it
                return;
            }
            state.queue.pollFirst();
            state.switching = true;
            LockDef from = state.loaded;
            Map<String, String> fromVariables = state.loadedVariables;
            Map<String, String> variables = head.lock() == null ? Map.of() : take(state, head);
            after.add(() -> executor.execute(() -> switchTo(state, from, fromVariables, head, variables)));
            return;
        }
    }

    /**
     * Whether the card holds what the job needs, for a job of the loaded lock: always without a card arbiter; with one, the lease is held
     * (open, not asked back), for the same arbiter, and was granted for the need of the job. Called with the monitor of the state.
     */
    private static boolean holdsCard(State state, Waiter head) {
        LockDef lock = head.lock();
        if (!Objects.equals(lock.card(), state.loaded.card())) {
            // the administrator added, changed or removed the arbiter of the GPU: switch (gives back a lease that is held)
            return false;
        }
        if (lock.card() == null) {
            return true;
        }
        return !state.releaseRequested && state.connection != null && state.connection.isOpen()
                && lock.card().equals(state.connection.endpoint())
                && lock.need().with(variablesOf(state, head)).equals(state.loadedNeed);
    }

    /**
     * Gives the card back when the arbiter asked for it (or its connection closed) and the GPU is idle: the release steps of the loaded lock
     * run, as in an unload. Called with the monitor of the state, with an empty queue.
     */
    private void letGoIfAsked(State state, List<Runnable> after) {
        if (!state.releaseRequested || state.active > 0) {
            return;
        }
        if (state.loaded == null || state.loaded.card() == null) {
            state.releaseRequested = false;
            return;
        }
        state.switching = true;
        LockDef from = state.loaded;
        Map<String, String> fromVariables = state.loadedVariables;
        Waiter letGo = new Waiter(null, Map.of(), null, new CompletableFuture<>(), null);
        log.info("GPU {}: giving the card back (\"{}\" is idle)", state.gpuUuid, from.name());
        after.add(() -> executor.execute(() -> switchTo(state, from, fromVariables, letGo, Map.of())));
    }

    /**
     * The variables of a job that is taken: a text job's model becomes the lock's {@link #LAST_TEXT_MODEL} first, so its own steps see it too;
     * every job gets the remembered one. Called with the monitor of the state.
     */
    private static Map<String, String> take(State state, Waiter waiter) {
        String text = waiter.variables().get(TEXT_MODEL);
        if (text != null && !text.isBlank()) {
            state.lastTextModel.put(waiter.lock().uuid(), text);
        }
        return variablesOf(state, waiter);
    }

    /** The variables the job would get if it were taken now ({@link #take} without remembering anything). Called with the monitor. */
    private static Map<String, String> variablesOf(State state, Waiter waiter) {
        String uuid = waiter.lock().uuid();
        Map<String, String> all = new HashMap<>(waiter.variables());
        all.remove(LAST_TEXT_MODEL);
        String text = waiter.variables().get(TEXT_MODEL);
        String last = text != null && !text.isBlank() ? text : state.lastTextModel.get(uuid);
        if (last != null) {
            all.put(LAST_TEXT_MODEL, last);
        }
        return Map.copyOf(all);
    }

    /** The places of the ones that wait. Called with the monitor of the state. */
    private static void positions(State state, List<Runnable> after) {
        int ahead = state.active + (state.switching ? 1 : 0);
        for (Waiter waiter : state.queue) {
            if (waiter.position() != null && !waiter.future().isDone()) {
                int mine = ahead;
                after.add(() -> {
                    try {
                        waiter.position().accept(mine);
                    } catch (RuntimeException e) {
                        log.debug("A listener of the place in the GPU queue failed: {}", e.getMessage(), e);
                    }
                });
            }
            ahead++;
        }
    }

    private static void grant(Waiter waiter, Held held) {
        // false for a future that was cancelled meanwhile: the place goes to the next one
        if (!waiter.lease().complete(held)) {
            held.close();
        }
    }

    private static void run(List<Runnable> actions) {
        for (Runnable action : actions) {
            action.run();
        }
    }

    /**
     * Frees the GPU of the lock it is loaded with and loads the lock of the waiter (or nothing, for an unload). Runs on a thread of its own.
     */
    private void switchTo(State state, LockDef from, Map<String, String> fromVariables, Waiter waiter, Map<String, String> variables) {
        boolean[] finished = {false};
        try {
            switchSteps(state, from, fromVariables, waiter, variables, finished);
        } catch (Throwable e) {
            // an Error too (out of memory, a class of a plugin that went away): the turn must not stay taken
            log.error("GPU {}: the switch failed: {}", state.gpuUuid, e.toString(), e);
            if (!finished[0]) {
                finished[0] = true;
                releaseCard(state);
                finish(state, null, Map.of(), null, null);
                fail(waiter, e);
            }
            if (e instanceof Error error) {
                throw error;
            }
        }
    }

    private void switchSteps(State state, LockDef from, Map<String, String> fromVariables, Waiter waiter, Map<String, String> variables,
                             boolean[] finished) {
        String releaseError = null;
        if (from != null) {
            // the steps as they are now (the administrator may have changed them since the lock was loaded)
            LockDef current = resolver.apply(from.uuid());
            List<Step> release = (current != null ? current : from).release();
            log.info("GPU {}: releasing \"{}\" for {}", state.gpuUuid, from.name(), waiter.lock() == null ? "an unload" : "\"" + waiter.lock().name() + "\"");
            releaseError = safeRelease(fill(release, fromVariables));
            if (from.card() != null) {
                // the card arbiter frees the card itself: the lease goes back whatever the steps answered, so the other programs are not
                // blocked by a step of this one
                releaseCard(state);
                if (releaseError != null) {
                    log.warn("GPU {}: a release step of \"{}\" failed, the card was given back anyway: {}", state.gpuUuid, from.name(), releaseError);
                    releaseError = waiter.lock() == null ? releaseError : null;
                }
            }
        }
        if (waiter.lock() == null) {
            // the administrator asked: the GPU is taken as free whatever the steps answered (a dead server must not block it for ever)
            finished[0] = true;
            finish(state, null, Map.of(), null, null);
            waiter.unload().complete(releaseError);
            return;
        }
        if (releaseError != null) {
            // the GPU may still be full: nothing is loaded on it, it stays with the lock it had (the next switch tries to free it again)
            log.warn("GPU {}: freeing it of \"{}\" failed, \"{}\" is not loaded: {}", state.gpuUuid, from.name(), waiter.lock().name(), releaseError);
            finished[0] = true;
            finish(state, from, fromVariables, null, null);
            waiter.lease().completeExceptionally(new GpuException("Freeing the GPU of \"" + from.name() + "\" failed: " + releaseError));
            return;
        }
        CardNeed granted = null;
        if (waiter.lock().card() == null) {
            // the GPU has no card arbiter (any more): a connection to one is not kept
            synchronized (state) {
                state.dropConnection = state.connection != null;
            }
        }
        if (waiter.lock().card() != null) {
            granted = waiter.lock().need().with(variables);
            try {
                takeCard(state, waiter, granted);
            } catch (GpuException | RuntimeException e) {
                if (!(e instanceof GpuException gpu && gpu.isCancelled())) {
                    log.warn("GPU {}: the card arbiter did not give the card to \"{}\": {}", state.gpuUuid, waiter.lock().name(), e.getMessage());
                    // the arbiter may still hold this program in its queue (or as the holder of a card it did not switch)
                    releaseCard(state);
                }
                finished[0] = true;
                finish(state, null, Map.of(), null, null);
                waiter.lease().completeExceptionally(e instanceof GpuException ? e : new GpuException(e.getMessage(), e));
                return;
            }
        }
        try {
            log.info("GPU {}: acquiring \"{}\"", state.gpuUuid, waiter.lock().name());
            runner.runAll(fill(waiter.lock().onSwitch(), variables));
        } catch (GpuException | RuntimeException e) {
            log.warn("GPU {}: the acquire steps of \"{}\" failed: {}", state.gpuUuid, waiter.lock().name(), e.getMessage());
            finished[0] = true;
            releaseCard(state);
            finish(state, null, Map.of(), null, null);
            waiter.lease().completeExceptionally(e instanceof GpuException ? e : new GpuException(e.getMessage(), e));
            return;
        }
        Held held = new Held(state, waiter.lock(), variables);
        finished[0] = true;
        finish(state, waiter.lock(), variables, held, granted);
        grant(waiter, held);
    }

    /**
     * Takes the card's lease for the waiter: connects to the arbiter when no connection to it is open, asks with the need and waits until it
     * is granted (or the job is cancelled). Runs on the thread of the switch.
     */
    private void takeCard(State state, Waiter waiter, CardNeed need) throws GpuException {
        CardArbiterEndpoint endpoint = waiter.lock().card();
        CardLeaseClient.Connection connection;
        CardLeaseClient.Connection stale = null;
        synchronized (state) {
            connection = state.connection;
            state.releaseRequested = false;
            state.cardHolder = null;
            state.dropConnection = false;
            if (connection != null && (!connection.isOpen() || !endpoint.equals(connection.endpoint()))) {
                stale = connection;
                connection = null;
                state.connection = null;
            }
        }
        if (stale != null) {
            stale.close();
        }
        if (connection == null) {
            connection = cardClient.connect(endpoint, new CardListener(state));
            synchronized (state) {
                state.connection = connection;
            }
        }
        log.info("GPU {}: asking the card arbiter for \"{}\" (models {}, containers {})", state.gpuUuid, waiter.lock().name(), need.models(),
                need.containers());
        try {
            connection.acquire(waiter.lock().name(), need, () -> waiter.future().isDone());
        } finally {
            synchronized (state) {
                state.cardHolder = null;
            }
        }
    }

    /**
     * Gives the card's lease back, if a connection is open; the connection stays for the next switch (unless the GPU has no card arbiter
     * any more: the end of the switch closes it).
     */
    private static void releaseCard(State state) {
        CardLeaseClient.Connection connection;
        synchronized (state) {
            connection = state.connection;
            state.releaseRequested = false;
        }
        if (connection != null && connection.isOpen()) {
            connection.release();
        }
    }

    /** What the card arbiter of a GPU says on its own. */
    private final class CardListener implements CardLeaseClient.Listener {

        private final State state;

        CardListener(State state) {
            this.state = state;
        }

        @Override
        public void waiting(CardLeaseClient.Connection connection, int position, String holder) {
            synchronized (state) {
                if (state.connection == connection) {
                    state.cardHolder = holder;
                }
            }
        }

        @Override
        public void releaseRequested(CardLeaseClient.Connection connection, String by) {
            List<Runnable> after = new ArrayList<>();
            synchronized (state) {
                if (state.connection != connection) {
                    return;
                }
                log.info("GPU {}: {} waits for the card, \"{}\" lets go once its jobs are done", state.gpuUuid, by == null ? "another program" : by,
                        state.loaded == null ? "nothing" : state.loaded.name());
                state.releaseRequested = true;
                admit(state, after);
                positions(state, after);
            }
            run(after);
        }

        @Override
        public void closed(CardLeaseClient.Connection connection) {
            List<Runnable> after = new ArrayList<>();
            synchronized (state) {
                if (state.connection != connection) {
                    return;
                }
                state.connection = null;
                if (state.loaded != null && state.loaded.card() != null) {
                    // the lease is gone: the next job takes it again, the release steps run once the GPU is idle
                    log.warn("GPU {}: the connection to the card arbiter closed, the card is no longer held", state.gpuUuid);
                    state.releaseRequested = true;
                }
                admit(state, after);
                positions(state, after);
            }
            run(after);
        }
    }

    /**
     * The always steps of the loaded lock before a job, and its acquire steps again on a GPU that is used outside the application too; the job's
     * place is already counted. A failure fails the job and leaves the GPU unknown. Runs on a thread of its own.
     */
    private void recheck(State state, Waiter waiter, Map<String, String> variables, Held held) {
        boolean[] done = {false};
        try {
            recheckSteps(state, waiter, variables, held, done);
        } catch (Throwable e) {
            log.error("GPU {}: the steps before a job failed: {}", state.gpuUuid, e.toString(), e);
            if (!done[0]) {
                unloadIfLoaded(state, waiter);
                held.close();
                fail(waiter, e);
            }
            if (e instanceof Error error) {
                throw error;
            }
        }
    }

    private void unloadIfLoaded(State state, Waiter waiter) {
        synchronized (state) {
            if (state.loaded != null && state.loaded.uuid().equals(waiter.lock().uuid())) {
                if (state.loaded.card() != null) {
                    // jobs of the lock may still run on the card: no new one, and the card goes back (with the release steps) once they end
                    state.releaseRequested = true;
                } else {
                    state.loaded = null;
                }
            }
        }
    }

    /** Tells the waiter that its switch failed: an unload gets the message, a job the exception. */
    private static void fail(Waiter waiter, Throwable e) {
        if (waiter.lock() == null) {
            waiter.unload().complete(e.toString());
        } else {
            waiter.lease().completeExceptionally(e instanceof GpuException ? e : new GpuException(e.toString(), e));
        }
    }

    private void recheckSteps(State state, Waiter waiter, Map<String, String> variables, Held held, boolean[] done) {
        LockDef current = resolver.apply(waiter.lock().uuid());
        try {
            log.debug("GPU {}: the steps of \"{}\" before a job", state.gpuUuid, waiter.lock().name());
            runner.runAll(fill((current != null ? current : waiter.lock()).eachJob(), variables));
        } catch (GpuException | RuntimeException e) {
            log.warn("GPU {}: the acquire steps of \"{}\" failed: {}", state.gpuUuid, waiter.lock().name(), e.getMessage());
            done[0] = true;
            unloadIfLoaded(state, waiter);
            // gives the place back and lets the queue go on (a job of the same lock now switches: its steps run again)
            held.close();
            waiter.lease().completeExceptionally(e instanceof GpuException ? e : new GpuException(e.getMessage(), e));
            return;
        }
        done[0] = true;
        grant(waiter, held);
    }

    /** The variables of a job: its own, and {@code lock}, the name of the lock. */
    private static Map<String, String> variables(LockDef lock, Map<String, String> given) {
        Map<String, String> all = new HashMap<>();
        if (given != null) {
            given.forEach((name, value) -> {
                if (name != null && value != null) {
                    all.put(name, value);
                }
            });
        }
        all.putIfAbsent("lock", lock.name());
        return Map.copyOf(all);
    }

    private static List<Step> fill(List<Step> steps, Map<String, String> variables) {
        return steps.stream().map(step -> step.with(variables)).toList();
    }

    private String safeRelease(List<Step> release) {
        try {
            return runner.runAllRegardless(release);
        } catch (RuntimeException e) {
            return e.getMessage();
        }
    }

    /**
     * The end of a switch: the GPU is loaded with {@code loaded} (null: unknown) and the card was granted for {@code need} (null: no card),
     * the holder of {@code held} counts, the queue goes on.
     */
    private void finish(State state, LockDef loaded, Map<String, String> variables, Held held, CardNeed need) {
        List<Runnable> after = new ArrayList<>();
        CardLeaseClient.Connection close;
        synchronized (state) {
            state.loaded = loaded;
            state.loadedNeed = loaded == null ? null : need;
            state.cardHolder = null;
            state.loadedVariables = loaded == null ? Map.of() : variables;
            state.switching = false;
            if (held != null) {
                state.active++;
            }
            close = settleDrop(state);
            admit(state, after);
            positions(state, after);
        }
        if (close != null) {
            close.close();
        }
        run(after);
    }

    private final class Held implements GpuLease {

        private final State state;
        private final LockDef lock;
        private final Map<String, String> variables;
        private final AtomicBoolean closed = new AtomicBoolean();

        Held(State state, LockDef lock, Map<String, String> variables) {
            this.state = state;
            this.lock = lock;
            this.variables = variables;
        }

        @Override
        public void reload() throws GpuException {
            if (closed.get()) {
                throw new GpuException("The lease was given back");
            }
            LockDef current = resolver.apply(lock.uuid());
            LockDef steps = current != null ? current : lock;
            log.info("GPU {}: reloading \"{}\"", state.gpuUuid, lock.name());
            safeRelease(fill(steps.release(), variables));
            runner.runAll(fill(steps.onSwitch(), variables));
        }

        @Override
        public void close() {
            if (closed.compareAndSet(false, true)) {
                List<Runnable> after = new ArrayList<>();
                synchronized (state) {
                    state.active--;
                    admit(state, after);
                    positions(state, after);
                }
                run(after);
            }
        }
    }
}
