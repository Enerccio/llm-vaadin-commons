package com.github.enerccio.llm.commons.ui.widgets;

import java.util.Objects;

/** A row of a table loaded through a {@link BackendTableProvider}, by the id of its object. */
public class BackendTableItem {
    protected final Long id;

    /** A row without an id. */
    public BackendTableItem() {
        id = null;
    }

    /** A row of the object with the id. */
    public BackendTableItem(Long id) {
        this.id = id;
    }

    /** The id of the object of the row. */
    public Long getId() {
        return id;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (o == null || getClass() != o.getClass()) return false;

        BackendTableItem that = (BackendTableItem) o;
        return Objects.equals(id, that.id);
    }

    @Override
    public int hashCode() {
        return Objects.hashCode(id);
    }
}
