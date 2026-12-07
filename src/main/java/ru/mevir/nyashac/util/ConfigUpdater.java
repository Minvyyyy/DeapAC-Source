package ru.mevir.nyashac.util;

import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.BufferedReader;
import java.io.File;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.*;

public final class ConfigUpdater {

    private ConfigUpdater() {}

    public static void update(JavaPlugin plugin) {
        File configFile = new File(plugin.getDataFolder(), "config.yml");
        if (!configFile.exists()) {
            plugin.saveDefaultConfig();
            return;
        }

        try {
            InputStream defaultStream = plugin.getResource("config.yml");
            if (defaultStream == null) return;

            List<String> defaultLines = new ArrayList<>();
            try (BufferedReader reader = new BufferedReader(new InputStreamReader(defaultStream, StandardCharsets.UTF_8))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    defaultLines.add(line);
                }
            }

            YamlConfiguration defaultConfig = new YamlConfiguration();
            defaultConfig.loadFromString(String.join("\n", defaultLines));

            try {
                plugin.getConfig().setDefaults(defaultConfig);
                plugin.getConfig().options().copyDefaults(true);
            } catch (Throwable ignored) {}

            byte[] diskBytes = Files.readAllBytes(configFile.toPath());
            String diskContent = new String(diskBytes, StandardCharsets.UTF_8);
            YamlConfiguration diskConfig = new YamlConfiguration();
            diskConfig.loadFromString(diskContent);

            List<String> mergedLines = mergeTemplateWithDisk(defaultLines, defaultConfig, diskConfig);

            String mergedText = String.join("\n", mergedLines) + "\n";

            if (!mergedText.trim().equals(diskContent.trim())) {
                Files.write(configFile.toPath(), mergedText.getBytes(StandardCharsets.UTF_8));
                plugin.reloadConfig();
                plugin.getLogger().info("§a[DeapAC Config] Конфигурация успешно синхронизирована (все ваши настройки сохранены).");
            }
        } catch (Exception e) {
            plugin.getLogger().warning("Could not auto-update config.yml: " + e.getMessage());
        }
    }

    private static List<String> mergeTemplateWithDisk(List<String> defaultLines,
                                                      YamlConfiguration defaultConfig,
                                                      YamlConfiguration diskConfig) {
        List<String> out = new ArrayList<>();
        Deque<KeyInfo> stack = new ArrayDeque<>();
        Set<String> processedRootKeys = new HashSet<>();

        boolean skippingDefaultList = false;
        int listIndent = -1;

        for (String line : defaultLines) {
            String trimmed = line.trim();

            if (skippingDefaultList) {
                int currentIndent = getIndentation(line);
                if (trimmed.startsWith("-") || (trimmed.startsWith("#") && currentIndent > listIndent)) {
                    continue;
                } else if (trimmed.isEmpty()) {
                    continue;
                } else if (currentIndent <= listIndent) {
                    skippingDefaultList = false;
                }
            }

            if (trimmed.isEmpty() || trimmed.startsWith("#")) {
                out.add(line);
                continue;
            }

            int colonIdx = line.indexOf(':');
            if (colonIdx == -1 || trimmed.startsWith("-")) {
                out.add(line);
                continue;
            }

            int indent = getIndentation(line);
            String key = line.substring(indent, colonIdx).trim();

            while (!stack.isEmpty() && stack.peek().indent >= indent) {
                stack.pop();
            }

            String fullPath = stack.isEmpty() ? key : stack.peek().fullPath + "." + key;
            stack.push(new KeyInfo(indent, key, fullPath));

            if (stack.size() == 1) {
                processedRootKeys.add(key);
            }

            if (defaultConfig.isConfigurationSection(fullPath)) {

                out.add(line);
                continue;
            }

            if (!diskConfig.contains(fullPath)) {

                out.add(line);
                continue;
            }

            String inlineComment = "";
            String afterColon = line.substring(colonIdx + 1);
            int hashIdx = afterColon.indexOf('#');
            if (hashIdx != -1) {
                inlineComment = "  " + afterColon.substring(hashIdx).trim();
            }

            if (diskConfig.isList(fullPath)) {
                List<?> list = diskConfig.getList(fullPath);
                if (list == null || list.isEmpty()) {
                    out.add(makeIndent(indent) + key + ": []" + (inlineComment.isEmpty() ? "" : " " + inlineComment));
                } else {
                    out.add(makeIndent(indent) + key + ":" + (inlineComment.isEmpty() ? "" : " " + inlineComment));
                    for (Object item : list) {
                        out.add(makeIndent(indent + 2) + "- " + formatYamlValue(item));
                    }
                }
                skippingDefaultList = true;
                listIndent = indent;
            } else if (diskConfig.isBoolean(fullPath)) {
                boolean b = diskConfig.getBoolean(fullPath);
                out.add(makeIndent(indent) + key + ": " + b + (inlineComment.isEmpty() ? "" : " " + inlineComment));
            } else if (diskConfig.isInt(fullPath) || diskConfig.isLong(fullPath)) {
                long val = diskConfig.getLong(fullPath);
                out.add(makeIndent(indent) + key + ": " + val + (inlineComment.isEmpty() ? "" : " " + inlineComment));
            } else if (diskConfig.isDouble(fullPath)) {
                double val = diskConfig.getDouble(fullPath);
                out.add(makeIndent(indent) + key + ": " + val + (inlineComment.isEmpty() ? "" : " " + inlineComment));
            } else {
                Object val = diskConfig.get(fullPath);
                out.add(makeIndent(indent) + key + ": " + formatYamlValue(val) + (inlineComment.isEmpty() ? "" : " " + inlineComment));
            }
        }

        for (String rootKey : diskConfig.getKeys(false)) {
            if (!processedRootKeys.contains(rootKey)) {
                out.add("");
                out.add("# Пользовательская настройка / Custom setting: " + rootKey);
                YamlConfiguration temp = new YamlConfiguration();
                temp.set(rootKey, diskConfig.get(rootKey));
                String secYaml = temp.saveToString();
                for (String sLine : secYaml.split("\r?\n")) {
                    if (!sLine.trim().isEmpty()) {
                        out.add(sLine);
                    }
                }
            }
        }

        return out;
    }

    private static String formatYamlValue(Object obj) {
        if (obj == null) return "null";
        if (obj instanceof Boolean || obj instanceof Number) {
            return String.valueOf(obj);
        }
        String s = String.valueOf(obj);
        if (s.isEmpty()) return "\"\"";
        if (s.equalsIgnoreCase("true") || s.equalsIgnoreCase("false") || s.equalsIgnoreCase("null")
                || s.contains(":") || s.contains("#") || s.contains("\"") || s.contains("'")
                || s.contains("[") || s.contains("]") || s.contains("{") || s.contains("}")
                || s.startsWith("%") || s.startsWith("@") || s.startsWith("&") || s.startsWith("*")
                || s.startsWith("-") || s.startsWith("?") || s.contains("\n") || s.startsWith(" ") || s.endsWith(" ")) {
            return "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"") + "\"";
        }
        return s;
    }

    private static String makeIndent(int count) {
        return " ".repeat(Math.max(0, count));
    }

    private static int getIndentation(String line) {
        int count = 0;
        while (count < line.length() && line.charAt(count) == ' ') {
            count++;
        }
        return count;
    }

    private static class KeyInfo {
        final int indent;
        final String key;
        final String fullPath;

        KeyInfo(int indent, String key, String fullPath) {
            this.indent = indent;
            this.key = key;
            this.fullPath = fullPath;
        }
    }
}
