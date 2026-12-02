package com.github.enerccio.llm.commons.domain;

import com.github.enerccio.llm.commons.domain.service.CleanupService.EntityKey;
import com.github.enerccio.llm.commons.domain.service.TrashService;
import com.github.enerccio.llm.commons.test.PlatformTestBase;
import com.github.enerccio.llm.commons.test.entities.TestCard;
import com.github.enerccio.llm.commons.test.entities.TestCardService;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Extended attributes ({@code ExtendableEntityListener}): the {@code @ExtendedAttribute} fields and the dynamic attributes of
 * extensions are written into {@code extendedContent} on save, read back into the fields, and kept by a save that does
 * not touch them.
 */
class ExtendedAttributesTest extends PlatformTestBase {

    /**
     * The ids stored in {@code linkedCard}: no card has them. The cards stay in the database the tests of the fork share, and
     * {@code linkedCard} is a strong reference of the cleanup, so a real id would keep another test's deleted card from its purge.
     */
    private static final long NO_CARD = 1_000_000_000L;

    @Autowired
    private TestCardService cards;

    @Autowired
    private TrashService trashService;

    @Autowired
    private JdbcTemplate jdbc;

    @BeforeEach
    void setUp() throws Exception {
        login();
    }

    private TestCard reread(TestCard card) throws Exception {
        TestCard found = cards.find(card.getId());
        cards.evict(found);
        return cards.find(card.getId());
    }

    @Test
    void aFieldAndTheDataOfAnExtensionTravelInTheExtendedContent() throws Exception {
        TestCard card = new TestCard();
        card.setName("card");
        card.setLinkedCard(NO_CARD + 42);
        JsonObject mine = new JsonObject();
        mine.addProperty("colour", "teal");
        card.getAttributes().add("myplugin", mine);
        card = cards.save(card);

        TestCard read = reread(card);

        assertThat(read.getLinkedCard()).isEqualTo(NO_CARD + 42);
        assertThat(read.getAttributes().getAsJsonObject("myplugin").get("colour").getAsString()).isEqualTo("teal");
        assertThat(jdbc.queryForObject("SELECT extendedContent IS NOT NULL FROM test_cards WHERE id = ?", Boolean.class, card.getId()))
                .isTrue();
    }

    @Test
    void anAttributeSetToNullIsNullOnTheSavedObjectToo() throws Exception {
        TestCard card = new TestCard();
        card.setName("card");
        card.setLinkedCard(NO_CARD + 3);
        card = cards.save(card);

        // a detached copy: the save merges it and returns the managed one, read with the old content
        TestCard detached = reread(card);
        cards.evict(detached);
        detached.setLinkedCard(null);
        TestCard saved = cards.save(detached);

        assertThat(saved.getLinkedCard()).isNull();
        assertThat(reread(card).getLinkedCard()).isNull();
        // saved again, the returned object does not bring the old value back
        saved.setName("again");
        cards.save(saved);
        assertThat(reread(card).getLinkedCard()).isNull();
    }

    @Test
    void theStoredJsonNamesTheFieldsAndTheAttributes() throws Exception {
        TestCard card = new TestCard();
        card.setName("card");
        card.setLinkedCard(NO_CARD + 7);
        JsonObject mine = new JsonObject();
        mine.addProperty("n", 1);
        card.getAttributes().add("myplugin", mine);
        card = cards.save(card);
        cards.delete(cards.find(card.getId()), false);

        JsonObject json = JsonParser.parseString(trashService.getExtendedContent(new EntityKey(TestCard.class, card.getId())))
                .getAsJsonObject();

        assertThat(json.get("linkedCard").getAsLong()).isEqualTo(NO_CARD + 7);
        assertThat(json.has("attributes_myplugin")).as("an extension's key is prefixed").isTrue();
        assertThat(json.has("deletedIn")).as("the restore point of the delete").isTrue();
    }

    @Test
    void aSaveThatChangesOnlyAColumnKeepsTheAttributes() throws Exception {
        TestCard card = new TestCard();
        card.setName("card");
        card.setLinkedCard(NO_CARD + 9);
        card = cards.save(card);

        TestCard read = reread(card);
        read.setName("renamed");
        cards.save(read);

        TestCard again = reread(card);
        assertThat(again.getName()).isEqualTo("renamed");
        assertThat(again.getLinkedCard()).isEqualTo(NO_CARD + 9);
    }

    @Test
    void aChangedAttributeIsSavedThroughTheService() throws Exception {
        TestCard card = new TestCard();
        card.setName("card");
        card = cards.save(card);

        TestCard read = reread(card);
        read.setLinkedCard(NO_CARD + 11);
        cards.save(read);

        assertThat(reread(card).getLinkedCard()).isEqualTo(NO_CARD + 11);
    }
}
