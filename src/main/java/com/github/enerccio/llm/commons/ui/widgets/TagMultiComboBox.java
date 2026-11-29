package com.github.enerccio.llm.commons.ui.widgets;

import com.github.enerccio.llm.commons.domain.model.BaseEntity;
import com.github.enerccio.llm.commons.domain.model.impl.Tag;
import com.github.enerccio.llm.commons.domain.service.TagRelationService;
import com.github.enerccio.llm.commons.domain.service.TagService;
import com.github.enerccio.llm.commons.domain.traits.*;
import com.github.enerccio.llm.commons.loc.L;
import com.github.enerccio.llm.commons.loc.Localization;
import com.github.enerccio.llm.commons.utils.UIUtils;
import com.vaadin.flow.component.combobox.MultiSelectComboBox;
import org.apache.commons.lang3.StringUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Configurable;

import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;

/**
 * A combo box of the tags of an object, plain or negative ones, which adds and removes them as the user picks them; a new text creates a
 * tag.
 */
@Configurable
@Extendable
public class TagMultiComboBox extends MultiSelectComboBox<Tag> {

    private static final Logger log = LoggerFactory.getLogger(TagMultiComboBox.class);

    @Autowired
    private TagService tagService;

    @Autowired
    private TagRelationService tagRelationService;

    @Autowired
    private Localization loc;

    private Long targetObjectId;
    private Class<?> targetClass;
    private boolean negative = false;
    private boolean loading = false;

    /** A combo box without a label. */
    public TagMultiComboBox() {
        this(null);
    }

    /** A combo box of plain tags with the label. */
    public TagMultiComboBox(String label) {
        this(label, false);
    }

    /** A combo box with the label, of negative tags when {@code negative} is true. */
    public TagMultiComboBox(String label, boolean negative) {
        super(label);
        this.negative = negative;
        setItemLabelGenerator(Tag::getValue);
        setAllowCustomValue(true);
        setClearButtonVisible(true);

        setupSearchDataProvider();

        addCustomValueSetListener(event -> {
            String customValue = event.getDetail();
            if (StringUtils.isBlank(customValue)) {
                return;
            }
            try {
                String trimmed = customValue.trim();
                List<Tag> matches = tagService.searchTagsForUser(trimmed, 0, 10);
                Tag matchedTag = matches.stream()
                        .filter(t -> StringUtils.equalsIgnoreCase(t.getValue(), trimmed))
                        .findFirst()
                        .orElse(null);

                if (matchedTag == null) {
                    matchedTag = new Tag();
                    matchedTag.setValue(trimmed);
                    matchedTag = tagService.save(matchedTag);
                    refreshData();
                }

                Set<Tag> currentSelected = new HashSet<>(getValue());
                currentSelected.add(matchedTag);
                setValue(currentSelected);
            } catch (Exception e) {
                UIUtils.showError(loc.getValue(L.ERROR_INTERNAL_SERVER_ERROR), e);
            }
        });

        addValueChangeListener(event -> {
            if (loading || targetObjectId == null || targetClass == null) {
                return;
            }
            syncRelations(event.getOldValue(), event.getValue());
        });
    }

    @PublicAPI(from = "1.0.0",
            returns = @APIReturn(type = void.class))
    private void setupSearchDataProvider() {
        setItems(query -> {
            try {
                String filter = query.getFilter().orElse("");
                return tagService.searchTagsForUser(filter, query.getOffset(), query.getLimit()).stream();
            } catch (Exception e) {
                log.error("Failed to fetch tags for filter: {}", query.getFilter().orElse(""), e);
                return Stream.empty();
            }
        });
    }

    /** Whether the box holds the negative tags. */
    @PublicAPI(from = "1.0.0",
            returns = @APIReturn(type = boolean.class))
    public boolean isNegative() {
        return negative;
    }

    /** Sets whether the box holds the negative tags. */
    @PublicAPI(from = "1.0.0",
            returns = @APIReturn(type = void.class),
            parameters = {@APIParameter(name = "negative", type = boolean.class)})
    public void setNegative(boolean negative) {
        this.negative = negative;
    }

    /** Loads the tags to choose from again. */
    @PublicAPI(from = "1.0.0",
            returns = @APIReturn(type = void.class))
    public void refreshData() {
        getDataProvider().refreshAll();
    }

    /** Shows the tags of the entity. */
    @PublicAPI(from = "1.0.0",
            returns = @APIReturn(type = void.class),
            parameters = {@APIParameter(name = "entity", type = BaseEntity.class)})
    public void setForEntity(BaseEntity entity) {
        setForEntity(entity, negative);
    }

    /** Shows the tags of the entity, the negative ones when {@code negative} is true. */
    @PublicAPI(from = "1.0.0",
            returns = @APIReturn(type = void.class),
            parameters = {@APIParameter(name = "entity", type = BaseEntity.class),
                    @APIParameter(name = "negative", type = boolean.class)})
    public void setForEntity(BaseEntity entity, boolean negative) {
        if (entity == null || entity.getId() == null) {
            setForEntity(null, null, negative);
        } else {
            setForEntity(entity.getId(), entity.getClass(), negative);
        }
    }

    /** Shows the tags of the object of the class with the id. */
    @PublicAPI(from = "1.0.0",
            returns = @APIReturn(type = void.class),
            parameters = {@APIParameter(name = "objectId", type = Long.class),
                    @APIParameter(name = "clazz", type = Class.class)})
    public void setForEntity(Long objectId, Class<?> clazz) {
        setForEntity(objectId, clazz, negative);
    }

    /** Shows the tags of the object of the class with the id, the negative ones when {@code negative} is true. */
    @PublicAPI(from = "1.0.0",
            returns = @APIReturn(type = void.class),
            parameters = {@APIParameter(name = "objectId", type = Long.class),
                    @APIParameter(name = "clazz", type = Class.class),
                    @APIParameter(name = "negative", type = boolean.class)},
            locals = {@APILocals(name = "entityTags", type = List.class),
                    @APILocals(name = "e", type = Exception.class)})
    public void setForEntity(Long objectId, Class<?> clazz, boolean negative) {
        this.targetObjectId = objectId;
        this.targetClass = clazz;
        this.negative = negative;

        refreshData();

        if (objectId == null || clazz == null) {
            loading = true;
            setValue(Collections.emptySet());
            loading = false;
            return;
        }

        try {
            loading = true;
            List<Tag> entityTags = tagRelationService.getTagsForObject(objectId, clazz, negative);
            setValue(new HashSet<>(entityTags));
        } catch (Exception e) {
            UIUtils.showError(loc.getValue(L.ERROR_INTERNAL_SERVER_ERROR), e);
        } finally {
            loading = false;
        }
    }

    @PublicAPI(from = "1.0.0",
            returns = @APIReturn(type = void.class),
            parameters = {@APIParameter(name = "oldTags", type = Set.class),
                    @APIParameter(name = "newTags", type = Set.class)},
            locals = {@APILocals(name = "oldSet", type = Set.class),
                    @APILocals(name = "newSet", type = Set.class),
                    @APILocals(name = "tag", type = Tag.class),
                    @APILocals(name = "e", type = Exception.class)})
    private void syncRelations(Set<Tag> oldTags, Set<Tag> newTags) {
        if (targetObjectId == null || targetClass == null) {
            return;
        }
        Set<Tag> oldSet = oldTags != null ? oldTags : Collections.emptySet();
        Set<Tag> newSet = newTags != null ? newTags : Collections.emptySet();

        try {
            for (Tag tag : newSet) {
                if (!oldSet.contains(tag)) {
                    tagRelationService.createRelation(tag, targetObjectId, targetClass, negative);
                }
            }
            for (Tag tag : oldSet) {
                if (!newSet.contains(tag)) {
                    tagRelationService.removeRelation(tag, targetObjectId, targetClass, negative);
                }
            }
        } catch (Exception e) {
            UIUtils.showError(loc.getValue(L.ERROR_INTERNAL_SERVER_ERROR), e);
        }
    }
}