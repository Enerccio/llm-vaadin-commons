package com.github.enerccio.llm.commons.domain.service;

import com.github.enerccio.llm.commons.domain.model.BaseEntity;
import com.github.enerccio.llm.commons.domain.model.impl.Tag;
import com.github.enerccio.llm.commons.domain.model.impl.TagRelation;
import com.github.enerccio.llm.commons.domain.repository.TagRelationRepository;

import java.util.Collection;
import java.util.List;
import java.util.Map;

/** The tags on objects: a tag is on an object (an entity, or an id and class) as a plain or a negative tag. */
public interface TagRelationService extends ExtendableService<TagRelation, TagRelationRepository> {

    /** Puts the tag on the object as a plain tag (an existing relation is returned as it is). */
    TagRelation createRelation(Tag tag, BaseEntity object) throws Exception;

    /** Puts the tag on the object as a negative or a plain tag. */
    TagRelation createRelation(Tag tag, BaseEntity object, boolean negative) throws Exception;

    /** Puts the tag on the object of the class with the id as a plain tag. */
    TagRelation createRelation(Tag tag, Long objectId, Class<?> clazz) throws Exception;

    /** Puts the tag on the object of the class with the id as a negative or a plain tag. */
    TagRelation createRelation(Tag tag, Long objectId, Class<?> clazz, boolean negative) throws Exception;

    /** Deletes every relation of the tag. */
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

    /** The plain tags of the object. */
    List<Tag> getTagsForObject(BaseEntity object) throws Exception;

    /** The negative or the plain tags of the object. */
    List<Tag> getTagsForObject(BaseEntity object, boolean negative) throws Exception;

    /** The plain tags of the object of the class with the id. */
    List<Tag> getTagsForObject(Long objectId, Class<?> clazz) throws Exception;

    /** The negative or the plain tags of the object of the class with the id. */
    List<Tag> getTagsForObject(Long objectId, Class<?> clazz, boolean negative) throws Exception;

    /**
     * The tags (positive relations) of each of the objects in one go, keyed by object id; an object without a tag is
     * not in the map.
     */
    Map<Long, List<Tag>> getTagsForObjects(Collection<Long> objectIds, Class<?> clazz) throws Exception;

    /** The ids of the objects of the class that have the tag as a plain tag. */
    List<Long> getObjectIdsForTag(Tag tag, Class<?> clazz) throws Exception;

    /** The ids of the objects of the class that have the tag as a negative or a plain tag. */
    List<Long> getObjectIdsForTag(Tag tag, Class<?> clazz, boolean negative) throws Exception;

    /** The objects of the class that have the tag as a plain tag. */
    <T extends BaseEntity> List<T> getObjectsForTag(Tag tag, Class<T> clazz) throws Exception;

    /** The objects of the class that have the tag as a negative or a plain tag. */
    <T extends BaseEntity> List<T> getObjectsForTag(Tag tag, Class<T> clazz, boolean negative) throws Exception;

    /** Takes the plain tag off the object of the class with the id. */
    void removeRelation(Tag tag, Long objectId, Class<?> clazz) throws Exception;

    /** Takes the negative or the plain tag off the object of the class with the id. */
    void removeRelation(Tag tag, Long objectId, Class<?> clazz, boolean negative) throws Exception;

    /** Takes the plain tag off the object. */
    void removeRelation(Tag tag, BaseEntity object) throws Exception;

    /** Takes the negative or the plain tag off the object. */
    void removeRelation(Tag tag, BaseEntity object, boolean negative) throws Exception;
}