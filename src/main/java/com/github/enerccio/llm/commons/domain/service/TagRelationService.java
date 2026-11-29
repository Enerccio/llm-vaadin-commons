package com.github.enerccio.llm.commons.domain.service;

import com.github.enerccio.llm.commons.domain.model.BaseEntity;
import com.github.enerccio.llm.commons.domain.model.impl.Tag;
import com.github.enerccio.llm.commons.domain.model.impl.TagRelation;
import com.github.enerccio.llm.commons.domain.repository.TagRelationRepository;

import java.util.Collection;
import java.util.List;
import java.util.Map;

public interface TagRelationService extends ExtendableService<TagRelation, TagRelationRepository> {

    TagRelation createRelation(Tag tag, BaseEntity object) throws Exception;

    TagRelation createRelation(Tag tag, BaseEntity object, boolean negative) throws Exception;

    TagRelation createRelation(Tag tag, Long objectId, Class<?> clazz) throws Exception;

    TagRelation createRelation(Tag tag, Long objectId, Class<?> clazz, boolean negative) throws Exception;

    void deleteForTag(Tag tag, boolean hard) throws Exception;

    /**
     * Moves the relations of the tag to another tag. A relation the object already has with the other tag is deleted
     * instead of moved, so the object is not tagged twice.
     */
    void moveRelations(Tag from, Tag to) throws Exception;

    /**
     * Number of relations (positive and negative) that are not deleted of each tag of the current user, keyed by tag
     * id. Tags without a relation are not in the map.
     */
    Map<Long, Long> countRelationsByTag() throws Exception;

    /**
     * Deletes all relations of the object (positive and negative) to tags, for the delete of the tagged object.
     */
    void deleteForObject(BaseEntity object, boolean hard) throws Exception;

    List<Tag> getTagsForObject(BaseEntity object) throws Exception;

    List<Tag> getTagsForObject(BaseEntity object, boolean negative) throws Exception;

    List<Tag> getTagsForObject(Long objectId, Class<?> clazz) throws Exception;

    List<Tag> getTagsForObject(Long objectId, Class<?> clazz, boolean negative) throws Exception;

    /**
     * The tags (positive relations) of each of the objects in one go, keyed by object id; an object without a tag is
     * not in the map.
     */
    Map<Long, List<Tag>> getTagsForObjects(Collection<Long> objectIds, Class<?> clazz) throws Exception;

    List<Long> getObjectIdsForTag(Tag tag, Class<?> clazz) throws Exception;

    List<Long> getObjectIdsForTag(Tag tag, Class<?> clazz, boolean negative) throws Exception;

    <T extends BaseEntity> List<T> getObjectsForTag(Tag tag, Class<T> clazz) throws Exception;

    <T extends BaseEntity> List<T> getObjectsForTag(Tag tag, Class<T> clazz, boolean negative) throws Exception;

    void removeRelation(Tag tag, Long objectId, Class<?> clazz) throws Exception;

    void removeRelation(Tag tag, Long objectId, Class<?> clazz, boolean negative) throws Exception;

    void removeRelation(Tag tag, BaseEntity object) throws Exception;

    void removeRelation(Tag tag, BaseEntity object, boolean negative) throws Exception;
}