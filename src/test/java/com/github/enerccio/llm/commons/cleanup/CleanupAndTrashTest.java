package com.github.enerccio.llm.commons.cleanup;

import com.github.enerccio.llm.commons.domain.model.BaseEntity;
import com.github.enerccio.llm.commons.domain.security.model.User;
import com.github.enerccio.llm.commons.domain.service.CleanupService;
import com.github.enerccio.llm.commons.domain.service.CleanupService.CleanupContributor;
import com.github.enerccio.llm.commons.domain.service.CleanupService.CleanupPlan;
import com.github.enerccio.llm.commons.domain.service.CleanupService.EntityKey;
import com.github.enerccio.llm.commons.domain.service.CleanupService.ReferenceDescriptor;
import com.github.enerccio.llm.commons.domain.service.TrashService;
import com.github.enerccio.llm.commons.domain.service.TrashService.DeleteResult;
import com.github.enerccio.llm.commons.domain.service.TrashService.RestoreResult;
import com.github.enerccio.llm.commons.domain.service.TrashService.TrashFilter;
import com.github.enerccio.llm.commons.domain.service.TrashService.TrashItem;
import com.github.enerccio.llm.commons.domain.traits.CleanupReference.Policy;
import com.github.enerccio.llm.commons.test.PlatformTestBase;
import com.github.enerccio.llm.commons.test.entities.TestCard;
import com.github.enerccio.llm.commons.test.entities.TestCardService;
import com.github.enerccio.llm.commons.test.entities.TestNote;
import com.github.enerccio.llm.commons.test.entities.TestNoteService;
import com.github.enerccio.llm.commons.test.entities.TestShelf;
import com.github.enerccio.llm.commons.test.entities.TestShelfService;
import com.github.enerccio.llm.commons.test.entities.TestTrashPolicy;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The cleanup and the trash ({@code CleanupServiceImpl}) on the platform's own test entities ({@code test.entities}): a
 * shelf owns its cards, a card owns a note, names another card strongly (an association and an id in the extended
 * attributes) and pins a shelf weakly.
 * <p>
 * The database is shared by the tests of the fork and a purge purges everything purgeable, so the tests assert on their
 * own rows only.
 */
class CleanupAndTrashTest extends PlatformTestBase {

    @Autowired
    private TestShelfService shelves;

    @Autowired
    private TestCardService cards;

    @Autowired
    private TestNoteService notes;

    @Autowired
    private CleanupService cleanupService;

    @Autowired
    private TrashService trashService;

    @Autowired
    private TestTrashPolicy policy;

    @Autowired
    private JdbcTemplate jdbc;

    @BeforeEach
    void setUp() {
        policy.reset();
    }

    private TestShelf shelf(String name) throws Exception {
        TestShelf shelf = new TestShelf();
        shelf.setName(name);
        return shelves.save(shelf);
    }

    private TestNote note(String name) throws Exception {
        TestNote note = new TestNote();
        note.setName(name);
        return notes.save(note);
    }

    private TestCard card(TestShelf shelf, String name) throws Exception {
        TestCard card = new TestCard();
        card.setName(name);
        card.setShelf(shelf);
        return cards.save(card);
    }

    private TestCard change(TestCard card, java.util.function.Consumer<TestCard> change) throws Exception {
        TestCard stored = cards.find(card.getId());
        change.accept(stored);
        return cards.save(stored);
    }

    private static EntityKey key(BaseEntity entity) {
        return new EntityKey(entity.getClass(), entity.getId());
    }

    private static String table(BaseEntity entity) {
        return entity instanceof TestShelf ? "test_shelves" : entity instanceof TestCard ? "test_cards" : "test_notes";
    }

    private boolean exists(BaseEntity entity) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM " + table(entity) + " WHERE id = ?", Integer.class, entity.getId()) > 0;
    }

    private boolean deleted(BaseEntity entity) {
        return Boolean.TRUE.equals(jdbc.queryForObject("SELECT is_deleted FROM " + table(entity) + " WHERE id = ?", Boolean.class,
                entity.getId()));
    }

    private Long pinnedShelf(TestCard card) {
        return jdbc.queryForObject("SELECT pinned_shelf_id FROM test_cards WHERE id = ?", Long.class, card.getId());
    }

    private String name(TestCard card) {
        return jdbc.queryForObject("SELECT name FROM test_cards WHERE id = ?", String.class, card.getId());
    }

    private CleanupPlan purge() throws Exception {
        User user = currentUser.getId() == null ? null : userService.find(currentUser.getId());
        loginAdmin();
        try {
            return cleanupService.purge();
        } finally {
            if (user != null) {
                loginAs(user);
            }
        }
    }

    // --- the reference model -----------------------------------------------------------------------------------------

    @Test
    void theReferenceModelKnowsEveryKindOfReference() throws Exception {
        loginAdmin();
        List<ReferenceDescriptor> model = cleanupService.getReferenceModel();

        assertThat(model).filteredOn(d -> d.getReferrerType() == TestCard.class)
                .extracting(ReferenceDescriptor::getField, ReferenceDescriptor::getPolicy, ReferenceDescriptor::isAssociation,
                        ReferenceDescriptor::isPersistent)
                .contains(
                        org.assertj.core.groups.Tuple.tuple("shelf", Policy.OWNED_BY, true, true),
                        org.assertj.core.groups.Tuple.tuple("seeAlso", Policy.STRONG, true, true),
                        org.assertj.core.groups.Tuple.tuple("note", Policy.OWNS, true, true),
                        org.assertj.core.groups.Tuple.tuple("pinnedShelfId", Policy.WEAK, false, true),
                        org.assertj.core.groups.Tuple.tuple("linkedCard", Policy.STRONG, false, false));
    }

    @Test
    void onlyAdministratorsAnalyseAndPurge() throws Exception {
        login();

        assertThatThrownBy(() -> cleanupService.getReferenceModel()).isInstanceOf(SecurityException.class);
        assertThatThrownBy(() -> cleanupService.analyze()).isInstanceOf(SecurityException.class);
        assertThatThrownBy(() -> cleanupService.purge()).isInstanceOf(SecurityException.class);
    }

    // --- purge ---------------------------------------------------------------------------------------------------------

    @Test
    void aDeletedShelfIsPurgedWithItsCardsAndTheirNotes() throws Exception {
        login();
        TestShelf shelf = shelf(uniqueName("shelf"));
        TestNote note = note("note");
        TestCard card = change(card(shelf, "card"), c -> c.setNote(note));
        shelves.delete(shelves.find(shelf.getId()), false);

        CleanupPlan plan = purge();

        assertThat(plan.getPurge()).contains(key(shelf), key(card), key(note));
        assertThat(exists(shelf)).isFalse();
        assertThat(exists(card)).isFalse();
        assertThat(exists(note)).as("owned by the card").isFalse();
    }

    @Test
    void aNoteThatAnotherCardOwnsStays() throws Exception {
        login();
        TestShelf gone = shelf(uniqueName("gone"));
        TestShelf kept = shelf(uniqueName("kept"));
        TestNote shared = note("shared");
        TestCard deletedCard = change(card(gone, "deleted"), c -> c.setNote(shared));
        TestCard liveCard = change(card(kept, "live"), c -> c.setNote(shared));
        shelves.delete(shelves.find(gone.getId()), false);

        purge();

        assertThat(exists(deletedCard)).isFalse();
        assertThat(exists(shared)).as("the live card still owns it").isTrue();
        assertThat(exists(liveCard)).isTrue();
    }

    @Test
    void aStrongAssociationKeepsADeletedCardUntilItsReferrerGoesToo() throws Exception {
        login();
        TestShelf shelf = shelf(uniqueName("shelf"));
        TestCard named = card(shelf, "named");
        TestCard target = cards.find(named.getId());
        TestCard referrer = change(card(shelf, "referrer"), c -> c.setSeeAlso(target));
        cards.delete(cards.find(named.getId()), false);

        CleanupPlan plan = purge();

        assertThat(plan.getBlocked()).containsKey(key(named));
        assertThat(exists(named)).isTrue();

        cards.delete(cards.find(referrer.getId()), false);
        purge();

        assertThat(exists(named)).isFalse();
        assertThat(exists(referrer)).isFalse();
    }

    @Test
    void aSoftReferenceInTheExtendedAttributesKeepsADeletedCard() throws Exception {
        login();
        TestShelf shelf = shelf(uniqueName("shelf"));
        TestCard linked = card(shelf, "linked");
        TestCard referrer = change(card(shelf, "referrer"), c -> c.setLinkedCard(linked.getId()));
        cards.delete(cards.find(linked.getId()), false);

        CleanupPlan plan = purge();

        assertThat(plan.getBlocked()).containsKey(key(linked));
        assertThat(exists(linked)).isTrue();

        cards.delete(cards.find(referrer.getId()), false);
        purge();

        assertThat(exists(linked)).isFalse();
    }

    @Test
    void aWeakReferenceIsClearedWhenItsShelfIsPurged() throws Exception {
        login();
        TestShelf pinned = shelf(uniqueName("pinned"));
        TestShelf home = shelf(uniqueName("home"));
        TestCard card = change(card(home, "card"), c -> c.setPinnedShelfId(pinned.getId()));
        shelves.delete(shelves.find(pinned.getId()), false);

        purge();

        assertThat(exists(pinned)).isFalse();
        assertThat(exists(card)).isTrue();
        assertThat(pinnedShelf(card)).isNull();
    }

    @Test
    void aContributorKeepsWhatItStillUses() throws Exception {
        login();
        TestShelf shelf = shelf(uniqueName("shelf"));
        shelves.delete(shelves.find(shelf.getId()), false);
        CleanupContributor contributor = new CleanupContributor() {
            @Override
            public void collectReferences(Set<EntityKey> candidates, CleanupService.BlockSink sink) {
                if (candidates.contains(key(shelf))) {
                    sink.block(key(shelf), "in use by the test");
                }
            }
        };
        cleanupService.registerContributor(contributor);
        try {
            CleanupPlan plan = purge();

            assertThat(plan.getBlocked()).containsKey(key(shelf));
            assertThat(plan.getBlocked().get(key(shelf)).getReasons()).anySatisfy(r -> assertThat(r).contains("in use by the test"));
            assertThat(exists(shelf)).isTrue();
        } finally {
            cleanupService.unregisterContributor(contributor);
        }
        purge();
        assertThat(exists(shelf)).isFalse();
    }

    // --- the trash -----------------------------------------------------------------------------------------------------

    @Test
    void aUserSeesAndRestoresOnlyTheirOwnTrash() throws Exception {
        User first = login();
        TestShelf mine = shelf(uniqueName("first"));
        shelves.delete(shelves.find(mine.getId()), false);
        User second = login();
        TestShelf theirs = shelf(uniqueName("second"));
        shelves.delete(shelves.find(theirs.getId()), false);

        TrashFilter shelvesOnly = new TrashFilter(first.getId(), TestShelf.class);
        assertThat(trashService.find(shelvesOnly, 0, 100)).extracting(TrashItem::key)
                .as("the owner filter is ignored for a user").containsExactly(key(theirs));
        assertThat(trashService.count(shelvesOnly)).isEqualTo(1);

        RestoreResult result = trashService.restore(List.of(key(mine)));
        assertThat(result.getRestored()).as("skipped like a key that does not exist").isEmpty();
        assertThat(deleted(mine)).isTrue();

        loginAdmin();
        assertThat(trashService.find(shelvesOnly, 0, 100)).extracting(TrashItem::key, TrashItem::label, TrashItem::ownerId)
                .containsExactly(org.assertj.core.groups.Tuple.tuple(key(mine), mine.getName(), first.getId()));
        assertThat(trashService.find(new TrashFilter(second.getId(), TestShelf.class), 0, 100)).extracting(TrashItem::key)
                .containsExactly(key(theirs));
    }

    @Test
    void theTrashIsPagedNewestFirst() throws Exception {
        login();
        List<TestShelf> created = new ArrayList<>();
        for (int i = 0; i < 5; i++) {
            TestShelf shelf = shelf("shelf " + i);
            created.add(shelf);
            shelves.delete(shelves.find(shelf.getId()), false);
            Thread.sleep(5);
        }
        TrashFilter filter = new TrashFilter(null, TestShelf.class);

        List<TrashItem> pages = new ArrayList<>();
        pages.addAll(trashService.find(filter, 0, 2));
        pages.addAll(trashService.find(filter, 2, 2));
        pages.addAll(trashService.find(filter, 4, 2));

        assertThat(trashService.count(filter)).isEqualTo(5);
        assertThat(pages).extracting(TrashItem::label).containsExactly("shelf 4", "shelf 3", "shelf 2", "shelf 1", "shelf 0");
        assertThat(pages).allSatisfy(item -> assertThat(item.extendable()).isTrue());
        assertThat(new HashSet<>(pages.stream().map(TrashItem::key).toList()))
                .isEqualTo(new HashSet<>(created.stream().map(CleanupAndTrashTest::key).toList()));
    }

    @Test
    void aRestoredShelfBringsBackItsCards() throws Exception {
        login();
        TestShelf shelf = shelf(uniqueName("shelf"));
        TestCard first = card(shelf, "first");
        TestCard second = card(shelf, "second");
        shelves.delete(shelves.find(shelf.getId()), false);
        assertThat(deleted(first)).isTrue();

        RestoreResult result = trashService.restore(List.of(key(shelf)));

        assertThat(result.isBlocked()).isFalse();
        assertThat(result.getRestored()).containsExactlyInAnyOrder(key(shelf), key(first), key(second));
        assertThat(deleted(shelf)).isFalse();
        assertThat(deleted(first)).isFalse();
        assertThat(deleted(second)).isFalse();
        assertThat(policy.changed).anySatisfy(selection -> assertThat(selection).contains(key(shelf), key(first)));
    }

    @Test
    void aCardOfADeletedShelfComesBackOnlyWithIt() throws Exception {
        login();
        TestShelf shelf = shelf(uniqueName("shelf"));
        TestCard card = card(shelf, "card");
        shelves.delete(shelves.find(shelf.getId()), false);

        RestoreResult alone = trashService.restore(List.of(key(card)));

        assertThat(alone.isBlocked()).isTrue();
        assertThat(alone.getBlocked().get(key(card))).extracting(TrashService.Blocker::parent).contains(key(shelf));
        assertThat(alone.getBlockedLabels()).containsEntry(key(card), "card");
        assertThat(deleted(card)).isTrue();

        RestoreResult together = trashService.restore(List.of(key(card), key(shelf)));

        assertThat(together.isBlocked()).isFalse();
        assertThat(deleted(card)).isFalse();
        assertThat(deleted(shelf)).isFalse();
    }

    @Test
    void aCardDeletedOnItsOwnBeforeStaysWhenItsShelfComesBack() throws Exception {
        login();
        TestShelf shelf = shelf(uniqueName("shelf"));
        TestCard kept = card(shelf, "kept");
        TestCard alone = card(shelf, "deleted alone");
        cards.delete(cards.find(alone.getId()), false);
        shelves.delete(shelves.find(shelf.getId()), false);

        RestoreResult result = trashService.restore(List.of(key(shelf)));

        assertThat(result.getRestored()).containsExactlyInAnyOrder(key(shelf), key(kept));
        assertThat(deleted(alone)).isTrue();
        assertThat(trashService.restore(List.of(key(alone))).getRestored()).as("by itself, now that its shelf is back")
                .containsExactly(key(alone));
    }

    @Test
    void cardsABulkDeleteTookComeBackButNotOneDeletedBefore() throws Exception {
        login();
        TestShelf shelf = shelf(uniqueName("shelf"));
        TestCard kept = card(shelf, "kept");
        TestCard alone = card(shelf, "deleted alone");
        cards.delete(cards.find(alone.getId()), false);
        shelves.bulkDelete(shelves.find(shelf.getId()));
        assertThat(deleted(kept)).isTrue();

        RestoreResult result = trashService.restore(List.of(key(shelf)));

        assertThat(result.getRestored()).as("a row without a restore point comes back with its owner")
                .containsExactlyInAnyOrder(key(shelf), key(kept));
        assertThat(deleted(alone)).isTrue();
    }

    // --- delete for good -----------------------------------------------------------------------------------------------

    @Test
    void aShelfIsDeletedForGoodWithItsCardsAndThePolicyHearsAfterTheCommit() throws Exception {
        login();
        TestShelf shelf = shelf(uniqueName("shelf"));
        TestCard card = card(shelf, "card");
        shelves.delete(shelves.find(shelf.getId()), false);

        DeleteResult result = trashService.deletePermanently(List.of(key(shelf)));

        assertThat(result.isBlocked()).isFalse();
        assertThat(result.getDeleted()).contains(key(shelf), key(card));
        assertThat(exists(shelf)).isFalse();
        assertThat(exists(card)).isFalse();
        assertThat(policy.before).containsExactly(Set.of(key(shelf)));
        assertThat(policy.after).hasSize(1);
        assertThat(policy.after.getFirst()).contains(key(shelf), key(card));
    }

    @Test
    void onlyTheTypesOfThePolicyAreDeletedForGood() throws Exception {
        login();
        TestNote note = note("note");
        notes.delete(notes.find(note.getId()), false);

        assertThatThrownBy(() -> trashService.deletePermanently(List.of(key(note)))).isInstanceOf(IllegalArgumentException.class);
        assertThat(trashService.getPermanentlyDeletableTypes()).containsExactly(TestShelf.class, TestCard.class);
        assertThat(exists(note)).isTrue();
    }

    @Test
    void aRefusedDeleteRollsBackWhatThePolicyMovedAndTellsItNothingAfter() throws Exception {
        login();
        TestShelf shelf = shelf(uniqueName("shelf"));
        TestNote note = note("note");
        TestCard card = change(card(shelf, "card"), c -> c.setNote(note));
        cards.delete(cards.find(card.getId()), false);
        policy.onBefore = () -> jdbc.update("UPDATE test_cards SET name = 'moved' WHERE id = ?", card.getId());

        DeleteResult result = trashService.deletePermanently(List.of(key(card)));

        assertThat(result.isBlocked()).as("the note would go with it, the policy does not say it may").isTrue();
        assertThat(result.getBlocked().get(key(card))).anySatisfy(reason -> assertThat(reason).contains("belongs to it"));
        assertThat(result.getDeleted()).isEmpty();
        assertThat(exists(card)).isTrue();
        assertThat(exists(note)).isTrue();
        assertThat(name(card)).as("the write of beforePermanentDelete is rolled back").isEqualTo("card");
        assertThat(policy.before).hasSize(1);
        assertThat(policy.after).isEmpty();
    }

    @Test
    void aCardThatALiveCardNamesIsNotDeletedForGood() throws Exception {
        login();
        TestShelf shelf = shelf(uniqueName("shelf"));
        TestCard named = card(shelf, "named");
        TestCard target = cards.find(named.getId());
        change(card(shelf, "referrer"), c -> c.setSeeAlso(target));
        cards.delete(cards.find(named.getId()), false);

        DeleteResult result = trashService.deletePermanently(List.of(key(named)));

        assertThat(result.isBlocked()).isTrue();
        assertThat(exists(named)).isTrue();
        assertThat(policy.after).isEmpty();
    }

    @Test
    void anotherUsersObjectIsNotDeletedForGood() throws Exception {
        login();
        TestShelf shelf = shelf(uniqueName("shelf"));
        shelves.delete(shelves.find(shelf.getId()), false);
        login();

        DeleteResult result = trashService.deletePermanently(List.of(key(shelf)));

        assertThat(result.getDeleted()).isEmpty();
        assertThat(exists(shelf)).isTrue();
    }
}
