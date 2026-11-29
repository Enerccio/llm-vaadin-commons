package com.github.enerccio.llm.commons.crud;

import com.github.enerccio.llm.commons.Configuration;
import com.github.enerccio.llm.commons.domain.security.LoginRules;
import com.github.enerccio.llm.commons.domain.security.model.User;
import com.github.enerccio.llm.commons.test.PlatformTestBase;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import java.io.File;
import java.nio.file.Files;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The login names the data folder of the user: what a login may be, and that the folder goes with a rename.
 */
class UserLoginRulesTest extends PlatformTestBase {

    @Autowired
    private Configuration configuration;

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void rules() {
        for (String ok : new String[]{"alice", "Alice Liddell", "a.b", "josé", "user-1a2b3c4d", "x_y@example.com"}) {
            assertThat(LoginRules.isValid(ok)).as(ok).isTrue();
        }
        for (String bad : new String[]{null, "", " ", ".", "..", "../x", "a/b", "a\\b", "victim/.", "./victim", ".hidden",
                "dot.", " lead", "trail ", "a:b", "a*b", "tab\there", "line\nbreak", "nul", "CON.txt", "bob-deleted",
                "bob-deleted-2", "x".repeat(65)}) {
            assertThat(LoginRules.isValid(bad)).as(String.valueOf(bad)).isFalse();
        }
        assertThat(LoginRules.sameName("Bob", "bob")).isTrue();
        assertThat(LoginRules.sameName("josé", "josé")).isTrue();
        assertThat(LoginRules.sameName("bob", "bobby")).isFalse();
    }

    @Test
    void newUserWithALoginThatLeavesTheDataFolderIsRefused() {
        for (String login : new String[]{"../" + uniqueName("out"), "..", uniqueName("a") + "/.", uniqueName("gone") + "-deleted"}) {
            User user = new User();
            user.setLogin(login);
            assertThatThrownBy(() -> userService.save(user)).as(login).isInstanceOf(IllegalArgumentException.class);
        }
        assertThat(new File(configuration.getDataFolder().getParentFile(), "resources")).doesNotExist();
    }

    @Test
    void renameToALoginThatLeavesTheDataFolderIsRefused() throws Exception {
        User user = loginAs(createUser());
        String login = user.getLogin();

        User loaded = userService.find(user.getId());
        loaded.setLogin("../" + login);
        assertThatThrownBy(() -> userService.save(loaded)).isInstanceOf(IllegalArgumentException.class);

        assertThat(userService.find(user.getId()).getLogin()).isEqualTo(login);
    }

    @Test
    void loginsThatDifferOnlyInCaseAreOneLogin() throws Exception {
        String login = uniqueName("carol");
        User carol = createUser(login, "pw", false);

        assertThat(userService.isLoginAvailable(null, login.toUpperCase())).isFalse();
        assertThat(userService.isLoginAvailable(carol, login.toUpperCase())).isTrue();
        User other = new User();
        other.setLogin(login.toUpperCase());
        assertThatThrownBy(() -> userService.save(other)).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void renameMovesTheDataFolder() throws Exception {
        User user = loginAs(createUser());
        String oldLogin = user.getLogin();
        File oldFolder = configuration.getUserDataFolder(user);
        Files.writeString(new File(oldFolder, "note.txt").toPath(), "mine");

        String newLogin = uniqueName("renamed");
        User loaded = userService.find(user.getId());
        loaded.setLogin(newLogin);
        User saved = userService.save(loaded);

        assertThat(saved.getLogin()).isEqualTo(newLogin);
        assertThat(oldFolder).doesNotExist();
        assertThat(new File(configuration.getUserDataFolder(saved), "note.txt")).hasContent("mine");
        assertThat(userService.findByName(oldLogin)).isNull();
        assertThat(userService.authenticate(newLogin, DEFAULT_PASSWORD)).isTrue();

        // the old login is free, and whoever takes it gets a folder of their own
        User next = createUser(oldLogin, "pw", false);
        assertThat(configuration.getUserDataFolder(next).list()).isEmpty();
    }

    @Test
    void renameToAFolderThatExistsIsRefused() throws Exception {
        User user = loginAs(createUser());
        String taken = uniqueName("leftover");
        assertThat(new File(configuration.getDataFolder(), taken).mkdirs()).isTrue();

        User loaded = userService.find(user.getId());
        loaded.setLogin(taken);
        assertThatThrownBy(() -> userService.save(loaded)).isInstanceOf(IllegalStateException.class);
        assertThat(userService.find(user.getId()).getLogin()).isEqualTo(user.getLogin());
    }

    @Test
    void aLoginFromBeforeTheRulesStillSaves() throws Exception {
        User user = createUser();
        // as a database from before the rules holds it
        String odd = uniqueName("old") + "-deleted";
        jdbc.update("UPDATE users SET login = ? WHERE id = ?", odd, user.getId());

        User loaded = userService.findByName(odd);
        assertThat(loaded).isNotNull();
        loaded.setFullName("Still here");
        assertThat(userService.save(loaded).getFullName()).isEqualTo("Still here");
    }
}
