package me.stellarletter.mcagent;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Base64;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.sun.net.httpserver.HttpServer;

/**
 * Drives the real QQGatewayClient against a tiny local RFC 6455 upgrade server.
 * It validates Hello -> Identify -> READY -> GROUP_AT_MESSAGE_CREATE without
 * needing QQ credentials or touching a running Minecraft server.
 */
class QQGatewayClientTest {
    private ServerSocket webSocketServer;
    private Socket accepted;
    private HttpServer httpServer;
    private ExecutorService executor;
    private Thread socketThread;

    @AfterEach
    void tearDown() {
        try {
            if (accepted != null) {
                accepted.close();
            }
        } catch (IOException ignored) {
        }
        try {
            if (webSocketServer != null) {
                webSocketServer.close();
            }
        } catch (IOException ignored) {
        }
        if (httpServer != null) {
            httpServer.stop(0);
        }
        if (executor != null) {
            executor.shutdownNow();
        }
    }

    private static final String AT_EVENT = "{\"op\":0,\"s\":2,\"t\":\"GROUP_AT_MESSAGE_CREATE\",\"d\":{"
            + "\"id\":\"test-message-id\",\"group_openid\":\"test-group-openid\","
            + "\"content\":\"在线几个人？\",\"author\":{"
            + "\"member_openid\":\"test-member-openid\",\"member_nickname\":\"测试群友\",\"bot\":false}}}";

    private static final String FULL_EVENT = "{\"op\":0,\"s\":2,\"t\":\"GROUP_MESSAGE_CREATE\",\"d\":{"
            + "\"id\":\"full-message-id\",\"group_openid\":\"test-group-openid\","
            + "\"content\":\"MCAgent 在吗 <@other-member>\","
            + "\"timestamp\":\"2026-12-20T00:00:00+08:00\",\"author\":{"
            + "\"member_openid\":\"test-member-openid\",\"member_nickname\":\"测试群友\",\"bot\":false}}}";

    private static final String MENTION_EVENT = "{\"op\":0,\"s\":2,\"t\":\"GROUP_MESSAGE_CREATE\",\"d\":{"
            + "\"id\":\"mention-message-id\",\"group_openid\":\"test-group-openid\","
            + "\"content\":\" <@!BOT_OPENID> 在线几个人？\",\"mentions\":["
            + "{\"id\":\"BOT_OPENID\",\"member_openid\":\"BOT_MEMBER\",\"is_you\":true,\"scope\":\"single\"}"
            + "],\"timestamp\":\"2026-12-20T00:00:00+08:00\",\"author\":{"
            + "\"member_openid\":\"test-member-openid\",\"member_nickname\":\"测试群友\",\"bot\":false}}}";

    private record Harness(QQGatewayClient gateway, AtomicReference<JsonObject> identify,
                           CompletableFuture<GroupAtMessage> at, CompletableFuture<GroupAtMessage> full) {
    }

    /** Starts a fake QQ gateway that sends one event after Identify. */
    private Harness startGateway(String eventLine) throws Exception {
        webSocketServer = new ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"));
        int wsPort = webSocketServer.getLocalPort();
        AtomicReference<JsonObject> identify = new AtomicReference<>();
        socketThread = new Thread(() -> serveOneWebSocket(wsPort, identify, eventLine), "fake-qq-gateway");
        socketThread.setDaemon(true);
        socketThread.start();

        httpServer = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        executor = Executors.newSingleThreadExecutor();
        httpServer.setExecutor(executor);
        httpServer.createContext("/app/getAppAccessToken", exchange -> {
            exchange.getRequestBody().readAllBytes();
            sendJson(exchange, "{\"access_token\":\"test-access-token\",\"expires_in\":7200}");
        });
        httpServer.createContext("/gateway", exchange ->
                sendJson(exchange, "{\"url\":\"ws://127.0.0.1:" + wsPort + "/websocket\"}"));
        httpServer.start();

        MCAgentConfig config = new MCAgentConfig();
        config.appId = "test-app";
        config.appSecret = "test-secret";
        config.tokenBase = "http://127.0.0.1:" + httpServer.getAddress().getPort();
        config.apiBase = "http://127.0.0.1:" + httpServer.getAddress().getPort();
        HttpClient http = HttpClient.newHttpClient();
        TokenManager tokens = new TokenManager(config, http);
        QQApiClient api = new QQApiClient(config, tokens, http);
        CompletableFuture<GroupAtMessage> atReceived = new CompletableFuture<>();
        CompletableFuture<GroupAtMessage> fullReceived = new CompletableFuture<>();
        QQGatewayClient gateway = new QQGatewayClient(config, tokens, api,
                atReceived::complete, fullReceived::complete, (group, event) -> { });
        return new Harness(gateway, identify, atReceived, fullReceived);
    }

    @Test
    void connectsIdentifiesAndReceivesGroupAtMessage() throws Exception {
        Harness harness = startGateway(AT_EVENT);
        try {
            harness.gateway().start();
            GroupAtMessage message = harness.at().get(10, TimeUnit.SECONDS);

            assertNotNull(message);
            assertEquals("test-message-id", message.id());
            assertEquals("test-group-openid", message.groupOpenId());
            assertEquals("test-member-openid", message.memberOpenId());
            assertEquals("测试群友", message.nickname());
            assertEquals("在线几个人？", message.content());
            assertFalse(message.mentionsBot());
            assertTrue(harness.gateway().isConnected());

            JsonObject identifyPayload = harness.identify().get();
            assertNotNull(identifyPayload);
            assertEquals("QQBot test-access-token", identifyPayload.getAsJsonObject("d").get("token").getAsString());
            assertEquals(1 << 25, identifyPayload.getAsJsonObject("d").get("intents").getAsInt());
        } finally {
            harness.gateway().stop();
        }
    }

    @Test
    void receivesFullGroupMessageOnSeparateHandlerWithTimestamp() throws Exception {
        Harness harness = startGateway(FULL_EVENT);
        try {
            harness.gateway().start();
            GroupAtMessage message = harness.full().get(10, TimeUnit.SECONDS);

            assertEquals("full-message-id", message.id());
            assertEquals("test-group-openid", message.groupOpenId());
            assertEquals("MCAgent 在吗 <@other-member>", message.content());
            assertEquals("2026-12-20T00:00:00+08:00", message.timestamp());
            assertFalse(message.mentionsBot());
            assertFalse(harness.at().isDone());
        } finally {
            harness.gateway().stop();
        }
    }

    @Test
    void groupMessageCreateThatMentionsBotIsAlsoDeliveredAsDirectMessage() throws Exception {
        Harness harness = startGateway(MENTION_EVENT);
        try {
            harness.gateway().start();
            GroupAtMessage message = harness.at().get(10, TimeUnit.SECONDS);

            assertEquals("mention-message-id", message.id());
            assertTrue(message.mentionsBot());
            assertEquals("在线几个人？", message.content());
            // Full-message storage still sees it; the @ round wins over activation.
            assertEquals("mention-message-id", harness.full().get(10, TimeUnit.SECONDS).id());
        } finally {
            harness.gateway().stop();
        }
    }

    private void serveOneWebSocket(int port, AtomicReference<JsonObject> identify, String eventLine) {
        try (Socket socket = webSocketServer.accept()) {
            accepted = socket;
            socket.setSoTimeout(15_000);
            InputStream input = socket.getInputStream();
            OutputStream output = socket.getOutputStream();

            String request = readHttpRequest(input);
            String key = header(request, "Sec-WebSocket-Key");
            String accept = Base64.getEncoder().encodeToString(MessageDigest.getInstance("SHA-1")
                    .digest((key + "258EAFA5-E914-47DA-95CA-C5AB0DC85B11").getBytes(StandardCharsets.US_ASCII)));
            output.write(("HTTP/1.1 101 Switching Protocols\r\n"
                    + "Upgrade: websocket\r\n"
                    + "Connection: Upgrade\r\n"
                    + "Sec-WebSocket-Accept: " + accept + "\r\n\r\n")
                    .getBytes(StandardCharsets.US_ASCII));
            output.flush();

            output.write(textFrame("{\"op\":10,\"d\":{\"heartbeat_interval\":5000}}"));
            output.flush();

            DataInputStream frames = new DataInputStream(input);
            while (true) {
                Frame frame = readFrame(frames);
                if (frame == null || frame.opcode == 8) {
                    return;
                }
                if (frame.opcode != 1) {
                    continue;
                }
                JsonObject payload = JsonParser.parseString(frame.payload).getAsJsonObject();
                int op = payload.has("op") ? payload.get("op").getAsInt() : -1;
                if (op == 2) {
                    identify.set(payload);
                    output.write(textFrame("{\"op\":0,\"s\":1,\"t\":\"READY\",\"d\":{\"session_id\":\"test-session\",\"user\":{\"id\":\"bot\",\"username\":\"MCAgentTest\",\"bot\":true}}}"));
                    output.write(textFrame(eventLine));
                    output.flush();
                } else if (op == 1) {
                    output.write(textFrame("{\"op\":11}"));
                    output.flush();
                }
            }
        } catch (IOException | java.security.NoSuchAlgorithmException e) {
            // The client can abort the socket during teardown; that is expected.
        }
    }

    private record Frame(int opcode, String payload) {
    }

    private static Frame readFrame(DataInputStream in) throws IOException {
        int first = in.read();
        if (first < 0) {
            return null;
        }
        int second = in.readUnsignedByte();
        int opcode = first & 0x0f;
        boolean masked = (second & 0x80) != 0;
        long length = second & 0x7f;
        if (length == 126) {
            length = in.readUnsignedShort();
        } else if (length == 127) {
            length = in.readLong();
        }
        if (length > 1_000_000) {
            throw new IOException("test frame too large");
        }
        byte[] mask = new byte[4];
        if (masked) {
            in.readFully(mask);
        }
        byte[] payload = new byte[(int) length];
        in.readFully(payload);
        if (masked) {
            for (int i = 0; i < payload.length; i++) {
                payload[i] ^= mask[i % 4];
            }
        }
        return new Frame(opcode, new String(payload, StandardCharsets.UTF_8));
    }

    private static byte[] textFrame(String text) {
        byte[] payload = text.getBytes(StandardCharsets.UTF_8);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write(0x81);
        if (payload.length < 126) {
            out.write(payload.length);
        } else if (payload.length <= 0xffff) {
            out.write(126);
            out.write((payload.length >> 8) & 0xff);
            out.write(payload.length & 0xff);
        } else {
            out.write(127);
            for (int shift = 56; shift >= 0; shift -= 8) {
                out.write((int) ((long) payload.length >> shift) & 0xff);
            }
        }
        out.writeBytes(payload);
        return out.toByteArray();
    }

    private static String readHttpRequest(InputStream input) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        int state = 0;
        while (state < 4) {
            int b = input.read();
            if (b < 0) {
                break;
            }
            out.write(b);
            if (b == '\r' && (state == 0 || state == 2)) {
                state++;
            } else if (b == '\n' && (state == 1 || state == 3)) {
                state++;
            } else {
                state = 0;
            }
        }
        return out.toString(StandardCharsets.US_ASCII);
    }

    private static String header(String request, String name) {
        for (String line : request.split("\r\n")) {
            int colon = line.indexOf(':');
            if (colon > 0 && line.substring(0, colon).trim().equalsIgnoreCase(name)) {
                return line.substring(colon + 1).trim();
            }
        }
        throw new IllegalArgumentException("missing header " + name);
    }

    private static void sendJson(com.sun.net.httpserver.HttpExchange exchange, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().add("Content-Type", "application/json");
        exchange.sendResponseHeaders(200, bytes.length);
        exchange.getResponseBody().write(bytes);
        exchange.close();
    }
}
