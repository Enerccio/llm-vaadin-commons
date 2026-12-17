package com.github.enerccio.llm.commons.ui;

import com.github.enerccio.llm.commons.loc.Language;
import com.github.enerccio.llm.commons.loc.Localization;
import com.vaadin.flow.component.ComponentUtil;
import com.vaadin.flow.component.UI;
import com.vaadin.flow.server.VaadinRequest;
import com.vaadin.flow.server.VaadinService;
import com.vaadin.flow.server.VaadinServlet;
import jakarta.servlet.ServletContext;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.context.support.WebApplicationContextUtils;

import java.util.Collections;
import java.util.Enumeration;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

/**
 * Keeps the page in the language of its interface: {@code <html lang>} (screen readers, the browser's spell check, CSS
 * hyphenation) and the {@code Locale} of the UI (Vaadin's date pickers and number formats). {@link PageLanguageInitListener}
 * applies it to every UI after each navigation; the login page takes the browser's language and the login the user's.
 */
public final class PageLanguage {

    /** The code of the language the page was last given, kept on the UI. */
    private static final String APPLIED = "llmc-page-language";

    private PageLanguage() {
    }

    /** Gives the page the current language of the session. */
    public static void apply(UI ui, Localization loc) {
        apply(ui, loc.getCurrentLanguage(), loc.getLocale());
    }

    /** Gives the page the language and the locale, each only when it changed. */
    public static void apply(UI ui, Language language, Locale locale) {
        if (ui == null || language == null) {
            return;
        }
        if (locale != null && !locale.equals(ui.getLocale())) {
            ui.setLocale(locale);
        }
        if (!Objects.equals(ComponentUtil.getData(ui, APPLIED), language.code())) {
            ComponentUtil.setData(ui, APPLIED, language.code());
            JavascriptLibrary.setDocumentLanguage(ui.getPage(), language.code());
        }
    }

    /**
     * Before a login: gives a session without a language the first language of the browser (its {@code Accept-Language})
     * that has a bundle, then the page that language. A session that has a language keeps it.
     */
    public static void applyBrowserLanguage(UI ui, Localization loc) {
        VaadinRequest request = VaadinService.getCurrentRequest();
        if (request != null) {
            Enumeration<Locale> locales = request.getLocales();
            loc.applyBrowserLanguage(locales == null ? List.of() : Collections.list(locales));
        }
        apply(ui, loc);
    }

    /** The code of the language the page was given, null before any. */
    public static String applied(UI ui) {
        return (String) ComponentUtil.getData(ui, APPLIED);
    }

    /** Gives the page the current language when the application's Spring context is there (not in a mocked servlet). */
    static void sync(UI ui) {
        VaadinServlet servlet = VaadinServlet.getCurrent();
        ServletContext servletContext = servlet == null ? null : servlet.getServletContext();
        WebApplicationContext context = servletContext == null ? null
                : WebApplicationContextUtils.getWebApplicationContext(servletContext);
        if (context == null) {
            return;
        }
        apply(ui, context.getBean(Localization.class));
    }
}
