package com.github.enerccio.llm.commons.ui.widgets;

import com.vaadin.flow.data.provider.DataProvider;

import java.util.List;

/** The data of a table that keeps the ids of its rows and loads the rows when they are shown, with check boxes on the rows. */
public interface BackendTableProvider<TI extends BackendTableItem> extends DataProvider<TI, Void> {
    /** The number of rows. */
    int size();
    /** Sets the ids of the rows. */
    void setIds(List<Long> ids);
    /** Removes the row of the id. */
    void remove(Long id);
    /** Ticks or unticks the row. */
    void setChecked(TI item, boolean value);
    /** Ticks or unticks the row of the id. */
    void setChecked(Long id, boolean value);
    /** Ticks or unticks every row. */
    void setChecked(boolean value);
    /** The ids of the ticked rows. */
    List<Long> getCheckedIds();
    /** Whether the row is ticked. */
    boolean isChecked(TI item);
}
