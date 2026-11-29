package com.github.enerccio.llm.commons.crud;

import com.github.enerccio.llm.commons.domain.security.model.User;
import com.github.enerccio.llm.commons.test.PlatformTestBase;
import com.github.enerccio.llm.commons.test.TestUserService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.util.AopTestUtils;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The password of a login is hashed with no transaction open (a write transaction holds the only write lock of the
 * database for as long as it runs), and what is stored afterwards is stored on the user as it is by then.
 */
class UserLoginTransactionTest extends PlatformTestBase {

    @Autowired
    private JdbcTemplate jdbc;

    private TestUserService service() {
        return (TestUserService) AopTestUtils.getUltimateTargetObject(userService);
    }

    @AfterEach
    void noProbe() {
        service().setHashProbe(null);
    }

    @Test
    void noTransactionIsOpenWhileThePasswordIsHashed() throws Exception {
        User user = createUser(uniqueName("tx"), "pw", false);
        List<Boolean> open = new ArrayList<>();
        service().setHashProbe(() -> open.add(TransactionSynchronizationManager.isActualTransactionActive()));

        assertThat(userService.authenticate(user.getLogin(), "pw")).isTrue();
        assertThat(userService.authenticate(user.getLogin(), "bad")).isFalse();
        assertThat(userService.authenticate(uniqueName("nobody"), "bad")).isFalse();

        assertThat(open).hasSize(3).containsOnly(false);
        assertThat(userService.find(user.getId()).getFailedLogins()).isEqualTo(1);
    }

    @Test
    void anotherConnectionCanWriteWhileThePasswordIsHashed() throws Exception {
        User user = createUser(uniqueName("tx"), "pw", false);
        User other = createUser();
        // would wait for the write lock (and fail after the busy timeout) if the login held it
        service().setHashProbe(() -> jdbc.update("UPDATE users SET failedLogins = 3 WHERE id = ?", other.getId()));

        assertThat(userService.authenticate(user.getLogin(), "bad")).isFalse();

        assertThat(userService.find(other.getId()).getFailedLogins()).isEqualTo(3);
    }

    @Test
    void passwordChangedWhileHashingIsNeitherALoginNorAFailure() throws Exception {
        User user = createUser(uniqueName("tx"), "pw", false);
        // one failure, so that a success has something to store
        assertThat(userService.authenticate(user.getLogin(), "bad")).isFalse();
        String otherHash = jdbc.queryForObject("SELECT passwordHash FROM users WHERE id = ?", String.class,
                createUser(uniqueName("tx"), "other", false).getId());
        service().setHashProbe(() -> jdbc.update("UPDATE users SET passwordHash = ? WHERE id = ?", otherHash, user.getId()));

        assertThat(userService.authenticate(user.getLogin(), "pw")).isFalse();
        service().setHashProbe(null);

        User stored = userService.find(user.getId());
        assertThat(stored.getPasswordHash()).isEqualTo(otherHash);
        assertThat(stored.getFailedLogins()).isEqualTo(1);
    }

    @Test
    void failuresStoredWhileHashingAreCountedOn() throws Exception {
        User user = createUser(uniqueName("tx"), "pw", false);
        service().setHashProbe(() -> jdbc.update("UPDATE users SET failedLogins = 5 WHERE id = ?", user.getId()));

        assertThat(userService.authenticate(user.getLogin(), "bad")).isFalse();

        assertThat(userService.find(user.getId()).getFailedLogins()).isEqualTo(6);
    }

    @Test
    void nothingIsHashedForABlockedAddress() throws Exception {
        User user = createUser(uniqueName("tx"), "pw", false);
        String address = "198.51.100." + (int) (Math.random() * 200);
        boolean blocked = false;
        for (int i = 0; i < 40 && !blocked; i++) {
            userService.authenticate(uniqueName("nobody"), "bad", address);
            AtomicInteger hashed = new AtomicInteger();
            service().setHashProbe(hashed::incrementAndGet);
            boolean ok = userService.authenticate(user.getLogin(), "pw", address);
            service().setHashProbe(null);
            blocked = !ok;
            if (blocked) {
                assertThat(hashed).hasValue(0);
            }
        }
        assertThat(blocked).isTrue();
        assertThat(userService.find(user.getId()).getFailedLogins()).isZero();
    }
}
