package com.github.enerccio.llm.commons.notifications;

import com.github.enerccio.llm.commons.domain.service.impl.NotificationServiceImpl;

/**
 * The notification service of the test context with the sources an application adds as built in (the way Marginalia does):
 * a generation, two with an automatic run and one more, listed before the platform's own.
 */
public class TestNotificationService extends NotificationServiceImpl {

    /** The application's main generation. */
    public static final String GENERATION = "generation";
    /** A source with an automatic run. */
    public static final String ANNOTATE = "annotate";
    /** Another source with an automatic run. */
    public static final String REDRAFT = "redraft";
    /** A source without one. */
    public static final String IMPERSONATE = "impersonate";

    @Override
    protected void registerBuiltIn() {
        registerBuiltIn(new Source(GENERATION, () -> "Generation"));
        registerBuiltIn(new Source(ANNOTATE, () -> "Annotate", true));
        registerBuiltIn(new Source(REDRAFT, () -> "Redraft", true));
        registerBuiltIn(new Source(IMPERSONATE, () -> "Impersonate"));
        super.registerBuiltIn();
    }
}
