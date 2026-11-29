package com.github.enerccio.llm.commons.domain.service.impl;

import com.github.enerccio.llm.commons.domain.model.BaseEntity;
import com.github.enerccio.llm.commons.domain.model.impl.Tag;
import com.github.enerccio.llm.commons.domain.model.impl.TagRelation;
import com.github.enerccio.llm.commons.domain.repository.TagRelationRepository;
import com.github.enerccio.llm.commons.domain.service.TagRelationService;
import com.github.enerccio.llm.commons.domain.traits.CommonTx;
import com.github.enerccio.llm.commons.domain.traits.CommonTxReadOnly;
import org.hibernate.Hibernate;

import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Map;

/** The implementation of {@link com.github.enerccio.llm.commons.domain.service.TagRelationService}. */
public class TagRelationServiceImpl extends ExtendableServiceImpl<TagRelation, TagRelationRepository> implements TagRelationService {

    @Override
    @CommonTx
    public TagRelation createRelation(Tag tag, BaseEntity object) throws Exception {
        return createRelation(tag, object, false);
    }

    @Override
    @CommonTx
    public TagRelation createRelation(Tag tag, BaseEntity object, boolean negative) throws Exception {
        if (tag == null || object == null || object.getId() == null) {
            throw new IllegalArgumentException("Tag and Object with valid ID must not be null");
        }
        return createRelation(tag, object.getId(), Hibernate.getClass(object), negative);
    }

    @Override
    @CommonTx
    public TagRelation createRelation(Tag tag, Long objectId, Class<?> clazz) throws Exception {
        return createRelation(tag, objectId, clazz, false);
    }

    @Override
    @CommonTx
    public TagRelation createRelation(Tag tag, Long objectId, Class<?> clazz, boolean negative) throws Exception {
        if (tag == null || objectId == null || clazz == null) {
            throw new IllegalArgumentException("Tag, objectId, and clazz must not be null");
        }
        String clazzName = clazz.getName();
        TagRelation existing = getRepository().findByTagAndObject(tag.getId(), objectId, clazzName, negative);
        if (existing != null) {
            return existing;
        }

        TagRelation relation = new TagRelation();
        relation.setTag(tag);
        relation.setObjectId(objectId);
        relation.setClazz(clazzName);
        relation.setNegative(negative);
        return save(relation);
    }

    @Override
    @CommonTx
    public void deleteForTag(Tag tag, boolean hard) throws Exception {
        if (tag == null || tag.getId() == null) {
            return;
        }
        List<TagRelation> relations = getRepository().findAllByTag(tag);
        for (TagRelation relation : relations) {
            delete(relation, hard);
        }
    }

    @Override
    @CommonTx
    public void moveRelations(Tag from, Tag to) throws Exception {
        if (from == null || to == null || from.getId() == null || to.getId() == null || from.getId().equals(to.getId())) {
            return;
        }
        for (TagRelation relation : getRepository().findAllByTag(from)) {
            if (relation.isDeleted()) {
                continue;
            }
            TagRelation existing = getRepository().findByTagAndObject(to.getId(), relation.getObjectId(), relation.getClazz(), relation.isNegative());
            if (existing != null) {
                delete(relation, false);
            } else {
                relation.setTag(to);
                save(relation);
            }
        }
    }

    @Override
    @CommonTxReadOnly
    public Map<Long, Long> countRelationsByTag() throws Exception {
        return getRepository().countByTag(currentUser);
    }

    @Override
    @CommonTx
    public void deleteForObject(BaseEntity object, boolean hard) throws Exception {
        if (object == null || object.getId() == null) {
            return;
        }
        for (TagRelation relation : getRepository().findAllByObject(object.getId(), Hibernate.getClass(object).getName())) {
            delete(relation, hard);
        }
    }

    @Override
    @CommonTxReadOnly
    public List<Tag> getTagsForObject(BaseEntity object) throws Exception {
        return getTagsForObject(object, false);
    }

    @Override
    @CommonTxReadOnly
    public List<Tag> getTagsForObject(BaseEntity object, boolean negative) throws Exception {
        if (object == null || object.getId() == null) {
            return Collections.emptyList();
        }
        return getTagsForObject(object.getId(), Hibernate.getClass(object), negative);
    }

    @Override
    @CommonTxReadOnly
    public List<Tag> getTagsForObject(Long objectId, Class<?> clazz) throws Exception {
        return getTagsForObject(objectId, clazz, false);
    }

    @Override
    @CommonTxReadOnly
    public List<Tag> getTagsForObject(Long objectId, Class<?> clazz, boolean negative) throws Exception {
        if (objectId == null || clazz == null) {
            return Collections.emptyList();
        }
        return getRepository().findTagsForObject(objectId, clazz.getName(), negative);
    }

    @Override
    @CommonTxReadOnly
    public Map<Long, List<Tag>> getTagsForObjects(Collection<Long> objectIds, Class<?> clazz) throws Exception {
        if (objectIds == null || objectIds.isEmpty() || clazz == null) {
            return Collections.emptyMap();
        }
        return getRepository().findTagsForObjects(objectIds, clazz.getName());
    }

    @Override
    @CommonTxReadOnly
    public List<Long> getObjectIdsForTag(Tag tag, Class<?> clazz) throws Exception {
        return getObjectIdsForTag(tag, clazz, false);
    }

    @Override
    @CommonTxReadOnly
    public List<Long> getObjectIdsForTag(Tag tag, Class<?> clazz, boolean negative) throws Exception {
        if (tag == null || tag.getId() == null || clazz == null) {
            return Collections.emptyList();
        }
        return getRepository().findObjectIdsForTag(tag.getId(), clazz.getName(), negative);
    }

    @Override
    @CommonTxReadOnly
    public <T extends BaseEntity> List<T> getObjectsForTag(Tag tag, Class<T> clazz) throws Exception {
        return getObjectsForTag(tag, clazz, false);
    }

    @Override
    @CommonTxReadOnly
    public <T extends BaseEntity> List<T> getObjectsForTag(Tag tag, Class<T> clazz, boolean negative) throws Exception {
        if (tag == null || tag.getId() == null || clazz == null) {
            return Collections.emptyList();
        }
        return getRepository().findObjectsForTag(tag.getId(), clazz, negative);
    }

    @Override
    @CommonTx
    public void removeRelation(Tag tag, Long objectId, Class<?> clazz) throws Exception {
        removeRelation(tag, objectId, clazz, false);
    }

    @Override
    @CommonTx
    public void removeRelation(Tag tag, Long objectId, Class<?> clazz, boolean negative) throws Exception {
        if (tag == null || objectId == null || clazz == null) {
            return;
        }
        TagRelation tr = getRepository().findByTagAndObject(tag.getId(), objectId, clazz.getName(), negative);
        if (tr != null) {
            delete(tr, true);
        }
    }

    @Override
    @CommonTx
    public void removeRelation(Tag tag, BaseEntity object) throws Exception {
        removeRelation(tag, object, false);
    }

    @Override
    @CommonTx
    public void removeRelation(Tag tag, BaseEntity object, boolean negative) throws Exception {
        if (object == null || object.getId() == null) {
            return;
        }
        removeRelation(tag, object.getId(), Hibernate.getClass(object), negative);
    }
}