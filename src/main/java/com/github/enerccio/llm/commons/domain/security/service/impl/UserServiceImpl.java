package com.github.enerccio.llm.commons.domain.security.service.impl;

import com.github.enerccio.llm.commons.bound.SessionManager;
import com.github.enerccio.llm.commons.domain.security.AdminGuard;
import com.github.enerccio.llm.commons.domain.security.LoginRules;
import com.github.enerccio.llm.commons.domain.security.PersistedLoginInfo;
import com.github.enerccio.llm.commons.domain.security.model.User;
import com.github.enerccio.llm.commons.domain.security.repository.UserRepository;
import com.github.enerccio.llm.commons.domain.security.service.UserService;
import com.github.enerccio.llm.commons.domain.service.impl.BaseServiceImpl;
import com.github.enerccio.llm.commons.domain.traits.CommonTx;
import com.github.enerccio.llm.commons.domain.traits.CommonTxReadOnly;
import com.github.enerccio.llm.commons.domain.traits.NoTx;
import org.apache.commons.lang3.StringUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;
import java.io.File;
import java.io.IOException;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.*;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/** The implementation of {@link com.github.enerccio.llm.commons.domain.security.service.UserService}. */
public class UserServiceImpl extends BaseServiceImpl<User, UserRepository> implements UserService {

    private static final Logger log = LoggerFactory.getLogger(UserServiceImpl.class);

    /**
     * PBKDF2 rounds of a new password hash (OWASP figure for PBKDF2-HMAC-SHA256). The count is stored with every hash, so
     * raising it later needs no migration: a hash with fewer rounds is verified with its own count and made again with
     * this one at the user's next successful login.
     */
    static final int ITERATIONS = 600_000;
    /** The rounds of the hashes made before the count was stored (the format {@code salt:hash}). */
    static final int LEGACY_ITERATIONS = 65_536;
    private static final int KEY_LENGTH = 256;
    private static final String ALGORITHM = "PBKDF2WithHmacSHA256";
    private static final String HASH_PREFIX = "pbkdf2-sha256";

    static final int FREE_LOGIN_ATTEMPTS = 10;
    private static final long MAX_BACKOFF_MILLIS = 15 * 60 * 1000L;
    // used to burn the same hashing time when the user or its password does not exist
    private static final String DUMMY_SALT = Base64.getEncoder().encodeToString(new byte[16]);
    private static final String DUMMY_HASH = "";

    /** How long the secret of a saved login stays valid after it was renewed, for requests sent with the cookie before. */
    public static final long PREVIOUS_SECRET_GRACE_MILLIS = 5 * 60 * 1000L;

    // per client address throttling, kept in memory only (a restart clears it); more free attempts than per user as
    // several users can share an address (NAT, reverse proxy). A success does not clear the count - whoever owns any
    // account could otherwise reset it between batches of guesses - failures are forgotten ADDRESS_FORGET_MILLIS after
    // the last one. The table is bounded, the least recently used address is dropped first.
    static final int FREE_ADDRESS_ATTEMPTS = 30;
    static final int MAX_TRACKED_ADDRESSES = 10_000;
    private static final long ADDRESS_FORGET_MILLIS = 60 * 60 * 1000L;
    private static final long ADDRESS_PURGE_INTERVAL_MILLIS = 60 * 1000L;
    private final Map<String, AddressFailures> addressFailures = new LinkedHashMap<>(16, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, AddressFailures> eldest) {
            return size() > MAX_TRACKED_ADDRESSES;
        }
    };
    private long lastAddressPurge;

    private static final class AddressFailures {
        int failed;
        long lockedUntil;
        long lastFailure;
    }

    private final SecureRandom secureRandom = new SecureRandom();

    @Autowired
    private SessionManager sessionManager;

    @Autowired
    private AdminGuard adminGuard;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Autowired
    private User currentUser;

    @Override
    @CommonTxReadOnly
    public boolean existsUsers() throws Exception {
        return getRepository().existsUsers();
    }

    @Override
    @CommonTxReadOnly
    public User findByName(String name) throws Exception {
        return find(getRepository().findByName(name));
    }

    @Override
    @CommonTxReadOnly
    public boolean isLoginAvailable(User user, String login) throws Exception {
        // not only the same text: the login names the data folder, and "Bob" and "bob" are one folder on a file system
        // that ignores the case
        for (Map.Entry<Long, String> other : getRepository().findLogins().entrySet()) {
            if (LoginRules.sameName(other.getValue(), login) && (user == null || !other.getKey().equals(user.getId()))) {
                return false;
            }
        }
        return true;
    }

    @Override
    @CommonTx
    public User save(User user) throws Exception {
        checkMayWrite(user);
        String renamedFrom = checkLogin(user);
        User saved = super.save(user);
        afterRename(saved, renamedFrom);
        return saved;
    }

    @Override
    @CommonTx
    public User saveWithoutEvent(User user) throws Exception {
        checkMayWrite(user);
        String renamedFrom = checkLogin(user);
        User saved = super.saveWithoutEvent(user);
        afterRename(saved, renamedFrom);
        return saved;
    }

    @Override
    @CommonTx
    public User saveWithoutModification(User user) throws Exception {
        checkMayWrite(user);
        String renamedFrom = checkLogin(user);
        User saved = super.saveWithoutModification(user);
        afterRename(saved, renamedFrom);
        return saved;
    }

    /**
     * Removing a user is {@link #deleteUser}; this is for administrators too.
     */
    @Override
    @CommonTx
    public User delete(User user, boolean hard) throws Exception {
        adminGuard.requireAdmin();
        return super.delete(user, hard);
    }

    /**
     * Who may save a user, checked here and not only by the screens: the first user of an installation is created by
     * whoever sets it up, later ones by an administrator; a user is changed by an administrator or by themselves, and
     * nobody makes themselves an administrator. What the service saves itself (the counters of a login, a new password,
     * the saved logins) does not come through here.
     *
     * @throws SecurityException the caller may not
     */
    protected void checkMayWrite(User user) throws Exception {
        if (user.getId() == null) {
            if (existsUsers()) {
                adminGuard.requireAdmin();
            }
            return;
        }
        if (adminGuard.isAdmin()) {
            return;
        }
        if (!user.getId().equals(currentUser.getId())) {
            throw new SecurityException("Only administrators can change another user");
        }
        if (user.isAdmin()) {
            throw new SecurityException("Only administrators can make a user an administrator");
        }
    }

    /**
     * Who may set the password of a user: an administrator or the user themselves.
     *
     * @throws SecurityException the caller may not
     */
    protected void checkMayChangePassword(User user) throws Exception {
        if (user.getId() == null || !user.getId().equals(currentUser.getId())) {
            adminGuard.requireAdmin();
        }
    }

    @Override
    @CommonTx
    public User create(User user, String password) throws Exception {
        if (user.getId() != null) {
            throw new IllegalArgumentException("The user exists already");
        }
        checkMayWrite(user);
        checkLogin(user);
        if (StringUtils.isNotBlank(password)) {
            user.setPasswordHash(newPasswordHash(password));
        }
        return super.save(user);
    }

    @Override
    @CommonTx
    public void rememberLogin(User user, PersistedLoginInfo persistedLoginInfo) throws Exception {
        if (!configuration.isAllowPersistentLogin()) {
            throw new IllegalStateException("Saved logins are switched off");
        }
        User stored = user == null || user.getId() == null ? null : find(user.getId());
        if (stored == null || stored.isDeleted()) {
            throw new IllegalArgumentException("The user does not exist");
        }
        addPersistedLoginInfo(stored, persistedLoginInfo);
        super.save(stored);
    }

    /**
     * The rules of a login ({@link LoginRules}), for a new user and for a login that changes; a login that stays is not
     * looked at, so a user from before the rules can still log in (a login saves the user).
     *
     * @return the login the user had when it changes, else null
     * @throws IllegalArgumentException the login is not allowed
     * @throws IllegalStateException    another user has the login, or the folder of the new login exists
     */
    private String checkLogin(User user) throws Exception {
        String stored = getRepository().findStoredLogin(user.getId());
        if (stored != null && stored.equals(user.getLogin())) {
            return null;
        }
        LoginRules.check(user.getLogin());
        if (!isLoginAvailable(user, user.getLogin())) {
            throw new IllegalStateException("A user with this login exists already");
        }
        if (stored == null) {
            return null;
        }
        File target = new File(configuration.getDataFolder(), user.getLogin());
        File source = new File(configuration.getDataFolder(), stored);
        // a rename that only changes the case is the same folder on some file systems
        if (target.exists() && !(source.exists() && Files.isSameFile(source.toPath(), target.toPath()))) {
            throw new IllegalStateException("The data folder " + user.getLogin() + " exists already, choose another login");
        }
        return stored;
    }

    /**
     * The data folder is named by the login and goes with it. The sessions of the user hold the old login, so the
     * caller's own is told the new one and the others are ended (they would write into a folder of the old name).
     */
    private void afterRename(User saved, String renamedFrom) throws Exception {
        if (renamedFrom == null) {
            return;
        }
        File source = new File(configuration.getDataFolder(), renamedFrom);
        if (source.exists()) {
            File target = new File(configuration.getDataFolder(), saved.getLogin());
            try {
                Files.move(source.toPath(), target.toPath());
            } catch (IOException e) {
                // unchecked: the transaction is rolled back, the login stays with its folder
                throw new IllegalStateException("The data folder of " + renamedFrom + " can't be renamed", e);
            }
        }
        log.info("User {} renamed to {}", renamedFrom, saved.getLogin());
        if (saved.getId().equals(currentUser.getId())) {
            currentUser.setLogin(saved.getLogin());
        }
        endSessions(saved);
    }

    @Override
    @CommonTxReadOnly
    public boolean isLastAdmin(User user) throws Exception {
        User current = find(user);
        return current != null && current.isAdmin() && getRepository().countAdmins() <= 1;
    }

    @Override
    @CommonTx
    public void deleteUser(User user) throws Exception {
        adminGuard.requireAdmin();
        User current = find(user);
        if (current == null || current.isDeleted()) {
            return;
        }
        if (isLastAdmin(current)) {
            throw new IllegalStateException("Cannot delete last administrator");
        }
        String login = current.getLogin();
        // free the unique login for reuse and drop all remembered logins
        current.setLogin(StringUtils.left(login, 27) + "#" + current.getUuid());
        current.setSavedLogins(null);
        delete(current, false);
        retireDataFolder(login);
    }

    /**
     * Data folder is named by login, it is moved away so a new user with the same login does not inherit the files.
     */
    private void retireDataFolder(String login) {
        File folder = new File(configuration.getDataFolder(), login);
        if (!folder.exists()) {
            return;
        }
        File target = new File(configuration.getDataFolder(), login + "-deleted");
        for (int i = 2; target.exists(); i++) {
            target = new File(configuration.getDataFolder(), login + "-deleted-" + i);
        }
        try {
            Files.move(folder.toPath(), target.toPath());
        } catch (IOException e) {
            log.warn("Failed to move data folder of deleted user {} to {}", login, target, e);
        }
    }

    /**
     * Password check with a constant amount of work: a hash is computed whether or not the user exists, has a
     * password or is locked, so timing does not reveal which case it was (only an address that is blocked gets its
     * answer at once, and that says nothing of the user). After
     * {@link #FREE_LOGIN_ATTEMPTS} failures the user is locked out for an exponentially growing time. The same
     * applies to a client address after {@link #FREE_ADDRESS_ATTEMPTS} failures (any user name), tracked in memory.
     */
    @Override
    @NoTx
    public boolean authenticate(String username, String password) throws Exception {
        return authenticate(username, password, null);
    }

    /** What the password check needs of a user, read before the hash is computed. */
    private record LoginRecord(Long id, String passwordHash, int failedLogins, long lockedUntil) {
    }

    /**
     * Not in a transaction of its own: the hash takes a good part of a second and a write transaction holds the only
     * write lock of the database, so a row of logins would stall every save of the application. The user is read in a
     * short read only transaction, the hash is computed with no transaction open, and a write transaction is opened
     * only when something has to be stored (a failure, the end of a lockout, a hash with more rounds).
     */
    @Override
    @NoTx
    public boolean authenticate(String username, String password, String clientAddress) throws Exception {
        long now = System.currentTimeMillis();
        if (isAddressLocked(clientAddress, now)) {
            // nothing is hashed for a blocked address: the answer is no whatever the password is, and the hash is the
            // expensive part (a blocked address must not be able to keep the processor busy). Not counted against the
            // user, otherwise a blocked address could keep extending their lockout; not logged as a warning either, the
            // block itself was
            log.debug("Login attempt from blocked address {}", clientAddress);
            return false;
        }

        TransactionTemplate read = new TransactionTemplate(transactionManager);
        read.setReadOnly(true);
        LoginRecord record = read.execute(_ -> {
            try {
                User user = findByName(username);
                return user == null ? null
                        : new LoginRecord(user.getId(), user.getPasswordHash(), user.getFailedLogins(), user.getLockedUntil());
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        });

        String storedPasswordData = record == null ? null : record.passwordHash();
        StoredHash stored = StoredHash.parse(storedPasswordData);
        boolean wellFormed = stored != null;
        String salt = wellFormed ? stored.salt : DUMMY_SALT;
        String expected = wellFormed ? stored.hash : DUMMY_HASH;
        int iterations = wellFormed ? stored.iterations : ITERATIONS;

        boolean passwordGiven = StringUtils.isNotBlank(password);
        String computed = hashPassword(passwordGiven ? password : "", salt, iterations);
        if (iterations < ITERATIONS) {
            // an older hash is cheaper to check; spend the difference, so that the time does not tell which accounts
            // still have one (an unknown user costs the full ITERATIONS)
            hashPassword("", DUMMY_SALT, ITERATIONS - iterations);
        }
        boolean hashMatches = MessageDigest.isEqual(
                expected.getBytes(StandardCharsets.UTF_8), computed.getBytes(StandardCharsets.UTF_8));

        boolean noPasswordSet = record != null && StringUtils.isBlank(storedPasswordData);
        boolean ok = record != null
                && ((noPasswordSet && !passwordGiven) || (wellFormed && passwordGiven && hashMatches));
        boolean locked = record != null && record.lockedUntil() > now;

        boolean accepted = false;
        if (record == null) {
            // not the typed name: it may be a password typed into the wrong field
            log.warn("Failed login for an unknown user from {}", clientAddress);
        } else if (ok && !locked) {
            boolean rehash = wellFormed && passwordGiven && iterations < ITERATIONS;
            if (rehash || record.failedLogins() != 0 || record.lockedUntil() != 0) {
                // the new hash is computed here, before the write lock is taken
                String upgraded = rehash ? newPasswordHash(password) : null;
                accepted = Boolean.TRUE.equals(new TransactionTemplate(transactionManager)
                        .execute(_ -> storeSuccessfulLogin(record, upgraded, now)));
                if (accepted && rehash) {
                    log.info("Password hash of user {} upgraded from {} to {} rounds", username, iterations, ITERATIONS);
                }
            } else {
                // nothing to store: the usual login takes no write lock at all
                accepted = true;
            }
        } else if (!locked) {
            Integer failed = new TransactionTemplate(transactionManager).execute(_ -> storeFailedLogin(record, now));
            if (failed != null) {
                log.warn("Failed login for user {} from {} (consecutive failures: {})", username, clientAddress, failed);
            }
        }
        if (!accepted) {
            recordAddressFailure(clientAddress, now);
        }
        return accepted;
    }

    /**
     * The user as it is stored now, {@code null} when it is gone or its password is not the one the hash was checked
     * against (changed or cleared while the hash was computed: that attempt is neither a login nor a failure).
     */
    private User stillThe(LoginRecord record) throws Exception {
        User user = find(record.id());
        return user == null || user.isDeleted() || !Objects.equals(user.getPasswordHash(), record.passwordHash()) ? null : user;
    }

    /** Called in a write transaction. @return whether the login stands */
    private boolean storeSuccessfulLogin(LoginRecord record, String upgradedHash, long now) {
        try {
            User user = stillThe(record);
            // locked by failures that were stored while this hash was computed
            if (user == null || user.getLockedUntil() > now) {
                return false;
            }
            if (upgradedHash != null) {
                user.setPasswordHash(upgradedHash);
            }
            user.setFailedLogins(0);
            user.setLockedUntil(0);
            // the service's own save: nobody is logged in yet
            super.save(user);
            return true;
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    /**
     * Called in a write transaction; counts on the stored number, so failures of parallel attempts add up.
     *
     * @return the consecutive failures, {@code null} when nothing was counted
     */
    private Integer storeFailedLogin(LoginRecord record, long now) {
        try {
            User user = stillThe(record);
            if (user == null || user.getLockedUntil() > now) {
                return null;
            }
            int failed = user.getFailedLogins() + 1;
            user.setFailedLogins(failed);
            if (failed > FREE_LOGIN_ATTEMPTS) {
                user.setLockedUntil(now + backoffMillis(failed - FREE_LOGIN_ATTEMPTS));
            }
            super.save(user);
            return failed;
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private synchronized boolean isAddressLocked(String address, long now) {
        AddressFailures failures = StringUtils.isBlank(address) ? null : addressFailures.get(address);
        return failures != null && failures.lockedUntil > now;
    }

    private synchronized void recordAddressFailure(String address, long now) {
        if (StringUtils.isBlank(address)) {
            return;
        }
        if (now - lastAddressPurge > ADDRESS_PURGE_INTERVAL_MILLIS) {
            lastAddressPurge = now;
            addressFailures.values().removeIf(f -> f.lastFailure + ADDRESS_FORGET_MILLIS < now && f.lockedUntil < now);
        }
        AddressFailures failures = addressFailures.computeIfAbsent(address, a -> new AddressFailures());
        if (failures.lastFailure + ADDRESS_FORGET_MILLIS < now && failures.lockedUntil < now) {
            failures.failed = 0;
        }
        failures.failed++;
        failures.lastFailure = now;
        if (failures.failed > FREE_ADDRESS_ATTEMPTS) {
            failures.lockedUntil = now + backoffMillis(failures.failed - FREE_ADDRESS_ATTEMPTS);
            log.warn("Address {} blocked from logging in until {} ({} consecutive failures)",
                    address, new Date(failures.lockedUntil), failures.failed);
        }
    }

    /** 1s, 2s, 4s ... capped at {@link #MAX_BACKOFF_MILLIS}. */
    private static long backoffMillis(int overLimit) {
        return Math.min(MAX_BACKOFF_MILLIS, 1000L << Math.min(overLimit - 1, 20));
    }

    @Override
    @CommonTx
    public User changePassword(User user, String password) throws Exception {
        checkMayChangePassword(user);
        String hash = newPasswordHash(password);
        // the stored user, not the copy of the caller: a login saves the user too (its counters, the saved logins)
        User stored = user.getId() == null ? null : find(user.getId());
        for (User target : stored == null || stored == user ? List.of(user) : List.of(user, stored)) {
            target.setPasswordHash(hash);
            target.setSavedLogins(null);
            target.setFailedLogins(0);
            target.setLockedUntil(0);
        }
        User saved = super.save(stored != null ? stored : user);
        endSessions(saved);
        return saved;
    }

    /**
     * Removes the password, the user then logs in with the user name only and sets a new password themselves.
     */
    @Override
    @CommonTx
    public User clearPassword(User user) throws Exception {
        adminGuard.requireAdmin();
        user.setPasswordHash(null);
        user.setSavedLogins(null);
        user.setFailedLogins(0);
        user.setLockedUntil(0);
        save(user);
        endSessions(user);
        return user;
    }

    /**
     * Ends a login lockout and forgets the failed attempts, an administrator's action.
     */
    @Override
    @CommonTx
    public User unlock(User user) throws Exception {
        adminGuard.requireAdmin();
        user.setFailedLogins(0);
        user.setLockedUntil(0);
        return save(user);
    }

    /**
     * Removes all saved (remember-me) logins of the user. Sessions that are open now stay, only the cookies that
     * would start a new session are worthless afterwards.
     */
    @Override
    @CommonTx
    public User clearSavedLogins(User user) throws Exception {
        adminGuard.requireAdmin();
        user.setSavedLogins(null);
        return save(user);
    }

    @Override
    @CommonTx
    public User logoutEverywhere(User user) throws Exception {
        if (user.getId() == null || !user.getId().equals(currentUser.getId())) {
            adminGuard.requireAdmin();
        }
        user.setSavedLogins(null);
        save(user);
        endSessions(user);
        return user;
    }

    /** Ends every session of the user that is open now, except the one of the caller. */
    private void endSessions(User user) {
        sessionManager.runForUsers(u -> user.getId().equals(u.getId()), (sessionInformation) -> {
            sessionInformation.getVaadinSession().getSession().invalidate();
        }, true, true);
    }

    /**
     * Checks a remember-me cookie. The secret is hashed once and compared against every saved login with
     * {@link MessageDigest#isEqual}, without leaving the loop on a match, so timing does not reveal whether the
     * identifier exists or how much of the secret was right.
     * <p>
     * A match gets a new secret (the returned info has it in {@link PersistedLoginInfo#getPlainSecret()}, for the new cookie). The
     * secret before it stays valid for {@link #PREVIOUS_SECRET_GRACE_MILLIS} after the renewal: the tabs of one browser send their
     * requests together (after a restart of the server all of them log in again at once), with the same cookie, and only the first
     * renews it. Such a later request is let in without a renewal (the returned info has no plain secret, the cookies stay as the
     * first one set them). The callers check the cookies of one login one after another (the platform's login page does), so two
     * requests do not renew the same secret twice. The secret before the current one that comes after that time means two hold
     * the cookie (a copy of it was used): the saved login is deleted, so neither gets in with it again. A saved login expires when it was not used for
     * {@link com.github.enerccio.llm.commons.Configuration#getPersistentLoginInfoTTL()}.
     */
    @Override
    @CommonTx
    public PersistedLoginInfo authenticateFromCookie(User user, String identifier, String secret) throws Exception {
        if (!configuration.isAllowPersistentLogin()) {
            // switched off: a saved login from before is not accepted either
            return null;
        }
        long now = System.currentTimeMillis();
        List<PersistedLoginInfo> loginInfos = user == null ? Collections.emptyList() : getPersistedLoginInfo(user);
        String computed = user == null ? DUMMY_HASH : hashPersistedLoginSecret(user, secret);
        byte[] computedBytes = computed.getBytes(StandardCharsets.UTF_8);
        byte[] identifierBytes = StringUtils.defaultString(identifier).getBytes(StandardCharsets.UTF_8);

        PersistedLoginInfo matched = null;
        PersistedLoginInfo replayed = null;
        boolean previous = false;
        for (PersistedLoginInfo loginInfo : loginInfos) {
            boolean identifierMatches = MessageDigest.isEqual(
                    loginInfo.getIdentifier().getBytes(StandardCharsets.UTF_8), identifierBytes);
            boolean secretMatches = MessageDigest.isEqual(
                    loginInfo.getHashedSecret().getBytes(StandardCharsets.UTF_8), computedBytes);
            boolean previousSecretMatches = MessageDigest.isEqual(
                    StringUtils.defaultString(loginInfo.getPreviousHashedSecret()).getBytes(StandardCharsets.UTF_8), computedBytes)
                    & loginInfo.getPreviousHashedSecret() != null;
            boolean inGrace = loginInfo.getRenewed() != null && now - loginInfo.getRenewed() <= PREVIOUS_SECRET_GRACE_MILLIS;
            if (identifierMatches & secretMatches) {
                matched = loginInfo;
                previous = false;
            } else if (identifierMatches & previousSecretMatches & inGrace) {
                matched = loginInfo;
                previous = true;
            } else if (identifierMatches & previousSecretMatches) {
                replayed = loginInfo;
            }
        }
        if (matched == null) {
            if (replayed != null) {
                // the secret before the current one, long after its renewal: two hold this cookie, so the saved login ends
                deletePersistedLoginInfo(user, replayed);
                super.save(user);
            }
            return null;
        }

        if (isExpired(matched, now)) {
            // not used for longer than the login window
            deletePersistedLoginInfo(user, matched);
            super.save(user);
            return null;
        }
        if (previous) {
            // another request of the browser renewed the cookie a moment ago: this one gets in, the cookie stays as that one set it
            PersistedLoginInfo same = new PersistedLoginInfo();
            same.setIdentifier(matched.getIdentifier());
            same.setHashedSecret(matched.getHashedSecret());
            same.setCreate(matched.getCreate());
            same.setLastAccess(matched.getLastAccess());
            same.setPreviousHashedSecret(matched.getPreviousHashedSecret());
            same.setRenewed(matched.getRenewed());
            return same;
        }
        PersistedLoginInfo newLoginInfo = generateNewPersistentInfo(user);
        newLoginInfo.setIdentifier(matched.getIdentifier());
        newLoginInfo.setCreate(matched.getCreate());
        newLoginInfo.setPreviousHashedSecret(matched.getHashedSecret());
        newLoginInfo.setRenewed(now);
        deletePersistedLoginInfo(user, matched);
        addPersistedLoginInfo(user, newLoginInfo);
        super.save(user);
        return newLoginInfo;
    }

    /** Whether the saved login was not used for longer than {@link com.github.enerccio.llm.commons.Configuration#getPersistentLoginInfoTTL()}. */
    private boolean isExpired(PersistedLoginInfo loginInfo, long now) {
        Long ttl = configuration.getPersistentLoginInfoTTL();
        if (ttl == null) {
            return false;
        }
        long used = loginInfo.getLastAccess() != null ? loginInfo.getLastAccess() : loginInfo.getCreate();
        return now - ttl * 1000 >= used;
    }

    @Override
    @NoTx
    public void deletePersistedLoginInfo(User user, PersistedLoginInfo persistedLoginInfo) throws Exception {
        List<PersistedLoginInfo> persistedLoginInfos = getPersistedLoginInfo(user);
        List<PersistedLoginInfo> newPersistedLoginInfos = new ArrayList<>();
        for (PersistedLoginInfo loginInfo : persistedLoginInfos) {
            if (loginInfo.getIdentifier().equals(persistedLoginInfo.getIdentifier()))
                continue;
            if (isExpired(loginInfo, System.currentTimeMillis())) {
                continue;
            }
            newPersistedLoginInfos.add(loginInfo);
        }
        serializePersistedLoginInfo(user, newPersistedLoginInfos);
    }

    @Override
    @NoTx
    public List<PersistedLoginInfo> getPersistedLoginInfo(User user) throws Exception {
        if (StringUtils.isBlank(user.getSavedLogins()))
            return Collections.emptyList();
        LinkedHashSet<PersistedLoginInfo> loginInfos = new LinkedHashSet<>();
        for (String savedLogin : user.getSavedLogins().split(Pattern.quote("|"))) {
            PersistedLoginInfo info = new PersistedLoginInfo();
            String[] parsed = savedLogin.split(Pattern.quote(";"));
            info.setIdentifier(parsed[0]);
            info.setHashedSecret(parsed[1]);
            info.setCreate(Long.parseLong(parsed[2]));
            info.setLastAccess(Long.parseLong(parsed[3]));
            if (parsed.length > 5) {
                // saved before the renewals kept the previous secret: without these two
                info.setPreviousHashedSecret(StringUtils.defaultIfEmpty(parsed[4], null));
                info.setRenewed(Long.parseLong(parsed[5]));
            }
            loginInfos.add(info);
        }
        return loginInfos.stream().toList();
    }

    @Override
    @NoTx
    public PersistedLoginInfo generateNewPersistentInfo(User user) throws Exception {
        BigInteger prime = BigInteger.probablePrime(160, secureRandom);
        String secret = "" + prime;
        PersistedLoginInfo loginInfo = new PersistedLoginInfo();
        loginInfo.setIdentifier(UUID.randomUUID().toString());
        loginInfo.setCreate(System.currentTimeMillis());
        loginInfo.setLastAccess(System.currentTimeMillis());
        loginInfo.setPlainSecret(secret);
        loginInfo.setHashedSecret(hashPersistedLoginSecret(user, secret));
        return loginInfo;
    }

    @Override
    @NoTx
    public void addPersistedLoginInfo(User user, PersistedLoginInfo persistedLoginInfo) throws Exception {
        List<PersistedLoginInfo> persistedLoginInfos = getPersistedLoginInfo(user);
        List<PersistedLoginInfo> newPersistedLoginInfos = new ArrayList<>();
        for (PersistedLoginInfo loginInfo : persistedLoginInfos) {
            if (loginInfo.getIdentifier().equals(persistedLoginInfo.getIdentifier()))
                continue;
            if (isExpired(loginInfo, System.currentTimeMillis())) {
                continue;
            }
            newPersistedLoginInfos.add(loginInfo);
        }
        newPersistedLoginInfos.add(persistedLoginInfo);
        serializePersistedLoginInfo(user, newPersistedLoginInfos);
    }

    /** The hash of the secret of a saved login cookie, salted with the user's id. */
    protected String hashPersistedLoginSecret(User user, String secret) throws Exception {
        secret = user.getId() + "_" + secret;
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        digest.update(secret.getBytes(StandardCharsets.UTF_8));
        return Base64.getEncoder().encodeToString(digest.digest());
    }

    /**
     * Writes the saved logins into the user's {@code savedLogins}: {@code identifier;hash;created;lastAccess}, then
     * {@code ;previousHash;renewed} for a renewed one, the logins separated by {@code |}.
     */
    @NoTx
    protected void serializePersistedLoginInfo(User user, List<PersistedLoginInfo> persistedLoginInfos) throws Exception {
        user.setSavedLogins(persistedLoginInfos.stream().map(pli ->
                pli.getIdentifier() + ";" + pli.getHashedSecret() + ";" + pli.getCreate() + ";" + pli.getLastAccess()
                        + (pli.getPreviousHashedSecret() != null && pli.getRenewed() != null
                        ? ";" + pli.getPreviousHashedSecret() + ";" + pli.getRenewed() : ""))
                .collect(Collectors.joining("|")));
    }

    /** The stored value of a password: a new random salt and {@link #ITERATIONS} rounds. */
    private String newPasswordHash(String password) throws Exception {
        byte[] saltBytes = new byte[16];
        secureRandom.nextBytes(saltBytes);
        String salt = Base64.getEncoder().encodeToString(saltBytes);
        return new StoredHash(ITERATIONS, salt, hashPassword(password, salt, ITERATIONS)).format();
    }

    /** What {@code User.passwordHash} holds: {@code pbkdf2-sha256$<rounds>$<salt>$<hash>}, or the older {@code salt:hash}. */
    record StoredHash(int iterations, String salt, String hash) {

        String format() {
            return HASH_PREFIX + "$" + iterations + "$" + salt + "$" + hash;
        }

        /** {@code null} for nothing stored or anything that is not a hash. */
        static StoredHash parse(String stored) {
            if (stored == null) {
                return null;
            }
            if (stored.startsWith(HASH_PREFIX + "$")) {
                String[] parts = stored.split("\\$", -1);
                if (parts.length != 4) {
                    return null;
                }
                try {
                    int iterations = Integer.parseInt(parts[1]);
                    return iterations > 0 ? new StoredHash(iterations, parts[2], parts[3]) : null;
                } catch (NumberFormatException e) {
                    return null;
                }
            }
            String[] parts = stored.split(":");
            return parts.length == 2 ? new StoredHash(LEGACY_ITERATIONS, parts[0], parts[1]) : null;
        }
    }

    /** The hash of the password (PBE key derivation) with the salt and the rounds. */
    protected String hashPassword(String password, String salt, int iterations) throws Exception {
        char[] passwordChars = password.toCharArray();
        byte[] saltBytes = Base64.getDecoder().decode(salt);

        PBEKeySpec spec = new PBEKeySpec(passwordChars, saltBytes, iterations, KEY_LENGTH);
        SecretKeyFactory factory = SecretKeyFactory.getInstance(ALGORITHM);
        byte[] hash = factory.generateSecret(spec).getEncoded();

        return Base64.getEncoder().encodeToString(hash);
    }

}
