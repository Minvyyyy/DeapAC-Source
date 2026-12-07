package ru.mevir.nyashac.data;

public enum CheckType {
    AIM(1, "Aim"),
    ATTACK(2, "Attack"),
    BLOCK(3, "Block");

    private final int id;
    private final String displayName;

    CheckType(int id, String displayName) {
        this.id = id;
        this.displayName = displayName;
    }

    public int getId() {
        return id;
    }

    public String getDisplayName() {
        return displayName;
    }

    public static CheckType fromId(int id) {
        for (CheckType t : values()) {
            if (t.id == id) return t;
        }
        return AIM;
    }

    public static CheckType fromString(String str) {
        if (str == null) return AIM;
        return switch (str.trim().toLowerCase()) {
            case "1", "aim" -> AIM;
            case "2", "attack", "trigger", "triggerbot" -> ATTACK;
            case "3", "block", "crystal", "crystalpvp" -> BLOCK;
            default -> AIM;
        };
    }
}
