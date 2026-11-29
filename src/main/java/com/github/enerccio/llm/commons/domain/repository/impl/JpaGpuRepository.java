package com.github.enerccio.llm.commons.domain.repository.impl;

import com.github.enerccio.llm.commons.domain.model.impl.Gpu;
import com.github.enerccio.llm.commons.domain.repository.GpuRepository;

/** The JPA repository of the GPUs. */
public class JpaGpuRepository extends JpaBaseRepository<Gpu> implements GpuRepository {

    @Override
    protected Class<Gpu> getEntityClass() {
        return Gpu.class;
    }
}
