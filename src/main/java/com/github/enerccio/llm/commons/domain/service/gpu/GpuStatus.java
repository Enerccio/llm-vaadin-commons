package com.github.enerccio.llm.commons.domain.service.gpu;

/**
 * What a GPU does now.
 *
 * @param gpuUuid    the GPU
 * @param loadedLock the name of the lock the GPU is loaded with, null when it is not known (nothing ran since the start, or it was unloaded)
 * @param active     how many jobs use it now
 * @param waiting    how many jobs wait for it
 * @param switching  true while steps run (the GPU goes from one lock to another)
 * @param cardHolder while the GPU waits for the lease of its card arbiter: the program that holds the card, as the arbiter named it; else null
 */
public record GpuStatus(String gpuUuid, String loadedLock, int active, int waiting, boolean switching, String cardHolder) {

    /** A status of a GPU that does not wait for a card arbiter. */
    public GpuStatus(String gpuUuid, String loadedLock, int active, int waiting, boolean switching) {
        this(gpuUuid, loadedLock, active, waiting, switching, null);
    }
}
