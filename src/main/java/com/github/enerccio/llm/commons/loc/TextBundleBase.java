package com.github.enerccio.llm.commons.loc;

import java.util.Collections;
import java.util.EnumMap;
import java.util.Map;

/**
 * Base of a {@link TextBundle}: {@link #loadMessages()} fills the texts with {@link #setValue}.
 */
public abstract class TextBundleBase<K extends Enum<K> & LocalizationKey> implements TextBundle<K> {

    private final Class<K> keys;
    private final Map<K, String> messages;

    /** A bundle of the keys of the enum. */
    protected TextBundleBase(Class<K> keys) {
        this.keys = keys;
        this.messages = new EnumMap<>(keys);
        loadMessages();
    }

    /** Sets the text of every key with {@link #setValue}. */
    protected abstract void loadMessages();

    /** Sets the text of the key. */
    protected void setValue(K key, String text) {
        messages.put(key, text);
    }

    @Override
    public Class<K> getKeys() {
        return keys;
    }

    @Override
    public String getValue(K key) {
        return messages.get(key);
    }

    @Override
    public Map<K, String> getMessages() {
        return Collections.unmodifiableMap(messages);
    }
}
