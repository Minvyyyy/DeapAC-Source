package ru.mevir.nyashac.fake;

import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Sound;
import org.bukkit.attribute.Attribute;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Zombie;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityCombustEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityTargetLivingEntityEvent;
import org.bukkit.inventory.EntityEquipment;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.SkullMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.scoreboard.Scoreboard;
import org.bukkit.scoreboard.Team;
import org.bukkit.util.Vector;
import ru.mevir.nyashac.NyashAC;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;

public class FakePlayerManager implements Listener {

    private final NyashAC plugin;
    private final Map<UUID, FakeNpcInstance> activeFakes = new ConcurrentHashMap<>();
    private final NamespacedKey fakeKey;
    private BukkitTask moveTask;
    private int fakeCounter = 0;

    public static class FakeNpcInstance {
        public final Entity entity;
        public final Location origin;
        public final boolean canMove;
        public final double speed;

        public boolean isMoving = false;
        public int stateTicksLeft = 0;
        public double currentAngle = 0;

        public FakeNpcInstance(Entity entity, Location origin, boolean canMove, double speed) {
            this.entity = entity;
            this.origin = origin.clone();
            this.canMove = canMove;
            this.speed = speed;
            this.currentAngle = ThreadLocalRandom.current().nextDouble(0, 2 * Math.PI);
            resetState(false);
        }

        public void resetState(boolean moveTo) {
            this.isMoving = moveTo;
            if (this.isMoving) {

                this.stateTicksLeft = ThreadLocalRandom.current().nextInt(20, 71);
                this.currentAngle = ThreadLocalRandom.current().nextDouble(0, 2 * Math.PI);
            } else {

                this.stateTicksLeft = ThreadLocalRandom.current().nextInt(6, 141);
            }
        }
    }

    public FakePlayerManager(NyashAC plugin) {
        this.plugin = plugin;
        this.fakeKey = new NamespacedKey(plugin, "deapac_fake_npc");
        Bukkit.getPluginManager().registerEvents(this, plugin);
        initCollisionTeam();
        startMovementTask();
    }

    private void initCollisionTeam() {
        try {
            Scoreboard sb = Bukkit.getScoreboardManager().getMainScoreboard();
            Team team = sb.getTeam("deapac_npc");
            if (team == null) {
                team = sb.registerNewTeam("deapac_npc");
            }
            team.setOption(Team.Option.COLLISION_RULE, Team.OptionStatus.NEVER);
            team.setCanSeeFriendlyInvisibles(false);
        } catch (Throwable ignored) {}
    }

    private void startMovementTask() {

        moveTask = Bukkit.getScheduler().runTaskTimer(plugin, () -> {
            for (FakeNpcInstance npc : activeFakes.values()) {
                if (npc.entity == null || npc.entity.isDead() || !npc.entity.isValid()) {
                    continue;
                }

                if (!npc.canMove) {
                    continue;
                }

                npc.stateTicksLeft -= 2;
                if (npc.stateTicksLeft <= 0) {
                    npc.resetState(!npc.isMoving);
                }

                Vector v = npc.entity.getVelocity();

                if (!npc.isMoving) {

                    npc.entity.setVelocity(new Vector(0, v.getY(), 0));
                    continue;
                }

                Location curLoc = npc.entity.getLocation();
                double distSq = curLoc.distanceSquared(npc.origin);
                double moveX;
                double moveZ;

                if (distSq > 36.0) {
                    Vector toOrigin = npc.origin.toVector().subtract(curLoc.toVector()).setY(0);
                    if (toOrigin.lengthSquared() > 0) toOrigin.normalize();
                    moveX = toOrigin.getX() * npc.speed;
                    moveZ = toOrigin.getZ() * npc.speed;
                } else {
                    moveX = Math.cos(npc.currentAngle) * npc.speed;
                    moveZ = Math.sin(npc.currentAngle) * npc.speed;
                }

                npc.entity.setVelocity(new Vector(moveX, v.getY(), moveZ));

                float targetYaw = (float) Math.toDegrees(Math.atan2(-moveX, moveZ));
                npc.entity.setRotation(targetYaw, curLoc.getPitch());
            }
        }, 2L, 2L);
    }

    public Entity spawnFake(Player requester, boolean canMove, double speed) {
        fakeCounter++;
        String name = "NPC_" + requester.getName() + "_" + fakeCounter;

        Location loc = requester.getLocation().clone();
        loc.add(loc.getDirection().setY(0).normalize().multiply(3.0));
        loc.setYaw(loc.getYaw() + 180f);

        Zombie npc = loc.getWorld().spawn(loc, Zombie.class, z -> {
            z.setAI(true);
            z.setAware(false);
            z.setSilent(true);
            z.customName(Component.text("§6[NPC] §b" + name));
            z.setCustomNameVisible(true);
            z.setCanPickupItems(false);
            z.setAdult();
            z.setPersistent(true);
            z.setRemoveWhenFarAway(false);
            z.setCollidable(false);
            z.getPersistentDataContainer().set(fakeKey, PersistentDataType.BYTE, (byte) 1);

            EntityEquipment eq = z.getEquipment();
            if (eq != null) {
                ItemStack skull = new ItemStack(Material.PLAYER_HEAD);
                if (skull.getItemMeta() instanceof SkullMeta sm) {
                    sm.setOwningPlayer(requester);
                    skull.setItemMeta(sm);
                }
                eq.setHelmet(skull);
                eq.setChestplate(new ItemStack(Material.NETHERITE_CHESTPLATE));
                eq.setLeggings(new ItemStack(Material.NETHERITE_LEGGINGS));
                eq.setBoots(new ItemStack(Material.NETHERITE_BOOTS));
                eq.setItemInMainHand(new ItemStack(Material.NETHERITE_SWORD));
                eq.setHelmetDropChance(0f);
                eq.setChestplateDropChance(0f);
                eq.setLeggingsDropChance(0f);
                eq.setBootsDropChance(0f);
                eq.setItemInMainHandDropChance(0f);
            }

            var maxHpAttr = z.getAttribute(Attribute.GENERIC_MAX_HEALTH);
            if (maxHpAttr != null) maxHpAttr.setBaseValue(1024.0);
            z.setHealth(1024.0);

            var kbAttr = z.getAttribute(Attribute.GENERIC_KNOCKBACK_RESISTANCE);
            if (kbAttr != null) kbAttr.setBaseValue(0.85);

            var speedAttr = z.getAttribute(Attribute.GENERIC_MOVEMENT_SPEED);
            if (speedAttr != null) {
                speedAttr.setBaseValue(canMove ? speed : 0.0);
            }

            PotionEffectType resType = PotionEffectType.getByName("RESISTANCE");
            if (resType == null) resType = PotionEffectType.getByName("DAMAGE_RESISTANCE");
            if (resType != null) {
                z.addPotionEffect(new PotionEffect(resType, PotionEffect.INFINITE_DURATION, 4, false, false, false));
            }
            z.addPotionEffect(new PotionEffect(PotionEffectType.REGENERATION, PotionEffect.INFINITE_DURATION, 255, false, false, false));
            z.addPotionEffect(new PotionEffect(PotionEffectType.FIRE_RESISTANCE, PotionEffect.INFINITE_DURATION, 0, false, false, false));
            z.setFireTicks(0);
        });

        try {
            Scoreboard sb = Bukkit.getScoreboardManager().getMainScoreboard();
            Team team = sb.getTeam("deapac_npc");
            if (team != null) {
                team.addEntry(npc.getUniqueId().toString());
            }
        } catch (Throwable ignored) {}

        FakeNpcInstance instance = new FakeNpcInstance(npc, loc, canMove, speed);
        activeFakes.put(npc.getUniqueId(), instance);
        return npc;
    }

    public Entity spawnFake(Player requester) {
        return spawnFake(requester, false, 0.0);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = false)
    public void onFakeDamage(EntityDamageEvent event) {
        if (!isFake(event.getEntity())) return;

        if (event.getEntity() instanceof LivingEntity le) {
            le.setHealth(Math.min(le.getHealth(), 1024.0));
        }
    }

    @EventHandler
    public void onCombust(EntityCombustEvent event) {
        if (isFake(event.getEntity())) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void onTarget(EntityTargetLivingEntityEvent event) {
        if (isFake(event.getEntity())) {
            event.setCancelled(true);
            event.setTarget(null);
        }
    }

    @EventHandler
    public void onNpcAttack(EntityDamageByEntityEvent event) {
        if (isFake(event.getDamager())) {
            event.setCancelled(true);
        }
    }

    public void removeAll() {
        if (moveTask != null) {
            moveTask.cancel();
            moveTask = null;
        }
        for (FakeNpcInstance npc : activeFakes.values()) {
            if (npc.entity != null && !npc.entity.isDead()) {
                npc.entity.remove();
            }
        }
        activeFakes.clear();
    }

    public int getCount() {
        return activeFakes.size();
    }

    public boolean isFake(Entity entity) {
        if (entity == null) return false;
        return entity.getPersistentDataContainer().has(fakeKey, PersistentDataType.BYTE);
    }
}
