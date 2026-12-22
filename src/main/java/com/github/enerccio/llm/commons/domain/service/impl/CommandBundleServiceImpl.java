package com.github.enerccio.llm.commons.domain.service.impl;

import com.github.enerccio.llm.commons.domain.model.impl.settings.AppSettings;
import com.github.enerccio.llm.commons.domain.security.AdminGuard;
import com.github.enerccio.llm.commons.domain.service.CommandBundleService;
import com.github.enerccio.llm.commons.domain.service.SettingService;
import com.github.enerccio.llm.commons.domain.service.command.CommandBundle;
import com.github.enerccio.llm.commons.domain.service.command.CommandDefinition;
import com.github.enerccio.llm.commons.domain.traits.CommonTx;
import com.github.enerccio.llm.commons.domain.traits.CommonTxReadOnly;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Predicate;

/**
 * The implementation of {@link CommandBundleService}: the bundles and the defaults added by extensions in memory, the
 * administrator's choices in {@link AppSettings#getCommandBundles()}.
 */
public class CommandBundleServiceImpl implements CommandBundleService {

    @Autowired
    private SettingService settingService;

    @Autowired
    private AdminGuard adminGuard;

    private final Map<String, CommandBundle> bundles = new LinkedHashMap<>();
    // by the id of the bundle, registered or not: an extension may load before the bundle is registered
    private final Map<String, List<Predicate<CommandDefinition>>> added = new ConcurrentHashMap<>();

    @Override
    public synchronized void registerBundle(CommandBundle bundle) {
        bundles.put(bundle.id(), bundle);
    }

    @Override
    public synchronized void unregisterBundle(String id) {
        bundles.remove(id);
    }

    @Override
    public synchronized List<CommandBundle> getBundles() {
        return new ArrayList<>(bundles.values());
    }

    @Override
    public synchronized CommandBundle getBundle(String id) {
        return id == null ? null : bundles.get(id);
    }

    @Override
    public void addDefaults(String bundleId, Predicate<CommandDefinition> defaults) {
        if (bundleId != null && defaults != null) {
            added.compute(bundleId, (_, list) -> {
                List<Predicate<CommandDefinition>> all = list == null ? new CopyOnWriteArrayList<>() : list;
                all.add(defaults);
                return all;
            });
        }
    }

    @Override
    public void removeDefaults(String bundleId, Predicate<CommandDefinition> defaults) {
        if (bundleId != null && defaults != null) {
            // the last one takes the id's list with it
            added.computeIfPresent(bundleId, (_, list) -> {
                list.remove(defaults);
                return list.isEmpty() ? null : list;
            });
        }
    }

    @Override
    public boolean isDefault(String bundleId, CommandDefinition definition) {
        CommandBundle bundle = getBundle(bundleId);
        if (bundle == null || definition == null) {
            return false;
        }
        if (bundle.defaults().test(definition)) {
            return true;
        }
        for (Predicate<CommandDefinition> extra : added.getOrDefault(bundleId, List.of())) {
            if (extra.test(definition)) {
                return true;
            }
        }
        return false;
    }

    @Override
    @CommonTxReadOnly
    public Predicate<CommandDefinition> members(String bundleId) throws Exception {
        if (getBundle(bundleId) == null) {
            return _ -> false;
        }
        JsonObject choices = choicesOf(settingService.findOrBlank(AppSettings.class, null), bundleId);
        Map<String, Boolean> chosen = new HashMap<>();
        if (choices != null) {
            for (Map.Entry<String, JsonElement> entry : choices.entrySet()) {
                if (entry.getValue().isJsonPrimitive() && entry.getValue().getAsJsonPrimitive().isBoolean()) {
                    chosen.put(entry.getKey(), entry.getValue().getAsBoolean());
                }
            }
        }
        return definition -> {
            if (definition == null) {
                return false;
            }
            Boolean choice = chosen.get(definition.commandName());
            return choice != null ? choice : isDefault(bundleId, definition);
        };
    }

    @Override
    @CommonTxReadOnly
    public Boolean getChoice(String bundleId, String commandName) throws Exception {
        JsonObject choices = choicesOf(settingService.findOrBlank(AppSettings.class, null), bundleId);
        JsonElement value = choices == null || commandName == null ? null : choices.get(commandName);
        return value != null && value.isJsonPrimitive() && value.getAsJsonPrimitive().isBoolean() ? value.getAsBoolean() : null;
    }

    @Override
    @CommonTx
    public void setChoice(String bundleId, String commandName, Boolean included) throws Exception {
        adminGuard.requireAdmin();
        if (bundleId == null || commandName == null) {
            return;
        }
        AppSettings app = settingService.getOrCreateApp(AppSettings.class);
        JsonObject all = app.getCommandBundles().deepCopy();
        JsonObject choices = all.has(bundleId) && all.get(bundleId).isJsonObject() ? all.getAsJsonObject(bundleId) : new JsonObject();
        if (included == null) {
            choices.remove(commandName);
        } else {
            choices.add(commandName, new JsonPrimitive(included));
        }
        if (choices.isEmpty()) {
            all.remove(bundleId);
        } else {
            all.add(bundleId, choices);
        }
        // a new object: the extended attributes are written on save
        app.setCommandBundles(all);
        settingService.save(app);
    }

    private static JsonObject choicesOf(AppSettings app, String bundleId) {
        if (app == null || bundleId == null) {
            return null;
        }
        JsonElement element = app.getCommandBundles().get(bundleId);
        return element != null && element.isJsonObject() ? element.getAsJsonObject() : null;
    }
}
