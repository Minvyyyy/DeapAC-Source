package ru.mevir.nyashac.data;

public record AimSnapshot(
        long timestamp,
        float yaw,
        float pitch,
        float deltaYaw,
        float deltaPitch
) {}
