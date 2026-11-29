package com.github.enerccio.llm.commons.test;

import com.github.enerccio.llm.commons.domain.security.model.User;
import com.github.enerccio.llm.commons.domain.security.service.impl.UserServiceImpl;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Base64;

/**
 * {@code UserServiceImpl} for the tests (see {@link TestContextPostProcessor}): one round of SHA-256 in place of
 * PBKDF2, whatever the number of rounds. Every test creates a user and with 600,000 rounds hashing its password was close to half of the time the tests
 * spent, while only the tests of the login check the password.
 */
public class TestUserService extends UserServiceImpl {

    private volatile boolean guarded;

    /**
     * The tests create and change users as fixtures, with nobody or an ordinary user logged in, so the checks of who may
     * write a user ({@code checkMayWrite}, {@code checkMayChangePassword}) are off; a test of the checks switches them on
     * and off again in a {@code finally}.
     */
    public void setGuarded(boolean guarded) {
        this.guarded = guarded;
    }

    @Override
    protected void checkMayWrite(User user) throws Exception {
        if (guarded) {
            super.checkMayWrite(user);
        }
    }

    @Override
    protected void checkMayChangePassword(User user) throws Exception {
        if (guarded) {
            super.checkMayChangePassword(user);
        }
    }

    private volatile Runnable hashProbe;

    /** Runs the code each time a password is hashed (a test looks at what is open at that moment), null: nothing. */
    public void setHashProbe(Runnable hashProbe) {
        this.hashProbe = hashProbe;
    }

    @Override
    protected String hashPassword(String password, String salt, int iterations) throws Exception {
        Runnable probe = hashProbe;
        if (probe != null) {
            probe.run();
        }
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        digest.update(Base64.getDecoder().decode(salt));
        digest.update(password.getBytes(StandardCharsets.UTF_8));
        return Base64.getEncoder().encodeToString(digest.digest());
    }

    /** The hash the way the older stored format ({@code salt:hash}) has it, for the tests of the upgrade. */
    public String hashPasswordForTest(String password, String salt) throws Exception {
        return hashPassword(password, salt, 65_536);
    }
}
