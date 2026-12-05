package com.github.enerccio.llm.commons.ui.dialogs;

import com.flowingcode.vaadin.addons.fontawesome.FontAwesome.Solid;
import com.github.enerccio.llm.commons.CssStyles;
import com.github.enerccio.llm.commons.domain.security.service.AuthorizationCodeService;
import com.github.enerccio.llm.commons.loc.L;
import com.github.enerccio.llm.commons.loc.Localization;
import com.github.enerccio.llm.commons.protocol.auth.AuthProtocol;
import com.github.enerccio.llm.commons.ui.widgets.Notification;
import com.github.enerccio.llm.commons.utils.BuildInfo;
import com.github.enerccio.llm.commons.utils.UIUtils;
import com.vaadin.flow.component.UI;
import com.vaadin.flow.component.button.Button;
import com.vaadin.flow.component.button.ButtonVariant;
import com.vaadin.flow.component.dialog.Dialog;
import com.vaadin.flow.component.html.Span;
import com.vaadin.flow.router.Location;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Configurable;

import java.util.List;

/**
 * Allows a client of the OAuth authorization code grant (an MCP client: an agent's app or website) to use the application as the
 * user: the authorization request sent the browser to {@code /?authorize=<request>}, the user logged in, and this dialog says which
 * client it is and where it returns to. Allowing sends the browser back to the client with a code, denying with an error. The
 * application's main view opens it after the login with {@link #openIfAsked(Location)}; without an
 * {@link AuthorizationCodeService} bean it never opens.
 */
@Configurable
public class AuthorizationDialog extends Dialog {

    @Autowired
    private Localization loc;

    @Autowired
    private ObjectProvider<AuthorizationCodeService> authorizationCodeService;

    private final String requestId;
    private Span who;
    private Button allowButton;
    private Button denyButton;

    /** @param requestId the request of the link */
    public AuthorizationDialog(String requestId) {
        this.requestId = requestId;
    }

    /**
     * Opens the dialog when the location is the page an authorization request sends the browser to ({@code ?authorize=<request>}).
     *
     * @return whether it was opened
     */
    public static boolean openIfAsked(Location location) {
        List<String> values = location == null ? null
                : location.getQueryParameters().getParameters().get(AuthProtocol.AUTHORIZATION_PARAMETER);
        if (values == null || values.isEmpty()) {
            return false;
        }
        AuthorizationDialog dialog = new AuthorizationDialog(values.getFirst());
        dialog.create();
        dialog.open();
        return true;
    }

    /** Builds the content; call before {@link #open()}. */
    public void create() {
        setHeaderTitle(loc.getValue(L.LABEL_ALLOW_CLIENT));
        setWidth("min(32em, 95vw)");
        who = new Span();
        who.addClassName(CssStyles.HINT_TEXT);
        allowButton = new Button(loc.getValue(L.LABEL_APPROVE), Solid.CHECK.create(), e -> allow());
        allowButton.addThemeVariants(ButtonVariant.LUMO_PRIMARY);
        denyButton = new Button(loc.getValue(L.LABEL_DENY), Solid.BAN.create(), e -> deny());
        denyButton.addThemeVariants(ButtonVariant.LUMO_ERROR, ButtonVariant.LUMO_TERTIARY);
        add(who);
        getFooter().add(denyButton, allowButton);

        AuthorizationCodeService.Request request = request();
        if (request == null) {
            who.setText(loc.getValue(L.MSG_CLIENT_REQUEST_UNKNOWN));
            allowButton.setEnabled(false);
            denyButton.setEnabled(false);
            getFooter().add(new Button(loc.getValue(L.LABEL_CANCEL), e -> close()));
        } else {
            who.setText(String.format(loc.getValue(L.MSG_CLIENT_WANTS), request.clientName(), BuildInfo.current().getName(),
                    request.returnsTo()));
        }
    }

    private AuthorizationCodeService.Request request() {
        AuthorizationCodeService service = authorizationCodeService.getIfAvailable();
        return service == null ? null : service.find(requestId);
    }

    private void allow() {
        AuthorizationCodeService service = authorizationCodeService.getIfAvailable();
        if (service == null || service.find(requestId) == null) {
            Notification.warning(loc.getValue(L.MSG_CLIENT_REQUEST_UNKNOWN));
            close();
            return;
        }
        try {
            String location = service.approve(requestId);
            close();
            UI.getCurrent().getPage().setLocation(location);
        } catch (IllegalStateException | IllegalArgumentException | SecurityException e) {
            Notification.warning(e.getMessage());
        } catch (Exception e) {
            UIUtils.internalServerError(loc, e);
        }
    }

    private void deny() {
        AuthorizationCodeService service = authorizationCodeService.getIfAvailable();
        String location = service == null ? null : service.deny(requestId);
        close();
        if (location != null) {
            UI.getCurrent().getPage().setLocation(location);
        }
    }

    // for tests

    /** The line that says which client asks. */
    public Span getWho() {
        return who;
    }

    /** The button that allows the client. */
    public Button getAllowButton() {
        return allowButton;
    }
}
