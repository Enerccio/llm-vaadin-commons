package com.github.enerccio.llm.commons.domain;

import com.github.enerccio.llm.commons.domain.repository.impl.StaleSaves;
import com.github.enerccio.llm.commons.domain.repository.impl.StaleSaves.Mode;
import com.github.enerccio.llm.commons.test.PlatformTestBase;
import com.github.enerccio.llm.commons.test.entities.TestShelf;
import com.github.enerccio.llm.commons.test.entities.TestShelfService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Stale saves ({@link StaleSaves}): a save from a copy read before the last save of the row is refused in the tests
 * ({@code FAIL}, the build's mode), a save from a fresh copy is not, and the mode can switch it off.
 */
class StaleSavesTest extends PlatformTestBase {

    @Autowired
    private TestShelfService shelves;

    private Mode before;

    @BeforeEach
    void setUp() throws Exception {
        before = StaleSaves.getMode();
        StaleSaves.setMode(Mode.FAIL);
        login();
    }

    @AfterEach
    void restoreMode() {
        StaleSaves.setMode(before);
    }

    private TestShelf saved(String name) throws Exception {
        TestShelf shelf = new TestShelf();
        shelf.setName(name);
        return shelves.save(shelf);
    }

    @Test
    void aCopyReadBeforeTheLastSaveIsRefused() throws Exception {
        TestShelf shelf = saved("first");
        TestShelf old = shelves.find(shelf.getId());
        shelves.evict(old);
        TestShelf fresh = shelves.find(shelf.getId());
        Thread.sleep(5);
        fresh.setName("second");
        shelves.save(fresh);

        old.setName("puts back the first");
        assertThatThrownBy(() -> shelves.save(old)).isInstanceOf(StaleSaves.StaleSaveException.class)
                .hasMessageContaining("Stale save of TestShelf");
        assertThat(shelves.find(shelf.getId()).getName()).isEqualTo("second");
    }

    @Test
    void aFreshCopyIsSaved() throws Exception {
        TestShelf shelf = saved("first");
        Thread.sleep(5);
        TestShelf fresh = shelves.find(shelf.getId());
        fresh.setName("second");

        assertThatCode(() -> shelves.save(fresh)).doesNotThrowAnyException();
        assertThat(StaleSaves.lastSave(fresh)).isNotNull();
    }

    @Test
    void offLetsAStaleSaveThrough() throws Exception {
        TestShelf shelf = saved("first");
        TestShelf old = shelves.find(shelf.getId());
        shelves.evict(old);
        TestShelf fresh = shelves.find(shelf.getId());
        Thread.sleep(5);
        fresh.setName("second");
        shelves.save(fresh);
        StaleSaves.setMode(Mode.OFF);

        old.setName("third");
        assertThatCode(() -> shelves.save(old)).doesNotThrowAnyException();
    }
}
