package com.github.enerccio.llm.commons.domain.service;

/** A storage location that can't be saved or used, with the {@link StorageLocationService.Problem reason}. */
public class StorageLocationException extends Exception {

    private final StorageLocationService.Problem problem;

    /** The exception for the problem. */
    public StorageLocationException(StorageLocationService.Problem problem) {
        super("Storage location: " + problem);
        this.problem = problem;
    }

    /** What is wrong with the location. */
    public StorageLocationService.Problem getProblem() {
        return problem;
    }
}
