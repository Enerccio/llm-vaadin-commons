package com.github.enerccio.llm.commons.domain.security;

import java.text.Normalizer;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * What a login may be. The login names the user's data folder ({@code Configuration#getUserDataFolder}), so it must be
 * a plain file name on every file system the application runs on: a login with a path separator or {@code ..} would
 * put the folder somewhere else, and two logins that are one name for the file system would share a folder.
 * <p>
 * The rules are checked when a login is set (a new user, a rename), not for the logins that exist already.
 */
public final class LoginRules {

    /** The column of the login. */
    public static final int MAX_LENGTH = 64;

    private static final String FORBIDDEN = "/\\:*?\"<>|";
    /** The folder of a deleted user is moved to {@code <login>-deleted} or {@code <login>-deleted-<n>}. */
    private static final Pattern RETIRED_FOLDER = Pattern.compile(".*-deleted(-\\d+)?", Pattern.CASE_INSENSITIVE);
    /** Device names of Windows, with any extension. */
    private static final Set<String> RESERVED = Set.of("con", "prn", "aux", "nul", "com1", "com2", "com3", "com4", "com5",
            "com6", "com7", "com8", "com9", "lpt1", "lpt2", "lpt3", "lpt4", "lpt5", "lpt6", "lpt7", "lpt8", "lpt9");

    private LoginRules() {
    }

    /**
     * @return whether the text can be the login of a user: 1 to {@value #MAX_LENGTH} characters, no space at its ends,
     * none of {@code / \ : * ? " < > |}, no control character, no dot at its ends, not a device name of Windows and not
     * the name of the folder of a deleted user ({@code ...-deleted})
     */
    public static boolean isValid(String login) {
        if (login == null || login.isEmpty() || login.length() > MAX_LENGTH || !login.equals(login.strip())) {
            return false;
        }
        for (int i = 0; i < login.length(); i++) {
            char c = login.charAt(i);
            if (Character.isISOControl(c) || FORBIDDEN.indexOf(c) >= 0) {
                return false;
            }
        }
        if (login.startsWith(".") || login.endsWith(".")) {
            return false;
        }
        int dot = login.indexOf('.');
        String base = (dot < 0 ? login : login.substring(0, dot)).toLowerCase(Locale.ROOT);
        return !RESERVED.contains(base) && !RETIRED_FOLDER.matcher(login).matches();
    }

    /**
     * @throws IllegalArgumentException when the login is not {@link #isValid valid}
     */
    public static void check(String login) {
        if (!isValid(login)) {
            throw new IllegalArgumentException("Not a valid user name: it can't hold / \\ : * ? \" < > | or control "
                    + "characters, start or end with a dot or a space, or end with -deleted");
        }
    }

    /**
     * @return whether the two logins are one name for a file system that ignores the case or the form of the accents
     */
    public static boolean sameName(String a, String b) {
        return a != null && b != null && key(a).equals(key(b));
    }

    private static String key(String login) {
        return Normalizer.normalize(login, Normalizer.Form.NFC).toLowerCase(Locale.ROOT).toUpperCase(Locale.ROOT)
                .toLowerCase(Locale.ROOT);
    }
}
