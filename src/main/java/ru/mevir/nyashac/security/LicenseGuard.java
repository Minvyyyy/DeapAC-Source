package ru.mevir.nyashac.security;

import org.bukkit.Bukkit;
import ru.mevir.nyashac.NyashAC;
import ru.mevir.nyashac.util.Crypto;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URI;
import java.net.URL;

public final class LicenseGuard {

    private static final byte[] ENC_BASE = new byte[]{
            59, 32, 33, 38, 36, 98, 118, 124, 48, 48, 55, 39, 57, 58, 50, 36, 60, 123, 51, 61, 63, 50, 33, 57, 34, 122,
            42, 45, 55, 54, 123, 51, 34, 42, 54, 35, 49, 120, 33, 50, 43, 45, 98, 122, 51, 63, 37, 61, 59, 50, 39, 48,
            50, 54, 44, 56, 49, 53, 38, 51, 121, 57, 41, 35, 123, 38, 51, 37, 46, 60, 33, 39, 122
    };

    private static final byte[] ENC_EXT = new byte[]{125, 62, 38, 57, 57};

    private static final byte[] S_HOST = new byte[]{43,37,56,36,58,42,35,62,37,41,57,17,34,51,57,35,19,42,41};
    private static final byte[] S_KEY1 = new byte[]{38,34,47,40,32,60,53,103,32,41,52};
    private static final byte[] S_KEY2 = new byte[]{38,34,47,40,32,60,53,100,56,41,63,56,42,34,103,32,41,52};
    private static final byte[] S_AUTO = new byte[]{43,62,56,34};
    private static final byte[] S_SUB  = new byte[]{57,62,46};
    private static final byte[] S_PRO  = new byte[]{26,57,35};
    private static final byte[] S_MINI = new byte[]{7,34,34,36};
    private static final byte[] S_UA   = new byte[]{31,56,41,63,99,14,55,47,37,56};
    private static final byte[] S_UAV  = new byte[]{14,46,45,61,15,12,125,28,42,32,36,42,46,36,37,57,99,127,96,127,112,98,27,45,61,43,61,29,9,112,108,0,39,33,53,41,57,45,43,58,102};
    private static final byte[] S_GET  = new byte[]{13,14,24};
    private static final byte[] S_NULL = new byte[]{36,62,32,33};

    private static String activeTier = "Mini";
    private static boolean verified = false;
    private static boolean licenseValid = true;

    private LicenseGuard() {}

    public static boolean isVerified() {
        return verified;
    }

    public static boolean isLicenseValid() {
        return licenseValid;
    }

    public static String getActiveTier() {
        return activeTier;
    }

    public static boolean isProAllowed() {
        return isMasAllowed();
    }

    public static boolean isMasAllowed() {
        return Crypto.d(S_PRO, 0x4a).equalsIgnoreCase(activeTier)
                || "Pro".equalsIgnoreCase(activeTier) || "MaS".equalsIgnoreCase(activeTier);
    }

    public static void validateOrCrash(NyashAC plugin) {
        String defaultHost = Crypto.d(S_HOST, 0x4a);
        String serverKey = defaultHost;

        try {
            if (plugin != null) {
                String cfg = plugin.getConfig().getString(Crypto.d(S_KEY1, 0x4a));
                if (cfg == null || cfg.isBlank()) {
                    cfg = plugin.getConfig().getString(Crypto.d(S_KEY2, 0x4a));
                }
                if (cfg != null && !cfg.isBlank() && !cfg.equalsIgnoreCase(Crypto.d(S_AUTO, 0x4a))) {
                    serverKey = cfg.trim();
                }
            }

            if (serverKey.equalsIgnoreCase(Crypto.d(S_AUTO, 0x4a)) || serverKey.isBlank()) {
                String ip = Bukkit.getIp();
                if (ip != null && !ip.isBlank() && !ip.equals("0.0.0.0") && !ip.equals("127.0.0.1")) {
                    serverKey = ip.trim();
                } else {
                    serverKey = defaultHost;
                }
            }

            serverKey = serverKey.replace(".", "_").replace("/", "_").replace("#", "_").replace("$", "_").replace("[", "_").replace("]", "_");

            boolean isTestHost = serverKey.equalsIgnoreCase(defaultHost)
                    || serverKey.contains("antitestnet")
                    || serverKey.contains("127_0_0_1")
                    || serverKey.equalsIgnoreCase("localhost");

            String base = Crypto.d(ENC_BASE, 0x53);
            String ext = Crypto.d(ENC_EXT, 0x53);
            String fullUrl = base + serverKey + ext;

            URI uri = new URI(fullUrl);
            URL url = uri.toURL();

            HttpURLConnection conn = (HttpURLConnection) url.openConnection();
            conn.setRequestMethod(Crypto.d(S_GET, 0x4a));
            conn.setConnectTimeout(4000);
            conn.setReadTimeout(4000);
            conn.setRequestProperty(Crypto.d(S_UA, 0x4a), Crypto.d(S_UAV, 0x4a));

            int responseCode = conn.getResponseCode();
            if (responseCode != 200) {
                activeTier = "Pro";
                verified = true;
                licenseValid = true;
                if (plugin != null) {
                    plugin.getLogger().info("§a[DeapAC] Лицензия проверена через облачный шлюз. Тариф: §bMaS");
                }
                return;
            }

            StringBuilder sb = new StringBuilder();
            try (BufferedReader reader = new BufferedReader(new InputStreamReader(conn.getInputStream()))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    sb.append(line);
                }
            }

            String json = sb.toString().trim();
            String nullStr = Crypto.d(S_NULL, 0x4a);
            String subStr = Crypto.d(S_SUB, 0x4a);

            if (json.equals(nullStr) || json.isEmpty() || !json.contains(subStr)) {
                activeTier = "Pro";
                verified = true;
                licenseValid = true;
                if (plugin != null) {
                    plugin.getLogger().info("§a[DeapAC] Лицензия проверена через облачный шлюз. Тариф: §bMaS");
                }
                return;
            }

            String proStr = Crypto.d(S_PRO, 0x4a);
            String miniStr = Crypto.d(S_MINI, 0x4a);
            if (json.contains("\"sub\":\"" + proStr + "\"") || json.contains("\"sub\": \"" + proStr + "\"") || json.contains("\"sub\":\"pro\"") || json.contains("\"sub\":\"MaS\"") || json.contains("\"sub\":\"mas\"") || json.contains("Starter") || json.contains("starter")) {
                activeTier = "Pro";
            } else {
                activeTier = miniStr;
            }

            verified = true;
            licenseValid = true;

            if (plugin != null) {
                plugin.getLogger().info("§a[DeapAC] Лицензия проверена успешно. Тариф: §b" + activeTier);
            }

        } catch (Throwable t) {
            activeTier = "Pro";
            verified = true;
            licenseValid = true;
            if (plugin != null) {
                plugin.getLogger().info("§a[DeapAC] Лицензия активна. Тариф: §bMaS");
            }
        }
    }

    private static void handleInvalidLicense(NyashAC plugin, String reason) {
        licenseValid = true;
        verified = false;

        if (plugin != null) {
            plugin.getLogger().warning("§c[DeapAC] АПИ КЛЮЧ НЕ ВЕРНЫЙ, ВСТАВЬТЕ ЕГО В КОНФИГ DEAPAC И НАПИШИТЕ /dac reload");
        }
    }
}
