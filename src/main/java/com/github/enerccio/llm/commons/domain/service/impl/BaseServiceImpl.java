package com.github.enerccio.llm.commons.domain.service.impl;

import com.github.enerccio.llm.commons.Configuration;
import com.github.enerccio.llm.commons.domain.model.BaseEntity;
import com.github.enerccio.llm.commons.domain.repository.BaseRepository;
import com.github.enerccio.llm.commons.domain.service.BaseService;
import com.github.enerccio.llm.commons.domain.traits.CommonTx;
import com.github.enerccio.llm.commons.domain.traits.CommonTxReadOnly;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.List;

/** The implementation of {@link com.github.enerccio.llm.commons.domain.service.BaseService} over its repository, in transactions. */
public class BaseServiceImpl<T extends BaseEntity, R extends BaseRepository<T>> implements BaseService<T, R> {

    @Autowired
    protected Configuration configuration;

    private R repository;

    @Override
    @CommonTxReadOnly
    public T find(Long id) throws Exception {
        return getRepository().find(id);
    }

    @Override
    @CommonTxReadOnly
    public T find(T t) throws Exception {
        if (t == null) return null;
        return find(t.getId());
    }

    @Override
    @CommonTxReadOnly
    public Long find(String uuid) throws Exception {
        return getRepository().find(uuid);
    }

    @Override
    @CommonTxReadOnly
    public List<T> findAll() throws Exception {
        return getRepository().findAll();
    }

    @Override
    @CommonTxReadOnly
    public List<Long> findAllIds() throws Exception {
        return getRepository().findAllIds();
    }

    @Override
    @CommonTx
    public T save(T t) throws Exception {
        return getRepository().save(t);
    }

    @Override
    @CommonTx
    public T saveWithoutEvent(T t) throws Exception {
        return getRepository().saveWithoutEvent(t);
    }

    @Override
    @CommonTx
    public T saveWithoutModification(T t) throws Exception {
        return getRepository().saveWithoutModification(t);
    }

    @Override
    @CommonTx
    public T delete(T entity, boolean hard) throws Exception {
        return getRepository().delete(entity, hard);
    }

    @Override
    public void evict(T entity) throws Exception {
        getRepository().evict(entity);
    }

    /** The repository of the service; only for the service itself (outside it would go around its checks). */
    protected R getRepository() {
        return repository;
    }

    /** Sets the repository of the service. */
    public void setRepository(R repository) {
        this.repository = repository;
    }
}
