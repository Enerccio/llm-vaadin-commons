package com.github.enerccio.llm.commons.domain.security.repository;

import com.github.enerccio.llm.commons.domain.repository.ExtendableRepository;
import com.github.enerccio.llm.commons.domain.security.model.Permission;
import com.github.enerccio.llm.commons.domain.security.model.User;
import com.github.enerccio.llm.commons.domain.security.permissions.PermissionType;

import java.util.List;

/** The repository of the permissions. */
public interface PermissionRepository extends ExtendableRepository<Permission> {

    /**
     * @return the permission of the user, whoever created it; null when there is none (or it is deleted)
     */
    Permission findByHolder(User holder, PermissionType type) throws Exception;

    /**
     * @return all permissions of the user, whoever created them
     */
    List<Permission> findAllByHolder(User holder) throws Exception;

}
