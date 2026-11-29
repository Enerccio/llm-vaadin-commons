package com.github.enerccio.llm.commons.domain.service.impl;

import com.github.enerccio.llm.commons.domain.model.OwnedEntity;
import com.github.enerccio.llm.commons.domain.repository.OwnedRepository;
import com.github.enerccio.llm.commons.domain.security.AdminGuard;
import com.github.enerccio.llm.commons.domain.security.model.User;
import com.github.enerccio.llm.commons.domain.security.service.UserService;
import com.github.enerccio.llm.commons.domain.service.ApplicationWork;
import com.github.enerccio.llm.commons.domain.service.OwnedService;
import com.github.enerccio.llm.commons.domain.traits.CommonTx;
import com.github.enerccio.llm.commons.domain.traits.CommonTxReadOnly;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.List;

/**
 * The implementation of {@link com.github.enerccio.llm.commons.domain.service.OwnedService}: a new entity without an owner gets the current
 * user when it is saved.
 * <p>
 * {@code save}, {@code saveWithoutEvent}, {@code saveWithoutModification} and {@code delete} check the owner the row has in the database
 * (not the one the object says, which a caller can set): a user writes only rows of their own or rows without an owner (installation-wide
 * ones), and gives a row no other owner; an administrator writes any. Work without a session (a scheduled job, the start of the
 * application) and work inside {@link ApplicationWork#call} (the data migrations) is the application's own and is not checked.
 */
public class OwnedServiceImpl<T extends OwnedEntity, R extends OwnedRepository<T>> extends BaseServiceImpl<T, R> implements OwnedService<T, R> {

    @Autowired
    protected UserService userService;

    @Autowired
    protected User currentUser;

    @Autowired
    private AdminGuard adminGuard;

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
    @CommonTx
    public T save(T t) throws Exception {
        checkOwner(t);
        if (t.getOwner() == null && t.getId() == null) {
            t.setOwner(userService.find(currentUser.getId()));
        }
        return super.save(t);
    }

    @Override
    @CommonTx
    public T saveWithoutEvent(T t) throws Exception {
        checkOwner(t);
        if (t.getOwner() == null && t.getId() == null) {
            t.setOwner(userService.find(currentUser.getId()));
        }
        return super.saveWithoutEvent(t);
    }

    @Override
    @CommonTx
    public T saveWithoutModification(T t) throws Exception {
        checkOwner(t);
        if (t.getOwner() == null && t.getId() == null) {
            t.setOwner(userService.find(currentUser.getId()));
        }
        return super.saveWithoutModification(t);
    }

    @Override
    @CommonTx
    public T delete(T entity, boolean hard) throws Exception {
        checkOwner(entity);
        return super.delete(entity, hard);
    }

    /**
     * @throws SecurityException when the current user may not write the row: it belongs to another user, or the object gives it
     *                           another user as its owner (see the class)
     */
    protected void checkOwner(T t) throws Exception {
        Long me = currentUserId();
        if (me == null || t == null || ApplicationWork.isActive()) {
            return;
        }
        Long claimed = t.getOwner() == null ? null : t.getOwner().getId();
        boolean allowed = claimed == null || me.equals(claimed);
        if (allowed && t.getId() != null) {
            List<Long> stored = getRepository().findStoredOwnerId(t.getId());
            allowed = stored.isEmpty() || stored.getFirst() == null || me.equals(stored.getFirst());
        }
        if (!allowed && !adminGuard.isAdmin()) {
            throw new SecurityException("The object belongs to another user");
        }
    }

    private Long currentUserId() {
        try {
            return currentUser.getId();
        } catch (RuntimeException e) {
            // no session on this thread: the application's own work
            return null;
        }
    }

    /**
     * Saves the entity without changing its modification time and without the owner check: for the application's own bookkeeping on a
     * row of whoever it belongs to (the last use of an API key, written while authenticating it), never for a change a user asked for.
     */
    protected T saveWithoutModificationOrOwnerCheck(T t) throws Exception {
        return super.saveWithoutModification(t);
    }

    /** Saves the entity as it is, without giving it the current user as its owner. */
    protected T saveWithoutOwner(T t) throws Exception {
        return super.save(t);
    }
}
