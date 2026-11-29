package com.github.enerccio.llm.commons.domain.service;

import com.github.enerccio.llm.commons.domain.model.impl.Job;
import com.github.enerccio.llm.commons.domain.model.impl.JobCall;
import com.github.enerccio.llm.commons.domain.repository.JobRepository;
import com.github.enerccio.llm.commons.domain.service.job.ActiveJob;
import com.github.enerccio.llm.commons.domain.service.job.FinishedJob;
import com.github.enerccio.llm.commons.domain.service.job.JobFilter;
import com.github.enerccio.llm.commons.domain.service.job.Jobs;

import java.util.List;

/**
 * The log of the jobs (see {@link Jobs}) and the administrator's view of it. The log is written when a job ends, in the
 * background, and nothing is ever deleted by itself: the administrator purges it ({@link #purge}). Everything that reads it
 * is for administrators only.
 */
public interface JobService extends BaseService<Job, JobRepository> {

    /**
     * Writes the job and its calls. The service logs every job that ends ({@link Jobs} hands them to it, it writes them from its
     * own thread); called from another thread, only an administrator may write (an import of a job log, the tests).
     */
    void persist(FinishedJob job) throws Exception;

    /**
     * @throws SecurityException for anybody but an administrator (as the rest of the methods)
     */
    List<Job> search(JobFilter filter, int offset, int limit) throws Exception;

    /** How many jobs match the filter. */
    long count(JobFilter filter) throws Exception;

    /** The calls of the job, the first one first. */
    List<JobCall> calls(Job job) throws Exception;

    /**
     * The kinds of the jobs in the log.
     */
    List<String> kinds() throws Exception;

    /**
     * The jobs that run now.
     */
    List<ActiveJob> active() throws Exception;

    /**
     * Deletes the jobs of the filter and their calls for good.
     *
     * @return how many jobs were deleted
     */
    int purge(JobFilter filter) throws Exception;

}
