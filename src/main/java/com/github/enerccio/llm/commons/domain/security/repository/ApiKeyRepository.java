package com.github.enerccio.llm.commons.domain.security.repository;

import com.github.enerccio.llm.commons.domain.repository.ExtendableRepository;
import com.github.enerccio.llm.commons.domain.security.model.ApiKey;

/** The repository of the API keys. */
public interface ApiKeyRepository extends ExtendableRepository<ApiKey> {

    /**
     * @return the key with that prefix, of any user; null when there is none (or it is deleted)
     */
    ApiKey findByPrefix(String prefix) throws Exception;

}
