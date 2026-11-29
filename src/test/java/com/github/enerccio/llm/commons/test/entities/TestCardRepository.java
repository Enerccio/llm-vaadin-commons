package com.github.enerccio.llm.commons.test.entities;

import com.github.enerccio.llm.commons.domain.repository.impl.JpaExtendableRepository;

import java.util.List;

/** The repository of the {@link TestCard}s. */
public class TestCardRepository extends JpaExtendableRepository<TestCard> {

    @Override
    protected Class<TestCard> getEntityClass() {
        return TestCard.class;
    }

    /** The cards of the shelf that are not deleted. */
    public List<TestCard> findByShelf(TestShelf shelf) {
        return getEntityManager().createQuery("SELECT c FROM TestCard c WHERE c.shelf = :shelf AND c.deleted = false", TestCard.class)
                .setParameter("shelf", shelf).getResultList();
    }

    /** Soft deletes the cards of the shelf in one update, as an application's bulk delete does (no restore point). */
    public void bulkDeleteByShelf(TestShelf shelf) {
        getEntityManager().createQuery("UPDATE TestCard c SET c.deleted = true WHERE c.shelf = :shelf AND c.deleted = false")
                .setParameter("shelf", shelf).executeUpdate();
    }
}
