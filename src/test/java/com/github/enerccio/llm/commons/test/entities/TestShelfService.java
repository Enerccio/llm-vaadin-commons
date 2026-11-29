package com.github.enerccio.llm.commons.test.entities;

import com.github.enerccio.llm.commons.domain.service.impl.ExtendableServiceImpl;
import com.github.enerccio.llm.commons.domain.traits.CommonTx;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * The service of the {@link TestShelf}s. A soft delete takes the cards with it, one by one ({@link #delete}) or in one
 * update ({@link #bulkDelete}, which marks no restore point), as the services of an application do.
 */
public class TestShelfService extends ExtendableServiceImpl<TestShelf, TestShelfRepository> {

    @Autowired
    private TestCardService cardService;

    @Autowired
    private TestCardRepository cardRepository;

    @Override
    @CommonTx
    public TestShelf delete(TestShelf shelf, boolean hard) throws Exception {
        if (!hard && shelf != null && shelf.getId() != null) {
            for (TestCard card : cardRepository.findByShelf(shelf)) {
                cardService.delete(card, false);
            }
        }
        return super.delete(shelf, hard);
    }

    /** A soft delete whose cards go in one update. */
    @CommonTx
    public TestShelf bulkDelete(TestShelf shelf) throws Exception {
        cardRepository.bulkDeleteByShelf(shelf);
        return super.delete(shelf, false);
    }
}
