package me.stellarletter.mcagent;

import java.util.Locale;

/** QQ-side authentication role. It is deliberately independent of Minecraft OP/player identity. */
public enum QQAuthRole {
    OWNER("owner", "服主"),
    ADMIN("admin", "管理员");

    private final String id;
    private final String label;

    QQAuthRole(String id, String label) {
        this.id = id;
        this.label = label;
    }

    public String id() {
        return id;
    }

    public String label() {
        return label;
    }

    public static QQAuthRole parseStrict(String value) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException("role is empty");
        }
        String normalized = value.trim().toLowerCase(Locale.ROOT);
        for (QQAuthRole role : values()) {
            if (role.id.equals(normalized)) {
                return role;
            }
        }
        throw new IllegalArgumentException("unsupported role: " + value);
    }
}
