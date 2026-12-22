package me.stellarletter.mcagent;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.function.LongSupplier;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;

/**
 * QQ-to-Minecraft-player bindings. A QQ identity may be bound to several
 * Minecraft accounts, but one Minecraft account (UUID) can only be bound to a
 * single QQ identity. Approvals persist in {@code bindings.json} in the MCAgent
 * data directory (Fabric: {@code config/mcagent/}, Paper: {@code plugins/MCAgent/});
 * pending receipts are memory-only and expire. QQ identity is scoped to
 * (group_openid, member_openid) because QQ event openids are group-scoped.
 */
public final class QQBindStore {
    public static final String FILE_NAME = "bindings.json";
    public static final int RECEIPT_TTL_SECONDS = 600;
    private static final int MAX_PENDING = 64;
    private static final String RECEIPT_ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
    private static final int RECEIPT_LENGTH = 8;

    private static final Gson GSON = new GsonBuilder()
            .setPrettyPrinting()
            .disableHtmlEscaping()
            .create();

    public record ReceiptRequest(String receipt, int expiresInSeconds) {
    }

    public record Binding(String groupOpenId, String memberOpenId, String nickname,
                          UUID playerUuid, String playerName, long boundAtMillis) {
    }

    public record Approval(String groupOpenId, String memberOpenId, String nickname,
                           UUID playerUuid, String playerName, boolean replaced) {
    }

    private static final class Pending {
        final String receipt;
        final String groupOpenId;
        final String memberOpenId;
        final String nickname;
        final long expiresAtMillis;

        Pending(String receipt, String groupOpenId, String memberOpenId, String nickname,
                long expiresAtMillis) {
            this.receipt = receipt;
            this.groupOpenId = groupOpenId;
            this.memberOpenId = memberOpenId;
            this.nickname = nickname;
            this.expiresAtMillis = expiresAtMillis;
        }
    }

    private static final class BindFile {
        int version = 1;
        List<BindRecord> bindings = new ArrayList<>();
    }

    private static final class BindRecord {
        String groupOpenId;
        String memberOpenId;
        String nickname;
        String playerUuid;
        String playerName;
        long boundAtMillis;
    }

    private final Path file;
    private final LongSupplier clock;
    private final SecureRandom random = new SecureRandom();
    private final Map<String, Pending> pending = new LinkedHashMap<>();
    /** Keyed by Minecraft player UUID: one player account can only be bound to one QQ identity. */
    private final Map<UUID, Binding> bindings = new LinkedHashMap<>();

    private QQBindStore(Path file, LongSupplier clock) {
        this.file = file;
        this.clock = clock;
    }

    public static QQBindStore load(Path dataDir) throws IOException {
        return load(dataDir, System::currentTimeMillis);
    }

    static QQBindStore load(Path dataDir, LongSupplier clock) throws IOException {
        Path file = dataDir.resolve(FILE_NAME);
        Files.createDirectories(file.getParent());
        QQBindStore store = new QQBindStore(file, clock);
        if (Files.exists(file)) {
            store.readFile();
        }
        return store;
    }

    /** Minecraft accounts bound to one QQ identity. */
    public synchronized List<Binding> bindingsFor(String groupOpenId, String memberOpenId) {
        String group = groupOpenId == null ? "" : groupOpenId.trim();
        String member = memberOpenId == null ? "" : memberOpenId.trim();
        List<Binding> result = new ArrayList<>();
        for (Binding binding : bindings.values()) {
            if (binding.groupOpenId().equals(group) && binding.memberOpenId().equals(member)) {
                result.add(binding);
            }
        }
        return List.copyOf(result);
    }

    /** The QQ identity bound to one Minecraft account, or null when unbound. */
    public synchronized Binding bindingForPlayer(UUID playerUuid) {
        return playerUuid == null ? null : bindings.get(playerUuid);
    }

    /** QQ identities bound to a Minecraft player name (case-insensitive, like Minecraft names). */
    public synchronized List<Binding> bindingsForPlayer(String playerName) {
        String name = TextSanitizer.cleanInput(playerName, 40);
        if (name.isBlank()) {
            return List.of();
        }
        List<Binding> result = new ArrayList<>();
        for (Binding binding : bindings.values()) {
            if (binding.playerName().equalsIgnoreCase(name)) {
                result.add(binding);
            }
        }
        return List.copyOf(result);
    }

    public synchronized ReceiptRequest request(String groupOpenId, String memberOpenId, String nickname) {
        String group = requireId(groupOpenId, "group_openid");
        String member = requireId(memberOpenId, "member_openid");
        pruneExpired();
        pending.values().removeIf(p -> p.groupOpenId.equals(group) && p.memberOpenId.equals(member));
        if (pending.size() >= MAX_PENDING) {
            throw new IllegalArgumentException("待处理绑定请求过多，请稍后重试");
        }
        String receipt = generateReceipt();
        long expiresAt = clock.getAsLong() + RECEIPT_TTL_SECONDS * 1000L;
        String cleanedNickname = TextSanitizer.cleanInput(nickname, 40);
        if (cleanedNickname.isBlank()) {
            cleanedNickname = "群友";
        }
        pending.put(receipt, new Pending(receipt, group, member, cleanedNickname, expiresAt));
        return new ReceiptRequest(receipt, RECEIPT_TTL_SECONDS);
    }

    /**
     * Consumes a receipt. The Minecraft player presenting the receipt proves
     * control of that player account by executing the in-game command on it.
     * An existing binding of the same player account (to this or another QQ
     * identity) is replaced.
     */
    public synchronized Approval bind(String receipt, UUID playerUuid, String playerName) {
        if (playerUuid == null) {
            throw new IllegalArgumentException("missing player_uuid");
        }
        String name = TextSanitizer.cleanInput(playerName, 40);
        if (name.isBlank()) {
            throw new IllegalArgumentException("missing player_name");
        }
        String code = normalizeReceipt(receipt);
        pruneExpired();
        Pending request = pending.get(code);
        if (request == null) {
            throw new IllegalArgumentException("回执号无效、已过期或已被使用");
        }

        Binding next = new Binding(request.groupOpenId, request.memberOpenId, request.nickname,
                playerUuid, name, clock.getAsLong());
        Map<UUID, Binding> previous = new LinkedHashMap<>(bindings);
        Binding old = bindings.put(playerUuid, next);
        try {
            saveFile();
        } catch (IOException e) {
            bindings.clear();
            bindings.putAll(previous);
            throw new IllegalStateException("无法保存 QQ 绑定数据: " + e.getMessage(), e);
        }
        pending.remove(code);
        pending.values().removeIf(p -> p.groupOpenId.equals(request.groupOpenId)
                && p.memberOpenId.equals(request.memberOpenId));
        return new Approval(next.groupOpenId(), next.memberOpenId(), next.nickname(),
                next.playerUuid(), next.playerName(), old != null);
    }

    /** Number of bound Minecraft accounts. */
    public synchronized int count() {
        return bindings.size();
    }

    public synchronized int pendingCount() {
        pruneExpired();
        return pending.size();
    }

    private void readFile() throws IOException {
        String json = Files.readString(file, StandardCharsets.UTF_8);
        BindFile data;
        try {
            data = GSON.fromJson(json, BindFile.class);
        } catch (RuntimeException e) {
            throw new IOException("cannot parse " + file + ": " + e.getMessage(), e);
        }
        if (data == null) {
            throw new IOException("empty QQ bindings file: " + file);
        }
        if (data.version != 1) {
            throw new IOException("unsupported QQ bindings file version " + data.version + ": " + file);
        }
        if (data.bindings == null) {
            return;
        }
        for (BindRecord record : data.bindings) {
            if (record == null) {
                throw new IOException("null QQ binding entry in " + file);
            }
            String group;
            String member;
            UUID playerUuid;
            try {
                group = requireId(record.groupOpenId, "group_openid");
                member = requireId(record.memberOpenId, "member_openid");
                playerUuid = requireUuid(record.playerUuid);
            } catch (IllegalArgumentException e) {
                throw new IOException("invalid QQ binding entry in " + file + ": " + e.getMessage(), e);
            }
            String playerName = TextSanitizer.cleanInput(record.playerName, 40);
            if (playerName.isBlank()) {
                throw new IOException("missing player_name in QQ binding entry in " + file);
            }
            String nickname = record.nickname == null || record.nickname.isBlank()
                    ? "群友" : record.nickname;
            Binding binding = new Binding(group, member, nickname, playerUuid, playerName,
                    record.boundAtMillis);
            if (bindings.put(playerUuid, binding) != null) {
                throw new IOException("duplicate Minecraft player in QQ bindings file: " + file);
            }
        }
    }

    private void saveFile() throws IOException {
        Files.createDirectories(file.getParent());
        BindFile data = new BindFile();
        for (Binding binding : bindings.values()) {
            BindRecord record = new BindRecord();
            record.groupOpenId = binding.groupOpenId();
            record.memberOpenId = binding.memberOpenId();
            record.nickname = binding.nickname();
            record.playerUuid = binding.playerUuid().toString();
            record.playerName = binding.playerName();
            record.boundAtMillis = binding.boundAtMillis();
            data.bindings.add(record);
        }
        Path temp = file.resolveSibling(file.getFileName() + ".tmp");
        Files.writeString(temp, GSON.toJson(data), StandardCharsets.UTF_8);
        try {
            Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (AtomicMoveNotSupportedException e) {
            Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    private void pruneExpired() {
        long now = clock.getAsLong();
        pending.values().removeIf(p -> p.expiresAtMillis <= now);
    }

    private String generateReceipt() {
        for (int attempt = 0; attempt < 128; attempt++) {
            StringBuilder code = new StringBuilder(RECEIPT_LENGTH);
            for (int i = 0; i < RECEIPT_LENGTH; i++) {
                code.append(RECEIPT_ALPHABET.charAt(random.nextInt(RECEIPT_ALPHABET.length())));
            }
            String candidate = code.toString();
            if (!pending.containsKey(candidate)) {
                return candidate;
            }
        }
        throw new IllegalStateException("cannot generate QQ bind receipt");
    }

    private static String normalizeReceipt(String receipt) {
        if (receipt == null) {
            return "";
        }
        return receipt.trim().toUpperCase(Locale.ROOT);
    }

    private static String requireId(String value, String label) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException("missing " + label);
        }
        return value.trim();
    }

    private static UUID requireUuid(String value) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException("missing player_uuid");
        }
        try {
            return UUID.fromString(value.trim());
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("invalid player_uuid: " + value);
        }
    }
}
