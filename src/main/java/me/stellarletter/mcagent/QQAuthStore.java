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
import java.util.function.LongSupplier;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;

/**
 * QQ-side authentication state. Approvals persist in {@code auth.json} in the
 * MCAgent data directory (Fabric: {@code config/mcagent/}, Paper:
 * {@code plugins/MCAgent/}); pending receipts are memory-only and expire.
 * Identity is scoped to (group_openid, member_openid) because QQ event openids
 * are group-scoped.
 */
public final class QQAuthStore {
    public static final String FILE_NAME = "auth.json";
    public static final int RECEIPT_TTL_SECONDS = 600;
    private static final int MAX_PENDING = 64;
    private static final String RECEIPT_ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
    private static final int RECEIPT_LENGTH = 8;

    private static final Gson GSON = new GsonBuilder()
            .setPrettyPrinting()
            .disableHtmlEscaping()
            .create();

    public record ReceiptRequest(boolean alreadyAuthenticated, QQAuthRole role,
                                 String receipt, int expiresInSeconds) {
    }

    public record Approval(String groupOpenId, String memberOpenId, String nickname,
                           QQAuthRole role, boolean replaced) {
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

    private static final class Admin {
        final String groupOpenId;
        final String memberOpenId;
        final String nickname;
        final QQAuthRole role;
        final long approvedAtMillis;

        Admin(String groupOpenId, String memberOpenId, String nickname, QQAuthRole role,
              long approvedAtMillis) {
            this.groupOpenId = groupOpenId;
            this.memberOpenId = memberOpenId;
            this.nickname = nickname;
            this.role = role;
            this.approvedAtMillis = approvedAtMillis;
        }
    }

    private static final class AuthFile {
        int version = 1;
        List<AdminRecord> admins = new ArrayList<>();
    }

    private static final class AdminRecord {
        String groupOpenId;
        String memberOpenId;
        String nickname;
        String role;
        long approvedAtMillis;
    }

    private final Path file;
    private final LongSupplier clock;
    private final SecureRandom random = new SecureRandom();
    private final Map<String, Admin> admins = new LinkedHashMap<>();
    private final Map<String, Pending> pending = new LinkedHashMap<>();

    private QQAuthStore(Path file, LongSupplier clock) {
        this.file = file;
        this.clock = clock;
    }

    public static QQAuthStore load(Path dataDir) throws IOException {
        return load(dataDir, System::currentTimeMillis);
    }

    static QQAuthStore load(Path dataDir, LongSupplier clock) throws IOException {
        Path file = dataDir.resolve(FILE_NAME);
        Files.createDirectories(file.getParent());
        QQAuthStore store = new QQAuthStore(file, clock);
        if (Files.exists(file)) {
            store.readFile();
        }
        return store;
    }

    public synchronized QQAuthRole roleFor(String groupOpenId, String memberOpenId) {
        Admin admin = admins.get(key(groupOpenId, memberOpenId));
        return admin == null ? null : admin.role;
    }

    public synchronized ReceiptRequest request(String groupOpenId, String memberOpenId, String nickname) {
        String group = requireId(groupOpenId, "group_openid");
        String member = requireId(memberOpenId, "member_openid");
        pruneExpired();
        Admin existing = admins.get(key(group, member));
        if (existing != null) {
            return new ReceiptRequest(true, existing.role, null, 0);
        }

        pending.values().removeIf(p -> p.groupOpenId.equals(group) && p.memberOpenId.equals(member));
        if (pending.size() >= MAX_PENDING) {
            throw new IllegalArgumentException("待处理认证请求过多，请稍后重试");
        }
        String receipt = generateReceipt();
        long expiresAt = clock.getAsLong() + RECEIPT_TTL_SECONDS * 1000L;
        String cleanedNickname = TextSanitizer.cleanInput(nickname, 40);
        if (cleanedNickname.isBlank()) {
            cleanedNickname = "群友";
        }
        pending.put(receipt, new Pending(receipt, group, member, cleanedNickname, expiresAt));
        return new ReceiptRequest(false, null, receipt, RECEIPT_TTL_SECONDS);
    }

    /**
     * Consumes a receipt. A null role means the console did not specify one;
     * default to ADMIN (the safer of the two QQ-side roles).
     */
    public synchronized Approval approve(String receipt, QQAuthRole role) {
        String code = normalizeReceipt(receipt);
        pruneExpired();
        Pending request = pending.get(code);
        if (request == null) {
            throw new IllegalArgumentException("回执号无效、已过期或已被使用");
        }

        QQAuthRole granted = role == null ? QQAuthRole.ADMIN : role;
        String identityKey = key(request.groupOpenId, request.memberOpenId);
        Admin previous = admins.get(identityKey);
        Admin next = new Admin(request.groupOpenId, request.memberOpenId, request.nickname,
                granted, clock.getAsLong());
        admins.put(identityKey, next);
        try {
            saveFile();
        } catch (IOException e) {
            if (previous == null) {
                admins.remove(identityKey);
            } else {
                admins.put(identityKey, previous);
            }
            throw new IllegalStateException("无法保存 QQ 认证数据: " + e.getMessage(), e);
        }
        pending.remove(code);
        pending.values().removeIf(p -> p.groupOpenId.equals(request.groupOpenId)
                && p.memberOpenId.equals(request.memberOpenId));
        return new Approval(request.groupOpenId, request.memberOpenId, request.nickname,
                granted, previous != null);
    }

    public synchronized int adminCount() {
        return admins.size();
    }

    public synchronized int pendingCount() {
        pruneExpired();
        return pending.size();
    }

    private void readFile() throws IOException {
        String json = Files.readString(file, StandardCharsets.UTF_8);
        AuthFile data;
        try {
            data = GSON.fromJson(json, AuthFile.class);
        } catch (RuntimeException e) {
            throw new IOException("cannot parse " + file + ": " + e.getMessage(), e);
        }
        if (data == null) {
            throw new IOException("empty QQ auth file: " + file);
        }
        if (data.version != 1) {
            throw new IOException("unsupported QQ auth file version " + data.version + ": " + file);
        }
        if (data.admins == null) {
            return;
        }
        for (AdminRecord record : data.admins) {
            if (record == null) {
                throw new IOException("null QQ auth entry in " + file);
            }
            String group;
            String member;
            try {
                group = requireId(record.groupOpenId, "group_openid");
                member = requireId(record.memberOpenId, "member_openid");
            } catch (IllegalArgumentException e) {
                throw new IOException("invalid QQ auth entry in " + file + ": " + e.getMessage(), e);
            }
            QQAuthRole role;
            try {
                role = QQAuthRole.parseStrict(record.role);
            } catch (IllegalArgumentException e) {
                throw new IOException("invalid QQ auth role in " + file + ": " + record.role, e);
            }
            String nickname = record.nickname == null || record.nickname.isBlank()
                    ? "群友" : record.nickname;
            Admin admin = new Admin(group, member, nickname, role, record.approvedAtMillis);
            if (admins.put(key(group, member), admin) != null) {
                throw new IOException("duplicate QQ auth entry in " + file);
            }
        }
    }

    private void saveFile() throws IOException {
        Files.createDirectories(file.getParent());
        AuthFile data = new AuthFile();
        for (Admin admin : admins.values()) {
            AdminRecord record = new AdminRecord();
            record.groupOpenId = admin.groupOpenId;
            record.memberOpenId = admin.memberOpenId;
            record.nickname = admin.nickname;
            record.role = admin.role.id();
            record.approvedAtMillis = admin.approvedAtMillis;
            data.admins.add(record);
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
        throw new IllegalStateException("cannot generate QQ auth receipt");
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

    private static String key(String groupOpenId, String memberOpenId) {
        return (groupOpenId == null ? "" : groupOpenId.trim()) + "\u0000"
                + (memberOpenId == null ? "" : memberOpenId.trim());
    }
}
