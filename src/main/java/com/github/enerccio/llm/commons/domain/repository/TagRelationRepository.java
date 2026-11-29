package com.github.enerccio.llm.commons.domain.repository;

import com.github.enerccio.llm.commons.domain.model.BaseEntity;
import com.github.enerccio.llm.commons.domain.model.impl.Tag;
import com.github.enerccio.llm.commons.domain.model.impl.TagRelation;

import com.github.enerccio.llm.commons.domain.security.model.User;

import java.util.Collection;
import java.util.List;
import java.util.Map;

/** The repository of the tags on objects. */
public interface TagRelationRepository extends ExtendableRepository<TagRelation> {

    /** The relations of the tag. */
    List<TagRelation> findAllByTag(Tag tag) throws Exception;

    /**
     * Number of relations that are not deleted (positive and negative) of each non-deleted tag of the user, keyed by
     * tag id. Tags without a relation are not in the map.
     */
    Map<Long, Long> countByTag(User user) throws Exception;

    /**
     * Relations of the object that are not deleted, positive and negative.
     */
    List<TagRelation> findAllByObject(Long objectId, String clazz) throws Exception;

    /** The plain (not negative) tags of the object that are not deleted. */
    List<Tag> findTagsForObject(Long objectId, String clazz) throws Exception;

    /** The tags of the object that are not deleted, the negative ones or the plain ones. */
    List<Tag> findTagsForObject(Long objectId, String clazz, boolean negative) throws Exception;

    /**
     * The tags (positive relations) of each of the objects, keyed by object id; an object without a tag is not in the
     * map.
     */
    Map<Long, List<Tag>> findTagsForObjects(Collection<Long> objectIds, String clazz) throws Exception;

    /** The ids of the objects of the class that have the tag as a plain tag. */
    List<Long> findObjectIdsForTag(Long tagId, String clazz) throws Exception;

    /** The ids of the objects of the class that have the tag, as a negative or as a plain tag. */
    List<Long> findObjectIdsForTag(Long tagId, String clazz, boolean negative) throws Exception;

    /** The objects of the class that have the tag as a plain tag. */
    <T extends BaseEntity> List<T> findObjectsForTag(Long tagId, Class<T> clazz) throws Exception;

    /** The objects of the class that have the tag, as a negative or as a plain tag. */
    <T extends BaseEntity> List<T> findObjectsForTag(Long tagId, Class<T> clazz, boolean negative) throws Exception;

    /** The plain relation of the tag and the object, {@code null} when there is none. */
    TagRelation findByTagAndObject(Long tagId, Long objectId, String clazz) throws Exception;

    /** The relation of the tag and the object, negative or plain, {@code null} when there is none. */
    TagRelation findByTagAndObject(Long tagId, Long objectId, String clazz, boolean negative) throws Exception;
}