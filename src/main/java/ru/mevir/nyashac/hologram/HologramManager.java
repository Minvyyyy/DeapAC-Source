package ru.mevir.nyashac.hologram;

import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.entity.Display;
import org.bukkit.entity.Player;
import org.bukkit.entity.TextDisplay;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.Transformation;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import ru.mevir.nyashac.NyashAC;
import ru.mevir.nyashac.util.ColorUtil;

import java.lang.reflect.Method;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

public class HologramManager {

    private final NyashAC plugin;
    private final Map<UUID, TextDisplay> holograms = new ConcurrentHashMap<>();
    private final Map<UUID, List<Integer>> playerHistory = new ConcurrentHashMap<>();
    private final Map<UUID, String> playerLastModel = new ConcurrentHashMap<>();

    private Method addViewerMethod;
    private Method removeViewerMethod;
    private Method viewersMethod;
    private Method getViewersMethod;
    private Method setVisibleByDefaultMethod;
    private Class<?> viewersClass;
    private boolean reflectionInitialized = false;
    private boolean reflectionTested = false;
    private boolean reflectionWorks = false;

    private BukkitTask enforcementTask;
    private int enforcementCounter = 0;

    public HologramManager(NyashAC plugin) {
        this.plugin = plugin;
        initReflection();
        startEnforcementTask();
    }

    private void initReflection() {
        try {
            addViewerMethod = TextDisplay.class.getMethod("addViewer", Player.class);
        } catch (NoSuchMethodException e) {
            try {
                addViewerMethod = Display.class.getMethod("addViewer", Player.class);
            } catch (NoSuchMethodException e2) {}
        }

        try {
            removeViewerMethod = TextDisplay.class.getMethod("removeViewer", Player.class);
        } catch (NoSuchMethodException e) {
            try {
                removeViewerMethod = Display.class.getMethod("removeViewer", Player.class);
            } catch (NoSuchMethodException e2) {}
        }

        try {
            viewersMethod = TextDisplay.class.getMethod("viewers");
        } catch (NoSuchMethodException e) {
            try {
                viewersMethod = Display.class.getMethod("viewers");
            } catch (NoSuchMethodException e2) {}
        }

        if (viewersMethod != null) {
            viewersClass = viewersMethod.getReturnType();

            try {
                getViewersMethod = viewersClass.getMethod("getViewers");
            } catch (NoSuchMethodException e) {
                try {
                    getViewersMethod = viewersClass.getMethod("viewers");
                } catch (NoSuchMethodException e2) {
                    try {
                        getViewersMethod = viewersClass.getMethod("getPlayers");
                    } catch (NoSuchMethodException e3) {}
                }
            }

            try {
                setVisibleByDefaultMethod = viewersClass.getMethod("setVisibleByDefault", boolean.class);
            } catch (NoSuchMethodException e) {
                try {
                    setVisibleByDefaultMethod = viewersClass.getMethod("setDefaultVisibility", boolean.class);
                } catch (NoSuchMethodException e2) {}
            }
        }

        reflectionInitialized = (addViewerMethod != null && removeViewerMethod != null && viewersMethod != null &&
                                getViewersMethod != null && setVisibleByDefaultMethod != null);
    }

    private void startEnforcementTask() {
        enforcementTask = Bukkit.getScheduler().runTaskTimer(plugin, this::enforceVisibility, 20L, 20L);
    }

    private void enforceVisibility() {
        if (!reflectionWorks) return;

        enforcementCounter++;
        if (enforcementCounter % 60 == 0) {
            plugin.getLogger().info("[HologramManager] Enforcement running. Active holograms: " + holograms.size());
        }

        Collection<Player> staff = getStaffViewers();
        for (Map.Entry<UUID, TextDisplay> entry : holograms.entrySet()) {
            TextDisplay display = entry.getValue();
            if (display != null && display.isValid() && !display.isDead()) {
                enforceDisplayVisibility(display, staff);
            }
        }
    }

    private void enforceDisplayVisibility(TextDisplay display, Collection<Player> staff) {
        try {
            Object viewersObj = viewersMethod.invoke(display);
            if (viewersObj == null) return;

            if (setVisibleByDefaultMethod != null) {
                setVisibleByDefaultMethod.invoke(viewersObj, false);
            }

            if (getViewersMethod != null) {
                @SuppressWarnings("unchecked")
                Set<Player> currentViewers = (Set<Player>) getViewersMethod.invoke(viewersObj);
                if (currentViewers != null && removeViewerMethod != null) {
                    for (Player p : new ArrayList<>(currentViewers)) {
                        if (!staff.contains(p)) {
                            removeViewerMethod.invoke(display, p);
                        }
                    }
                }
            }

            if (addViewerMethod != null) {
                for (Player p : staff) {
                    addViewerMethod.invoke(display, p);
                }
            }
        } catch (Exception e) {
            plugin.getLogger().warning("[HologramManager] Enforcement error: " + e.getMessage());
        }
    }

    private Collection<Player> getStaffViewers() {
        List<Player> viewers = new ArrayList<>();
        for (Player p : Bukkit.getOnlinePlayers()) {
            if ((p.isOp() || p.hasPermission("deapac.see")) && !plugin.getPenaltyManager().isDisabled(p.getUniqueId())) {
                viewers.add(p);
            }
        }
        return viewers;
    }

    private boolean testReflectionOnDisplay(TextDisplay display) {
        if (!reflectionInitialized) return false;
        if (reflectionTested) return reflectionWorks;

        reflectionTested = true;
        try {
            Object viewersObj = viewersMethod.invoke(display);
            if (viewersObj == null) {
                plugin.getLogger().severe("[HologramManager] TEST FAILED: viewers() returned null");
                return false;
            }

            if (setVisibleByDefaultMethod != null) {
                setVisibleByDefaultMethod.invoke(viewersObj, false);
            }

            if (getViewersMethod != null) {
                @SuppressWarnings("unchecked")
                Set<Player> currentViewers = (Set<Player>) getViewersMethod.invoke(viewersObj);
                if (currentViewers == null) {
                    plugin.getLogger().severe("[HologramManager] TEST FAILED: getViewers() returned null");
                    return false;
                }
            }

            reflectionWorks = true;
            plugin.getLogger().info("[HologramManager] ✓✓✓ RUNTIME TEST PASSED - viewer management WORKS!");
            return true;
        } catch (Exception e) {
            plugin.getLogger().severe("[HologramManager] ✗✗✗ RUNTIME TEST FAILED: " + e.getClass().getName() + ": " + e.getMessage());
            e.printStackTrace();
            reflectionWorks = false;
            return false;
        }
    }

    private void hideFromAll(TextDisplay display) {
        if (!reflectionInitialized) return;
        try {
            Object viewersObj = viewersMethod.invoke(display);
            if (viewersObj == null) return;

            if (setVisibleByDefaultMethod != null) {
                setVisibleByDefaultMethod.invoke(viewersObj, false);
            }

            if (getViewersMethod != null) {
                @SuppressWarnings("unchecked")
                Set<Player> currentViewers = (Set<Player>) getViewersMethod.invoke(viewersObj);
                if (currentViewers != null && removeViewerMethod != null) {
                    for (Player p : currentViewers) {
                        removeViewerMethod.invoke(display, p);
                    }
                }
            }
        } catch (Exception e) {
            plugin.getLogger().warning("[HologramManager] Failed to hide hologram: " + e.getMessage());
        }
    }

    private void addViewers(TextDisplay display, Collection<Player> viewers) {
        if (!reflectionInitialized || addViewerMethod == null) return;
        try {
            for (Player p : viewers) {
                addViewerMethod.invoke(display, p);
            }
        } catch (Exception e) {
            plugin.getLogger().warning("[HologramManager] Failed to add viewer: " + e.getMessage());
        }
    }

    private void updateViewers(TextDisplay display, Collection<Player> viewers) {
        hideFromAll(display);
        addViewers(display, viewers);
    }

    public void recordCheck(UUID uuid, int percent) {
        recordCheck(uuid, percent, null);
    }

    public void recordCheck(UUID uuid, int percent, String modelName) {
        if (!plugin.getConfig().getBoolean("hologram.enabled", true)) {
            removeHologram(uuid);
            return;
        }

        if (modelName != null) {
            String clean = modelName;
            if (clean.toLowerCase().contains("attack") || clean.toLowerCase().contains("block") || clean.toLowerCase().contains("trigger")) {
                clean = (plugin.getCloudManager() != null) ? plugin.getCloudManager().getActiveModelsString() : "Mini";
            }
            playerLastModel.put(uuid, clean);
        }

        List<Integer> list = playerHistory.computeIfAbsent(uuid, k -> Collections.synchronizedList(new ArrayList<>()));
        synchronized (list) {
            list.add(percent);
            while (list.size() > 3) {
                list.remove(0);
            }
        }

        Player player = Bukkit.getPlayer(uuid);
        if (player != null && player.isOnline()) {
            updateHologram(player, list);
        }
    }

    public void updateHologram(Player player, List<Integer> checks) {
        if (!plugin.getConfig().getBoolean("hologram.enabled", true)) {
            removeHologram(player.getUniqueId());
            return;
        }

        UUID uuid = player.getUniqueId();
        if (checks == null || checks.isEmpty()) {
            return;
        }

        int sum = 0;
        for (int c : checks) sum += c;
        int overall = sum / checks.size();

        String modelName = playerLastModel.getOrDefault(uuid, plugin.getCloudManager() != null ? plugin.getCloudManager().getActiveModelsString() : "Mini");
        StringBuilder sb = new StringBuilder();
        sb.append("§8[§b").append(modelName).append("§8] ");
        sb.append(ColorUtil.formatChance(overall)).append(" §8/ ");
        for (int i = 0; i < checks.size(); i++) {
            if (i > 0) sb.append("§7, ");
            sb.append("§f").append(checks.get(i)).append("%");
        }

        Component text = Component.text(sb.toString());
        double yOffset = plugin.getConfig().getDouble("hologram.y-offset", 0.6);

        Transformation transform = new Transformation(
                new Vector3f(0f, (float) yOffset, 0f),
                new Quaternionf(),
                new Vector3f(1f, 1f, 1f),
                new Quaternionf()
        );

        TextDisplay display = holograms.get(uuid);
        Collection<Player> viewers = getStaffViewers();

        if (display == null || display.isDead()) {
            display = player.getWorld().spawn(player.getLocation(), TextDisplay.class, d -> {
                d.text(text);
                d.setTransformation(transform);
                d.setBillboard(Display.Billboard.CENTER);
                d.setSeeThrough(true);
                d.setDefaultBackground(false);
                d.setShadowed(true);
                d.setPersistent(false);
            });

            if (plugin.isDebugMode()) {
                plugin.getLogger().info("[HologramManager] Голограмма создана над " + player.getName() + " (видима для " + viewers.size() + " админов)");
            }

            player.addPassenger(display);
            holograms.put(uuid, display);

            applyVisibility(display, viewers);

        } else {
            display.setTransformation(transform);
            display.text(text);
            updateViewers(display, viewers);

            if (display.getVehicle() == null && player.isValid() && !player.isDead()) {
                player.addPassenger(display);
            }

            applyVisibility(display, viewers);
        }
    }

    private void applyVisibility(TextDisplay display, Collection<Player> staff) {
        try {
            display.setVisibleByDefault(false);
            for (Player p : staff) {
                p.showEntity(plugin, display);
            }
        } catch (Throwable t) {
            enforcePacketVisibility(display, staff);
        }
    }

    private void enforcePacketVisibility(TextDisplay display, Collection<Player> staff) {
        try {
            for (Player player : Bukkit.getOnlinePlayers()) {
                boolean canSee = staff.contains(player);
                try {
                    if (canSee) {
                        player.showEntity(plugin, display);
                    } else {
                        player.hideEntity(plugin, display);
                    }
                } catch (Exception ignored) {}
            }
        } catch (Exception e) {}
    }

    public void onPlayerDeath(Player player) {

        TextDisplay display = holograms.remove(player.getUniqueId());
        if (display != null && !display.isDead()) {
            display.remove();
        }
    }

    public void onPlayerRespawn(Player player) {

        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (!player.isOnline()) return;
            List<Integer> list = playerHistory.get(player.getUniqueId());
            if (list != null && !list.isEmpty()) {
                updateHologram(player, list);
            }
        }, 2L);
    }

    public void refreshModelTags(String modelName) {
        if (modelName == null || modelName.isBlank()) return;
        for (Map.Entry<UUID, TextDisplay> entry : holograms.entrySet()) {
            UUID uuid = entry.getKey();
            playerLastModel.put(uuid, modelName);
            Player player = Bukkit.getPlayer(uuid);
            if (player == null || !player.isOnline()) continue;
            List<Integer> history = playerHistory.get(uuid);
            if (history == null) continue;
            List<Integer> snapshot;
            synchronized (history) {
                snapshot = new ArrayList<>(history);
            }
            if (!snapshot.isEmpty()) {
                updateHologram(player, snapshot);
            }
        }
    }

    public void removeHologram(UUID uuid) {
        playerLastModel.remove(uuid);
        TextDisplay display = holograms.remove(uuid);
        if (display != null && !display.isDead()) {
            display.remove();
        }
    }

    public void setGlobalOffset(double offset) {
        Transformation transform = new Transformation(
                new Vector3f(0f, (float) offset, 0f),
                new Quaternionf(),
                new Vector3f(1f, 1f, 1f),
                new Quaternionf()
        );
        Collection<Player> viewers = getStaffViewers();
        for (TextDisplay display : holograms.values()) {
            if (display != null && !display.isDead()) {
                display.setTransformation(transform);
                updateViewers(display, viewers);
                applyVisibility(display, viewers);
            }
        }
    }

    public void removeAll() {
        if (enforcementTask != null) {
            enforcementTask.cancel();
        }
        for (TextDisplay display : holograms.values()) {
            if (display != null && !display.isDead()) {
                display.remove();
            }
        }
        holograms.clear();
        playerHistory.clear();
    }
}
