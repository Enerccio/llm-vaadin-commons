package com.github.enerccio.llm.commons.loc;

/**
 * Base of a bundle: {@link #loadMessages()} fills the texts with {@link #setValue}.
 */
public abstract class LocalizationBundleBase extends TextBundleBase<L> implements LocalizationBundle {

    /** A bundle of the {@link L} keys. */
    protected LocalizationBundleBase() {
        super(L.class);
    }

}
