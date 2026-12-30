package com.github.enerccio.llm.commons.domain.components;

import com.github.enerccio.llm.commons.domain.model.impl.AI;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;

import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.Callable;

/**
 * One replacement of a model by another in what the user stored ({@code ModelReplacementService}): the two models, and how a reference
 * to the old one becomes a reference to the new one, whether it is kept as an id or as a uuid. Whoever is asked to replace saves what it
 * changed and answers how many references that were.
 */
public final class ModelReplacement {

    private final AI from;
    private final AI to;
    private final Map<String, Object> shared = new HashMap<>();

    /** A replacement of {@code from} by {@code to}, both stored. */
    public ModelReplacement(AI from, AI to) {
        this.from = from;
        this.to = to;
    }

    /** The model that is replaced. */
    public AI getFrom() {
        return from;
    }

    /** The model that takes its place. */
    public AI getTo() {
        return to;
    }

    /** Whether it is the model that is replaced (null is not). */
    public boolean matches(AI ai) {
        return ai != null && ai.getId() != null && Objects.equals(ai.getId(), from.getId());
    }

    /** Whether it is the id of the model that is replaced (null is not). */
    public boolean matches(Long id) {
        return id != null && id.equals(from.getId());
    }

    /** Whether it is the uuid of the model that is replaced (null is not). */
    public boolean matches(String uuid) {
        return uuid != null && uuid.equals(from.getUuid());
    }

    /**
     * Replaces the references in a JSON tree, at any depth: the values of the members with one of the names that hold the uuid (a text)
     * or the id (a number) of the old model. Everything else stays as it is.
     *
     * @param json   the tree, changed in place; null is nothing
     * @param fields the names of the members that hold a model
     * @return how many references were replaced
     */
    public int replaceIn(JsonElement json, Collection<String> fields) {
        int count = 0;
        if (json instanceof JsonObject object) {
            for (Map.Entry<String, JsonElement> member : object.entrySet()) {
                JsonElement value = member.getValue();
                if (value instanceof JsonPrimitive primitive) {
                    if (fields.contains(member.getKey()) && isReference(primitive)) {
                        // a value of an existing member: the entry set may be changed this way while it is read
                        member.setValue(primitive.isString() ? new JsonPrimitive(to.getUuid()) : new JsonPrimitive(to.getId()));
                        count++;
                    }
                } else {
                    count += replaceIn(value, fields);
                }
            }
        } else if (json instanceof JsonArray array) {
            for (JsonElement element : array) {
                count += replaceIn(element, fields);
            }
        }
        return count;
    }

    private boolean isReference(JsonPrimitive value) {
        if (value.isString()) {
            return matches(value.getAsString());
        }
        return value.isNumber() && value.getAsDouble() == from.getId();
    }

    /**
     * What several that replace need, loaded once for the whole replacement: the first call with the key makes it.
     */
    @SuppressWarnings("unchecked")
    public <T> T once(String key, Callable<T> load) throws Exception {
        if (!shared.containsKey(key)) {
            shared.put(key, load.call());
        }
        return (T) shared.get(key);
    }
}
