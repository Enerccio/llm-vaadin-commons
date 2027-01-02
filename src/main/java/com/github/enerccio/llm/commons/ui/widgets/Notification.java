package com.github.enerccio.llm.commons.ui.widgets;

import com.flowingcode.vaadin.addons.fontawesome.FontAwesome.Solid;
import com.github.enerccio.llm.commons.utils.UiProblems;
import com.vaadin.flow.component.Component;
import com.vaadin.flow.component.button.Button;
import com.vaadin.flow.component.notification.NotificationVariant;
import com.vaadin.flow.component.orderedlayout.FlexComponent;
import com.vaadin.flow.component.orderedlayout.HorizontalLayout;
import org.springframework.web.util.HtmlUtils;

/**
 * The notifications of the application. The message is escaped unless {@code htmlEscape} is {@code false}; pass {@code false} only
 * for markup the code wrote itself, never for a text that holds anything a user, a model, a file or a server gave (an error message
 * of a server is one). Line breaks become {@code <br/>} either way.
 */
public class Notification extends com.vaadin.flow.component.notification.Notification {
    public static final int DURATION_DEFAULT = 6000;
    public static final int DURATION_LONGER = 10000;
    public static final int DURATION_INFINITE = 0;

    /** Shows a success notification, the message escaped. */
    public static void success(String message) {
        success(message, true);
    }

    /** Shows a success notification for the duration in milliseconds, the message escaped. */
    public static void success(String message, int duration) {
        success(message, duration, true);
    }

    /** Shows a success notification, the message escaped when {@code htmlEscape} is true. */
    public static void success(String message, boolean htmlEscape) {
        success(message, DURATION_DEFAULT, htmlEscape);
    }

    /** Shows a success notification for the duration, the message escaped when {@code htmlEscape} is true. */
    public static void success(String message, int duration, boolean htmlEscape) {
        notify(message, duration, htmlEscape, NotificationVariant.LUMO_SUCCESS);
    }

    /** Shows an error notification, the message escaped. */
    public static void error(String message) {
        error(message, DURATION_DEFAULT, true);
    }

    /** Shows an error notification for the duration in milliseconds, the message escaped. */
    public static void error(String message, int duration) {
        error(message, duration, true);
    }

    /** Shows an error notification, the message escaped when {@code htmlEscape} is true. */
    public static void error(String message, boolean htmlEscape) {
        error(message, DURATION_DEFAULT, htmlEscape);
    }

    /** Shows an error notification for the duration, the message escaped when {@code htmlEscape} is true. */
    public static void error(String message, int duration, boolean htmlEscape) {
        notify(message, duration, htmlEscape, NotificationVariant.LUMO_ERROR);
    }

    /** Shows a warning notification, the message escaped. */
    public static void warning(String message) {
        warning(message, true);
    }

    /** Shows a warning notification for the duration in milliseconds, the message escaped. */
    public static void warning(String message, int duration) {
        warning(message, duration, true);
    }

    /** Shows a warning notification, the message escaped when {@code htmlEscape} is true. */
    public static void warning(String message, boolean htmlEscape) {
        warning(message, DURATION_DEFAULT, htmlEscape);
    }

    /** Shows a warning notification for the duration, the message escaped when {@code htmlEscape} is true. */
    public static void warning(String message, int duration, boolean htmlEscape) {
        notify(message, duration, htmlEscape, NotificationVariant.LUMO_CONTRAST);
    }

    private static void notify(String message, int duration, boolean htmlEscape, NotificationVariant notificationVariant) {
        // what the user is told is what the help assistant can read back when they ask why something failed
        if (notificationVariant == NotificationVariant.LUMO_ERROR) {
            UiProblems.error(message);
        } else if (notificationVariant == NotificationVariant.LUMO_CONTRAST) {
            UiProblems.warning(message);
        }
        create(message, duration, htmlEscape, notificationVariant).open();
    }

    static com.vaadin.flow.component.notification.Notification create(String message, int duration, boolean htmlEscape, NotificationVariant notificationVariant) {
        com.vaadin.flow.component.notification.Notification notification = new com.vaadin.flow.component.notification.Notification();
        notification.addThemeVariants(notificationVariant);
        // an error stays until the user closes it: one that disappears before it is read is no help (the duration of an error is ignored)
        notification.setDuration(notificationVariant == NotificationVariant.LUMO_ERROR ? DURATION_INFINITE : duration);
        notification.add(getMessage(message, notification, htmlEscape));
        return notification;
    }

    private static Component getMessage(String message, com.vaadin.flow.component.notification.Notification notification, boolean htmlEscape) {
        if (htmlEscape)
            message = HtmlUtils.htmlEscape(message);

        message = message.replace("\n", "<br/>");

        HorizontalLayout layout = new HorizontalLayout();
        layout.add(new HtmlText(message));
        Button close = new Button(Solid.CLOSE.create());
        // a modal window opened after the notification makes the rest of the page inert, and the server drops the clicks on that: this one counts,
        // the notification is shown above the window
        close.getElement().addEventListener("click", event -> notification.close()).allowInert();
        layout.add(close);
        layout.setAlignItems(FlexComponent.Alignment.CENTER);

        return layout;
    }
}
