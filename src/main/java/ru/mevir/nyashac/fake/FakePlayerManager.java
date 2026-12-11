package ru.mevir.nyashac.fake;

import org.bukkit.NamespacedKey;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.persistence.PersistentDataType;
import ru.mevir.nyashac.NyashAC;

public class FakePlayerManager {

    private final NyashAC plugin;
    private final NamespacedKey fakeKey;

    public FakePlayerManager(NyashAC plugin) {
        this.plugin = plugin;
        this.fakeKey = new NamespacedKey(plugin, "deapac_fake_npc");
    }

    public boolean isFake(Entity entity) {
        if (entity == null) return false;
        return entity.getPersistentDataContainer().has(fakeKey, PersistentDataType.BYTE);
    }

    public Entity spawnFake(Player requester, boolean canMove, double speed) {
        return null;
    }

    public int getCount() {
        return 0;
    }
}