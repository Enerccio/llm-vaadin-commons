package com.github.enerccio.llm.commons.ui.dialogs;

import com.github.enerccio.llm.commons.domain.security.model.ApiAccess;
import com.github.enerccio.llm.commons.domain.security.model.ApiKey;
import com.github.enerccio.llm.commons.domain.security.model.User;
import com.github.enerccio.llm.commons.domain.security.permissions.PermissionType;
import com.github.enerccio.llm.commons.domain.security.service.ApiAccessService;
import com.github.enerccio.llm.commons.domain.security.service.ApiKeyService;
import com.github.enerccio.llm.commons.domain.security.service.DeviceAuthorizationService;
import com.github.enerccio.llm.commons.loc.L;
import com.github.enerccio.llm.commons.loc.Localization;
import com.github.enerccio.llm.commons.protocol.auth.DeviceAuthorization;
import com.github.enerccio.llm.commons.test.PlatformUITestBase;
import com.github.enerccio.llm.commons.utils.BuildInfo;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.concurrent.atomic.AtomicInteger;

import static com.github.mvysny.kaributesting.v10.LocatorJ._click;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * {@link PairDeviceDialog} on the server (Karibu): a device that scanned the code is named and gets its tokens only when the user
 * approves it.
 */
class PairDeviceDialogApprovalTest extends PlatformUITestBase {

    @Autowired
    private Localization loc;

    @Autowired
    private DeviceAuthorizationService deviceAuthorizationService;

    @Autowired
    private ApiAccessService apiAccessService;

    @Autowired
    private ApiKeyService apiKeyService;

    private final AtomicInteger approved = new AtomicInteger();

    @BeforeEach
    void allowTheDeviceLogin() throws Exception {
        loginAdmin();
        apiAccessService.save(new ApiAccess(true, true, false, 60, 90));
        User user = createUser();
        setPermission(user, PermissionType.API, true);
        loginAs(user);
    }

    @AfterEach
    void restoreTheAccess() throws Exception {
        loginAdmin();
        apiAccessService.save(ApiAccess.DEFAULT);
    }

    private PairDeviceDialog open() {
        PairDeviceDialog dialog = new PairDeviceDialog(approved::incrementAndGet);
        dialog.create();
        dialog.open();
        return dialog;
    }

    @Test
    void theDeviceIsNamedAndConnectedOnlyWhenTheUserApproves() throws Exception {
        PairDeviceDialog dialog = open();
        dialog.check();
        assertThat(dialog.getApproveButton().isVisible()).isFalse();
        assertThat(dialog.getQr().isVisible()).isTrue();
        assertThat(dialog.getStatus().getText()).isEqualTo(loc.getValue(L.MSG_DEVICE_WAITING));

        DeviceAuthorization codes = deviceAuthorizationService.start("phone", "Somebody's phone", "http://app.test", dialog.getOffer());
        dialog.check();

        assertThat(dialog.getStatus().getText())
                .isEqualTo(String.format(loc.getValue(L.MSG_DEVICE_WANTS), "Somebody's phone", BuildInfo.current().getName()));
        assertThat(dialog.getApproveButton().isVisible()).isTrue();
        assertThat(dialog.getDenyButton().isVisible()).isTrue();
        assertThat(dialog.getQr().isVisible()).isFalse();
        assertThat(dialog.isOpened()).isTrue();
        assertThat(deviceAuthorizationService.poll(codes.deviceCode()).error()).as("nothing before the user's answer")
                .isEqualTo("authorization_pending");
        assertThat(apiKeyService.findClientsForUser()).isEmpty();

        _click(dialog.getApproveButton());

        assertThat(dialog.isOpened()).isFalse();
        assertThat(approved).hasValue(1);
        assertThat(deviceAuthorizationService.poll(codes.deviceCode()).issued()).isNotNull();
        assertThat(apiKeyService.findClientsForUser()).extracting(ApiKey::getName).containsExactly("Somebody's phone");
    }

    @Test
    void aDeviceTheUserDeniesGetsNothing() throws Exception {
        PairDeviceDialog dialog = open();
        DeviceAuthorization codes = deviceAuthorizationService.start("phone", "Somebody's phone", "http://app.test", dialog.getOffer());
        dialog.check();

        _click(dialog.getDenyButton());

        assertThat(dialog.isOpened()).isFalse();
        assertThat(approved).hasValue(0);
        assertThat(deviceAuthorizationService.poll(codes.deviceCode()).error()).isEqualTo("access_denied");
        assertThat(apiKeyService.findClientsForUser()).isEmpty();
    }

    @Test
    void aDeviceThatIsGoneBringsTheCodeBack() throws Exception {
        PairDeviceDialog dialog = open();
        DeviceAuthorization codes = deviceAuthorizationService.start("phone", "Phone", "http://app.test", dialog.getOffer());
        dialog.check();
        assertThat(dialog.getApproveButton().isVisible()).isTrue();

        deviceAuthorizationService.deny(codes.userCode());
        dialog.check();

        assertThat(dialog.getApproveButton().isVisible()).isFalse();
        assertThat(dialog.getQr().isVisible()).isTrue();
        assertThat(dialog.getStatus().getText()).isEqualTo(loc.getValue(L.MSG_DEVICE_WAITING));
    }
}
