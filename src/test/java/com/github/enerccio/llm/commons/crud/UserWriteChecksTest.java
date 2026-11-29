package com.github.enerccio.llm.commons.crud;

import com.github.enerccio.llm.commons.Configuration;
import com.github.enerccio.llm.commons.domain.security.PersistedLoginInfo;
import com.github.enerccio.llm.commons.domain.security.model.User;
import com.github.enerccio.llm.commons.test.PlatformTestBase;
import com.github.enerccio.llm.commons.test.TestUserService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.util.AopTestUtils;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Who may write a user is checked by {@code UserService} itself (the tests of everything else run with the checks off,
 * see {@link TestUserService#setGuarded}), and saved logins obey {@code Configuration.allowPersistentLogin}.
 */
class UserWriteChecksTest extends PlatformTestBase {

    @Autowired
    private Configuration configuration;

    private User admin;
    private User alice;
    private User bob;

    @BeforeEach
    void users() throws Exception {
        admin = createUser(uniqueName("admin"), DEFAULT_PASSWORD, true);
        alice = createUser();
        bob = createUser();
        guarded(true);
    }

    @AfterEach
    void off() {
        guarded(false);
        configuration.setAllowPersistentLogin(true);
    }

    private void guarded(boolean guarded) {
        ((TestUserService) AopTestUtils.getUltimateTargetObject(userService)).setGuarded(guarded);
    }

    private static User newUser() {
        User user = new User();
        user.setLogin(uniqueName("new"));
        return user;
    }

    @Test
    void onlyAnAdministratorCreatesUsersOnceThereAreSome() throws Exception {
        assertThatThrownBy(() -> userService.create(newUser(), "pw")).isInstanceOf(SecurityException.class);
        assertThatThrownBy(() -> userService.save(newUser())).isInstanceOf(SecurityException.class);

        loginAs(alice);
        assertThatThrownBy(() -> userService.create(newUser(), "pw")).isInstanceOf(SecurityException.class);

        loginAs(admin);
        User created = userService.create(newUser(), "pw");
        assertThat(userService.authenticate(created.getLogin(), "pw")).isTrue();
        User open = userService.create(newUser(), "");
        assertThat(open.getPasswordHash()).isNull();
    }

    @Test
    void aUserChangesThemselvesButNotTheirRole() throws Exception {
        loginAs(alice);
        User self = userService.find(alice.getId());
        self.setFullName("Alice");
        assertThat(userService.save(self).getFullName()).isEqualTo("Alice");

        User promoted = userService.find(alice.getId());
        promoted.setAdmin(true);
        assertThatThrownBy(() -> userService.save(promoted)).isInstanceOf(SecurityException.class);
        assertThat(userService.find(alice.getId()).isAdmin()).isFalse();
    }

    @Test
    void aUserDoesNotChangeAnother() throws Exception {
        loginAs(alice);
        User other = userService.find(bob.getId());
        other.setFullName("Changed");
        assertThatThrownBy(() -> userService.save(other)).isInstanceOf(SecurityException.class);
        assertThatThrownBy(() -> userService.saveWithoutEvent(other)).isInstanceOf(SecurityException.class);
        assertThatThrownBy(() -> userService.saveWithoutModification(other)).isInstanceOf(SecurityException.class);
        assertThatThrownBy(() -> userService.changePassword(userService.find(bob.getId()), "mine now"))
                .isInstanceOf(SecurityException.class);
        assertThatThrownBy(() -> userService.delete(userService.find(bob.getId()), false)).isInstanceOf(SecurityException.class);

        assertThat(userService.authenticate(bob.getLogin(), DEFAULT_PASSWORD)).isTrue();
        assertThat(userService.find(bob.getId()).getFullName()).isEqualTo(bob.getFullName());
    }

    @Test
    void nobodyLoggedInChangesNoUser() throws Exception {
        User other = userService.find(bob.getId());
        other.setAdmin(true);
        assertThatThrownBy(() -> userService.save(other)).isInstanceOf(SecurityException.class);
        assertThatThrownBy(() -> userService.changePassword(userService.find(bob.getId()), "x")).isInstanceOf(SecurityException.class);
    }

    @Test
    void aUserSetsTheirOwnPasswordAndAnAdministratorAnybodys() throws Exception {
        loginAs(alice);
        userService.changePassword(userService.find(alice.getId()), "alice2");
        assertThat(userService.authenticate(alice.getLogin(), "alice2")).isTrue();

        loginAs(admin);
        userService.changePassword(userService.find(bob.getId()), "bob2");
        assertThat(userService.authenticate(bob.getLogin(), "bob2")).isTrue();
        User promoted = userService.find(bob.getId());
        promoted.setAdmin(true);
        assertThat(userService.save(promoted).isAdmin()).isTrue();
    }

    @Test
    void theLoginItselfStillSavesItsCounters() throws Exception {
        // nobody is logged in while a password is checked
        assertThat(userService.authenticate(bob.getLogin(), "wrong")).isFalse();
        assertThat(userService.find(bob.getId()).getFailedLogins()).isEqualTo(1);
        assertThat(userService.authenticate(bob.getLogin(), DEFAULT_PASSWORD)).isTrue();
        assertThat(userService.find(bob.getId()).getFailedLogins()).isZero();
    }

    @Test
    void savedLoginsWorkWhileTheyAreAllowed() throws Exception {
        PersistedLoginInfo info = userService.generateNewPersistentInfo(bob);
        userService.rememberLogin(bob, info);

        PersistedLoginInfo next = userService.authenticateFromCookie(userService.find(bob.getId()), info.getIdentifier(), info.getPlainSecret());
        assertThat(next).isNotNull();
        assertThat(userService.authenticateFromCookie(userService.find(bob.getId()), info.getIdentifier(), "wrong")).isNull();
    }

    @Test
    void savedLoginsAreRefusedWhenSwitchedOff() throws Exception {
        PersistedLoginInfo info = userService.generateNewPersistentInfo(bob);
        userService.rememberLogin(bob, info);

        configuration.setAllowPersistentLogin(false);
        assertThat(userService.authenticateFromCookie(userService.find(bob.getId()), info.getIdentifier(), info.getPlainSecret())).isNull();
        assertThatThrownBy(() -> userService.rememberLogin(bob, userService.generateNewPersistentInfo(bob)))
                .isInstanceOf(IllegalStateException.class);
    }
}
