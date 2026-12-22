package com.github.enerccio.llm.commons.gpu;

import com.github.enerccio.llm.commons.domain.service.gpu.CardArbiterEndpoint;
import com.github.enerccio.llm.commons.domain.service.gpu.CardLeaseClient;
import com.github.enerccio.llm.commons.domain.service.gpu.CardNeed;
import com.github.enerccio.llm.commons.domain.service.gpu.GpuException;
import com.github.enerccio.llm.commons.domain.service.gpu.WebSocketCardLeaseClient;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Base64;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * {@link WebSocketCardLeaseClient} against a card arbiter of the test (a WebSocket server on a socket of this machine).
 */
class WebSocketCardLeaseClientTest {

    /** One connection of the client, as the server sees it. */
    private static final class Served {
        final LinkedBlockingQueue<String> messages = new LinkedBlockingQueue<>();
        final CountDownLatch closed = new CountDownLatch(1);
        volatile OutputStream out;

        void send(String text) throws IOException {
            byte[] payload = text.getBytes(StandardCharsets.UTF_8);
            ByteArrayOutputStream frame = new ByteArrayOutputStream();
            frame.write(0x81);
            frame.write(payload.length);        // the messages of the test are shorter than 126 bytes
            frame.write(payload);
            synchronized (this) {
                out.write(frame.toByteArray());
                out.flush();
            }
        }
    }

    private ServerSocket server;
    private final LinkedBlockingQueue<Served> connections = new LinkedBlockingQueue<>();
    /** Whether the server grants every acquire at once. */
    private volatile boolean grants;

    private final List<String> heard = new CopyOnWriteArrayList<>();
    private final AtomicInteger closedHeard = new AtomicInteger();
    private final CardLeaseClient.Listener listener = new CardLeaseClient.Listener() {
        @Override
        public void waiting(CardLeaseClient.Connection connection, int position, String holder) {
            heard.add("queued " + position);
        }

        @Override
        public void releaseRequested(CardLeaseClient.Connection connection, String by) {
            heard.add("asked back");
        }

        @Override
        public void closed(CardLeaseClient.Connection connection) {
            closedHeard.incrementAndGet();
        }
    };

    @BeforeEach
    void start() throws IOException {
        server = new ServerSocket(0, 10, InetAddress.getLoopbackAddress());
        Thread.ofVirtual().start(() -> {
            while (!server.isClosed()) {
                try {
                    Socket socket = server.accept();
                    Thread.ofVirtual().start(() -> serve(socket));
                } catch (IOException e) {
                    return;
                }
            }
        });
    }

    @AfterEach
    void stop() throws IOException {
        server.close();
    }

    private void serve(Socket socket) {
        Served served = new Served();
        try (socket) {
            DataInputStream in = new DataInputStream(socket.getInputStream());
            served.out = socket.getOutputStream();
            String key = null;
            StringBuilder line = new StringBuilder();
            while (true) {
                int c = in.read();
                if (c == '\n') {
                    String header = line.toString().strip();
                    line.setLength(0);
                    if (header.isEmpty()) {
                        break;
                    }
                    if (header.toLowerCase().startsWith("sec-websocket-key:")) {
                        key = header.substring(header.indexOf(':') + 1).strip();
                    }
                } else {
                    line.append((char) c);
                }
            }
            String accept = Base64.getEncoder().encodeToString(MessageDigest.getInstance("SHA-1")
                    .digest((key + "258EAFA5-E914-47DA-95CA-C5AB0DC85B11").getBytes(StandardCharsets.US_ASCII)));
            served.out.write(("HTTP/1.1 101 Switching Protocols\r\nUpgrade: websocket\r\nConnection: Upgrade\r\nSec-WebSocket-Accept: "
                    + accept + "\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
            served.out.flush();
            connections.add(served);
            while (true) {
                int first = in.readUnsignedByte();
                int length = in.readUnsignedByte() & 0x7f;
                if (length == 126) {
                    length = in.readUnsignedShort();
                }
                byte[] mask = in.readNBytes(4);
                byte[] payload = in.readNBytes(length);
                for (int i = 0; i < payload.length; i++) {
                    payload[i] ^= mask[i % 4];
                }
                int opcode = first & 0x0f;
                if (opcode == 8) {
                    synchronized (served) {
                        served.out.write(new byte[]{(byte) 0x88, 0});
                        served.out.flush();
                    }
                    return;
                }
                if (opcode == 1) {
                    String text = new String(payload, StandardCharsets.UTF_8);
                    served.messages.add(text);
                    if (grants && text.contains("\"acquire\"")) {
                        served.send("{\"type\":\"granted\"}");
                    }
                }
            }
        } catch (Exception e) {
            // the client went away
        } finally {
            served.closed.countDown();
        }
    }

    private CardLeaseClient.Connection connect() throws GpuException {
        return new WebSocketCardLeaseClient().connect(
                new CardArbiterEndpoint("ws://127.0.0.1:" + server.getLocalPort(), "secret", "test-app"), listener);
    }

    @Test
    void anAcquireIsGrantedAndTheConnectionStaysForTheNext() throws Exception {
        grants = true;
        CardLeaseClient.Connection connection = connect();
        Served served = connections.poll(5, TimeUnit.SECONDS);

        connection.acquire("llm", CardNeed.parse("big", ""), () -> false);
        connection.release();
        connection.acquire("llm", CardNeed.parse("small", ""), () -> false);

        assertThat(connection.isOpen()).isTrue();
        assertThat(served.messages.poll(5, TimeUnit.SECONDS)).contains("\"acquire\"").contains("big").contains("test-app");
        assertThat(served.messages.poll(5, TimeUnit.SECONDS)).contains("\"release\"");
        assertThat(served.messages.poll(5, TimeUnit.SECONDS)).contains("small");
        connection.close();
        assertThat(served.closed.await(5, TimeUnit.SECONDS)).isTrue();
        assertThat(closedHeard).hasValue(1);
    }

    @Test
    void aCancelledAcquireClosesItsConnectionSoThatALateAnswerMeetsNoOtherAcquire() throws Exception {
        CardLeaseClient.Connection connection = connect();
        Served served = connections.poll(5, TimeUnit.SECONDS);

        assertThatThrownBy(() -> connection.acquire("llm", CardNeed.parse("big", ""), () -> true))
                .isInstanceOfSatisfying(GpuException.class, e -> assertThat(e.isCancelled()).isTrue());

        assertThat(connection.isOpen()).as("the next acquire connects again").isFalse();
        assertThat(served.closed.await(5, TimeUnit.SECONDS)).as("the arbiter sees the place given up").isTrue();
        assertThat(closedHeard).hasValue(1);
        // the answer that was on its way
        try {
            served.send("{\"type\":\"granted\"}");
        } catch (IOException e) {
            // the socket is closed already
        }
        assertThatThrownBy(() -> connection.acquire("other", CardNeed.parse("small", ""), () -> false))
                .isInstanceOf(GpuException.class).hasMessageContaining("closed");
    }

    @Test
    void anInterruptedAcquireClosesItsConnectionAndKeepsTheInterrupt() throws Exception {
        CardLeaseClient.Connection connection = connect();
        Served served = connections.poll(5, TimeUnit.SECONDS);

        Thread.currentThread().interrupt();
        try {
            assertThatThrownBy(() -> connection.acquire("llm", CardNeed.parse("big", ""), () -> false))
                    .isInstanceOfSatisfying(GpuException.class, e -> assertThat(e.isCancelled()).isTrue());
            assertThat(Thread.currentThread().isInterrupted()).isTrue();
        } finally {
            Thread.interrupted();
        }

        assertThat(connection.isOpen()).isFalse();
        assertThat(served.closed.await(5, TimeUnit.SECONDS)).isTrue();
    }
}
