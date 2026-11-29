package com.github.enerccio.llm.commons.domain.service.impl;

import com.github.enerccio.llm.commons.domain.model.OwnedEntity;
import com.github.enerccio.llm.commons.domain.repository.OwnedRepository;
import com.github.enerccio.llm.commons.domain.security.model.User;
import com.github.enerccio.llm.commons.domain.security.service.UserService;
import com.github.enerccio.llm.commons.domain.service.OwnedService;
import com.github.enerccio.llm.commons.domain.traits.CommonTx;
import com.github.enerccio.llm.commons.domain.traits.CommonTxReadOnly;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.List;

/**
 * The implementation of {@link com.github.enerccio.llm.commons.domain.service.OwnedService}: a new entity without an owner gets the current
 * user when it is saved.
 */
public class OwnedServiceImpl<T extends OwnedEntity, R extends OwnedRepository<T>> extends BaseServiceImpl<T, R> implements OwnedService<T, R> {

    @Autowired
    protected UserService userService;

    @Autowired
    protected User currentUser;

    @Override
    @CommonTxReadOnly
    public List<T> findAll(User user) throws Exception {
        return getRepository().findAll(user);
    }

    @Override
    @CommonTxReadOnly
    public List<Long> findAllIds(User user) throws Exception {
        return getRepository().findAllIds(user);
    }

    @Override
    @CommonTxReadOnly
    public List<T> findAllForUser() throws Exception {
        return findAll(currentUser);
    }

    @Override
    @CommonTxReadOnly
    public List<Long> findAllIdsForUser() throws Exception {
        return findAllIds(currentUser);
    }

    @Override
    @CommonTxReadOnly
    public T findForUser(String uuid) throws Exception {
        if (StringUtils.isBlank(uuid)) {
            return null;
        }
        return getRepository().findByUuid(uuid, currentUser);
    }

    @Override
    public T save(T t) throws Exception {
        if (t.getOwner() == null && t.getId() == null) {
            t.setOwner(userService.find(currentUser.getId()));
        }
        return super.save(t);
    }

    @Override
    @CommonTx
    public T saveWithoutEvent(T t) throws Exception {
        if (t.getOwner() == null && t.getId() == null) {
            t.setOwner(userService.find(currentUser.getId()));
        }
        return super.saveWithoutEvent(t);
    }

    @Override
    @CommonTx
    public T saveWithoutModification(T t) throws Exception {
        if (t.getOwner() == null && t.getId() == null) {
            t.setOwner(userService.find(currentUser.getId()));
        }
        return super.saveWithoutModification(t);
    }

    /** Saves the entity as it is, without giving it the current user as its owner. */
    protected T saveWithoutOwner(T t) throws Exception {
        return super.save(t);
    }
}
