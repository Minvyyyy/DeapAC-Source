package ru.mevir.nyashac.util;

public final class ColorUtil {

    private ColorUtil() {}

    public static String getGradientColor(int percent) {
        percent = Math.max(0, Math.min(100, percent));

        if (percent <= 25) {
            return "§a";
        } else if (percent <= 50) {
            return "§e";
        } else if (percent <= 75) {
            return "§6";
        } else {
            return "§c";
        }
    }

    public static String formatChance(int percent) {
        return getGradientColor(percent) + percent + "%";
    }
}
