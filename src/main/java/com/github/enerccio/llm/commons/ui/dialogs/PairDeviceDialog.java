package com.github.enerccio.llm.commons.ui.dialogs;

import com.flowingcode.vaadin.addons.fontawesome.FontAwesome.Solid;
import com.github.enerccio.llm.commons.CssStyles;
import com.github.enerccio.llm.commons.domain.security.service.ApiAccessService;
import com.github.enerccio.llm.commons.domain.security.service.DeviceAuthorizationService;
import com.github.enerccio.llm.commons.loc.L;
import com.github.enerccio.llm.commons.loc.Localization;
import com.github.enerccio.llm.commons.protocol.auth.PairingLink;
import com.github.enerccio.llm.commons.ui.main.OAuthServlet;
import com.github.enerccio.llm.commons.ui.widgets.Notification;
import com.github.enerccio.llm.commons.utils.BuildInfo;
import com.github.enerccio.llm.commons.utils.UIUtils;
import com.google.zxing.BarcodeFormat;
import com.google.zxing.EncodeHintType;
import com.google.zxing.WriterException;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.qrcode.QRCodeWriter;
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel;
import com.vaadin.flow.component.UI;
import com.vaadin.flow.component.button.Button;
import com.vaadin.flow.component.button.ButtonVariant;
import com.vaadin.flow.component.dialog.Dialog;
import com.vaadin.flow.component.html.Image;
import com.vaadin.flow.component.html.Span;
import com.vaadin.flow.component.orderedlayout.FlexComponent;
import com.vaadin.flow.component.orderedlayout.VerticalLayout;
import com.vaadin.flow.component.textfield.TextField;
import com.vaadin.flow.data.value.ValueChangeMode;
import com.vaadin.flow.server.VaadinRequest;
import com.vaadin.flow.shared.Registration;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Configurable;

import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.URI;
import java.util.Base64;
import java.util.Locale;
import java.util.Map;

/**
 * Pairs a device without a code to type: the dialog shows a QR code of the {@link PairingLink} ({@code <application id>://pair?...}),
 * which the device's camera opens in the application's client. The client asks for codes with the offer
 * ({@link DeviceAuthorizationService#createOffer}), and this dialog, which polls for such a device, shows the name the device gave
 * in place of the code and asks the user to approve or deny it: the device gets its tokens only when the user approves (the
 * approval is the user's own, so it runs here, not on the request of the device). The offer lives while the dialog is open, and for
 * ten minutes at most.
 */
@Configurable
public class PairDeviceDialog extends Dialog {

    private static final int POLL_MILLIS = 1500;
    private static final int QR_SIZE = 280;

    @Autowired
    private Localization loc;

    @Autowired
    private DeviceAuthorizationService deviceAuthorizationService;

    @Autowired
    private ApiAccessService apiAccessService;

    private final Runnable onApproved;
    private String offer;
    private TextField serverField;
    private Span serverHelp;
    private Image qr;
    private TextField link;
    private Span status;
    private Registration poll;
    private String contextPath;
    private Button approveButton;
    private Button denyButton;
    /** The user code of the device the dialog asks about, null while it waits for one. */
    private String waitingCode;

    /** @param onApproved called after the device is connected (the list of devices refreshes), may be null */
    public PairDeviceDialog(Runnable onApproved) {
        this.onApproved = onApproved;
    }

    /** Builds the content and makes the offer; call before {@link #open()}. */
    public void create() {
        setHeaderTitle(loc.getValue(L.LABEL_PAIR_DEVICE));
        setWidth("min(26em, 95vw)");
        offer = deviceAuthorizationService.createOffer();

        Span help = new Span(String.format(loc.getValue(L.HELP_PAIR_DEVICE), BuildInfo.current().getName()));
        help.addClassName(CssStyles.HINT_TEXT);
        qr = new Image();
        qr.setWidth(QR_SIZE + "px");
        qr.setHeight(QR_SIZE + "px");
        qr.addClassName(CssStyles.PAIR_QR);
        serverField = new TextField(loc.getValue(L.LABEL_DEVICE_SERVER));
        serverField.setHelperText(loc.getValue(L.HELP_DEVICE_SERVER));
        serverField.setWidthFull();
        serverField.setValueChangeMode(ValueChangeMode.LAZY);
        serverField.addValueChangeListener(e -> update());
        serverHelp = new Span();
        serverHelp.addClassName(CssStyles.TEXT_ERROR);
        link = new TextField(loc.getValue(L.LABEL_PAIRING_LINK));
        link.setReadOnly(true);
        link.setWidthFull();
        status = new Span(loc.getValue(L.MSG_DEVICE_WAITING));
        status.addClassName(CssStyles.HINT_TEXT);

        VerticalLayout content = new VerticalLayout(help, serverField, serverHelp, qr, status, link);
        content.setPadding(false);
        content.setAlignItems(FlexComponent.Alignment.CENTER);
        add(content);
        approveButton = new Button(loc.getValue(L.LABEL_APPROVE), Solid.CHECK.create(), e -> approve());
        approveButton.addThemeVariants(ButtonVariant.LUMO_PRIMARY);
        approveButton.setVisible(false);
        denyButton = new Button(loc.getValue(L.LABEL_DENY), Solid.BAN.create(), e -> deny());
        denyButton.addThemeVariants(ButtonVariant.LUMO_ERROR, ButtonVariant.LUMO_TERTIARY);
        denyButton.setVisible(false);
        Button close = new Button(loc.getValue(L.LABEL_CLOSE), e -> close());
        getFooter().add(denyButton, close, approveButton);

        String server = defaultServer();
        serverField.setValue(server);
        update();
        followBrowser(server);
        addOpenedChangeListener(e -> {
            if (e.isOpened()) {
                startPolling();
            } else {
                stopPolling();
            }
        });
    }

    /** The server as the device should reach it: the public address of the configuration, else the one the browser used. */
    private String defaultServer() {
        String publicUrl = apiAccessService.configuration().getPublicUrl();
        if (StringUtils.isNotBlank(publicUrl)) {
            return StringUtils.removeEnd(publicUrl, "/");
        }
        VaadinRequest request = VaadinRequest.getCurrent();
        String host = request == null ? null : request.getHeader("Host");
        if (host == null) {
            return "";
        }
        contextPath = request.getContextPath();
        return OAuthServlet.scheme(request.isSecure() ? "https" : "http", request.getHeader("X-Forwarded-Proto")) + "://" + host
                + contextPath;
    }

    /**
     * Takes the address from the browser's own location when it differs: behind a proxy that ends TLS the server sees {@code http}
     * (and maybe another host), and a device sent to {@code http} meets a redirect that turns its POSTs into GETs. Not when the
     * configuration has a public address, nor after the user changed the field.
     */
    private void followBrowser(String server) {
        UI ui = UI.getCurrent();
        if (ui == null || contextPath == null) {
            return;
        }
        ui.getPage().fetchCurrentURL(url -> {
            String browser = browserServer(url, contextPath);
            if (browser != null && !browser.equals(server) && server.equals(serverField.getValue())) {
                serverField.setValue(browser);
            }
        });
    }

    /** The server of a page's address: its scheme, host, port and the context path; null for anything but http(s). */
    static String browserServer(java.net.URL url, String contextPath) {
        if (url == null || !(url.getProtocol().equals("http") || url.getProtocol().equals("https")) || url.getHost().isEmpty()) {
            return null;
        }
        return url.getProtocol() + "://" + url.getAuthority() + StringUtils.removeEnd(StringUtils.defaultString(contextPath), "/");
    }

    private void update() {
        String server = StringUtils.removeEnd(StringUtils.strip(serverField.getValue()), "/");
        String url = link(server, offer);
        link.setValue(url);
        serverHelp.setText(reachable(server) ? "" : String.format(loc.getValue(L.HELP_DEVICE_SERVER_LOCAL), hostOf(server)));
        try {
            qr.setSrc("data:image/png;base64," + Base64.getEncoder().encodeToString(png(url)));
        } catch (WriterException | IOException e) {
            UIUtils.internalServerError(loc, e);
        }
    }

    /** {@code <application id>://pair?server=<address>&offer=<secret>}. */
    static String link(String server, String offer) {
        return new PairingLink(PairingLink.schemeOf(BuildInfo.current().getId()), StringUtils.defaultIfBlank(server, "-"), offer)
                .toString();
    }

    /** Whether a device can reach the address: it is not this machine's own. */
    static boolean reachable(String server) {
        String host = hostOf(server);
        return !host.isEmpty() && !host.equals("localhost") && !host.equals("127.0.0.1") && !host.equals("[::1]")
                && !host.endsWith(".localhost");
    }

    private static String hostOf(String server) {
        try {
            String host = URI.create(server.contains("://") ? server : "http://" + server).getHost();
            return host == null ? "" : host.toLowerCase(Locale.ROOT);
        } catch (IllegalArgumentException e) {
            return "";
        }
    }

    static byte[] png(String text) throws WriterException, IOException {
        BitMatrix matrix = new QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, QR_SIZE, QR_SIZE,
                Map.of(EncodeHintType.ERROR_CORRECTION, ErrorCorrectionLevel.M, EncodeHintType.MARGIN, 1));
        BufferedImage image = new BufferedImage(matrix.getWidth(), matrix.getHeight(), BufferedImage.TYPE_INT_RGB);
        for (int x = 0; x < matrix.getWidth(); x++) {
            for (int y = 0; y < matrix.getHeight(); y++) {
                image.setRGB(x, y, matrix.get(x, y) ? 0x000000 : 0xFFFFFF);
            }
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        javax.imageio.ImageIO.write(image, "png", out);
        return out.toByteArray();
    }

    private void startPolling() {
        UI ui = UI.getCurrent();
        if (ui == null) {
            return;
        }
        ui.setPollInterval(POLL_MILLIS);
        poll = ui.addPollListener(e -> check());
    }

    private void stopPolling() {
        UI ui = UI.getCurrent();
        if (poll != null) {
            poll.remove();
            poll = null;
            if (ui != null) {
                ui.setPollInterval(-1);
            }
        }
        deviceAuthorizationService.forgetOffer(offer);
    }

    /**
     * Looks for the device that came with the offer: when there is one, the dialog names it in place of the code and offers to
     * approve or deny it; when it is gone again (it gave up, its codes expired), the code is back.
     */
    void check() {
        DeviceAuthorizationService.Request request = deviceAuthorizationService.waitingForOffer(offer);
        String code = request == null ? null : request.userCode();
        if (java.util.Objects.equals(code, waitingCode)) {
            return;
        }
        waitingCode = code;
        boolean asks = request != null;
        status.setText(asks ? String.format(loc.getValue(L.MSG_DEVICE_WANTS), request.clientName(), BuildInfo.current().getName())
                : loc.getValue(L.MSG_DEVICE_WAITING));
        qr.setVisible(!asks);
        link.setVisible(!asks);
        serverField.setVisible(!asks);
        serverHelp.setVisible(!asks);
        approveButton.setVisible(asks);
        denyButton.setVisible(asks);
    }

    /** Approves the device the dialog asks about, as the user of this screen. */
    private void approve() {
        DeviceAuthorizationService.Request request = deviceAuthorizationService.waitingForOffer(offer);
        if (request == null || !request.userCode().equals(waitingCode)) {
            // not the device the user was asked about
            check();
            return;
        }
        try {
            deviceAuthorizationService.approve(request.userCode());
            Notification.success(String.format(loc.getValue(L.MSG_DEVICE_CONNECTED), request.clientName()));
            close();
            if (onApproved != null) {
                onApproved.run();
            }
        } catch (IllegalStateException | IllegalArgumentException | SecurityException e) {
            Notification.warning(e.getMessage());
        } catch (Exception e) {
            UIUtils.internalServerError(loc, e);
        }
    }

    /** Refuses the device the dialog asks about; the device is told, and the dialog closes. */
    private void deny() {
        if (waitingCode != null) {
            deviceAuthorizationService.deny(waitingCode);
        }
        close();
    }

    // for tests

    String getOffer() {
        return offer;
    }

    TextField getServerField() {
        return serverField;
    }

    TextField getLink() {
        return link;
    }

    Image getQr() {
        return qr;
    }

    Span getStatus() {
        return status;
    }

    Button getApproveButton() {
        return approveButton;
    }

    Button getDenyButton() {
        return denyButton;
    }
}
