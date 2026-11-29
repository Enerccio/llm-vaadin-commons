package com.github.enerccio.llm.commons.test.entities;

import com.github.enerccio.llm.commons.domain.model.ExtendableEntity;
import com.github.enerccio.llm.commons.domain.traits.CleanupReference;
import com.github.enerccio.llm.commons.domain.traits.CleanupReference.Policy;
import com.github.enerccio.llm.commons.domain.traits.ExtendedAttribute;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.persistence.Transient;

/**
 * A test entity (table {@code test_cards}) with one reference of every kind the cleanup knows:
 * <ul>
 *     <li>{@link #getShelf()}: the shelf it belongs to ({@code OWNED_BY}, an association);</li>
 *     <li>{@link #getSeeAlso()}: another card ({@code STRONG}, an association);</li>
 *     <li>{@link #getNote()}: a note it owns ({@code OWNS});</li>
 *     <li>{@link #getPinnedShelfId()}: a shelf by id in a column ({@code WEAK}, a persistent soft reference);</li>
 *     <li>{@link #getLinkedCard()}: a card by id in the extended attributes ({@code STRONG}, a soft reference SQL can't
 *     search).</li>
 * </ul>
 */
@Entity
@Table(name = "test_cards")
public class TestCard extends ExtendableEntity {

    @Column
    private String name;

    @ManyToOne
    @JoinColumn(name = "shelf_id")
    @CleanupReference(Policy.OWNED_BY)
    private TestShelf shelf;

    @ManyToOne
    @JoinColumn(name = "see_also_id")
    private TestCard seeAlso;

    @ManyToOne
    @JoinColumn(name = "note_id")
    @CleanupReference(Policy.OWNS)
    private TestNote note;

    @Column(name = "pinned_shelf_id")
    @CleanupReference(value = Policy.WEAK, target = TestShelf.class)
    private Long pinnedShelfId;

    @Transient
    @ExtendedAttribute
    @CleanupReference(target = TestCard.class)
    private Long linkedCard;

    /** The label in the trash. */
    public String getName() {
        return name;
    }

    /** Sets the label. */
    public void setName(String name) {
        this.name = name;
    }

    /** The shelf the card belongs to. */
    public TestShelf getShelf() {
        return shelf;
    }

    /** Sets the shelf. */
    public void setShelf(TestShelf shelf) {
        this.shelf = shelf;
    }

    /** A card this one names (strong). */
    public TestCard getSeeAlso() {
        return seeAlso;
    }

    /** Sets the named card. */
    public void setSeeAlso(TestCard seeAlso) {
        this.seeAlso = seeAlso;
    }

    /** The note the card owns. */
    public TestNote getNote() {
        return note;
    }

    /** Sets the note. */
    public void setNote(TestNote note) {
        this.note = note;
    }

    /** The id of a pinned shelf (weak, cleared when the shelf is purged). */
    public Long getPinnedShelfId() {
        return pinnedShelfId;
    }

    /** Sets the pinned shelf. */
    public void setPinnedShelfId(Long pinnedShelfId) {
        this.pinnedShelfId = pinnedShelfId;
    }

    /** The id of a linked card, in the extended attributes (strong). */
    public Long getLinkedCard() {
        return linkedCard;
    }

    /** Sets the linked card. */
    public void setLinkedCard(Long linkedCard) {
        this.linkedCard = linkedCard;
    }
}
