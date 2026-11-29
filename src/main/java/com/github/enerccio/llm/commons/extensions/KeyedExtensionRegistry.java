package com.github.enerccio.llm.commons.extensions;

import com.vaadin.flow.shared.Registration;

import java.util.*;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Function;

/**
 * A registry of things extensions (and the application) register under a key, each with its owner: one with the same key replaces the
 * old one and keeps its place, the order is the order of the first registration, and what an extension registered goes with it when it
 * is unloaded ({@link #unregisterAll}). Listeners are told after every change, on the thread that made it: a component that shows the
 * entries changes itself inside {@code ui.access} ({@link com.github.enerccio.llm.commons.utils.UIUtils#accessComponent}).
 *
 * @param <T> what is registered
 */
public abstract class KeyedExtensionRegistry<T> implements ExtensionRegistrations {

    private final Function<T, String> key;
    private final Map<String, T> entries = new LinkedHashMap<>();
    private final Map<String, String> owners = new HashMap<>();
    private final List<Runnable> listeners = new CopyOnWriteArrayList<>();

    /** @param key the key of an entry */
    protected KeyedExtensionRegistry(Function<T, String> key) {
        this.key = key;
    }

    /**
     * Adds the entry; one with the same key is replaced and keeps its place.
     *
     * @param owner who registers it: the symbolic name of the bundle of an extension, or a name of the application
     */
    public void register(String owner, T entry) {
        synchronized (this) {
            entries.put(key.apply(entry), entry);
            owners.put(key.apply(entry), owner);
        }
        changed();
    }

    /** Removes the entry with the key, if there is one. */
    public void unregister(String entryKey) {
        boolean removed;
        synchronized (this) {
            removed = entries.remove(entryKey) != null;
            owners.remove(entryKey);
        }
        if (removed) {
            changed();
        }
    }

    @Override
    public void unregisterAll(String owner) {
        boolean removed = false;
        synchronized (this) {
            for (String entryKey : new ArrayList<>(owners.keySet())) {
                if (Objects.equals(owner, owners.get(entryKey))) {
                    entries.remove(entryKey);
                    owners.remove(entryKey);
                    removed = true;
                }
            }
        }
        if (removed) {
            changed();
        }
    }

    /** The entries, in the order they were first registered. */
    public synchronized List<T> getEntries() {
        return List.copyOf(entries.values());
    }

    /** Told after every change, on the thread that made it. */
    public Registration addListener(Runnable listener) {
        listeners.add(listener);
        return () -> listeners.remove(listener);
    }

    private void changed() {
        for (Runnable listener : listeners) {
            try {
                listener.run();
            } catch (RuntimeException e) {
                // a component that is going away must not stop the others from being told
                org.slf4j.LoggerFactory.getLogger(getClass()).warn("A listener of {} failed: {}", getClass().getSimpleName(), e.getMessage(), e);
            }
        }
    }
}
