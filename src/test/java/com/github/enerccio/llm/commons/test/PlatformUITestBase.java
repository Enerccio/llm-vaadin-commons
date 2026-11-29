package com.github.enerccio.llm.commons.test;

import com.github.mvysny.kaributesting.v10.MockVaadin;
import com.github.mvysny.kaributesting.v10.Routes;
import com.github.enerccio.llm.commons.ui.widgets.HtmlText;
import com.github.mvysny.kaributesting.v10.LocatorJ;
import com.vaadin.flow.component.button.Button;
import com.vaadin.flow.component.notification.Notification;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;

import java.util.HashSet;
import java.util.List;

/**
 * The base of the tests of pages and dialogs: a {@link PlatformTestBase} with a mocked Vaadin session and page
 * ({@code MockVaadin} of Karibu-Testing, no browser), so a component can be built, opened, clicked and filled on the
 * server as in the application. Find components with Karibu's {@code LocatorJ} ({@code _get}, {@code _find},
 * {@code _click}, {@code _setValue}) or with {@link ComponentTree}.
 * <p>
 * No JavaScript runs: what a component does in the browser ({@code JavascriptLibrary}, CSS) is not tested here. Log in
 * before building a component that reads the user.
 */
public abstract class PlatformUITestBase extends PlatformTestBase {

    @BeforeEach
    void setUpVaadin() {
        MockVaadin.setup(routes());
    }

    /** The routes of the mocked application, none by default; a test that navigates gives its own. */
    protected Routes routes() {
        return new Routes(new HashSet<>(), new HashSet<>(), true);
    }

    @AfterEach
    void tearDownVaadin() {
        MockVaadin.tearDown();
    }

    /** The texts of the notifications that are open. */
    protected static List<String> notifications() {
        return LocatorJ._find(Notification.class).stream()
                .flatMap(notification -> ComponentTree.all(notification, HtmlText.class))
                .map(HtmlText::getText)
                .toList();
    }

    /** The button with the text, in the whole UI (the open dialogs too). */
    protected static Button button(String text) {
        return LocatorJ._get(Button.class, spec -> spec.withText(text));
    }
}
