package com.github.enerccio.llm.commons.domain.repository.impl;

import com.github.enerccio.llm.commons.domain.model.impl.GpuStep;
import com.github.enerccio.llm.commons.domain.repository.GpuStepRepository;

/** The JPA repository of the steps of the GPU locks. */
public class JpaGpuStepRepository extends JpaBaseRepository<GpuStep> implements GpuStepRepository {

    @Override
    protected Class<GpuStep> getEntityClass() {
        return GpuStep.class;
    }
}
