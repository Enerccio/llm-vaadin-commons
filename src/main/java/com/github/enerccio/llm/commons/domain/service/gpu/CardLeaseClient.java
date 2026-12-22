package com.github.enerccio.llm.commons.domain.service.gpu;

import java.util.function.BooleanSupplier;

/**
 * Talks to a card arbiter ({@link CardArbiterEndpoint}); {@link WebSocketCardLeaseClient} in the application, a fake in the tests. The open
 * connection is the lease: when it closes, the arbiter gives the card to the next program.
 */
public interface CardLeaseClient {

    /** Connects; the listener hears what the arbiter says outside of an {@link Connection#acquire}. */
    Connection connect(CardArbiterEndpoint endpoint, Listener listener) throws GpuException;

    /** One connection to the arbiter, for one GPU. */
    interface Connection {

        /** The arbiter it is connected to. */
        CardArbiterEndpoint endpoint();

        /**
         * Asks for the card with what the lock needs and waits until it is granted (the arbiter switched the card); a holder that asks again
         * gives the card back first and waits at the end of the queue.
         *
         * @param cancelled asked while waiting; when it says yes the place in the queue is given up (the connection may be closed for it)
         * @throws GpuException the switch failed, the connection closed, or the wait was cancelled ({@link GpuException#isCancelled()})
         */
        void acquire(String lockName, CardNeed need, BooleanSupplier cancelled) throws GpuException;

        /** Gives the card back (or the place in the queue); the connection stays open for the next acquire. */
        void release();

        /** Whether the connection is open (a closed one holds nothing). */
        boolean isOpen();

        /** Closes the connection: the arbiter frees the card. */
        void close();
    }

    /** What the arbiter says on its own. Called on a thread of the client, never with a lock of the caller held. */
    interface Listener {

        /** The connection waits for the card: {@code position} 1 is next, {@code holder} is the program that holds it (may be null). */
        void waiting(Connection connection, int position, String holder);

        /** Someone waits for the card: finish the running jobs, start no new one, then release. */
        void releaseRequested(Connection connection, String by);

        /** The connection closed (the arbiter went away or the network did): the card is no longer held. */
        void closed(Connection connection);
    }
}
