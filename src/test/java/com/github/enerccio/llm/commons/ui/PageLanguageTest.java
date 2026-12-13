package com.github.enerccio.llm.commons.ui;

import com.github.enerccio.llm.commons.bound.SessionPoint;
import com.github.enerccio.llm.commons.loc.Language;
import com.github.enerccio.llm.commons.loc.Localization;
import com.github.enerccio.llm.commons.test.PlatformUITestBase;
import com.vaadin.flow.component.UI;
import com.vaadin.flow.component.internal.PendingJavaScriptInvocation;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** The page carries the language of its interface: {@code <html lang>} and the UI's locale, set again only when it changes. */
class PageLanguageTest extends PlatformUITestBase {

    @Autowired
    private SessionPoint sessionPoint;

    @Autowired
    private Localization loc;

    private static List<String> langScripts() {
        return UI.getCurrent().getInternals().dumpPendingJavaScriptInvocations().stream()
                .map(PendingJavaScriptInvocation::getInvocation)
                .filter(invocation -> invocation.getExpression().contains("documentElement.lang"))
                .map(invocation -> String.valueOf(invocation.getParameters().getFirst()))
                .toList();
    }

    @Test
    void thePageTakesTheLanguageOfTheSessionAndItsSwitch() {
        UI ui = UI.getCurrent();
        sessionPoint.setLanguage(Language.of("ja"));

        PageLanguage.apply(ui, loc);

        assertThat(langScripts()).containsExactly("ja");
        assertThat(PageLanguage.applied(ui)).isEqualTo("ja");
        assertThat(ui.getLocale()).isEqualTo(loc.getLocale());
        assertThat(ui.getLocale().getLanguage()).isEqualTo("ja");

        PageLanguage.apply(ui, loc);
        assertThat(langScripts()).as("the same language is not sent again").isEmpty();

        sessionPoint.setLanguage(Language.of("sk"));
        PageLanguage.apply(ui, loc);
        assertThat(langScripts()).containsExactly("sk");
        assertThat(ui.getLocale().getLanguage()).isEqualTo("sk");
    }
}
