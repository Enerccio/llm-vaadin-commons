package com.github.enerccio.llm.commons.domain;

import com.github.enerccio.llm.commons.domain.model.impl.Tag;
import com.github.enerccio.llm.commons.domain.service.TagRelationService;
import com.github.enerccio.llm.commons.domain.service.TagService;
import com.github.enerccio.llm.commons.domain.service.TagService.TagUsage;
import com.github.enerccio.llm.commons.test.PlatformTestBase;
import com.github.enerccio.llm.commons.test.entities.TestCard;
import com.github.enerccio.llm.commons.test.entities.TestCardService;
import com.github.enerccio.llm.commons.test.entities.TestShelf;
import com.github.enerccio.llm.commons.test.entities.TestShelfService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Tags and their relations ({@code TagServiceImpl}, {@code TagRelationServiceImpl}, {@code JpaTagRelationRepository}) on the
 * test cards: values per user, plain and negative relations, rename, merge and delete.
 */
class TagServiceTest extends PlatformTestBase {

    @Autowired
    private TagService tagService;

    @Autowired
    private TagRelationService relations;

    @Autowired
    private TestShelfService shelves;

    @Autowired
    private TestCardService cards;

    private TestShelf shelf;

    @BeforeEach
    void setUp() throws Exception {
        login();
        TestShelf s = new TestShelf();
        s.setName("shelf");
        shelf = shelves.save(s);
    }

    private TestCard card(String name) throws Exception {
        TestCard card = new TestCard();
        card.setName(name);
        card.setShelf(shelf);
        return cards.save(card);
    }

    @Test
    void aValueIsOneTagPerUserWhateverTheCase() throws Exception {
        Tag first = tagService.getOrCreateForUser("  Harbour ");

        assertThat(first.getValue()).isEqualTo("Harbour");
        assertThat(tagService.getOrCreateForUser("harbour").getId()).isEqualTo(first.getId());
        assertThat(tagService.getOrCreateForUser("  ")).isNull();

        login();
        assertThat(tagService.getOrCreateForUser("Harbour").getId()).as("another user has their own").isNotEqualTo(first.getId());
    }

    @Test
    void searchAndCountTheTagsOfTheUser() throws Exception {
        tagService.getOrCreateForUser("apple");
        tagService.getOrCreateForUser("pineapple");
        tagService.getOrCreateForUser("pear");

        assertThat(tagService.searchTagsForUser("APPLE", 0, 10)).extracting(Tag::getValue).containsExactly("apple", "pineapple");
        assertThat(tagService.searchTagsForUser("", 1, 1)).extracting(Tag::getValue).containsExactly("pear");
        assertThat(tagService.countTagsForUser("p")).isEqualTo(3);
    }

    @Test
    void plainAndNegativeRelations() throws Exception {
        Tag sea = tagService.getOrCreateForUser("sea");
        TestCard a = card("a");
        TestCard b = card("b");
        relations.createRelation(sea, a);
        relations.createRelation(sea, b, true);

        assertThat(relations.getTagsForObject(a)).extracting(Tag::getValue).containsExactly("sea");
        assertThat(relations.getTagsForObject(b)).as("a negative tag is not a plain one").isEmpty();
        assertThat(relations.getTagsForObject(b, true)).extracting(Tag::getValue).containsExactly("sea");
        assertThat(relations.getObjectIdsForTag(sea, TestCard.class)).containsExactly(a.getId());
        assertThat(relations.getObjectsForTag(sea, TestCard.class)).extracting(TestCard::getName).containsExactly("a");
        assertThat(relations.getTagsForObjects(List.of(a.getId(), b.getId()), TestCard.class)).containsOnlyKeys(a.getId());
        assertThat(relations.countRelationsByTag()).containsEntry(sea.getId(), 2L);

        relations.removeRelation(sea, a);
        assertThat(relations.getTagsForObject(a)).isEmpty();
    }

    @Test
    void renameRefusesAValueAnotherTagHas() throws Exception {
        Tag sea = tagService.getOrCreateForUser("sea");
        Tag ocean = tagService.getOrCreateForUser("ocean");

        assertThat(tagService.findRenameConflict(sea, " OCEAN ").getId()).isEqualTo(ocean.getId());
        assertThatThrownBy(() -> tagService.rename(sea, "Ocean")).isInstanceOf(RuntimeException.class);
        assertThatThrownBy(() -> tagService.rename(sea, " ")).isInstanceOf(IllegalArgumentException.class);

        assertThat(tagService.rename(sea, "Sea shore").getValue()).isEqualTo("Sea shore");
        assertThat(tagService.findRenameConflict(sea, "sea shore")).as("the tag itself is no conflict").isNull();
    }

    @Test
    void mergeMovesTheRelationsWithoutTaggingTwice() throws Exception {
        Tag sea = tagService.getOrCreateForUser("sea");
        Tag ocean = tagService.getOrCreateForUser("ocean");
        TestCard both = card("both");
        TestCard onlySea = card("only sea");
        relations.createRelation(sea, both);
        relations.createRelation(ocean, both);
        relations.createRelation(sea, onlySea);

        tagService.merge(sea, ocean);

        assertThat(relations.getTagsForObject(both)).extracting(Tag::getValue).containsExactly("ocean");
        assertThat(relations.getTagsForObject(onlySea)).extracting(Tag::getValue).containsExactly("ocean");
        assertThat(tagService.findUsageForUser()).extracting(u -> u.tag().getValue(), TagUsage::objects)
                .containsExactly(org.assertj.core.groups.Tuple.tuple("ocean", 2L));
    }

    @Test
    void deletingATagOrAnObjectTakesTheRelations() throws Exception {
        Tag sea = tagService.getOrCreateForUser("sea");
        Tag sky = tagService.getOrCreateForUser("sky");
        TestCard card = card("card");
        relations.createRelation(sea, card);
        relations.createRelation(sky, card);

        tagService.delete(tagService.find(sea.getId()), false);
        assertThat(relations.getTagsForObject(card)).extracting(Tag::getValue).containsExactly("sky");

        relations.deleteForObject(card, false);
        assertThat(relations.getTagsForObject(card)).isEmpty();
        assertThat(relations.countRelationsByTag()).doesNotContainKey(sky.getId());
    }

    @Test
    void aUserDoesNotSeeTheTagsOfAnother() throws Exception {
        Tag mine = tagService.getOrCreateForUser("mine");
        login();

        assertThat(tagService.searchTagsForUser("", 0, 100)).extracting(Tag::getId).doesNotContain(mine.getId());
        assertThat(tagService.findUsageForUser()).isEmpty();
        assertThat(tagService.findForUser(mine.getUuid())).as("the owned lookup; find(id) is the raw one").isNull();
    }
}
