package com.github.enerccio.llm.commons.ui.dialogs;

import com.github.enerccio.llm.commons.protocol.auth.PairingLink;
import com.github.enerccio.llm.commons.utils.BuildInfo;
import com.google.zxing.BinaryBitmap;
import com.google.zxing.RGBLuminanceSource;
import com.google.zxing.common.HybridBinarizer;
import com.google.zxing.qrcode.QRCodeReader;
import org.junit.jupiter.api.Test;

import javax.imageio.ImageIO;
import java.io.ByteArrayInputStream;

import static org.assertj.core.api.Assertions.assertThat;

/** The link of the QR code for a device, and the code itself. */
class PairDeviceDialogTest {

    @Test
    void theLinkHasTheApplicationsSchemeTheServerAndTheOffer() {
        String scheme = PairingLink.schemeOf(BuildInfo.current().getId());
        assertThat(PairDeviceDialog.link("http://192.168.1.5:8080", "aB-_9"))
                .isEqualTo(scheme + "://pair?server=http%3A%2F%2F192.168.1.5%3A8080&offer=aB-_9");
        assertThat(PairingLink.parse(PairDeviceDialog.link("http://192.168.1.5:8080", "aB-_9"), scheme).server())
                .isEqualTo("http://192.168.1.5:8080");
    }

    @Test
    void aDeviceCannotReachTheMachinesOwnAddress() {
        assertThat(PairDeviceDialog.reachable("http://192.168.1.5:8080")).isTrue();
        assertThat(PairDeviceDialog.reachable("https://app.example.com")).isTrue();
        assertThat(PairDeviceDialog.reachable("http://localhost:8090")).isFalse();
        assertThat(PairDeviceDialog.reachable("http://127.0.0.1:8090")).isFalse();
        assertThat(PairDeviceDialog.reachable("")).isFalse();
    }

    @Test
    void theServerIsTheOneTheBrowserShows() throws Exception {
        assertThat(PairDeviceDialog.browserServer(new java.net.URL("https://app.example.com/learning?x=1"), ""))
                .isEqualTo("https://app.example.com");
        assertThat(PairDeviceDialog.browserServer(new java.net.URL("http://192.168.1.5:8080/app/"), "/app"))
                .isEqualTo("http://192.168.1.5:8080/app");
        assertThat(PairDeviceDialog.browserServer(new java.net.URL("file:/tmp/x"), "")).isNull();
    }

    @Test
    void aProxyThatEndsTlsNamesTheScheme() {
        assertThat(com.github.enerccio.llm.commons.ui.main.OAuthServlet.scheme("http", "https")).isEqualTo("https");
        assertThat(com.github.enerccio.llm.commons.ui.main.OAuthServlet.scheme("http", "https, http")).isEqualTo("https");
        assertThat(com.github.enerccio.llm.commons.ui.main.OAuthServlet.scheme("http", "gopher")).isEqualTo("http");
        assertThat(com.github.enerccio.llm.commons.ui.main.OAuthServlet.scheme("https", null)).isEqualTo("https");
    }

    @Test
    void theCodeReadsBackAsTheLink() throws Exception {
        String link = PairDeviceDialog.link("http://192.168.1.5:8080", "aB-_9xyz");
        var image = ImageIO.read(new ByteArrayInputStream(PairDeviceDialog.png(link)));
        int[] pixels = image.getRGB(0, 0, image.getWidth(), image.getHeight(), null, 0, image.getWidth());
        var source = new RGBLuminanceSource(image.getWidth(), image.getHeight(), pixels);
        assertThat(new QRCodeReader().decode(new BinaryBitmap(new HybridBinarizer(source))).getText()).isEqualTo(link);
    }
}
