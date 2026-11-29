package com.github.enerccio.llm.commons.utils;

import com.github.enerccio.llm.commons.Configuration;
import com.github.enerccio.llm.commons.CssStyles;
import com.github.enerccio.llm.commons.UIConstants;
import com.github.enerccio.llm.commons.domain.service.InferenceErrors;
import com.github.enerccio.llm.commons.domain.service.LockedException;
import com.github.enerccio.llm.commons.loc.L;
import com.github.enerccio.llm.commons.loc.Localization;
import com.github.enerccio.llm.commons.ui.JavascriptLibrary;
import com.github.enerccio.llm.commons.ui.dialogs.ErrorDialog;
import com.github.enerccio.llm.commons.ui.widgets.Notification;
import com.vaadin.flow.component.Component;
import com.vaadin.flow.component.ItemLabelGenerator;
import com.vaadin.flow.component.UI;
import com.vaadin.flow.component.UIDetachedException;
import com.vaadin.flow.component.combobox.ComboBox;
import com.vaadin.flow.component.dialog.Dialog;
import com.vaadin.flow.component.grid.Grid;
import com.vaadin.flow.component.html.Span;
import com.vaadin.flow.component.icon.Icon;
import com.vaadin.flow.component.icon.VaadinIcon;
import com.vaadin.flow.component.orderedlayout.FlexComponent;
import com.vaadin.flow.component.orderedlayout.FlexComponent.Alignment;
import com.vaadin.flow.component.orderedlayout.HorizontalLayout;
import com.vaadin.flow.component.orderedlayout.VerticalLayout;
import com.vaadin.flow.component.tabs.Tab;
import com.vaadin.flow.data.binder.ErrorLevel;
import com.vaadin.flow.data.binder.ValidationException;
import com.vaadin.flow.data.binder.ValidationResult;
import com.vaadin.flow.dom.Element;
import com.vaadin.flow.server.VaadinRequest;
import com.vaadin.flow.server.VaadinService;
import jakarta.servlet.http.Cookie;
import org.apache.commons.lang3.StringUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.vaadin.firitin.layouts.VTabSheet;

import java.math.BigDecimal;
import java.text.NumberFormat;
import java.text.SimpleDateFormat;
import java.util.*;
import java.util.function.Function;
import java.util.regex.Pattern;

/** Helpers of the UI: errors, empty layouts, column headers, cookies, labels of items. */
public class UIUtils {

    /** The screens narrower than this (in pixels) get the phone workspace. */
    public static final int PHONE_MAX_WIDTH_PX = 768;

    private static final Logger log = LoggerFactory.getLogger(UIUtils.class);

    /**
     * Sets the text of a component only when it differs from what it shows. A screen that polls and sets the same text every
     * time replaces the text node in the browser, which drops the selection the user was copying.
     */
    public static void setTextIfChanged(com.vaadin.flow.component.HasText component, String text) {
        String wanted = text == null ? "" : text;
        if (!wanted.equals(component.getText())) {
            component.setText(wanted);
        }
    }

    private static final ThreadLocal<SimpleDateFormat> simpleDateFormat = ThreadLocal.withInitial(() -> new SimpleDateFormat("dd.MM.yyyy HH:mm:ss"));

    /**
     * Address of the client of the current request, null outside of one. {@code X-Forwarded-For} is only read when the
     * connection comes from one of the configured trusted proxies, see {@link ClientAddressResolver}.
     */
    public static String clientAddress(Configuration configuration) {
        VaadinRequest request = VaadinService.getCurrentRequest();
        if (request == null) {
            return null;
        }
        return configuration.getClientAddressResolver().resolve(request.getRemoteAddr(), request.getHeader("X-Forwarded-For"));
    }

    /** Logs the error and shows it in an error dialog. */
    public static void showError(String errorMessage, Throwable cause) {
        log.error(errorMessage, cause);
        UiProblems.exception(errorMessage, cause);

        ErrorDialog errorDialog = new ErrorDialog(errorMessage, cause);

        errorDialog.open(true);
    }

    /**
     * Failure of a request to an inference provider: a notification with what to fix, an error dialog when it is
     * not a provider failure.
     */
    public static void inferenceError(Localization loc, Throwable cause) {
        String description = InferenceErrors.describe(loc, cause);
        if (description == null) {
            internalServerError(loc, cause);
            return;
        }
        log.warn("Inference request failed: {}", cause.getMessage());
        UiProblems.inference(description, cause);
        Notification.error(description, Notification.DURATION_LONGER);
    }

    /**
     * Shows an unexpected failure in an error dialog; a {@link LockedException} in the causes is a warning that the object is busy instead.
     */
    public static void internalServerError(Localization loc, Throwable cause) {
        for (Throwable t = cause; t != null && t.getCause() != t; t = t.getCause()) {
            if (t instanceof LockedException locked) {
                // not a fault: a run works on it (a generation) or an agent holds the object, the user has
                // to wait, or pause or stop it
                Notification.warning(locked.describe(loc));
                return;
            }
        }
        log.error(loc.getValue(L.ERROR_INTERNAL_SERVER_ERROR), cause);
        UiProblems.exception(loc.getValue(L.ERROR_INTERNAL_SERVER_ERROR), cause);

        ErrorDialog errorDialog = new ErrorDialog(loc.getValue(L.ERROR_INTERNAL_SERVER_ERROR), cause);

        errorDialog.open(true);
    }

    /**
     * Runs a change of a component that may belong to another user's session (e.g. from an extension unload) while
     * that session is locked, through {@code ui.access(...)}; directly when the component is not attached to a UI.
     * A UI that was detached in the meantime (closed tab, expired session) is skipped: the component is gone with it.
     */
    public static void accessComponent(Component component, Runnable change) {
        component.getUI().ifPresentOrElse(ui -> {
            try {
                ui.access(() -> {
                    try {
                        change.run();
                    } catch (Exception e) {
                        log.error(e.getMessage(), e);
                    }
                });
            } catch (UIDetachedException e) {
                log.debug("UI already detached, skipping component change");
            }
        }, change);
    }

    /** An empty component. */
    public static Component voidComponent() {
        return new Span("");
    }

    /** An empty component of the size, {@code null} keeps a dimension unset. */
    public static Component voidComponent(String height, String width) {
        Span label = new Span("");

        if (height != null)
            label.setHeight(height);

        if (width != null)
            label.setWidth(width);

        return label;
    }

    /** Adds a disabled tab with a vertical line that separates the tabs around it. */
    public static void addTabDelimiter(VTabSheet tabs) {
        Tab delim = tabs.addTab("", voidComponent());
        delim.setEnabled(false);
        delim.add(VaadinIcon.LINE_V.create());
    }

    /** Sets the tooltip ({@code title}) of the component. */
    public static void addTooltip(Component component, String text) {
        component.getElement().setAttribute("title", text);
    }

    /** Sets the header of the column to the text, aligned. */
    public static void setColumnHeader(Grid.Column<?> column, String text, Alignment alignment) {
        Span label = new Span(text);

        VerticalLayout layout = new VerticalLayout();
        layout.setSizeFull();
        layout.setSpacing(false);
        layout.setMargin(false);
        layout.setPadding(false);
        label.add(label);
        layout.setHorizontalComponentAlignment(alignment, label);

        column.setHeader(layout);
    }

    /** Sets the header of the column to the icon, aligned. */
    public static void setColumnHeader(Grid.Column<?> column, Icon icon, Alignment alignment) {
        VerticalLayout layout = new VerticalLayout();
        layout.setSizeFull();
        layout.setSpacing(false);
        layout.setMargin(false);
        layout.setPadding(false);
        layout.add(icon);
        layout.setHorizontalComponentAlignment(alignment, icon);

        column.setHeader(layout);
    }

    /** The icon in the size of a table row. */
    public static Icon createTableIcon(VaadinIcon vaadinIcon) {
        Icon icon = vaadinIcon.create();
        icon.setSize("16px");

        return icon;
    }

    /** The messages of the validation errors, separated by commas. */
    public static String validationToMessage(ValidationException ve) {
        List<ValidationResult> errors = ve.getValidationErrors();
        List<String> messages = new ArrayList<>();
        for (ValidationResult vr : errors) {
            String message = vr.getErrorMessage();
            messages.add(message);
        }
        return String.join(", ", messages);
    }

    /** Shows the validation errors in a notification. */
    public static void showValidationErrors(Localization loc, ValidationException ve) {
        String msg = UIUtils.validationToMessage(ve);
        String text = StringUtils.isBlank(msg)
                ? loc.getValue(L.MSG_VALIDATION_FAILED_CANT_SAVE)
                : loc.getValue(L.MSG_VALIDATION_FAILED_CANT_SAVE_EXT) + msg;
        UiProblems.validation(text);
        Notification.warning(text);
    }

    /** A validation exception with one error, the text. */
    public static ValidationException simpleValidationError(String error) {
        return new ValidationException(Collections.emptyList(),
                Collections.singletonList(new ValidationResult() {
                    @Override
                    public String getErrorMessage() {
                        return error;
                    }

                    @Override
                    public Optional<ErrorLevel> getErrorLevel() {
                        return Optional.empty();
                    }
                }));
    }

    /** A vertical layout without spacing, margin and padding. */
    public static VerticalLayout createEmptyVerticalLayout() {
        VerticalLayout layout = new VerticalLayout();
        layout.setSpacing(false);
        layout.setMargin(false);
        layout.setPadding(false);

        return layout;
    }

    /** A horizontal layout without spacing, margin and padding. */
    public static HorizontalLayout createEmptyHorizontalLayout() {
        HorizontalLayout layout = new HorizontalLayout();
        layout.setSpacing(false);
        layout.setMargin(false);
        layout.setPadding(false);

        return layout;
    }

    /** The number with two decimals, {@code null} for {@code null}. */
    public static String convertDoubleToHuman(Double number) {
        if (number == null)
            return null;

        BigDecimal decimal = new BigDecimal(number);
        decimal = decimal.setScale(2, BigDecimal.ROUND_HALF_DOWN);
        return decimal.toPlainString();
    }

    /** The number formatted for the locale, {@code null} for {@code null}. */
    public static String formatNumber(Number num, Locale locale) {
        if (num == null)
            return null;

        NumberFormat numberFormat = NumberFormat.getNumberInstance(locale);
        return numberFormat.format(num);
    }

    /** The component centered in a horizontal layout. */
    public static Component centerComponent(Component component) {
        HorizontalLayout layout = createEmptyHorizontalLayout();
        layout.add(component);
        layout.setJustifyContentMode(FlexComponent.JustifyContentMode.CENTER);

        return layout;
    }

    /** Reads the position and the size of the element in the browser and gives them to the callback. */
    public static void getPositionAndSizeOfElement(Element element, PositionSizeCallback callback) {
        JavascriptLibrary.getPositionAndSize(element).then(data -> {
            String serializedData = data.asString();
            String[] items = serializedData.split(Pattern.quote(";"));

            PositionSizeInformation information = new PositionSizeInformation();
            information.x = Double.parseDouble(items[0]);
            information.y = Double.parseDouble(items[1]);
            information.w = Double.parseDouble(items[2]);
            information.h = Double.parseDouble(items[3]);

            callback.callback(information);
        });
    }

    /** The number of pixels of a CSS value in {@code px}, -1 for another unit. */
    public static int parsePositionFromPixels(String position) {
        if (position.endsWith("px")) {
            return Integer.parseInt(position.substring(0, position.lastIndexOf("px")).trim());
        }
        return -1;
    }

    /**
     * Whether the user's screen is a phone: the same width the application picks its phone workspace by. False where the
     * size is not known (no browser yet).
     */
    public static boolean isPhone() {
        UI ui = UI.getCurrent();
        if (ui == null) {
            return false;
        }
        com.vaadin.flow.component.page.ExtendedClientDetails details = ui.getPage().getExtendedClientDetails();
        // the width is 0 or less while the browser has not told it
        return details != null && details.getBodyClientWidth() > 0 && details.getBodyClientWidth() < PHONE_MAX_WIDTH_PX;
    }

    /**
     * On a phone the dialog fills the screen (and has no rounded corners or margin, like a phone window); elsewhere
     * it is left as it is.
     *
     * @param fullHeight whether the dialog is as high as the screen too, for a dialog with a transcript or a table that wants room
     */
    public static void fitPhone(Dialog dialog, boolean fullHeight) {
        if (!isPhone()) {
            return;
        }
        dialog.addClassName(CssStyles.PHONE_DIALOG);
        dialog.setWidth("100%");
        dialog.setMaxWidth("100%");
        if (fullHeight) {
            dialog.setHeight("100%");
        }
    }

    /**
     * Repositions dialog to be offset off from other dialog depending on if it will overflow or not.
     * @param dialog
     * @param x
     * @param y
     * @param widthInfo
     * @param heightInfo
     * @return true if it could be done, false if not (width, height -1 etc)
     */
    public static boolean repositionDialog(Dialog dialog, int x, int y, int widthInfo, int heightInfo) {
        if (widthInfo <= 0 || heightInfo <= 0)
            return false;

        UI ui = UI.getCurrent();
        ui.getPage().retrieveExtendedClientDetails(extendedClientDetails -> {
            boolean invertLeft = (x + widthInfo + UIConstants.DIALOG_POSITION_OFFSET_PX) > extendedClientDetails.getBodyClientWidth();
            boolean invertTop = (y + heightInfo + UIConstants.DIALOG_POSITION_OFFSET_PX) > extendedClientDetails.getBodyClientHeight();
            int leftPos = invertLeft ? x - UIConstants.DIALOG_POSITION_OFFSET_PX : x + UIConstants.DIALOG_POSITION_OFFSET_PX;
            if (leftPos >= 0)
                dialog.setLeft(leftPos + "px");
            int topPos = invertTop ? y - UIConstants.DIALOG_POSITION_OFFSET_PX : y + UIConstants.DIALOG_POSITION_OFFSET_PX;
            if (topPos >= 0)
                dialog.setTop(topPos + "px");
        });
        dialog.setWidth(widthInfo + "px");
        dialog.setHeight(heightInfo + "px");
        return true;
    }

    /**
     * If LUMO theme is used and you want East anchor, add +25 to offsetY, see more {@link Dialog#setLeft(String)}
     * @param dialog
     * @param anchor
     * @param offsetX
     * @param offsetY
     * @param width
     * @param height
     */
    public static void moveDialogToEdge(Dialog dialog, Anchor anchor, int offsetX, int offsetY, int width, int height) {
        if (anchor == Anchor.NorthWest) {
            dialog.setLeft(offsetX + "px");
            dialog.setTop(offsetY + "px");
        } else {
            UI.getCurrent().getPage().retrieveExtendedClientDetails(extendedClientDetails -> {
                switch (anchor) {
                    case NorthEast -> {
                        dialog.setLeft((extendedClientDetails.getBodyClientWidth() - (width + offsetX)) + "px");
                        dialog.setTop(offsetY + "px");
                    }
                    case SouthWest -> {
                        dialog.setLeft(offsetX + "px");
                        dialog.setTop((extendedClientDetails.getBodyClientHeight() - (offsetY + height)) + "px");
                    }
                    case SouthEast -> {
                        dialog.setLeft((extendedClientDetails.getBodyClientWidth() - (width + offsetX)) + "px");
                        dialog.setTop((extendedClientDetails.getBodyClientHeight() - (offsetY + height)) + "px");
                    }
                }
            });
        }
    }

    /** Sets a cookie of the request's context path that does not expire. */
    public static void setCookieValue(String name, String value) {
        setCookieValue(name, value, Integer.MAX_VALUE);
    }

    /** A label generator that gives an empty text for a {@code null} label. */
    public static <T> ItemLabelGenerator<T> wrapNull(Function<T, String> function) {
        return wrapNull(function, "");
    }

    /** A label generator that gives the default text for a {@code null} label. */
    public static <T> ItemLabelGenerator<T> wrapNull(Function<T, String> function,
                                                     String defaultValue) {
        if (defaultValue == null) throw new NullPointerException();
        return v -> {
            String text = function.apply(v);
            return Objects.toString(text, defaultValue);
        };
    }

    /**
     * A label generator that gives the label of the first function, the one of the second when it is {@code null}, and an empty text for a
     * {@code null} item.
     */
    public static <T> ItemLabelGenerator<T> selectFirstNonNull(Function<T, String> function, Function<T, String> function2) {
        return v -> {
            if (v == null) {
                return "";
            }

            String text = function.apply(v);
            if (text == null) {
                text = function2.apply(v);
            }
            return Objects.toString(text, "");
        };
    }

    /** Sets a cookie of the request's context path with the maximal age in seconds. */
    public static void setCookieValue(String name, String value, int maxAge) {
        Cookie cookie = getCookie(name);

        if (cookie == null)
            cookie = new Cookie(name, value);
        else
            cookie.setValue(value);

        cookie.setPath(VaadinService.getCurrentRequest().getContextPath());
        cookie.setMaxAge(maxAge);
        VaadinService.getCurrentResponse().addCookie(cookie);
    }

    /** The value of the cookie of the current request, {@code null} when there is none. */
    public static String getCookieValue(String name) {
        Cookie cookie = getCookie(name);

        return cookie == null ? null : cookie.getValue();
    }

    /** The cookie of the current request, {@code null} when there is none. */
    public static Cookie getCookie(String name) {
        Cookie[] cookies = VaadinService.getCurrentRequest().getCookies();
        if (cookies == null) {
            // the request carries no cookies at all
            return null;
        }

        for (Cookie cookie : cookies) {
            if (name.equals(cookie.getName())) {
                return cookie;
            }
        }

        return null;
    }

    /** Makes the overlay of the combo box wide enough for the longest item. */
    public static void setupComboBoxOverlayWidth(ComboBox<?> comboBox, List<String> items) {
        int max = 0;
        for (String item : items)
            if (item.length() > max)
                max = item.length();

        String width = (max * 8) + "px";

        comboBox.getStyle().set("--vaadin-combo-box-overlay-width", width);
    }

    /** A menu item content with the icon and the text. */
    public static Component menuItemWithIcon(Icon icon, String text) {
        Span span = new Span(text);
        span.setWidthFull();
        HorizontalLayout horizontalLayout = new HorizontalLayout(icon, span);
        horizontalLayout.setWidthFull();
        horizontalLayout.expand(span);
        return horizontalLayout;
    }

    /** A corner of an element. */
    public enum Anchor {
        NorthEast, NorthWest, SouthWest, SouthEast
    }

    /** Receives the position and the size of an element. */
    public interface PositionSizeCallback {

        /** Called with the position and the size. */
        void callback(PositionSizeInformation information);

    }

    /** The position and the size of an element in pixels. */
    public static class PositionSizeInformation {

        public double x, y, w, h;

    }
}
